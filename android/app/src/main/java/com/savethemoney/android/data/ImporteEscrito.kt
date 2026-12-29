package com.savethemoney.android.data

import java.math.BigDecimal
import java.text.AttributedCharacterIterator
import java.text.CharacterIterator
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/** Lo que es cada trozo de un importe escrito. */
enum class Pieza {
    Signo,
    Entero,
    Miles,
    Decimal,
    Fraccion,
    Moneda,
    Espacio,

    /** Lo que acompaña al importe: «de», «/mes». */
    Texto,
}

data class Trozo(val pieza: Pieza, val texto: String)

/**
 * Un importe suelto ya escrito, por trozos (ORC-530). La regla del peso es la misma en iOS y en Android
 * (`testdata/vectors/amount_parts.json`): el signo, la parte entera y sus separadores de miles van en negrita; la coma, los
 * céntimos, el símbolo y lo que acompaña, en normal. El corte sale de lo que es cada trozo según el formato del número, nunca de
 * buscar una coma en el texto.
 */
data class ImporteEscrito(val trozos: List<Trozo>) {
    /** El importe entero, como lo lee TalkBack y como lo daba [Money.format]. */
    val texto: String get() = trozos.joinToString("") { it.texto }

    /** El texto en tramos seguidos del mismo peso: `true`, en negrita. */
    fun tramos(): List<Pair<String, Boolean>> = buildList {
        for (t in trozos) {
            if (t.texto.isEmpty()) continue
            val fuerte = esFuerte(t.pieza)
            val ultimo = lastOrNull()
            if (ultimo != null && ultimo.second == fuerte) set(lastIndex, ultimo.first + t.texto to fuerte) else add(t.texto to fuerte)
        }
    }

    operator fun plus(otro: ImporteEscrito) = ImporteEscrito(trozos + otro.trozos)

    /**
     * Los renglones de un importe que no cabe en una línea (`testdata/vectors/amount_lines.json`): uno por importe, cortando solo
     * en el espacio que los separa. Lo que los une («de») empieza el renglón del segundo, y lo que va pegado («/mes») sigue con el
     * suyo. Un importe solo, o «de X», es un renglón.
     */
    fun lineas(): List<ImporteEscrito> {
        val lineas = mutableListOf<List<Trozo>>()
        var actual = mutableListOf<Trozo>()
        for (t in trozos) {
            val hueco = t.texto.indexOfFirst { it.isWhitespace() }
            if (t.pieza != Pieza.Texto || actual.none { it.pieza != Pieza.Texto } || hueco < 0) {
                actual += t
                continue
            }
            val cabeza = t.texto.substring(0, hueco)
            val cola = t.texto.substring(hueco).trimStart()
            if (cabeza.isNotEmpty()) actual += Trozo(Pieza.Texto, cabeza)
            lineas += actual
            actual = if (cola.isEmpty()) mutableListOf() else mutableListOf(Trozo(Pieza.Texto, cola))
        }
        if (actual.isNotEmpty()) lineas += actual
        return lineas.map(::ImporteEscrito)
    }

    override fun toString() = texto

    companion object {
        fun esFuerte(pieza: Pieza) = pieza == Pieza.Signo || pieza == Pieza.Entero || pieza == Pieza.Miles

        /** Lo que acompaña a un importe, en normal. */
        fun texto(texto: String) = ImporteEscrito(listOf(Trozo(Pieza.Texto, texto)))

        private val HUECO = Regex("%(\\d+)\\\$s|%s")

        /**
         * Varios importes en una [plantilla] de `strings.xml` («%1$s de %2$s», «%1$s/mes»): cada importe con sus pesos y el resto
         * de la plantilla en normal.
         */
        fun conPlantilla(plantilla: String, vararg importes: ImporteEscrito): ImporteEscrito {
            val trozos = mutableListOf<Trozo>()
            var desde = 0
            var siguiente = 0
            for (hueco in HUECO.findAll(plantilla)) {
                if (hueco.range.first > desde) trozos += Trozo(Pieza.Texto, plantilla.substring(desde, hueco.range.first))
                val i = hueco.groupValues[1].toIntOrNull()?.minus(1) ?: siguiente++
                trozos += importes[i].trozos
                desde = hueco.range.last + 1
            }
            if (desde < plantilla.length) trozos += Trozo(Pieza.Texto, plantilla.substring(desde))
            return ImporteEscrito(trozos)
        }

        /**
         * [minor] unidades menores de [moneda] con el formato de moneda de [region]: el signo y el símbolo donde los ponga esa
         * región, su separador decimal y sus decimales (ninguno en yenes). Los trozos salen de los campos del formato
         * ([NumberFormat.Field]). Hoy la app escribe los importes con [Money.format], en el formato de España; esto es lo que
         * hará falta para llevarla a otra región ([Region]).
         */
        fun conFormato(minor: Long, moneda: Currency, region: Locale): ImporteEscrito {
            val decimales = moneda.defaultFractionDigits.coerceAtLeast(0)
            val formato = NumberFormat.getCurrencyInstance(region).apply {
                currency = moneda
                minimumFractionDigits = decimales
                maximumFractionDigits = decimales
            }
            return deCampos(formato.formatToCharacterIterator(BigDecimal.valueOf(minor, decimales)))
        }

        /** Los trozos de un texto con sus campos de formato. Lo que no tiene campo es espacio o texto. */
        internal fun deCampos(campos: AttributedCharacterIterator): ImporteEscrito {
            val trozos = mutableListOf<Trozo>()
            var c = campos.first()
            while (c != CharacterIterator.DONE) {
                val atributos = campos.attributes.keys
                val pieza = when {
                    NumberFormat.Field.SIGN in atributos -> Pieza.Signo
                    NumberFormat.Field.GROUPING_SEPARATOR in atributos -> Pieza.Miles
                    NumberFormat.Field.DECIMAL_SEPARATOR in atributos -> Pieza.Decimal
                    NumberFormat.Field.FRACTION in atributos -> Pieza.Fraccion
                    NumberFormat.Field.INTEGER in atributos -> Pieza.Entero
                    NumberFormat.Field.CURRENCY in atributos -> Pieza.Moneda
                    c.isWhitespace() || c == '\u00A0' || c == '\u202F' -> Pieza.Espacio
                    else -> Pieza.Texto
                }
                val ultimo = trozos.lastOrNull()
                if (ultimo?.pieza == pieza) trozos[trozos.lastIndex] = Trozo(pieza, ultimo.texto + c) else trozos += Trozo(pieza, c.toString())
                c = campos.next()
            }
            return ImporteEscrito(trozos)
        }
    }
}
