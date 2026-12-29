package com.savethemoney.android.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.ui.movimiento.CifraQueRueda
import com.savethemoney.android.ui.panel.LETRA_GRANDE
import com.savethemoney.android.ui.theme.Outfit
import com.savethemoney.android.ui.theme.StmImporte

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
 * El importe suelto: el de una fila, un total o una tarjeta. Es el único sitio que lo parte en sus dos pesos. Ocupa siempre una
 * línea y no encoge: si no cabe al lado de su nombre, lo pone debajo [AlLadoODebajo]. TalkBack lee el importe entero. Con [rueda]
 * y [clave], como [CifraQueRueda].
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
    val texto = escrito.anotado()
    if (rueda || clave != null) {
        CifraQueRueda(texto, style.copy(textAlign = textAlign), color, modifier, maxLines = 1, clave = clave)
    } else {
        Text(texto, modifier, color = color, style = style, textAlign = textAlign, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible)
    }
}

/**
 * [nombre] a la izquierda y [valor] a la derecha. Si el valor no cabe en su parte, o la letra es grande, va debajo del nombre:
 * así un importe nunca se parte ni encoge. El valor ocupa lo suyo, hasta [parte] del ancho.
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
        val libre = limites.copy(minWidth = 0, minHeight = 0)
        if (!limites.hasBoundedWidth || cabeAlLado(anchoValor, ancho, parte)) {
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

/** Si un valor de [anchoValor] cabe al lado de su nombre en una fila de [ancho]: ocupa como mucho [parte] de ella. */
internal fun cabeAlLado(anchoValor: Int, ancho: Int, parte: Float): Boolean = anchoValor <= ancho * parte
