package com.savethemoney.android.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.ui.movimiento.CifraQueRueda
import com.savethemoney.android.ui.panel.LETRA_GRANDE
import com.savethemoney.android.ui.theme.Outfit
import com.savethemoney.android.ui.theme.StmImporte
import kotlin.math.roundToInt

/**
 * Los tramos del importe en Outfit, el signo y la parte entera en 700 y lo demás en 400, sea cual sea el estilo (ORC-530).
 * Con [sinCortes], los espacios no dejan partir la línea: el importe va entero aunque vaya dentro de una frase que se parte.
 */
fun ImporteEscrito.anotado(sinCortes: Boolean = false): AnnotatedString = buildAnnotatedString {
    for ((texto, fuerte) in tramos()) {
        val t = if (sinCortes) texto.map { if (it.isWhitespace()) '\u00A0' else it }.joinToString("") else texto
        withStyle(SpanStyle(fontFamily = Outfit, fontWeight = if (fuerte) StmImporte.fuerte else StmImporte.normal)) { append(t) }
    }
}

/**
 * El importe suelto: el de una fila, un total o una tarjeta. Es el único sitio que lo parte en sus dos pesos. Nunca se corta ni se
 * sale: si no cabe al lado de su nombre, lo pone debajo [AlLadoODebajo]; si «X de Y» no cabe en una línea, pasa a dos entre los dos
 * importes ([ImporteEscrito.lineas]); y si un importe solo no cabe ni con todo el ancho, encoge lo justo, en una línea. TalkBack
 * lee el importe entero. Con [rueda] y [clave], como [CifraQueRueda].
 */
@Composable
fun ImporteSuelto(
    escrito: ImporteEscrito,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    rueda: Boolean = false,
    clave: String? = null,
    textAlign: TextAlign = TextAlign.Unspecified,
) {
    val lineas = remember(escrito) { escrito.lineas() }
    val leido = escrito.texto
    val entero = @Composable { UnaLinea(escrito, style, color, rueda, clave, textAlign) }
    val partido = @Composable {
        if (lineas.size > 1) {
            Column(horizontalAlignment = if (textAlign == TextAlign.End) Alignment.End else Alignment.Start) {
                lineas.forEachIndexed { i, linea -> UnaLinea(linea, style, color, rueda, clave?.let { "$it-$i" }, textAlign) }
            }
        }
    }
    Layout(contents = listOf(entero, partido), modifier = modifier.clearAndSetSemantics { text = AnnotatedString(leido) }) { (enteros, partidos), limites ->
        val libre = Constraints(maxHeight = limites.maxHeight)
        val una = enteros.first().measure(libre)
        val dos = partidos.firstOrNull()?.measure(libre)?.takeIf { it.width > 0 }
        val forma = formaDelImporte(una.width, dos?.width, limites.maxWidth)
        val pieza = if (forma.renglones == 2 && dos != null) dos else una
        val ancho = (pieza.width * forma.escala).roundToInt()
        val alto = (pieza.height * forma.escala).roundToInt()
        val anchoFinal = ancho.coerceIn(limites.minWidth, limites.maxWidth)
        layout(anchoFinal, alto.coerceIn(limites.minHeight, limites.maxHeight)) {
            // Con más sitio del que ocupa, se alinea como diga [textAlign].
            val x = when (textAlign) {
                TextAlign.End, TextAlign.Right -> anchoFinal - ancho
                TextAlign.Center -> (anchoFinal - ancho) / 2
                else -> 0
            }.coerceAtLeast(0)
            if (forma.escala < 1f) {
                pieza.placeWithLayer(x, 0) {
                    scaleX = forma.escala
                    scaleY = forma.escala
                    transformOrigin = TransformOrigin(0f, 0f)
                }
            } else {
                pieza.place(x, 0)
            }
        }
    }
}

@Composable
private fun UnaLinea(escrito: ImporteEscrito, style: TextStyle, color: Color, rueda: Boolean, clave: String?, textAlign: TextAlign) {
    val texto = escrito.anotado()
    if (rueda || clave != null) {
        CifraQueRueda(texto, style.copy(textAlign = textAlign), color, maxLines = 1, clave = clave)
    } else {
        Text(texto, color = color, style = style, textAlign = textAlign, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible)
    }
}

/** Cómo va un importe: en uno o dos renglones, y encogido a [escala] si ni así cabe. */
internal data class FormaDelImporte(val renglones: Int, val escala: Float)

/**
 * Un importe de [una] de ancho en una línea, o de [dos] en dos renglones (nulo si no se parte), en un hueco de [ancho]: en una línea
 * si cabe; si no, en dos si se parte; y si ni así cabe, encoge lo justo, en una línea o en sus dos renglones.
 */
internal fun formaDelImporte(una: Int, dos: Int?, ancho: Int): FormaDelImporte = when {
    una <= ancho -> FormaDelImporte(1, 1f)
    dos != null && dos <= ancho -> FormaDelImporte(2, 1f)
    dos != null -> FormaDelImporte(2, ancho.toFloat() / dos)
    else -> FormaDelImporte(1, ancho.toFloat() / una)
}

/**
 * [nombre] a la izquierda y [valor] a la derecha. Si el valor no cabe en su parte, si al nombre no le queda sitio para su palabra
 * más larga, o si la letra es grande, va debajo del nombre, con todo el ancho de la fila. El valor ocupa lo suyo, hasta [parte] del
 * ancho. El nombre nunca se parte dentro de una palabra.
 */
@Composable
fun AlLadoODebajo(
    modifier: Modifier = Modifier,
    hueco: Dp = 12.dp,
    parte: Float = 0.6f,
    nombre: @Composable () -> Unit,
    valor: @Composable () -> Unit,
) {
    if (LocalDensity.current.fontScale > LETRA_GRANDE) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            nombre()
            valor()
        }
        return
    }
    // Cada parte en su caja: así se mide entera aunque dé más de un nodo.
    Layout(contents = listOf({ Box { nombre() } }, { Box { valor() } }), modifier = modifier) { (nombres, valores), limites ->
        val n = nombres.first()
        val v = valores.first()
        val ancho = limites.maxWidth
        val espacio = hueco.roundToPx()
        val anchoValor = v.maxIntrinsicWidth(limites.maxHeight)
        // Lo que no se puede partir del nombre: su palabra más larga.
        val palabra = n.minIntrinsicWidth(limites.maxHeight)
        val libre = limites.copy(minWidth = 0, minHeight = 0)
        if (!limites.hasBoundedWidth || cabeAlLado(anchoValor, ancho, parte, palabra, espacio)) {
            val valorMedido = v.measure(libre)
            val nombreMedido = n.measure(libre.copy(maxWidth = (ancho - valorMedido.width - espacio).coerceAtLeast(0)))
            val alto = maxOf(valorMedido.height, nombreMedido.height)
            val total = if (limites.hasBoundedWidth) ancho else nombreMedido.width + espacio + valorMedido.width
            layout(total, alto) {
                nombreMedido.place(0, (alto - nombreMedido.height) / 2)
                valorMedido.place(total - valorMedido.width, (alto - valorMedido.height) / 2)
            }
        } else {
            val nombreMedido = n.measure(libre)
            val valorMedido = v.measure(libre)
            val separacion = 2.dp.roundToPx()
            layout(ancho, nombreMedido.height + separacion + valorMedido.height) {
                nombreMedido.place(0, 0)
                valorMedido.place(0, nombreMedido.height + separacion)
            }
        }
    }
}

/**
 * Si un valor de [anchoValor] cabe al lado de su nombre en una fila de [ancho]: ocupa como mucho [parte] de ella y, con el [hueco]
 * entre los dos, deja sitio a la palabra más larga del nombre ([palabra]). Si no, el nombre se partiría dentro de una palabra.
 */
internal fun cabeAlLado(anchoValor: Int, ancho: Int, parte: Float, palabra: Int = 0, hueco: Int = 0): Boolean =
    anchoValor <= ancho * parte && palabra <= ancho - anchoValor - hueco
