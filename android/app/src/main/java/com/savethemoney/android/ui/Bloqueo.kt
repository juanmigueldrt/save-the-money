package com.savethemoney.android.ui

import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.edit
import com.savethemoney.android.R
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.FilaCambia
import com.savethemoney.android.ui.components.IconoGrande
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.funde
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType

/**
 * Bloqueo de la app con huella, cara o el código del dispositivo (AppLock en iOS). Se guarda sólo
 * en este dispositivo y viene apagado. Protege la pantalla, no los datos.
 * Único sitio donde vive el estado; el diálogo del sistema lo pide MainActivity.
 */
class Bloqueo {
    private var prefs: SharedPreferences? = null

    /** Lo que ha elegido la persona en Más. */
    var activo by mutableStateOf(false)
        private set
    var bloqueada by mutableStateOf(false)
        private set
    private var fueraDesde: Long? = null
    private var arranque = true
    private var autenticando = false

    /** Enlaces que llegaron con la app bloqueada: se hacen al desbloquear. */
    private val pendientes = mutableListOf<() -> Unit>()

    /** `seguro`: el dispositivo tiene código. Se llama al crear la actividad, antes de pintar nada. */
    fun load(prefs: SharedPreferences, seguro: Boolean) {
        this.prefs = prefs
        arranca(prefs.getBoolean(KEY, false), seguro)
    }

    /** Al arrancar el proceso, si está activado, la app sale ya bloqueada: no se ve nada ni un instante. */
    internal fun arranca(activo: Boolean, seguro: Boolean) {
        this.activo = activo
        if (arranque) bloqueada = activo && seguro
    }

    fun activar(on: Boolean) {
        activo = on
        if (!on) abrir()
        prefs?.edit { putBoolean(KEY, on) }
    }

    /** La app deja de verse. El diálogo del sistema no cuenta como salir. */
    fun alSalir(ahora: Long) {
        if (fueraDesde == null && !autenticando) fueraDesde = ahora
    }

    /** La app vuelve a verse. `seguro`: el dispositivo tiene código. Devuelve si hay que pedir desbloqueo. */
    fun alVolver(ahora: Long, seguro: Boolean): Boolean {
        val desde = fueraDesde
        fueraDesde = null
        val pedir = activo && seguro && (arranque || debeBloquear(true, desde, ahora))
        arranque = false
        if (pedir) bloqueada = true
        // Nunca deja fuera: si ya no hay código en el dispositivo, se abre.
        if (!seguro) abrir()
        return pedir && !autenticando
    }

    /** Hace `accion` ya, o al desbloquear si la app está bloqueada o va a bloquearse al volver. */
    fun cuandoAbierta(ahora: Long, seguro: Boolean, accion: () -> Unit) {
        if (bloqueada || debeBloquear(activo && seguro, fueraDesde, ahora)) pendientes += accion else accion()
    }

    /** Devuelve si hay que lanzar el diálogo del sistema. */
    fun empiezaAutenticar(seguro: Boolean): Boolean {
        if (!seguro) {
            abrir()
            return false
        }
        if (autenticando) return false
        autenticando = true
        return true
    }

    fun terminaAutenticar(ok: Boolean) {
        autenticando = false
        if (ok) abrir()
    }

    private fun abrir() {
        bloqueada = false
        val acciones = pendientes.toList()
        pendientes.clear()
        acciones.forEach { it() }
    }

    companion object {
        /** Tiempo fuera de la app que se perdona antes de volver a pedir desbloqueo. */
        const val GRACIA_MS = 60_000L
        private const val KEY = "bloqueo.activo"

        /** La del proceso: sobrevive a que se recree la actividad. */
        val app = Bloqueo()

        /**
         * Regla del bloqueo. `fueraDesde` nulo: no ha salido de la app. Tiempos de un reloj monótono;
         * si aun así el tiempo va hacia atrás se bloquea: ante la duda, se pide.
         */
        fun debeBloquear(activo: Boolean, fueraDesde: Long?, ahora: Long, gracia: Long = GRACIA_MS): Boolean {
            if (!activo || fueraDesde == null) return false
            val fuera = ahora - fueraDesde
            return fuera < 0 || fuera >= gracia
        }

        /** Hay PIN, patrón o contraseña: sin eso no hay huella ni cara, y el bloqueo dejaría fuera. */
        fun seguro(context: Context): Boolean = context.getSystemService(KeyguardManager::class.java).isDeviceSecure
    }
}

/** Si la ventana de la app es segura (sin capturas y tapada en recientes). Lo da MainActivity; las otras ventanas lo copian. */
val LocalPantallaSegura = staticCompositionLocalOf { false }

/**
 * Dentro de otra ventana (un diálogo): segura si lo es la de la app. Con cristal, la otra ventana pinta lo de la app desenfocado,
 * y sin esto se vería en recientes y en las capturas (ORC-532).
 */
@Composable
fun MismaPantallaSegura() {
    val ventana = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    val segura = LocalPantallaSegura.current
    SideEffect {
        if (segura) ventana.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else ventana.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}

/**
 * Tapa la app en el acto al bloquearse y se va con un fundido al desbloquear. Lo que se funde es su dibujo, no la pantalla: la app
 * ya se puede tocar y leer.
 */
@Composable
fun TapaBloqueo(bloqueada: Boolean, desbloquear: () -> Unit) {
    val dibujo = rememberGraphicsLayer()
    val tinta = remember { Animatable(0f) }
    LaunchedEffect(bloqueada) { if (bloqueada) tinta.snapTo(1f) else if (tinta.value > 0f) tinta.funde(0f, Movimiento.rapido()) }
    if (bloqueada) {
        Box(
            Modifier.fillMaxSize().drawWithContent {
                dibujo.record { this@drawWithContent.drawContent() }
                dibujo.alpha = 1f
                drawLayer(dibujo)
            },
        ) { PantallaBloqueo(desbloquear) }
    } else if (tinta.value > 0f) {
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                dibujo.alpha = tinta.value
                drawLayer(dibujo)
            },
        )
    }
}

/** La app bloqueada; el botón vuelve a lanzar el diálogo si se canceló. */
@Composable
private fun PantallaBloqueo(desbloquear: () -> Unit) {
    BackHandler {}
    Column(
        Modifier
            .fillMaxSize()
            .background(Stm.colors.surface)
            // Que no pase ningún toque a la app de debajo.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(112.dp).clip(StmShapes.completo).background(Stm.tokens.superficie), contentAlignment = Alignment.Center) { IconoGrande(Iconos.lock, 72.dp) }
        Text(stringResource(R.string.bloqueo_save_the_money_esta_bloqueada), Modifier.semantics { heading() }, style = StmType.encabezado, color = Stm.tokens.texto, textAlign = TextAlign.Center)
        Boton(stringResource(R.string.bloqueo_desbloquear), desbloquear)
    }
}

/** El interruptor del bloqueo. Apagado si el teléfono no tiene PIN, patrón ni contraseña. */
@Composable
fun FilaBloqueo() {
    val context = LocalContext.current
    val seguro = remember { Bloqueo.seguro(context) }
    val bloqueo = Bloqueo.app
    val puede = seguro || bloqueo.activo
    FilaCambia(
        stringResource(R.string.bloqueo_pedir_huella_cara_o_codigo), bloqueo.activo,
        stringResource(if (puede) R.string.bloqueo_al_abrir_y_al_volver_tras else R.string.bloqueo_configura_un_bloqueo_de_pantalla), onChange = if (puede) bloqueo::activar else null,
    )
}
