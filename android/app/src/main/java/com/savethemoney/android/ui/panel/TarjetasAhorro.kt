package com.savethemoney.android.ui.panel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.CircleCadence
import com.savethemoney.android.data.CircleProgress
import com.savethemoney.android.data.GoalProgress
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.WidgetSize
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.components.Bloques
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.FilaTurnos
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.Progress
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.recuerdaEntradaDeBloques
import com.savethemoney.android.ui.components.turnosQueCaben
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.Entrada
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.screens.cuandoCobras
import com.savethemoney.android.ui.screens.diaDeMes
import com.savethemoney.android.ui.screens.iconoMeta
import com.savethemoney.android.ui.screens.proximoAporte
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros
import java.time.LocalDate

// Las tarjetas de ahorro: metas, junta de bote común y junta por turnos.

/** «684 de 1.200 €», sin céntimos si no los hay. Es un importe suelto: los euros en negrita y lo demás en normal. */
@Composable
private fun puestoDe(puesto: Long, total: Long): ImporteEscrito = ImporteEscrito.conPlantilla(
    stringResource(R.string.panel_puesto_de),
    Money.escrito(puesto, decimals = puesto % 100 != 0L, symbol = false),
    Money.escrito(total, decimals = total % 100 != 0L),
)

/** Ahorro: en 1x1, una meta; en 2x1, dos; en 2x2, además la junta de bote común y lo próximo que toca. */
@Composable
internal fun ColumnScope.Ahorro(datos: DatosAhorro, marco: Marco) {
    val tono = marco.tono
    val primera = datos.goals.first()
    if (marco.corta || marco.grande) {
        // El nombre de la meta es el título de la tarjeta.
        Text(stringResource(R.string.panel_por_ciento, primera.percent), style = (if (marco.grande) StmType.encabezado else StmType.cifra).numeros, color = tono.texto)
        Relleno()
        Bloques(primera.fraction, cuantos = 5, alto = 32.dp, entrada = recuerdaEntradaDeBloques("panel.ahorro"))
        ImporteSuelto(puestoDe(primera.saved, primera.goal.targetMinor), StmType.detalle, tono.texto2)
        return
    }
    if (!marco.alta) Relleno()
    val entrada = recuerdaEntrada("panel.ahorro.barras", 3)
    Column(verticalArrangement = Arrangement.spacedBy(if (marco.alta) 12.dp else 8.dp)) {
        datos.goals.take(2).forEachIndexed { i, meta -> key(meta.goal.id) { MetaEnTarjeta(meta, marco, entrada, i) } }
    }
    if (!marco.alta) return
    datos.pot?.let { junta ->
        Linea(marco)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            StmIcon(Iconos.users, tono.texto, size = 18.dp)
            Text(stringResource(R.string.panel_junta_de, junta.circle.trimmedName), Modifier.weight(1f), style = StmType.cuerpoFuerte, color = tono.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(stringResource(R.string.panel_has_puesto, puestoDe(junta.put, junta.target).texto), style = StmType.detalle, color = tono.texto2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Progress(junta.fraction, entrada = entrada, orden = 2)
    }
    Relleno()
    val alMes = datos.goals.filter { !it.isReached }.sumOf { it.goal.monthlyPlanMinor ?: 0 }
    val proximo = datos.pot?.let { proximoAporte(it, datos.today) } ?: if (alMes > 0) stringResource(R.string.metas_aportas_al_mes, Money.format(alMes)) else null
    if (proximo != null) Dato(Iconos.calendarDays, proximo, marco, fuerte = true)
}

@Composable
private fun MetaEnTarjeta(meta: GoalProgress, marco: Marco, entrada: Entrada, orden: Int) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val tono = marco.tono
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        StmIcon(iconoMeta(meta.goal), tono.texto, size = 18.dp)
        Text(meta.goal.trimmedName, Modifier.weight(1f), style = StmType.cuerpoFuerte, color = tono.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
        ImporteSuelto(puestoDe(meta.saved, meta.goal.targetMinor), StmType.detalle, tono.texto2)
    }
    Progress(meta.fraction, entrada = entrada, orden = orden)
}

/** Una línea con su icono delante. */
@Composable
private fun Dato(icono: Icono, texto: String, marco: Marco, fuerte: Boolean = false) =
    Row(Modifier.fillMaxWidth().heightIn(min = 28.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        StmIcon(icono, marco.tono.texto, size = 18.dp)
        Text(texto, Modifier.weight(1f), style = if (fuerte) StmType.detalleFuerte else StmType.detalle, color = marco.tono.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

/** Junta de bote común: la parte propia, nunca el bote entero. */
@Composable
internal fun ColumnScope.JuntaBote(p: CircleProgress, hoy: LocalDate, marco: Marco, onAportar: () -> Unit) {
    val tono = marco.tono
    if (marco.alta) Text(stringResource(R.string.juntas_tu_parte), style = StmType.detalle, color = tono.texto2)
    if (marco.size == WidgetSize.Wide && !marco.grande) Relleno()
    Cifra(Money.escrito(p.put), if (marco.alta) StmType.cifraGrande else if (marco.grande) StmType.encabezado else StmType.cifra, tono.texto)
    val total = Money.format(p.target, decimals = p.target % 100 != 0L)
    val entrada = recuerdaEntradaDeBloques("panel.junta")
    if (marco.corta || marco.grande) {
        Text(stringResource(R.string.panel_tu_parte_de, total), style = StmType.detalle, color = tono.texto2, maxLines = if (marco.grande) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
        Relleno()
        Bloques(p.fraction, cuantos = 5, entrada = entrada)
        return
    }
    Bloques(p.fraction, entrada = entrada)
    if (!marco.alta) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.panel_tu_parte_de, total), Modifier.weight(1f), style = StmType.detalle, color = tono.texto2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.panel_por_ciento, p.percent), style = StmType.detalleFuerte.numeros, color = tono.texto)
        }
        return
    }
    Text(
        if (p.isComplete) stringResource(R.string.juntas_ya_esta_todo) else stringResource(R.string.panel_te_quedan_de, Money.format(p.remaining), Money.format(p.target)),
        style = StmType.detalle, color = tono.texto2, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
    Linea(marco)
    // Con la letra algo más grande cabe una línea menos.
    val ultimo = p.contributions.firstOrNull()?.takeIf { LocalDensity.current.fontScale <= 1.1f || p.isComplete }
    if (ultimo != null) Dato(Iconos.circleCheck, stringResource(R.string.panel_ultimo_aporte, Money.format(ultimo.amountMinor), Fechas.cercana(ultimo.day, hoy)), marco)
    proximoAporte(p, hoy)?.let { Dato(Iconos.calendarDays, it, marco, fuerte = true) }
    Relleno()
    if (!p.isComplete) BotonAportar(p, onAportar)
}

@Composable
private fun BotonAportar(p: CircleProgress, onClick: () -> Unit) {
    val cuanto = p.suggested
    Boton(
        if (cuanto == null) stringResource(R.string.metas_aportar) else stringResource(R.string.juntas_aportar_cuanto, Money.format(cuanto)), onClick,
        Modifier.fillMaxWidth(), TipoBoton.Secundario,
    )
}

/** Junta por turnos: cuándo se cobra y por dónde va; en 2x2, además el aporte que toca. */
@Composable
internal fun ColumnScope.JuntaTurnos(p: CircleProgress, marco: Marco, onAportar: () -> Unit) {
    val tono = marco.tono
    val total = p.circle.turns.orEmpty().size
    val caben = turnosQueCaben(total, p.currentTurn, 5)
    if (marco.corta || marco.grande) {
        Text(cuandoCobras(p), style = StmType.detalle, color = tono.texto2, maxLines = if (marco.grande) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
        Importe(p.payout, style = if (marco.grande) StmType.encabezado else StmType.cifra)
        Relleno()
        // Con la letra grande los círculos no caben: lo mismo va en palabras.
        if (marco.grande) Text(porDondeVa(p), style = StmType.detalle, color = tono.texto2) else FilaTurnos(p, caben, lado = 24.dp, rotulos = false)
        return
    }
    if (!marco.alta) {
        Relleno()
        FilaTurnos(p, caben)
        Relleno()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(cuandoCobras(p), Modifier.weight(1f), style = StmType.detalleFuerte, color = tono.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Importe(p.payout)
        }
        return
    }
    Text(porDondeVa(p), style = StmType.detalle, color = tono.texto2, maxLines = 1, overflow = TextOverflow.Ellipsis)
    FilaTurnos(p, caben, lado = 44.dp)
    Linea(marco)
    val detalleCobro = p.circle.receivedDay?.let { stringResource(R.string.juntas_recibido, diaDeMes(it)) } ?: p.myDay?.let { stringResource(R.string.juntas_el_dia, diaDeMes(it)) }.orEmpty()
    FilaDato(cuandoCobras(p), detalleCobro.replaceFirstChar { it.uppercase() }, marco) { Importe(p.payout, style = StmType.cifra) }
    val hasta = p.turnEnds
    if (hasta != null && !p.isComplete) {
        Linea(marco)
        val titulo = when {
            p.isFinished -> stringResource(R.string.juntas_te_falta_por_poner)
            p.circle.cadence == CircleCadence.Month -> stringResource(R.string.juntas_tu_aporte_de, Fechas.mes(p.turnDay(p.currentTurn)))
            else -> stringResource(R.string.juntas_tu_aporte_de_este_turno)
        }
        val detalle = when {
            p.due == 0L -> stringResource(R.string.juntas_aportado)
            p.late > 0 -> stringResource(R.string.juntas_atrasado)
            else -> stringResource(R.string.juntas_hasta_el, diaDeMes(hasta))
        }
        FilaDato(titulo, detalle, marco) { Importe(-(if (p.due > 0) p.due else p.circle.contributionMinor ?: 0)) }
    }
    Relleno()
    if (p.due > 0) BotonAportar(p, onAportar)
}

/** «Turno 3 de 5.» */
@Composable
private fun porDondeVa(p: CircleProgress): String = when {
    p.isFinished -> stringResource(R.string.juntas_han_pasado_todos)
    p.currentTurn == 0 -> stringResource(R.string.juntas_empieza_el, diaDeMes(p.turnDay(1)))
    else -> stringResource(R.string.panel_turno_de, p.currentTurn, p.circle.turns.orEmpty().size)
}

@Composable
private fun FilaDato(titulo: String, detalle: String, marco: Marco, importe: @Composable () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(titulo, style = StmType.cuerpoFuerte, color = marco.tono.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detalle, style = StmType.detalle, color = marco.tono.texto2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        importe()
    }
