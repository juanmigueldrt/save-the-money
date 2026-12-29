package com.savethemoney.android.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.savethemoney.android.data.UndoStep
import com.savethemoney.android.data.registrarError
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.duracionDeAviso
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.Guardado
import com.savethemoney.android.ui.movimiento.LocalDinero
import com.savethemoney.android.ui.movimiento.Traslado
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.oLleva
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.seVa
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

/** Lo que se iba a deshacer ya no es lo que se guardó: no se toca (docs/decisiones/deshacer.md). */
class HaCambiado : Exception()

/** Parte ya se ha deshecho y lo demás ha cambiado entre la lectura y el borrado: no se puede repetir (docs/decisiones/deshacer.md). */
class DeshechoAMedias : Exception()

/**
 * «Deshacer» de lo último que se ha guardado (docs/decisiones/deshacer.md). Es de un hogar y solo está en memoria: se olvida al
 * cerrar la app, al cerrar sesión y al cambiar de hogar, y sobrevive a girar el móvil.
 */
class Deshacer {
    /** Lo hecho: qué dice el aviso y cómo se deshace, si se puede. Repetirlo después de deshecho no hace nada. */
    private class Hecho(
        @param:StringRes val texto: Int,
        val dato: String?,
        val clave: String?,
        val deshace: (suspend () -> Unit)?,
        val otro: String? = null,
        val aparta: Set<String> = emptySet(),
        /** No se hizo: el botón es «Reintentar» y lo repite. */
        val pendiente: Boolean = false,
    ) {
        var traslado: Traslado? = null
    }

    enum class Fallo {
        HaCambiado,

        /** Se ha deshecho solo una parte: lo demás ha cambiado desde entonces. No se puede repetir. */
        AMedias,
        SinConexion,

        /** No se puede, y repetirlo no lo arregla: lo dice [motivo]. */
        NoSePuede,
        Otro,
    }

    private var hecho by mutableStateOf<Hecho?>(null)

    var fallo by mutableStateOf<Fallo?>(null)
        private set

    /** Por qué no se puede, con [Fallo.NoSePuede]. */
    var motivo by mutableStateOf<String?>(null)
        private set

    /** Lo que se está deshaciendo, aunque mientras tanto se guarde otra cosa. */
    private var enMarcha by mutableStateOf<Hecho?>(null)

    /** Mientras se deshace no se puede volver a tocar. */
    val ocupado: Boolean get() = enMarcha != null

    /** De qué es lo que se está deshaciendo. */
    val deshaciendo: String? get() = enMarcha?.clave

    val hayAviso: Boolean get() = hecho != null || fallo != null

    /** Lo que dice el aviso de lo hecho. Nulo si ya no se puede deshacer. */
    val texto: Int? get() = hecho?.texto

    /** El nombre que lleva dentro [texto], si lleva alguno. */
    val dato: String? get() = hecho?.dato

    /** El segundo dato de [texto], si lleva dos. */
    val otro: String? get() = hecho?.otro

    /** Lo último no se pudo hacer, y el aviso ofrece repetirlo. */
    val pendiente: Boolean get() = hecho?.pendiente == true

    /**
     * Los cargos y movimientos que toca lo que se puede deshacer, o se está deshaciendo. Mientras tanto no se emparejan solos:
     * «Deshacer» chocaría con lo que acaba de hacer la app (ORC-490).
     */
    val apartados: Set<String> get() = hecho?.aparta.orEmpty() + enMarcha?.aparta.orEmpty()

    /** De qué es lo último, para la pantalla que lo enseña de otra manera mientras se ve el aviso. */
    val clave: String? get() = hecho?.clave

    /** false: el aviso solo cuenta lo hecho. */
    val sePuede: Boolean get() = hecho?.deshace != null

    /** El viaje que ha hecho el dinero al guardarlo: al deshacer va al revés. Se pone después de guardar. */
    var traslado: Traslado?
        get() = hecho?.traslado
        set(value) {
            hecho?.traslado = value
        }

    /** Cambia con cada guardado, para que su aviso dure lo suyo. */
    val senal: Any? get() = hecho

    /** TalkBack ya ha leído el aviso: en las demás pantallas sigue a la vista y se llega a él, pero no se vuelve a leer solo (ORC-513). */
    internal var leido = false

    /** Un guardado nuevo sustituye al anterior: solo se deshace lo último. [aparta]: ver [apartados]. */
    fun ofrece(@StringRes texto: Int, dato: String? = null, clave: String? = null, otro: String? = null, aparta: Set<String> = emptySet(), deshace: suspend () -> Unit) {
        leido = false
        fallo = null
        hecho = Hecho(texto, dato, clave, deshace, otro, aparta)
    }

    /** No se ha podido hacer, por la conexión: [texto] dice cómo queda y «Reintentar» llama a [repite]. No se va solo. */
    fun ofreceRepetir(@StringRes texto: Int, dato: String?, aparta: Set<String>, repite: suspend () -> Unit) {
        leido = false
        fallo = null
        hecho = Hecho(texto, dato, null, repite, aparta = aparta, pendiente = true)
    }

    /** No se ha podido hacer, y repetirlo no lo arregla: el aviso dice [porQue]. */
    fun noSePuede(porQue: String) {
        leido = false
        hecho = null
        motivo = porQue
        fallo = Fallo.NoSePuede
    }

    /** Lo hecho, sin «Deshacer». También sustituye a lo anterior. */
    fun avisa(@StringRes texto: Int, dato: String? = null, clave: String? = null, otro: String? = null) {
        leido = false
        fallo = null
        hecho = Hecho(texto, dato, clave, null, otro)
    }

    fun olvida() {
        hecho = null
        fallo = null
    }

    /** Termina aunque se salga de la pantalla. Si no se puede, [fallo] dice por qué; si es la conexión, se puede repetir. true si lo ha deshecho. */
    suspend fun deshace(): Boolean {
        val este = hecho ?: return false
        val quita = este.deshace ?: return false
        if (ocupado) return false
        enMarcha = este
        return escritura {
            val sale = try {
                quita()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (_: HaCambiado) {
                Fallo.HaCambiado
            } catch (_: DeshechoAMedias) {
                Fallo.AMedias
            } catch (_: AppError.MovementChanged) {
                Fallo.HaCambiado
            } catch (e: AppError.InvalidInput) {
                motivo = e.message
                Fallo.NoSePuede
            } catch (_: AppError.Network) {
                Fallo.SinConexion
            } catch (_: AppError) {
                Fallo.Otro
            } catch (e: Exception) {
                registrarError("Deshacer.deshace", e)
                Fallo.Otro
            } finally {
                enMarcha = null
            }
            // Si mientras tanto se ha guardado otra cosa, el aviso ya es de esa.
            if (hecho === este && este.pendiente) {
                // Sin conexión sigue el mismo aviso; lo demás no es de algo que se deshaga.
                when (sale) {
                    null -> hecho = null
                    Fallo.HaCambiado -> noSePuede(AppError.MovementChanged.message)
                    Fallo.NoSePuede -> noSePuede(motivo.orEmpty())
                    else -> Unit
                }
            } else if (hecho === este) {
                if (sale == null || sale == Fallo.HaCambiado || sale == Fallo.AMedias || sale == Fallo.NoSePuede) hecho = null
                if (fallo != sale) leido = false
                fallo = sale
            }
            sale == null
        }
    }
}

/**
 * Archiva o recupera algo y deja «Deshacer» preparado. [guarda] escribe otra fecha de archivo sobre la versión que recibe y devuelve
 * lo guardado; [lee] da lo que hay cargado, que tras un fallo es lo del servidor. Deshacer deja la [fecha] que tenía, y lo que otro
 * dispositivo haya cambiado no se toca.
 */
internal suspend fun <T : Any> Deshacer.archiva(cosa: T, @StringRes texto: Int, lee: () -> T?, fecha: (T) -> String?, version: (T) -> String?, guarda: suspend (T, String?) -> T) {
    val antes = fecha(cosa)
    cambia(texto, null, { guarda(cosa, if (antes == null) Instant.now().toString() else null) }, lee, { (fecha(it) == null) == (antes == null) }, version) { guarda(it, antes) }
}

/**
 * Cambia el estado de algo que ya estaba, con [guarda], y deja «Deshacer» preparado: [vuelve] escribe el de antes sobre la versión
 * guardada. [comoAntes] dice si lo que hay cargado ya está así.
 */
internal suspend fun <T : Any> Deshacer.cambia(
    @StringRes texto: Int,
    dato: String?,
    guarda: suspend () -> T,
    lee: () -> T?,
    comoAntes: (T) -> Boolean,
    version: (T) -> String?,
    vuelve: suspend (T) -> Unit,
) {
    val guardada = guarda()
    // No es algo nuevo: la fila no lleva luz.
    Guardado.olvida()
    ofrece(texto, dato) {
        try {
            vuelve(guardada)
        } catch (e: AppError) {
            // El modelo ha vuelto a leer: puede que se guardara y se perdiera la respuesta, o que lo cambiara otro dispositivo.
            val hay = lee()
            when (UndoStep.changed(version(guardada), hay != null, hay?.let(version), hay != null && comoAntes(hay))) {
                UndoStep.Done -> Unit
                UndoStep.Changed -> throw HaCambiado()
                // El servidor dice que ha cambiado y lo cargado sigue igual: tampoco se ha podido leer. No se sabe qué hay, y puede
                // que ya esté deshecho: «Reintentar» lo vuelve a mirar.
                UndoStep.Undo -> throw if (e is AppError.MovementChanged) AppError.Network else e
            }
        }
        Guardado.olvida()
    }
}

/** El «Deshacer» del hogar abierto; nulo si no hay ninguno. */
val LocalDeshacer = staticCompositionLocalOf<Deshacer?> { null }

/** Lo que tiene que seguir el aviso en una pantalla para darlo por leído: más que el ✓ de un formulario que se cierra. */
private const val LEIDO_MS = 1_500L

/** El aviso de lo último que se ha guardado. Si no hay conexión para deshacerlo no se va solo. */
@Composable
fun AvisoDeshacer(deshacer: Deshacer) {
    val scope = rememberCoroutineScope()
    val vibra = recuerdaVibracion()
    val fallo = deshacer.fallo
    val duracion = duracionDeAviso(conBoton = fallo == null && deshacer.sePuede)
    LaunchedEffect(deshacer.senal, fallo, deshacer.ocupado) {
        if (deshacer.ocupado || deshacer.pendiente || fallo == Deshacer.Fallo.SinConexion || fallo == Deshacer.Fallo.Otro) return@LaunchedEffect
        delay(duracion)
        deshacer.olvida()
    }
    // Lo lee la primera pantalla en la que se queda un momento: la del formulario se cierra enseguida y puede cortarlo.
    val seVa = seVa()
    val lee = remember(deshacer.senal, fallo) { !deshacer.leido }
    LaunchedEffect(deshacer.senal, fallo, seVa) {
        if (seVa) return@LaunchedEffect
        delay(LEIDO_MS)
        deshacer.leido = true
    }
    val dinero = LocalDinero.current
    val toca: () -> Unit = {
        // El aviso se va al deshacer, y la ficha tiene que llegar.
        if (!deshacer.ocupado) {
            (dinero?.scope ?: scope).launch {
                val vuelta = deshacer.traslado?.alReves()
                val bien = if (vuelta == null) deshacer.deshace() else dinero.oLleva(vuelta, bien = { it }) { deshacer.deshace() }
                vibra(if (bien) Vibra.Leve else Vibra.Error)
            }
        }
    }
    Box(Modifier.semantics { if (lee && !seVa) liveRegion = LiveRegionMode.Polite }) {
        when (fallo) {
            null -> deshacer.texto?.let {
                val texto = stringResource(it, *listOfNotNull(deshacer.dato, deshacer.otro).toTypedArray())
                if (deshacer.pendiente) Snackbar(texto, stringResource(R.string.comun_reintentar), Iconos.wifiOff, toca)
                else if (deshacer.sePuede) Snackbar(texto, stringResource(R.string.comun_deshacer), Iconos.circleCheck, toca) else Snackbar(texto, icon = Iconos.circleCheck)
            }
            Deshacer.Fallo.HaCambiado -> Snackbar(stringResource(R.string.deshacer_ha_cambiado), icon = Iconos.circleAlert)
            Deshacer.Fallo.AMedias -> Snackbar(stringResource(R.string.deshacer_a_medias), icon = Iconos.circleAlert)
            Deshacer.Fallo.NoSePuede -> Snackbar(deshacer.motivo.orEmpty(), icon = Iconos.circleAlert)
            Deshacer.Fallo.SinConexion -> Snackbar(stringResource(R.string.deshacer_sin_conexion), stringResource(R.string.comun_reintentar), Iconos.circleAlert, toca)
            Deshacer.Fallo.Otro -> Snackbar(stringResource(R.string.deshacer_no_se_ha_podido), stringResource(R.string.comun_reintentar), Iconos.circleAlert, toca)
        }
    }
}
