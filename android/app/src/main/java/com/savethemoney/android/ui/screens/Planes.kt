package com.savethemoney.android.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Recurrence
import com.savethemoney.android.data.RecurrenceUnit
import com.savethemoney.android.ui.components.BotonPaso
import com.savethemoney.android.ui.components.Progress
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.CifraQueRueda
import com.savethemoney.android.ui.movimiento.Medida
import com.savethemoney.android.ui.movimiento.aParte
import com.savethemoney.android.ui.theme.StmShapes
import androidx.compose.foundation.layout.heightIn
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros

/** Sin céntimos si son redondos, como en el diseño. */
internal fun importe(minor: Long) = importeEscrito(minor).texto

/** [importe] por trozos, para pintarlo suelto. */
internal fun importeEscrito(minor: Long) = Money.escrito(minor, decimals = minor % 100 != 0L)

/** «1 mes», «3 meses», «1 año». */
@Composable internal fun periodo(r: Recurrence): String = when (r.unit) {
    RecurrenceUnit.Week -> pluralStringResource(R.plurals.planes_semanas, r.every, r.every)
    RecurrenceUnit.Month -> pluralStringResource(R.plurals.planes_meses, r.every, r.every)
    RecurrenceUnit.Year -> pluralStringResource(R.plurals.planes_anos, r.every, r.every)
}

@Composable
internal fun textoAviso(dias: Int) =
    if (dias == 0) stringResource(R.string.planes_el_mismo_dia) else pluralStringResource(R.plurals.planes_dias_antes, dias, dias)

/** «Contador» con borde: texto y botones − / + (56 dp). Nulo, ese botón se apaga: se ha llegado al tope. */
@Composable
internal fun Stepper(text: String, onMinus: (() -> Unit)?, onPlus: (() -> Unit)?) {
    val c = Stm.colors
    Row(
        Modifier.width(194.dp).heightIn(min = 56.dp).border(1.dp, c.outline, StmShapes.interior).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CifraQueRueda(text, StmType.bodyLarge.numeros, c.onSurface, Modifier.weight(1f), rapida = true)
        BotonPaso(Iconos.minus, stringResource(R.string.planes_menos), TipoBoton.Texto, onMinus)
        BotonPaso(Iconos.plus, stringResource(R.string.planes_mas), TipoBoton.Texto, onPlus)
    }
}

/** Progreso de una meta. */
@Composable
internal fun GoalProgress(fraction: Float) = Progress(fraction, medida = remember(fraction) { Medida(aParte(fraction)) })
