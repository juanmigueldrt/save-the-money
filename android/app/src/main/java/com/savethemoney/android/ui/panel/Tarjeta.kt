package com.savethemoney.android.ui.panel

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.savethemoney.android.R
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.WidgetSize
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.anotado
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.CifraQueRueda
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.asoma
import com.savethemoney.android.ui.movimiento.recuerdaPaso
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.movimiento.sinMovimiento
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros
import kotlinx.coroutines.delay

/** Lo que una tarjeta sabe de su sitio. [grande]: letra grande, una columna y alto libre, así que el tamaño elegido no cuenta. */
data class Marco(val size: WidgetSize, val tono: Tono, val grande: Boolean) {
    val corta: Boolean get() = size == WidgetSize.Small && !grande

    /** 2x2 con su alto fijo. */
    val alta: Boolean get() = size == WidgetSize.Large && !grande
}

/** Los botones de la cabecera mientras se edita. [nombre]: el de la tarjeta, que no cambia con sus datos. */
class Mandos(val nombre: String, val onMenu: () -> Unit)

enum class TipoCara { Datos, Cargando, Mensaje }

/** Lo que enseña una tarjeta con sus datos de ahora: el título y el icono de su cabecera, y lo de dentro. */
class Cara(
    @param:StringRes val titulo: Int,
    val tipo: TipoCara = TipoCara.Datos,
    val icono: Icono? = null,
    /** Un dato corto al lado de la flecha; al editar deja sitio a los mandos. */
    val extra: String? = null,
    /** Lo mismo con un importe, con su signo. */
    val importe: Long? = null,
    /** El nombre propio de lo que enseña, en vez del [titulo]. */
    val nombre: String? = null,
    /** Lo que abre, si no es la sección de la tarjeta. */
    val abre: Route? = null,
    val contenido: @Composable ColumnScope.() -> Unit,
)

/**
 * El marco de una tarjeta: fondo, borde de su estado y cabecera. Al editar, lo de dentro no se toca y la cabecera lleva los
 * [mandos]; al ver, tocarla entera abre su sección con [onOpen]. [llega]: sus datos acaban de llegar y entran con un fundido.
 */
@Composable
fun Tarjeta(
    cara: Cara,
    marco: Marco,
    modifier: Modifier = Modifier,
    mandos: Mandos? = null,
    arrastrando: Boolean = false,
    llega: Boolean = false,
    onOpen: (() -> Unit)? = null,
) {
    val tono = marco.tono
    val toque = remember { MutableInteractionSource() }
    val pulsada by toque.collectIsPressedAsState()
    val foco by toque.collectIsFocusedAsState()
    val escala by animateFloatAsState(if (pulsada && !sinMovimiento()) 0.98f else 1f, Movimiento.toque(), label = "pulsar")
    val anillo = Stm.tokens.foco
    val acento = Stm.tokens.acento
    val editando = recuerdaPaso(mandos != null && !arrastrando, Movimiento.normal(), soloTinta = true)
    val levantada = recuerdaPaso(arrastrando, soloTinta = true)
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
                    mandos != null || editando.value > 0f || levantada.value > 0f ->
                        it.bordeDePuntos(tono.borde, 1.5.dp, 6.dp, 4.dp) { editando.value }.drawWithContent {
                            drawContent()
                            if (levantada.value > 0f) contorno(acento, 3.dp, alfa = levantada.value)
                        }
                    pulsada -> it.border(2.dp, tono.texto, StmShapes.tarjeta)
                    else -> it
                }
            }
            .let { if (abre == null) it else it.clickable(toque, null, onClickLabel = stringResource(R.string.panel_abrir), role = Role.Button, onClick = abre) }
            // Al editar, TalkBack termina una tarjeta antes de pasar a la de al lado.
            .semantics { isTraversalGroup = mandos != null }
            .padding(Dimens.rellenoTarjeta),
    ) {
        // Con otro tamaño, o al llegar los datos, lo de dentro se funde con lo nuevo. Lo que se va se queda como estaba.
        val clave = marco.size to cara.tipo
        val vistas = remember { HashMap<Pair<WidgetSize, TipoCara>, Dentro>() }
        vistas[clave] = Dentro(cara, marco)
        val pinta = @Composable { dentro: Dentro ->
            Column(Modifier.fillMaxWidth().let { if (dentro.marco.grande) it else it.fillMaxHeight() }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.seFunde(mandos != null, Movimiento.normal())) { Cabecera(dentro.cara, dentro.marco, mandos, abre != null) }
                dentro.cara.contenido(this)
            }
        }
        val sitio = Modifier.fillMaxWidth().let { if (marco.grande) it else it.weight(1f) }.let { if (llega) it.asoma() else it }
        // Sin movimiento, `AnimatedContent` acaba en el primer fotograma y no se ve el fundido.
        if (sinMovimiento()) {
            Box(sitio.seFunde(clave)) { key(clave) { pinta(Dentro(cara, marco)) } }
        } else {
            AnimatedContent(
                clave, sitio,
                transitionSpec = {
                    val tamano = initialState.first != targetState.first
                    fadeIn(if (tamano) tween(160, 80) else Movimiento.rapido()) togetherWith fadeOut(if (tamano) tween(80) else Movimiento.rapido()) using null
                },
                label = "dentro",
            ) { cual -> pinta(if (cual == clave) Dentro(cara, marco) else vistas.getValue(cual)) }
        }
    }
}

/** Lo que enseña una tarjeta y cómo le cabe. */
private class Dentro(val cara: Cara, val marco: Marco)

@Composable
private fun Cabecera(cara: Cara, marco: Marco, mandos: Mandos?, abre: Boolean) {
    val tono = marco.tono
    // Al editar, los botones dejan menos sitio: va el nombre corto, que además no cambia con los datos.
    val titulo = mandos?.nombre ?: cara.nombre ?: stringResource(cara.titulo)
    val mensaje = cara.tipo == TipoCara.Mensaje
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (marco.corta && mandos == null) 24.dp else 32.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (mandos == null && cara.tipo == TipoCara.Cargando) {
            val color = colorEsqueleto(tono)
            Box(Modifier.semantics { contentDescription = titulo }) { Barra(color, Modifier.width(84.dp), 16.dp) }
            Spacer(Modifier.weight(1f))
            if (!marco.corta) Box(Modifier.size(32.dp).clip(StmShapes.completo).background(color))
            return@Row
        }
        if (mandos == null && mensaje && marco.corta) {
            // El título no cabe: lo dice la frase, y el icono de qué tarjeta es.
            cara.icono?.let { StmIcon(it, tono.texto, size = 20.dp, contentDescription = titulo) }
            return@Row
        }
        if (mandos != null && !marco.corta) StmIcon(Iconos.gripVertical, tono.texto, size = 18.dp)
        // En 2x2, el icono del mensaje va grande y en el centro.
        if (mandos == null && !marco.corta && !(mensaje && marco.alta)) cara.icono?.let { StmIcon(it, tono.texto, size = if (mensaje) 20.dp else 18.dp) }
        if (mandos != null && marco.corta) {
            // Al lado de «Más opciones» queda poco sitio: el título encoge antes que cortarse.
            BasicText(
                titulo, Modifier.weight(1f).semantics { heading() }, style = StmType.detalleFuerte.copy(color = tono.texto), maxLines = 1, softWrap = false,
                overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = StmType.detalleFuerte.fontSize),
            )
        } else {
            Text(
                titulo, Modifier.weight(1f).semantics { heading() },
                style = if (marco.corta) StmType.cabeceraCorta else StmType.cabecera,
                color = tono.texto, maxLines = if (marco.grande) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (mandos != null) {
            // Con letra grande no cabe junto al nombre: el tamaño se cambia en «···».
            if (!marco.corta && !marco.grande) {
                BotonTamano(mandos.nombre, marco.size, tono, mandos.onMenu)
                Spacer(Modifier.width(4.dp))
            }
            Redondo(Iconos.ellipsis, stringResource(R.string.panel_mas_opciones_de, mandos.nombre), tono, Modifier.tap(StmShapes.completo, onClick = mandos.onMenu))
        } else if (!marco.corta && abre && !mensaje) {
            cara.extra?.let { Text(it, style = StmType.detalle, color = tono.texto2, maxLines = 1) }
            cara.importe?.let { Importe(it, style = StmType.detalleFuerte, contraste = tono == Tono.Contraste) }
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

/** Las barras de «Cargando» salen ya, sin esperar: alguien ha esperado antes por todas. */
val LocalEsqueletoYa = compositionLocalOf { false }

/** Si toca enseñar «Cargando»: a los 300 ms, para no parpadear. */
@Composable
fun esqueletoVisible(): Boolean {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(300)
        visible = true
    }
    return visible || LocalEsqueletoYa.current
}

/** El color de las barras de «Cargando», sin moverse ni brillar. */
@Composable
private fun colorEsqueleto(tono: Tono): Color {
    val tinta = recuerdaPaso(esqueletoVisible(), soloTinta = true)
    return tono.esqueleto.copy(alpha = tono.esqueleto.alpha * tinta.value)
}

@Composable
private fun Barra(color: Color, modifier: Modifier, alto: Dp) = Box(modifier.height(alto).clip(StmShapes.grafico).background(color))

/** Lo que va debajo de la cifra mientras carga: la forma de cada tarjeta, para que nada salte al llegar los datos. */
enum class FormaEsqueleto { Cuentas, Grupos, Tarjetas, Calendario, Filas, Barras }

@Composable
fun ColumnScope.Esqueleto(marco: Marco, forma: FormaEsqueleto) {
    val color = colorEsqueleto(marco.tono)
    val lee = stringResource(R.string.comun_cargando)
    if (forma == FormaEsqueleto.Calendario && !marco.corta && !marco.grande) {
        Column(Modifier.semantics { contentDescription = lee }) {
            repeat(if (marco.alta) 5 else 1) {
                Row(Modifier.fillMaxWidth()) {
                    repeat(7) {
                        Box(Modifier.weight(1f).height(38.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(30.dp).clip(StmShapes.completo).background(color)) }
                    }
                }
            }
        }
        Relleno()
        Barra(color, Modifier.fillMaxWidth(), 16.dp)
        return
    }
    if (forma == FormaEsqueleto.Barras && !marco.corta && !marco.grande) {
        if (marco.alta) {
            Barra(color, Modifier.width(180.dp), 20.dp)
            Barra(color, Modifier.width(120.dp), 14.dp)
        }
        Row(Modifier.fillMaxWidth().weight(1f).semantics { contentDescription = lee }, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            listOf(0.9f, 0.4f, 0.6f, 0.3f).forEach { Box(Modifier.weight(1f).fillMaxHeight(it).clip(StmShapes.grafico).background(color)) }
        }
        Barra(color, Modifier.width(150.dp), 12.dp)
        return
    }
    if (forma == FormaEsqueleto.Filas && !marco.corta && !marco.grande) {
        val circulo = if (marco.alta) 36.dp else 24.dp
        Relleno()
        Column(Modifier.semantics { contentDescription = lee }) {
            repeat(if (marco.alta) 5 else 3) {
                Row(Modifier.fillMaxWidth().height(if (marco.alta) 48.dp else 32.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(circulo).clip(StmShapes.completo).background(color))
                    Barra(color, Modifier.weight(1f), 14.dp)
                    Barra(color, Modifier.width(56.dp), 14.dp)
                }
            }
        }
        Relleno()
        return
    }
    Box(Modifier.semantics { contentDescription = lee }) { Barra(color, Modifier.width(if (marco.corta) 110.dp else 180.dp), if (marco.corta) 24.dp else 32.dp) }
    if (marco.corta) {
        Relleno()
        Barra(color, Modifier.fillMaxWidth(), 14.dp)
        Barra(color, Modifier.width(72.dp), 14.dp)
        return
    }
    if (marco.alta && forma != FormaEsqueleto.Grupos) Relleno()
    if (!marco.alta || forma == FormaEsqueleto.Grupos) {
        if (!marco.alta) Relleno()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(2) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Barra(color, Modifier.width(64.dp), 12.dp)
                    Barra(color, Modifier.width(88.dp), 16.dp)
                }
            }
        }
        if (!marco.alta) return
        Relleno()
    }
    if (forma == FormaEsqueleto.Cuentas) {
        repeat(4) {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(StmShapes.completo).background(color))
                Barra(color, Modifier.weight(1f), 14.dp)
                Barra(color, Modifier.width(56.dp), 14.dp)
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            repeat(if (forma == FormaEsqueleto.Grupos) 3 else 2) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Barra(color, Modifier.width(96.dp), 14.dp)
                        Barra(color, Modifier.width(110.dp), 14.dp)
                    }
                    Barra(color, Modifier.fillMaxWidth(), 12.dp)
                    if (forma == FormaEsqueleto.Tarjetas) Barra(color, Modifier.width(150.dp), 12.dp)
                }
            }
        }
    }
    Relleno()
}

/** Vacía o con error: una frase y una sola acción. En 1x1 no cabe el [detalle]; en 2x2 va centrada, con el [icono] en grande. */
@Composable
fun ColumnScope.Mensaje(marco: Marco, icono: Icono, frase: String, detalle: String, accion: String, error: Boolean, onClick: () -> Unit) {
    val t = Stm.tokens
    val tono = marco.tono
    if (marco.alta) {
        Relleno()
        StmIcon(icono, tono.texto, Modifier.align(Alignment.CenterHorizontally).padding(vertical = 8.dp), size = 64.dp, reserva = if (tono == Tono.Contraste) t.iconoReservaContraste else t.iconoReserva)
        Text(frase, Modifier.fillMaxWidth(), style = StmType.encabezado, color = tono.texto, textAlign = TextAlign.Center)
        Text(detalle, Modifier.fillMaxWidth(), style = StmType.cuerpo, color = tono.texto2, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
    } else {
        Text(frase, Modifier.fillMaxWidth(), style = StmType.cuerpoFuerte, color = tono.texto)
        if (!marco.corta) Text(detalle, style = StmType.cuerpo, color = tono.texto2)
        Relleno()
    }
    val (fondo, color) = when {
        tono == Tono.Contraste -> t.sobreContraste to t.contraste
        error -> t.relleno to t.texto
        else -> t.acento to t.sobreAcento
    }
    Row(
        Modifier.align(if (marco.alta) Alignment.CenterHorizontally else Alignment.Start).let { if (marco.corta) it.fillMaxWidth() else it }
            .heightIn(min = Dimens.zonaTactil).clip(StmShapes.completo).background(fondo)
            .tap(onClick = onClick).padding(horizontal = if (marco.corta) 8.dp else 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (error) StmIcon(Iconos.rotateCw, color, size = 16.dp)
        Text(accion, style = StmType.detalleFuerte, color = color)
    }
    if (marco.alta) Relleno()
}

/** Empuja lo que sigue al fondo de la tarjeta. Con alto libre no ocupa nada. */
@Composable
fun ColumnScope.Relleno() = Spacer(Modifier.weight(1f))

/** Una cifra que encoge antes que cortarse, porque un importe a medias engaña. Si cambia mientras se ve, rueda. */
@Composable
fun Cifra(texto: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, clave: String? = null) =
    CifraQueRueda(texto, style.numeros, color, modifier, minimo = StmType.detalle.fontSize, maxLines = 1, clave = clave)

/** Un importe en una tarjeta del panel, con sus dos pesos. La celda tiene un tamaño fijo: encoge antes que cortarse. */
@Composable
fun Cifra(escrito: ImporteEscrito, style: TextStyle, color: Color, modifier: Modifier = Modifier, clave: String? = null) =
    CifraQueRueda(escrito.anotado(), style, color, modifier, minimo = StmType.detalle.fontSize, maxLines = 1, clave = clave)

/** El nombre que lee TalkBack: «×» no siempre se lee. */
val WidgetSize.leido: Int
    get() = when (this) {
        WidgetSize.Small -> R.string.panel_uno_por_uno
        WidgetSize.Wide -> R.string.panel_dos_por_uno
        WidgetSize.Large -> R.string.panel_dos_por_dos
    }

private fun Modifier.bordeDePuntos(color: Color, grosor: Dp, trazo: Dp, hueco: Dp, alfa: () -> Float = { 1f }) = drawWithContent {
    drawContent()
    contorno(color, grosor, PathEffect.dashPathEffect(floatArrayOf(trazo.toPx(), hueco.toPx())), alfa = alfa())
}

/** Contorno de la tarjeta: por dentro del borde o, con [fuera], a esa distancia por fuera. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.contorno(color: Color, grosor: Dp, trazos: PathEffect? = null, fuera: Dp = 0.dp, alfa: Float = 1f) {
    val linea = grosor.toPx()
    val margen = linea / 2 - fuera.toPx()
    drawRoundRect(
        color, Offset(margen, margen), Size(size.width - margen * 2, size.height - margen * 2),
        CornerRadius(24.dp.toPx() - margen), Stroke(linea, pathEffect = trazos), alfa,
    )
}
