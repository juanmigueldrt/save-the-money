package com.savethemoney.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.savethemoney.android.data.AiAnswer
import com.savethemoney.android.data.AiFailure
import com.savethemoney.android.data.AlmacenClave
import com.savethemoney.android.data.AlmacenEnMemoria
import com.savethemoney.android.data.ClaveIa
import com.savethemoney.android.data.ClienteIa
import com.savethemoney.android.data.ClienteServidor
import com.savethemoney.android.data.CodigoIa
import com.savethemoney.android.data.Comprobacion
import com.savethemoney.android.data.CsvImportRow
import com.savethemoney.android.data.EleccionIa
import com.savethemoney.android.data.ErrorIa
import com.savethemoney.android.data.EstadoServidor
import com.savethemoney.android.data.FalloIa
import com.savethemoney.android.data.PanelIa
import com.savethemoney.android.data.Pedido
import com.savethemoney.android.data.RespuestaPanel
import com.savethemoney.android.data.TransporteIa
import com.savethemoney.android.data.TransporteServidor
import com.savethemoney.android.data.Via
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import java.time.LocalDate
import java.time.ZoneId
import javax.crypto.KeyGenerator

/** Cómo va la lectura de algo del servidor. */
sealed interface Carga<out T> {
    data object SinPedir : Carga<Nothing>

    data object Cargando : Carga<Nothing>

    /** No se ha podido leer. Nunca se enseña como «sin acceso». */
    data object NoSeSabe : Carga<Nothing>

    data class Lista<T>(val valor: T) : Carga<T>
}

/**
 * La IA de esta persona en este dispositivo (docs/decisiones/ia-al-importar.md): su propia clave de Anthropic y la
 * compartida del dueño en el servidor (ORC-550). Es de la [Session]: no depende del hogar.
 *
 * Lo que es de la cuenta (el permiso para enviar por el servidor, qué clave ha elegido y si ya ha visto el aviso) se
 * guarda en [porCuenta] con el id de la [cuenta]: otra cuenta en el mismo móvil no lo hereda, y [borra] lo quita todo
 * al cerrar sesión o borrar la cuenta. Sin [servidor] (modo demo) no se llama nunca al servidor: es como no tener acceso.
 */
class IaModel(
    private val clave: ClaveIa,
    transporte: TransporteIa,
    servidor: TransporteServidor? = null,
    private val porCuenta: AlmacenClave = AlmacenEnMemoria(),
    val zona: () -> ZoneId = ZoneId::systemDefault,
    private val hoy: () -> LocalDate = LocalDate::now,
) {
    private val cliente = ClienteIa(transporte)
    private val clienteServidor = servidor?.let { ClienteServidor(it) }

    /** Los cuatro últimos caracteres de la clave guardada («Termina en k7Qm»), o nulo si no hay. Sin cuenta, nunca hay. */
    var final by mutableStateOf<String?>(null)
        private set
    var comprobada by mutableStateOf<LocalDate?>(null)
        private set

    /** Lo último que se sabe de la cuenta: sin saldo o en su tope. Se limpia en cuanto una llamada va bien. */
    var aviso by mutableStateOf<Comprobacion?>(null)
        private set

    /** Anthropic ha dejado de aceptar la clave guardada (borrada en su consola, por ejemplo). */
    var yaNoVale by mutableStateOf(false)
        private set

    /** Ya ha dicho que sí a enviar las filas con su clave, directas a Anthropic. */
    var permiso by mutableStateOf(false)
        private set

    val guardada get() = final != null

    /** La pantalla de la clave está abierta: la actividad no deja hacer capturas ni la enseña en recientes. */
    var conClaveEnPantalla by mutableStateOf(false)

    // ---- La clave compartida (ORC-550) ----

    /**
     * El id de la cuenta con sesión. Lo pone la [Session]. Al cambiar se corta lo que se esté pidiendo (por las dos vías)
     * y lo leído de la otra cuenta se olvida; su clave propia y su permiso se quedan guardados con su id.
     *
     * Una clave guardada antes de ORC-550 no tiene cuenta: es de la primera que llega con la sesión que ya estaba abierta
     * al arrancar. Si la primera llega con usuario y contraseña ([entraOtraVez]) o no hay sesión, no se sabe de quién es y
     * se borra.
     */
    var cuenta: String? = null
        set(valor) {
            if (clave.sinDueno) clave.asigna(valor.takeIf { alArrancar })
            alArrancar = false
            if (valor == field) return
            field = valor
            cortaLoQueVa()
            clave.cuenta = valor
            leeClave()
            estado = if (clienteServidor == null) Carga.Lista(EstadoServidor.SinAcceso) else Carga.SinPedir
            panel = Carga.SinPedir
            leePorCuenta()
        }

    /** Aún no ha llegado ninguna cuenta desde que se abrió la app. */
    private var alArrancar = true

    /** Se va a entrar con usuario y contraseña: la cuenta que llegue no es la de la sesión que ya estaba. */
    fun entraOtraVez() {
        alArrancar = false
        cuenta = null
    }

    private fun leeClave() {
        final = clave.lee()?.takeLast(4)
        comprobada = clave.comprobada()
        permiso = clave.permiso
        aviso = null
        yaNoVale = false
    }

    /** Lo que dice el servidor de esta cuenta. */
    var estado by mutableStateOf<Carga<EstadoServidor>>(if (servidor == null) Carga.Lista(EstadoServidor.SinAcceso) else Carga.SinPedir)
        private set

    /** El panel del dueño. */
    var panel by mutableStateOf<Carga<PanelIa>>(Carga.SinPedir)
        private set

    /** Ya ha dicho que sí a enviar las filas por el servidor. Distinto de [permiso]: las filas pasan por otro sitio. */
    var permisoServidor by mutableStateOf(false)
        private set

    /** Lo que ha elegido en «Qué clave se usa». Nulo: aún no ha elegido. */
    var eleccion by mutableStateOf<EleccionIa?>(null)
        private set

    /**
     * La última vez que se leyó el estado de esta cuenta tenía acceso. Si ahora no se puede leer, solo entonces se habla de
     * «tu gasto»: a quien no lo tiene no se le da a entender que existe una clave compartida.
     */
    var teniaAcceso by mutableStateOf(false)
        private set

    /** Ya ha cerrado la pantalla con el aviso «Ya puedes usar la IA sin tu clave». */
    var avisoVisto by mutableStateOf(false)
        private set

    /** El estado, si se sabe. */
    val conAcceso get() = (estado as? Carga.Lista)?.valor as? EstadoServidor.ConAcceso

    /** Por dónde va lo que se pide ahora. */
    val via: Via get() = Via.de((estado as? Carga.Lista)?.valor, guardada, eleccion)

    private fun leePorCuenta() {
        val c = cuenta
        permisoServidor = c != null && porCuenta.lee("$PERMISO$c") == "si"
        eleccion = c?.let { porCuenta.lee("$ELECCION$it") }?.let { e -> EleccionIa.entries.firstOrNull { it.name == e } }
        avisoVisto = c != null && porCuenta.lee("$AVISO$c") == "si"
        teniaAcceso = c != null && porCuenta.lee("$TENIA$c") == "si"
    }

    fun cambiaPermisoServidor(si: Boolean) {
        val c = cuenta ?: return
        porCuenta.pon("$PERMISO$c", if (si) "si" else "no")
        permisoServidor = si
    }

    /** Elige con qué clave se pide. Solo lo cambia la persona: nunca se cambia solo. */
    fun elige(e: EleccionIa) {
        val c = cuenta ?: return
        porCuenta.pon("$ELECCION$c", e.name)
        eleccion = e
        marcaAvisoVisto()
    }

    /** Ha cerrado la pantalla con el aviso azul: no vuelve a salir. */
    fun marcaAvisoVisto() {
        val c = cuenta ?: return
        porCuenta.pon("$AVISO$c", "si")
        avisoVisto = true
    }

    /** Cambia con cada cuenta y con cada lectura: una respuesta vieja no pisa otra más nueva. */
    @Volatile
    private var vueltaServidor = 0
    private var vueltaEstado = 0
    private var vueltaPanel = 0

    /** Lee el estado del servidor. Lo que llega tarde (de otra cuenta, o de una lectura anterior) no cambia nada. */
    suspend fun cargaEstado() {
        val c = clienteServidor ?: return
        val mia = ++vueltaEstado
        val deCuenta = vueltaServidor
        if (estado !is Carga.Lista) estado = Carga.Cargando
        val leido = c.estado()
        if (mia != vueltaEstado || deCuenta != vueltaServidor) return
        estado = leido?.let { Carga.Lista(it) } ?: Carga.NoSeSabe
        if (leido != null) {
            teniaAcceso = leido is EstadoServidor.ConAcceso
            cuenta?.let { porCuenta.pon("$TENIA$it", if (teniaAcceso) "si" else "no") }
        }
    }

    /** Lee el panel del dueño. Si no lo es, el servidor no lo da: «No podemos cargar los accesos». */
    suspend fun cargaPanel() {
        val c = clienteServidor ?: return
        val mia = ++vueltaPanel
        val deCuenta = vueltaServidor
        if (panel !is Carga.Lista) panel = Carga.Cargando
        val leido = c.panel()
        if (mia != vueltaPanel || deCuenta != vueltaServidor) return
        panel = leido?.let { Carga.Lista(it) } ?: Carga.NoSeSabe
    }

    suspend fun darAcceso(usuario: String, topeCentimos: Long): RespuestaPanel = trasCambio(clienteServidor?.darAcceso(usuario, topeCentimos))

    suspend fun cambiarLimite(id: String, topeCentimos: Long): RespuestaPanel = trasCambio(clienteServidor?.cambiarLimite(id, topeCentimos))

    suspend fun quitarAcceso(id: String): RespuestaPanel = trasCambio(clienteServidor?.quitarAcceso(id))

    private suspend fun trasCambio(r: RespuestaPanel?): RespuestaPanel {
        if (r == RespuestaPanel.Hecho) cargaPanel()
        return r ?: RespuestaPanel.NoSeHaPodido
    }

    /**
     * Enciende o apaga la clave para todos, al momento. Si no se puede, el interruptor vuelve a su sitio y devuelve false.
     */
    suspend fun interruptor(activa: Boolean): Boolean {
        // Un segundo toque mientras va el primero no hace nada: si fallaran en otro orden, se quedaría al revés.
        if (cambiandoInterruptor) return true
        val actual = (panel as? Carga.Lista)?.valor ?: return false
        val deCuenta = vueltaServidor
        cambiandoInterruptor = true
        try {
            panel = Carga.Lista(actual.copy(activa = activa))
            val dicho = clienteServidor?.interruptor(activa)
            // Ha entrado otra cuenta: su panel ya es el suyo y no se toca.
            if (deCuenta != vueltaServidor) return dicho == activa
            if (dicho != activa) {
                (panel as? Carga.Lista)?.valor?.let { panel = Carga.Lista(it.copy(activa = !activa)) }
                return false
            }
            return true
        } finally {
            cambiandoInterruptor = false
        }
    }

    /** Va una llamada de [interruptor]: el interruptor no acepta otro toque. */
    var cambiandoInterruptor by mutableStateOf(false)
        private set

    // ---- La clave propia ----

    /** Comprueba [texto] con Anthropic y, si la acepta (aunque no haya saldo), la guarda. */
    suspend fun comprueba(texto: String): Pair<Comprobacion?, FalloIa?> = mientrasValga {
        val limpia = texto.trim()
        val (resultado, fallo) = cliente.comprueba(limpia)
        sigueValiendo(it)
        if (resultado != null && resultado != Comprobacion.Mala) {
            if (!clave.guarda(limpia, hoy())) return@mientrasValga null to FalloIa.DeLaApi(AiFailure.Rejected)
            final = limpia.takeLast(4)
            comprobada = clave.comprobada()
            aviso = resultado.takeIf { it != Comprobacion.Buena }
            yaNoVale = false
            // Al guardarla se pasa a usar la suya: la ha puesto ella.
            if (cuenta != null) elige(EleccionIa.Propia)
        }
        resultado to fallo
    }

    /** «Volver a comprobar» tras añadir saldo: la clave guardada, otra vez. */
    suspend fun vuelveAComprobar(): Pair<Comprobacion?, FalloIa?> {
        val k = clave.lee() ?: return Comprobacion.Mala to null
        return comprueba(k)
    }

    fun cambiaPermiso(si: Boolean) {
        clave.permiso = si
        permiso = si
    }

    /** Cambia con cada [quitaClave] y cada cuenta: lo que se pidió con la clave de antes no cambia nada al llegar. */
    @Volatile
    private var vuelta = 0

    /**
     * La cuenta (y la clave) con la que se pide algo, tomada al pedirlo. Lo pedido queda atado a ella aunque salga más tarde
     * (esperando a que se suelte otra petición): si entretanto se cierra sesión, entra otra cuenta o se quita la clave, no
     * sale nada.
     */
    class Turno internal constructor(internal val propia: Int, internal val servidor: Int)

    fun turno() = Turno(vuelta, vueltaServidor)

    /**
     * Una petición de la pantalla por [via], desde que se pide: quitar la clave o cambiar de cuenta la corta también mientras
     * espera a que se suelte otra, sin dejarla en «Pensando».
     */
    fun ata(trabajo: Job, via: Via) {
        val donde = when (via) {
            Via.Propia -> enMarcha
            Via.Compartida -> enServidor
            else -> return
        }
        synchronized(donde) { donde += trabajo }
        trabajo.invokeOnCompletion { synchronized(donde) { donde -= trabajo } }
    }

    /** Las llamadas en marcha con la clave propia, para cortarlas en [quitaClave]. */
    private val enMarcha = mutableSetOf<Job>()

    /**
     * Corre [bloque] (que recibe la vuelta en la que empezó) de forma que [quitaClave] lo corte: cancela la corrutina que
     * llama y, si algo llega igual, [sigueValiendo] lo para antes de tocar nada.
     */
    private suspend fun <T> mientrasValga(mia: Int = vuelta, bloque: suspend (Int) -> T): T {
        val job = currentCoroutineContext()[Job]
        job?.let { synchronized(enMarcha) { enMarcha += it } }
        try {
            return bloque(mia)
        } finally {
            job?.let { synchronized(enMarcha) { enMarcha -= it } }
        }
    }

    private fun sigueValiendo(vueltaDeLaLlamada: Int) {
        if (vueltaDeLaLlamada != vuelta) throw CancellationException("La clave se ha quitado")
    }

    /**
     * «Quitar» la clave propia: la clave, su día, su permiso y los avisos, y corta lo que se esté pidiendo o comprobando
     * con ella. Con acceso, la IA pasa a usar la compartida; sin acceso, deja de funcionar en este dispositivo.
     */
    fun quitaClave() {
        cortaPropia()
        clave.borra()
        final = null
        comprobada = null
        aviso = null
        yaNoVale = false
        permiso = false
        // Sin clave no hay nada que elegir: con acceso va por la compartida; sin él, como siempre.
        cuenta?.let { porCuenta.pon("$ELECCION$it", "") }
        eleccion = null
    }

    private fun cortaPropia() {
        vuelta++
        synchronized(enMarcha) { enMarcha.toList().also { enMarcha.clear() } }.forEach { it.cancel() }
    }

    /** Lo que va por las dos vías: al cambiar de cuenta, al cerrar sesión y al borrar la cuenta. */
    private fun cortaLoQueVa() {
        cortaPropia()
        vueltaServidor++
        synchronized(enServidor) { enServidor.toList().also { enServidor.clear() } }.forEach { it.cancel() }
    }

    /** Las llamadas en marcha por la compartida, para cortarlas al cambiar de cuenta. */
    private val enServidor = mutableSetOf<Job>()

    /** Al cerrar sesión o borrar la cuenta: la clave propia y todo lo de la compartida, de todas las cuentas. */
    fun borra() {
        quitaClave()
        cortaLoQueVa()
        clave.borraTodas()
        porCuenta.borraTodo()
        cuenta = null
        permisoServidor = false
        eleccion = null
        avisoVisto = false
        teniaAcceso = false
    }

    /**
     * Pide [peticion] sobre [filas] por [via]. Con la propia, sin clave es como si no la aceptara. Por la compartida, sin
     * servidor (modo demo) no sale nada; y si el servidor dice que ya no tiene acceso, se apunta para que la pantalla lo
     * sepa (sin pasarse a la clave propia).
     */
    suspend fun pide(
        peticion: String,
        filas: List<CsvImportRow>,
        moneda: String,
        via: Via,
        turno: Turno = turno(),
        mirada: (AiAnswer, List<Int>) -> Unit = { _, _ -> },
        avance: (Int, Int) -> Unit,
    ): Pedido = when (via) {
        Via.Propia -> pidePropia(peticion, filas, moneda, turno.propia, mirada, avance)
        Via.Compartida -> pideServidor(peticion, filas, moneda, turno.servidor, mirada, avance)
        // Sin vía no se llama a nadie: ni al servidor ni, sobre todo, con la clave de la persona.
        else -> Pedido(null, FalloIa.DelServidor(ErrorIa(if (via == Via.Retirada) CodigoIa.SinAutorizar else CodigoIa.IaNoDisponible)), filas.filter { it.draft != null }.map { it.line })
    }

    /**
     * Por la compartida. Aquí y no solo en la pantalla: no sale nada sin el permiso de esta cuenta para el servidor ni si
     * ahora mismo no se sabe que tiene acceso. Cada tanda mira antes de salir que la cuenta sigue siendo la misma: al
     * cerrar sesión o entrar otra, se corta y ninguna tanda sale con el token de la otra.
     */
    private suspend fun pideServidor(peticion: String, filas: List<CsvImportRow>, moneda: String, deCuenta: Int, mirada: (AiAnswer, List<Int>) -> Unit, avance: (Int, Int) -> Unit): Pedido {
        // Pedida con otra cuenta (o antes de cerrar sesión): no sale con el token de esta.
        if (deCuenta != vueltaServidor) throw CancellationException("Ya no es la misma cuenta")
        val todas = filas.filter { it.draft != null }.map { it.line }
        val c = clienteServidor ?: return Pedido(null, FalloIa.DelServidor(ErrorIa(CodigoIa.SinAutorizar)), todas)
        if (!permisoServidor || via != Via.Compartida) return Pedido(null, FalloIa.DelServidor(ErrorIa(CodigoIa.IaNoDisponible)), todas)
        val job = currentCoroutineContext()[Job]
        job?.let { synchronized(enServidor) { enServidor += it } }
        val pedido = try {
            c.pide(peticion, filas, moneda, mirada = { a, l -> if (deCuenta == vueltaServidor) mirada(a, l) }, avance = avance, sigue = { deCuenta == vueltaServidor })
        } finally {
            job?.let { synchronized(enServidor) { enServidor -= it } }
        }
        if (deCuenta != vueltaServidor) throw CancellationException("Otra cuenta")
        run {
            val codigo = (pedido.fallo as? FalloIa.DelServidor)?.error?.codigo
            // Lo que ha dicho la función vale más que lo leído al abrir: se vuelve a leer el estado.
            if (codigo == CodigoIa.SinAutorizar || codigo == CodigoIa.IaDesactivada || codigo == CodigoIa.LimitePersona || codigo == CodigoIa.LimiteTotal) {
                cargaEstado()
            }
        }
        return pedido
    }

    private suspend fun pidePropia(peticion: String, filas: List<CsvImportRow>, moneda: String, desde: Int, mirada: (AiAnswer, List<Int>) -> Unit, avance: (Int, Int) -> Unit): Pedido = mientrasValga(desde) { mia ->
        // Pedida con otra cuenta o con la clave de antes: no sale con la clave de ahora.
        sigueValiendo(mia)
        val k = clave.lee() ?: return@mientrasValga Pedido(null, FalloIa.DeLaApi(AiFailure.InvalidKey), emptyList())
        val pedido = cliente.pide(k, peticion, filas, moneda, mirada = { a, l -> if (mia == vuelta) mirada(a, l) }) { tanda, tandas ->
            sigueValiendo(mia)
            avance(tanda, tandas)
        }
        sigueValiendo(mia)
        when ((pedido.fallo as? FalloIa.DeLaApi)?.fallo) {
            AiFailure.InvalidKey -> yaNoVale = true
            AiFailure.NoCredit -> aviso = Comprobacion.SinSaldo
            AiFailure.SpendCap -> aviso = Comprobacion.Tope
            else -> if (pedido.respuesta != null) {
                aviso = null
                yaNoVale = false
            }
        }
        pedido
    }

    companion object {
        /** El archivo de preferencias de lo que es de cada cuenta. Fuera de las copias, como el de la clave. */
        const val ARCHIVO_CUENTA = "ia_cuenta"
        private const val PERMISO = "permiso_servidor."
        private const val ELECCION = "eleccion."
        private const val AVISO = "aviso_visto."
        private const val TENIA = "tenia_acceso."

        /** Sin Keystore ni preferencias ni servidor: modo demo y pruebas. La clave se pierde al cerrar la app. */
        fun enMemoria(transporte: TransporteIa = TransporteIa { _, _ -> error("sin red") }, servidor: TransporteServidor? = null): IaModel {
            val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            return IaModel(ClaveIa(AlmacenEnMemoria()) { aes }, transporte, servidor)
        }
    }
}
