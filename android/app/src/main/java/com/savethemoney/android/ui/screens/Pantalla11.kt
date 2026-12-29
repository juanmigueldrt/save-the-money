package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.CardInstallment
import com.savethemoney.android.data.CardPaymentMode
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.CreditCardCalculator
import com.savethemoney.android.data.CreditCardSummary
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.MovementText
import com.savethemoney.android.data.TransferDraft
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.Cifras
import com.savethemoney.android.ui.CreditCardModel
import com.savethemoney.android.ui.EnEstaCapa
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Alerta
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.Eleccion
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.FalloDe
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.HojaElegir
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.LineaFila
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.LocalCierraCapa
import com.savethemoney.android.ui.movimiento.LocalDinero
import com.savethemoney.android.ui.movimiento.SeAbre
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.alLlegar
import com.savethemoney.android.ui.movimiento.haLlegadoA
import com.savethemoney.android.ui.movimiento.oQuieta
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.recuerdaMedida
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.sitioDelDinero
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.resultado
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.trasGuardar
import com.savethemoney.android.ui.trasladoDePago
import java.time.LocalDate
import java.util.UUID
import kotlin.math.abs

/** Lo que se abre encima de una tarjeta. */
private enum class Encima { Pago, Borrar }

/** Del extracto abierto se enseñan estos; el resto, en la pantalla de la cuenta. */
private const val DEL_EXTRACTO = 8

/** 11 Una tarjeta: próximo cargo, uso, calendario de cargos, compras a plazos, de dónde se paga y el extracto abierto. */
@Composable
fun Pantalla11(nav: Nav, cardId: String?) {
    val finance = LocalSession.current.finance ?: return
    val cards = finance.cards
    val action = rememberAction()
    val vibra = recuerdaVibracion()
    var encima by rememberSaveable { mutableStateOf<Encima?>(null) }
    // De la pantalla y no de la hoja: si se pierde la respuesta, se cierra la hoja y se abre otra vez, sigue siendo el mismo pago.
    val pago = rememberSaveable(saver = PagoDeTarjeta.Saver) { PagoDeTarjeta() }
    // El pago que ya estaba guardado al mandar otro importe o día: su id, o vacío si no se ha podido leer.
    var yaGuardado by rememberSaveable { mutableStateOf<String?>(null) }
    val cuenta = rememberTarjeta(cardId, cards, action.busy)
    if (cuenta == null) {
        if (cards.isLoaded) return NoEncontrado(nav)
        return StmScreen(topBar = { CabeceraInterna(stringResource(R.string.tarjetas_tarjetas), nav::back) }, destino = Destino(Tab.Mas, nav)) { TarjetasSinCargar(finance) }
    }
    val resumen = cards.summary(cuenta)
    StmScreen(
        topBar = {
            CabeceraInterna(cuenta.name, nav::back) {
                BotonIcono(Iconos.settings2, stringResource(R.string.condiciones_tarjeta_condiciones), { nav.go(Route.CondicionesTarjeta(cuenta.id)) }, tipo = TipoBoton.Tarjeta)
                MenuTarjeta(
                    enabled = !action.busy,
                    onArchivar = {
                        action.run {
                            nav.trasGuardar({
                                finance.cambiaArchivado(cuenta)
                                vibra(Vibra.Leve)
                            })
                        }
                    },
                    onBorrar = { encima = Encima.Borrar },
                )
            }
        },
        destino = Destino(Tab.Mas, nav),
        snackbar = when {
            // Con la hoja del pago abierta, el fallo sale en ella.
            action.error != null && encima == null -> {
                { AvisoAbajo(action.error.orEmpty()) }
            }
            // Se queda hasta que se abre ese pago o la hoja: lo que se escribió no se ha guardado y no puede pasar por alto.
            yaGuardado != null && encima == null -> {
                { AvisoYaGuardado(finance.movement(yaGuardado.orEmpty()), finance, nav) { yaGuardado = null } }
            }
            else -> cards.error?.takeIf { cards.isLoaded }?.let { e -> { AvisoAbajo(e) } }
        },
        overlay = when (encima) {
            null -> null
            Encima.Pago -> {
                {
                    HojaPago(pago, cuenta, resumen, finance, action, { anterior ->
                        // Puede ser más antiguo que los cargados en Movimientos.
                        anterior.movimiento?.let { finance.tappedMovement = it }
                        yaGuardado = anterior.movimiento?.id.orEmpty()
                    }) { encima = null }
                }
            }
            Encima.Borrar -> {
                {
                    DialogoConfirmar(
                        stringResource(R.string.tarjetas_borrar_esta_tarjeta), stringResource(R.string.cuenta_se_borran_tambien_todos_sus), stringResource(R.string.comun_borrar), { encima = null }, marcha = action,
                    ) {
                        action.run {
                            finance.deleteAccount(cuenta)
                            action.cierra(nav)
                        }
                    }
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                resumen != null -> {
                    // A la vez: el saldo nuevo con el cargo que se acaba de pagar diría que no llega.
                    val (visto, saldo) = alLlegar(resumen to finance.account(resumen.terms.payFromAccountId)?.let(finance::balance))
                    Detalle(cuenta, visto, saldo, finance, nav) {
                        action.error = null
                        yaGuardado = null
                        // Por si acabó de guardarse con la hoja ya cerrada.
                        pago.siguiente()
                        encima = Encima.Pago
                    }
                }
                !cards.isLoaded -> TarjetasSinCargar(finance)
                else -> EstadoPantalla(
                    Iconos.creditCard, stringResource(R.string.panel_faltan_datos_de_tu_tarjeta), stringResource(R.string.tarjeta_pon_el_limite_el_dia_del), stringResource(R.string.tarjeta_configurar_tarjeta),
                ) { nav.go(Route.CondicionesTarjeta(cuenta.id)) }
            }
        }
    }
}

/** «Ya se guardó un pago de 280,16 € del 24 dic.», con «Ver» para corregirlo ahí. Con los importes ocultos, sin la cifra. */
@Composable
private fun AvisoYaGuardado(pago: Movement?, finance: FinanceModel, nav: Nav, onVer: () -> Unit) {
    if (pago == null) return AvisoAbajo(stringResource(R.string.tarjeta_ya_se_guardo_un_pago))
    val dia = Fechas.cercana(pago.day, finance.today())
    val texto = if (Money.display.hidesAmounts) stringResource(R.string.tarjeta_ya_se_guardo_un_pago_del, dia) else stringResource(R.string.tarjeta_ya_se_guardo_un_pago_de, Money.format(abs(pago.amountMinor)), dia)
    AvisoAbajo(texto, stringResource(R.string.tarjeta_ver_el_pago)) {
        onVer()
        finance.tappedMovement = pago
        nav.go(Route.DetalleMovimiento(pago.id))
    }
}

/** La tarjeta mientras exista. Al archivarla o borrarla sigue siendo la última que se vio hasta que [ocupado] acaba (como [rememberMovimiento]). */
@Composable
private fun rememberTarjeta(id: String?, cards: CreditCardModel, ocupado: Boolean): Account? {
    val ultima = remember(id) { arrayOfNulls<Account>(1) }
    val actual = cards.card(id)
    if (actual != null || !ocupado) ultima[0] = actual
    return ultima[0]
}

@Composable
private fun Detalle(cuenta: Account, s: CreditCardSummary, saldo: Long?, finance: FinanceModel, nav: Nav, onPagar: () -> Unit) {
    val resources = LocalResources.current
    val proximo = s.next
    val cierre = stringResource(R.string.tarjeta_el_extracto_se_cierra, fechaLarga(s.openStatement, resources))
    val titulo = if (proximo == null) stringResource(R.string.comun_proximo_cargo) else stringResource(R.string.tarjeta_proximo_cargo_dia, fechaLarga(proximo.due, resources))
    val medida = recuerdaMedida(s.usedFraction.barra(), "tarjeta:${cuenta.id}")
    val avisa = medida.haLlegadoA(s.limiteDeAviso)
    // Juntas: el hueco del aviso se abre con su separación.
    Column {
        CargoDestacado(titulo, proximo?.amount ?: 0, cierre)
        SeAbre(s.terms.alertPercent?.takeIf { s.isOverAlert && avisa }) {
            Column(Modifier.padding(top = 12.dp)) {
                val queda = if (s.available < 0) stringResource(R.string.tarjeta_lo_pasas_por, Money.format(-s.available)) else stringResource(R.string.tarjeta_te_quedan, Money.format(s.available))
                Alerta(stringResource(R.string.tarjeta_has_pasado_del_limite, it), queda)
            }
        }
    }
    if (s.uncategorizedCredits.isNotEmpty()) Alerta(pluralStringResource(R.plurals.tarjeta_hay_abonos_sin_categoria_sin, s.uncategorizedCredits.size, s.uncategorizedCredits.size))
    if (s.unresolvedInstallments.isNotEmpty()) Alerta(pluralStringResource(R.plurals.tarjeta_no_se_han_podido_cargar_las, s.unresolvedInstallments.size, s.unresolvedInstallments.size), error = true)
    if (s.movementsTruncated) Alerta(stringResource(R.string.tarjeta_los_extractos_sin_cobrar_tienen, CreditCardModel.CYCLE_LIMIT), error = true)
    StmCard { Uso(s, medida, recuerdaEntrada("tarjeta", cosa = s.terms.accountId)) }
    Cargos(s)
    if (s.terms.paymentMode.isRevolving) CosteDeAplazar(s)
    Plazos(cuenta, s, finance, nav)
    PagaDesde(s, saldo, finance, onPagar)
    ExtractoAbierto(cuenta, s, finance, nav)
}

@Composable
private fun Cargos(s: CreditCardSummary) {
    val resources = LocalResources.current
    // Los últimos sin nada que cobrar no dicen nada.
    val cargos = s.pending.dropLastWhile { it.amount == 0L }.ifEmpty { s.pending.take(1) }
    Grupo(
        stringResource(R.string.panel_proximos_cargos),
        *cargos.map { p ->
            @Composable {
                val dia = fechaLarga(p.due, resources)
                FilaDato(
                    if (p.isEstimate) stringResource(R.string.tarjeta_cargo_estimado, dia) else dia, desglose(p, s.terms.paymentMode, resources).replaceFirstChar(Char::uppercase),
                ) { Importe(-p.amount) }
            }
        }.toTypedArray(),
    )
    Ayuda(
        when (s.terms.paymentDelayMonths) {
            0 -> stringResource(R.string.tarjeta_extracto_se_cobra_ese_mes, s.terms.statementDay, s.terms.paymentDay)
            1 -> stringResource(R.string.tarjeta_extracto_se_cobra_mes_siguiente, s.terms.statementDay, s.terms.paymentDay)
            else -> stringResource(R.string.tarjeta_extracto_se_cobra_meses_despues, s.terms.statementDay, s.terms.paymentDay, s.terms.paymentDelayMonths)
        },
    )
}

/** Con cuota fija o pago mínimo: la deuda, cuándo se acaba y lo que cuesta. */
@Composable
private fun CosteDeAplazar(s: CreditCardSummary) {
    val fin = s.payoff
    val cuota = s.terms.fixedPayment?.takeIf { s.terms.paymentMode == CardPaymentMode.Fixed }
    Grupo(
        stringResource(R.string.tarjeta_lo_que_cuesta_aplazar),
        { FilaDato(stringResource(R.string.tarjeta_deuda_con_intereses), Money.escrito(s.revolvingBalance), stringResource(R.string.tarjeta_tin, tasa(s.terms.revolvingRate))) },
        if (cuota == null) null else ({ FilaDato(stringResource(R.string.condiciones_tarjeta_cuota_al_mes), Money.escrito(cuota)) }),
        { FilaDato(stringResource(R.string.tarjeta_intereses_en_cargos, s.pending.size)) { Importe(-s.interestInPayments) } },
        if (fin == null) null else ({
            FilaDato(stringResource(R.string.tarjeta_terminas_de_pagar_en), pluralStringResource(R.plurals.planes_meses, fin.months, fin.months), stringResource(R.string.tarjeta_sin_compras_nuevas))
        }),
        if (fin == null) null else ({ FilaDato(stringResource(R.string.aplazar_compra_intereses_en_total)) { Importe(-fin.interest) } }),
    )
    if (fin == null && s.revolvingBalance > 0) Alerta(stringResource(R.string.tarjeta_la_deuda_no_baja), stringResource(R.string.tarjeta_la_cuota_no_llega_a_cubrir), error = true)
    Ayuda(stringResource(R.string.tarjeta_si_pagas_todo))
}

@Composable
private fun Plazos(cuenta: Account, s: CreditCardSummary, finance: FinanceModel, nav: Nav) {
    val t = Stm.tokens
    val cards = finance.cards
    val planes = cards.plans(cuenta)
    val compras = cards.movements(cuenta).associateBy { it.id }
    val aplazables = cards.deferrable(cuenta).isNotEmpty()
    Grupo(
        stringResource(R.string.tarjeta_compras_a_plazos),
        // Sin la compra no se sabe la cuota: lo dice el aviso de arriba.
        *planes.mapNotNull { plan -> compras[plan.movementId]?.let { plan to it } }.map { (plan, compra) ->
            @Composable {
                val quedan = CreditCardCalculator.remainingInstallments(plan, compra, s)
                val total = -compra.amountMinor
                FilaElegir(
                    MovementText.display(compra.description),
                    detalle = stringResource(R.string.tarjeta_en_meses, Money.format(total), pluralStringResource(R.plurals.planes_meses, plan.months, plan.months), Fechas.cercana(compra.day, finance.today())),
                    cifra = {
                        Column(horizontalAlignment = if (letraGrande()) Alignment.Start else Alignment.End) {
                            // «41,66 €/mes» es un importe suelto: los euros en negrita y «/mes» en normal.
                            ImporteSuelto(ImporteEscrito.conPlantilla(stringResource(R.string.tarjeta_mes), Money.escrito(CardInstallment.payment(total, plan.months, plan.rate))), StmType.cuerpoFuerte, t.texto)
                            Text(if (quedan == 0) stringResource(R.string.tarjeta_pagada) else pluralStringResource(R.plurals.tarjeta_quedan_cuotas, quedan, quedan), style = StmType.detalle, color = t.texto2)
                        }
                    },
                ) { nav.go(Route.AplazarCompra(cuenta.id, compra.id)) }
            }
        }.toTypedArray(),
        {
            Boton(
                stringResource(if (planes.isEmpty()) R.string.tarjeta_pagar_una_a_plazos else R.string.tarjeta_pagar_otra_a_plazos), { nav.go(Route.AplazarCompra(cuenta.id)) },
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 12.dp), TipoBoton.Secundario, Iconos.calendarDays, enabled = aplazables,
            )
        },
    )
    if (planes.isEmpty()) {
        Ayuda(stringResource(R.string.tarjeta_las_compras_de_50_o_mas, tasa(s.terms.installmentRate)))
    } else if (!aplazables) {
        Ayuda(stringResource(R.string.tarjeta_para_aplazar_otra_compra_tiene_que))
    }
}

/** [saldo], el de la cuenta de la que se paga. */
@Composable
private fun PagaDesde(s: CreditCardSummary, saldo: Long?, finance: FinanceModel, onPagar: () -> Unit) {
    val origen = finance.account(s.terms.payFromAccountId)
    val cargo = s.next?.amount ?: 0
    val falta = if (saldo == null) 0 else cargo - saldo
    Grupo(
        stringResource(R.string.condiciones_tarjeta_se_paga_desde),
        if (origen == null || saldo == null) {
            { Text(stringResource(R.string.tarjeta_elige_en_condiciones_la_cuenta), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = StmType.cuerpo, color = Stm.tokens.texto2) }
        } else {
            {
                FilaDato(origen.name, stringResource(if (cargo > 0 && falta <= 0) R.string.tarjeta_hay_saldo else R.string.tarjeta_saldo_actual)) {
                    ImporteSuelto(Money.escrito(saldo), StmType.cuerpoFuerte, Stm.tokens.texto, Modifier.sitioDelDinero(Cifras.pagaTarjeta(s.terms.accountId)), rueda = true)
                }
            }
        },
        // Con el pago apuntado ya no hace falta: se cierra, y «Deshacer» lo abre otra vez.
        if (s.isUpToDate) null else ({ Boton(stringResource(R.string.tarjeta_apuntar_el_pago), onPagar, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 12.dp)) }),
    )
    // Recién pagado, el próximo cargo es el del extracto abierto: aún no se avisa.
    if (!s.isUpToDate && cargo > 0 && falta > 0) Alerta(stringResource(R.string.tarjeta_no_llega_para_el_proximo_cargo), stringResource(R.string.tarjeta_faltan, Money.format(falta)), error = true)
    Ayuda(stringResource(R.string.tarjeta_el_pago_se_apunta_como), Iconos.info)
}

@Composable
private fun ExtractoAbierto(cuenta: Account, s: CreditCardSummary, finance: FinanceModel, nav: Nav) {
    val hoy = finance.today()
    val inicio = s.terms.cycleStart(s.openStatement)
    val delCiclo = finance.cards.movements(cuenta).filter { !it.day.isBefore(inicio) && it.day.isBefore(s.openStatement) }.sortedByDescending { it.day }
    if (delCiclo.isEmpty()) return
    Grupo(
        stringResource(R.string.tarjeta_extracto_abierto_desde, fechaLarga(inicio, LocalResources.current)),
        *delCiclo.take(DEL_EXTRACTO).map { m ->
            @Composable {
                val categoria = finance.category(m.categoryId)?.name ?: stringResource(R.string.comun_sin_categoria)
                FilaMovimiento(m, finance, "${Fechas.dia(m.day, hoy)} · $categoria") {
                    // Puede ser más antiguo que los cargados en Movimientos.
                    finance.tappedMovement = m
                    nav.go(Route.DetalleMovimiento(m.id))
                }
            }
        }.toTypedArray(),
        if (delCiclo.size <= DEL_EXTRACTO) null else ({
            Boton(
                stringResource(R.string.tarjeta_ver_todos), { nav.go(Route.Cuenta(cuenta.id)) },
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 12.dp), TipoBoton.Secundario,
            )
        }),
    )
}

/** Apuntar el pago: una transferencia de la cuenta a la tarjeta, ya rellena con el próximo cargo. [onYaGuardado]: no se apunta, porque el anterior sí entró. */
@Composable
private fun BoxScope.HojaPago(
    pago: PagoDeTarjeta, cuenta: Account, s: CreditCardSummary?, finance: FinanceModel, action: Action, onYaGuardado: (PagoAnterior) -> Unit, onDismiss: () -> Unit,
) {
    val hoy = finance.today()
    val dinero = LocalDinero.current
    val resources = LocalResources.current
    // El de al abrirla: al apuntar el pago deja de ser el próximo, y la hoja aún se está cerrando.
    val proximo = remember(s == null) { s?.next?.takeIf { it.amount > 0 } }
    val cuentas = finance.activeAccounts.filter { it.id != cuenta.id && !it.kind.isLiability }
    var importe by rememberSaveable { mutableStateOf(proximo?.let { Money.input(it.amount) }.orEmpty()) }
    var dia by rememberSaveable { mutableStateOf(proximo?.due?.takeIf { !it.isAfter(hoy) } ?: hoy) }
    var desde by rememberSaveable { mutableStateOf(s?.terms?.payFromAccountId?.takeIf { origen -> cuentas.any { it.id == origen } }) }
    var eligeCuenta by rememberSaveable { mutableStateOf(false) }
    var eligeDia by remember { mutableStateOf(false) }
    val cambios = recuerdaCambios(importe, dia, desde, accion = action, cierra = onDismiss)
    // Se cierre como se cierre. Al girar el móvil también pasa por aquí, pero el pago ya se ha guardado con su marca.
    DisposableEffect(pago) { onDispose(pago::siguiente) }
    if (eligeCuenta) {
        HojaElegir(stringResource(R.string.movimientos_desde_2), cuentas.map { a -> Eleccion(a.name, a.id == desde) { desde = a.id } }) { eligeCuenta = false }
        return
    }
    Hoja(stringResource(R.string.tarjeta_pago_de_la_tarjeta), onDismiss) {
        cambios.EnEstaCapa()
        val cierra = LocalCierraCapa.current ?: onDismiss
        CampoNombre(stringResource(R.string.comun_importe), importe, { importe = it }, if (proximo == null) null else stringResource(R.string.tarjeta_es_el_proximo_cargo), action.falta("importe", importe), dinero = true)
        Column {
            FilaElegir(stringResource(R.string.tarjeta_dia), Fechas.largo(dia, hoy), lado = 0.dp) { eligeDia = true }
            LineaFila(0.dp)
            FilaElegir(stringResource(R.string.movimientos_desde_2), finance.account(desde)?.name ?: stringResource(R.string.comun_elige_una_cuenta), lado = 0.dp, error = action.falta("cuenta", desde)) { eligeCuenta = true }
        }
        Ayuda(stringResource(R.string.tarjeta_se_apuntan_dos))
        FalloDe(action)
        Boton(
            stringResource(R.string.tarjeta_apuntar),
            {
                action.run {
                    val valor = Money.entered(importe)?.takeIf { it > 0 } ?: noVale(resources.getString(R.string.comun_el_importe_no_es_valido), "importe")
                    val origen = desde ?: noVale(resources.getString(R.string.tarjeta_elige_la_cuenta), "cuenta")
                    // Lo de debajo de la hoja no cambia hasta que llega el dinero.
                    dinero.oQuieta {
                        // Si lo guardado es otro pago, no hay ✓: se cierra y el aviso lo cuenta.
                        val anterior = pago.apunta(finance, origen, cuenta, dia, valor)
                        if (anterior != null) {
                            cambios.deja()
                            onYaGuardado(anterior)
                        } else {
                            action.yaEsta()
                        }
                        cierra()
                        // Desde otra cuenta no hay de dónde salga: la de la pantalla es la de las condiciones.
                        if (anterior == null && origen == s?.terms?.payFromAccountId) {
                            val traslado = trasladoDePago(valor, cuenta.id)
                            finance.deshacer.traslado = traslado
                            dinero?.suelta(traslado, todo = true)
                        }
                    }
                }
            },
            Modifier.fillMaxWidth(), accion = action,
        )
    }
    if (eligeDia) SelectorFecha(dia, { dia = it }) { eligeDia = false }
}

/**
 * El pago que se está apuntando. Mientras se vea lo escrito, su id es el mismo: repetirlo no lo apunta dos veces, tampoco si Android
 * rehace la pantalla con el pago ya guardado y la hoja sin cerrar. Al cerrarla, [siguiente] pone otro id si se guardó; si no, sigue
 * siendo el mismo pago.
 *
 * Si se perdió la respuesta y ahora se manda otro importe o día, el servidor contesta que ese id ya está guardado con otros datos: el
 * pago anterior sí entró. Casi siempre se está corrigiendo ese, así que no se apunta otro: se devuelve el guardado para cambiarlo.
 */
internal class PagoDeTarjeta(id: String = UUID.randomUUID().toString(), private var guardado: Boolean = false) {
    var id = id
        private set

    suspend fun apunta(finance: FinanceModel, desde: String, tarjeta: Account, dia: LocalDate, importe: Long): PagoAnterior? {
        try {
            finance.transfer(pagoDeTarjeta(id, desde, tarjeta, finance.categories(CategoryKind.Transfer).firstOrNull()?.id, dia, importe))
        } catch (e: AppError) {
            if (e.message != TransferDraft.STORED_WITH_OTHER_DATA) throw e
            guardado = true
            // Sin conexión no se puede leer cuál es, pero que entró ya se sabe.
            return PagoAnterior(resultado { finance.movements(tarjeta) }.getOrNull()?.firstOrNull { it.transferId == id })
        }
        guardado = true
        return null
    }

    /** La hoja se ha cerrado: si el pago se guardó, el que se escriba después ya es otro. */
    fun siguiente() {
        if (!guardado) return
        id = UUID.randomUUID().toString()
        guardado = false
    }

    companion object {
        val Saver = listSaver<PagoDeTarjeta, Any>(save = { listOf(it.id, it.guardado) }, restore = { PagoDeTarjeta(it[0] as String, it[1] as Boolean) })
    }
}

/** El pago que ya estaba guardado, visto desde la tarjeta. Sin [movimiento] si no se ha podido leer. */
internal class PagoAnterior(val movimiento: Movement?)

/** El pago de una tarjeta, con los mismos conceptos que en iPhone. */
internal fun pagoDeTarjeta(id: String, desde: String, tarjeta: Account, categoria: String?, dia: LocalDate, importe: Long) =
    TransferDraft(id, desde, tarjeta.id, categoria, dia, importe, "Pago de ${tarjeta.name}", "Pago de la tarjeta")
