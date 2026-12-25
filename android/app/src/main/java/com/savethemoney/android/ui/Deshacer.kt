package com.savethemoney.android.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.savethemoney.android.R
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.registrarError
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.duracionDeAviso
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.Guardado
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Lo que se iba a deshacer ya no es lo que se guardó: no se toca (docs/decisiones/deshacer.md). */
class HaCambiado : Exception()

/**
 * «Deshacer» de lo último que se ha guardado (docs/decisiones/deshacer.md). Es de un hogar y solo está en memoria: se olvida al
 * cerrar la app, al cerrar sesión y al cambiar de hogar, y sobrevive a girar el móvil.
 */
class Deshacer {
    /** Lo hecho: qué dice el aviso y cómo se deshace. Repetirlo después de deshecho no hace nada. */
    private class Hecho(@param:StringRes val texto: Int, val deshace: suspend () -> Unit) {
        var avisado = false
    }

    enum class Fallo { HaCambiado, SinConexion, Otro }

    private var hecho by mutableStateOf<Hecho?>(null)

    var fallo by mutableStateOf<Fallo?>(null)
        private set

    /** Mientras se deshace no se puede volver a tocar. */
    var ocupado by mutableStateOf(false)
        private set

    val hayAviso: Boolean get() = hecho != null || fallo != null

    /** Lo que dice el aviso de lo hecho. Nulo si ya no se puede deshacer. */
    val texto: Int? get() = hecho?.texto

    /** Cambia con cada guardado, para que su aviso dure lo suyo. */
    val senal: Any? get() = hecho

    /** true la primera vez que sale el aviso de lo último: al girar el móvil sigue siendo el mismo. */
    internal fun estrena(): Boolean = hecho?.let { !it.avisado.also { _ -> hecho?.avisado = true } } ?: false

    /** Un guardado nuevo sustituye al anterior: solo se deshace lo último. */
    fun ofrece(@StringRes texto: Int, deshace: suspend () -> Unit) {
        fallo = null
        hecho = Hecho(texto, deshace)
    }

    fun olvida() {
        hecho = null
        fallo = null
    }

    /** Termina aunque se salga de la pantalla. Si no se puede, [fallo] dice por qué; si es la conexión, se puede repetir. true si lo ha deshecho. */
    suspend fun deshace(): Boolean {
        val este = hecho ?: return false
        if (ocupado) return false
        ocupado = true
        return escritura {
            val sale = try {
                este.deshace()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (_: HaCambiado) {
                Fallo.HaCambiado
            } catch (_: AppError.Network) {
                Fallo.SinConexion
            } catch (_: AppError) {
                Fallo.Otro
            } catch (e: Exception) {
                registrarError("Deshacer.deshace", e)
                Fallo.Otro
            } finally {
                ocupado = false
            }
            // Si mientras tanto se ha guardado otra cosa, el aviso ya es de esa.
            if (hecho === este) {
                if (sale == null || sale == Fallo.HaCambiado) hecho = null
                fallo = sale
            }
            sale == null
        }
    }
}

/**
 * Archiva o recupera algo y deja «Deshacer» preparado. [guarda] pone o quita la fecha sobre la versión que recibe; [lee] da lo
 * último que hay cargado, que tras un fallo es lo que hay en el servidor. Lo que otro dispositivo haya cambiado no se toca.
 */
internal suspend fun <T : Any> Deshacer.archiva(
    cosa: T,
    @StringRes texto: Int,
    lee: () -> T?,
    archivada: (T) -> Boolean,
    version: (T) -> String?,
    guarda: suspend (T, Boolean) -> Unit,
) {
    val estaba = archivada(cosa)
    guarda(cosa, !estaba)
    // Archivar no es guardar algo nuevo: la fila no lleva luz.
    Guardado.olvida()
    val guardada = lee() ?: return olvida()
    ofrece(texto) {
        val ahora = lee() ?: throw HaCambiado()
        if (archivada(ahora) == estaba) return@ofrece
        if (version(ahora) != version(guardada)) throw HaCambiado()
        try {
            guarda(guardada, estaba)
        } catch (e: AppError) {
            // El modelo ha vuelto a leer: puede que se guardara y se perdiera la respuesta, o que lo cambiara otro dispositivo.
            val hay = lee() ?: throw HaCambiado()
            if (archivada(hay) != estaba) throw if (e is AppError.MovementChanged || version(hay) != version(guardada)) HaCambiado() else e
        }
        Guardado.olvida()
    }
}

/** El «Deshacer» del hogar abierto; nulo si no hay ninguno. */
val LocalDeshacer = staticCompositionLocalOf<Deshacer?> { null }

/** El aviso de lo último que se ha guardado. Si no hay conexión para deshacerlo no se va solo. */
@Composable
fun AvisoDeshacer(deshacer: Deshacer) {
    val scope = rememberCoroutineScope()
    val vibra = recuerdaVibracion()
    val fallo = deshacer.fallo
    val duracion = duracionDeAviso(conBoton = fallo == null)
    LaunchedEffect(deshacer.senal, fallo, deshacer.ocupado) {
        if (deshacer.ocupado || fallo == Deshacer.Fallo.SinConexion || fallo == Deshacer.Fallo.Otro) return@LaunchedEffect
        delay(duracion)
        deshacer.olvida()
    }
    val toca = {
        scope.launch { vibra(if (deshacer.deshace()) Vibra.Leve else Vibra.Error) }
        Unit
    }
    Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        when (fallo) {
            null -> deshacer.texto?.let { Snackbar(stringResource(it), stringResource(R.string.comun_deshacer), Iconos.circleCheck, toca) }
            Deshacer.Fallo.HaCambiado -> Snackbar(stringResource(R.string.deshacer_ha_cambiado), icon = Iconos.circleAlert)
            Deshacer.Fallo.SinConexion -> Snackbar(stringResource(R.string.deshacer_sin_conexion), stringResource(R.string.comun_reintentar), Iconos.circleAlert, toca)
            Deshacer.Fallo.Otro -> Snackbar(stringResource(R.string.deshacer_no_se_ha_podido), stringResource(R.string.comun_reintentar), Iconos.circleAlert, toca)
        }
    }
}
