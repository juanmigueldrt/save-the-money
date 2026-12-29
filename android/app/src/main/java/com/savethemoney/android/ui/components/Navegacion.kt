package com.savethemoney.android.ui.components

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.Oscurece
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.encoge
import com.savethemoney.android.ui.movimiento.funde
import com.savethemoney.android.ui.movimiento.fundeSinMovimiento
import com.savethemoney.android.ui.movimiento.mezcla
import com.savethemoney.android.ui.movimiento.recorre
import com.savethemoney.android.ui.movimiento.recuerdaPaso
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.sinMovimiento
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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

/**
 * «Barra de navegación»: píldora con los destinos y, fuera, «+», que gira hasta ser una ✕ con su hoja [abierta]. Flota sobre el
 * contenido y solo el destino abierto enseña su nombre.
 *
 * Cada pantalla lleva la suya: al cambiar de destino se ven dos a la vez, así que la que se va mueve su pastilla al nuevo y la que
 * llega la trae desde el anterior. Las dos hacen lo mismo y parece una sola.
 */
@Composable
internal fun BarraNavegacion(destino: Destino, abierta: Boolean, onAnadir: () -> Unit, modifier: Modifier = Modifier) {
    val t = Stm.tokens
    val nav = destino.nav
    val activa = nav.tab ?: destino.tab
    val vibra = recuerdaVibracion()
    val pendientes = LocalSession.current.finance?.planning?.pending.orEmpty().isNotEmpty()
    BoxWithConstraints(modifier.fillMaxWidth().navigationBarsPadding()) {
        val estrecha = maxWidth < 400.dp
        Row(
            Modifier.fillMaxWidth().padding(horizontal = if (estrecha) 12.dp else 16.dp).padding(bottom = 8.dp).height(56.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Cristal(TipoCristal.Barra, Modifier.weight(1f).height(56.dp), StmShapes.completo, sombra = 8.dp, colorSombra = Stm.tokens.sombraFuerte) {
                BoxWithConstraints(Modifier.padding(4.dp)) {
                    Destinos(activa, nav.tabAnterior ?: activa, maxWidth, estrecha, pendientes) { tab ->
                        if (tab != activa) vibra(Vibra.Seleccion)
                        nav.tab(tab)
                    }
                }
            }
            val fuente = remember { MutableInteractionSource() }
            val giro = recuerdaPaso(abierta, Movimiento.normal())
            Box(
                Modifier.encoge(fuente).size(56.dp).shadow(8.dp, StmShapes.completo, ambientColor = t.sombraFuerte, spotColor = t.sombraFuerte)
                    .clip(StmShapes.completo).background(t.acento).tap(fuente = fuente, indicacion = Oscurece(StmShapes.completo, t.sobreAcento), onClick = onAnadir),
                contentAlignment = Alignment.Center,
            ) {
                StmIcon(
                    Iconos.plus, t.sobreAcento, Modifier.fundeSinMovimiento(abierta).graphicsLayer { rotationZ = 45f * giro.value },
                    contentDescription = stringResource(R.string.comun_anadir),
                )
            }
        }
    }
}

/** Dónde cae cada destino, con cuánto está abierto cada uno (de 0 a 1) y lo que mide [abierto] del todo: `x` y ancho. */
internal fun sitiosDeDestinos(total: Float, cerrado: Float, abierto: List<Float>, cuanto: List<Float>): List<Pair<Float, Float>> {
    val anchos = abierto.mapIndexed { i, a -> mezcla(cerrado, a, cuanto[i]) }
    val hueco = ((total - anchos.sum()) / (anchos.size - 1)).coerceAtLeast(0f)
    var x = 0f
    return anchos.map { ancho -> (x to ancho).also { x += ancho + hueco } }
}

/** Los destinos y la pastilla que va de uno a otro. Se abre en [activa]; al salir en la pantalla, viene [desde] el anterior. */
@Composable
private fun Destinos(activa: Tab, desde: Tab, ancho: Dp, estrecha: Boolean, pendientes: Boolean, onSelect: (Tab) -> Unit) {
    val t = Stm.tokens
    val densidad = LocalDensity.current
    val medidor = rememberTextMeasurer()
    val lado = if (estrecha) 20.dp else 22.dp
    val margen = if (estrecha) 8.dp else 14.dp
    val hueco = if (estrecha) 4.dp else 6.dp
    // El abierto se lleva como mucho lo que dejan los otros tres, que miden siempre 48.
    val sitioNombre = ancho - 48.dp * 3 - margen * 2 - lado - hueco
    val nombres = Tab.entries.map { stringResource(it.label) }
    val textos = remember(nombres, sitioNombre, densidad) { nombres.map { nombreQueCabe(it, medidor, densidad, sitioNombre) } }
    val cuanto = remember { Tab.entries.map { Animatable(if (it == desde) 1f else 0f) } }
    val letra = remember { Tab.entries.map { Animatable(if (it == desde) 1f else 0f) } }
    Tab.entries.forEachIndexed { i, tab ->
        LaunchedEffect(tab == activa) {
            val a = if (tab == activa) 1f else 0f
            launch { cuanto[i].recorre(a, Movimiento.normal()) }
            // El nombre sale cuando la pastilla ya ha abierto algo de sitio.
            if (tab == activa && letra[i].value < 1f && !sinMovimiento()) delay(80)
            letra[i].funde(a, if (tab == activa) Movimiento.rapido() else Movimiento.toque())
        }
    }
    Layout(
        {
            Box(Modifier.fundeSinMovimiento(activa).clip(StmShapes.completo).background(t.contraste))
            Tab.entries.forEachIndexed { i, tab ->
                val nombre = nombres[i]
                val lee = if (tab == Tab.Movimientos && pendientes && tab != activa) stringResource(R.string.nav_con_pagos_por_confirmar, nombre) else nombre
                BotonDestino(tab, tab == activa, lee, textos[i], tab == Tab.Movimientos && pendientes, { cuanto[i].value }, { letra[i].value }, lado, margen, hueco) { onSelect(tab) }
            }
        },
        Modifier.fillMaxWidth().height(48.dp).selectableGroup(),
    ) { piezas, limites ->
        val alto = 48.dp.roundToPx()
        val abiertos = textos.map { (margen * 2 + lado + hueco).toPx() + it.size.width }
        val sitios = sitiosDeDestinos(limites.maxWidth.toFloat(), 48.dp.toPx(), abiertos, cuanto.map { it.value })
        val suma = cuanto.sumOf { it.value.toDouble() }.toFloat().coerceAtLeast(0.001f)
        val media = { dato: (Pair<Float, Float>) -> Float -> sitios.indices.sumOf { (cuanto[it].value * dato(sitios[it])).toDouble() }.toFloat() / suma }
        val x = media { it.first }
        val pastilla = piezas[0].measure(Constraints.fixed(media { it.second }.roundToInt().coerceAtLeast(0), alto))
        val botones = piezas.drop(1).mapIndexed { i, p -> p.measure(Constraints.fixed(sitios[i].second.roundToInt().coerceAtLeast(0), alto)) }
        layout(limites.maxWidth, alto) {
            pastilla.place(x.roundToInt(), 0)
            botones.forEachIndexed { i, b -> b.place(sitios[i].first.roundToInt(), 0) }
        }
    }
}

/** La barra no crece con la letra: el nombre se encoge hasta donde cabe y nunca baja de 11 dp. */
private fun nombreQueCabe(nombre: String, medidor: TextMeasurer, densidad: Density, ancho: Dp): TextLayoutResult = with(densidad) {
    val sitio = ancho.toPx().coerceAtLeast(1f)
    val estilo = StmType.detalleFuerte
    val entero = medidor.measure(nombre, estilo, softWrap = false, maxLines = 1)
    if (entero.size.width <= sitio) return entero
    val letra = (estilo.fontSize.toPx() * sitio / entero.size.width * 0.98f).coerceAtLeast(11.dp.toPx())
    medidor.measure(nombre, estilo.copy(fontSize = letra.toSp()), TextOverflow.Ellipsis, softWrap = false, maxLines = 1, constraints = Constraints(maxWidth = sitio.toInt()))
}

/** Un destino: su dibujo y, según lo abierto que está, su nombre detrás. [lee] es lo que dice TalkBack. */
@Composable
private fun BotonDestino(
    tab: Tab,
    activo: Boolean,
    lee: String,
    texto: TextLayoutResult,
    avisa: Boolean,
    cuanto: () -> Float,
    letra: () -> Float,
    lado: Dp,
    margen: Dp,
    hueco: Dp,
    onClick: () -> Unit,
) {
    val t = Stm.tokens
    val fuente = remember { MutableInteractionSource() }
    Box(
        Modifier.clip(StmShapes.completo).semantics { contentDescription = lee }
            .tapSelect(activo, Role.Tab, fuente, Oscurece(StmShapes.completo, if (activo) t.sobreContraste else t.texto), onClick)
            .drawBehind {
                // Oculto no se dibuja: con el texto de alto contraste, el sistema le pone su fondo aunque vaya con alfa 0.
                val alfa = letra()
                if (alfa > 0f) drawText(texto, t.sobreContraste, Offset((margen + lado + hueco).toPx(), (size.height - texto.size.height) / 2), alpha = alfa)
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.offset { IntOffset(mezcla((48.dp - lado).toPx() / 2, margen.toPx(), cuanto()).roundToInt(), 0) }) {
            // Dos dibujos del mismo icono: el negro se va mientras sale el de encima de la pastilla.
            StmIcon(tab.icono, t.texto, Modifier.graphicsLayer { alpha = 1f - cuanto() }, size = lado)
            StmIcon(tab.icono, t.sobreContraste, Modifier.graphicsLayer { alpha = cuanto() }, size = lado)
        }
        if (avisa) {
            Box(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 8.dp).graphicsLayer { alpha = 1f - cuanto() }.size(8.dp).clip(CircleShape).background(t.error))
        }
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
