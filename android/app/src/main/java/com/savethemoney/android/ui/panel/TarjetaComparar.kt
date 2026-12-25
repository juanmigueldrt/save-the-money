package com.savethemoney.android.ui.panel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.savethemoney.android.data.Comparison
import com.savethemoney.android.data.ComparisonFilter
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.WidgetSize
import com.savethemoney.android.ui.TextosComparar
import com.savethemoney.android.ui.components.BarrasComparadas
import com.savethemoney.android.ui.components.Chip
import com.savethemoney.android.ui.components.ColorBarra
import com.savethemoney.android.ui.components.GrupoDeBarras
import com.savethemoney.android.ui.components.LeyendaBarras
import com.savethemoney.android.ui.components.cuantasBarras
import com.savethemoney.android.ui.conEuroPegado
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo

/** Los colores de las dos barras, la de la izquierda primero: antes y ahora o, en «Los dos», ingresos y gastos. */
@Composable
private fun colores(filtro: ComparisonFilter): Pair<ColorBarra, ColorBarra> {
    val t = Stm.tokens
    val antes = ColorBarra(t.relleno, t.bordeControl)
    val ingresos = ColorBarra(t.lima, t.texto)
    val gastos = ColorBarra(t.acento)
    return when (filtro) {
        ComparisonFilter.Expense -> antes to gastos
        ComparisonFilter.Income -> antes to ingresos
        ComparisonFilter.Both -> ingresos to gastos
    }
}

/** Los grupos de barras de una vista. Si no se puede comparar, solo las de ahora. */
@Composable
fun gruposComparados(c: Comparison, filtro: ComparisonFilter, textos: TextosComparar): List<GrupoDeBarras> {
    val (izquierda, derecha) = colores(filtro)
    return c.groups.indices.map { i ->
        val barras = when {
            filtro == ComparisonFilter.Both -> listOf(c.income.current[i] to izquierda, c.expense.current[i] to derecha)
            textos.comparado -> listOf(c.side(filtro).previous[i] to izquierda, c.side(filtro).current[i] to derecha)
            else -> listOf(c.side(filtro).current[i] to derecha)
        }
        GrupoDeBarras(textos.rotulo(i), barras, textos.leido(i))
    }
}

@Composable
fun LeyendaComparada(filtro: ComparisonFilter, textos: TextosComparar) {
    val (izquierda, derecha) = colores(filtro)
    val ahora = derecha to textos.leyenda.second
    Box(Modifier.seFunde(filtro to textos.leyenda)) {
        LeyendaBarras(if (textos.comparado || filtro == ComparisonFilter.Both) listOf(izquierda to textos.leyenda.first, ahora) else listOf(ahora))
    }
}

/** Comparar, siempre por meses: en 1x1, cuánto cambia el gasto; en 2x1, sus semanas; en 2x2 se elige el [filtro]. */
@Composable
internal fun ColumnScope.Comparar(c: Comparison, marco: Marco, filtro: ComparisonFilter, onFiltro: (ComparisonFilter) -> Unit) {
    val tono = marco.tono
    val textos = TextosComparar(c, filtro, LocalResources.current, Money.display)
    when {
        marco.grande -> {
            Text(textos.titular.conEuroPegado(), style = StmType.encabezado, color = tono.texto)
            Text(textos.linea.conEuroPegado(), style = StmType.detalle, color = tono.texto2)
        }
        marco.corta -> {
            val (cuanto, que) = textos.corto()
            Cifra(cuanto, StmType.cifra, tono.texto)
            Text(que, style = StmType.detalle, color = tono.texto2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Una barra por tramo. La frase ya dice lo que cuentan.
            val (antes, ahora) = colores(filtro)
            val barras = listOfNotNull(
                if (textos.comparado) GrupoDeBarras(textos.leyenda.first.take(3), listOf(c.expense.previousTotal to antes), "") else null,
                GrupoDeBarras(textos.leyenda.second.take(3), listOf(c.expense.total to ahora), ""),
            )
            BarrasComparadas(barras, Modifier.weight(1f).padding(top = 4.dp).clearAndSetSemantics {}, tono.texto2, entrada = recuerdaEntrada("panel.comparar", barras.size))
        }
        marco.size == WidgetSize.Wide -> {
            val grupos = gruposComparados(c, filtro, textos)
            BarrasComparadas(grupos, Modifier.weight(1f), tono.texto2, entrada = recuerdaEntrada("panel.comparar", cuantasBarras(grupos)), clave = "panel.comparar")
            LeyendaComparada(filtro, textos)
        }
        else -> {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ComparisonFilter.entries.forEach { f -> Chip(stringResource(f.titulo), selected = f == filtro, onClick = { onFiltro(f) }) }
            }
            Column(Modifier.padding(top = 2.dp).seFunde(filtro)) {
                Text(textos.titular.conEuroPegado(), style = StmType.cuerpoFuerte, color = tono.texto, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val debajo = if (textos.comparado) textos.tramos else textos.linea
                Text(debajo.conEuroPegado(), style = StmType.detalle, color = tono.texto2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val grupos = gruposComparados(c, filtro, textos)
            BarrasComparadas(grupos, Modifier.weight(1f).padding(top = 4.dp), tono.texto2, entrada = recuerdaEntrada("panel.comparar", cuantasBarras(grupos)), clave = "panel.comparar")
            LeyendaComparada(filtro, textos)
        }
    }
}
