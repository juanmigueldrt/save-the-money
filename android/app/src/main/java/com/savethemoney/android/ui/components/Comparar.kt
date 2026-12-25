package com.savethemoney.android.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.savethemoney.android.ui.movimiento.Entrada
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.recorre
import com.savethemoney.android.ui.movimiento.recuerdaColor
import com.savethemoney.android.ui.movimiento.recuerdaMedida
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.movimiento.seVe
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** El color de una barra. Sin [borde] es maciza. */
class ColorBarra(val relleno: Color, val borde: Color? = null)

/** Barras juntas con su [rotulo] debajo. Una sin valor aún no ha llegado y queda en una raya. [lee]: lo que dice TalkBack. */
class GrupoDeBarras(val rotulo: String, val barras: List<Pair<Long?, ColorBarra>>, val lee: String)

private val HUECO = 12.dp
private val CIMA = 6.dp

/**
 * Barras comparadas, todas con la misma escala. El alto lo da [modifier]. Un importe negativo (más devoluciones que gastos) se
 * queda en 2 dp. Con [onToque], cada grupo se elige al tocarlo; TalkBack lo lee de una vez.
 *
 * Con [entrada] crecen desde la base, de izquierda a derecha: sus piezas son [cuantasBarras]. Si cambian los [grupos] cada barra
 * pasa de su alto y su color a los nuevos; los que sobran se estrechan y se van, y los que faltan entran por la derecha.
 */
@Composable
fun BarrasComparadas(
    grupos: List<GrupoDeBarras>,
    modifier: Modifier = Modifier,
    texto: Color = Stm.tokens.texto2,
    elegido: Int? = null,
    entrada: Entrada? = null,
    /** Con ella, al volver a la pantalla cada barra crece desde lo último que se vio. */
    clave: String? = null,
    onToque: ((Int) -> Unit)? = null,
) {
    val tope = grupos.flatMap { it.barras }.maxOfOrNull { it.first ?: 0 }?.coerceAtLeast(1) ?: 1
    var ancho by remember { mutableIntStateOf(0) }
    val medidor = rememberTextMeasurer()
    val vibra = recuerdaVibracion()
    val rotulo = with(LocalDensity.current) {
        // Todos del mismo tamaño: se encogen si el más largo pisaría al de al lado.
        val cabe = (ancho + HUECO.toPx()) / grupos.size.coerceAtLeast(1) - 4.dp.toPx()
        val largo = grupos.maxOfOrNull { medidor.measure(it.rotulo, StmType.micro.copy(fontWeight = StmType.detalleFuerte.fontWeight)).size.width } ?: 0
        if (ancho == 0 || largo <= cabe) StmType.micro else StmType.micro.copy(fontSize = (StmType.micro.fontSize.toPx() * cabe / largo).toSp())
    }
    // Cuántos grupos se reparten el ancho. Entre medias, el último va más estrecho.
    val caben = remember { Animatable(grupos.size.toFloat()) }
    var vistos by remember { mutableStateOf(grupos) }
    SideEffect { if (grupos.size >= vistos.size) vistos = grupos }
    LaunchedEffect(grupos.size) {
        caben.recorre(grupos.size.toFloat(), Movimiento.reacomodo())
        vistos = grupos
    }
    Layout(
        content = {
            (grupos + vistos.drop(grupos.size)).forEachIndexed { i, grupo ->
                key(i) {
                    val seVa = i >= grupos.size
                    Column(
                        Modifier
                            .let {
                                if (onToque == null || seVa) {
                                    it
                                } else {
                                    it.tapSelect(i == elegido, Role.RadioButton) {
                                        if (i != elegido) vibra(Vibra.Seleccion)
                                        onToque(i)
                                    }
                                }
                            }
                            .let { if (seVa) it.clearAndSetSemantics {} else it.semantics(mergeDescendants = true) { contentDescription = grupo.lee } },
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                            grupo.barras.forEachIndexed { j, (valor, color) ->
                                // Contadas desde la derecha: si solo queda una es la de ahora.
                                key(grupo.barras.size - j) {
                                    Barra(
                                        ((valor ?: 0).coerceAtLeast(0).toDouble() / tope).toFloat(), if (valor == null) ColorBarra(Stm.tokens.bordeControl) else color,
                                        entrada, i * grupo.barras.size + j, Modifier.weight(1f), clave?.let { "$it:$i:$j" },
                                    )
                                }
                            }
                        }
                        Text(
                            // Con la letra grande es más ancho que sus barras: sobresale por los dos lados en vez de cortarse.
                            grupo.rotulo, Modifier.fillMaxWidth().wrapContentWidth(unbounded = true).seFunde(grupo.rotulo).clearAndSetSemantics {}, style = if (i == elegido) rotulo.copy(fontWeight = StmType.detalleFuerte.fontWeight) else rotulo,
                            color = texto, textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
                        )
                    }
                }
            }
        },
        modifier.fillMaxWidth().seVe(entrada).onSizeChanged { ancho = it.width },
    ) { medibles, limites ->
        val hueco = HUECO.toPx()
        val total = limites.maxWidth
        val paso = (total + hueco) / caben.value.coerceAtLeast(1f)
        val piezas = medibles.mapIndexed { i, medible ->
            val x = (paso * i).roundToInt()
            val suyo = ((paso - hueco) * (caben.value - i).coerceIn(0f, 1f)).roundToInt().coerceAtMost(total - x).coerceAtLeast(0)
            x to medible.measure(Constraints.fixed(suyo, limites.maxHeight))
        }
        layout(total, limites.maxHeight) { piezas.forEach { (x, pieza) -> pieza.placeRelative(x, 0) } }
    }
}

/** Las barras de [grupos], para su entrada. */
fun cuantasBarras(grupos: List<GrupoDeBarras>): Int = grupos.sumOf { it.barras.size }

@Composable
private fun Barra(parte: Float, color: ColorBarra, entrada: Entrada?, orden: Int, modifier: Modifier, clave: String?) {
    val medida = recuerdaMedida(parte, clave)
    val relleno by recuerdaColor(color.relleno)
    val borde by recuerdaColor(color.borde ?: Color.Transparent)
    Box(
        modifier.fillMaxHeight().drawBehind {
            // Nunca menos de 2 dp: una barra a cero también está.
            val alto = (size.height * medida.valor * (entrada?.crece(orden) ?: 1f)).coerceAtLeast(2.dp.toPx()).coerceAtMost(size.height)
            val tinta = medida.tinta * (entrada?.tinta ?: 1f)
            fun forma(dentro: Float) = Path().apply {
                val curva = CornerRadius((minOf(CIMA.toPx(), alto, size.width / 2) - dentro).coerceAtLeast(0f))
                addRoundRect(RoundRect(Rect(dentro, size.height - alto + dentro, size.width - dentro, size.height - dentro), topLeft = curva, topRight = curva))
            }
            drawPath(forma(0f), relleno, alpha = tinta)
            if (borde.alpha > 0f) {
                val linea = 1.dp.toPx()
                drawPath(forma(linea / 2), borde, alpha = tinta, style = Stroke(linea))
            }
        },
    )
}

/** Qué es cada color, debajo de las barras. No se lee: cada grupo ya lo dice. */
@Composable
fun LeyendaBarras(colores: List<Pair<ColorBarra, String>>, texto: Color = Stm.tokens.texto) =
    FlowRow(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val forma = RoundedCornerShape(3.dp)
        colores.forEach { (color, nombre) ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(forma).background(color.relleno).let { if (color.borde == null) it else it.border(1.dp, color.borde, forma) })
                Text(nombre, style = StmType.micro, color = texto)
            }
        }
    }

/**
 * «Etiqueta emergente»: el detalle del grupo [indice] de [cuantos], encima de él y sin salirse de los lados. Al elegir otro se
 * desliza hasta él, cambia de ancho y el texto se funde.
 */
@Composable
fun EtiquetaGrafico(titulo: String, indice: Int, cuantos: Int, contenido: @Composable () -> Unit) {
    val t = Stm.tokens
    // Dónde le toca ir, en píxeles: la izquierda y el ancho.
    var sitio by remember { mutableStateOf<IntOffset?>(null) }
    val izquierda = remember { Animatable(0f) }
    val ancho = remember { Animatable(0f) }
    LaunchedEffect(sitio) {
        val (x, w) = sitio ?: return@LaunchedEffect
        if (ancho.value == 0f) {
            izquierda.snapTo(x.toFloat())
            ancho.snapTo(w.toFloat())
        } else {
            launch { izquierda.recorre(x.toFloat(), Movimiento.rapido()) }
            ancho.recorre(w.toFloat(), Movimiento.rapido())
        }
    }
    Column(
        Modifier
            .drawBehind {
                val (x, w) = sitio ?: return@drawBehind
                val quieta = ancho.value == 0f
                drawRoundRect(t.contraste, Offset(if (quieta) x.toFloat() else izquierda.value, 0f), Size(if (quieta) w.toFloat() else ancho.value, size.height), CornerRadius(10.dp.toPx()))
            }
            .layout { medible, limites ->
                val etiqueta = medible.measure(limites.copy(minWidth = 0))
                val total = limites.maxWidth
                val centro = total * (2 * indice + 1) / (2 * cuantos)
                val x = (centro - etiqueta.width / 2).coerceIn(0, maxOf(0, total - etiqueta.width))
                sitio = IntOffset(x, etiqueta.width)
                layout(total, etiqueta.height) { etiqueta.place(if (ancho.value == 0f) x else izquierda.value.roundToInt(), 0) }
            }
            // Lo mismo lo lee cada grupo de barras.
            .clearAndSetSemantics {}.seFunde(titulo).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(titulo, style = StmType.micro, color = t.sobreContraste2)
        contenido()
    }
}
