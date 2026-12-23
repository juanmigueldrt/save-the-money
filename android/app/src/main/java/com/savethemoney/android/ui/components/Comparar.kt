package com.savethemoney.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType

/** El color de una barra. Sin [borde] es maciza. */
class ColorBarra(val relleno: Color, val borde: Color? = null)

/** Dos barras juntas con su [rotulo] debajo. Sin [segunda], aún no ha llegado y queda una raya. [lee]: lo que dice TalkBack. */
class ParDeBarras(val rotulo: String, val primera: Long, val segunda: Long?, val lee: String)

private val CIMA = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)

/**
 * Barras comparadas, todas con la misma escala. El alto lo da [modifier]. Un importe negativo (más devoluciones que gastos) se
 * queda en la raya de abajo. Con [onToque], cada par se elige al tocarlo; TalkBack lee cada par de una vez.
 */
@Composable
fun BarrasComparadas(
    pares: List<ParDeBarras>,
    primera: ColorBarra,
    segunda: ColorBarra,
    modifier: Modifier = Modifier,
    texto: Color = Stm.tokens.texto2,
    elegido: Int? = null,
    onToque: ((Int) -> Unit)? = null,
) {
    val tope = pares.maxOfOrNull { maxOf(it.primera, it.segunda ?: 0) }?.coerceAtLeast(1) ?: 1
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        pares.forEachIndexed { i, par ->
            Column(
                Modifier.weight(1f).fillMaxHeight()
                    .let { if (onToque == null) it else it.tapSelect(i == elegido, Role.RadioButton) { onToque(i) } }
                    .semantics(mergeDescendants = true) { contentDescription = par.lee },
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                    Barra(par.primera, tope, primera, Modifier.weight(1f))
                    Barra(par.segunda ?: 0, tope, if (par.segunda == null) ColorBarra(Stm.tokens.bordeControl) else segunda, Modifier.weight(1f))
                }
                Text(
                    par.rotulo, Modifier.fillMaxWidth().clearAndSetSemantics {}, style = if (i == elegido) StmType.micro.copy(fontWeight = StmType.detalleFuerte.fontWeight) else StmType.micro,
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

/** Qué es cada color, debajo de las barras. No se lee: cada par ya lo dice. */
@Composable
fun LeyendaBarras(vararg colores: Pair<ColorBarra, String>, texto: Color = Stm.tokens.texto) =
    Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        val forma = RoundedCornerShape(3.dp)
        colores.forEach { (color, nombre) ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(forma).background(color.relleno).let { if (color.borde == null) it else it.border(1.dp, color.borde, forma) })
                Text(nombre, style = StmType.micro, color = texto)
            }
        }
    }

/** «Etiqueta emergente»: el detalle del par [indice] de [cuantos], encima de él y sin salirse de los lados. */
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
            // Lo mismo lo lee cada par de barras.
            .clearAndSetSemantics {}
            .clip(RoundedCornerShape(10.dp)).background(t.contraste).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(titulo, style = StmType.micro, color = t.sobreContraste2)
        contenido()
    }
}
