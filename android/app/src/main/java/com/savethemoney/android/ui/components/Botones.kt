package com.savethemoney.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.movimiento.Giro
import com.savethemoney.android.ui.movimiento.Oscurece
import com.savethemoney.android.ui.movimiento.TARDA_MS
import com.savethemoney.android.ui.movimiento.TicQueSeDibuja
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.encoge
import com.savethemoney.android.ui.movimiento.recuerdaColor
import com.savethemoney.android.ui.movimiento.recuerdaPaso
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Los botones del rediseño, de 48 dp. [Tarjeta] es el redondo blanco de las cabeceras. */
enum class TipoBoton { Primario, Contraste, Secundario, Tarjeta, Texto, Destructivo }

@Composable
@ReadOnlyComposable
private fun TipoBoton.colores(): Pair<Color, Color> {
    val t = Stm.tokens
    return when (this) {
        TipoBoton.Primario -> t.acento to t.sobreAcento
        TipoBoton.Contraste -> t.contraste to t.sobreContraste
        TipoBoton.Secundario -> t.relleno to t.texto
        TipoBoton.Tarjeta -> t.superficie to t.texto
        TipoBoton.Texto -> Color.Transparent to t.texto
        TipoBoton.Destructivo -> t.errorSuave to t.error
    }
}

/** Lo que enseña un botón. */
private enum class CaraBoton { Texto, Carga, Hecho }

/**
 * Qué enseña un botón mientras corre su [accion]. Solo cambia el que se ha tocado, y ninguno de los que la comparten se puede
 * pulsar hasta que acaba.
 */
@Stable
internal class MarchaDeBoton(private val accion: Action?, private val conTecla: Boolean = false) {
    private var mio by mutableStateOf(false)
    private var cara by mutableStateOf(CaraBoton.Texto)

    val libre: Boolean get() = accion == null || !(accion.busy || (mio && accion.hecho))
    val carga: Boolean get() = cara == CaraBoton.Carga
    val hecho: Boolean get() = cara == CaraBoton.Hecho
    val clave: Any get() = cara

    /** Lo que lee TalkBack al cambiar el botón. En reposo, nada: su texto ya se lee al llegar a él. */
    fun dice(cargando: String, hecho: String): String? = when (cara) {
        CaraBoton.Texto -> null
        CaraBoton.Carga -> cargando
        CaraBoton.Hecho -> hecho
    }

    fun toca(onClick: () -> Unit) {
        onClick()
        if (accion?.busy == true) mio = true
    }

    @Composable
    internal fun Sigue() {
        if (accion == null) return
        val vibra = recuerdaVibracion()
        // Antes de mirar la fase: si falla enseguida, el botón ya es suyo y vibra.
        if (conTecla && accion.porTecla) {
            SideEffect {
                mio = true
                accion.porTecla = false
            }
        }
        val fase = when {
            !mio -> null
            accion.hecho -> CaraBoton.Hecho
            accion.busy -> CaraBoton.Carga
            else -> CaraBoton.Texto
        }
        LaunchedEffect(fase) {
            when (fase) {
                null -> Unit
                CaraBoton.Hecho -> {
                    cara = CaraBoton.Hecho
                    vibra(Vibra.Exito)
                }
                CaraBoton.Carga -> {
                    delay(TARDA_MS)
                    cara = CaraBoton.Carga
                }
                CaraBoton.Texto -> {
                    if (accion.error != null) vibra(Vibra.Error)
                    cara = CaraBoton.Texto
                    mio = false
                }
            }
        }
    }
}

@Composable
internal fun recuerdaMarcha(accion: Action?, conTecla: Boolean = false): MarchaDeBoton = remember(accion, conTecla) { MarchaDeBoton(accion, conTecla) }.also { it.Sigue() }

/** TalkBack lee [dice] una vez, cuando cambia. Una región viva lo repetiría cada vez que se mueve algo dentro, como el giro. */
@Composable
internal fun LeeAlCambiar(dice: String?) {
    val vista = LocalView.current
    LaunchedEffect(dice) {
        @Suppress("DEPRECATION")
        if (dice != null) vista.announceForAccessibility(dice)
    }
}

/** El texto de un botón o, mientras guarda, su giro y luego su ✓. */
@Composable
internal fun RowScope.CaraDeBoton(marcha: MarchaDeBoton, rotulo: String, color: Color, icono: Icono?, subrayado: Boolean = false, lineas: Int = Int.MAX_VALUE, listo: Boolean = false) = Row(
    Modifier.weight(1f, fill = false).seFunde(marcha.clave to listo),
    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    verticalAlignment = Alignment.CenterVertically,
) {
    when {
        marcha.carga -> Giro(color)
        marcha.hecho || listo -> TicQueSeDibuja(hecho = true, color, size = 20.dp, estrena = true)
        icono != null -> StmIcon(icono, color, size = 20.dp)
    }
    Text(
        rotulo, style = StmType.cuerpoFuerte, color = color, textAlign = TextAlign.Center, maxLines = lineas, overflow = TextOverflow.Ellipsis,
        textDecoration = if (subrayado) TextDecoration.Underline else null,
    )
}

/**
 * «Botón»: crece en alto si la letra grande necesita otra línea, así que el texto nunca se corta. Con [accion], mientras corre no se
 * puede pulsar: si tarda dice [cargando] y, si la acción llega a su ✓, se llena de lima y dice [hecho].
 * [conTecla] es el que hace lo mismo que «Hecho» en el teclado (ver [Action.conTecla]). [listo] dibuja un ✓ delante del texto y ya está, para lo que se hace al momento.
 */
@Composable
fun Boton(
    texto: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tipo: TipoBoton = TipoBoton.Primario,
    icono: Icono? = null,
    enabled: Boolean = true,
    accion: Action? = null,
    cargando: String = stringResource(R.string.comun_guardando),
    hecho: String = stringResource(R.string.comun_guardado),
    listo: Boolean = false,
    conTecla: Boolean = false,
) {
    val t = Stm.tokens
    val marcha = recuerdaMarcha(accion, conTecla)
    val (fondo, tintaTipo) = tipo.colores()
    val relleno by recuerdaColor(if (marcha.hecho) t.lima else fondo)
    val color = if (marcha.hecho) t.sobreLima else tintaTipo
    val apagado = recuerdaPaso(!enabled, soloTinta = true)
    val fuente = remember { MutableInteractionSource() }
    val dice = marcha.dice(cargando, hecho)
    val rotulo = dice ?: texto
    LeeAlCambiar(dice)
    Row(
        modifier.graphicsLayer { alpha = 1f - 0.6f * apagado.value }.encoge(fuente).heightIn(min = Dimens.zonaTactil).clip(StmShapes.completo)
            .drawBehind { drawRect(relleno) }
            .tap(enabled = enabled && marcha.libre, fuente = fuente, indicacion = Oscurece(StmShapes.completo, color)) { marcha.toca(onClick) }
            .padding(start = if (icono != null) 16.dp else 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) { CaraDeBoton(marcha, rotulo, color, icono, subrayado = tipo == TipoBoton.Texto, listo = listo) }
}

/**
 * «Botón de icono»: círculo de 48 dp. [descripcion] es lo que lee TalkBack. Con [fuente], quien lo lleva sabe cuándo está pulsado.
 */
@Composable
fun BotonIcono(
    icono: Icono,
    descripcion: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tipo: TipoBoton = TipoBoton.Secundario,
    enabled: Boolean = true,
    fuente: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val (fondo, color) = tipo.colores()
    val apagado = recuerdaPaso(!enabled, soloTinta = true)
    Box(
        modifier.graphicsLayer { alpha = 1f - 0.6f * apagado.value }.encoge(fuente).size(Dimens.zonaTactil).clip(StmShapes.completo).background(fondo)
            .tap(enabled = enabled, fuente = fuente, indicacion = Oscurece(StmShapes.completo, color), onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        StmIcon(icono, color, size = 20.dp, contentDescription = descripcion)
    }
}

/**
 * «−» o «+» de un número: cada toque es un paso y, si se mantiene, sigue solo. Sin [onPaso] se apaga: se ha llegado al tope.
 */
@Composable
fun BotonPaso(icono: Icono, descripcion: String, tipo: TipoBoton = TipoBoton.Secundario, onPaso: (() -> Unit)?) {
    val fuente = remember { MutableInteractionSource() }
    val vibra = recuerdaVibracion()
    val paso by rememberUpdatedState(onPaso)
    // Si ya ha seguido solo, soltar no da otro paso.
    val siguio = remember { booleanArrayOf(false) }
    val da = {
        paso?.let {
            it()
            vibra(Vibra.Seleccion)
        }
    }
    LaunchedEffect(fuente) {
        fuente.interactions.collectLatest { i ->
            if (i is PressInteraction.Press) {
                delay(MANTENER_MS)
                while (paso != null) {
                    siguio[0] = true
                    da()
                    delay(PASO_MS)
                }
            }
            // Al llegar al tope o al salirse con el dedo no hay toque que descontar.
            if (i !is PressInteraction.Release) siguio[0] = false
        }
    }
    BotonIcono(
        icono, descripcion,
        {
            if (!siguio[0]) da()
            siguio[0] = false
        },
        tipo = tipo, enabled = onPaso != null, fuente = fuente,
    )
}

private const val MANTENER_MS = 400L
private const val PASO_MS = 120L
