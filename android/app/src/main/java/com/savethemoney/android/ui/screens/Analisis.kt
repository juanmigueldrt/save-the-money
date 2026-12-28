package com.savethemoney.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.BudgetGroup
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.BudgetModel
import com.savethemoney.android.ui.components.SelectorSheet
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.launch

/** Puntos de 0 a 1 para el gráfico: de la cifra más baja a la más alta del periodo. */
internal fun normalizar(valores: List<Long>): List<Float> {
    val min = valores.minOrNull() ?: return emptyList()
    val max = valores.max()
    return valores.map { if (max == min) 0.5f else (it - min).toFloat() / (max - min) }
}

internal fun euros(minor: Long, signed: Boolean = false) = eurosEscritos(minor, signed).texto

/** [euros] por trozos, para pintarlo suelto. */
internal fun eurosEscritos(minor: Long, signed: Boolean = false) = Money.escrito(minor, decimals = minor % 100 != 0L, signed = signed)

// ───────────────────────── Piezas privadas ─────────────────────────

/** «Elemento de leyenda»: punto de 8 dp y texto. */
@Composable
internal fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color).border(1.dp, Stm.tokens.texto, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(label, style = StmType.bodySmall, color = Stm.colors.onSurfaceVariant)
    }
}

@Composable
internal fun colorGrupo(group: BudgetGroup): Color = when (group) {
    BudgetGroup.Needs -> Stm.tokens.acento
    BudgetGroup.Wants -> Stm.tokens.texto
    BudgetGroup.Savings -> Stm.tokens.bordeControl
}

@Composable
internal fun BoxScope.SelectorPeriodos(budgets: BudgetModel, cerrar: () -> Unit) {
    val scope = rememberCoroutineScope()
    SelectorSheet(stringResource(R.string.analisis_elegir_periodo), budgets.periods().map { p -> p.title to { scope.launch { budgets.show(p) }; Unit } }, onDismiss = cerrar)
}

/** Importe final de una fila, en gris. */
@Composable
private fun Amount(text: String) {
    Text(text, style = StmType.bodyMediumTight, color = Stm.colors.onSurfaceVariant, textAlign = TextAlign.End)
}
