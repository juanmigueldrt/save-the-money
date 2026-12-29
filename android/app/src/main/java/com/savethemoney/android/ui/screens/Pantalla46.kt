package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.PendingCharge
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.Cambios
import com.savethemoney.android.ui.EnEstaCapa
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.AlLadoODebajo
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.DosBotones
import com.savethemoney.android.ui.components.Eleccion
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.FalloDe
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.Filas
import com.savethemoney.android.ui.components.HojaElegir
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.LeadIcon
import com.savethemoney.android.ui.components.LineaFila
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.iconoCategoria
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.FilasVivas
import com.savethemoney.android.ui.movimiento.LocalCierraCapa
import com.savethemoney.android.ui.movimiento.SeAbre
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import java.time.LocalDate
import kotlin.math.abs

/** 58 Por confirmar: los cargos de los pagos fijos que esperan a que digas si se han cobrado. */
@Composable
fun Pantalla58(nav: Nav) = PorConfirmar(nav, null)

/** 46 Confirmar un cargo: «Por confirmar» con la hoja de ese cargo abierta. */
@Composable
fun Pantalla46(nav: Nav, chargeId: String) {
    val planning = LocalSession.current.finance?.planning ?: return
    // Si ya se confirmó o saltó (aquí o en otro dispositivo), deja de estar pendiente: se dice y se vuelve.
    val item = rememberRow(chargeId) { id -> planning.pending.firstOrNull { it.id == id } } ?: return NoEncontrado(nav)
    PorConfirmar(nav, item)
}

@Composable
private fun PorConfirmar(nav: Nav, abierto: PendingCharge?) {
    val finance = LocalSession.current.finance ?: return
    val planning = finance.planning
    val hoy = finance.today()
    val action = rememberAction()
    var elegido by remember { mutableStateOf(abierto) }
    // Abierta solo para ese cargo, cerrar la hoja es volver.
    val cierra: () -> Unit = { if (abierto == null) elegido = null else nav.back() }
    val form = elegido?.let { rememberConfirmacion(it, finance, action, cierra) }
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.movimientos_por_confirmar), nav::back) },
        destino = Destino(Tab.Movimientos, nav),
        snackbar = action.error?.takeIf { form == null }?.let { e -> { Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { Snackbar(e) } } },
        overlay = form?.let { { HojaConfirmar(it, finance, action, cierra) } },
    ) {
        val pendientes = planning.pending
        SeAbre(pendientes.takeIf { it.isNotEmpty() }, deGolpe = true) { quedan ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Ayuda(stringResource(R.string.pendientes_aun_no_cuentan_en_tus_saldos))
                StmCard(padding = 0.dp) {
                    FilasVivas(quedan, { it.id }, lista = "pendientes", separador = { LineaFila() }) { item ->
                        FilaPendiente(
                            item, listOfNotNull(Fechas.diaLargo(item.charge.due, hoy), finance.account(item.series.accountId)?.name).joinToString(" · "),
                            iconoCategoria(finance.category(item.series.categoryId)), !action.busy, { elegido = item },
                        ) { action.run { planning.skip(item) } }
                    }
                }
            }
        }
        if (pendientes.isEmpty()) {
            EstadoPantalla(
                Iconos.circleCheck, stringResource(R.string.pendientes_nada_por_confirmar), stringResource(R.string.pendientes_todo_al_dia),
                stringResource(R.string.movimientos_ver_movimientos), onClick = { nav.tab(Tab.Movimientos) },
            )
        }
    }
    if (form?.eligeFecha == true) SelectorFecha(form.dia, { form.dia = it }) { form.eligeFecha = false }
}

@Composable
private fun FilaPendiente(item: PendingCharge, detalle: String, icono: Icono, enabled: Boolean, onConfirmar: () -> Unit, onSaltar: () -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp),
) {
    val t = Stm.tokens
    val importe = if (item.series.kind == RecurringKind.Income) abs(item.charge.amountMinor) else -abs(item.charge.amountMinor)
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        LeadIcon(icono, t.relleno, t.texto, 44.dp)
        AlLadoODebajo(
            Modifier.weight(1f),
            nombre = {
                Column {
                    Text(item.series.trimmedName, style = StmType.cuerpoFuerte, color = t.texto)
                    Text(detalle, style = StmType.detalle, color = t.texto2)
                }
            },
            valor = { Importe(importe) },
        )
    }
    DosBotones(
        Modifier.fillMaxWidth(),
        { m -> Boton(stringResource(R.string.comun_confirmar), onConfirmar, m, enabled = enabled) },
        { m -> Boton(stringResource(R.string.pendientes_no_se_ha_cobrado), onSaltar, m, TipoBoton.Secundario, enabled = enabled) },
    )
}

/** Lo que se puede cambiar de un cargo antes de apuntarlo. */
private class Confirmacion(
    val item: PendingCharge, importe: MutableState<String>, dia: MutableState<LocalDate>, cuenta: MutableState<String?>, categoria: MutableState<String?>, val cambios: Cambios,
) {
    var importe by importe
    var dia by dia
    var cuenta by cuenta
    var categoria by categoria
    var eligeFecha by mutableStateOf(false)
    val esIngreso = item.series.kind == RecurringKind.Income
}

@Composable
private fun rememberConfirmacion(item: PendingCharge, finance: FinanceModel, action: Action, cierra: () -> Unit): Confirmacion {
    val importe = rememberSaveable(item.id) { mutableStateOf(Money.input(abs(item.charge.amountMinor))) }
    val dia = rememberSaveable(item.id) { mutableStateOf(item.charge.due) }
    val cuenta = rememberSaveable(item.id) { mutableStateOf(item.series.accountId ?: finance.activeAccounts.firstOrNull { it.isDefault }?.id) }
    val categoria = rememberSaveable(item.id) { mutableStateOf(item.series.categoryId) }
    // Aquí y no en la hoja, que se cambia por otra al elegir la cuenta o la categoría.
    val cambios = recuerdaCambios(importe.value, dia.value, cuenta.value, categoria.value, accion = action, clave = item.id, cierra = cierra)
    return remember(item.id) { Confirmacion(item, importe, dia, cuenta, categoria, cambios) }
}

@Composable
private fun BoxScope.HojaConfirmar(form: Confirmacion, finance: FinanceModel, action: Action, onDismiss: () -> Unit) {
    var selector by remember { mutableStateOf<String?>(null) }
    val resources = LocalResources.current
    val sinCategoria = stringResource(R.string.comun_sin_categoria)
    val nombre = form.item.series.trimmedName
    when (selector) {
        "cuenta" -> HojaElegir(stringResource(R.string.comun_cuenta), finance.activeAccounts.map { a -> Eleccion(a.name, form.cuenta == a.id) { form.cuenta = a.id } }) { selector = null }
        "categoria" -> HojaElegir(
            stringResource(R.string.comun_categoria),
            listOf(Eleccion(sinCategoria, form.categoria == null) { form.categoria = null }) +
                finance.categories(if (form.esIngreso) CategoryKind.Income else CategoryKind.Expense).map { x -> Eleccion(x.name, form.categoria == x.id) { form.categoria = x.id } },
        ) { selector = null }
        else -> Hoja(stringResource(R.string.confirmar_cargo_confirmar_x, nombre), onDismiss) {
            form.cambios.EnEstaCapa()
            val cierra = LocalCierraCapa.current ?: onDismiss
            CampoNombre(
                stringResource(R.string.comun_importe), form.importe, { form.importe = it }, stringResource(R.string.confirmar_cargo_si_ha_cambiado), action.falta("importe", form.importe), dinero = true,
            )
            Column {
                Filas(
                    0.dp,
                    { FilaElegir(stringResource(R.string.confirmar_cargo_dia), Fechas.largo(form.dia, finance.today()), lado = 0.dp) { form.eligeFecha = true } },
                    {
                        FilaElegir(
                            stringResource(R.string.comun_cuenta), finance.account(form.cuenta)?.name ?: stringResource(R.string.comun_elige_una_cuenta), lado = 0.dp,
                            error = action.falta("cuenta", form.cuenta),
                        ) { selector = "cuenta" }
                    },
                    { FilaElegir(stringResource(R.string.comun_categoria), finance.category(form.categoria)?.name ?: sinCategoria, lado = 0.dp) { selector = "categoria" } },
                )
            }
            FalloDe(action)
            Boton(stringResource(R.string.comun_confirmar), {
                action.run {
                    val dinero = Money.entered(form.importe)?.takeIf { it > 0 } ?: noVale(resources.getString(R.string.confirmar_cargo_escribe_el_importe_por_ejemplo_12), "importe")
                    val cuenta = form.cuenta ?: noVale(resources.getString(R.string.confirmar_cargo_elige_la_cuenta_del_cargo), "cuenta")
                    finance.confirm(form.item, MovementDraft(cuenta, form.categoria, form.dia, if (form.esIngreso) dinero else -dinero, nombre))
                    action.yaEsta()
                    cierra()
                }
            }, Modifier.fillMaxWidth(), accion = action)
        }
    }
}
