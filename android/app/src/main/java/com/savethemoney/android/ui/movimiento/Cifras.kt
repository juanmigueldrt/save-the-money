package com.savethemoney.android.ui.movimiento

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import com.savethemoney.android.data.Money
import java.math.BigDecimal

/** Un carácter que cambia: su puesto en el texto nuevo y en el viejo (nulo si antes no estaba), y hacia dónde rueda. */
internal data class Casilla(val nuevo: Int, val viejo: Int?, val sube: Boolean)

/** Cómo pasa un texto con cifras a otro. */
internal sealed interface Cambio {
    /** Ruedan solo estas casillas. */
    data class Rueda(val casillas: List<Casilla>) : Cambio

    /** Se han ocultado o enseñado los importes: lo de antes se va en el acto y lo nuevo sale con un fundido. */
    data object Asoma : Cambio

    companion object {
        private val NUMERO = Regex("""[+${Money.MINUS}]?\d+(?:\.\d{3})*(?:,\d+)?""")

        /** Nulo si no hay nada que animar: es el mismo texto o también han cambiado las palabras. */
        fun entre(viejo: String, nuevo: String): Cambio? {
            if (viejo == nuevo) return null
            val antes = Money.HIDDEN in viejo
            val ahora = Money.HIDDEN in nuevo
            if (antes != ahora) return Asoma
            // Ocultas las dos: ni siquiera se enseña que ha cambiado.
            if (ahora || NUMERO.split(viejo) != NUMERO.split(nuevo)) return null
            val casillas = NUMERO.findAll(viejo).zip(NUMERO.findAll(nuevo)).flatMap { (a, b) -> casillas(a, b) }.toList()
            return if (casillas.isEmpty()) null else Rueda(casillas)
        }

        private fun casillas(a: MatchResult, b: MatchResult): List<Casilla> {
            if (a.value == b.value) return emptyList()
            val sube = sube(valor(a.value), valor(b.value))
            val x = Partes(a)
            val y = Partes(b)
            val pares = buildList {
                if (y.signo) add(y.inicio to x.inicio.takeIf { x.signo })
                // La parte entera se compara desde las unidades y los decimales, desde la coma.
                y.entera.forEach { i -> add(i to (x.entera.last - (y.entera.last - i)).takeIf { it in x.entera }) }
                y.decimales.forEach { i -> add(i to (x.decimales.first + (i - y.decimales.first)).takeIf { it in x.decimales }) }
            }
            return pares.filter { (n, v) -> v == null || b.value[n - y.inicio] != a.value[v - x.inicio] }.map { (n, v) -> Casilla(n, v, sube) }
        }

        /**
         * Cuenta lo que se lee: un gasto que pasa de −20 a −30 sube. Solo si cruza el cero manda el valor, así que un saldo que
         * pasa de −50 a 20 también sube.
         */
        private fun sube(antes: BigDecimal, ahora: BigDecimal): Boolean =
            if (antes.signum() * ahora.signum() < 0) ahora > antes else ahora.abs() > antes.abs()

        private fun valor(numero: String) = BigDecimal(numero.replace(".", "").replace(',', '.').replace(Money.MINUS, '-'))
    }
}

/** Dónde cae cada parte de un número dentro de su texto. */
private class Partes(m: MatchResult) {
    val inicio = m.range.first
    val signo = !m.value.first().isDigit()
    private val coma = m.value.indexOf(',').let { if (it < 0) m.range.last + 1 else inicio + it }
    val entera = (if (signo) inicio + 1 else inicio) until coma
    val decimales = coma..m.range.last
}

/**
 * Lo que mide el texto ahora y lo que medía antes de cambiar. Las casillas son puestos de un texto concreto, así que solo se da lo
 * medido si es de ese: si ha cambiado dos veces sin medirse en medio, no lo es.
 */
internal class Medidas<T : Any>(private val texto: (T) -> String) {
    private var antes: T? = null
    private var ahora: T? = null

    fun mide(r: T) {
        if (ahora?.let(texto) != texto(r)) antes = ahora
        ahora = r
    }

    fun nuevo(de: String): T? = ahora?.takeIf { texto(it) == de }

    /** Al volver a la pantalla el viejo no se ha llegado a pintar: lo mide [como], a partir del nuevo. */
    fun viejo(de: String, como: ((T) -> T)? = null): T? {
        if (antes == null && como != null) antes = ahora?.let(como)
        return antes?.takeIf { texto(it) == de }
    }
}

private fun TextMeasurer.como(otro: TextLayoutResult, texto: AnnotatedString): TextLayoutResult =
    with(otro.layoutInput) { measure(texto, style, overflow, softWrap, maxLines, constraints = constraints) }

/** De qué texto sale una cifra al crearse. */
internal fun cifraAlEntrar(texto: String, clave: String?): String = UltimoVisto.textoAntes(clave) ?: texto

internal fun cifraAlEntrar(texto: AnnotatedString, clave: String?): AnnotatedString = UltimoVisto.anotadoAntes(clave) ?: texto

/** Lo que enseña una cifra: la de antes mientras [espera] al dinero. Ocultar los importes no espera a nada. */
internal fun cifraPuesta(texto: String, antes: String, espera: Boolean): String = if (espera && (Money.HIDDEN in texto) == (Money.HIDDEN in antes)) antes else texto

internal fun cifraPuesta(texto: AnnotatedString, antes: AnnotatedString, espera: Boolean): AnnotatedString =
    if (cifraPuesta(texto.text, antes.text, espera) == texto.text) texto else antes

/**
 * Un texto con cifras. Al entrar sale ya puesto; si [texto] cambia mientras se ve, ruedan solo los dígitos que cambian, de una
 * vez y sin pasar por los de en medio. Si con ellos cambian las palabras, sale el nuevo y ya está. Con los importes ocultos no
 * rueda y, sin movimiento, se funde. TalkBack lee siempre el texto nuevo entero.
 *
 * Es de una sola cosa: en una lista que se reordena, cada fila necesita su `key`, o rodaría de una fila a otra. Con [minimo], la
 * letra encoge hasta ahí antes que cortarse. [rapida], para lo que se cambia a toques, como «−» y «+». Con [clave], al volver a la
 * pantalla rueda desde lo último que se vio. Mientras el dinero está en camino se queda como estaba ([Dinero]).
 */
@Composable
fun CifraQueRueda(
    texto: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    minimo: TextUnit = TextUnit.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    rapida: Boolean = false,
    clave: String? = null,
) = CifraQueRueda(AnnotatedString(texto), style, color, modifier, minimo, maxLines, rapida, clave)

/** Como la de arriba, con los pesos de cada tramo: la usa [com.savethemoney.android.ui.components.ImporteSuelto]. */
@Composable
fun CifraQueRueda(
    texto: AnnotatedString,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    minimo: TextUnit = TextUnit.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    rapida: Boolean = false,
    clave: String? = null,
) {
    val medidas = remember { Medidas<TextLayoutResult> { it.layoutInput.text.text } }
    val medidor = if (clave == null) null else rememberTextMeasurer(cacheSize = 1)
    val anterior = remember { arrayOf(cifraAlEntrar(texto, clave)) }
    val espera = !rapida && LocalDinero.current?.esperanLasCifras == true
    val puesto = cifraPuesta(texto, anterior[0], espera)
    val desde = remember(puesto) { anterior[0] }
    val cambio = remember(puesto) { Cambio.entre(desde.text, puesto.text) }
    // Empieza en cero ya al componer: así el texto nuevo no se ve quieto ni un fotograma antes de rodar.
    val avance = remember(puesto) { Animatable(if (cambio == null) 1f else 0f) }
    val funde = remember(puesto) { sinMovimiento() }
    SideEffect {
        anterior[0] = puesto
        UltimoVisto.apunta(clave, puesto)
    }
    LaunchedEffect(avance) {
        if (cambio != null) avance.funde(1f, if (rapida || cambio == Cambio.Asoma) Movimiento.rapido() else Movimiento.normal())
    }
    BasicText(
        puesto,
        modifier.drawWithContent {
            val p = avance.value
            val nuevo = medidas.nuevo(puesto.text)
            val viejo = if (cambio is Cambio.Rueda && p < 1f) medidas.viejo(desde.text, medidor?.let { m -> { r: TextLayoutResult -> m.como(r, desde) } }) else null
            when {
                cambio == null || p >= 1f || nuevo == null -> drawContent()
                cambio == Cambio.Asoma -> drawText(nuevo, color, alpha = p)
                viejo == null || viejo.hasVisualOverflow || nuevo.hasVisualOverflow -> drawContent()
                funde -> {
                    drawText(viejo, color, alpha = 1f - p)
                    drawText(nuevo, color, alpha = p)
                }
                cambio is Cambio.Rueda -> rueda(cambio.casillas, viejo, nuevo, p)
            }
        },
        style = style.copy(color = color), onTextLayout = medidas::mide, maxLines = maxLines, softWrap = maxLines > 1, overflow = TextOverflow.Ellipsis,
        autoSize = if (minimo == TextUnit.Unspecified) null else TextAutoSize.StepBased(minFontSize = minimo, maxFontSize = style.fontSize),
    )
}

/** Lo que no cambia, quieto, y cada casilla con su dígito viejo saliendo y el nuevo entrando detrás. */
private fun ContentDrawScope.rueda(casillas: List<Casilla>, viejo: TextLayoutResult, nuevo: TextLayoutResult, p: Float) {
    val cajas = casillas.map { nuevo.getBoundingBox(it.nuevo) }
    withTransform({ cajas.forEach { clipRect(it.left, it.top, it.right, it.bottom, ClipOp.Difference) } }) { this@rueda.drawContent() }
    casillas.forEachIndexed { i, casilla ->
        val caja = cajas[i]
        val alto = if (casilla.sube) caja.height else -caja.height
        // Se recorta dos veces: la casilla, y dentro el carácter, para que no asomen los de otra línea.
        withTransform({
            clipRect(caja.left, caja.top, caja.right, caja.bottom)
            translate(0f, alto * (1f - p))
            clipRect(caja.left, caja.top, caja.right, caja.bottom)
        }) { drawText(nuevo) }
        val origen = viejo.getBoundingBox(casilla.viejo ?: return@forEachIndexed)
        val salto = Offset(caja.center.x - origen.center.x, caja.top - origen.top - alto * p)
        withTransform({
            clipRect(caja.left, caja.top, caja.right, caja.bottom)
            translate(salto.x, salto.y)
            clipRect(origen.left, origen.top, origen.right, origen.bottom)
        }) { drawText(viejo) }
    }
}
