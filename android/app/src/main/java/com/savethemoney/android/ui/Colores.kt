package com.savethemoney.android.ui

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.ColoresCuenta
import com.savethemoney.android.data.ParejaGuardada
import com.savethemoney.android.ui.theme.Pareja
import kotlinx.coroutines.CancellationException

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
 */
class ColoresModel(private val cuenta: ColoresCuenta, private val almacen: AlmacenColores) {
    /** La que pinta la app. Al abrir, la que se veía antes de cerrar, para no enseñar otra hasta que llegue la de la cuenta. */
    var pareja by mutableStateOf(almacen.alAbrir ?: Pareja.Original)
        private set

    /** El último cambio no ha llegado al servidor por falta de conexión: se ve aquí y se guarda al volver. */
    var sinGuardar by mutableStateOf(false)
        private set

    private var usuario: String? = null

    private fun pinta(usuario: String, nueva: Pareja) {
        pareja = nueva
        almacen.recuerda(usuario, nueva)
        almacen.alAbrir = nueva
    }

    /**
     * Al cargar el perfil de [usuario], al entrar y al volver a la app: trae la de la cuenta, que puede haber cambiado en otro
     * dispositivo. Si esta cuenta cambió la suya aquí sin conexión, la sube antes: es la última. Nunca lanza.
     */
    suspend fun carga(usuario: String) {
        if (usuario != this.usuario) {
            this.usuario = usuario
            // Otra cuenta en el mismo móvil: la suya, no la de la anterior.
            pinta(usuario, almacen.ultima(usuario) ?: Pareja.Original)
        }
        sinGuardar = almacen.pendiente(usuario)
        if (sinGuardar && sube(usuario, pareja)) return
        val leida = try {
            cuenta.leerPareja()
        } catch (e: CancellationException) {
            throw e
        } catch (_: AppError) {
            // Sin red (o cualquier otro fallo al leer): se queda la última que se supo de esta cuenta.
            return
        }
        if (this.usuario != usuario || almacen.pendiente(usuario)) return
        pinta(usuario, if (leida is ParejaGuardada.Valor) parejaDe(leida.clave) else Pareja.Original)
    }

    /**
     * Al tocar una pareja: la app cambia ya, sin botón de guardar. Sin conexión se queda y sube al volver. Si el servidor no la
     * acepta, vuelve la de antes y lanza el error, para decirlo.
     */
    suspend fun elige(nueva: Pareja) {
        val quien = usuario ?: return
        val antes = pareja
        if (nueva == antes) return
        pinta(quien, nueva)
        almacen.pendiente(quien, true)
        try {
            sube(quien, nueva, lanza = true)
        } catch (e: AppError) {
            if (usuario == quien && pareja == nueva) pinta(quien, antes)
            throw e
        }
    }

    /** Si ha llegado al servidor. Sin red, queda pendiente; si el servidor no la acepta, se olvida y lanza solo con [lanza]. */
    private suspend fun sube(quien: String, p: Pareja, lanza: Boolean = false): Boolean {
        try {
            cuenta.guardarPareja(p.clave)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AppError) {
            if (e == AppError.Network) {
                if (usuario == quien) sinGuardar = true
                return false
            }
            // Rechazada (o la base aún no tiene la columna): no tiene sentido repetirla.
            if (pareja == p || usuario != quien) almacen.pendiente(quien, false)
            if (usuario == quien) sinGuardar = false
            if (lanza) throw e
            return false
        }
        // Si mientras tanto se eligió otra, esa sigue pendiente.
        if (usuario != quien || pareja == p) {
            almacen.pendiente(quien, false)
            if (usuario == quien) sinGuardar = false
        }
        return true
    }

    /** Al salir de la cuenta en este móvil: sin sesión, «Original». Lo de cada cuenta se recuerda para cuando vuelva. */
    fun alSalir() {
        usuario = null
        pareja = Pareja.Original
        sinGuardar = false
        almacen.alAbrir = null
    }
}
