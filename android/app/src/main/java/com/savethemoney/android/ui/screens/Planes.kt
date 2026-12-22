package com.savethemoney.android.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.savethemoney.android.data.GoalProgress
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Recurrence
import com.savethemoney.android.data.RecurrenceUnit
import com.savethemoney.android.ui.components.IconBtn
import com.savethemoney.android.ui.components.Progress
import com.savethemoney.android.ui.theme.StmShapes
import androidx.compose.foundation.layout.heightIn
import com.savethemoney.android.ui.icons.StmIcons
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType

/** Sin céntimos si son redondos, como en el diseño. */
internal fun importe(minor: Long) = Money.format(minor, decimals = minor % 100 != 0L)

/** «1 mes», «3 meses», «1 año». */
internal fun periodo(r: Recurrence): String = when (r.unit) {
    RecurrenceUnit.Week -> if (r.every == 1) "1 semana" else "${r.every} semanas"
    RecurrenceUnit.Month -> if (r.every == 1) "1 mes" else "${r.every} meses"
    RecurrenceUnit.Year -> if (r.every == 1) "1 año" else "${r.every} años"
}

internal fun textoAviso(dias: Int) = when (dias) {
    0 -> "el mismo día"
    1 -> "1 día antes"
    else -> "$dias días antes"
}

/** «Contador» con borde: texto y botones − / + (56 dp). */
@Composable
internal fun Stepper(text: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    val c = Stm.colors
    Row(
        Modifier.width(194.dp).heightIn(min = 56.dp).border(1.dp, c.outline, StmShapes.interior).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), style = StmType.bodyLarge, color = c.onSurface)
        IconBtn(StmIcons.remove, onMinus, contentDescription = "Menos")
        Spacer(Modifier.width(4.dp))
        IconBtn(StmIcons.add, onPlus, contentDescription = "Más")
    }
}

/** Progreso de una meta. */
@Composable
internal fun GoalProgress(fraction: Float) = Progress(fraction)
