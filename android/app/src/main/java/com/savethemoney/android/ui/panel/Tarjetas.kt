package com.savethemoney.android.ui.panel

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.CircleKind
import com.savethemoney.android.data.ComparisonFilter
import com.savethemoney.android.data.GroupProgress
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.Loan
import com.savethemoney.android.data.LoanBook
import com.savethemoney.android.data.LoanDirection
import com.savethemoney.android.data.LoanStatus
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Pieza
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.Subscription
import com.savethemoney.android.data.Trozo
import com.savethemoney.android.data.WidgetKind
import com.savethemoney.android.data.WidgetSize
import com.savethemoney.android.data.startOfWeek
import com.savethemoney.android.ui.Cifras
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Avatar
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.LeadIcon
import com.savethemoney.android.ui.components.Progress
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.Triangulo
import com.savethemoney.android.ui.components.anotado
import com.savethemoney.android.ui.iconoCuenta
import com.savethemoney.android.ui.iconoPago
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.CifraQueRueda
import com.savethemoney.android.ui.movimiento.Entrada
import com.savethemoney.android.ui.movimiento.haLlegadoA
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.recuerdaMedida
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.movimiento.sitioDelDinero
import com.savethemoney.android.ui.screens.cicloYCobro
import com.savethemoney.android.ui.screens.limiteDeAviso
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Desde aquí, en 1x1 cabe una línea menos. */
private const val LETRA_APRETADA = 1.2f

/** Qué hace falta para pintar una tarjeta. */
class Entorno(val finance: FinanceModel, val nav: Nav, val cargandoPanel: Boolean, val reintentar: () -> Unit)

/** Lo que se dice cuando no hay nada que enseñar y qué se puede hacer. */
private class Vacia(@param:StringRes val frase: Int, @param:StringRes val detalle: Int, @param:StringRes val accion: Int, val onClick: () -> Unit)

/** La cara de cada tarjeta según sus datos y su sitio. Una nueva se añade aquí, en [WidgetKind] y en `Catalogo.kt`. */
fun WidgetKind.cara(marco: Marco, entorno: Entorno): Cara {
    val finance = entorno.finance
    val nav = entorno.nav
    return when (this) {
        WidgetKind.TotalBalance -> cara(
            marco, entorno, datosSaldo(finance), R.string.panel_no_llega_tu_saldo,
            Vacia(R.string.panel_sin_cuentas, R.string.panel_anade_una_y_veras_tu_saldo, R.string.patrimonio_anadir_cuenta) { nav.go(Route.FormCuenta()) },
        ) { datos -> Cara(ficha.titulo) { Saldo(datos, marco, Fechas.mes(finance.today())) } }
        WidgetKind.Budget -> cara(
            marco, entorno, datosPresupuesto(finance), R.string.panel_no_llega_tu_presupuesto,
            Vacia(R.string.panel_sin_presupuesto, R.string.panel_crea_uno_y_veras_que_puedes_gastar, R.string.panel_crear) { nav.go(Route.EditarPresupuesto()) },
        ) { datos -> Cara(if (marco.corta) ficha.titulo else R.string.periodos_puedes_gastar_hoy) { Presupuesto(datos, marco) } }
        WidgetKind.Cards -> cara(
            marco, entorno, datosTarjetas(finance), R.string.panel_no_llegan_tus_cargos,
            Vacia(R.string.panel_sin_tarjetas, R.string.panel_anade_una_y_veras_que_te_cobran, R.string.tarjetas_anadir_tarjeta) { nav.go(Route.FormCuenta(kind = AccountKind.CreditCard)) },
        ) { datos ->
            if (datos.isUnconfigured) {
                mensaje(marco, Vacia(R.string.panel_faltan_datos_de_tu_tarjeta, R.string.panel_pon_el_limite_y_como_la_pagas, R.string.panel_configurar) {
                    nav.go(datos.cards.singleOrNull()?.let { Route.CondicionesTarjeta(it.account.id) } ?: Route.Tarjetas)
                })
            } else {
                val titulo = when {
                    marco.corta -> ficha.titulo
                    datos.hasSeveralCharges -> R.string.panel_proximos_cargos
                    else -> R.string.comun_proximo_cargo
                }
                Cara(titulo, icono = ficha.icono) { Tarjetas(datos, marco, finance.today()) }
            }
        }
        WidgetKind.Payments -> cara(
            marco, entorno, datosPagos(finance), R.string.pagos_no_llegan,
            Vacia(R.string.pagos_sin_pagos_este_mes, R.string.pagos_apunta_el_primero, R.string.pagos_anadir_pago) { nav.go(Route.FormPagoFijo(kind = RecurringKind.Essential)) },
        ) { datos -> Cara(titulo(marco), extra = Fechas.mesTitulo(datos.today).takeIf { marco.alta }) { Pagos(datos, marco) } }
        WidgetKind.Loans -> cara(
            marco, entorno, datosPrestado(finance), R.string.prestado_no_llegan,
            Vacia(R.string.prestado_nadie_debe_nada, R.string.panel_apunta_lo_que_prestes, R.string.panel_apuntar) { nav.go(Route.FormPrestamo()) },
        ) { datos -> Cara(ficha.titulo) { Prestado(datos, marco) { nav.go(Route.FormPrestamo()) } } }
        WidgetKind.Subscriptions -> cara(
            marco, entorno, datosSuscripciones(finance), R.string.suscripciones_no_llegan,
            Vacia(R.string.suscripciones_ninguna, R.string.panel_anade_una_y_veras_el_total, R.string.comun_anadir) { nav.go(Route.FormPagoFijo(kind = RecurringKind.Subscription)) },
        ) { datos ->
            Cara(ficha.titulo, importe = (-datos.list.monthly).takeIf { marco.size == WidgetSize.Wide && !marco.grande && datos.list.ranking.isNotEmpty() }) {
                Suscripciones(datos, marco) { iconoPago(it.series, finance.category(it.series.categoryId)) }
            }
        }
        WidgetKind.Savings -> cara(
            marco, entorno, datosAhorro(finance), R.string.metas_no_llegan,
            Vacia(R.string.metas_sin_metas_todavia, R.string.panel_pon_un_objetivo, R.string.metas_crear) { nav.go(Route.FormMeta()) },
        ) { datos ->
            // En 1x1 y con la letra grande cabe una sola meta: la tarjeta lleva su nombre y la abre.
            val meta = datos.goals.first().goal.takeIf { marco.corta || marco.grande }
            Cara(ficha.titulo, nombre = meta?.trimmedName, abre = meta?.let { Route.Meta(it.id) }) { Ahorro(datos, marco) }
        }
        WidgetKind.SavingsPot, WidgetKind.SavingsTurns -> {
            val forma = if (this == WidgetKind.SavingsPot) CircleKind.Pot else CircleKind.Rotating
            cara(
                marco, entorno, datosJunta(finance, forma), R.string.juntas_no_llegan,
                Vacia(R.string.juntas_sin_juntas, R.string.panel_apunta_lo_que_pones, R.string.juntas_crear) { nav.go(Route.FormJunta()) },
            ) { junta ->
                val aportar = { nav.go(Route.AportarJunta(junta.circle.id)) }
                Cara(ficha.titulo, nombre = junta.circle.trimmedName, abre = Route.Junta(junta.circle.id)) {
                    if (forma == CircleKind.Pot) JuntaBote(junta, finance.today(), marco, aportar) else JuntaTurnos(junta, marco, aportar)
                }
            }
        }
        WidgetKind.Compare -> cara(
            marco, entorno, datosComparar(finance), R.string.comparar_no_llega,
            Vacia(R.string.comparar_aun_no_hay, R.string.comparar_falta_un_mes, R.string.comparar_anadir_gasto) { nav.go(Route.FormMovimiento()) },
        ) { datos ->
            val titulo = when {
                marco.corta -> R.string.panel_comparar_gasto
                marco.size == WidgetSize.Wide && !marco.grande -> R.string.panel_comparar_por_semana
                else -> ficha.titulo
            }
            val tracking = finance.tracking
            // Solo el 2x2 deja elegir; los demás son siempre de gastos.
            val filtro = if (marco.alta) tracking.compareFilter else ComparisonFilter.Expense
            Cara(titulo, abre = Route.Comparar(filtro)) { Comparar(datos, marco, filtro) { tracking.compareFilter = it } }
        }
    }
}

/** La tarjeta sin sus datos: solo su forma. */
fun WidgetKind.cargando(marco: Marco): Cara {
    val forma = when (this) {
        WidgetKind.TotalBalance -> FormaEsqueleto.Cuentas
        WidgetKind.Budget -> FormaEsqueleto.Grupos
        WidgetKind.Cards -> FormaEsqueleto.Tarjetas
        WidgetKind.Payments -> FormaEsqueleto.Calendario
        WidgetKind.Loans, WidgetKind.Subscriptions -> FormaEsqueleto.Filas
        WidgetKind.Savings, WidgetKind.SavingsPot, WidgetKind.SavingsTurns -> FormaEsqueleto.Grupos
        WidgetKind.Compare -> FormaEsqueleto.Barras
    }
    return Cara(ficha.titulo, TipoCara.Cargando) { Esqueleto(marco, forma) }
}

private fun <T> WidgetKind.cara(marco: Marco, entorno: Entorno, estado: EstadoTarjeta<T>, fallo: Int, vacia: Vacia, lista: (T) -> Cara): Cara = when {
    entorno.cargandoPanel || estado == EstadoTarjeta.Cargando -> cargando(marco)
    estado is EstadoTarjeta.Lista -> lista(estado.datos)
    estado == EstadoTarjeta.Vacia -> mensaje(marco, vacia)
    else -> Cara(ficha.titulo, TipoCara.Mensaje, Iconos.circleAlert) {
        Mensaje(marco, Iconos.circleAlert, stringResource(fallo), stringResource(R.string.panel_revisa_la_conexion), stringResource(R.string.comun_reintentar), error = true, onClick = entorno.reintentar)
    }
}

private fun WidgetKind.mensaje(marco: Marco, vacia: Vacia) = Cara(ficha.titulo, TipoCara.Mensaje, ficha.icono) {
    Mensaje(marco, ficha.icono, stringResource(vacia.frase), stringResource(vacia.detalle), stringResource(vacia.accion), error = false, onClick = vacia.onClick)
}

@Composable
private fun ColumnScope.Saldo(datos: DatosSaldo, marco: Marco, mes: String) {
    val color = marco.tono.texto
    if (marco.grande) {
        Cifra(Money.escrito(datos.total), StmType.encabezado, color, Modifier.sitioDelDinero(Cifras.PANEL_SALDO), clave = Cifras.PANEL_SALDO)
        Movido(stringResource(R.string.panel_ingresos_de, mes), datos.income, clave = Cifras.PANEL_INGRESOS)
        Movido(stringResource(R.string.panel_gastos_hasta_hoy), -datos.spent, clave = Cifras.PANEL_GASTOS)
        return
    }
    Cifra(Money.escrito(datos.total), if (marco.corta) StmType.cifra else StmType.cifraGrande, color, Modifier.sitioDelDinero(Cifras.PANEL_SALDO), clave = Cifras.PANEL_SALDO)
    if (marco.corta) {
        Relleno()
        // En 1x1 no caben los rótulos: el signo y la flecha dicen cuál es cuál.
        Importe(datos.income, Modifier.sitioDelDinero(Cifras.PANEL_INGRESOS), StmType.detalleFuerte, rueda = true, clave = Cifras.PANEL_INGRESOS)
        Importe(-datos.spent, Modifier.sitioDelDinero(Cifras.PANEL_GASTOS), StmType.detalleFuerte, rueda = true, clave = Cifras.PANEL_GASTOS)
        return
    }
    if (marco.size == WidgetSize.Wide) Relleno() else Spacer(Modifier.height(4.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Movido(stringResource(R.string.panel_ingresos_de, mes), datos.income, Modifier.weight(1f), Cifras.PANEL_INGRESOS)
        Movido(stringResource(R.string.panel_gastos_hasta_hoy), -datos.spent, Modifier.weight(1f), Cifras.PANEL_GASTOS)
    }
    if (marco.size != WidgetSize.Large) return
    Spacer(Modifier.height(6.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(Stm.tokens.borde))
    // Con la letra algo más grande cabe una cuenta menos.
    datos.accounts.take(if (LocalDensity.current.fontScale > 1.1f) 2 else 3).forEach { (cuenta, saldo) ->
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            LeadIcon(iconoCuenta(cuenta.kind), Stm.tokens.relleno, Stm.tokens.texto, size = 36.dp)
            Text(cuenta.name, Modifier.weight(1f), style = StmType.cuerpo, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ImporteSuelto(Money.escrito(saldo), StmType.cuerpoFuerte, color)
        }
    }
    Relleno()
    Row(
        Modifier.fillMaxWidth().clip(StmShapes.interior).background(Stm.tokens.relleno).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.panel_te_queda_de_este_mes), Modifier.weight(1f), style = StmType.detalle, color = Stm.tokens.texto2)
        Importe(datos.left, rueda = true)
    }
}

@Composable
private fun ColumnScope.Pagos(datos: DatosPagos, marco: Marco) {
    // Los círculos no crecen con la letra: con la letra grande, lo mismo va en palabras.
    if (marco.corta || marco.grande) {
        ProximoPago(datos, marco)
        return
    }
    val tono = marco.tono
    val porPagar = datos.week.open.firstOrNull { !it.due.isBefore(datos.today) } ?: datos.week.open.firstOrNull()
    if (marco.size == WidgetSize.Wide) {
        val lunes = datos.today.startOfWeek
        Dias(listOf((0L..6L).map { lunes.plusDays(it) }), 38.dp, datos.today, datos.week::mark, tono = tono)
        Relleno()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val texto = if (porPagar == null) stringResource(R.string.pagos_nada_esta_semana) else "${porPagar.series.trimmedName} · ${Fechas.diaSemana(porPagar.due).lowercase()}"
            Text(texto, Modifier.weight(1f), style = StmType.detalleFuerte, color = tono.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (porPagar != null) Importe(porPagar.amount, contraste = tono == Tono.Contraste)
        }
        return
    }
    val semanas = semanasDe(YearMonth.from(datos.today))
    val holgada = LocalDensity.current.fontScale <= 1.1f
    val alto = if (semanas.size > 5) (if (holgada) 33.dp else 30.dp) else (if (holgada) 40.dp else 36.dp)
    Dias(semanas, alto, datos.today, datos.month::mark, tono = tono)
    Relleno()
    Leyenda(tono)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.pagos_por_pagar), Modifier.weight(1f), style = StmType.detalle, color = tono.texto2)
        Importe(datos.month.openTotal, contraste = tono == Tono.Contraste)
    }
}

/** En 1x1 y con la letra grande: el próximo pago, cuándo es y si hay algo vencido. */
@Composable
private fun ColumnScope.ProximoPago(datos: DatosPagos, marco: Marco) {
    val t = Stm.tokens
    val tono = marco.tono
    val proximo = datos.next
    if (proximo == null) {
        Text(stringResource(R.string.pagos_nada_por_pagar), style = StmType.cuerpoFuerte, color = tono.texto)
    } else {
        CifraGasto(-proximo.amount, if (marco.grande) StmType.encabezado else StmType.cifra, if (tono == Tono.Contraste) t.gastoContraste else t.gasto)
        Text(
            "${proximo.series.trimmedName} · ${cuandoVence(proximo.due, datos.today).lowercase()}", style = StmType.detalle, color = tono.texto2,
            maxLines = if (marco.grande) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
        )
    }
    Relleno()
    if (datos.overdue > 0) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            StmIcon(Iconos.circleAlert, tono.texto, size = 16.dp)
            Text(pluralStringResource(R.plurals.pagos_vencidos, datos.overdue, datos.overdue), style = StmType.detalleFuerte, color = tono.texto)
        }
    }
    if (marco.grande) {
        Text(stringResource(R.string.pagos_por_pagar), style = StmType.detalle, color = tono.texto2)
        Importe(datos.month.openTotal, contraste = tono == Tono.Contraste)
    }
}

/** Qué quiere decir cada marca del mes. */
@Composable
private fun Leyenda(tono: Tono) {
    val t = Stm.tokens
    @Composable
    fun rotulo(texto: Int, marca: @Composable () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        marca()
        Text(stringResource(texto), style = StmType.micro, color = tono.texto, maxLines = 1)
    }
    Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        rotulo(R.string.pagos_pagado) { StmIcon(Iconos.check, tono.texto, size = 14.dp) }
        rotulo(R.string.pagos_vence) { Box(Modifier.size(10.dp).clip(StmShapes.completo).background(t.acento)) }
        rotulo(R.string.pagos_vencido) { Text("!", style = StmType.detalleFuerte, color = tono.texto) }
        rotulo(R.string.pagos_leyenda_hoy) { Box(Modifier.size(10.dp).border(1.5.dp, tono.texto, StmShapes.completo)) }
    }
}

/** «Hoy», «Mañana», «En 5 días», «Venció ayer»… */
@Composable
fun cuandoVence(dia: LocalDate, hoy: LocalDate): String {
    val dias = ChronoUnit.DAYS.between(hoy, dia).toInt()
    return when {
        dias == 0 -> stringResource(R.string.pagos_leyenda_hoy)
        dias == 1 -> stringResource(R.string.pagos_manana)
        dias > 1 -> pluralStringResource(R.plurals.pagos_en_dias, dias, dias)
        dias == -1 -> stringResource(R.string.pagos_vencio_ayer)
        else -> pluralStringResource(R.plurals.pagos_vencio_hace, -dias, -dias)
    }
}

/** Al editar el panel la tarjeta no se lee de una vez: así TalkBack dice el rótulo y su cifra antes de pasar al de al lado. */
private fun Modifier.leeJunto() = semantics { isTraversalGroup = true }

/** Un rótulo con lo que ha entrado o salido debajo. */
@Composable
private fun Movido(rotulo: String, importe: Long, modifier: Modifier = Modifier, clave: String) = Column(modifier.leeJunto(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text(rotulo, style = StmType.micro, color = Stm.tokens.texto2)
    Importe(importe, Modifier.sitioDelDinero(clave), rueda = true, clave = clave)
}

/** Un rótulo pequeño con su dato debajo. Con [avisa] lleva «!» y va entero en [color]. */
@Composable
private fun DatoCorto(rotulo: String, dato: AnnotatedString, marco: Marco, modifier: Modifier = Modifier, avisa: Boolean = false, color: Color = marco.tono.texto) =
    Column(modifier.leeJunto(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val lineas = if (marco.grande) Int.MAX_VALUE else 1
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (avisa) StmIcon(Iconos.circleAlert, color, size = if (marco.grande) 24.dp else 14.dp)
            Text(rotulo, style = if (marco.grande) StmType.detalle else StmType.micro, color = if (avisa) color else marco.tono.texto2, maxLines = lineas, overflow = TextOverflow.Ellipsis)
        }
        CifraQueRueda(dato, StmType.cuerpoFuerte, color, maxLines = lineas)
    }

/** Los dos datos de debajo de la cifra: lado a lado o, con la letra grande, uno bajo otro. */
@Composable
private fun DosDatos(marco: Marco, uno: @Composable (Modifier) -> Unit, otro: @Composable (Modifier) -> Unit) {
    if (marco.grande) {
        uno(Modifier)
        otro(Modifier)
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            uno(Modifier.weight(1f))
            otro(Modifier.weight(1f))
        }
    }
}

@Composable
internal fun Linea(marco: Marco) =
    Box(Modifier.fillMaxWidth().height(1.dp).background(if (marco.tono == Tono.Contraste) Stm.tokens.contrasteRelleno else Stm.tokens.borde))

@Composable
private fun ColumnScope.Presupuesto(datos: DatosPresupuesto, marco: Marco) {
    val tono = marco.tono
    val hoy = Money.escrito(datos.perDay)
    val queda = Money.escrito(abs(datos.left))
    val dias = pluralStringResource(R.plurals.panel_dias, datos.daysToPayday, datos.daysToPayday)
    if (marco.corta) {
        // Con la letra algo más grande no caben las cinco líneas: se va la que menos dice.
        val apretada = LocalDensity.current.fontScale > LETRA_APRETADA
        Cifra(hoy, StmType.cifra, tono.texto)
        if (!(apretada && datos.isOver)) Text(stringResource(R.string.panel_para_gastar_hoy), style = StmType.detalle, color = tono.texto2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Relleno()
        if (datos.isOver) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StmIcon(Iconos.circleAlert, tono.texto, size = 16.dp)
                Text(stringResource(R.string.panel_te_has_pasado_cuanto, queda.texto), style = StmType.detalleFuerte, color = tono.texto)
            }
        } else {
            Text(stringResource(R.string.panel_quedan, queda.texto), style = StmType.detalleFuerte, color = tono.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!apretada) Text(stringResource(R.string.panel_para_dias, dias), style = StmType.detalle, color = tono.texto2, maxLines = 1)
        }
        return
    }
    Cifra(hoy, if (marco.grande) StmType.encabezado else StmType.cifraGrande, tono.texto)
    if (marco.alta) Spacer(Modifier.height(4.dp)) else Relleno()
    DosDatos(
        marco,
        { DatoCorto(stringResource(if (datos.isOver) R.string.panel_te_has_pasado else R.string.panel_te_quedan), queda.anotado(), marco, it, avisa = datos.isOver) },
        { DatoCorto(stringResource(if (datos.knowsPayday) R.string.panel_cobras_en else R.string.panel_el_mes_acaba_en), AnnotatedString(dias), marco, it) },
    )
    if (marco.size != WidgetSize.Large) return
    Spacer(Modifier.height(6.dp))
    Linea(marco)
    Relleno()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val entrada = recuerdaEntrada("panel.presupuesto", datos.groups.size)
        datos.groups.forEachIndexed { i, grupo -> Grupo(grupo, marco, entrada, i) }
    }
    Relleno()
}

/** Un grupo del reparto. Pasado de su límite: «!», cuánto va de más y la barra roja llena. */
@Composable
private fun Grupo(grupo: GroupProgress, marco: Marco, entrada: Entrada, orden: Int) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val t = Stm.tokens
    val tono = marco.tono
    val sePasa = grupo.over > 0
    val parte = if (sePasa) 1f else grupo.fraction
    val medida = recuerdaMedida(parte)
    val pasado = sePasa && medida.haLlegadoA()
    // «12,00 € de más» y «80 de 120,00 €» son importes sueltos: los euros en negrita y lo demás en normal.
    val cuanto = if (pasado) ImporteEscrito.conPlantilla(stringResource(R.string.panel_de_mas), Money.escrito(grupo.over))
    else ImporteEscrito.conPlantilla(stringResource(R.string.tarjetas_de), Money.escrito(grupo.spent, symbol = false), Money.escrito(grupo.allocated))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (pasado) StmIcon(Iconos.circleAlert, tono.texto, size = if (marco.grande) 24.dp else 16.dp)
        Text(grupo.group.title, Modifier.weight(1f), style = StmType.cuerpo, color = tono.texto, maxLines = if (marco.grande) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
        if (!marco.grande) ImporteSuelto(cuanto, StmType.detalleFuerte, tono.texto, Modifier.seFunde(pasado), rueda = true)
    }
    if (marco.grande) ImporteSuelto(cuanto, StmType.detalleFuerte, tono.texto, Modifier.seFunde(pasado), rueda = true)
    Progress(parte, barra(marco), if (sePasa) t.error else t.lima, tono.relleno, tono.texto, entrada, orden, medida = medida)
}

private fun barra(marco: Marco) = Modifier.fillMaxWidth().height(if (marco.grande) 16.dp else 12.dp)

@Composable
private fun ColumnScope.Tarjetas(datos: DatosTarjetas, marco: Marco, hoy: LocalDate) {
    val t = Stm.tokens
    val tono = marco.tono
    val primera = datos.first ?: return
    val cargo = primera.charge
    val cerca = datos.nearLimit
    if (cargo == null) Cifra(Money.escrito(0), marco.cifra, tono.texto) else CifraGasto(datos.nextTotal, marco.cifra)
    if (marco.corta) {
        Text(
            stringResource(if (datos.hasSeveralCharges) R.string.panel_proximos_cargos_corto else R.string.panel_proximo_cargo_corto),
            style = StmType.detalle, color = tono.texto2, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Relleno()
        val (icono, texto) = when {
            cerca != null -> Iconos.circleAlert to stringResource(R.string.panel_limite_cerca)
            cargo == null -> Iconos.check to stringResource(R.string.tarjetas_sin_cargos)
            datos.hasSeveralCharges -> Iconos.calendarDays to stringResource(R.string.panel_primero, Fechas.corto(cargo.due))
            else -> Iconos.calendarDays to diaDeCargo(cargo.due, hoy)
        }
        val color = if (cerca != null) t.error else tono.texto
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            StmIcon(icono, color, size = 16.dp)
            Text(texto, style = StmType.detalleFuerte, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        return
    }
    if (marco.size == WidgetSize.Large) {
        Detalle(datos, marco, hoy)
        return
    }
    Relleno()
    val cuando = when {
        cargo == null -> stringResource(R.string.tarjetas_sin_cargos)
        datos.hasSeveralCharges -> stringResource(R.string.panel_primero, diaDeCargo(cargo.due, hoy).replaceFirstChar { it.lowercase() })
        else -> diaDeCargo(cargo.due, hoy)
    }
    DosDatos(
        marco,
        { DatoCorto(cuando, AnnotatedString(primera.account.name), marco, it) },
        {
            if (cerca != null) DatoCorto(cerca.account.name, AnnotatedString(stringResource(R.string.panel_quedan, Money.format(cerca.summary?.available ?: 0))), marco, it, avisa = true, color = t.error)
            else DatoCorto(stringResource(R.string.tarjetas_disponible), Money.escrito(datos.available).anotado(), marco, it)
        },
    )
}

/** Las tarjetas una a una. Con más de las que caben salen dos y cuántas faltan; con la letra grande, todas. */
@Composable
private fun ColumnScope.Detalle(datos: DatosTarjetas, marco: Marco, hoy: LocalDate) {
    val t = Stm.tokens
    val caben = if (marco.grande) Int.MAX_VALUE else if (LocalDensity.current.fontScale > 1.1f) 2 else 3
    val filas = if (datos.cards.size > caben) datos.cards.take(2) else datos.cards
    Spacer(Modifier.height(4.dp))
    Linea(marco)
    Spacer(Modifier.height(2.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val entrada = recuerdaEntrada("panel.tarjetas", filas.size)
        filas.forEachIndexed { i, tarjeta ->
            if (i > 0) Linea(marco)
            key(tarjeta.account.id) { FilaTarjeta(tarjeta, datos.hasSeveralCharges, marco, hoy, entrada, i) }
        }
        val mas = datos.cards.size - filas.size
        if (mas > 0) Text(pluralStringResource(R.plurals.panel_y_mas, mas, mas), style = StmType.detalle, color = t.texto2)
    }
    Relleno()
    if (filas.size > 2) return
    Row(
        Modifier.fillMaxWidth().clip(StmShapes.interior).background(t.relleno).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.tarjetas_disponible), Modifier.weight(1f), style = StmType.detalle, color = t.texto2)
        ImporteSuelto(Money.escrito(datos.available), StmType.cuerpoFuerte, t.texto, rueda = true)
    }
}

/** Una tarjeta: su próximo cargo, la barra de uso y cuánto lleva del límite. Al llegar al aviso, barra roja y lo que queda. */
@Composable
private fun FilaTarjeta(tarjeta: DatosUnaTarjeta, varios: Boolean, marco: Marco, hoy: LocalDate, entrada: Entrada, orden: Int) = Column(verticalArrangement = Arrangement.spacedBy(if (tarjeta.summary == null) 2.dp else 6.dp)) {
    val t = Stm.tokens
    val lineas = if (marco.grande) Int.MAX_VALUE else 1
    val nombre = @Composable { modifier: Modifier -> Text(tarjeta.account.name, modifier, style = StmType.cuerpoFuerte, color = t.texto, maxLines = lineas, overflow = TextOverflow.Ellipsis) }
    val resumen = tarjeta.summary
    if (resumen == null) {
        nombre(Modifier)
        Text(stringResource(R.string.tarjetas_falta_poner_el_limite_y_como), style = StmType.detalle, color = t.texto2)
        return@Column
    }
    val cargo = tarjeta.charge
    val cuando = @Composable {
        val texto = if (cargo == null) stringResource(R.string.tarjetas_sin_cargos) else if (varios && !marco.grande) Fechas.corto(cargo.due) else diaDeCargo(cargo.due, hoy)
        Text(texto, style = StmType.detalle, color = t.texto2)
        // Con un solo cargo, el importe ya está arriba.
        if (cargo != null && varios) Importe(-cargo.amount, style = StmType.detalleFuerte)
    }
    if (marco.grande) {
        nombre(Modifier)
        cuando()
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            nombre(Modifier.weight(1f))
            cuando()
        }
    }
    val medida = recuerdaMedida(resumen.usedFraction.toFloat())
    val avisa = tarjeta.isNearLimit && medida.haLlegadoA(resumen.limiteDeAviso)
    Progress(
        resumen.usedFraction.toFloat(), barra(marco), if (tarjeta.isNearLimit) t.error else t.acento,
        entrada = entrada, orden = orden, limite = resumen.limiteDeAviso, medida = medida,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        if (avisa) StmIcon(Iconos.circleAlert, t.error, size = if (marco.grande) 24.dp else 14.dp)
        CifraQueRueda(
            if (avisa) stringResource(R.string.panel_te_quedan_cuanto, Money.format(resumen.available))
            else stringResource(R.string.panel_usado_de, Money.format(resumen.used, symbol = false), Money.format(resumen.terms.creditLimit)),
            if (avisa) StmType.detalleFuerte else StmType.detalle, if (avisa) t.error else t.texto2, Modifier.weight(1f).seFunde(avisa), maxLines = lineas,
        )
        CifraQueRueda(stringResource(R.string.panel_por_ciento, (resumen.usedFraction * 100).toInt()), StmType.detalleFuerte.numeros, if (avisa) t.error else t.texto)
    }
}

private val Marco.cifra: TextStyle get() = if (corta) StmType.cifra else if (grande) StmType.encabezado else StmType.cifraGrande

/** «Hoy», «1 de enero». Sin el año: el próximo cargo nunca está lejos. */
private fun diaDeCargo(dia: LocalDate, hoy: LocalDate) = if (dia == hoy) Fechas.dia(dia, hoy) else "${dia.dayOfMonth} de ${Fechas.mes(dia)}"

/** Un gasto en grande, que encoge antes que cortarse. */
@Composable
private fun CifraGasto(importe: Long, estilo: TextStyle, color: Color = Stm.tokens.gasto) = Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
    Triangulo(true, estilo, color)
    val escrito = Money.escrito(-importe)
    // Con los importes ocultos se queda el signo.
    val conSigno = if (escrito.texto.startsWith(Money.MINUS)) escrito else ImporteEscrito(listOf(Trozo(Pieza.Signo, "${Money.MINUS}")) + escrito.trozos)
    Cifra(conSigno, estilo, color, Modifier.weight(1f))
}

/** Prestado: cuánto me deben y cuánto debo; en 2x1, además quién, y en 2x2, uno a uno. */
@Composable
private fun ColumnScope.Prestado(datos: DatosPrestado, marco: Marco, onApuntar: () -> Unit) {
    val tono = marco.tono
    val lados = listOf(R.string.prestado_me_deben to datos.owedToMe, R.string.prestado_debo to datos.iOwe)
    if (marco.alta) {
        PrestadoUnoAUno(lados, datos.today, marco)
        Relleno()
        Boton(stringResource(R.string.prestado_apuntar), onApuntar, Modifier.fillMaxWidth(), TipoBoton.Secundario, Iconos.plus)
        return
    }
    if (marco.corta) {
        Relleno()
        lados.forEach { (rotulo, lado) ->
            Column {
                Text(stringResource(rotulo), style = StmType.detalle, color = tono.texto2, maxLines = 1)
                Importe(lado.signedTotal)
            }
        }
        return
    }
    val ladoEntero = @Composable { rotulo: Int, lado: LoanBook, modifier: Modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(rotulo), style = StmType.detalle, color = tono.texto2)
            Importe(lado.signedTotal, style = if (marco.grande) StmType.encabezado else StmType.cifra)
            if (lado.open.isNotEmpty()) {
                Text(
                    quienes(lado, datos.today), style = StmType.detalle, color = tono.texto2,
                    maxLines = if (marco.grande) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    if (marco.grande) {
        lados.forEach { (rotulo, lado) -> ladoEntero(rotulo, lado, Modifier) }
        return
    }
    Relleno()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        lados.forEachIndexed { i, (rotulo, lado) ->
            if (i > 0) Box(Modifier.size(1.dp, 72.dp).background(Stm.tokens.borde))
            ladoEntero(rotulo, lado, Modifier.weight(1f))
        }
    }
}

@Composable
private fun PrestadoUnoAUno(lados: List<Pair<Int, LoanBook>>, hoy: LocalDate, marco: Marco) {
    // Caben tres filas, o dos con la letra algo más grande. Cada lado con algo enseña al menos una.
    val caben = if (LocalDensity.current.fontScale > 1.1f) 2 else 3
    val (meDeben, debo) = lados.map { it.second }
    val arriba = minOf(meDeben.open.size, caben - minOf(debo.open.size, 1))
    val filas = listOf(arriba, minOf(debo.open.size, caben - arriba))
    lados.forEachIndexed { i, (rotulo, lado) ->
        if (i > 0) Linea(marco)
        Row(Modifier.fillMaxWidth().heightIn(min = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val nombre = stringResource(rotulo)
            val mas = lado.open.size - filas[i]
            // El total suma también los que no caben.
            val texto = if (mas > 0) stringResource(R.string.prestado_quien_y_cuando, nombre, pluralStringResource(R.plurals.panel_y_mas, mas, mas)) else nombre
            Text(texto, Modifier.weight(1f), style = StmType.detalleFuerte, color = marco.tono.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Importe(lado.signedTotal, style = StmType.detalleFuerte)
        }
        lado.open.take(filas[i]).forEach { FilaPrestamo(it, hoy) }
    }
}

@Composable
private fun FilaPrestamo(prestamo: Loan, hoy: LocalDate) = Row(
    Modifier.fillMaxWidth().heightIn(min = 44.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
) {
    val t = Stm.tokens
    val due = prestamo.dueDay
    val vencido = prestamo.status(hoy) == LoanStatus.Overdue
    val cuando = when {
        due == null -> stringResource(R.string.prestado_sin_fecha_acordada)
        vencido || due == hoy -> cuandoVence(due, hoy)
        else -> stringResource(if (prestamo.direction == LoanDirection.OwedToMe) R.string.prestado_vuelve_el else R.string.prestado_devuelvelo_el, Fechas.cercana(due, hoy))
    }
    Avatar(inicial(prestamo.trimmedPerson), t.relleno, t.texto, 36.dp)
    Column(Modifier.weight(1f)) {
        Text(prestamo.trimmedPerson, style = StmType.cuerpoFuerte, color = t.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (vencido) StmIcon(Iconos.circleAlert, t.error, size = 14.dp)
            Text(cuando, style = StmType.detalle, color = if (vencido) t.error else t.texto2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Importe(prestamo.signedAmount)
}

/** «Marta e Iván», «Marta y 2 más» o «Lucía · venció ayer». */
@Composable
private fun quienes(lado: LoanBook, hoy: LocalDate): String {
    val personas = lado.people
    val vencidos = lado.overdue
    val quien = when (personas.size) {
        1 -> personas[0]
        2 -> stringResource(if (llevaE(personas[1])) R.string.prestado_e else R.string.prestado_y, personas[0], personas[1])
        else -> pluralStringResource(R.plurals.prestado_y_mas, personas.size - 1, personas[0], personas.size - 1)
    }
    if (vencidos.isEmpty()) return quien
    val cuando = vencidos.singleOrNull()?.dueDay?.takeIf { lado.open.size == 1 }?.let { cuandoVence(it, hoy).lowercase() }
        ?: pluralStringResource(R.plurals.pagos_vencidos, vencidos.size, vencidos.size)
    return stringResource(R.string.prestado_quien_y_cuando, quien, cuando)
}

/** «e» en vez de «y» delante del sonido «i»: Iván, Hilda; pero no delante de «Ia…», «Hie…». */
internal fun llevaE(nombre: String): Boolean = Regex("^h?[ií](?![aeoáéó]).*", RegexOption.IGNORE_CASE).matches(nombre.trim())

/** La primera letra del nombre, entera aunque ocupe dos unidades. */
internal fun inicial(nombre: String): String = nombre.trim().let { if (it.isEmpty()) "" else it.substring(0, it.offsetByCodePoints(0, 1)).uppercase() }

/** Solo hay suscripciones que aún no han empezado: la primera, qué día empieza y cuántas más hay. */
@Composable
private fun ColumnScope.EmpiezaMasAdelante(later: List<Subscription>, hoy: LocalDate, marco: Marco) {
    val primera = later.first().series
    val mas = later.size - 1
    Relleno()
    Text(
        primera.trimmedName, style = if (marco.corta) StmType.cuerpoFuerte else StmType.encabezado, color = marco.tono.texto,
        maxLines = if (marco.grande) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
    )
    Text(stringResource(R.string.suscripciones_empieza_el, Fechas.cercana(primera.startDay, hoy)), style = StmType.detalle, color = marco.tono.texto2)
    if (mas > 0) Text(pluralStringResource(R.plurals.panel_y_mas, mas, mas), style = StmType.detalle, color = marco.tono.texto2)
}

/** Suscripciones: en 1x1, el total y la más cara; en 2x1, las tres primeras; en 2x2, cinco con su cobro y el total. */
@Composable
private fun ColumnScope.Suscripciones(datos: DatosSuscripciones, marco: Marco, icono: (Subscription) -> Icono) {
    val tono = marco.tono
    val lista = datos.list
    val contraste = tono == Tono.Contraste
    if (lista.ranking.isEmpty()) return EmpiezaMasAdelante(lista.later, datos.today, marco)
    if (marco.corta || marco.grande) {
        val primera = lista.ranking.first()
        Importe(-lista.monthly, style = if (marco.grande) StmType.encabezado else StmType.cifra, contraste = contraste)
        Text(pluralStringResource(R.plurals.panel_al_mes_son, lista.ranking.size, lista.ranking.size), style = StmType.detalle, color = tono.texto2)
        Relleno()
        Text(stringResource(R.string.panel_la_mas_cara), style = StmType.micro, color = tono.texto2)
        val nombre = @Composable { m: Modifier ->
            Text(primera.series.trimmedName, m, style = StmType.detalleFuerte, color = tono.texto, maxLines = if (marco.grande) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
        }
        if (marco.grande) {
            nombre(Modifier)
            Importe(-primera.monthly, style = StmType.detalleFuerte, contraste = contraste)
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                nombre(Modifier.weight(1f))
                Importe(-primera.monthly, style = StmType.detalleFuerte, contraste = contraste)
            }
        }
        return
    }
    // Con la letra algo más grande cabe una fila menos.
    val apretada = LocalDensity.current.fontScale > 1.1f
    val caben = (if (marco.alta) 5 else 3) - if (apretada) 1 else 0
    Relleno()
    lista.ranking.take(caben).forEachIndexed { i, s ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (marco.alta) 44.dp else 28.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(24.dp).clip(StmShapes.completo).background(tono.relleno), contentAlignment = Alignment.Center) {
                Text("${i + 1}", style = StmType.detalleFuerte, color = tono.texto)
            }
            if (marco.alta) StmIcon(icono(s), tono.texto, size = 18.dp)
            Column(Modifier.weight(1f)) {
                Text(s.series.trimmedName, style = if (marco.alta) StmType.cuerpoFuerte else StmType.cuerpo, color = tono.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (marco.alta) Text(cicloYCobro(s, datos.today), style = StmType.detalle, color = tono.texto2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Importe(-s.monthly, contraste = contraste)
        }
    }
    if (!marco.alta) return
    Relleno()
    Linea(marco)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        val mas = lista.ranking.size - caben
        val total = stringResource(R.string.suscripciones_total_al_mes)
        // El total suma también las que no caben.
        val texto = if (mas > 0) stringResource(R.string.prestado_quien_y_cuando, total, pluralStringResource(R.plurals.panel_y_mas, mas, mas)) else total
        Text(texto, Modifier.weight(1f), style = StmType.cuerpo, color = tono.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Importe(-lista.monthly, style = StmType.cifra, contraste = contraste)
    }
}
