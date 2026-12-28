package com.savethemoney.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.CircleCadence
import com.savethemoney.android.data.CircleKind
import com.savethemoney.android.data.CircleProgress
import com.savethemoney.android.data.Goal
import com.savethemoney.android.data.GoalKind
import com.savethemoney.android.data.GoalProgress
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.SavingsCircle
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.Cifras
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Bloques
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.FilaTurnos
import com.savethemoney.android.ui.components.IconoGrande
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.recuerdaEntradaDeBloques
import com.savethemoney.android.ui.components.turnosQueCaben
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.CambiaDeLado
import com.savethemoney.android.ui.movimiento.Celebra
import com.savethemoney.android.ui.movimiento.CifraQueRueda
import com.savethemoney.android.ui.movimiento.Entrada
import com.savethemoney.android.ui.movimiento.FilasVivas
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.SeAbre
import com.savethemoney.android.ui.movimiento.SelloConseguido
import com.savethemoney.android.ui.movimiento.asoma
import com.savethemoney.android.ui.movimiento.haLlegadoA
import com.savethemoney.android.ui.movimiento.recuerdaMedida
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.movimiento.sitioDelDinero
import com.savethemoney.android.ui.panel.esqueletoVisible
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros
import java.time.LocalDate

/** 22 y 53 Ahorro: las metas y las juntas. [juntas]: por cuál se abre. */
@Composable
fun Pantalla22(nav: Nav, juntas: Boolean = false) {
    val finance = LocalSession.current.finance ?: return
    var enJuntas by rememberSaveable { mutableStateOf(juntas) }
    val crear: () -> Unit = { nav.go(if (enJuntas) Route.FormJunta() else Route.FormMeta()) }
    val recarga = rememberAction()
    val reintentar: () -> Unit = { recarga.run { finance.load() } }
    StmScreen(
        topBar = {
            CabeceraInterna(stringResource(R.string.metas_ahorro), nav::back) {
                BotonIcono(Iconos.plus, stringResource(if (enJuntas) R.string.juntas_crear else R.string.metas_crear), crear, tipo = TipoBoton.Tarjeta)
            }
        },
        destino = Destino(Tab.Mas, nav),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.separacion)) {
            Segmented(listOf(stringResource(R.string.metas_metas), stringResource(R.string.juntas_juntas)), if (enJuntas) 1 else 0, { enJuntas = it == 1 })
            CambiaDeLado(if (enJuntas) 1 else 0) { puesto -> LoAhorrado(finance, nav, puesto == 1, recarga, reintentar, crear) }
        }
    }
}

@Composable
private fun LoAhorrado(finance: FinanceModel, nav: Nav, enJuntas: Boolean, recarga: Action, reintentar: () -> Unit, crear: () -> Unit) {
    val cargada = if (enJuntas) finance.circles.isLoaded else finance.planning.seriesLoaded
    val vacia = if (enJuntas) finance.circles.active.isEmpty() && finance.circles.archived.isEmpty() else finance.planning.goals.isEmpty()
    // El mensaje y la lista se cambian el uno por la otra.
    val estado = if (!cargada) "carga" else if (vacia) "vacia" else "lista"
    Column(Modifier.seFunde(estado, Movimiento.normal(), vista = if (enJuntas) "ahorro.juntas" else "ahorro.metas"), verticalArrangement = Arrangement.spacedBy(Dimens.separacion)) {
        Ahorrado(finance, nav, enJuntas, cargada, recarga, reintentar, crear)
    }
}

@Composable
private fun Ahorrado(finance: FinanceModel, nav: Nav, enJuntas: Boolean, cargada: Boolean, recarga: Action, reintentar: () -> Unit, crear: () -> Unit) {
    val planning = finance.planning
    val circles = finance.circles
    if (!cargada) {
        // Al reintentar, el mensaje se queda y es su botón el que dice que está cargando.
        if (!recarga.busy && (finance.isLoading || (enJuntas && circles.isLoading))) {
            CargandoAhorro()
        } else {
            Recado(
                Iconos.circleAlert, stringResource(if (enJuntas) R.string.juntas_no_llegan else R.string.metas_no_llegan),
                stringResource(R.string.prestado_revisa_la_conexion), stringResource(R.string.comun_reintentar), recarga, reintentar,
            )
        }
        return
    }
    AvisoDatosViejos(finance, if (enJuntas) circles.error else planning.error, recarga.busy, onRecargar = reintentar)
    if (enJuntas) Juntas(finance, nav, crear) else Metas(finance, nav, crear)
}

@Composable
private fun Metas(finance: FinanceModel, nav: Nav, onCrear: () -> Unit) {
    val planning = finance.planning
    val vivas = planning.progress
    val archivadas = planning.goals.filter { it.isArchived }.map(planning::progress)
    if (vivas.isEmpty() && archivadas.isEmpty()) {
        Recado(Iconos.piggyBank, stringResource(R.string.metas_sin_metas_todavia), stringResource(R.string.metas_pon_un_objetivo), stringResource(R.string.metas_crear), onClick = onCrear)
        return
    }
    val ahorro = vivas.filter { it.goal.kind == GoalKind.Savings }
    if (ahorro.isNotEmpty()) LlevasAhorrado(ahorro)
    val entrada = recuerdaEntradaDeBloques("ahorro")
    val grupo = @Composable { titulo: Int?, metas: List<GoalProgress> ->
        SeAbre(metas.takeIf { it.isNotEmpty() }) { suyas ->
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.separacion)) {
                if (titulo != null) Rotulo(stringResource(titulo))
                FilasVivas(suyas, { it.goal.id }, lista = "ahorro.metas:$titulo", hueco = Dimens.separacion) { p -> TarjetaMeta(p, entrada) { nav.go(Route.Meta(p.goal.id)) } }
            }
        }
    }
    grupo(null, ahorro.filter { !it.isReached })
    grupo(R.string.metas_deudas, vivas.filter { it.goal.kind == GoalKind.Debt && !it.isReached })
    grupo(R.string.metas_completadas, vivas.filter { it.isReached })
    Boton(stringResource(R.string.metas_crear), onCrear, Modifier.fillMaxWidth(), TipoBoton.Secundario, Iconos.plus)
    grupo(R.string.ahorro_archivadas, archivadas)
}

@Composable
private fun Juntas(finance: FinanceModel, nav: Nav, onCrear: () -> Unit) {
    val vivas = finance.circles.active
    val archivadas = finance.circles.archived
    if (vivas.isEmpty() && archivadas.isEmpty()) {
        Recado(Iconos.users, stringResource(R.string.juntas_sin_juntas), stringResource(R.string.juntas_apunta_lo_que_pones), stringResource(R.string.juntas_crear), onClick = onCrear)
        return
    }
    val entrada = recuerdaEntradaDeBloques("ahorro.juntas")
    val abre = { p: CircleProgress -> nav.go(Route.Junta(p.circle.id)) }
    val grupo = @Composable { lista: String, juntas: List<CircleProgress> ->
        SeAbre(juntas.takeIf { it.isNotEmpty() }) { suyas ->
            FilasVivas(suyas, { it.circle.id }, lista = "ahorro.juntas:$lista", hueco = Dimens.separacion) { p -> TarjetaJunta(p, entrada) { abre(p) } }
        }
    }
    grupo("vivas", vivas)
    Boton(stringResource(R.string.juntas_crear), onCrear, Modifier.fillMaxWidth(), TipoBoton.Secundario, Iconos.plus)
    if (archivadas.isNotEmpty()) Rotulo(stringResource(R.string.ahorro_archivadas))
    grupo("archivadas", archivadas)
}

/** El título de un grupo de tarjetas. */
@Composable
private fun Rotulo(texto: String) = Text(texto, Modifier.padding(start = 4.dp, top = 8.dp), style = StmType.cabecera, color = Stm.tokens.texto)

/** Lo que suman las metas de ahorro, con lo que se ha previsto aportar cada mes. */
@Composable
private fun LlevasAhorrado(metas: List<GoalProgress>) {
    val t = Stm.tokens
    StmCard(color = t.contraste) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.metas_llevas_ahorrado), style = StmType.detalle, color = t.sobreContraste2)
            ImporteSuelto(Money.escrito(metas.sumOf { it.saved }), StmType.cifraGrande, t.sobreContraste, clave = "ahorro.total")
            val alMes = metas.filter { !it.isReached }.sumOf { it.goal.monthlyPlanMinor ?: 0 }
            if (alMes > 0) Text(stringResource(R.string.metas_aportas_al_mes, Money.format(alMes)), style = StmType.detalle, color = t.sobreContraste2)
        }
    }
}

/** Una meta: icono, nombre, porcentaje, progreso e importes. */
@Composable
private fun TarjetaMeta(p: GoalProgress, entrada: Entrada, onClick: () -> Unit) = TarjetaConProgreso(
    iconoMeta(p.goal), p.goal.trimmedName, resumenMeta(p), p.fraction, p.percent, Money.escrito(p.saved),
    ImporteEscrito.conPlantilla(stringResource(R.string.metas_de), Money.escrito(p.goal.targetMinor)), entrada, Cifras.tarjetaDeMeta(p.goal.id), p.isReached, onClick,
)

@Composable
private fun TarjetaJunta(p: CircleProgress, entrada: Entrada, onClick: () -> Unit) {
    val t = Stm.tokens
    val junta = p.circle
    if (junta.kind == CircleKind.Pot) {
        TarjetaConProgreso(
            iconoJunta(junta), junta.trimmedName, formaYPersonas(junta), p.fraction, p.percent,
            ImporteEscrito.conPlantilla(stringResource(R.string.juntas_tu_parte_cuanto), Money.escrito(p.put)),
            ImporteEscrito.conPlantilla(stringResource(R.string.metas_de), Money.escrito(p.target)), entrada, Cifras.tarjetaDeJunta(junta.id), p.isComplete, onClick,
        )
        return
    }
    StmCard(onClick = onClick) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconoGrande(iconoJunta(junta))
                Column(Modifier.weight(1f)) {
                    Text(junta.trimmedName, style = StmType.cuerpoFuerte, color = t.texto)
                    Text(formaYPersonas(junta), style = StmType.detalle, color = t.texto2)
                }
            }
            FilaTurnos(p, turnosQueCaben(p.circle.turns.orEmpty().size, p.currentTurn, if (letraGrande()) 3 else 5), lado = 40.dp)
            if (letraGrande()) {
                Text(cuandoCobras(p), style = StmType.detalleFuerte, color = t.texto)
                Importe(p.payout)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(cuandoCobras(p), Modifier.weight(1f), style = StmType.detalleFuerte, color = t.texto)
                    Importe(p.payout)
                }
            }
        }
    }
}

/** Al llegar al final, el porcentaje pasa a un ✓. */
@Composable
private fun TarjetaConProgreso(
    icono: Icono,
    titulo: String,
    detalle: String,
    fraction: Float,
    percent: Int,
    puesto: ImporteEscrito,
    total: ImporteEscrito,
    entrada: Entrada,
    clave: String,
    completa: Boolean,
    onClick: () -> Unit,
) {
    val t = Stm.tokens
    val medida = recuerdaMedida(fraction, clave, Movimiento.normal())
    // Primero se llena el último bloque y después se celebra.
    val hecha = completa && medida.haLlegadoA()
    val estabaHecha = remember { hecha }
    val porcentaje = @Composable {
        val texto = stringResource(R.string.panel_por_ciento, percent)
        if (hecha) SelloConseguido(texto, estrena = !estabaHecha) else CifraQueRueda(texto, StmType.cifra.numeros, t.texto, clave = "$clave:parte")
    }
    StmCard(onClick = onClick) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Celebra(hecha) { IconoGrande(icono) }
                Column(Modifier.weight(1f)) {
                    Text(titulo, style = StmType.cuerpoFuerte, color = t.texto)
                    Text(detalle, Modifier.seFunde(detalle), style = StmType.detalle, color = t.texto2)
                }
                if (!letraGrande()) porcentaje()
            }
            if (letraGrande()) porcentaje()
            Bloques(fraction, entrada = entrada, medida = medida)
            if (letraGrande()) {
                ImporteSuelto(puesto, StmType.detalleFuerte, t.texto, Modifier.sitioDelDinero(clave), clave = clave)
                ImporteSuelto(total, StmType.detalle, t.texto2)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { ImporteSuelto(puesto, StmType.detalleFuerte, t.texto, Modifier.sitioDelDinero(clave), clave = clave) }
                    ImporteSuelto(total, StmType.detalle, t.texto2)
                }
            }
        }
    }
}

/** «Bote común · 4 personas»; sin decir cuántas, solo la forma. */
@Composable
internal fun formaYPersonas(junta: SavingsCircle): String {
    val forma = stringResource(if (junta.kind == CircleKind.Pot) R.string.juntas_bote_comun else R.string.juntas_por_turnos)
    val cuantas = junta.peopleCount ?: return forma
    return stringResource(R.string.prestado_quien_y_cuando, forma, pluralStringResource(R.plurals.juntas_personas, cuantas, cuantas))
}

/** «Tú cobras en enero» o, si no cambia cada mes, «Tú cobras el 5 de enero». Si ya pasó, si se ha cobrado o no. */
@Composable
internal fun cuandoCobras(p: CircleProgress): String {
    val dia = p.myDay ?: return ""
    return when {
        p.circle.receivedDay != null -> stringResource(R.string.juntas_ya_has_cobrado)
        p.isMyTurn && p.isThisMonth -> stringResource(R.string.juntas_este_mes_cobras_tu)
        p.isMyTurn -> stringResource(R.string.juntas_ahora_cobras_tu)
        p.awaitsPayout -> stringResource(R.string.juntas_te_tocaba_cobrar, diaDeMes(dia))
        p.circle.cadence == CircleCadence.Month -> stringResource(R.string.juntas_tu_cobras_en, Fechas.mes(dia))
        else -> stringResource(R.string.juntas_tu_cobras_el, diaDeMes(dia))
    }
}

@Composable
internal fun diaDeMes(dia: LocalDate): String = stringResource(R.string.comun_dia_de_mes, dia.dayOfMonth, Fechas.mes(dia))

internal fun iconoMeta(g: Goal): Icono {
    val n = g.trimmedName.lowercase()
    return when {
        g.kind == GoalKind.Debt -> Iconos.creditCard
        "vacacion" in n -> Iconos.umbrella
        "emergencia" in n -> Iconos.shield
        else -> iconoPorNombre(n) ?: Iconos.piggyBank
    }
}

internal fun iconoJunta(junta: SavingsCircle): Icono = iconoPorNombre(junta.trimmedName.lowercase()) ?: Iconos.users

private fun iconoPorNombre(nombre: String): Icono? = when {
    "viaje" in nombre -> Iconos.plane
    "coche" in nombre -> Iconos.car
    "casa" in nombre || "piso" in nombre -> Iconos.house
    "regalo" in nombre -> Iconos.gift
    "oficina" in nombre || "trabajo" in nombre -> Iconos.building2
    else -> null
}

@Composable private fun resumenMeta(p: GoalProgress): String {
    val g = p.goal
    val llegada = p.projectedMonth
    val limite = g.targetDay
    val faltan = p.monthsLeft
    return when {
        p.isReached -> if (g.kind == GoalKind.Savings) stringResource(R.string.metas_meta_conseguida) else stringResource(R.string.metas_deuda_pagada)
        g.kind == GoalKind.Debt && faltan != null -> pluralStringResource(R.plurals.metas_deuda_cuotas, faltan, faltan)
        llegada != null && faltan != null ->
            if (faltan >= 12) stringResource(R.string.metas_a_este_ritmo_en_mes_de_ano, Fechas.mes(llegada.atDay(1)), llegada.year) else stringResource(R.string.metas_a_este_ritmo_en_mes, Fechas.mes(llegada.atDay(1)))
        limite != null -> stringResource(R.string.metas_para_mes, Fechas.mes(limite), limite.year)
        else -> stringResource(R.string.metas_faltan, importe(p.remaining))
    }
}

/** Cargando: la forma de las tarjetas, quietas. Sale a los 300 ms, para no parpadear. */
@Composable
private fun CargandoAhorro() {
    if (!esqueletoVisible()) return
    val lee = stringResource(R.string.comun_cargando)
    repeat(3) { i ->
        Box(
            Modifier.asoma().fillMaxWidth().height(if (i == 0) 104.dp else 148.dp).clip(StmShapes.tarjeta).background(Stm.tokens.superficie)
                .semantics { if (i == 0) contentDescription = lee },
        )
    }
}
