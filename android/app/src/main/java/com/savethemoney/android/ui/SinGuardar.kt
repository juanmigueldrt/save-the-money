package com.savethemoney.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.savethemoney.android.R
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.movimiento.Capa
import com.savethemoney.android.ui.movimiento.LocalCapa

/** Lo escrito en un formulario comparado con lo que había al abrirlo. */
class Cambios {
    private var alAbrir by mutableStateOf(emptyList<String>())
    private var ahora by mutableStateOf(emptyList<String>())
    private var accion by mutableStateOf<Action?>(null)
    private var dejado by mutableStateOf(false)

    /** Los de [accion] al escribir lo último. Con uno más, ya está guardado; los de antes son de otra vez que se abrió. */
    private var guardados by mutableIntStateOf(0)

    /** La hoja o el diálogo en que está. Nula si ocupa la pantalla. */
    internal var capa: Any? = null

    /** Cómo se cierra sin ser volver atrás. Nulo si es toda la pantalla. */
    internal var cierra: (() -> Unit)? = null

    /** Se está guardando sin [accion]. */
    internal var ocupado by mutableStateOf(false)

    /** Ya se ha salido de él, pero aún se ve mientras se va. */
    internal var yendose by mutableStateOf(false)

    internal val guardando: Boolean get() = ocupado || accion?.busy == true

    /** Hay algo distinto y sin guardar. Con el ✓ del botón ya está guardado. */
    val hay: Boolean get() = !dejado && ahora != alAbrir && (accion?.guardados ?: 0) == guardados

    internal fun mira(alAbrir: List<String>, ahora: List<String>, accion: Action?) {
        if (ahora != this.ahora || accion !== this.accion) {
            vuelve()
            guardados = accion?.guardados ?: 0
        }
        this.alAbrir = alAbrir
        this.ahora = ahora
        this.accion = accion
    }

    /** Lo escrito ya no cuenta: está guardado, o se ha elegido salir sin guardarlo. */
    fun deja() {
        dejado = true
    }

    internal fun vuelve() {
        dejado = false
        yendose = false
    }
}

/**
 * Pregunta antes de salir de un formulario con algo sin guardar. Es el único sitio que lo hace: por aquí pasan [Nav] y las hojas y los
 * diálogos (`Capa`). Cada formulario solo dice qué campos tiene, con [recuerdaCambios].
 */
class SinGuardar {
    private class Pregunta(val capa: Any?, val salir: () -> Unit)

    private val formularios = mutableStateListOf<Cambios>()
    private var pregunta by mutableStateOf<Pregunta?>(null)

    private fun abiertos(capa: Any?) = formularios.filter { it.hay && (capa == null || it.capa === capa) }

    /** Con [capa], solo cuentan los formularios de esa hoja o ese diálogo. */
    fun hayCambios(capa: Any? = null): Boolean = abiertos(capa).isNotEmpty()

    /** Hay un formulario a la vista, con algo escrito o sin nada. */
    val hayFormulario: Boolean get() = formularios.isNotEmpty()

    /** Los formularios de los que no se está saliendo ya. */
    internal val vivos: List<Cambios> get() = formularios.filter { !it.yendose }

    val guardando: Boolean get() = formularios.any { it.guardando }

    /** Si se guarda con la pregunta puesta, ya no hay nada que preguntar. */
    val preguntando: Boolean get() = pregunta?.let { hayCambios(it.capa) } == true

    internal fun pon(formulario: Cambios) {
        formularios += formulario
    }

    internal fun quita(formulario: Cambios) {
        formularios -= formulario
        if (!preguntando) pregunta = null
    }

    /** Hace [salir], o pregunta antes si se pierde algo. */
    fun sal(capa: Any? = null, salir: () -> Unit) {
        if (hayCambios(capa)) {
            pregunta = Pregunta(capa, salir)
        } else {
            pregunta = null
            seVan(capa, salir)
        }
    }

    private fun seVan(capa: Any?, salir: () -> Unit) {
        salir()
        formularios.forEach { if (capa == null || it.capa === capa) it.yendose = true }
    }

    /**
     * Cierra los formularios que haya a la vista, preguntando antes si se pierde algo: los de una hoja, con ella, y el de toda la
     * pantalla, con [atras]. [antes], cuando ya es seguro que se cierran.
     */
    internal fun cierraFormularios(atras: () -> Unit, antes: () -> Unit) = sal {
        antes()
        val suyos = vivos
        if (suyos.any { it.cierra == null }) atras() else suyos.forEach { f -> (f.capa as? Capa)?.cierra() ?: f.cierra?.invoke() }
    }

    /** «Seguir aquí». */
    fun sigue() {
        pregunta = null
    }

    /** «Salir». */
    fun acepta() {
        val esta = pregunta ?: return
        pregunta = null
        abiertos(esta.capa).forEach(Cambios::deja)
        seVan(esta.capa, esta.salir)
    }

    /** La hoja o el diálogo [capa] no se ha ido al cerrarlo: lo escrito sigue ahí y vuelve a contar. */
    internal fun vuelve(capa: Any) = formularios.filter { it.capa === capa }.forEach(Cambios::vuelve)

    /** Lo escrito ya está guardado o no hace falta. La pantalla que se va aún se ve un momento, y ya no tiene que preguntar. */
    fun deja() {
        pregunta = null
        formularios.forEach(Cambios::deja)
    }
}

/** El de la app. Nulo en las capturas. */
val LocalSinGuardar = staticCompositionLocalOf<SinGuardar?> { null }

/** Los campos como texto. Los espacios de los lados no cuentan, y vacío es lo mismo que nada. */
internal fun foto(campos: List<Any?>): ArrayList<String> = campos.mapTo(ArrayList()) { it?.toString().orEmpty().trim() }

/**
 * Los campos de un formulario, para preguntar antes de salir si alguno ha cambiado. Va detrás de los campos, y con todos: lo comprueba
 * `FormulariosTest`. [accion] es la que guarda. Si los campos se vuelven a llenar solos al cambiar algo, ese algo es la [clave].
 * En una hoja o un diálogo hace falta además [EnEstaCapa]. [cierra] lo quita si no es toda la pantalla, y [ocupado] dice que se está
 * guardando si no lo hace [accion].
 */
@Composable
fun recuerdaCambios(vararg campos: Any?, accion: Action? = null, clave: Any? = null, ocupado: Boolean = false, cierra: (() -> Unit)? = null): Cambios {
    val ahora = foto(campos.asList())
    // Se guarda al girar el móvil, como los campos.
    val alAbrir = rememberSaveable(clave) { ahora }
    val sinGuardar = LocalSinGuardar.current
    val cambios = remember { Cambios() }
    SideEffect {
        cambios.mira(alAbrir, ahora, accion)
        cambios.ocupado = ocupado
        cambios.cierra = cierra
    }
    DisposableEffect(sinGuardar) {
        sinGuardar?.pon(cambios)
        onDispose { sinGuardar?.quita(cambios) }
    }
    return cambios
}

/** Dentro de una hoja o un diálogo: al cerrarlo, pregunta por estos cambios. */
@Composable
fun Cambios.EnEstaCapa() {
    val esta = LocalCapa.current
    DisposableEffect(esta) {
        capa = esta
        onDispose { if (capa === esta) capa = null }
    }
}

/**
 * «¿Salir sin guardar?». En su propia ventana: lo de debajo conserva el foco, también el de TalkBack, y al seguir vuelve a donde estaba.
 * El título de la ventana es lo que TalkBack lee al abrirse.
 */
@Composable
fun PreguntaSinGuardar(sinGuardar: SinGuardar) {
    // La ventana quedaría encima de la tapa del bloqueo.
    if (!sinGuardar.preguntando || Bloqueo.app.bloqueada) return
    val titulo = stringResource(R.string.sin_guardar_salir_sin_guardar)
    val texto = stringResource(R.string.sin_guardar_se_pierde)
    Dialog(sinGuardar::sigue, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val ventana = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            ventana?.run {
                // El velo y la entrada ya los pone el diálogo.
                setDimAmount(0f)
                setWindowAnimations(0)
                setTitle("$titulo $texto")
            }
        }
        // Con cristal, esta ventana pinta la app desenfocada detrás del diálogo: segura si lo es la app.
        MismaPantallaSegura()
        Box(Modifier.fillMaxSize()) {
            DialogoConfirmar(
                titulo, texto, stringResource(R.string.sin_guardar_salir), sinGuardar::sigue, cancelar = stringResource(R.string.sin_guardar_seguir_aqui),
                onConfirm = sinGuardar::acepta,
            )
        }
    }
}
