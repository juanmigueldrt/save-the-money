package com.savethemoney.android.ui

import android.content.res.Resources
import com.savethemoney.android.R
import com.savethemoney.android.data.Comparison
import com.savethemoney.android.data.ComparisonBalance
import com.savethemoney.android.data.ComparisonData
import com.savethemoney.android.data.ComparisonFilter
import com.savethemoney.android.data.ComparisonSpan
import com.savethemoney.android.data.Money
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

val ComparisonFilter.titulo: Int get() = when (this) {
    ComparisonFilter.Expense -> R.string.informe_tipo_gastos
    ComparisonFilter.Income -> R.string.informe_tipo_ingresos
    ComparisonFilter.Both -> R.string.comparar_los_dos
}

val ComparisonSpan.titulo: Int get() = when (this) {
    ComparisonSpan.Month -> R.string.comparar_mes
    ComparisonSpan.Quarter -> R.string.comparar_trimestre
    ComparisonSpan.Year -> R.string.comparar_ano
}

internal fun Resources.frases(): TextosComparar.Frases = object : TextosComparar.Frases {
    override fun texto(id: Int, vararg datos: Any) = getString(id, *datos)
    override fun plural(id: Int, cuantos: Int) = getQuantityString(id, cuantos, cuantos)
}

/** Las frases de Comparar (docs/decisiones/comparar.md). Los importes, como diga [vista]: al compartir van siempre completos. */
class TextosComparar(private val c: Comparison, private val filtro: ComparisonFilter, private val frases: Frases, private val vista: Money.Display) {
    /** De dónde salen los textos: los recursos o, en las pruebas, que no tienen Android, `strings.xml`. */
    interface Frases {
        fun texto(id: Int, vararg datos: Any): String
        fun plural(id: Int, cuantos: Int): String
    }

    constructor(c: Comparison, filtro: ComparisonFilter, resources: Resources, vista: Money.Display) : this(c, filtro, resources.frases(), vista)

    private val lado get() = c.side(filtro)
    private val losDos = filtro == ComparisonFilter.Both

    /** Con el mes del hogar empezado otro día, los números de los días no dicen de qué mes son. */
    private val mesNatural = c.monthStartDay == 1
    private val hoyAcaba = c.groups[c.currentGroup].end == c.today

    /** Hay barras y cifras de antes. */
    val comparado: Boolean = !losDos && c.data != ComparisonData.NotComparable

    fun euros(minor: Long): String = Money.format(minor, options = vista)
    private fun mes(m: YearMonth) = Fechas.mes(m.atDay(1))
    private fun mesCorto(m: YearMonth) = mes(m).take(3)
    private fun mayuscula(texto: String) = texto.replaceFirstChar { it.uppercase() }
    private fun minuscula(texto: String) = texto.replaceFirstChar { it.lowercase() }

    /** «en diciembre», «en estos 3 meses» o «en 2026». */
    val ahora: String = when (c.span) {
        ComparisonSpan.Month -> frases.texto(R.string.comparar_en, mes(c.month))
        ComparisonSpan.Quarter -> frases.texto(R.string.comparar_en_estos_3_meses)
        ComparisonSpan.Year -> frases.texto(R.string.comparar_en, "${c.month.year}")
    }

    /** «que en noviembre», «que en los 3 meses anteriores» o «que en 2025». */
    private val queAntes: String = when (c.span) {
        ComparisonSpan.Month -> frases.texto(R.string.comparar_que_en, mes(c.month.minusMonths(1)))
        ComparisonSpan.Quarter -> frases.texto(R.string.comparar_que_en_los_3_anteriores)
        ComparisonSpan.Year -> frases.texto(R.string.comparar_que_en, "${c.month.year - 1}")
    }

    /** «61,50 € más» o «61,50 € menos»; sin cambio, «Igual». */
    fun cambio(minor: Long): String = when {
        minor == 0L -> frases.texto(R.string.comparar_igual)
        else -> frases.texto(if (minor > 0) R.string.comparar_mas else R.string.comparar_menos, euros(abs(minor)))
    }

    private val nadaEnNinguno: Boolean get() = lado.total == 0L && lado.previousTotal == 0L

    /** «Aún no hay gastos», sin decir cuándo. */
    private val sinNada: String
        get() = frases.texto(if (filtro == ComparisonFilter.Income) R.string.comparar_aun_no_hay_ingresos else R.string.comparar_aun_no_hay_gastos)

    val titular: String = when {
        losDos -> titularLosDos()
        !comparado -> "${euros(lado.total)} $ahora"
        nadaEnNinguno ->
            "$sinNada $ahora"
        lado.difference == 0L -> "${frases.texto(R.string.comparar_lo_mismo)} $queAntes"
        // «Sin céntimos»: «0 € más» no dice nada.
        vista.roundsToUnits && !vista.hidesAmounts && abs(lado.difference) < 50 -> "${frases.texto(R.string.comparar_casi_lo_mismo)} $queAntes"
        else -> "${cambio(lado.difference)} $queAntes"
    }

    private fun titularLosDos(): String = when (c.balance) {
        ComparisonBalance.EveryMonthMoreIn -> frases.texto(R.string.comparar_cada_mes_entra_mas)
        ComparisonBalance.EveryMonthMoreOut -> frases.texto(R.string.comparar_cada_mes_sale_mas)
        ComparisonBalance.MoreIn -> frases.texto(R.string.comparar_entra_mas, mayuscula(ahora))
        ComparisonBalance.MoreOut -> frases.texto(R.string.comparar_sale_mas, mayuscula(ahora))
        ComparisonBalance.Same -> frases.texto(R.string.comparar_entra_lo_mismo, mayuscula(ahora))
        ComparisonBalance.NoIncome -> "${frases.texto(R.string.comparar_aun_no_hay_ingresos)} $ahora"
        ComparisonBalance.Nothing -> "${frases.texto(R.string.comparar_aun_no_hay_movimientos)} $ahora"
    }

    /** «21 de diciembre», con el año si se pide. */
    private fun dia(d: LocalDate, conAno: Boolean = false): String =
        if (conAno) frases.texto(R.string.comun_dia_de_mes_de_ano, d.dayOfMonth, Fechas.mes(d), d.year) else frases.texto(R.string.comun_dia_de_mes, d.dayOfMonth, Fechas.mes(d))

    /**
     * «Del 1 al 21 de diciembre», «Del 1 de octubre al 21 de diciembre» o «El 1 de diciembre». Llevan el año las fechas de un
     * [conAno], una sola vez si las dos son del mismo.
     */
    private fun dias(desde: LocalDate, hasta: LocalDate, conAno: (Int) -> Boolean = { false }): String = when {
        desde == hasta -> frases.texto(R.string.comparar_el, dia(desde, conAno(desde.year)))
        YearMonth.from(desde) == YearMonth.from(hasta) -> frases.texto(R.string.comparar_del_al_mismo_mes, desde.dayOfMonth, dia(hasta, conAno(hasta.year)))
        else -> frases.texto(R.string.comparar_del_al, dia(desde, desde.year != hasta.year && conAno(desde.year)), dia(hasta, conAno(hasta.year)))
    }

    /** «De octubre a diciembre». */
    private fun meses(m: List<YearMonth>) = frases.texto(R.string.comparar_de_a, mes(m.first()), mes(m.last()))

    /** Los dos tramos en una frase, sin cifras: «Del 1 al 21 de cada mes». Si no son los mismos días, los dos enteros. */
    val tramos: String
        get() {
            val a = c.range
            val b = c.previousRange
            if (mesNatural && c.span == ComparisonSpan.Month && a.endInclusive.dayOfMonth == b.endInclusive.dayOfMonth) {
                val hasta = a.endInclusive.dayOfMonth
                return if (hasta == 1) frases.texto(R.string.comparar_el_dia_de_cada_mes, 1) else frases.texto(R.string.comparar_de_cada_mes, 1, hasta)
            }
            val porAno = c.span == ComparisonSpan.Year
            if (mesNatural && porAno && a.endInclusive.minusYears(1) == b.endInclusive && a.endInclusive.dayOfMonth == b.endInclusive.dayOfMonth) {
                return frases.texto(R.string.comparar_de_cada_ano, dias(a.start, a.endInclusive))
            }
            // En «Año», siempre; en los demás, solo lo que no es de este año.
            val conAno = { ano: Int -> porAno || ano != c.today.year }
            return frases.texto(R.string.comparar_y, dias(a.start, a.endInclusive, conAno), minuscula(dias(b.start, b.endInclusive, conAno)))
        }

    private val empiezan: String get() = c.firstDay?.let { dia(it, conAno = it.year != c.today.year) }.orEmpty()

    /** La línea de debajo del titular. */
    val linea: String
        get() = when {
            losDos -> lineaLosDos()
            !comparado -> frases.texto(R.string.comparar_datos_empiezan_sin_comparar, empiezan)
            else -> {
                val cifras = if (lado.difference == 0L) frases.texto(R.string.comparar_las_dos_veces, tramos, euros(lado.total))
                else frases.texto(R.string.comparar_dos_cifras, tramos, euros(lado.total), euros(lado.previousTotal))
                if (c.data == ComparisonData.Partial) "$cifras ${frases.texto(R.string.comparar_datos_empiezan, empiezan)}" else cifras
            }
        }

    private fun lineaLosDos(): String {
        val porMeses = c.span == ComparisonSpan.Quarter
        val tramo = if (porMeses) meses(c.groups.map { it.months.first() }) else dias(c.range.start, c.range.endInclusive)
        val malos = c.moreOutGroups.map { i -> c.groups[i].months.let { if (porMeses) frases.texto(R.string.comparar_en, mes(it.first())) else minuscula(meses(it)) } }
        return listOfNotNull(
            "$tramo.",
            if (malos.isEmpty()) null else mayuscula(frases.texto(R.string.comparar_sale_mas, malos.reduce { a, b -> frases.texto(R.string.comparar_y, a, b) })) + ".",
            if (porMeses && !hoyAcaba) frases.texto(R.string.comparar_va_por_el_dia, mayuscula(mes(c.month)), c.today.dayOfMonth) else null,
        ).joinToString(" ")
    }

    /** Lo que va debajo de cada grupo de barras. */
    fun rotulo(i: Int): String {
        val g = c.groups[i]
        return when (c.span) {
            ComparisonSpan.Month -> "${g.start.dayOfMonth}–${g.end.dayOfMonth}"
            ComparisonSpan.Quarter -> {
                val este = mayuscula(mesCorto(g.months.first()))
                if (comparado) "${mayuscula(mesCorto(g.previousMonths.first()))} · $este" else este
            }
            ComparisonSpan.Year -> "${mayuscula(mesCorto(g.months.first()))}–${mesCorto(g.months.last())}"
        }
    }

    /** De qué días es un grupo. El de hoy llega hasta hoy. */
    fun nombre(i: Int): String {
        val g = c.groups[i]
        val enCurso = i == c.currentGroup && !hoyAcaba
        val hasta = if (enCurso) c.today else g.end
        return when (c.span) {
            ComparisonSpan.Month -> when {
                !mesNatural -> dias(g.start, hasta)
                g.start == hasta -> frases.texto(R.string.comparar_el_dia, hasta.dayOfMonth)
                else -> frases.texto(R.string.comparar_del_al_dias, g.start.dayOfMonth, hasta.dayOfMonth)
            }
            ComparisonSpan.Quarter -> {
                val mes = if (comparado) frases.texto(listOf(R.string.comparar_primer_mes, R.string.comparar_segundo_mes, R.string.comparar_tercer_mes)[i])
                else mayuscula(mes(g.months.first()))
                if (enCurso) frases.texto(R.string.comparar_hasta_el_dia, mes, c.today.dayOfMonth) else mes
            }
            ComparisonSpan.Year -> if (enCurso) dias(g.start, hasta) else meses(g.months)
        }
    }

    /** Las cifras de un grupo, con su signo, y de cuándo o de qué son. Sin la de ahora si no ha llegado. */
    fun cifras(i: Int): List<Pair<Long, String>> {
        val g = c.groups[i]
        if (losDos) {
            return listOfNotNull(
                c.income.current[i]?.let { it to frases.texto(R.string.comparar_de_ingresos) },
                c.expense.current[i]?.let { -it to frases.texto(R.string.comparar_de_gastos) },
            )
        }
        val signo = if (filtro == ComparisonFilter.Income) 1 else -1
        val (este, anterior) = when (c.span) {
            ComparisonSpan.Month -> if (mesNatural) ahora to frases.texto(R.string.comparar_en, mes(g.previousMonths.first()))
            else frases.texto(R.string.comparar_este_mes) to frases.texto(R.string.comparar_el_mes_anterior)
            ComparisonSpan.Quarter -> frases.texto(R.string.comparar_en, mes(g.months.first())) to frases.texto(R.string.comparar_en, mes(g.previousMonths.first()))
            ComparisonSpan.Year -> ahora to frases.texto(R.string.comparar_en, "${c.month.year - 1}")
        }
        return listOfNotNull(lado.current[i]?.let { it * signo to este }, if (comparado) lado.previous[i] * signo to anterior else null)
    }

    fun haLlegado(i: Int): Boolean = i <= c.currentGroup

    /** Lo que lee TalkBack de un grupo: «Del 8 al 14: 214,75 € en diciembre y 286,40 € en noviembre». */
    fun leido(i: Int): String {
        val cifras = cifras(i).map { (importe, que) ->
            // Los gastos van sin el menos, pero si las devoluciones ganan hay que decirlo.
            val valor = if (que == frases.texto(R.string.comparar_de_gastos) || filtro == ComparisonFilter.Expense) -importe else importe
            "${euros(valor)} $que"
        }
        if (!haLlegado(i)) return (listOf(frases.texto(R.string.comparar_leido_por_venir, nombre(i))) + cifras).joinToString("; ")
        return "${nombre(i)}: " + cifras.reduce { a, b -> frases.texto(R.string.comparar_y, a, b) }
    }

    /** Los nombres de las dos barras, la de la izquierda primero. */
    val leyenda: Pair<String, String> = when {
        losDos -> frases.texto(R.string.informe_tipo_ingresos) to frases.texto(R.string.informe_tipo_gastos)
        c.span == ComparisonSpan.Month -> mayuscula(mes(c.month.minusMonths(1))) to mayuscula(mes(c.month))
        c.span == ComparisonSpan.Quarter -> meses(c.groups.map { it.previousMonths.first() }) to meses(c.groups.map { it.months.first() })
        else -> "${c.month.year - 1}" to "${c.month.year}"
    }

    /** «5 % más» y «que en noviembre», para el 1x1 y para «Más». Si el porcentaje no dice nada, en euros sin céntimos. */
    fun corto(): Pair<String, String> {
        if (!comparado) return euros(lado.total) to ahora
        // Lo mismo que dice la pantalla: «Lo mismo que en noviembre» parecería que hay algo.
        if (nadaEnNinguno) return sinNada to ahora
        val porcentaje = lado.percent
        val texto = when {
            lado.difference == 0L -> frases.texto(R.string.comparar_lo_mismo)
            porcentaje == 0L -> frases.texto(R.string.comparar_casi_igual)
            else -> {
                val cuanto = if (porcentaje == null || porcentaje > MAX_PORCENTAJE) Money.format(abs(lado.difference), options = vista.copy(roundsToUnits = true))
                else frases.texto(R.string.comparar_porcentaje, porcentaje)
                frases.texto(if (lado.difference > 0) R.string.comparar_mas else R.string.comparar_menos, cuanto)
            }
        }
        return texto to queAntes
    }

    /** «Otras 4 categorías». */
    fun otras(cuantas: Int): String = frases.plural(R.plurals.comparar_otras, cuantas)

    /** Todo en texto, para compartirlo. */
    fun compartir(): String = buildString {
        appendLine(frases.texto(R.string.comparar_compartido_titulo, frases.texto(filtro.titulo)))
        appendLine(titular)
        appendLine(linea)
        if (losDos) {
            appendLine()
            for (i in 0..c.currentGroup) {
                appendLine(frases.texto(R.string.comparar_compartido_grupo, nombre(i), euros(c.income.current[i] ?: 0), euros(c.expense.current[i] ?: 0)))
            }
            appendLine(frases.texto(R.string.comparar_compartido_diferencia, euros(c.left)))
        } else if (comparado && lado.changes.isNotEmpty()) {
            appendLine()
            lado.changes.forEach { appendLine(frases.texto(R.string.comparar_compartido_cambio, it.title, euros(it.amount), cambio(it.difference))) }
            lado.others?.let { appendLine(frases.texto(R.string.comparar_compartido_cambio, otras(it.count), euros(it.amount), cambio(it.difference))) }
        }
    }.trimEnd()

    private companion object {
        const val MAX_PORCENTAJE = 999L
    }
}

/** Para pintar: el «€» no se queda solo en la línea de abajo. El texto que se comparte y se compara lleva un espacio normal. */
internal fun String.conEuroPegado() = replace(" €", "\u00A0€")
