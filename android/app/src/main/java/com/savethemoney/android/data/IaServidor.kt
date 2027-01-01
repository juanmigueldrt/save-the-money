package com.savethemoney.android.data

import io.github.jan.supabase.auth.Auth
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.coroutines.cancellation.CancellationException

// La IA con la clave del dueño, en el servidor (ORC-550). Contrato: docs/ia-en-el-servidor.md. Nada de lo que entra o
// sale se registra: los fallos son tipos y códigos fijos, sin cuerpos, mensajes, ids ni claves.

/** Lo que dice `rpc/ia_estado` de la cuenta con sesión. */
sealed interface EstadoServidor {
    /** La cuenta no puede usar la clave compartida. No dice nada más: ni si otras pueden, ni cuánto se gasta. */
    data object SinAcceso : EstadoServidor

    /**
     * Puede usarla. [topeCentimos] nulo: sin límite propio (el dueño). [quedaCentimos] es lo menor entre lo suyo y lo de
     * todos; [limitaTodos], si manda lo de todos. [mes] y [renueva] los da el servidor (el mes se cuenta en UTC).
     */
    data class ConAcceso(
        val activa: Boolean,
        val esDueno: Boolean,
        val topeCentimos: Long?,
        val gastadoCentimos: Long,
        val quedaCentimos: Long,
        val limitaTodos: Boolean,
        val mes: YearMonth,
        val renueva: Instant,
    ) : EstadoServidor

    companion object {
        /** Nulo si no se entiende: entonces no se sabe, y nunca se enseña como «sin acceso». */
        fun lee(texto: String): EstadoServidor? = runCatching {
            val o = Json.parseToJsonElement(texto).jsonObject
            when (o.bool("autorizada")) {
                false -> SinAcceso
                true -> ConAcceso(
                    activa = o.bool("activa")!!,
                    esDueno = o.bool("es_dueno")!!,
                    topeCentimos = o.entero("tope_centimos"),
                    gastadoCentimos = o.entero("gastado_centimos")!!,
                    quedaCentimos = o.entero("queda_centimos")!!,
                    limitaTodos = when (o.texto("limita")) {
                        "persona" -> false
                        "total" -> true
                        // El dueño no tiene límite propio: solo puede limitar el de todos.
                        else -> o.entero("tope_centimos") == null
                    },
                    mes = YearMonth.parse(o.texto("mes")!!),
                    renueva = Dolares.instante(o.texto("renueva")!!),
                )
                null -> null
            }
        }.getOrNull()
    }
}

/** Una persona del panel del dueño. [nombre]: su nombre visible, nulo si no tiene; entonces se enseña [usuario]. */
data class PersonaIa(
    val id: String,
    val usuario: String,
    val nombre: String?,
    val esDueno: Boolean,
    val topeCentimos: Long?,
    val gastadoCentimos: Long,
    val enSuLimite: Boolean,
) {
    val quedaCentimos: Long? get() = topeCentimos?.let { (it - gastadoCentimos).coerceAtLeast(0) }
}

/** Lo que devuelve `rpc/ia_panel`. Solo lo ve la cuenta del dueño: lo comprueba la base de datos. */
data class PanelIa(
    val activa: Boolean,
    val claveRechazada: Boolean,
    val topeTotalCentimos: Long,
    val gastadoTotalCentimos: Long,
    val quedaTotalCentimos: Long,
    val mes: YearMonth,
    val renueva: Instant,
    val personas: List<PersonaIa>,
) {
    /** Las demás: las que no son el dueño. */
    val otras get() = personas.filter { !it.esDueno }

    companion object {
        fun lee(texto: String): PanelIa? = runCatching {
            val o = Json.parseToJsonElement(texto).jsonObject
            PanelIa(
                activa = o.bool("activa")!!,
                claveRechazada = o.bool("clave_rechazada") ?: false,
                topeTotalCentimos = o.entero("tope_total_centimos")!!,
                gastadoTotalCentimos = o.entero("gastado_total_centimos")!!,
                quedaTotalCentimos = o.entero("queda_total_centimos")!!,
                mes = YearMonth.parse(o.texto("mes")!!),
                renueva = Dolares.instante(o.texto("renueva")!!),
                personas = (o["personas"] as? JsonArray).orEmpty().map { e ->
                    val p = e.jsonObject
                    PersonaIa(
                        id = p.texto("id")!!,
                        usuario = p.texto("usuario")!!,
                        nombre = p.texto("nombre")?.trim()?.takeIf { it.isNotEmpty() },
                        esDueno = p.bool("es_dueno") ?: false,
                        topeCentimos = p.entero("tope_centimos"),
                        gastadoCentimos = p.entero("gastado_centimos")!!,
                        enSuLimite = p.bool("en_su_limite") ?: false,
                    )
                },
            )
        }.getOrNull()
    }
}

/** Los códigos de error de `ia-importar`. La app decide por el código, nunca por el estado HTTP. */
enum class CodigoIa(val texto: String) {
    SinSesion("sin_sesion"),
    SinAutorizar("sin_autorizar"),
    IaDesactivada("ia_desactivada"),
    LimitePersona("limite_persona"),
    LimiteTotal("limite_total"),
    DemasiadasSeguidas("demasiadas_seguidas"),
    DemasiadoGrande("demasiado_grande"),
    PeticionNoValida("peticion_no_valida"),
    IaNoDisponible("ia_no_disponible"),
    IaRechaza("ia_rechaza"),
    RespuestaIlegible("respuesta_ilegible"),

    /** Uno que esta versión no conoce, o una respuesta que no se entiende. No cierra la app: se para y se sigue a mano. */
    Desconocido("");

    companion object {
        fun de(texto: String?): CodigoIa = entries.firstOrNull { it != Desconocido && it.texto == texto } ?: Desconocido
    }
}

/** Qué hace la app con un código, tanda a tanda. Vector `ia_compartida.json`. */
enum class AccionIa {
    /** No se lanzan las tandas siguientes. */
    Para,

    /** Se sigue con las demás tandas. */
    Sigue,

    /** Se espera lo que diga el servidor y se repite la misma tanda, sin enseñar error. */
    Espera,

    /** Se parte la tanda en dos y se manda cada mitad. */
    Parte,

    /** Se renueva la sesión y se repite una vez. */
    Renueva,
    ;

    companion object {
        fun de(codigo: CodigoIa): AccionIa = when (codigo) {
            CodigoIa.SinSesion -> Renueva
            CodigoIa.DemasiadasSeguidas -> Espera
            CodigoIa.DemasiadoGrande -> Parte
            CodigoIa.IaRechaza, CodigoIa.RespuestaIlegible -> Sigue
            else -> Para
        }
    }
}

/** El aviso que sale al importar para cada error del servidor. Vector `ia_compartida.json`. */
enum class AvisoServidor {
    SesionCaducada,
    SinAcceso,
    Apagada,
    LimitePersona,

    /** Le queda algo, pero no llega para lo más que puede costar la petición. */
    QuedaPoco,
    LimiteTotal,

    /** «La IA no responde», con «Reintentar». */
    NoResponde,

    /** «No ha salido bien»: la IA no ha querido, no se entiende o es un fallo de la app. */
    NoHaSalido,
    ;

    companion object {
        fun de(error: ErrorIa): AvisoServidor = when (error.codigo) {
            CodigoIa.SinSesion -> SesionCaducada
            CodigoIa.SinAutorizar -> SinAcceso
            CodigoIa.IaDesactivada -> Apagada
            CodigoIa.LimitePersona -> if ((error.quedaCentimos ?: 0) > 0) QuedaPoco else LimitePersona
            CodigoIa.LimiteTotal -> LimiteTotal
            CodigoIa.IaNoDisponible, CodigoIa.DemasiadasSeguidas -> NoResponde
            CodigoIa.IaRechaza, CodigoIa.RespuestaIlegible, CodigoIa.DemasiadoGrande, CodigoIa.PeticionNoValida, CodigoIa.Desconocido -> NoHaSalido
        }
    }
}

/** Un error de `ia-importar` con los datos del límite que trae. Sin el cuerpo: nada que pueda acabar en un registro. */
data class ErrorIa(
    val codigo: CodigoIa,
    val quedaCentimos: Long? = null,
    val topeCentimos: Long? = null,
    val renueva: Instant? = null,
    val reintentarEn: Int? = null,
) {
    companion object {
        /**
         * Nunca lanza: lo que no se entiende es [CodigoIa.Desconocido]. Un 5xx sin el JSON del contrato (la página de error
         * de un proxy, o un cuerpo vacío al pasar los 150 s) es que la IA no responde, con «Reintentar».
         */
        fun lee(cuerpo: String?, retryAfter: String? = null, http: Int? = null): ErrorIa {
            val e = runCatching { Json.parseToJsonElement(cuerpo ?: "").jsonObject["error"]!!.jsonObject }.getOrNull()
                ?: return ErrorIa(if (http != null && http in 500..599) CodigoIa.IaNoDisponible else CodigoIa.Desconocido)
            val segundos = (e.entero("reintentar_en") ?: retryAfter?.trim()?.toLongOrNull())?.takeIf { it in 0..86_400 }?.toInt()
            return ErrorIa(
                CodigoIa.de(e.texto("codigo")),
                quedaCentimos = e.entero("queda_centimos")?.takeIf { it >= 0 },
                topeCentimos = e.entero("tope_centimos")?.takeIf { it >= 0 },
                renueva = e.texto("renueva")?.let { runCatching { Dolares.instante(it) }.getOrNull() },
                reintentarEn = segundos,
            )
        }
    }
}

/** Cuál de las dos claves se usa para pedir. */
enum class EleccionIa { Compartida, Propia }

/** Por dónde va lo que se pide, según el estado, la clave guardada y lo elegido. Vector `ia_compartida.json`. */
enum class Via {
    /** Con la clave de esta persona, directo a Anthropic. */
    Propia,

    /** Por el servidor, con la clave del dueño. */
    Compartida,

    /** Sin acceso ni clave: como siempre, «pon tu clave». */
    PonerClave,

    /** Había elegido la compartida y ya no tiene acceso. Tiene su clave, pero no se usa sin preguntar. */
    Retirada,

    /** No se ha podido leer el estado y no hay clave propia que usar: no se dice que no tenga acceso. */
    NoSeSabe,
    ;

    companion object {
        /**
         * [estado] nulo: no se sabe. Nunca se pasa sola a la clave de la persona (lo pagaría ella): quien había elegido la
         * compartida no usa la suya hasta que lo diga. Quien tenía su clave sigue con ella hasta que elija.
         */
        fun de(estado: EstadoServidor?, propia: Boolean, eleccion: EleccionIa?): Via = when {
            propia && eleccion != EleccionIa.Compartida -> Propia
            estado is EstadoServidor.ConAcceso -> Compartida
            estado == EstadoServidor.SinAcceso -> if (propia) Retirada else PonerClave
            else -> NoSeSabe
        }
    }
}

/** Importes en dólares, como cobra Anthropic, con el formato de las láminas. Vector `ia_compartida.json`. */
object Dolares {
    /** «8,80 $», «1.234,50 $». Con [sinCentimosSiEnteros], «20 $» en vez de «20,00 $» (los límites). */
    fun texto(centimos: Long, sinCentimosSiEnteros: Boolean = false): String = "${numero(centimos, sinCentimosSiEnteros)}\u00A0$"

    /** Para el lector de pantalla: «8,80 dólares», «20 dólares». */
    fun leido(centimos: Long, sinCentimosSiEnteros: Boolean = false): String {
        val n = numero(centimos, sinCentimosSiEnteros)
        return if (n == "1") "1 dólar" else "$n dólares"
    }

    /** «8,80» o, con [sinCentimosSiEnteros] y sin céntimos, «20». */
    fun numero(centimos: Long, sinCentimosSiEnteros: Boolean = false): String {
        val signo = if (centimos < 0) "-" else ""
        val a = kotlin.math.abs(centimos)
        val enteros = (a / 100).toString().reversed().chunked(3).joinToString(".").reversed()
        val resto = a % 100
        return if (sinCentimosSiEnteros && resto == 0L) "$signo$enteros" else "$signo$enteros,${resto.toString().padStart(2, '0')}"
    }

    /** Lo escrito en el campo del límite («20», «20,5»), en céntimos. Nulo si no es un número de 1 a 100 $. */
    fun limite(texto: String): Long? {
        val t = texto.trim().replace('.', ',')
        val m = Regex("^(\\d{1,3})(?:,(\\d{1,2}))?$").matchEntire(t) ?: return null
        val c = m.groupValues[1].toLong() * 100 + m.groupValues[2].padEnd(2, '0').toLong()
        return c.takeIf { it in TOPE_MIN..TOPE_MAX }
    }

    const val TOPE_MIN = 100L
    const val TOPE_MAX = 10_000L
    const val TOPE_INICIAL = 2_000L

    /**
     * El día en que se renueva, en la hora del dispositivo. El mes se cuenta en UTC y empieza a las 00:00 UTC, que en
     * América aún es el día anterior: se enseña la fecha local que salga, sin corregirla.
     */
    fun renuevaLocal(renueva: Instant, zona: ZoneId): LocalDate = renueva.atZone(zona).toLocalDate()

    /** `renueva` del servidor: un instante ISO 8601 con zona («2027-01-01T00:00:00Z»). Un día solo, como antes, vale a las 00:00 UTC. */
    fun instante(texto: String): Instant =
        if ('T' in texto) OffsetDateTime.parse(texto).toInstant() else LocalDate.parse(texto).atStartOfDay(ZoneOffset.UTC).toInstant()
}

/** Lo que hace falta para hablar con Supabase con la sesión de la persona. En la app, [TransporteSupabase]. */
interface TransporteServidor {
    /** `POST /rest/v1/rpc/[nombre]`. Lanza si no hay red. */
    suspend fun rpc(nombre: String, argumentos: JsonObject = JsonObject(emptyMap())): RespuestaHttp

    /** `POST /functions/v1/ia-importar`. Lanza si no hay red. */
    suspend fun importar(cuerpo: String): RespuestaHttp

    /** Renueva la sesión. false si no se ha podido (sin red o la sesión ya no vale). */
    suspend fun renuevaSesion(): Boolean
}

/**
 * El transporte de verdad: Ktor sin registro, con la clave anon y la sesión de supabase-kt. La función espera a
 * Anthropic hasta 100 s y una Edge Function puede durar 150 s: se espera un poco más.
 */
class TransporteSupabase(
    private val url: String,
    private val anon: String,
    private val auth: Auth,
    private val http: HttpClient = HttpClient(OkHttp) {
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            requestTimeoutMillis = 160_000
        }
    },
) : TransporteServidor {
    override suspend fun rpc(nombre: String, argumentos: JsonObject) = post("$url/rest/v1/rpc/$nombre", argumentos.toString())

    override suspend fun importar(cuerpo: String) = post("$url/functions/v1/ia-importar", cuerpo)

    override suspend fun renuevaSesion(): Boolean = try {
        auth.refreshCurrentSession()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    private suspend fun post(destino: String, cuerpo: String): RespuestaHttp {
        val token = auth.currentAccessTokenOrNull()
        val r = http.post(destino) {
            header("apikey", anon)
            if (token != null) header("Authorization", "Bearer $token")
            setBody(TextContent(cuerpo, ContentType.Application.Json))
        }
        return RespuestaHttp(r.status.value, r.bodyAsText(), r.headers["retry-after"])
    }
}

/** Lo que contesta una llamada del panel del dueño. */
sealed interface RespuestaPanel {
    data object Hecho : RespuestaPanel

    /** Un error del contrato: `no_existe`, `ya_tiene_acceso`, `cantidad_no_valida` o `es_dueno`. */
    data class Error(val codigo: String) : RespuestaPanel

    /** Sin red, el servidor no contesta o no es la cuenta del dueño. */
    data object NoSeHaPodido : RespuestaPanel
}

/**
 * Las llamadas al servidor de la IA compartida. Las filas van en el cuerpo de `ia-importar` y a ningún otro sitio.
 * [espera] es `delay`; en las pruebas, un reloj falso.
 */
class ClienteServidor(private val transporte: TransporteServidor, private val espera: suspend (Long) -> Unit = { delay(it) }) {
    /** `rpc/ia_estado`. Nulo si no se puede leer (sin red, error o una respuesta que no se entiende). */
    suspend fun estado(): EstadoServidor? = conSesion { transporte.rpc("ia_estado") }?.takeIf { it.estado in 200..299 }?.let { EstadoServidor.lee(it.cuerpo) }

    /** `rpc/ia_panel`. Nulo si no se puede leer o no es el dueño (403). */
    suspend fun panel(): PanelIa? = conSesion { transporte.rpc("ia_panel") }?.takeIf { it.estado in 200..299 }?.let { PanelIa.lee(it.cuerpo) }

    suspend fun darAcceso(usuario: String, topeCentimos: Long) = panelDice("ia_dar_acceso", buildJsonObject {
        put("p_usuario", usuario.trim())
        put("p_tope_centimos", topeCentimos)
    })

    suspend fun cambiarLimite(id: String, topeCentimos: Long) = panelDice("ia_cambiar_limite", buildJsonObject {
        put("p_id", id)
        put("p_tope_centimos", topeCentimos)
    })

    suspend fun quitarAcceso(id: String) = panelDice("ia_quitar_acceso", buildJsonObject { put("p_id", id) })

    /** Enciende o apaga la clave para todos. Nulo si no se ha podido: el interruptor vuelve a su sitio. */
    suspend fun interruptor(activa: Boolean): Boolean? {
        val r = conSesion { transporte.rpc("ia_interruptor", buildJsonObject { put("p_activa", activa) }) } ?: return null
        if (r.estado !in 200..299) return null
        return runCatching { Json.parseToJsonElement(r.cuerpo).jsonObject.bool("activa") }.getOrNull()
    }

    private suspend fun panelDice(nombre: String, argumentos: JsonObject): RespuestaPanel {
        val r = conSesion { transporte.rpc(nombre, argumentos) } ?: return RespuestaPanel.NoSeHaPodido
        if (r.estado !in 200..299) return RespuestaPanel.NoSeHaPodido
        val o = runCatching { Json.parseToJsonElement(r.cuerpo).jsonObject }.getOrNull() ?: return RespuestaPanel.NoSeHaPodido
        o.texto("error")?.let { return RespuestaPanel.Error(it) }
        return if (o["id"] != null || o["activa"] != null) RespuestaPanel.Hecho else RespuestaPanel.NoSeHaPodido
    }

    /** Llama y, si la sesión ha caducado (401), la renueva y repite una vez. Nulo si no hay red. */
    private suspend fun conSesion(llamada: suspend () -> RespuestaHttp): RespuestaHttp? {
        val r = intenta(llamada) ?: return null
        if (r.estado != 401 || !transporte.renuevaSesion()) return r
        return intenta(llamada)
    }

    private suspend fun intenta(llamada: suspend () -> RespuestaHttp): RespuestaHttp? = try {
        llamada()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Sin red o tiempo agotado. No se registra: el mensaje podría llevar la URL o una cabecera.
        null
    }

    /**
     * Pide [peticion] sobre [filas] por el servidor, una tanda detrás de otra, como [ClienteIa.pide]. [avance] dice
     * cuántas tandas van de cuántas.
     *
     * - Sesión caducada: se renueva y se repite la tanda una vez. El servidor la rechaza antes de reservar nada, así que
     *   no se paga dos veces. Sin respuesta (red, tiempo agotado) nunca se repite sola: la tanda puede estar cobrada.
     * - Demasiadas seguidas (más de 10 tandas en un minuto): se espera lo que diga y se repite, sin enseñar error. Se
     *   corta con «Cancelar», como todo lo demás.
     * - Demasiado grande: se parte en dos. Tampoco se ha reservado nada.
     * - Tras un fallo que para, las tandas siguientes no se lanzan y sus filas quedan sin mirar; lo ya mirado se queda.
     */
    suspend fun pide(
        peticion: String,
        filas: List<CsvImportRow>,
        moneda: String,
        maxFilas: Int = AiRequest.MAX_ROWS,
        mirada: (AiAnswer, List<Int>) -> Unit = { _, _ -> },
        avance: (Int, Int) -> Unit = { _, _ -> },
        sigue: () -> Boolean = { true },
    ): Pedido {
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
            val r = tanda(peticion, tanda, moneda, sigue)
            respuestas += r.respuestas
            sinMirar += r.sinMirar
            if (r.respuestas.isNotEmpty()) {
                val faltan = r.sinMirar.toSet()
                mirada(AiResponse.merge(r.respuestas), tanda.map { it.line }.filter { it !in faltan })
            }
            if (r.fallo != null) {
                primerFallo = primerFallo.yOtro(r.fallo)
                parar = r.parar
            }
        }
        avance(tandas.size, tandas.size)
        if (respuestas.isEmpty()) return Pedido(null, primerFallo ?: FalloIa.DeLaApi(AiFailure.BadAnswer), sinMirar.sorted())
        return Pedido(AiResponse.merge(respuestas), primerFallo, sinMirar.sorted())
    }

    /** Lo que sale de una tanda (o de sus trozos, si se ha partido). */
    private class DeTanda(val respuestas: List<AiAnswer>, val sinMirar: List<Int>, val fallo: FalloIa?, val parar: Boolean)

    /** Una tanda. Antes de cada llamada mira [sigue]: si ya no vale (otra cuenta), no sale y se corta todo. */
    private suspend fun tanda(peticion: String, tanda: List<CsvImportRow>, moneda: String, sigue: () -> Boolean): DeTanda {
        val enviadas = tanda.associate { it.line to it.draft!!.amountMinor }
        val cuerpo = cuerpo(peticion, tanda, moneda)
        var renovada = false
        var esperas = 0
        while (true) {
            // Antes de cada envío, también tras partir, renovar la sesión o esperar: parada o deshecha, no sale.
            currentCoroutineContext().ensureActive()
            if (!sigue()) throw CancellationException("Ya no es la misma cuenta")
            val r = intenta { transporte.importar(cuerpo) } ?: return falla(tanda, FalloIa.SinConexion, parar = true)
            if (r.estado in 200..299) {
                // Lo que devuelve es lo mismo que `AiResponse.answer` con la propia clave: pasa por la misma comprobación.
                return AiResponse.answer(r.cuerpo, enviadas).fold(
                    { DeTanda(listOf(it), emptyList(), null, false) },
                    { falla(tanda, FalloIa.DelServidor(ErrorIa(CodigoIa.RespuestaIlegible)), parar = false) },
                )
            }
            val error = ErrorIa.lee(r.cuerpo, r.retryAfter, r.estado)
            when (AccionIa.de(error.codigo)) {
                AccionIa.Renueva -> if (!renovada) {
                    // Otra cuenta ya: no se renueva su sesión por una petición de la de antes.
                    if (!sigue()) throw CancellationException("Ya no es la misma cuenta")
                    if (transporte.renuevaSesion()) {
                        renovada = true
                        continue
                    }
                }
                AccionIa.Espera -> if (esperas < MAX_ESPERAS) {
                    esperas++
                    espera((error.reintentarEn ?: ESPERA_SIN_DATO).coerceIn(1, ESPERA_MAXIMA) * 1000L)
                    continue
                }
                AccionIa.Parte -> if (tanda.size > 1) {
                    val mitad = tanda.size / 2
                    val a = tanda(peticion, tanda.subList(0, mitad), moneda, sigue)
                    if (a.parar) return DeTanda(a.respuestas, a.sinMirar + tanda.subList(mitad, tanda.size).map { it.line }, a.fallo, true)
                    val b = tanda(peticion, tanda.subList(mitad, tanda.size), moneda, sigue)
                    val fallo = b.fallo?.let { a.fallo.yOtro(it) } ?: a.fallo
                    return DeTanda(a.respuestas + b.respuestas, a.sinMirar + b.sinMirar, fallo, b.parar)
                }
                else -> Unit
            }
            val accion = AccionIa.de(error.codigo)
            return falla(tanda, FalloIa.DelServidor(error), parar = accion != AccionIa.Sigue)
        }
    }

    private fun falla(tanda: List<CsvImportRow>, fallo: FalloIa, parar: Boolean) = DeTanda(emptyList(), tanda.map { it.line }, fallo, parar)

    companion object {
        /** Veces que se espera y se repite la misma tanda tras «demasiadas seguidas»; luego se para. */
        const val MAX_ESPERAS = 5
        const val ESPERA_SIN_DATO = 60
        const val ESPERA_MAXIMA = 120

        /** Lo más largo de un concepto, en puntos de código. Más largo, el servidor rechaza la tanda entera. */
        const val MAX_CONCEPTO = 300

        /**
         * El cuerpo de una tanda: la petición y la fecha, el concepto y el importe de cada fila, nada más. Se tapan aquí
         * los números de cuenta y de tarjeta (el servidor lo vuelve a hacer), y se corta lo que el servidor no admite.
         */
        fun cuerpo(peticion: String, tanda: List<CsvImportRow>, moneda: String): String {
            val p = cortar(ConceptMask.mask(peticion.trim { it.isWhiteSpace() }), AiRequest.MAX_REQUEST)
            return buildJsonObject {
                put("peticion", p)
                put("moneda", moneda)
                put(
                    "filas",
                    buildJsonArray {
                        for (row in tanda) {
                            val d = row.draft ?: continue
                            add(
                                buildJsonObject {
                                    put("fila", row.line)
                                    put("fecha", d.bookedOn.toString())
                                    put("concepto", cortar(ConceptMask.mask(d.description), MAX_CONCEPTO))
                                    put("importe", d.amountMinor)
                                },
                            )
                        }
                    },
                )
            }.toString()
        }

        private fun cortar(texto: String, max: Int) =
            if (texto.codePointCount(0, texto.length) <= max) texto else texto.substring(0, texto.offsetByCodePoints(0, max))
    }
}

private fun JsonObject.prim(k: String): JsonPrimitive? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }
private fun JsonObject.bool(k: String): Boolean? = prim(k)?.takeIf { !it.isString }?.booleanOrNull
private fun JsonObject.texto(k: String): String? = prim(k)?.takeIf { it.isString }?.contentOrNull

/** Un entero que no es texto. Nulo si falta, es nulo o no es un entero. */
private fun JsonObject.entero(k: String): Long? = prim(k)?.takeIf { !it.isString }?.longOrNull
