package com.savethemoney.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.ComparisonFilter
import com.savethemoney.android.data.LoanDirection
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.TextosComparar
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.FilaGrande
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.panel.EstadoTarjeta
import com.savethemoney.android.ui.panel.datosComparar
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo

/** Una sección de «Más» o de «Ajustes». */
internal class Seccion(val icono: Icono, val nombre: String, val detalle: String, val abre: (Nav) -> Unit) {
    constructor(icono: Icono, nombre: String, detalle: String, route: Route) : this(icono, nombre, detalle, { it.go(route) })
}

/** 30 Más: las secciones que no están en la barra; los ajustes, en el botón de arriba. */
@Composable
fun Pantalla30(nav: Nav) {
    val finance = LocalSession.current.finance
    val metas = finance?.planning?.goals.orEmpty().count { !it.isArchived }
    val juntas = finance?.circles?.circles.orEmpty().count { !it.isArchived }
    val prestado = finance?.loans?.let { listOf(it.book(LoanDirection.OwedToMe), it.book(LoanDirection.IOwe)) }.orEmpty()
    val vencidos = prestado.sumOf { it.overdue.size }
    val pendientes = prestado.sumOf { it.open.size }
    LaunchedEffect(finance, finance?.recent, finance?.loadedAt, finance?.categories) { finance?.loadComparison() }
    StmScreen(
        topBar = {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = Dimens.margenPantalla),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.nav_mas), Modifier.weight(1f).semantics { heading() }, style = StmType.titulo, color = Stm.tokens.texto)
                BotonIcono(Iconos.settings2, stringResource(R.string.mas_ajustes), { nav.go(Route.Ajustes) }, tipo = TipoBoton.Tarjeta)
            }
        },
        destino = Destino(Tab.Mas, nav),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.separacion)) {
            Secciones(
                nav,
                Seccion(Iconos.repeat, stringResource(R.string.suscripciones_suscripciones), finance?.let { suscripciones(it) } ?: stringResource(R.string.panel_suscripciones_detalle), Route.Suscripciones),
                Seccion(
                    Iconos.handCoins, stringResource(R.string.prestado_prestado),
                    when {
                        vencidos > 0 -> pluralStringResource(R.plurals.mas_prestamos_vencidos, vencidos, vencidos)
                        pendientes > 0 -> pluralStringResource(R.plurals.mas_prestamos_pendientes, pendientes, pendientes)
                        else -> stringResource(R.string.panel_prestado_detalle)
                    },
                    Route.Prestado,
                ),
                Seccion(
                    Iconos.piggyBank, stringResource(R.string.metas_ahorro),
                    listOfNotNull(
                        if (metas > 0) pluralStringResource(R.plurals.mas_metas, metas, metas) else null,
                        if (juntas > 0) pluralStringResource(R.plurals.mas_juntas, juntas, juntas) else null,
                    ).joinToString(" · ").ifEmpty { stringResource(R.string.panel_ahorro_detalle) },
                    if (metas == 0 && juntas > 0) Route.Juntas else Route.Metas,
                ),
                Seccion(Iconos.chartColumn, stringResource(R.string.comparar_comparar), finance?.let { comparacion(it) } ?: stringResource(R.string.panel_comparar_detalle), Route.Comparar()),
                Seccion(Iconos.arrowLeftRight, stringResource(R.string.flujo_flujo_de_caja), stringResource(R.string.flujo_de_donde_viene_y_a_donde), Route.Flujo),
            )
            Secciones(
                nav,
                Seccion(Iconos.chartPie, stringResource(R.string.presupuesto_presupuesto), stringResource(R.string.mas_presupuesto_detalle), Route.Presupuesto),
                Seccion(Iconos.creditCard, stringResource(R.string.tarjetas_tarjetas), stringResource(R.string.mas_tarjetas_detalle), Route.Tarjetas),
                Seccion(Iconos.trendingUp, stringResource(R.string.mas_patrimonio), stringResource(R.string.mas_patrimonio_detalle), Route.Patrimonio),
                Seccion(Iconos.users, stringResource(R.string.hogar_hogar), stringResource(R.string.mas_hogar_detalle), Route.Hogar),
            )
            Secciones(nav, Seccion(Iconos.key, stringResource(R.string.ia_tu_clave), stringResource(R.string.ia_para_usar), Route.ClaveIa))
        }
    }
}

/** «5, la próxima el lunes 28» o, si falta más de una semana, «5, la próxima el 4 de marzo». Nulo si no hay ninguna. */
@Composable
private fun suscripciones(finance: FinanceModel): String? {
    val lista = finance.planning.subscriptions
    val cuantas = lista.ranking.size
    if (cuantas == 0) return null
    val hoy = finance.today()
    val dia = lista.next?.next ?: return pluralStringResource(R.plurals.mas_suscripciones, cuantas, cuantas)
    return when {
        dia == hoy -> stringResource(R.string.mas_suscripciones_hoy, cuantas)
        dia.isBefore(hoy.plusDays(7)) -> stringResource(R.string.mas_suscripciones_el, cuantas, Fechas.diaSemana(dia).lowercase())
        else -> stringResource(R.string.mas_suscripciones_el, cuantas, stringResource(R.string.comun_dia_de_mes, dia.dayOfMonth, Fechas.mes(dia)))
    }
}

/** «5 % más que en noviembre». Nulo si aún no hay con qué comparar. */
@Composable
private fun comparacion(finance: FinanceModel): String? {
    val datos = (datosComparar(finance) as? EstadoTarjeta.Lista)?.datos ?: return null
    val resources = LocalResources.current
    return TextosComparar(datos, ComparisonFilter.Expense, resources, Money.display).corto().let { "${it.first} ${it.second}" }
}

@Composable
internal fun Secciones(nav: Nav, vararg secciones: Seccion) =
    Column(Modifier.fillMaxWidth().clip(StmShapes.tarjeta).background(Stm.tokens.superficie).padding(horizontal = 16.dp, vertical = 4.dp)) {
        secciones.forEachIndexed { i, s ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Stm.tokens.borde))
            FilaGrande(s.icono, s.nombre, s.detalle, flecha = true) { s.abre(nav) }
        }
    }
