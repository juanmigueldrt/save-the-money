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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.Subscription
import com.savethemoney.android.data.SubscriptionCycle
import com.savethemoney.android.data.SubscriptionList
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.AlLadoODebajo
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.Chip
import com.savethemoney.android.ui.components.ChipRow
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.Divider
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.LeadIcon
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.iconoPago
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.asoma
import com.savethemoney.android.ui.movimiento.luzLima
import com.savethemoney.android.ui.movimiento.recuerdaLuz
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.panel.esqueletoVisible
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros
import java.time.LocalDate

/** 52 Suscripciones: cuánto suman al mes y cuáles son, de más cara a más barata. Se apuntan y cambian como cualquier pago fijo. */
@Composable
fun Pantalla52(nav: Nav) {
    val finance = LocalSession.current.finance ?: return
    val planning = finance.planning
    val hoy = finance.today()
    val lista = planning.subscriptions
    var ciclo by rememberSaveable { mutableStateOf(SubscriptionCycle.All) }
    val recarga = rememberAction()
    val nueva = { nav.go(Route.FormPagoFijo(kind = RecurringKind.Subscription)) }
    val icono = { s: Subscription -> iconoPago(s.series, finance.category(s.series.categoryId)) }

    StmScreen(
        topBar = {
            CabeceraInterna(stringResource(R.string.suscripciones_suscripciones), nav::back) {
                BotonIcono(Iconos.plus, stringResource(R.string.suscripciones_anadir), nueva, tipo = TipoBoton.Tarjeta)
            }
        },
        destino = Destino(Tab.Mas, nav),
    ) {
        val estado = if (!planning.seriesLoaded) "carga" else if (lista.isEmpty) "vacia" else "lista"
        Column(Modifier.seFunde(estado, Movimiento.normal(), vista = "suscripciones"), verticalArrangement = Arrangement.spacedBy(Dimens.separacion)) {
            if (!planning.seriesLoaded) {
                // Al reintentar, el mensaje se queda y es su botón el que dice que está cargando.
                if (finance.isLoading && !recarga.busy) {
                    CargandoSuscripciones()
                } else {
                    Recado(Iconos.circleAlert, stringResource(R.string.suscripciones_no_llegan), stringResource(R.string.prestado_revisa_la_conexion), stringResource(R.string.comun_reintentar), recarga) {
                        recarga.run { finance.load() }
                    }
                }
                return@Column
            }
            AvisoDatosViejos(finance, planning.error, recarga.busy) { recarga.run { finance.load() } }
            if (lista.isEmpty) {
                Recado(Iconos.repeat, stringResource(R.string.suscripciones_ninguna), stringResource(R.string.suscripciones_anade_una), stringResource(R.string.suscripciones_anadir), onClick = nueva)
                return@Column
            }
            Total(lista)
            if (lista.ranking.isNotEmpty()) {
                ChipRow {
                    SubscriptionCycle.entries.forEach { c -> Chip(stringResource(c.nombre), selected = c == ciclo, onClick = { ciclo = c }) }
                }
                Lista(stringResource(R.string.suscripciones_de_mas_cara_a_mas_barata)) {
                    val elegidas = lista.ranking(ciclo)
                    if (elegidas.isEmpty()) Nota(stringResource(if (ciclo == SubscriptionCycle.Monthly) R.string.suscripciones_ninguna_mensual else R.string.suscripciones_ninguna_anual))
                    elegidas.forEachIndexed { i, s ->
                        key(s.series.id) {
                            if (i > 0) Divider(inset = 0.dp, endInset = 0.dp)
                            Box(Modifier.luzLima(recuerdaLuz(s.series.id))) { Fila(i + 1, s, icono(s), cicloYCobro(s, hoy)) { nav.go(Route.FormPagoFijo(s.series.id)) } }
                        }
                    }
                }
            }
            if (lista.later.isNotEmpty()) {
                Lista(stringResource(R.string.suscripciones_empiezan_mas_adelante)) {
                    lista.later.forEachIndexed { i, s ->
                        key(s.series.id) {
                            if (i > 0) Divider(inset = 0.dp, endInset = 0.dp)
                            val desde = stringResource(R.string.suscripciones_empieza_el, Fechas.cercana(s.series.startDay, hoy))
                            Fila(null, s, icono(s), desde) { nav.go(Route.FormPagoFijo(s.series.id)) }
                        }
                    }
                }
            }
        }
    }
}

private val SubscriptionCycle.nombre: Int
    get() = when (this) {
        SubscriptionCycle.All -> R.string.suscripciones_todas
        SubscriptionCycle.Monthly -> R.string.suscripciones_mensuales
        SubscriptionCycle.Yearly -> R.string.suscripciones_anuales
    }

/** «Mensual · día 30», «Anual · 4 mar» o «Cada trimestre · 4 mar»; y si va a precio de oferta. */
@Composable
internal fun cicloYCobro(s: Subscription, hoy: LocalDate): String {
    val next = s.next
    val cada = when {
        s.isMonthly -> stringResource(R.string.suscripciones_mensual)
        s.isYearly -> stringResource(R.string.suscripciones_anual)
        else -> s.series.recurrence.title
    }
    val cobro = when {
        next == null -> stringResource(R.string.suscripciones_sin_mas_cobros)
        s.isMonthly -> stringResource(R.string.suscripciones_dia, next.dayOfMonth)
        else -> Fechas.cercana(next, hoy)
    }
    val oferta = if (next != null && s.series.isIntro(next)) stringResource(R.string.suscripciones_de_oferta) else null
    return listOfNotNull(cada, cobro, oferta).joinToString(" · ")
}

@Composable
private fun Total(lista: SubscriptionList) = StmCard {
    val t = Stm.tokens
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.suscripciones_total_al_mes), style = StmType.detalle, color = t.texto2)
        Importe(-lista.monthly, style = StmType.cifraGrande)
        Text(
            pluralStringResource(R.plurals.suscripciones_al_ano, lista.ranking.size, Money.format(lista.yearly), lista.ranking.size),
            style = StmType.detalle, color = t.texto2,
        )
    }
}

/** Una suscripción: su [puesto], qué es, cuándo se cobra y lo que supone al mes. Con la letra grande, en una columna. */
@Composable
private fun Fila(puesto: Int?, s: Subscription, icono: Icono, detalle: String, onClick: () -> Unit) {
    val t = Stm.tokens
    val importe = @Composable {
        Column(horizontalAlignment = if (letraGrande()) Alignment.Start else Alignment.End) {
            Importe(-s.monthly)
            Text(stringResource(R.string.suscripciones_al_mes), style = StmType.micro, color = t.texto2)
        }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).tap(StmShapes.interior, onClick = onClick).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (puesto != null) Text("$puesto", Modifier.widthIn(min = 16.dp), style = StmType.cuerpoFuerte.numeros, color = t.texto2)
        LeadIcon(icono, t.relleno, t.texto, size = 44.dp)
        AlLadoODebajo(
            Modifier.weight(1f),
            nombre = {
                Column {
                    Text(s.series.trimmedName, style = StmType.cuerpoFuerte, color = t.texto)
                    Text(detalle, style = StmType.detalle, color = t.texto2)
                }
            },
            valor = importe,
        )
    }
}

/** Cargando: la forma del total y de la lista, quietas. */
@Composable
private fun CargandoSuscripciones() {
    if (!esqueletoVisible()) return
    val lee = stringResource(R.string.comun_cargando)
    Box(Modifier.asoma().fillMaxWidth().height(112.dp).clip(StmShapes.tarjeta).background(Stm.tokens.superficie).semantics { contentDescription = lee })
    StmCard(Modifier.asoma().fillMaxWidth()) {
        repeat(5) {
            Box(Modifier.fillMaxWidth().padding(vertical = 14.dp).height(20.dp).clip(StmShapes.grafico).background(Stm.tokens.rellenoFuerte))
        }
    }
}
