package com.savethemoney.android.ui.panel

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import com.savethemoney.android.R
import com.savethemoney.android.data.WidgetKind
import com.savethemoney.android.data.WidgetSize
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.theme.Stm

/** Colores de una tarjeta: la normal o la de contraste (una o dos por panel). */
enum class Tono {
    Normal,
    Contraste,
    ;

    val fondo: Color @Composable @ReadOnlyComposable get() = if (this == Normal) Stm.tokens.superficie else Stm.tokens.contraste
    val relleno: Color @Composable @ReadOnlyComposable get() = if (this == Normal) Stm.tokens.relleno else Stm.tokens.contrasteRelleno
    val esqueleto: Color @Composable @ReadOnlyComposable get() = if (this == Normal) Stm.tokens.rellenoFuerte else Stm.tokens.contrasteRelleno
    val texto: Color @Composable @ReadOnlyComposable get() = if (this == Normal) Stm.tokens.texto else Stm.tokens.sobreContraste
    val texto2: Color @Composable @ReadOnlyComposable get() = if (this == Normal) Stm.tokens.texto2 else Stm.tokens.sobreContraste2

    /** Borde de puntos al editar. */
    val borde: Color @Composable @ReadOnlyComposable get() = if (this == Normal) Stm.tokens.bordeControl else Stm.tokens.sobreContraste2
}

/** Tarjetas de contraste que admite un panel; las siguientes salen normales. */
private const val MAX_CONTRASTE = 2

/** El tono de cada tarjeta de un panel, en su orden, a partir del que prefiere cada una. */
fun repartoDeTonos(preferidos: List<Tono>): List<Tono> {
    var puestas = 0
    return preferidos.map { if (it == Tono.Contraste && ++puestas > MAX_CONTRASTE) Tono.Normal else it }
}

/** Lo fijo de cada tarjeta: cómo se llama, cómo sale en «Añadir widget» y qué abre. Lo que enseña está en `Tarjetas.kt`. */
class Ficha(
    @param:StringRes val titulo: Int,
    @param:StringRes val detalle: Int,
    val icono: Icono,
    val tono: Tono,
    val abrir: (Nav) -> Unit,
)

/** El título de la tarjeta: Pagos dice qué enseña en cada tamaño. */
@StringRes
fun WidgetKind.titulo(marco: Marco): Int = when {
    this != WidgetKind.Payments -> ficha.titulo
    marco.corta || marco.grande -> R.string.pagos_proximo_pago
    marco.size == WidgetSize.Wide -> R.string.pagos_de_esta_semana
    else -> ficha.titulo
}

val WidgetKind.ficha: Ficha
    get() = when (this) {
        WidgetKind.TotalBalance -> Ficha(R.string.panel_saldo_total, R.string.panel_saldo_total_detalle, Iconos.wallet, Tono.Normal) { it.go(Route.Patrimonio) }
        WidgetKind.Payments -> Ficha(R.string.nav_pagos, R.string.panel_pagos_detalle, Iconos.calendarCheck, Tono.Contraste) { it.go(Route.Pagos) }
        WidgetKind.Budget -> Ficha(R.string.presupuesto_presupuesto, R.string.panel_presupuesto_detalle, Iconos.chartPie, Tono.Contraste) { it.go(Route.Presupuesto) }
        WidgetKind.Cards -> Ficha(R.string.tarjetas_tarjetas, R.string.panel_tarjetas_detalle, Iconos.creditCard, Tono.Normal) { it.go(Route.Tarjetas) }
        WidgetKind.Loans -> Ficha(R.string.prestado_prestado, R.string.panel_prestado_detalle, Iconos.handCoins, Tono.Normal) { it.go(Route.Prestado) }
        WidgetKind.Subscriptions -> Ficha(R.string.suscripciones_suscripciones, R.string.panel_suscripciones_detalle, Iconos.repeat, Tono.Normal) { it.go(Route.Suscripciones) }
        WidgetKind.Savings -> Ficha(R.string.metas_ahorro, R.string.panel_ahorro_detalle, Iconos.piggyBank, Tono.Normal) { it.go(Route.Metas) }
        WidgetKind.SavingsPot -> Ficha(R.string.panel_junta_bote, R.string.panel_junta_bote_detalle, Iconos.users, Tono.Normal) { it.go(Route.Juntas) }
        WidgetKind.SavingsTurns -> Ficha(R.string.panel_junta_turnos, R.string.panel_junta_turnos_detalle, Iconos.users, Tono.Normal) { it.go(Route.Juntas) }
        WidgetKind.Compare -> Ficha(R.string.comparar_comparar, R.string.panel_comparar_detalle, Iconos.chartColumn, Tono.Normal) { it.go(Route.Comparar()) }
    }
