package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.CardPaymentMode
import com.savethemoney.android.data.CreditCardTerms
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.DosBotones
import com.savethemoney.android.ui.components.Eleccion
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.FilaPaso
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.HojaElegir
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.detalle
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.SeAbreSi
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import kotlinx.serialization.json.Json

/** 12 Condiciones de una tarjeta: límite, fechas, cómo se paga, intereses y avisos. */
@Composable
fun Pantalla12(nav: Nav, cardId: String?) {
    val finance = LocalSession.current.finance ?: return
    val cards = finance.cards
    val titulo = stringResource(R.string.condiciones_tarjeta_condiciones)
    // Hasta que llegan no se pueden editar: se escribiría encima de unas que ya existen.
    if (!cards.isLoaded) return StmScreen(topBar = { CabeceraInterna(titulo, nav::back) }) { TarjetasSinCargar(finance) }
    val cuenta = cards.card(cardId) ?: return NoEncontrado(nav)
    // Las de al abrir, también si mientras se edita llegan otras de otro dispositivo: lo escrito no se pierde y, al guardar
    // sobre esa versión, el servidor avisa del cambio en vez de pisarlo.
    val base = rememberSaveable(cuenta.id, saver = CondicionesAbiertas.Saver) { CondicionesAbiertas(cards.terms[cuenta.id]) }.terms
    var limite by rememberSaveable(cuenta.id) { mutableStateOf(base?.creditLimit?.let(Money::input).orEmpty()) }
    var diaExtracto by rememberSaveable(cuenta.id) { mutableIntStateOf(base?.statementDay ?: 1) }
    var diaCargo by rememberSaveable(cuenta.id) { mutableIntStateOf(base?.paymentDay ?: 1) }
    var retraso by rememberSaveable(cuenta.id) { mutableIntStateOf(base?.paymentDelayMonths ?: 1) }
    var modo by rememberSaveable(cuenta.id) { mutableStateOf(base?.paymentMode ?: CardPaymentMode.Full) }
    var cuota by rememberSaveable(cuenta.id) { mutableStateOf(base?.fixedPayment?.let(Money::input).orEmpty()) }
    var minimoPct by rememberSaveable(cuenta.id) { mutableStateOf(tasa(base?.minPaymentPercent ?: 3.0)) }
    var minimo by rememberSaveable(cuenta.id) { mutableStateOf(Money.input(base?.minPayment ?: 1_500)) }
    var tinAplazado by rememberSaveable(cuenta.id) { mutableStateOf(tasa(base?.revolvingRate ?: 20.0)) }
    var tinPlazos by rememberSaveable(cuenta.id) { mutableStateOf(tasa(base?.installmentRate ?: 14.0)) }
    var pagaDesde by rememberSaveable(cuenta.id) { mutableStateOf(base?.payFromAccountId) }
    // Sin aviso, nulo.
    var avisoCargo by rememberSaveable(cuenta.id) { mutableStateOf(if (base == null) 2 else base.remindDaysBefore) }
    var avisoLimite by rememberSaveable(cuenta.id) { mutableStateOf(if (base == null) 80 else base.alertPercent) }
    var elige by rememberSaveable { mutableStateOf<Campo12?>(null) }
    val action = rememberAction()
    recuerdaCambios(limite, diaExtracto, diaCargo, retraso, modo, cuota, minimoPct, minimo, tinAplazado, tinPlazos, pagaDesde, avisoCargo, avisoLimite, accion = action, clave = cuenta.id)
    val resources = LocalResources.current

    fun guardar() = action.run {
        fun falla(texto: Int, campo: String): Nothing = noVale(resources.getString(texto), campo)
        // Lo que no se ve con esta forma de pago no impide guardar: se queda como estaba.
        val seVe = modo.isRevolving
        cards.save(
            CreditCardTerms(
                cuenta.id, cuenta.householdId,
                creditLimit = Money.entered(limite)?.takeIf { it > 0 } ?: falla(R.string.condiciones_tarjeta_el_limite_no_es_un_importe, "limite"),
                statementDay = diaExtracto, paymentDay = diaCargo, paymentDelayMonths = retraso, paymentMode = modo,
                fixedPayment = if (modo == CardPaymentMode.Fixed) Money.entered(cuota)?.takeIf { it > 0 } ?: falla(R.string.condiciones_tarjeta_la_cuota_no_es_un_importe, "cuota") else null,
                minPaymentPercent = leerTasa(minimoPct) ?: if (seVe) falla(R.string.condiciones_tarjeta_revisa_los_intereses_y_el_pago, "minimoPct") else base?.minPaymentPercent ?: 3.0,
                minPayment = Money.entered(minimo.ifBlank { "0" }) ?: if (seVe) falla(R.string.condiciones_tarjeta_el_pago_minimo_no_es_un, "minimo") else base?.minPayment ?: 1_500,
                revolvingRate = leerInteres(tinAplazado) ?: if (seVe) falla(R.string.condiciones_tarjeta_entre_0_y_60, "tinAplazado") else base?.revolvingRate ?: 20.0,
                installmentRate = leerInteres(tinPlazos) ?: falla(R.string.condiciones_tarjeta_entre_0_y_60, "tinPlazos"),
                payFromAccountId = pagaDesde, remindDaysBefore = avisoCargo, alertPercent = avisoLimite,
                // La versión que se cargó con estos campos (nula: aún no había condiciones): se guarda sobre ella.
                updatedAt = base?.updatedAt,
            ),
        )
        action.cierra(nav)
    }

    val sinElegir = stringResource(R.string.condiciones_tarjeta_sin_elegir)
    val noAvisar = stringResource(R.string.condiciones_tarjeta_no_avisar)
    val meses = listOf(R.string.condiciones_tarjeta_el_mismo_mes, R.string.condiciones_tarjeta_el_mes_siguiente, R.string.condiciones_tarjeta_dos_meses).map { stringResource(it) }
    val fueraDeRango = stringResource(R.string.condiciones_tarjeta_entre_0_y_60)
    StmScreen(
        topBar = { CabeceraInterna(titulo, nav::back) },
        bottomBar = { PieAccion(stringResource(R.string.comun_guardar), accion = action, onClick = ::guardar) },
        overlay = elige?.let { campo ->
            {
                val cierra = { elige = null }
                when (campo) {
                    Campo12.SeCobra -> HojaElegir(stringResource(R.string.condiciones_tarjeta_se_cobra), meses.mapIndexed { i, m -> Eleccion(m, retraso == i) { retraso = i } }, cierra)
                    Campo12.PagaDesde -> HojaElegir(
                        stringResource(R.string.condiciones_tarjeta_se_paga_desde),
                        listOf(Eleccion(sinElegir, pagaDesde == null) { pagaDesde = null }) +
                            finance.activeAccounts.filter { it.id != cuenta.id && !it.kind.isLiability }.map { a -> Eleccion(a.name, pagaDesde == a.id) { pagaDesde = a.id } },
                        cierra,
                    )
                    Campo12.AvisoCargo -> HojaElegir(
                        stringResource(R.string.condiciones_tarjeta_avisarme_del_cargo),
                        listOf(Eleccion(noAvisar, avisoCargo == null) { avisoCargo = null }) +
                            (0..14).map { d -> Eleccion(textoAviso(d).replaceFirstChar(Char::uppercase), avisoCargo == d) { avisoCargo = d } },
                        cierra,
                    )
                    Campo12.AvisoLimite -> HojaElegir(
                        stringResource(R.string.condiciones_tarjeta_avisarme_del_limite),
                        listOf(Eleccion(noAvisar, avisoLimite == null) { avisoLimite = null }) +
                            // También el que haya puesto, aunque no vaya de cinco en cinco.
                            ((50..100 step 5) + listOfNotNull(avisoLimite)).distinct().sorted().map { p -> Eleccion(stringResource(R.string.condiciones_tarjeta_al_por_ciento, p), avisoLimite == p) { avisoLimite = p } },
                        cierra,
                    )
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CampoNombre(stringResource(R.string.condiciones_tarjeta_limite), limite, { limite = it }, null, action.falta("limite", limite), dinero = true)
            Grupo(
                stringResource(R.string.movimientos_fechas),
                { FilaDia(stringResource(R.string.condiciones_tarjeta_extracto_el_dia), diaExtracto) { diaExtracto = it } },
                { FilaDia(stringResource(R.string.condiciones_tarjeta_cargo_el_dia), diaCargo) { diaCargo = it } },
                { FilaElegir(stringResource(R.string.condiciones_tarjeta_se_cobra), meses[retraso.coerceIn(0, 2)]) { elige = Campo12.SeCobra } },
            )
            Ayuda(stringResource(R.string.condiciones_tarjeta_miralo_en_tu_contrato_por_ejemplo))
            Text(stringResource(R.string.condiciones_tarjeta_como_la_pagas), Modifier.padding(horizontal = 4.dp).semantics { heading() }, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
            Segmented(
                listOf(R.string.condiciones_tarjeta_todo, R.string.condiciones_tarjeta_cuota_fija, R.string.condiciones_tarjeta_minimo).map { stringResource(it) }, modo.ordinal,
                { modo = CardPaymentMode.entries[it] },
            )
            Column {
                Ayuda(stringResource(modo.detalle))
                SeAbreSi(modo == CardPaymentMode.Fixed) {
                    Box(Modifier.padding(top = 12.dp)) {
                        CampoNombre(stringResource(R.string.condiciones_tarjeta_cuota_al_mes), cuota, { cuota = it }, null, action.falta("cuota", cuota), dinero = true)
                    }
                }
                SeAbreSi(modo.isRevolving) {
                    Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(12.dp)) {
                        CampoNombre(stringResource(R.string.condiciones_tarjeta_interes_tin), tinAplazado, { tinAplazado = it }, null, if (leerInteres(tinAplazado) == null) fueraDeRango else null, porcentaje = true)
                        // Con la cuota fija también cuenta: nunca se paga menos del mínimo.
                        DosBotones(
                            Modifier.fillMaxWidth(),
                            { m -> CampoNombre(stringResource(R.string.condiciones_tarjeta_minimo_de_la_deuda), minimoPct, { minimoPct = it }, null, action.falta("minimoPct", minimoPct), m, porcentaje = true) },
                            { m -> CampoNombre(stringResource(R.string.condiciones_tarjeta_al_menos), minimo, { minimo = it }, null, action.falta("minimo", minimo), m, dinero = true) },
                        )
                        Ayuda(stringResource(R.string.condiciones_tarjeta_el_pago_minimo_es), Iconos.info)
                    }
                }
            }
            CampoNombre(stringResource(R.string.condiciones_tarjeta_interes_a_plazos), tinPlazos, { tinPlazos = it }, null, if (leerInteres(tinPlazos) == null) fueraDeRango else null, porcentaje = true)
            Grupo(
                null,
                { FilaElegir(stringResource(R.string.condiciones_tarjeta_se_paga_desde), finance.account(pagaDesde)?.name ?: sinElegir) { elige = Campo12.PagaDesde } },
                { FilaElegir(stringResource(R.string.condiciones_tarjeta_avisarme_del_cargo), avisoCargo?.let { textoAviso(it).replaceFirstChar(Char::uppercase) } ?: noAvisar) { elige = Campo12.AvisoCargo } },
                { FilaElegir(stringResource(R.string.condiciones_tarjeta_avisarme_del_limite), avisoLimite?.let { stringResource(R.string.condiciones_tarjeta_al_por_ciento, it) } ?: noAvisar) { elige = Campo12.AvisoLimite } },
            )
        }
    }
}

/** Las condiciones con las que se abrió el formulario; nulas si la tarjeta aún no las tenía. */
internal class CondicionesAbiertas(val terms: CreditCardTerms?) {
    companion object {
        val Saver = Saver<CondicionesAbiertas, String>(save = { Json.encodeToString(it.terms) }, restore = { CondicionesAbiertas(Json.decodeFromString<CreditCardTerms?>(it)) })
    }
}

/** Lo que se elige en una hoja. */
private enum class Campo12 { SeCobra, PagaDesde, AvisoCargo, AvisoLimite }

/** Un día del mes, del 1 al 28: todos los meses lo tienen. */
@Composable
private fun FilaDia(nombre: String, dia: Int, onChange: (Int) -> Unit) =
    FilaPaso(nombre, "$dia", onMenos = if (dia > 1) ({ onChange(dia - 1) }) else null, onMas = if (dia < 28) ({ onChange(dia + 1) }) else null)
