package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Goal
import com.savethemoney.android.data.GoalContribution
import com.savethemoney.android.data.GoalKind
import com.savethemoney.android.data.HouseholdMember
import com.savethemoney.android.data.Monedas
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.Cifras
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.TextosMeta
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BottomSheet
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.GrupoVivo
import com.savethemoney.android.ui.components.IconBtn
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.SelectorSheet
import com.savethemoney.android.ui.components.SheetItem
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.TopBar
import com.savethemoney.android.ui.frases
import com.savethemoney.android.ui.graficos.FrasesGraficos
import com.savethemoney.android.ui.graficos.GraficoMonedas
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.icons.StmIcons
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.alLlegar
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.sitioDelDinero
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros
import com.savethemoney.android.ui.trasGuardar

/**
 * 23 Una meta (GRAFICOS.md, «Monedas»): lo ahorrado con sus cien monedas, aportar (o archivar, si ya está), lo que falta y a
 * qué ritmo, y las aportaciones. Las de pagar una deuda dicen «Llevas pagado».
 */
@Composable
fun Pantalla23(nav: Nav, goalId: String) {
    val session = LocalSession.current
    val finance = session.finance ?: return
    val planning = finance.planning
    val action = rememberAction()
    val recarga = rememberAction()
    val vibra = recuerdaVibracion()
    val goal = rememberMientras(goalId, action.busy, planning::goal)
    if (goal == null) {
        // Sin las metas aún no se sabe si existe: cargando o, si no llegan, el error con «Reintentar».
        if (planning.seriesLoaded) return NoEncontrado(nav)
        StmScreen(topBar = { TopBar(null, onNav = nav::back) }) {
            if (finance.isLoading || recarga.busy) {
                CargandoLista()
            } else {
                EstadoPantalla(
                    Iconos.circleAlert, stringResource(R.string.monedas_no_llega), stringResource(R.string.prestado_revisa_la_conexion),
                    stringResource(R.string.comun_reintentar), Iconos.rotateCw, error = true,
                ) { recarga.run { finance.load() } }
            }
        }
        return
    }
    val p = planning.progress(goal)
    val aportes = key(goal.id) { alLlegar(planning.contributions(goal)) }
    val monedas = Monedas(goal, aportes)
    val hoy = planning.today()
    val textos = TextosMeta(LocalResources.current.frases(), hoy)
    val aportar = { nav.go(Route.Aportar(goal.id)) }
    val textoAportar = stringResource(if (goal.kind == GoalKind.Savings) R.string.metas_aportar else R.string.metas_apuntar_pago)
    val miembros by produceState(emptyList<HouseholdMember>(), planning.household.id) {
        value = runCatching { session.backend.members(planning.household.id) }.getOrDefault(emptyList())
    }
    var borrando by remember { mutableStateOf<GoalContribution?>(null) }
    var porBorrar by remember { mutableStateOf<GoalContribution?>(null) }
    var opciones by remember { mutableStateOf(false) }
    var borrarMeta by remember { mutableStateOf(false) }
    val editarMeta = {
        nav.go(Route.FormMeta(goal.id))
    }
    val archivar = {
        action.run {
            nav.trasGuardar({
                finance.cambiaArchivado(goal)
                vibra(Vibra.Leve)
            }) { if (!goal.isArchived) nav.back() }
        }
    }
    StmScreen(
        topBar = {
            TopBar(goal.trimmedName, onNav = nav::back) {
                IconBtn(StmIcons.edit, editarMeta, contentDescription = stringResource(R.string.comun_editar))
                IconBtn(StmIcons.moreVert, { opciones = true }, contentDescription = stringResource(R.string.comun_mas_opciones))
            }
        },
        snackbar = action.error?.let { e -> { Snackbar(e) } },
        overlay = borrando?.let { item ->
            {
                SelectorSheet(
                    Fechas.corto(item.day),
                    listOf<Pair<String, () -> Unit>>(stringResource(R.string.metas_borrar_esta_aportacion) to { porBorrar = item }),
                    { borrando = null },
                )
            }
        } ?: porBorrar?.let { item ->
            {
                DialogoConfirmar(
                    stringResource(R.string.metas_borrar_esta_aportacion_pregunta), stringResource(R.string.metas_la_meta_bajara),
                    stringResource(R.string.comun_borrar), { porBorrar = null }, marcha = action,
                ) {
                    action.run {
                        planning.delete(item)
                        action.yaEsta()
                        porBorrar = null
                    }
                }
            }
        } ?: if (borrarMeta) {
            {
                DialogoConfirmar(
                    stringResource(R.string.metas_borrar_esta_meta), stringResource(R.string.metas_se_borran_tambien_sus_aportaciones),
                    stringResource(R.string.comun_borrar), { borrarMeta = false }, marcha = action,
                ) {
                    action.run {
                        planning.delete(goal)
                        action.cierra(nav)
                    }
                }
            }
        } else if (opciones) {
            {
                BottomSheet(goal.trimmedName, onDismiss = { opciones = false }) {
                    // Conseguida, el botón es «Archivar»: aportar o sacar dinero sigue aquí.
                    if (monedas.conseguida) {
                        SheetItem(Iconos.plus, textoAportar) {
                            opciones = false
                            aportar()
                        }
                    }
                    SheetItem(StmIcons.edit, stringResource(R.string.comun_editar)) {
                        opciones = false
                        editarMeta()
                    }
                    SheetItem(StmIcons.visibilityOff, if (goal.isArchived) stringResource(R.string.comun_desarchivar) else stringResource(R.string.comun_archivar)) {
                        opciones = false
                        archivar()
                    }
                    SheetItem(StmIcons.delete, stringResource(R.string.metas_borrar_meta_y_aportaciones), Stm.colors.error, Stm.colors.error) {
                        opciones = false
                        borrarMeta = true
                    }
                }
            }
        } else null,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TarjetaMonedas(goal, monedas, textos)
            if (monedas.conseguida) {
                if (!goal.isArchived) Boton(stringResource(R.string.comun_archivar), { archivar() }, Modifier.fillMaxWidth(), tipo = TipoBoton.Secundario, accion = action)
            } else {
                Boton(textoAportar, aportar, Modifier.fillMaxWidth(), icono = Iconos.plus)
                Grupo(
                    null,
                    { FilaDato(stringResource(R.string.monedas_te_falta), importeEscrito(monedas.teFalta)) },
                    p.monthlyPace?.let { ritmo -> @Composable { FilaDato(stringResource(R.string.monedas_aportas_cada_mes), importeEscrito(ritmo)) } }
                        ?: @Composable { FilaElegir(stringResource(R.string.monedas_aportar_cada_mes), stringResource(R.string.monedas_elegir), onClick = editarMeta) },
                    textos.plazo(p)?.let { plazo -> @Composable { FilaDato(plazo.nombre, plazo.estado) } },
                    p.projectedMonth?.let { mes ->
                        @Composable { FilaDato(stringResource(R.string.monedas_a_este_ritmo), stringResource(R.string.monedas_mes_de, Fechas.mes(mes.atDay(1)), mes.year)) }
                    },
                )
            }
            if (aportes.isNotEmpty()) {
                GrupoVivo(stringResource(R.string.monedas_tus_aportaciones), aportes.sortedByDescending { it.day }, { it.id }, "meta:${goal.id}") { item ->
                    val nombre = miembros.firstOrNull { it.profile.id == item.createdBy }?.profile?.name
                    FilaElegir(
                        Fechas.fecha(item.day, hoy),
                        detalle = listOfNotNull(nombre, item.note).joinToString(" · ").ifEmpty { null },
                        cifra = { ImporteSuelto(importeEscrito(item.amountMinor), StmType.cuerpoFuerte, Stm.tokens.texto) },
                    ) { borrando = item }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * La tarjeta de contraste: lo ahorrado, el porcentaje (o ✓ si ya está) y las cien monedas. TalkBack lee las cifras y, en el
 * dibujo, «Vacaciones, 57 %. Llevas 684,00 € de 1.200,00 €.»
 */
@Composable
private fun TarjetaMonedas(goal: Goal, monedas: Monedas, textos: TextosMeta) {
    val t = Stm.tokens
    val deuda = goal.kind != GoalKind.Savings
    val porcentaje = stringResource(R.string.monedas_porcentaje, monedas.llenas)
    StmCard(color = t.contraste) {
        Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(if (deuda) R.string.monedas_llevas_pagado else R.string.monedas_llevas_ahorrado), style = StmType.detalle, color = t.sobreContraste2)
            // El importe nunca se corta: si al lado no cabe el porcentaje, el porcentaje baja a la línea siguiente.
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                ImporteSuelto(importeEscrito(monedas.ahorrado), StmType.cifraGrande, t.sobreContraste, Modifier.align(Alignment.Bottom).sitioDelDinero(Cifras.meta(goal.id)), clave = "meta:${goal.id}")
                if (monedas.conseguida && !letraGrande()) {
                    StmIcon(Iconos.circleCheck, t.sobreContraste, size = 28.dp, contentDescription = porcentaje, modifier = Modifier.align(Alignment.Bottom))
                } else {
                    Text(porcentaje, Modifier.align(Alignment.Bottom), style = StmType.cifra.numeros, color = t.sobreContraste)
                }
            }
            Text(detalle(goal, monedas, textos), style = StmType.detalle, color = t.sobreContraste2)
        }
        Spacer(Modifier.height(8.dp))
        val frase = FrasesGraficos(LocalResources.current.frases(), Money.display).monedas(goal.trimmedName, monedas, deuda)
        GraficoMonedas(monedas, frase, goal.id)
    }
}

/** «De 1.200,00 €. Cada moneda son 12,00 €.» o, si ya está, «Meta conseguida el 21 de diciembre» (con el año si no es este). */
@Composable
private fun detalle(goal: Goal, monedas: Monedas, textos: TextosMeta): String {
    val deuda = goal.kind != GoalKind.Savings
    if (!monedas.conseguida) return stringResource(R.string.monedas_de_cada_moneda, Money.format(monedas.objetivo), Money.format(monedas.valorMoneda))
    val dia = monedas.conseguidaEl ?: return stringResource(if (deuda) R.string.metas_deuda_pagada else R.string.metas_meta_conseguida)
    return textos.conseguida(goal.kind, dia)
}
