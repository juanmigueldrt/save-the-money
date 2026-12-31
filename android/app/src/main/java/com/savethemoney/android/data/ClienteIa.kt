package com.savethemoney.android.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.coroutines.cancellation.CancellationException

/** Lo que contesta la API: el estado HTTP, el cuerpo y la cabecera `retry-after`. */
class RespuestaHttp(val estado: Int, val cuerpo: String, val retryAfter: String? = null)

/**
 * Envía un cuerpo JSON a `POST /v1/messages` con la [clave] de la persona. Lanza una excepción si no hay red. En la app
 * es [TransporteKtor]; en las pruebas, un servidor falso.
 */
fun interface TransporteIa {
    suspend fun envia(clave: String, cuerpo: String): RespuestaHttp
}

/**
 * El transporte de verdad, con el cliente HTTP de la app. Sin el registro de Ktor: ni la clave (va en una cabecera)
 * ni las filas (van en el cuerpo) pasan por ningún registro. Cancelar la corrutina corta la llamada en curso.
 */
class TransporteKtor(
    private val http: HttpClient = HttpClient(OkHttp) {
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            requestTimeoutMillis = 120_000
        }
    },
) : TransporteIa {
    override suspend fun envia(clave: String, cuerpo: String): RespuestaHttp {
        val r = http.post(AiRequest.URL) {
            header("x-api-key", clave)
            header("anthropic-version", AiRequest.VERSION)
            setBody(TextContent(cuerpo, ContentType.Application.Json))
        }
        return RespuestaHttp(r.status.value, r.bodyAsText(), r.headers["retry-after"])
    }
}

/** Por qué no ha servido una llamada: sin red o lo que ha dicho Anthropic. */
sealed interface FalloIa {
    data object SinConexion : FalloIa

    data class DeLaApi(val fallo: AiFailure) : FalloIa

    /** Lo que ha dicho el servidor de la clave compartida (ORC-550), con su código. */
    data class DelServidor(val error: ErrorIa) : FalloIa
}

/** Lo que pasa al comprobar una clave. */
enum class Comprobacion {
    /** Anthropic la acepta. */
    Buena,

    /** La acepta, pero la cuenta no tiene saldo. */
    SinSaldo,

    /** La acepta, pero la cuenta ha llegado a su tope de gasto. */
    Tope,

    /** No la acepta. */
    Mala,
}

/**
 * Lo que ha salido de pedirlo. [respuesta] junta las tandas que han ido bien; [sinMirar] son las filas de las tandas que
 * han fallado, por orden. Sin ninguna tanda buena, [respuesta] es nula y [fallo] dice por qué.
 */
class Pedido(val respuesta: AiAnswer?, val fallo: FalloIa?, val sinMirar: List<Int>)

/**
 * Un fallo que no deja seguir con este archivo: el límite, la IA apagada o el acceso retirado por la compartida; la clave,
 * el saldo o el tope con la propia. Repetir no lo arregla.
 */
fun FalloIa.impideSeguir(): Boolean = when (this) {
    is FalloIa.DelServidor -> error.codigo == CodigoIa.LimitePersona || error.codigo == CodigoIa.LimiteTotal ||
        error.codigo == CodigoIa.IaDesactivada || error.codigo == CodigoIa.SinAutorizar
    is FalloIa.DeLaApi -> fallo == AiFailure.InvalidKey || fallo == AiFailure.NoCredit || fallo == AiFailure.SpendCap
    FalloIa.SinConexion -> false
}

/**
 * De dos fallos del mismo archivo, el que manda: el que impide seguir, aunque otra tanda haya venido antes ilegible; si
 * no, el primero. Así sale su aviso y «Usar mi clave», no «Reintentar», que no serviría.
 */
fun FalloIa?.yOtro(nuevo: FalloIa): FalloIa = if (this == null || (!impideSeguir() && nuevo.impideSeguir())) nuevo else this

/**
 * Las llamadas a la API de Anthropic (docs/decisiones/ia-al-importar.md). Solo salen la petición y la fecha, el
 * concepto con los números tapados y el importe de cada fila ([AiRequest.body]). Nada de lo que entra o sale se
 * registra: los fallos son tipos, sin el mensaje ni el cuerpo de la respuesta.
 */
class ClienteIa(private val transporte: TransporteIa) {
    /**
     * Comprueba [clave] con la llamada más pequeña posible (un mensaje de una palabra y una sola palabra de respuesta,
     * una fracción de céntimo). Nulo con el [FalloIa] si no se ha podido saber: sin red o Anthropic ocupado.
     */
    suspend fun comprueba(clave: String): Pair<Comprobacion?, FalloIa?> {
        // Comillas tipográficas, tildes o un salto en medio: OkHttp no la mandaría y saldría «sin conexión».
        if (!valeEnCabecera(clave)) return Comprobacion.Mala to null
        val cuerpo = buildJsonObject {
            put("model", AiRequest.MODEL)
            put("max_tokens", 1)
            put("messages", buildJsonArray { add(buildJsonObject { put("role", "user"); put("content", "Hola") }) })
        }.toString()
        val r = llama(clave, cuerpo).getOrElse { return null to (it as FalloComoExcepcion).fallo }
        if (r.estado in 200..299) return Comprobacion.Buena to null
        return when (val f = AiResponse.failure(r.estado, r.cuerpo, r.retryAfter)) {
            AiFailure.InvalidKey -> Comprobacion.Mala to null
            AiFailure.NoCredit -> Comprobacion.SinSaldo to null
            AiFailure.SpendCap -> Comprobacion.Tope to null
            // Otro 4xx llega ya autenticado: la clave vale (suele ser un tope puesto en la consola).
            AiFailure.Rejected -> Comprobacion.Buena to null
            else -> null to FalloIa.DeLaApi(f)
        }
    }

    /**
     * Pide [peticion] sobre [filas], en tandas de [AiRequest.MAX_ROWS] una detrás de otra. [avance] dice cuántas tandas
     * van de cuántas. Si una tanda falla por algo que no se arregla repitiendo (clave, saldo, tope o red), se para; si
     * no, se sigue con las demás y sus filas quedan en [Pedido.sinMirar]. [mirada] recibe cada tanda buena en cuanto
     * llega, con sus filas: si se para a mitad, lo ya mirado no se pierde.
     */
    suspend fun pide(
        clave: String,
        peticion: String,
        filas: List<CsvImportRow>,
        moneda: String,
        maxFilas: Int = AiRequest.MAX_ROWS,
        mirada: (AiAnswer, List<Int>) -> Unit = { _, _ -> },
        avance: (Int, Int) -> Unit = { _, _ -> },
    ): Pedido {
        if (!valeEnCabecera(clave)) return Pedido(null, FalloIa.DeLaApi(AiFailure.InvalidKey), filas.filter { it.draft != null }.map { it.line })
        val tandas = AiRequest.chunks(filas, maxFilas)
        val respuestas = mutableListOf<AiAnswer>()
        val sinMirar = mutableListOf<Int>()
        var primerFallo: FalloIa? = null
        var parar = false
        for ((i, tanda) in tandas.withIndex()) {
            avance(i, tandas.size)
            if (parar) {
                sinMirar += tanda.map { it.line }
                continue
            }
            // Parada o deshecha: no sale ninguna tanda más, aunque la anterior no se haya dejado cortar.
            currentCoroutineContext().ensureActive()
            val enviadas = tanda.associate { it.line to it.draft!!.amountMinor }
            val resultado = tanda(clave, AiRequest.body(peticion, tanda, moneda).toString(), enviadas)
            resultado.onSuccess {
                respuestas += it
                mirada(it, tanda.map { l -> l.line })
            }.onFailure {
                val f = it as FalloComoExcepcion
                primerFallo = primerFallo.yOtro(f.fallo)
                parar = f.parar || para(f.fallo)
                sinMirar += tanda.map { l -> l.line }
            }
        }
        avance(tandas.size, tandas.size)
        if (respuestas.isEmpty()) return Pedido(null, primerFallo ?: FalloIa.DeLaApi(AiFailure.BadAnswer), sinMirar.sorted())
        return Pedido(AiResponse.merge(respuestas), primerFallo, sinMirar.sorted())
    }

    private fun para(fallo: FalloIa) = fallo == FalloIa.SinConexion ||
        (fallo as? FalloIa.DeLaApi)?.fallo.let { it == AiFailure.InvalidKey || it == AiFailure.NoCredit || it == AiFailure.SpendCap }

    private suspend fun tanda(clave: String, cuerpo: String, enviadas: Map<Int, Long>): Result<AiAnswer> {
        val r = llama(clave, cuerpo).getOrElse { return Result.failure(it) }
        // Tras un 429 (demasiadas peticiones), lanzar las siguientes seguidas solo traería más 429: se para y sus filas
        // quedan sin mirar. Con un 529 o un 5xx suelto se sigue con las demás.
        if (r.estado !in 200..299) return falla(FalloIa.DeLaApi(AiResponse.failure(r.estado, r.cuerpo, r.retryAfter)), parar = r.estado == 429)
        val texto = AiResponse.text(r.cuerpo).getOrElse { return falla(FalloIa.DeLaApi((it as AiFailureException).failure)) }
        return AiResponse.answer(texto, enviadas).fold({ Result.success(it) }) { falla(FalloIa.DeLaApi((it as AiFailureException).failure)) }
    }

    private suspend fun llama(clave: String, cuerpo: String): Result<RespuestaHttp> = try {
        Result.success(transporte.envia(clave, cuerpo))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Sin red, sin DNS o se ha agotado el tiempo. No se registra: el mensaje podría llevar la URL o la cabecera.
        falla(FalloIa.SinConexion)
    }

    private fun <T> falla(fallo: FalloIa, parar: Boolean = false): Result<T> = Result.failure(FalloComoExcepcion(fallo, parar))

    /** Un [FalloIa] dentro de un `Result`. Sin mensaje ni causa: nada que pueda acabar en un registro. */
    private class FalloComoExcepcion(val fallo: FalloIa, val parar: Boolean) : Exception(null, null, false, false)

    companion object {
        /** Una clave que se puede mandar en la cabecera `x-api-key`: solo ASCII visible, sin espacios. */
        fun valeEnCabecera(clave: String) = clave.isNotEmpty() && clave.all { it.code in 0x21..0x7E }
    }
}
