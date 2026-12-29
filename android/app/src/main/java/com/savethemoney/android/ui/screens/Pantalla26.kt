package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.ChartRange
import com.savethemoney.android.data.Holding
import com.savethemoney.android.data.InvestmentText
import com.savethemoney.android.data.InvestmentTrade
import com.savethemoney.android.data.Position
import com.savethemoney.android.data.Region
import com.savethemoney.android.data.parseDecimal
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.Cifras
import com.savethemoney.android.ui.EnEstaCapa
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.InvestmentModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.DosBotones
import com.savethemoney.android.ui.components.FalloDe
import com.savethemoney.android.ui.components.FilaCifra
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.GraficoLinea
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.GrupoVivo
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.anotado
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.LocalCierraCapa
import com.savethemoney.android.ui.movimiento.SeAbre
import com.savethemoney.android.ui.movimiento.alLlegar
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.sitioDelDinero
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros
import com.savethemoney.android.ui.titulo
import java.time.LocalDate
import kotlin.math.abs

/** 26 Un activo: su precio y cómo ha ido, lo que tienes y las operaciones. Con [apuntaPrecio], se abre con esa hoja. */
@Composable
fun Pantalla26(nav: Nav, holdingId: String, apuntaPrecio: Boolean = false) {
    val finance = LocalSession.current.finance ?: return
    val inv = finance.investments
    val action = rememberAction()
    val h = rememberMientras(holdingId, action.busy, inv::holding) ?: return NoEncontrado(nav)
    val hoy = finance.today()
    // Al deshacer, lo que se va espera a que salga el dinero.
    val p = key(h.id) { alLlegar(inv.position(h)) }
    val operaciones = key(h.id) { alLlegar(inv.trades(h)) }
    var hojaPrecio by rememberSaveable { mutableStateOf(apuntaPrecio) }
    var borrando by remember { mutableStateOf<InvestmentTrade?>(null) }
    val conPrecio = h.price.signum() > 0
    StmScreen(
        topBar = {
            CabeceraInterna(h.trimmedName, nav::back) {
                BotonIcono(Iconos.pencil, stringResource(R.string.comun_editar), { nav.go(Route.FormActivo(h.id)) }, tipo = TipoBoton.Tarjeta)
            }
        },
        bottomBar = {
            DosBotones(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                { m -> Boton(stringResource(R.string.cartera_comprar), { nav.go(Route.Comprar(h.id)) }, m, enabled = conPrecio) },
                { m -> Boton(stringResource(R.string.vender_vender), { nav.go(Route.Vender(h.id)) }, m, TipoBoton.Tarjeta, enabled = p.quantity.signum() > 0) },
            )
        },
        // Con la hoja del precio abierta, el fallo sale en ella.
        snackbar = (action.error ?: inv.error)?.takeIf { !hojaPrecio }?.let { e -> { AvisoAbajo(e) } },
        overlay = when {
            hojaPrecio -> {
                { HojaPrecio(h, inv, hoy, action) { hojaPrecio = false } }
            }
            borrando != null -> {
                {
                    DialogoConfirmar(stringResource(R.string.activo_borrar_esta_operacion), stringResource(R.string.activo_no_borra_el_movimiento_de_la), stringResource(R.string.comun_borrar), { borrando = null }, marcha = action) {
                        borrando?.let { operacion ->
                            action.run {
                                inv.delete(operacion)
                                action.yaEsta()
                                borrando = null
                            }
                        }
                    }
                }
            }
            else -> null
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Precio(h, inv, hoy) {
                action.error = null
                hojaPrecio = true
            }
            if (!conPrecio) Ayuda(stringResource(R.string.activo_apunta_primero_el_precio_de_hoy), Iconos.info)
            Posicion(p)
            SeAbre(operaciones.takeIf { it.isNotEmpty() }) { suyas ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GrupoVivo(stringResource(R.string.activo_operaciones), suyas, { it.id }, "activo:${h.id}") { op ->
                        FilaElegir(
                            stringResource(R.string.activo_a, stringResource(op.side.titulo), InvestmentText.shownQuantity(op.quantity), InvestmentText.price(op.price, h.currency)),
                            detalle = Fechas.largo(op.day, hoy).let { if (op.feeMinor > 0) stringResource(R.string.activo_fecha_y_comision, it, dinero(op.feeMinor, h.currency)) else it },
                            cifra = {
                                ImporteSuelto(dineroEscrito(abs(op.cashImpact), h.currency), StmType.cuerpoFuerte, Stm.tokens.texto, Modifier.sitioDelDinero(Cifras.operacion(op.id)))
                            },
                        ) { borrando = op }
                    }
                    Ayuda(stringResource(R.string.activo_toca_una_para_borrarla))
                }
            }
            Ayuda(stringResource(R.string.activo_esto_no_es_asesoramiento_de))
        }
    }
}

@Composable
private fun Precio(h: Holding, inv: InvestmentModel, hoy: LocalDate, onApuntar: () -> Unit) = StmCard {
    val t = Stm.tokens
    val rangos = listOf(ChartRange.Day, ChartRange.Week, ChartRange.Month, ChartRange.Year, ChartRange.FiveYears)
    var rango by rememberSaveable { mutableIntStateOf(3) }
    val historia = inv.priceHistory(h, rangos[rango])
    val dia = h.priceDay
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Etiqueta(
                when (dia) {
                    null -> stringResource(R.string.activo_aun_no_has_apuntado_ningun_precio)
                    hoy -> stringResource(R.string.activo_precio_apuntado_hoy)
                    else -> stringResource(R.string.activo_precio_apuntado_el, Fechas.cercana(dia, hoy))
                },
            )
            ImporteSuelto(InvestmentText.priceEscrito(h.price, h.currency), StmType.cifraGrande, t.texto, rueda = true)
        }
        if (historia.size > 1) {
            GraficoLinea(
                historia.map { it.second.enPuntos() },
                deCifraACifra(InvestmentText.price(historia.first().second, h.currency), InvestmentText.price(historia.last().second, h.currency)), 80.dp,
                entrada = recuerdaEntrada("activo", cosa = h.id),
            )
        } else {
            Etiqueta(stringResource(R.string.activo_faltan_precios))
        }
        Periodos(rangos.map { stringResource(it.titulo) }, rango) { rango = it }
        val extremos = inv.yearRange(h)
        val datos = listOfNotNull(
            extremos?.let { stringResource(R.string.activo_min_1_ano) to InvestmentText.priceEscrito(it.first, h.currency).anotado() },
            extremos?.let { stringResource(R.string.activo_max_1_ano) to InvestmentText.priceEscrito(it.second, h.currency).anotado() },
            stringResource(R.string.activo_comision) to AnnotatedString(InvestmentText.rate(h.feeRate)),
        )
        // Los precios, con sus dos pesos; la comisión es una cifra suelta: Outfit con el peso del estilo.
        val dato = @Composable { m: Modifier, nombre: String, valor: AnnotatedString ->
            Column(m.semantics(mergeDescendants = true) {}) {
                Text(nombre, style = StmType.micro, color = t.texto2)
                Text(valor, style = StmType.detalleFuerte.numeros, color = t.texto, maxLines = 1, softWrap = false)
            }
        }
        if (letraGrande()) {
            datos.forEach { (nombre, valor) -> dato(Modifier, nombre, valor) }
        } else {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { datos.forEach { (nombre, valor) -> dato(Modifier.weight(1f), nombre, valor) } }
        }
        Boton(stringResource(R.string.apuntar_precio_apuntar_precio), onApuntar, Modifier.fillMaxWidth(), TipoBoton.Secundario)
    }
}

@Composable
private fun Posicion(p: Position) {
    val h = p.holding
    val propia = h.currency == Region.CURRENCY
    if (p.quantity.signum() > 0) {
        Grupo(
            stringResource(R.string.activo_tu_posicion),
            { FilaCifra(stringResource(R.string.activo_participaciones), InvestmentText.shownQuantity(p.quantity), clave = "activo:${h.id}:cuantas") },
            { FilaCifra(stringResource(R.string.activo_precio_medio), InvestmentText.priceEscrito(p.averagePrice, h.currency), clave = "activo:${h.id}:medio") },
            { FilaCifra(stringResource(R.string.activo_valor), dineroEscrito(p.value, h.currency), clave = "activo:${h.id}:valor", cifra = Modifier.sitioDelDinero(Cifras.valor(h.id))) },
            {
                FilaDato(stringResource(R.string.activo_ganancia), p.gainFraction?.let(::porcentaje)) {
                    if (propia) Importe(p.gain, rueda = true, clave = "activo:${h.id}:ganancia") else CifraFila(dineroEscrito(p.gain, h.currency))
                }
            },
        )
    } else {
        Ayuda(stringResource(R.string.activo_todavia_no_tienes_participaciones))
    }
    if (p.realized != 0L) Ayuda(stringResource(R.string.activo_ganancia_ya_hecha_con_ventas, dinero(p.realized, h.currency)))
}

/** Apuntar el precio de un día. Uno por día: el nuevo sustituye al que hubiera. */
@Composable
private fun BoxScope.HojaPrecio(h: Holding, inv: InvestmentModel, hoy: LocalDate, action: Action, onDismiss: () -> Unit) {
    val resources = LocalResources.current
    var precio by rememberSaveable { mutableStateOf(h.price.takeIf { it.signum() > 0 }?.let(InvestmentText::plain).orEmpty()) }
    var fecha by rememberSaveable { mutableStateOf(hoy) }
    var eligeFecha by remember { mutableStateOf(false) }
    val cambios = recuerdaCambios(precio, fecha, accion = action, cierra = onDismiss)
    Hoja(stringResource(R.string.apuntar_precio_apuntar_precio), onDismiss) {
        cambios.EnEstaCapa()
        val cierra = LocalCierraCapa.current ?: onDismiss
        CampoNumero(stringResource(R.string.apuntar_precio_precio_por_participacion), precio, { precio = it }, null, h.currency, foco = true, error = action.falta("precio", precio))
        FilaElegir(stringResource(R.string.comun_fecha), Fechas.largo(fecha, hoy), lado = 0.dp) { eligeFecha = true }
        Ayuda(stringResource(R.string.apuntar_precio_si_ya_habias_apuntado_un_precio))
        FalloDe(action)
        Boton(stringResource(R.string.comun_guardar), {
            action.run {
                val valor = parseDecimal(precio, maxFractionDigits = 6)?.takeIf { it.signum() > 0 } ?: noVale(resources.getString(R.string.form_activo_escribe_el_precio_con_coma_para), "precio")
                inv.recordPrice(valor, fecha, h)
                action.yaEsta()
                cierra()
            }
        }, Modifier.fillMaxWidth(), accion = action)
    }
    if (eligeFecha) SelectorFecha(fecha, { if (!it.isAfter(hoy)) fecha = it }) { eligeFecha = false }
}
