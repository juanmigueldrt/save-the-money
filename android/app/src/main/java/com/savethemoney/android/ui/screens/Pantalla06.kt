package com.savethemoney.android.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.InvestmentBalance
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.monthEndBalances
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.CampoDeSaldo
import com.savethemoney.android.ui.Cifras
import com.savethemoney.android.ui.EnEstaCapa
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.avisoDeDeuda
import com.savethemoney.android.ui.components.Alerta
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.DosBotones
import com.savethemoney.android.ui.components.FalloDe
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.GraficoLinea
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.LineaFila
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.eligeOpcion
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.frases
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.LocalCierraCapa
import com.savethemoney.android.ui.movimiento.PuntoDeOpcion
import com.savethemoney.android.ui.movimiento.SeAbre
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.alLlegar
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.sitioDelDinero
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.panel.Menu
import com.savethemoney.android.ui.panel.OpcionMenu
import com.savethemoney.android.ui.panel.menuAbierto
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.trasGuardar
import java.util.UUID

/** Lo que se abre encima de una cuenta. */
private enum class EnCuenta { Ajuste, Incluye, Borrar }

/** 06 Una cuenta: saldo y su evolución, actualizarlo, transferir, lo que tiene invertido y sus movimientos por días. */
@Composable
fun Pantalla06(nav: Nav, accountId: String) {
    val session = LocalSession.current
    val finance = session.finance ?: return
    val action = rememberAction()
    val vibra = recuerdaVibracion()
    val account = rememberMientras(accountId, action.busy, finance::account) ?: return NoEncontrado(nav)
    val resources = LocalResources.current
    val contestada = rememberContestada(action)
    var lista by remember(account.id) { mutableStateOf<List<Movement>?>(null) }
    var fallo by remember(account.id) { mutableStateOf<String?>(null) }
    var encima by rememberSaveable { mutableStateOf<EnCuenta?>(null) }
    LaunchedEffect(account.id) { finance.showList(account.id, "") }
    LaunchedEffect(account.id, finance.recent) {
        try {
            lista = finance.movements(account)
            fallo = null
        } catch (e: AppError) {
            // Se queda la lista que había, con el aviso: no es lo mismo que una cuenta sin movimientos.
            fallo = resources.getString(R.string.cuenta_no_se_han_podido_cargar_los, e.message)
        }
    }
    val pregunta = finance.unansweredAccounts.any { it.id == account.id }
    StmScreen(
        topBar = {
            CabeceraInterna(account.name, nav::back) {
                BotonIcono(Iconos.pencil, stringResource(R.string.comun_editar), { nav.go(Route.FormCuenta(account.id)) }, tipo = TipoBoton.Tarjeta)
                MenuCuenta(
                    account, enabled = !action.busy, onImportar = { nav.go(Route.ImportarCsv(account.id)) },
                    onArchivar = {
                        action.run {
                            nav.trasGuardar({
                                finance.cambiaArchivado(account)
                                vibra(Vibra.Leve)
                            }) { if (!account.isArchived) nav.back() }
                        }
                    },
                    onBorrar = { encima = EnCuenta.Borrar },
                )
            }
        },
        destino = Destino(Tab.Mas, nav),
        // Con una hoja abierta, el fallo sale en ella.
        snackbar = when {
            encima != null -> null
            action.error != null -> {
                { AvisoAbajo(action.error.orEmpty()) }
            }
            contestada.value != null -> {
                { AvisoContestada(contestada, finance, action) }
            }
            else -> null
        },
        overlay = when (encima) {
            null -> null
            EnCuenta.Ajuste -> {
                { HojaAjusteSaldo(finance, account, action) { encima = null } }
            }
            EnCuenta.Incluye -> {
                { HojaIncluye(finance, account, action, contestada) { encima = null } }
            }
            EnCuenta.Borrar -> {
                {
                    DialogoConfirmar(stringResource(R.string.cuenta_borrar_esta_cuenta), stringResource(R.string.cuenta_se_borran_tambien_todos_sus), stringResource(R.string.comun_borrar), { encima = null }, marcha = action) {
                        action.run {
                            finance.deleteAccount(account)
                            action.cierra(nav)
                        }
                    }
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (pregunta) PreguntaBroker(account, !action.busy) { action.contesta(finance, account, it, contestada) }
            Saldo(account, lista, finance)
            fallo?.let { Alerta(it, error = true) }
            if (account.kind == AccountKind.Investment && (pregunta || account.investmentBalance != null)) {
                Grupo(null, {
                    val (valor, detalle) = when (account.investmentBalance) {
                        InvestmentBalance.Everything -> R.string.cuenta_todo to R.string.cuenta_efectivo_e_inversiones
                        InvestmentBalance.Cash -> R.string.cuenta_solo_efectivo to R.string.cuenta_suman_el_saldo_y_la_cartera
                        null -> R.string.cuenta_sin_contestar to null
                    }
                    FilaElegir(stringResource(R.string.cuenta_que_incluye_el_saldo), stringResource(valor), detalle?.let { stringResource(it) }) {
                        action.error = null
                        encima = EnCuenta.Incluye
                    }
                })
            }
            DosBotones(
                Modifier.fillMaxWidth(),
                { m ->
                    Boton(stringResource(R.string.cuenta_actualizar_saldo), {
                        action.error = null
                        encima = EnCuenta.Ajuste
                    }, m, TipoBoton.Tarjeta, accion = action)
                },
                { m -> Boton(stringResource(R.string.cuenta_transferir), { nav.go(Route.FormMovimiento(accountId = account.id, transfer = true)) }, m, TipoBoton.Tarjeta) },
            )
            val activos = finance.investments.portfolio.positions.filter { it.holding.accountId == account.id }
            if (activos.isNotEmpty()) {
                Grupo(
                    stringResource(R.string.cuenta_activos_en_esta_cuenta),
                    *activos.map { p -> @Composable { FilaActivo(p, finance.investments) { nav.go(Route.Activo(p.holding.id)) } } }.toTypedArray(),
                )
            }
            Movimientos(account, finance, nav)
        }
    }
}

/** El saldo, cómo ha ido en seis meses y, si no suma en el patrimonio, por qué. */
@Composable
private fun Saldo(account: Account, lista: List<Movement>?, finance: FinanceModel) = StmCard {
    val saldo = finance.balance(account)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Etiqueta(stringResource(R.string.cuenta_saldo))
            ImporteSuelto(Money.escrito(saldo), StmType.cifraGrande, Stm.tokens.texto, Modifier.sitioDelDinero(Cifras.cuenta(account.id)), rueda = true, clave = "cuenta:${account.id}")
        }
        if (lista != null) {
            val serie = monthEndBalances(saldo, lista, finance.today())
            GraficoLinea(serie, deCifraACifra(Money.format(serie.first()), Money.format(serie.last())), 90.dp, entrada = recuerdaEntrada("cuenta", cosa = account.id), clave = "cuenta:${account.id}")
            Text(stringResource(R.string.cuenta_ultimos_6_meses), style = StmType.micro, color = Stm.tokens.texto2)
        }
        when {
            account.isArchived -> Etiqueta(stringResource(R.string.cuenta_archivada_no_cuenta))
            !account.includeInNetWorth -> Etiqueta(stringResource(R.string.patrimonio_fuera_no_suma))
            porQueNoSuma(account, finance) != null -> Etiqueta(stringResource(R.string.cuenta_no_suma_ya_cuentan))
        }
    }
}

@Composable
private fun Movimientos(account: Account, finance: FinanceModel, nav: Nav) {
    // La lista de la cuenta va por páginas (ORC-85); la del gráfico es aparte.
    val suya = finance.list.accountId == account.id
    val filas = key(account.id) { alLlegar(if (suya) finance.list.rows.filter { it.id !in finance.borrando } else emptyList()) }
    SeAbre(filas.takeIf { it.isNotEmpty() }, deGolpe = true) { vistas ->
        ListaMovimientos(vistas, finance, "cuenta:${account.id}") { m ->
            finance.tappedMovement = m
            nav.go(Route.DetalleMovimiento(m.id))
        }
    }
    when {
        filas.isNotEmpty() -> Unit
        !suya || finance.isLoadingList -> CargandoLista()
        finance.listError == null -> Ayuda(stringResource(R.string.cuenta_todavia_no_hay_movimientos_en_esta))
    }
    if (suya) PieLista(finance)
}

@Composable
private fun MenuCuenta(account: Account, enabled: Boolean, onImportar: () -> Unit, onArchivar: () -> Unit, onBorrar: () -> Unit) = Box {
    var menu by remember { mutableStateOf(false) }
    val boton = remember { FocusRequester() }
    val elige = { hace: () -> Unit ->
        menu = false
        hace()
    }
    BotonIcono(Iconos.ellipsis, stringResource(R.string.comun_mas_opciones), { menu = true }, Modifier.menuAbierto(menu, boton), TipoBoton.Tarjeta, enabled)
    Menu(menu, { menu = false }, boton) {
        OpcionMenu(Iconos.download, stringResource(R.string.importar_csv_importar_csv)) { elige(onImportar) }
        OpcionMenu(if (account.isArchived) Iconos.eye else Iconos.eyeOff, stringResource(if (account.isArchived) R.string.comun_desarchivar else R.string.comun_archivar)) { elige(onArchivar) }
        OpcionMenu(Iconos.trash2, stringResource(R.string.cuenta_borrar_cuenta_y_movimientos), color = Stm.tokens.error) { elige(onBorrar) }
    }
}

/** «Actualizar saldo»: escribes lo que marca el banco y se apunta hoy un «AJUSTE DE SALDO» por la diferencia. */
@Composable
private fun BoxScope.HojaAjusteSaldo(finance: FinanceModel, account: Account, action: Action, cerrar: () -> Unit) {
    val resources = LocalResources.current
    val actual = finance.balance(account)
    var real by rememberSaveable { mutableStateOf("") }
    val cambios = recuerdaCambios(real, accion = action, cierra = cerrar)
    // Uno por saldo de partida: si se pierde la respuesta, repetirlo sigue siendo el mismo ajuste.
    val id = rememberSaveable(actual) { UUID.randomUUID().toString() }
    val diferencia = Money.entered(real)?.let { it - actual }
    Hoja(stringResource(R.string.cuenta_actualizar_saldo), cerrar) {
        cambios.EnEstaCapa()
        val cierra = LocalCierraCapa.current ?: cerrar
        FilaDato(stringResource(R.string.cuenta_saldo_en_la_app), lado = 0.dp) { CifraFila(Money.escrito(actual)) }
        CampoNombre(
            stringResource(R.string.cuenta_saldo_real), real, { real = it }, null, action.falta("saldo", real), foco = true, dinero = true, cuentas = true,
            aviso = avisoDeDeuda(CampoDeSaldo.Real, account.kind, real, resources.frases()),
        )
        if (diferencia != null) FilaDato(stringResource(R.string.cuenta_ajuste), lado = 0.dp) { Importe(diferencia) }
        Ayuda(stringResource(R.string.cuenta_se_apunta_un_movimiento_ajuste_de))
        FalloDe(action)
        Boton(stringResource(R.string.comun_guardar), {
            action.run {
                val valor = Money.entered(real) ?: noVale(resources.getString(R.string.cuenta_escribe_el_saldo_por_ejemplo_1), "saldo")
                finance.adjustBalance(account, valor, id)
                action.yaEsta()
                cierra()
            }
        }, Modifier.fillMaxWidth(), accion = action)
    }
}

/** «Qué incluye el saldo»: todo o solo el efectivo. Sin contestar, no sale ninguna marcada. */
@Composable
private fun BoxScope.HojaIncluye(finance: FinanceModel, account: Account, action: Action, contestada: MutableState<Contestada?>, cerrar: () -> Unit) {
    var elegido by rememberSaveable { mutableStateOf(account.investmentBalance) }
    val cambios = recuerdaCambios(elegido, accion = action, cierra = cerrar)
    Hoja(stringResource(R.string.cuenta_que_incluye_el_saldo), cerrar, "${account.name} · ${Money.format(finance.balance(account))}") {
        cambios.EnEstaCapa()
        val cierra = LocalCierraCapa.current ?: cerrar
        Column(Modifier.selectableGroup()) {
            OpcionIncluye(R.string.patrimonio_si_todo, R.string.cuenta_todo_detalle, elegido == InvestmentBalance.Everything) { elegido = InvestmentBalance.Everything }
            LineaFila(0.dp)
            OpcionIncluye(R.string.patrimonio_no_solo_efectivo, R.string.cuenta_solo_efectivo_detalle, elegido == InvestmentBalance.Cash) { elegido = InvestmentBalance.Cash }
        }
        Ayuda(stringResource(R.string.cuenta_se_guarda_en_tu_cuenta))
        FalloDe(action)
        Boton(stringResource(R.string.comun_guardar), {
            elegido?.let {
                if (it == account.investmentBalance) {
                    cierra()
                } else {
                    action.contesta(finance, account, it, contestada) {
                        action.yaEsta()
                        cierra()
                    }
                }
            }
        }, Modifier.fillMaxWidth(), enabled = elegido != null, accion = action)
    }
}

@Composable
private fun OpcionIncluye(@StringRes nombre: Int, @StringRes detalle: Int, elegida: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 64.dp).eligeOpcion(elegida, onClick).padding(vertical = 8.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val t = Stm.tokens
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(nombre), style = if (elegida) StmType.cuerpoFuerte else StmType.cuerpo, color = t.texto)
        Text(stringResource(detalle), style = StmType.detalle, color = t.texto2)
    }
    PuntoDeOpcion(elegida)
}
