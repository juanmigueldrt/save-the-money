package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.NetWorth
import com.savethemoney.android.data.NetWorthPoint
import com.savethemoney.android.data.NetWorthProjection
import com.savethemoney.android.ui.Cifras
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.Vista
import com.savethemoney.android.ui.components.Alerta
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.FilaGrande
import com.savethemoney.android.ui.components.Filas
import com.savethemoney.android.ui.components.GraficoLinea
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.LineaFila
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.iconoCuenta
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.CifraQueRueda
import com.savethemoney.android.ui.movimiento.SeAbre
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.sitioDelDinero
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros
import com.savethemoney.android.ui.titulo
import kotlin.math.abs

/** 17 Patrimonio: cuánto hay de verdad, cómo ha cambiado, lo que tienes, lo que debes y la previsión de fin de año. */
@Composable
fun Pantalla17(nav: Nav) {
    val session = LocalSession.current
    val finance = session.finance ?: return
    val tracking = finance.tracking
    val action = rememberAction()
    val contestada = rememberContestada(action)
    var rango by rememberSaveable { mutableIntStateOf(1) }
    var archivadas by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(finance.recent) { tracking.loadMovements() }
    LaunchedEffect(Unit) { tracking.loadScores() }
    val cargando = finance.isLoading || action.busy
    val reintentar = { action.run { finance.load() } }
    val vacio = finance.loadedAt != null && finance.accounts.isEmpty() && finance.investments.activeHoldings.isEmpty()
    StmScreen(
        topBar = {
            CabeceraInterna(stringResource(R.string.patrimonio_patrimonio), nav::back) {
                BotonIcono(
                    if (Vista.incognito) Iconos.eyeOff else Iconos.eye, stringResource(if (Vista.incognito) R.string.comun_mostrar_importes else R.string.comun_ocultar_importes),
                    { session.setIncognito(!Vista.incognito) }, tipo = TipoBoton.Tarjeta,
                )
                BotonIcono(Iconos.plus, stringResource(R.string.patrimonio_anadir_cuenta), { nav.go(Route.FormCuenta()) }, tipo = TipoBoton.Tarjeta)
            }
        },
        destino = Destino(Tab.Mas, nav),
        snackbar = when {
            action.error != null -> {
                { AvisoAbajo(action.error.orEmpty()) }
            }
            contestada.value != null -> {
                { AvisoContestada(contestada, finance, action) }
            }
            finance.loadedAt != null && tracking.error != null -> {
                { AvisoAbajo(tracking.error.orEmpty()) }
            }
            else -> null
        },
        overlay = if (!archivadas) null else ({ HojaArchivadas(finance, nav) { archivadas = false } }),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                finance.loadedAt == null && cargando -> CargandoLista()
                finance.loadedAt == null -> EstadoPantalla(
                    Iconos.circleAlert, stringResource(R.string.patrimonio_no_llega), stringResource(R.string.patrimonio_revisa_la_conexion),
                    stringResource(R.string.comun_reintentar), Iconos.rotateCw, error = true, onClick = reintentar,
                )
                vacio -> EstadoPantalla(
                    Iconos.trendingUp, stringResource(R.string.patrimonio_aun_no_hay_cuentas), stringResource(R.string.patrimonio_anade_la_primera),
                    stringResource(R.string.patrimonio_anadir_cuenta), Iconos.plus,
                ) { nav.go(Route.FormCuenta()) }
                else -> {
                    finance.unansweredAccounts.forEach { cuenta ->
                        PreguntaBroker(cuenta, !action.busy) { action.contesta(finance, cuenta, it, contestada) }
                    }
                    if (!finance.investments.isLoaded && !cargando) {
                        Alerta(stringResource(R.string.patrimonio_faltan_tus_inversiones), stringResource(R.string.patrimonio_sin_ellas_no_sabemos), error = true)
                        Boton(stringResource(R.string.comun_reintentar), reintentar, Modifier.fillMaxWidth(), TipoBoton.Contraste, Iconos.rotateCw)
                    }
                    Neto(finance, rango) { rango = it }
                    LoQueTienesYDebes(finance, nav)
                    Prevision(finance)
                    Tambien(finance, nav)
                    val cuantas = finance.archivedAccounts.size
                    if (cuantas > 0) {
                        Grupo(null, {
                            FilaElegir(
                                stringResource(R.string.patrimonio_cuentas_archivadas),
                                cifra = { CifraQueRueda("$cuantas", StmType.cuerpoFuerte.numeros, Stm.tokens.texto, clave = "patrimonio.archivadas") },
                            ) { archivadas = true }
                        })
                    }
                    Ayuda(stringResource(R.string.patrimonio_suma_tus_cuentas))
                }
            }
        }
    }
}

/** El patrimonio al final de los últimos [meses]. Vacío mientras falten los movimientos o los activos: la línea sería otra. */
@Composable
private fun rememberHistoria(finance: FinanceModel, meses: Int): List<NetWorthPoint> {
    val tracking = finance.tracking
    val inversion = finance.investments
    val listo = finance.netWorth != null && tracking.amountsLoaded
    // Rehacer el patrimonio recorre todos los movimientos: solo cuando cambian sus datos, no en cada recomposición.
    val datos = listOf(tracking.amounts, finance.accounts, inversion.holdings, inversion.trades, inversion.prices, listo, tracking.today())
    return remember(datos, meses) { if (listo) tracking.history(finance.accounts, meses, inversion) else emptyList() }
}

@Composable
private fun Neto(finance: FinanceModel, rango: Int, onRango: (Int) -> Unit) = StmCard {
    val t = Stm.tokens
    val hoy = finance.netWorth
    val historia = rememberHistoria(finance, listOf(2, 7, 13, finance.tracking.monthsWithData)[rango])
    val tramo = listOf(R.string.patrimonio_en_1_mes, R.string.patrimonio_en_6_meses, R.string.patrimonio_en_1_ano, R.string.patrimonio_desde_el_principio)[rango]
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Etiqueta(stringResource(R.string.patrimonio_patrimonio_neto))
            ImporteSuelto(hoy?.let { Money.escrito(it.net) } ?: ImporteEscrito.texto("—"), StmType.cifraEnorme, t.texto, rueda = true)
        }
        if (historia.isNotEmpty()) {
            Cambio(historia.last().net - historia.first().net, stringResource(tramo))
            GraficoLinea(historia.map { it.net }, deCifraACifra(Money.format(historia.first().net), Money.format(historia.last().net)), 120.dp, entrada = recuerdaEntrada("patrimonio"))
        }
        Periodos(
            listOf(stringResource(R.string.patrimonio_1_mes), stringResource(R.string.patrimonio_6_meses), stringResource(R.string.patrimonio_1_ano), stringResource(R.string.patrimonio_todo)),
            rango, onRango,
        )
    }
}

/** Cada cuenta en su lado, según el signo de su saldo. Las que no suman lo dicen, para que los totales cuadren con lo que se ve. */
@Composable
private fun LoQueTienesYDebes(finance: FinanceModel, nav: Nav) {
    val hoy = finance.netWorth
    val (debes, tienes) = finance.activeAccounts.partition { a -> finance.balance(a).let { it < 0 || (it == 0L && a.kind.isLiability) } }
    val filaCuenta = @Composable { a: Account ->
        val noSuma = porQueNoSuma(a, finance)
        FilaConIcono(
            iconoCuenta(a.kind), a.name, noSuma ?: if (a.isDefault) stringResource(R.string.patrimonio_predeterminada) else null,
            onClick = { nav.go(if (a.kind == AccountKind.CreditCard) Route.Tarjeta(a.id) else Route.Cuenta(a.id)) },
        ) {
            ImporteSuelto(
                Money.escrito(abs(finance.balance(a))), StmType.cuerpoFuerte, if (noSuma != null) Stm.tokens.texto2 else Stm.tokens.texto,
                Modifier.sitioDelDinero(Cifras.fila(a.id)), rueda = true, clave = Cifras.fila(a.id),
            )
        }
    }
    val activos = if (hoy == null) emptyList() else NetWorth.countedHoldings(finance.accounts, finance.investments.holdings, finance.investments.trades)
    val filas = buildList {
        // La misma cifra que la tarjeta «Saldo total» del panel, que abre esta pantalla. Sin inversiones repetiría la del título.
        if (hoy != null && hoy.investments > 0) add(FilaPatrimonio.EnCuentas)
        tienes.forEach { add(FilaPatrimonio.Cuenta(it)) }
        if (activos.isNotEmpty()) add(FilaPatrimonio.Inversiones)
    }
    GrupoConTotal(stringResource(R.string.patrimonio_lo_que_tienes), hoy?.let { Money.escrito(it.assets) } ?: ImporteEscrito.texto("—"), filas, { it.id }, "patrimonio.tienes") { fila ->
        when (fila) {
            FilaPatrimonio.EnCuentas -> FilaDato(stringResource(R.string.patrimonio_en_tus_cuentas)) {
                ImporteSuelto(Money.escrito(hoy?.inAccounts ?: 0), StmType.cuerpoFuerte, Stm.tokens.texto, rueda = true, clave = "patrimonio.cuentas")
            }
            is FilaPatrimonio.Cuenta -> filaCuenta(fila.cuenta)
            FilaPatrimonio.Inversiones -> {
                val cuantos = pluralStringResource(R.plurals.patrimonio_activos, activos.size, activos.size)
                val donde = activos.map { finance.account(it.accountId) }.distinct().singleOrNull()
                FilaConIcono(
                    Iconos.chartColumn, stringResource(R.string.patrimonio_inversiones), if (donde == null) cuantos else stringResource(R.string.patrimonio_activos_en, cuantos, donde.name),
                    onClick = { nav.go(Route.Cartera) },
                ) { CifraFila(Money.escrito(hoy?.investments ?: 0)) }
            }
        }
    }
    SeAbre(debes.takeIf { it.isNotEmpty() }) { suyas ->
        GrupoConTotal(stringResource(R.string.patrimonio_lo_que_debes), hoy?.let { Money.escrito(it.liabilities) } ?: ImporteEscrito.texto("—"), suyas, { it.id }, "patrimonio.debes") { filaCuenta(it) }
    }
}

/** Las filas de «Lo que tienes». */
private sealed interface FilaPatrimonio {
    val id: String

    data object EnCuentas : FilaPatrimonio {
        override val id = "cuentas"
    }

    data class Cuenta(val cuenta: Account) : FilaPatrimonio {
        override val id get() = cuenta.id
    }

    data object Inversiones : FilaPatrimonio {
        override val id = "inversiones"
    }
}

/** «A final de año». En diciembre o sin historia no hay nada que predecir. */
@Composable
private fun Prevision(finance: FinanceModel) {
    val historia = rememberHistoria(finance, 7)
    val prevision = remember(historia) { if (historia.isEmpty()) null else NetWorthProjection.of(historia) } ?: return
    // El primer punto de la previsión es el mes en curso, que ya está en la historia.
    val previstos = prevision.points.drop(1).map { it.second }
    StmCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Etiqueta(stringResource(R.string.patrimonio_a_final_de_ano))
                ImporteSuelto(Money.escrito(prevision.endOfYear), StmType.cifraGrande, Stm.tokens.texto)
            }
            GraficoLinea(historia.map { it.net } + previstos, deCifraACifra(Money.format(historia.first().net), Money.format(prevision.endOfYear)), 96.dp, previstos.size, recuerdaEntrada("patrimonio.prevision", cola = true))
            Etiqueta(stringResource(R.string.patrimonio_si_sigue_como_los_ultimos_meses, Money.format(prevision.monthlyChange)))
        }
    }
}

/** Lo que cuelga de aquí y no es una cuenta. */
@Composable
private fun Tambien(finance: FinanceModel, nav: Nav) = StmCard(padding = 0.dp) {
    val score = finance.tracking.latestScore
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        FilaGrande(Iconos.chartColumn, stringResource(R.string.patrimonio_inversiones), stringResource(R.string.patrimonio_inversiones_detalle), flecha = true) { nav.go(Route.Cartera) }
        LineaFila(0.dp)
        FilaGrande(Iconos.fileText, stringResource(R.string.informes_informes), stringResource(R.string.patrimonio_informes_detalle), flecha = true) { nav.go(Route.Informes) }
        LineaFila(0.dp)
        FilaGrande(
            Iconos.shieldCheck, stringResource(R.string.score_score_crediticio),
            if (score == null) stringResource(R.string.score_apunta_el_que_te_da) else stringResource(R.string.score_de_2, score.score, score.maxScore, stringResource(score.rating.titulo)), flecha = true,
        ) { nav.go(Route.Score) }
    }
}

@Composable
private fun BoxScope.HojaArchivadas(finance: FinanceModel, nav: Nav, onDismiss: () -> Unit) =
    Hoja(stringResource(R.string.patrimonio_cuentas_archivadas), onDismiss, stringResource(R.string.patrimonio_abrelas_para_verlas)) {
        Column {
            Filas(
                0.dp,
                *finance.archivedAccounts.map { a ->
                    @Composable {
                        FilaElegir(a.name, detalle = stringResource(a.kind.titulo), lado = 0.dp, cifra = { ImporteSuelto(Money.escrito(finance.balance(a)), StmType.cuerpoFuerte, Stm.tokens.texto) }) {
                            onDismiss()
                            nav.go(Route.Cuenta(a.id))
                        }
                    }
                }.toTypedArray(),
            )
        }
    }
