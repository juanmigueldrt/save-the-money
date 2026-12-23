package com.savethemoney.android.ui.panel

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.WidgetSize
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.delay

/** Lo que una tarjeta sabe de su sitio. [grande]: letra grande, una columna y alto libre, así que el tamaño elegido no cuenta. */
data class Marco(val size: WidgetSize, val tono: Tono, val grande: Boolean) {
    val corta: Boolean get() = size == WidgetSize.Small && !grande
}

/** Los botones de la cabecera mientras se edita. */
class Mandos(val onMenu: () -> Unit)

/**
 * El marco de una tarjeta: fondo, borde de su estado y cabecera. Al editar, lo de dentro no se toca y la cabecera lleva los
 * [mandos]; al ver, tocarla entera abre su sección con [onOpen].
 */
@Composable
fun Tarjeta(
    titulo: String,
    marco: Marco,
    modifier: Modifier = Modifier,
    mandos: Mandos? = null,
    arrastrando: Boolean = false,
    onOpen: (() -> Unit)? = null,
    contenido: @Composable ColumnScope.() -> Unit,
) {
    val tono = marco.tono
    val toque = remember { MutableInteractionSource() }
    val pulsada by toque.collectIsPressedAsState()
    val foco by toque.collectIsFocusedAsState()
    val escala by animateFloatAsState(if (pulsada && !sinMovimiento()) 0.98f else 1f, Movimiento.toque(), label = "pulsar")
    val anillo = Stm.tokens.foco
    val abre = onOpen.takeIf { mandos == null }
    Column(
        modifier.graphicsLayer {
            scaleX = escala
            scaleY = escala
        }
            .drawWithContent {
                drawContent()
                // Anillo de 3 a 2 dp de la tarjeta.
                if (foco) contorno(anillo, 3.dp, fuera = 5.dp)
            }
            .clip(StmShapes.tarjeta).background(if (pulsada) tono.relleno else tono.fondo)
            .let {
                when {
                    arrastrando -> it.border(3.dp, Stm.tokens.acento, StmShapes.tarjeta)
                    mandos != null -> it.bordeDePuntos(tono.borde, 1.5.dp, 6.dp, 4.dp)
                    pulsada -> it.border(2.dp, tono.texto, StmShapes.tarjeta)
                    else -> it
                }
            }
            .let { if (abre == null) it else it.clickable(toque, null, onClickLabel = stringResource(R.string.panel_abrir), role = Role.Button, onClick = abre) }
            .padding(Dimens.rellenoTarjeta),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Cabecera(titulo, marco, mandos, abre != null)
        contenido()
    }
}

@Composable
private fun Cabecera(titulo: String, marco: Marco, mandos: Mandos?, abre: Boolean) {
    val tono = marco.tono
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (marco.corta && mandos == null) 24.dp else 32.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (mandos != null && !marco.corta) StmIcon(Iconos.gripVertical, tono.texto, size = 18.dp)
        Text(
            titulo, Modifier.weight(1f).semantics { heading() },
            style = if (marco.corta) (if (mandos != null) StmType.detalleFuerte else StmType.cabeceraCorta) else StmType.cabecera,
            color = tono.texto, maxLines = if (marco.grande) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis,
        )
        if (mandos != null) {
            if (!marco.corta) BotonTamano(titulo, marco.size, tono, mandos.onMenu)
            if (!marco.corta) Spacer(Modifier.width(4.dp))
            Redondo(Iconos.ellipsis, stringResource(R.string.panel_mas_opciones_de, titulo), tono, Modifier.tap(StmShapes.completo, onClick = mandos.onMenu))
        } else if (!marco.corta && abre) {
            // Toda la tarjeta abre: la flecha solo lo enseña.
            Redondo(Iconos.arrowUpRight, null, tono)
        }
    }
}

/** Círculo de 32 en la cabecera. Cuando se toca, Compose amplía su zona a 48. */
@Composable
private fun Redondo(icono: Icono, descripcion: String?, tono: Tono, modifier: Modifier = Modifier) {
    Box(Modifier.size(32.dp).clip(StmShapes.completo).background(tono.relleno).then(modifier), contentAlignment = Alignment.Center) {
        StmIcon(icono, tono.texto, size = 18.dp, contentDescription = descripcion)
    }
}

@Composable
private fun BotonTamano(titulo: String, size: WidgetSize, tono: Tono, onClick: () -> Unit) {
    val lee = stringResource(R.string.panel_cambiar_tamano_de, titulo, stringResource(size.leido))
    Row(
        Modifier.heightIn(min = 32.dp).clip(StmShapes.completo).background(tono.relleno).tap(onClick = onClick)
            .clearAndSetSemantics { contentDescription = lee }.padding(start = 10.dp, end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StmIcon(Iconos.maximize2, tono.texto, size = 14.dp)
        Text("${size.columns}×${size.rows}", style = StmType.detalleFuerte, color = tono.texto, maxLines = 1)
    }
}

/** El hueco que ocupará la tarjeta que se arrastra. */
@Composable
fun Hueco(size: WidgetSize, modifier: Modifier = Modifier) {
    val t = Stm.tokens
    Column(
        modifier.clip(StmShapes.tarjeta).background(t.acentoSuave).bordeDePuntos(t.acento, 2.dp, 8.dp, 6.dp).clearAndSetSemantics {},
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StmIcon(Iconos.move, t.texto, size = 24.dp)
        Text(stringResource(R.string.panel_suelta_aqui), style = StmType.cuerpoFuerte, color = t.texto)
        Text("${size.columns} × ${size.rows}", style = StmType.detalle, color = t.texto2)
    }
}

/** Cargando: la forma de la tarjeta, sin moverse ni brillar. Sale a los 300 ms, para no parpadear. */
@Composable
fun ColumnScope.Esqueleto(marco: Marco) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(300)
        visible = true
    }
    val color = if (visible) marco.tono.esqueleto else Color.Transparent
    val lee = stringResource(R.string.comun_cargando)
    @Composable
    fun barra(modifier: Modifier, alto: Dp) = Box(modifier.heightIn(min = alto).clip(StmShapes.grafico).background(color))
    Box(Modifier.semantics { contentDescription = lee }) { barra(Modifier.width(if (marco.corta) 110.dp else 180.dp), if (marco.corta) 24.dp else 32.dp) }
    if (marco.size == WidgetSize.Large && !marco.grande) {
        Relleno()
        repeat(4) {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(StmShapes.completo).background(color))
                barra(Modifier.weight(1f), 14.dp)
                barra(Modifier.width(56.dp), 14.dp)
            }
        }
    }
    Relleno()
    barra(Modifier.fillMaxWidth(), 14.dp)
    barra(Modifier.width(if (marco.corta) 72.dp else 160.dp), 14.dp)
}

/** Vacía o con error: una frase y una sola acción. En 1x1 no cabe el [detalle]. */
@Composable
fun ColumnScope.Mensaje(marco: Marco, frase: String, detalle: String, accion: String, error: Boolean, onClick: () -> Unit) {
    val t = Stm.tokens
    val tono = marco.tono
    if (marco.size == WidgetSize.Large) Relleno()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (error) StmIcon(Iconos.circleAlert, tono.texto, size = 20.dp)
        Text(frase, Modifier.weight(1f), style = StmType.cuerpoFuerte, color = tono.texto)
    }
    if (!marco.corta) Text(detalle, style = StmType.cuerpo, color = tono.texto2)
    Relleno()
    val (fondo, color) = when {
        tono == Tono.Contraste -> t.sobreContraste to t.contraste
        error -> t.relleno to t.texto
        else -> t.acento to t.sobreAcento
    }
    Row(
        Modifier.let { if (marco.corta) it.fillMaxWidth() else it }.heightIn(min = Dimens.zonaTactil).clip(StmShapes.completo).background(fondo)
            .tap(onClick = onClick).padding(horizontal = if (marco.corta) 8.dp else 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (error) StmIcon(Iconos.rotateCw, color, size = 16.dp)
        Text(accion, style = StmType.detalleFuerte, color = color)
    }
}

/** Empuja lo que sigue al fondo de la tarjeta. Con alto libre no ocupa nada. */
@Composable
fun ColumnScope.Relleno() = Spacer(Modifier.weight(1f))

/** Una cifra que encoge antes que cortarse, porque un importe a medias engaña. */
@Composable
fun Cifra(texto: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) = BasicText(
    texto, modifier.fillMaxWidth(), style = style.copy(color = color), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
    autoSize = TextAutoSize.StepBased(minFontSize = StmType.detalle.fontSize, maxFontSize = style.fontSize),
)

/** El nombre que lee TalkBack: «×» no siempre se lee. */
val WidgetSize.leido: Int
    get() = when (this) {
        WidgetSize.Small -> R.string.panel_uno_por_uno
        WidgetSize.Wide -> R.string.panel_dos_por_uno
        WidgetSize.Large -> R.string.panel_dos_por_dos
    }

private fun Modifier.bordeDePuntos(color: Color, grosor: Dp, trazo: Dp, hueco: Dp) = drawWithContent {
    drawContent()
    contorno(color, grosor, PathEffect.dashPathEffect(floatArrayOf(trazo.toPx(), hueco.toPx())))
}

/** Contorno de la tarjeta: por dentro del borde o, con [fuera], a esa distancia por fuera. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.contorno(color: Color, grosor: Dp, trazos: PathEffect? = null, fuera: Dp = 0.dp) {
    val linea = grosor.toPx()
    val margen = linea / 2 - fuera.toPx()
    drawRoundRect(
        color, Offset(margen, margen), Size(size.width - margen * 2, size.height - margen * 2),
        CornerRadius(24.dp.toPx() - margen), Stroke(linea, pathEffect = trazos),
    )
}
