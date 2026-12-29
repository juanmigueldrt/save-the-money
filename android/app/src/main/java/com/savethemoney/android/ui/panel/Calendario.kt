package com.savethemoney.android.ui.panel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.savethemoney.android.R
import com.savethemoney.android.data.DayMark
import com.savethemoney.android.data.startOfWeek
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.tapSelect
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.SeAbreSi
import com.savethemoney.android.ui.movimiento.recuerdaColor
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros
import java.time.LocalDate
import java.time.YearMonth

// El calendario de pagos sobre la tarjeta de contraste: lo usan la pestaña Pagos y su tarjeta del panel.

/** Las semanas de un mes, de lunes a domingo; nulo, los huecos de antes y después. */
fun semanasDe(mes: YearMonth): List<List<LocalDate?>> {
    val dias = List<LocalDate?>(mes.atDay(1).dayOfWeek.value - 1) { null } + (1..mes.lengthOfMonth()).map(mes::atDay)
    return dias.chunked(7).map { it + List(7 - it.size) { null } }
}

/**
 * Los días de [semanas], con su marca. Sin [onDia] es un dibujo y TalkBack no lo lee. Los números no crecen más de lo que cabe
 * en su círculo: lo que dicen está también, en letra grande, en la lista de debajo. Con [soloSemana], el lunes de la única que se
 * queda abierta: al cambiar, las demás se cierran o se abren.
 */
@Composable
fun Dias(
    semanas: List<List<LocalDate?>>,
    alto: Dp,
    hoy: LocalDate,
    marca: (LocalDate) -> DayMark,
    modifier: Modifier = Modifier,
    elegido: LocalDate? = null,
    onDia: ((LocalDate) -> Unit)? = null,
    tono: Tono = Tono.Contraste,
    soloSemana: LocalDate? = null,
) {
    val iniciales = listOf(
        R.string.comun_inicial_lunes, R.string.comun_inicial_martes, R.string.comun_inicial_miercoles, R.string.comun_inicial_jueves,
        R.string.comun_inicial_viernes, R.string.comun_inicial_sabado, R.string.comun_inicial_domingo,
    )
    Column(if (onDia == null) modifier.clearAndSetSemantics {} else modifier) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
            iniciales.forEach {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(stringResource(it), style = ajustada(StmType.micro, 14.dp), color = tono.texto2, maxLines = 1)
                }
            }
        }
        semanas.forEach { semana ->
            val lunes = semana.firstNotNullOf { it }.startOfWeek
            key(lunes) {
                SeAbreSi(soloSemana == null || lunes == soloSemana) {
                    Row(Modifier.fillMaxWidth()) {
                        semana.forEach { d ->
                            if (d == null) {
                                Box(Modifier.weight(1f).height(alto))
                            } else {
                                Dia(d, marca(d), alto, hoy, d == elegido, onDia, tono, Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Dia(dia: LocalDate, marca: DayMark, alto: Dp, hoy: LocalDate, elegido: Boolean, onDia: ((LocalDate) -> Unit)?, tono: Tono, modifier: Modifier) {
    val t = Stm.tokens
    val base = modifier.height(alto).let {
        if (onDia == null) {
            it
        } else {
            val lee = listOfNotNull(Fechas.diaSemana(dia), stringResource(R.string.pagos_hoy).takeIf { dia == hoy }, marca.leida?.let { m -> stringResource(m) }).joinToString(", ")
            it.tapSelect(elegido, Role.Button) { onDia(dia) }.semantics { contentDescription = lee }
        }
    }
    val color by recuerdaColor(when {
        elegido -> tono.fondo
        marca == DayMark.Due -> t.sobreAcento
        marca == DayMark.Overdue -> t.error
        else -> tono.texto
    })
    val fondo by recuerdaColor(when {
        elegido -> tono.texto
        marca == DayMark.Paid -> t.lima
        marca == DayMark.Due -> t.acento
        marca == DayMark.Overdue -> t.errorSuave
        else -> Color.Transparent
    })
    Box(base, contentAlignment = Alignment.Center) {
        val borde = when {
            elegido -> null
            marca == DayMark.Overdue -> 2.dp to t.error
            dia == hoy -> 2.dp to tono.texto
            marca == DayMark.Paid || marca == DayMark.Due -> 1.dp to tono.texto
            else -> null
        }
        Box(
            Modifier.size(min(alto - 4.dp, 36.dp)).clip(StmShapes.completo).background(fondo)
                .let { if (borde == null) it else it.border(borde.first, borde.second, StmShapes.completo) }.clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            if (marca == DayMark.Paid && !elegido) {
                StmIcon(Iconos.check, t.sobreLima, size = 18.dp)
            } else {
                val fuerte = elegido || dia == hoy || marca == DayMark.Due || marca == DayMark.Overdue
                val vencido = marca == DayMark.Overdue && !elegido
                Text(
                    if (vencido) "${dia.dayOfMonth}!" else "${dia.dayOfMonth}",
                    style = ajustada(if (fuerte) StmType.detalleFuerte else StmType.detalle, if (vencido) 14.dp else 17.dp).numeros, color = color, maxLines = 1, softWrap = false,
                )
            }
            if (marca == DayMark.Other) {
                Box(Modifier.align(Alignment.BottomCenter).offset(y = (-3).dp).size(4.dp).clip(StmShapes.completo).background(color))
            }
        }
    }
}

private val DayMark.leida: Int?
    get() = when (this) {
        DayMark.None -> null
        DayMark.Other -> R.string.pagos_marca_otro
        DayMark.Paid -> R.string.pagos_pagado
        DayMark.Due -> R.string.pagos_vence
        DayMark.Overdue -> R.string.pagos_vencido
    }

/** [estilo] sin pasar de [tope]: dentro de un círculo que no crece. */
@Composable
private fun ajustada(estilo: TextStyle, tope: Dp): TextStyle {
    val maximo = with(LocalDensity.current) { tope.toSp() }
    return if (estilo.fontSize.value > maximo.value) estilo.copy(fontSize = maximo) else estilo
}
