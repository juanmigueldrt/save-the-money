package com.savethemoney.android.ui.panel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.MonthComparison
import com.savethemoney.android.data.ReportKind
import com.savethemoney.android.data.WidgetSize
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.components.BarrasComparadas
import com.savethemoney.android.ui.components.Chip
import com.savethemoney.android.ui.components.ColorBarra
import com.savethemoney.android.ui.components.LeyendaBarras
import com.savethemoney.android.ui.components.ParDeBarras
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo
import java.time.YearMonth
import kotlin.math.abs

/** «noviembre». */
fun nombreDelMes(mes: YearMonth): String = Fechas.mes(mes.atDay(1))

/** «61,50 € más», «61,50 € menos» o «Lo mismo». */
@Composable
fun diferencia(importe: Long): String = when {
    importe == 0L -> stringResource(R.string.comparar_lo_mismo)
    importe > 0 -> stringResource(R.string.comparar_mas, Money.format(importe))
    else -> stringResource(R.string.comparar_menos, Money.format(-importe))
}

/** «5 % más». En importe si antes no había nada o el cambio no llega al 1 %. */
@Composable
fun cuantoCambia(mes: MonthComparison): String {
    val pct = mes.percent ?: 0
    if (pct == 0L) return diferencia(mes.difference)
    return stringResource(if (pct > 0) R.string.comparar_mas else R.string.comparar_menos, stringResource(R.string.comparar_porcentaje, abs(pct)))
}

/** «Del 1 al 21 de cada mes: 1.284,60 € y 1.223,10 €.» Si no son los mismos días, los de cada uno. */
@Composable
fun detalleDelMes(mes: MonthComparison): String {
    val ahora = mes.range
    val antes = mes.previousRange
    if (ahora.start.dayOfMonth == 1 && ahora.endInclusive.dayOfMonth == antes.endInclusive.dayOfMonth) {
        return stringResource(R.string.comparar_de_cada_mes, 1, ahora.endInclusive.dayOfMonth, Money.format(mes.total), Money.format(mes.previousTotal))
    }
    return stringResource(
        R.string.comparar_dos_periodos,
        Fechas.corto(ahora.start), Fechas.corto(ahora.endInclusive), Money.format(mes.total),
        Fechas.corto(antes.start), Fechas.corto(antes.endInclusive), Money.format(mes.previousTotal),
    )
}

/** Los colores del mes anterior y de este: gris con borde, y naranja si es gasto o lima si es ingreso. */
@Composable
@ReadOnlyComposable
fun coloresDelMes(kind: ReportKind): Pair<ColorBarra, ColorBarra> {
    val t = Stm.tokens
    return ColorBarra(t.relleno, t.bordeControl) to if (kind == ReportKind.Income) ColorBarra(t.lima, t.texto) else ColorBarra(t.acento)
}

/** Las barras por semanas, con lo que lee TalkBack de cada una. */
@Composable
fun paresDelMes(mes: MonthComparison): List<ParDeBarras> {
    val ahora = nombreDelMes(mes.month)
    val antes = nombreDelMes(mes.previousMonth)
    return mes.weeks.map { semana ->
        val desde = "${semana.start.dayOfMonth}"
        val hasta = "${semana.end.dayOfMonth}"
        val va = semana.current
        val lee = if (va == null) stringResource(R.string.comparar_par_por_venir, desde, hasta, ahora, Money.format(semana.previous), antes)
        else stringResource(R.string.comparar_par_leido, desde, hasta, Money.format(va), ahora, Money.format(semana.previous), antes)
        ParDeBarras("$desde–$hasta", semana.previous, va, lee)
    }
}

@Composable
fun LeyendaDelMes(mes: MonthComparison) {
    val (antes, ahora) = coloresDelMes(mes.kind)
    LeyendaBarras(antes to Fechas.mesTitulo(mes.previousMonth.atDay(1)), ahora to Fechas.mesTitulo(mes.month.atDay(1)))
}

/** Comparar: en 1x1, cuánto cambia el gasto y los dos meses; en 2x1, las semanas; en 2x2, también los ingresos y la frase. */
@Composable
internal fun ColumnScope.Comparar(datos: DatosComparar, marco: Marco) {
    val tono = marco.tono
    var kind by rememberSaveable { mutableStateOf(ReportKind.Expense) }
    // Si se cambia el tamaño, solo el 2x2 deja elegir.
    val elegido = if (marco.alta) kind else ReportKind.Expense
    val mes = remember(datos, elegido) { datos.mes(elegido) }
    val (antes, ahora) = coloresDelMes(elegido)
    val anterior = nombreDelMes(mes.previousMonth)
    val frase = stringResource(R.string.comparar_cuanto_que_en, diferencia(mes.difference), anterior)
    when {
        marco.grande -> {
            Text(frase, style = StmType.encabezado, color = tono.texto)
            Text(detalleDelMes(mes), style = StmType.detalle, color = tono.texto2)
        }
        marco.corta -> {
            Cifra(cuantoCambia(mes), StmType.cifra, tono.texto)
            Text(stringResource(R.string.comparar_que_en, anterior), style = StmType.detalle, color = tono.texto2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            DosMeses(mes, antes, ahora, Modifier.weight(1f).padding(top = 4.dp))
        }
        marco.size == WidgetSize.Wide -> {
            BarrasComparadas(paresDelMes(mes), antes, ahora, Modifier.weight(1f), tono.texto2)
            LeyendaDelMes(mes)
        }
        else -> {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ReportKind.entries.forEach { k -> Chip(stringResource(k.titulo), selected = k == kind, onClick = { kind = k }) }
            }
            Column(Modifier.padding(top = 2.dp)) {
                Text(frase, style = StmType.cuerpoFuerte, color = tono.texto)
                Text(detalleDelMes(mes), style = StmType.detalle, color = tono.texto2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            BarrasComparadas(paresDelMes(mes), antes, ahora, Modifier.weight(1f).padding(top = 4.dp), tono.texto2)
            LeyendaDelMes(mes)
        }
    }
}

/** Los dos meses hasta hoy, en dos barras. La frase de arriba ya dice lo que cuentan. */
@Composable
private fun DosMeses(mes: MonthComparison, antes: ColorBarra, ahora: ColorBarra, modifier: Modifier) {
    fun corto(m: YearMonth) = Fechas.mesTitulo(m.atDay(1)).take(3)
    BarrasComparadas(
        listOf(ParDeBarras("${corto(mes.previousMonth)} · ${corto(mes.month)}", mes.previousTotal, mes.total, "")),
        antes, ahora, modifier.clearAndSetSemantics {},
    )
}
