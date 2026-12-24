package com.savethemoney.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType

/** El color de una barra. Sin [borde] es maciza. */
class ColorBarra(val relleno: Color, val borde: Color? = null)

/** Barras juntas con su [rotulo] debajo. Una sin valor aún no ha llegado y queda en una raya. [lee]: lo que dice TalkBack. */
class GrupoDeBarras(val rotulo: String, val barras: List<Pair<Long?, ColorBarra>>, val lee: String)

private val HUECO = 12.dp
private val CIMA = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)

/**
 * Barras comparadas, todas con la misma escala. El alto lo da [modifier]. Un importe negativo (más devoluciones que gastos) se
 * queda en 2 dp. Con [onToque], cada grupo se elige al tocarlo; TalkBack lo lee de una vez.
 */
@Composable
fun BarrasComparadas(
    grupos: List<GrupoDeBarras>,
    modifier: Modifier = Modifier,
    texto: Color = Stm.tokens.texto2,
    elegido: Int? = null,
    onToque: ((Int) -> Unit)? = null,
) {
    val tope = grupos.flatMap { it.barras }.maxOfOrNull { it.first ?: 0 }?.coerceAtLeast(1) ?: 1
    var ancho by remember { mutableIntStateOf(0) }
    val medidor = rememberTextMeasurer()
    val rotulo = with(LocalDensity.current) {
        // Todos del mismo tamaño: se encogen si el más largo pisaría al de al lado.
        val cabe = (ancho + HUECO.toPx()) / grupos.size.coerceAtLeast(1) - 4.dp.toPx()
        val largo = grupos.maxOfOrNull { medidor.measure(it.rotulo, StmType.micro.copy(fontWeight = StmType.detalleFuerte.fontWeight)).size.width } ?: 0
        if (ancho == 0 || largo <= cabe) StmType.micro else StmType.micro.copy(fontSize = (StmType.micro.fontSize.toPx() * cabe / largo).toSp())
    }
    Row(modifier.fillMaxWidth().onSizeChanged { ancho = it.width }, horizontalArrangement = Arrangement.spacedBy(HUECO)) {
        grupos.forEachIndexed { i, grupo ->
            Column(
                Modifier.weight(1f).fillMaxHeight()
                    .let { if (onToque == null) it else it.tapSelect(i == elegido, Role.RadioButton) { onToque(i) } }
                    .semantics(mergeDescendants = true) { contentDescription = grupo.lee },
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                    grupo.barras.forEach { (valor, color) ->
                        Barra(valor ?: 0, tope, if (valor == null) ColorBarra(Stm.tokens.bordeControl) else color, Modifier.weight(1f))
                    }
                }
                Text(
                    // Con la letra grande es más ancho que sus barras: sobresale por los dos lados en vez de cortarse.
                    grupo.rotulo, Modifier.fillMaxWidth().wrapContentWidth(unbounded = true).clearAndSetSemantics {}, style = if (i == elegido) rotulo.copy(fontWeight = StmType.detalleFuerte.fontWeight) else rotulo,
                    color = texto, textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun Barra(valor: Long, tope: Long, color: ColorBarra, modifier: Modifier) = Box(
    // Nunca menos de 2 dp: una barra a cero también está.
    modifier.heightIn(min = 2.dp).fillMaxHeight((valor.coerceAtLeast(0).toDouble() / tope).toFloat()).clip(CIMA).background(color.relleno)
        .let { if (color.borde == null) it else it.border(1.dp, color.borde, CIMA) },
)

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

/** «Etiqueta emergente»: el detalle del grupo [indice] de [cuantos], encima de él y sin salirse de los lados. */
@Composable
fun EtiquetaGrafico(titulo: String, indice: Int, cuantos: Int, contenido: @Composable () -> Unit) {
    val t = Stm.tokens
    Column(
        Modifier.layout { medible, limites ->
            val etiqueta = medible.measure(limites.copy(minWidth = 0))
            val ancho = limites.maxWidth
            layout(ancho, etiqueta.height) {
                val centro = ancho * (2 * indice + 1) / (2 * cuantos)
                etiqueta.place((centro - etiqueta.width / 2).coerceIn(0, maxOf(0, ancho - etiqueta.width)), 0)
            }
        }
            // Lo mismo lo lee cada grupo de barras.
            .clearAndSetSemantics {}
            .clip(RoundedCornerShape(10.dp)).background(t.contraste).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(titulo, style = StmType.micro, color = t.sobreContraste2)
        contenido()
    }
}
