package com.savethemoney.android.ui

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.ColoresCuenta
import com.savethemoney.android.data.ParejaGuardada
import com.savethemoney.android.data.rechazoDefinitivo
import com.savethemoney.android.ui.theme.Pareja
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** La pareja de esa clave; una que no se conoce, o ninguna, es «Original». */
fun parejaDe(clave: String?): Pareja = Pareja.entries.firstOrNull { it.clave == clave } ?: Pareja.Original

/** Lo que el móvil recuerda de la pareja de colores, para abrir sin ver otra un instante y para guardar sin conexión. */
interface AlmacenColores {
    /** La que se veía con sesión al cerrar la app; nula si se salió de la cuenta. */
    var alAbrir: Pareja?

    /** La última que se supo de esa cuenta. */
    fun ultima(usuario: String): Pareja?
    fun recuerda(usuario: String, pareja: Pareja)

    /** Si esa cuenta la cambió en este móvil y aún no ha llegado al servidor. */
    fun pendiente(usuario: String): Boolean
    fun pendiente(usuario: String, si: Boolean)
}

/** [AlmacenColores] en las preferencias del móvil. */
class AlmacenColoresEnAjustes(private val ajustes: SharedPreferences) : AlmacenColores {
    override var alAbrir: Pareja?
        get() = ajustes.getString("pareja", null)?.let(::parejaDe)
        set(p) = ajustes.edit { if (p == null) remove("pareja") else putString("pareja", p.clave) }

    override fun ultima(usuario: String) = ajustes.getString("pareja.$usuario", null)?.let(::parejaDe)
    override fun recuerda(usuario: String, pareja: Pareja) = ajustes.edit { putString("pareja.$usuario", pareja.clave) }
    override fun pendiente(usuario: String) = ajustes.getBoolean("pareja_pendiente.$usuario", false)
    override fun pendiente(usuario: String, si: Boolean) = ajustes.edit { putBoolean("pareja_pendiente.$usuario", si) }
}

/** [AlmacenColores] que se pierde al cerrar: modo demo, capturas y pruebas. */
class AlmacenColoresEnMemoria : AlmacenColores {
    override var alAbrir: Pareja? = null
    private val ultimas = mutableMapOf<String, Pareja>()
    private val pendientes = mutableSetOf<String>()
    override fun ultima(usuario: String) = ultimas[usuario]
    override fun recuerda(usuario: String, pareja: Pareja) {
        ultimas[usuario] = pareja
    }
    override fun pendiente(usuario: String) = usuario in pendientes
    override fun pendiente(usuario: String, si: Boolean) {
        if (si) pendientes += usuario else pendientes -= usuario
    }
}

/**
 * La pareja de colores de quien tiene la sesión (ORC-529). Se guarda en su cuenta, como el tema, así sale igual en el móvil y en
 * el Mac. Sin sesión, «Original». Cambia la app entera al momento; sin conexión se queda en este móvil y sube al volver, y si hay dos
 * cambios vale el último. Las reglas están en la página «Móvil · Colores» del diseño.
 *
 * Lee y escribe en [scope], que no es el de ninguna pantalla: un guardado termina aunque se salga de ella, y nadie espera por los
 * colores. Todo corre en el hilo de [scope] (el principal en la app), así que el estado no necesita cerrojos.
 */
class ColoresModel(private val cuenta: ColoresCuenta, private val almacen: AlmacenColores, private val scope: CoroutineScope) {
    /** La que pinta la app. Al abrir, la que se veía antes de cerrar, para no enseñar otra hasta que llegue la de la cuenta. */
    var pareja by mutableStateOf(almacen.alAbrir ?: Pareja.Original)
        private set

    /** El último cambio no ha llegado al servidor: se ve aquí y se guarda al volver. */
    var sinGuardar by mutableStateOf(false)
        private set

    /** El servidor no aceptó el último cambio y volvió la de antes. Lo enseña la pantalla y lo borra con [olvidaRechazo]. */
    var rechazo by mutableStateOf<AppError?>(null)
        private set

    private var usuario: String? = null

    /** La que tiene el servidor de esta cuenta, si se sabe: la que vuelve si rechaza un cambio. */
    private var confirmada: Pareja? = null

    /** Los cambios de cada cuenta: suben con cada elección. Una lectura que empezó antes de un cambio ya no pinta. */
    private val cambios = mutableMapOf<String, Int>()
    private fun cambiosDe(quien: String) = cambios[quien] ?: 0

    private var lectura: Job? = null

    /** Una escritura por cuenta: la que sigue en marcha de otra cuenta no frena a la de quien entra. */
    private val escrituras = mutableMapOf<String, Job>()

    private fun pinta(quien: String, nueva: Pareja) {
        almacen.recuerda(quien, nueva)
        if (usuario != quien) return
        pareja = nueva
        almacen.alAbrir = nueva
    }

    /**
     * Al cargar el perfil de [usuario], al entrar y al volver a la app: trae la de la cuenta, que puede haber cambiado en otro
     * dispositivo. Si esta cuenta cambió la suya aquí sin guardarla, la sube en su lugar: es la última. No espera ni lanza.
     */
    fun carga(usuario: String) {
        if (usuario != this.usuario) {
            this.usuario = usuario
            confirmada = null
            rechazo = null
            lectura?.cancel()
            // Otra cuenta en el mismo móvil: la suya, no la de la anterior.
            pinta(usuario, almacen.ultima(usuario) ?: Pareja.Original)
        }
        sinGuardar = almacen.pendiente(usuario)
        if (sinGuardar) sube(usuario) else lee(usuario)
    }

    private fun lee(usuario: String) {
        if (lectura?.isActive == true) return
        val desde = cambiosDe(usuario)
        lectura = scope.launch {
            val leida = try {
                cuenta.leerPareja()
            } catch (e: CancellationException) {
                throw e
            } catch (_: AppError) {
                // Sin red (o cualquier otro fallo al leer): se queda la última que se supo de esta cuenta.
                return@launch
            }
            if (this@ColoresModel.usuario != usuario || cambiosDe(usuario) != desde || almacen.pendiente(usuario)) return@launch
            val enLaCuenta = if (leida is ParejaGuardada.Valor) parejaDe(leida.clave) else Pareja.Original
            confirmada = enLaCuenta
            pinta(usuario, enLaCuenta)
        }
    }

    /** Al tocar una pareja: la app cambia ya, sin botón de guardar, y se sube por detrás. No espera. */
    fun elige(nueva: Pareja) {
        val quien = usuario ?: return
        if (nueva == pareja) return
        cambios[quien] = cambiosDe(quien) + 1
        rechazo = null
        pinta(quien, nueva)
        almacen.pendiente(quien, true)
        sube(quien)
    }

    fun olvidaRechazo() {
        rechazo = null
    }

    /**
     * Sube lo pendiente de [quien], de una escritura en una: si ya hay una en marcha, al acabar sube lo último elegido. Si no
     * llega (sin red, un fallo pasajero), sigue pendiente para la próxima [carga]. Si el servidor no lo va a aceptar nunca, se
     * olvida y vuelve la de antes.
     */
    private fun sube(quien: String) {
        if (escrituras[quien]?.isActive == true) return
        escrituras[quien] = scope.launch {
            // Rechazado sin saber qué tiene la cuenta: se pregunta al acabar.
            var releer = false
            // Solo con su sesión: con otra cuenta dentro, se escribiría en la fila de esa. Lo que falte sube cuando vuelva.
            while (usuario == quien && almacen.pendiente(quien)) {
                val subida = almacen.ultima(quien) ?: Pareja.Original
                val desde = cambiosDe(quien)
                val error = try {
                    cuenta.guardarPareja(subida.clave)
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: AppError) {
                    e
                }
                val esta = usuario == quien
                when {
                    error == null -> if (esta) confirmada = subida
                    error.rechazoDefinitivo -> if (cambiosDe(quien) == desde) {
                        pinta(quien, (if (esta) confirmada else null) ?: Pareja.Original)
                        if (esta) rechazo = error
                        releer = esta && confirmada == null
                    }
                    else -> {
                        if (esta) sinGuardar = true
                        return@launch
                    }
                }
                // Mientras subía se eligió otra: se sube esa. Si no, ya no queda nada, aunque entretanto haya entrado otra cuenta.
                if (cambiosDe(quien) == desde) almacen.pendiente(quien, false)
            }
            if (usuario != quien) return@launch
            sinGuardar = false
            if (releer) lee(quien)
        }
    }

    /** Al salir de la cuenta en este móvil: sin sesión, «Original». Lo de cada cuenta se recuerda para cuando vuelva. */
    fun alSalir() {
        usuario = null
        confirmada = null
        lectura?.cancel()
        pareja = Pareja.Original
        sinGuardar = false
        rechazo = null
        almacen.alAbrir = null
    }

    /** Para las pruebas: espera a que acaben la lectura y la escritura en marcha. */
    internal suspend fun espera() {
        lectura?.join()
        escrituras.values.toList().forEach { it.join() }
    }
}
