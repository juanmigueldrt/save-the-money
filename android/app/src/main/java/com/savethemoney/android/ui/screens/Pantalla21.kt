package com.savethemoney.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Recurrence
import com.savethemoney.android.data.RecurrenceUnit
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.RecurringSeries
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.ICONOS_DE_PAGO
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.Btn
import com.savethemoney.android.ui.components.BtnKind
import com.savethemoney.android.ui.components.ChipRow
import com.savethemoney.android.ui.components.Divider
import com.savethemoney.android.ui.components.FalloDe
import com.savethemoney.android.ui.components.FilledField
import com.savethemoney.android.ui.components.ListCard
import com.savethemoney.android.ui.components.ListItem
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.SelectorSheet
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.StmDialog
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.StmSwitch
import com.savethemoney.android.ui.components.TopBar
import com.savethemoney.android.ui.components.tapSelect
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.icons.StmIcons
import com.savethemoney.android.ui.movimiento.SeAbreSi
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.trasGuardar

/** 21 Nuevo o editar pago fijo: tipo, importe, periodicidad, precio de oferta con contador de cargos y avisos. */
@Composable
fun Pantalla21(nav: Nav, seriesId: String?, nuevo: RecurringKind? = null) {
    val session = LocalSession.current
    val finance = session.finance ?: return
    val planning = finance.planning
    val c = Stm.colors
    val action = rememberAction()
    val vibra = recuerdaVibracion()
    val editando = rememberFila(seriesId, action.busy) { id -> planning.series.firstOrNull { it.id == id } }
    if (seriesId != null && editando == null) return NoEncontrado(nav)
    val base = editando
    val tipos = RecurringKind.entries
    var kind by rememberSaveable(base) { mutableIntStateOf(tipos.indexOf(base?.kind ?: nuevo ?: RecurringKind.Subscription)) }
    var name by rememberSaveable(base) { mutableStateOf(base?.name ?: "") }
    var amount by rememberSaveable(base) { mutableStateOf(base?.let { Money.format(it.amountMinor, symbol = false) } ?: "") }
    var cada by remember(base) { mutableStateOf(base?.recurrence ?: Recurrence.Monthly) }
    var unaVez by rememberSaveable(base) { mutableStateOf(base?.isOneOff ?: false) }
    var fecha by rememberSaveable(base) { mutableStateOf(base?.startDay ?: finance.today()) }
    var conFin by rememberSaveable(base) { mutableStateOf(base?.endDay != null && !base.isOneOff) }
    var fin by rememberSaveable(base) { mutableStateOf(base?.endDay ?: finance.today()) }
    var cuenta by rememberSaveable(base) { mutableStateOf(base?.accountId) }
    var categoria by rememberSaveable(base) { mutableStateOf(base?.categoryId) }
    var offer by rememberSaveable(base) { mutableStateOf(base?.hasIntro ?: false) }
    var offerPrice by rememberSaveable(base) { mutableStateOf(base?.introMinor?.let { Money.format(it, symbol = false) } ?: "") }
    var charges by rememberSaveable(base) { mutableIntStateOf(base?.introCharges ?: 3) }
    var remind by rememberSaveable(base) { mutableStateOf(base == null || base.remindDaysBefore != null) }
    var dias by rememberSaveable(base) { mutableIntStateOf(base?.remindDaysBefore ?: 1) }
    var pendiente by rememberSaveable(base) { mutableStateOf(base?.createsPending ?: true) }
    var icono by rememberSaveable(base) { mutableStateOf(base?.icon) }
    // Identificador del pago fijo nuevo, uno por formulario: reintentar el alta con el mismo no crea otro.
    val idPago = rememberSaveable { java.util.UUID.randomUUID().toString() }
    var selector by remember { mutableStateOf<String?>(null) }
    var eligeFecha by remember { mutableStateOf<String?>(null) }
    var confirmar by remember { mutableStateOf(false) }
    recuerdaCambios(kind, name, amount, cada, unaVez, fecha, conFin, fin, cuenta, categoria, offer, offerPrice, charges, remind, dias, pendiente, icono, accion = action, clave = base)
    val esIngreso = tipos[kind] == RecurringKind.Income
    val tipoCategoria = if (esIngreso) CategoryKind.Income else CategoryKind.Expense
    val resources = LocalResources.current

    // Los campos se comprueban en el orden en que se ven: se avisa del primero.
    fun guardar() = action.run {
        RecurringSeries("", "", name, amountMinor = 1, startsOn = fecha.toString()).issue?.let { noVale(it, "nombre") }
        val dinero = Money.entered(amount)?.takeIf { it > 0 } ?: noVale(resources.getString(R.string.comun_el_importe_no_es_valido), "importe")
        val conOferta = offer && !esIngreso && !unaVez
        val oferta = if (conOferta) Money.entered(offerPrice)?.takeIf { it > 0 } ?: noVale(resources.getString(R.string.form_pago_fijo_el_precio_de_oferta_no_es), "oferta") else null
        val item = (editando ?: RecurringSeries(idPago, planning.household.id, name, amountMinor = dinero, startsOn = fecha.toString())).copy(
            name = name, kind = tipos[kind], amountMinor = dinero, accountId = cuenta, categoryId = categoria,
            every = if (unaVez) 1 else cada.every, unit = if (unaVez) RecurrenceUnit.Month else cada.unit, startsOn = fecha.toString(),
            // Una sola vez: termina el mismo día que empieza (docs/decisiones/pagos.md).
            endsOn = if (unaVez) fecha.toString() else if (conFin) fin.toString() else null,
            remindDaysBefore = if (remind) dias else null, introMinor = oferta, introCharges = if (conOferta) charges else null,
            createsPending = pendiente, icon = icono,
        ).let {
            // Con fecha pasada también se pide confirmarlo: si no, no habría forma de marcarlo.
            if (unaVez && it.pendingDay?.isAfter(fecha) != false) it.copy(pendingFrom = fecha.toString()) else it
        }
        item.issue?.let { noVale(it) }
        planning.save(item)
        action.cierra(nav)
    }

    StmScreen(
        topBar = {
            TopBar(if (editando != null) stringResource(R.string.form_pago_fijo_editar_pago_fijo) else stringResource(R.string.form_pago_fijo_nuevo_pago_fijo), navIcon = StmIcons.close, onNav = nav::back) {
                Btn(stringResource(R.string.comun_guardar), ::guardar, kind = BtnKind.Text, accion = action)
            }
        },
        snackbar = action.fallo?.let { e -> { Snackbar(e) } },
        overlay = when {
            confirmar && editando != null -> {
                {
                    StmDialog(
                        stringResource(R.string.form_pago_fijo_que_quieres_hacer_con_este_pago),
                        stringResource(R.string.form_pago_fijo_si_dejas_de_pagarlo_se_guarda),
                        icon = StmIcons.deleteForever,
                        onDismiss = { confirmar = false },
                        actions = { Btn(stringResource(R.string.comun_cancelar), { confirmar = false }, kind = BtnKind.Text) },
                    ) {
                        FalloDe(action, Modifier.padding(top = 16.dp))
                        Spacer(Modifier.height(16.dp))
                        Btn(stringResource(R.string.form_pago_fijo_dejar_de_pagarlo_desde_hoy), {
                            action.run {
                                planning.save(editando.copy(endsOn = maxOf(editando.startDay, finance.today()).toString()))
                                action.cierra(nav)
                            }
                        }, Modifier.fillMaxWidth(), kind = BtnKind.Tonal, accion = action)
                        Spacer(Modifier.height(8.dp))
                        Btn(stringResource(R.string.form_pago_fijo_borrarlo_con_sus_pendientes), {
                            action.run {
                                planning.delete(editando)
                                action.cierra(nav)
                            }
                        }, Modifier.fillMaxWidth(), kind = BtnKind.Error, accion = action, cargando = stringResource(R.string.comun_borrando), hecho = stringResource(R.string.comun_borrado))
                    }
                }
            }
            selector != null -> {
                {
                    val cerrar = { selector = null }
                    when (selector) {
                        "cada" -> SelectorSheet(
                            stringResource(R.string.form_movimiento_frecuencia),
                            (if (tipos[kind] == RecurringKind.Subscription) emptyList() else listOf<Pair<String, () -> Unit>>(stringResource(R.string.pagos_una_vez) to { unaVez = true })) +
                                (if (cada in Recurrence.Common) Recurrence.Common else Recurrence.Common + cada).map { r ->
                                    r.title to {
                                        cada = r
                                        unaVez = false
                                    }
                                },
                            cerrar,
                        )
                        "icono" -> HojaIcono(icono, {
                            icono = it
                            selector = null
                        }, cerrar)
                        "cuenta" -> SelectorSheet(
                            stringResource(R.string.comun_cuenta),
                            listOf<Pair<String, () -> Unit>>(stringResource(R.string.form_pago_fijo_sin_cuenta) to { cuenta = null }) + finance.activeAccounts.map { a -> a.name to { cuenta = a.id } },
                            cerrar,
                        )
                        else -> SelectorSheet(
                            stringResource(R.string.comun_categoria),
                            listOf<Pair<String, () -> Unit>>(stringResource(R.string.comun_sin_categoria) to { categoria = null }) + finance.categories(tipoCategoria).map { x -> x.name to { categoria = x.id } },
                            cerrar,
                        )
                    }
                }
            }
            else -> null
        },
    ) {
        Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Segmented(
                tipos.map { it.title }, kind,
                { nuevo ->
                    kind = nuevo
                    // Una suscripción siempre se repite.
                    if (tipos[nuevo] == RecurringKind.Subscription) unaVez = false
                    // Una categoría de gasto no vale para un ingreso, y al revés.
                    val quiere = if (tipos[nuevo] == RecurringKind.Income) CategoryKind.Income else CategoryKind.Expense
                    if (finance.category(categoria)?.kind != quiere) categoria = null
                },
            )
            val sinNombre = action.falta("nombre", name)
            FilledField(stringResource(R.string.comun_nombre), name, { name = it }, supporting = sinNombre, error = sinNombre != null)
            FilledField(
                stringResource(R.string.icono_icono), stringResource(ICONOS_DE_PAGO.firstOrNull { it.simbolo == icono }?.nombre ?: R.string.icono_automatico),
                trailing = StmIcons.arrowDropDown, onClick = { selector = "icono" },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val sinImporte = action.falta("importe", amount)
                FilledField(
                    stringResource(R.string.comun_importe), amount, { amount = it }, Modifier.weight(1f), suffix = "€", keyboard = KeyboardType.Decimal, calculator = true,
                    supporting = sinImporte, error = sinImporte != null,
                )
                FilledField(stringResource(R.string.comun_cada), if (unaVez) stringResource(R.string.pagos_una_vez) else periodo(cada), modifier = Modifier.weight(1f), trailing = StmIcons.arrowDropDown, onClick = { selector = "cada" })
            }
            FilledField(
                if (unaVez) stringResource(R.string.comun_fecha) else if (editando != null) stringResource(R.string.form_pago_fijo_desde) else stringResource(R.string.comun_proximo_cargo), Fechas.largo(fecha, finance.today()),
                trailing = StmIcons.calendarToday, onClick = { eligeFecha = "inicio" },
            )
            if (!esIngreso && !unaVez) Column {
                ListCard {
                    ListItem(
                        stringResource(R.string.form_pago_fijo_precio_de_oferta_al_principio), stringResource(R.string.form_pago_fijo_por_ejemplo_3_meses_a_5),
                        trailing = { StmSwitch(offer) { offer = it } },
                    )
                }
                SeAbreSi(offer) {
                    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val sinOferta = action.falta("oferta", offerPrice)
                        FilledField(
                            stringResource(R.string.form_pago_fijo_precio_de_oferta), offerPrice, { offerPrice = it }, Modifier.weight(1f),
                            suffix = "€", keyboard = KeyboardType.Decimal, calculator = true, supporting = sinOferta, error = sinOferta != null,
                        )
                        Stepper(pluralStringResource(R.plurals.form_pago_fijo_cargos, charges, charges), if (charges > 1) ({ charges-- }) else null, if (charges < 36) ({ charges++ }) else null)
                    }
                }
            }
            Column {
                ListCard {
                    ListItem(stringResource(R.string.form_pago_fijo_solo_lo_ves_tu))
                    Divider(inset = 16.dp)
                    ListItem(stringResource(R.string.form_pago_fijo_avisarme, textoAviso(dias)), trailing = { StmSwitch(remind) { remind = it } })
                }
                // Lo que el diseño no dibuja y iOS sí permite va debajo, para no mover lo anterior.
                SeAbreSi(remind) {
                    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.form_pago_fijo_cuando_avisar), Modifier.weight(1f), style = StmType.bodyLarge, color = c.onSurface)
                        Stepper(if (dias == 0) stringResource(R.string.form_pago_fijo_mismo_dia) else pluralStringResource(R.plurals.form_pago_fijo_dias, dias, dias), if (dias > 0) ({ dias-- }) else null, if (dias < 14) ({ dias++ }) else null)
                    }
                }
            }
            FilledField(stringResource(R.string.comun_cuenta), finance.account(cuenta)?.name ?: stringResource(R.string.form_pago_fijo_sin_cuenta), trailing = StmIcons.arrowDropDown, onClick = { selector = "cuenta" })
            FilledField(stringResource(R.string.comun_categoria), finance.category(categoria)?.name ?: stringResource(R.string.comun_sin_categoria), trailing = StmIcons.arrowDropDown, onClick = { selector = "categoria" })
            ListCard {
                ListItem(
                    stringResource(R.string.form_pago_fijo_apuntarlo_como_pendiente_al_llegar),
                    stringResource(R.string.form_pago_fijo_el_dia_del_cargo_aparece_en),
                    supportingLines = Int.MAX_VALUE,
                    headlineLines = 2,
                    trailing = { StmSwitch(pendiente) { pendiente = it } },
                )
            }
            if (!unaVez) Column {
                ListCard {
                    ListItem(stringResource(R.string.form_pago_fijo_tiene_fecha_de_fin), trailing = { StmSwitch(conFin) { conFin = it } })
                }
                SeAbreSi(conFin) {
                    FilledField(
                        stringResource(R.string.form_pago_fijo_ultimo_cargo), Fechas.largo(fin, finance.today()), modifier = Modifier.padding(top = 16.dp), trailing = StmIcons.calendarToday,
                        onClick = { eligeFecha = "fin" },
                    )
                }
            }
            if (editando != null) {
                Btn(
                    if (editando.isArchived) stringResource(R.string.form_pago_fijo_reactivar) else stringResource(R.string.form_pago_fijo_archivar_ya_no_se_paga),
                    {
                        action.run {
                            nav.trasGuardar({
                                finance.cambiaArchivado(editando)
                                vibra(Vibra.Leve)
                            })
                        }
                    },
                    kind = BtnKind.Text,
                )
                Btn(stringResource(R.string.comun_borrar), { confirmar = true }, kind = BtnKind.Text, color = c.error)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
    eligeFecha?.let { campo ->
        SelectorFecha(if (campo == "fin") fin else fecha, { if (campo == "fin") fin = it else fecha = it }) { eligeFecha = null }
    }
}

/** Elegir el icono de un pago fijo. «Automático» (nulo) deja que lo ponga la app. */
@Composable
private fun BoxScope.HojaIcono(elegido: String?, onPick: (String?) -> Unit, onDismiss: () -> Unit) = Hoja(stringResource(R.string.icono_icono), onDismiss) {
    val t = Stm.tokens
    ChipRow(Modifier.fillMaxWidth().selectableGroup()) {
        ICONOS_DE_PAGO.forEach { opcion ->
            val puesto = opcion.simbolo == elegido
            Box(
                Modifier.size(56.dp).clip(StmShapes.interior).background(if (puesto) t.contraste else t.relleno).tapSelect(puesto, Role.RadioButton) { onPick(opcion.simbolo) },
                contentAlignment = Alignment.Center,
            ) { StmIcon(opcion.icono, if (puesto) t.sobreContraste else t.texto, size = 24.dp, contentDescription = stringResource(opcion.nombre)) }
        }
    }
    Btn(stringResource(R.string.icono_automatico), { onPick(null) }, kind = BtnKind.Text)
}
