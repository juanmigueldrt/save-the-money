package com.savethemoney.android.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.savethemoney.android.R
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType

/** Los cuatro destinos de la barra. */
enum class Tab(@param:StringRes val label: Int, val route: Route) {
    Panel(R.string.nav_panel, Route.Inicio),
    Movimientos(R.string.movimientos_movimientos, Route.Movimientos),
    Pagos(R.string.nav_pagos, Route.Pagos),
    Mas(R.string.nav_mas, Route.Mas),
}

private val Tab.icono: Icono
    get() = when (this) {
        Tab.Panel -> Iconos.layoutGrid
        Tab.Movimientos -> Iconos.arrowLeftRight
        Tab.Pagos -> Iconos.calendarCheck
        Tab.Mas -> Iconos.ellipsis
    }

/** La barra de navegación de una pantalla: el destino marcado y por dónde se navega. Se pasa a `StmScreen`. */
class Destino(val tab: Tab, val nav: Nav)

/** Lo que ocupa la barra por encima de los gestos del sistema: 56 de alto y 8 de aire debajo. */
internal val ALTO_BARRA = 64.dp

/** «Barra de navegación»: píldora con los destinos y, fuera, «+». Flota sobre el contenido; solo el destino abierto enseña su nombre. */
@Composable
internal fun BarraNavegacion(activa: Tab, onSelect: (Tab) -> Unit, onAnadir: () -> Unit, modifier: Modifier = Modifier) {
    val t = Stm.tokens
    val pendientes = LocalSession.current.finance?.planning?.pending.orEmpty().isNotEmpty()
    BoxWithConstraints(modifier.fillMaxWidth().navigationBarsPadding()) {
        val estrecha = maxWidth < 400.dp
        Row(
            Modifier.fillMaxWidth().padding(horizontal = if (estrecha) 12.dp else 16.dp).padding(bottom = 8.dp).height(56.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.weight(1f).height(56.dp).shadow(8.dp, StmShapes.completo, ambientColor = t.sombraFuerte, spotColor = t.sombraFuerte)
                    .clip(StmShapes.completo).background(t.superficie).padding(4.dp).selectableGroup(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Tab.entries.forEach { tab ->
                    // El abierto se lleva lo que dejan los otros tres, que miden siempre 48.
                    BotonDestino(
                        tab, tab == activa, estrecha, avisa = tab == Tab.Movimientos && pendientes,
                        if (tab == activa) Modifier.weight(1f, fill = false) else Modifier.size(48.dp),
                    ) { onSelect(tab) }
                }
            }
            Box(
                Modifier.size(56.dp).shadow(8.dp, StmShapes.completo, ambientColor = t.sombraFuerte, spotColor = t.sombraFuerte)
                    .clip(StmShapes.completo).background(t.acento).tap(onClick = onAnadir),
                contentAlignment = Alignment.Center,
            ) {
                StmIcon(Iconos.plus, t.sobreAcento, contentDescription = stringResource(R.string.comun_anadir))
            }
        }
    }
}

@Composable
private fun BotonDestino(tab: Tab, activo: Boolean, estrecha: Boolean, avisa: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val t = Stm.tokens
    val nombre = stringResource(tab.label)
    val lado = if (estrecha) 20.dp else 22.dp
    val base = modifier.height(48.dp).clip(StmShapes.completo)
    if (!activo) {
        Box(base.tapSelect(false, Role.Tab, onClick), contentAlignment = Alignment.Center) {
            StmIcon(tab.icono, t.texto, size = lado, contentDescription = if (avisa) stringResource(R.string.nav_con_pagos_por_confirmar, nombre) else nombre)
            if (avisa) Box(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 8.dp).size(8.dp).clip(CircleShape).background(t.error))
        }
        return
    }
    Row(
        base.widthIn(min = 48.dp).background(t.contraste).tapSelect(true, Role.Tab, onClick).padding(horizontal = if (estrecha) 8.dp else 14.dp),
        horizontalArrangement = Arrangement.spacedBy(if (estrecha) 4.dp else 6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StmIcon(tab.icono, t.sobreContraste, size = lado)
        // La barra no crece con la letra: el nombre sube hasta donde cabe y nunca baja de 11 dp.
        val estilo = StmType.detalleFuerte
        val minimo = with(LocalDensity.current) { 11.dp.toSp() }
        BasicText(
            nombre, Modifier.weight(1f, fill = false), style = estilo.copy(color = t.sobreContraste), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = if (minimo.value < estilo.fontSize.value) minimo else estilo.fontSize, maxFontSize = estilo.fontSize, stepSize = 0.5.sp),
        )
    }
}

/** «Añadir», desde «+»: solo lo que la app ya sabe apuntar. */
@Composable
internal fun BoxScope.HojaCrear(nav: Nav, onDismiss: () -> Unit) {
    val sinCuentas = LocalSession.current.finance?.activeAccounts.isNullOrEmpty()
    val abre = { route: Route ->
        onDismiss()
        nav.go(route)
    }
    // Un movimiento necesita una cuenta: sin ninguna, primero se crea.
    val movimiento = { ingreso: Boolean -> abre(if (sinCuentas) Route.FormCuenta() else Route.FormMovimiento(income = ingreso)) }
    Hoja(stringResource(R.string.comun_anadir), onDismiss) {
        Column {
            FilaGrande(Iconos.cart, stringResource(R.string.form_movimiento_gasto), stringResource(R.string.anadir_gasto_detalle)) { movimiento(false) }
            FilaGrande(Iconos.banknote, stringResource(R.string.form_movimiento_ingreso), stringResource(R.string.anadir_ingreso_detalle)) { movimiento(true) }
            FilaGrande(Iconos.calendarCheck, stringResource(R.string.anadir_pago), stringResource(R.string.anadir_pago_detalle)) { abre(Route.FormPagoFijo(kind = RecurringKind.Essential)) }
            FilaGrande(Iconos.repeat, stringResource(R.string.anadir_suscripcion), stringResource(R.string.anadir_suscripcion_detalle)) { abre(Route.FormPagoFijo(kind = RecurringKind.Subscription)) }
            FilaGrande(Iconos.handCoins, stringResource(R.string.anadir_prestamo), stringResource(R.string.anadir_prestamo_detalle)) { abre(Route.FormPrestamo()) }
            FilaGrande(Iconos.piggyBank, stringResource(R.string.anadir_meta), stringResource(R.string.anadir_meta_detalle)) { abre(Route.FormMeta()) }
            FilaGrande(Iconos.users, stringResource(R.string.anadir_junta), stringResource(R.string.anadir_junta_detalle)) { abre(Route.FormJunta()) }
        }
    }
}

/** Fila con el dibujo grande, un nombre y una línea de detalle. Con [flecha], lleva a otra sección. */
@Composable
internal fun FilaGrande(icono: Icono, titulo: String, detalle: String, flecha: Boolean = false, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = if (flecha) 64.dp else 60.dp).tap(StmShapes.interior, onClick = onClick).padding(vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { IconoGrande(icono) }
    Column(Modifier.weight(1f)) {
        Text(titulo, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
        Text(detalle, style = StmType.detalle, color = Stm.tokens.texto2)
    }
    if (flecha) StmIcon(Iconos.chevronRight, Stm.tokens.texto2, size = 20.dp)
}
