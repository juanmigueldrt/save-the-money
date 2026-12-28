package com.savethemoney.android.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.CircleCadence
import com.savethemoney.android.data.CircleContribution
import com.savethemoney.android.data.CircleKind
import com.savethemoney.android.data.CircleProgress
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.SavingsCircle
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.Cifras
import com.savethemoney.android.ui.EnEstaCapa
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.cobraTurno
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.Divider
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.Progress
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmDialog
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.TodosLosTurnos
import com.savethemoney.android.ui.components.duracionDeAviso
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.conVibracion
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.CifraQueRueda
import com.savethemoney.android.ui.movimiento.FilasVivas
import com.savethemoney.android.ui.movimiento.LocalCierraCapa
import com.savethemoney.android.ui.movimiento.LocalDinero
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.SeAbre
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.alLlegar
import com.savethemoney.android.ui.movimiento.oLleva
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.movimiento.sitioDelDinero
import com.savethemoney.android.ui.panel.Accion
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.panel.cuandoVence
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.trasGuardar
import com.savethemoney.android.ui.trasladoDeCobro
import kotlinx.coroutines.delay
import java.time.LocalDate

/** Lo que hay abierto encima de una junta. */
private sealed interface CapaJunta {
    data object Menu : CapaJunta
    data object Borrar : CapaJunta
    data object Nota : CapaJunta
    data class Aporte(val id: String) : CapaJunta
}

/** 54 Una junta: la parte propia en un bote común o, por turnos, a quién le toca y cuándo se cobra. */
@Composable
fun Pantalla54(nav: Nav, circleId: String) {
    val finance = LocalSession.current.finance ?: return
    val modelo = finance.circles
    val action = rememberAction()
    val junta = rememberMientras(circleId, action.busy, modelo::circle) ?: return NoEncontrado(nav)
    // Lo de la junta cambia todo a la vez, cuando llega el dinero.
    val p = alLlegar(modelo.progress(junta), "junta:$circleId:todo")
    val dinero = LocalDinero.current
    val hoy = finance.today()
    var capa by remember { mutableStateOf<CapaJunta?>(null) }
    var borrado by remember { mutableStateOf<CircleContribution?>(null) }
    val vibra = recuerdaVibracion()
    val cierra = { capa = null }
    val aportar = { nav.go(Route.AportarJunta(junta.id)) }

    val duracion = duracionDeAviso(conBoton = borrado != null || action.repetible)
    LaunchedEffect(borrado, action.error) {
        if (borrado != null || action.error != null) {
            delay(duracion)
            // Tras un error, «Deshacer» vuelve a salir: se puede intentar otra vez.
            if (action.error != null) action.error = null else borrado = null
        }
    }
    val aviso: (@Composable () -> Unit)? = when {
        // Con la nota abierta, el fallo sale en ella.
        action.error != null && capa != CapaJunta.Nota -> {
            { AvisoDeFallo(action) }
        }
        borrado != null -> {
            {
                borrado?.let { aporte ->
                    Snackbar(stringResource(R.string.juntas_aporte_borrado, Money.format(aporte.amountMinor)), stringResource(R.string.comun_deshacer), Iconos.circleCheck) {
                        action.run {
                            modelo.restore(aporte)
                            borrado = null
                        }
                    }
                }
            }
        }
        else -> null
    }

    StmScreen(
        topBar = {
            CabeceraInterna(junta.trimmedName, nav::back) {
                BotonIcono(Iconos.ellipsis, stringResource(R.string.comun_mas_opciones), { capa = CapaJunta.Menu }, tipo = TipoBoton.Tarjeta)
            }
        },
        destino = Destino(Tab.Mas, nav),
        snackbar = aviso?.let { { Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { it() } } },
        overlay = capa?.let { abierta ->
            {
                when (abierta) {
                    CapaJunta.Menu -> Hoja(junta.trimmedName, cierra) {
                        Column {
                            Accion(Iconos.pencil, stringResource(R.string.comun_editar)) {
                                capa = null
                                nav.go(Route.FormJunta(junta.id))
                            }
                            if (junta.receivedDay != null) {
                                Accion(Iconos.clock, stringResource(R.string.juntas_aun_no_me_ha_llegado)) {
                                    capa = null
                                    action.run { modelo.setReceived(junta, false) }
                                }
                            }
                            Accion(Iconos.eyeOff, stringResource(if (junta.isArchived) R.string.comun_desarchivar else R.string.comun_archivar)) {
                                capa = null
                                action.run {
                                    nav.trasGuardar({
                                        finance.cambiaArchivado(junta)
                                        vibra(Vibra.Leve)
                                    }) { if (!junta.isArchived) nav.back() }
                                }
                            }
                            Accion(Iconos.trash2, stringResource(R.string.comun_borrar), color = Stm.tokens.error) { capa = CapaJunta.Borrar }
                        }
                    }
                    CapaJunta.Borrar -> DialogoConfirmar(
                        stringResource(R.string.panel_borrar_este, junta.trimmedName), stringResource(R.string.juntas_borrar_aviso), stringResource(R.string.comun_borrar), cierra, marcha = action,
                    ) {
                        action.run {
                            modelo.delete(junta)
                            action.cierra(nav)
                        }
                    }
                    CapaJunta.Nota -> DialogoNota(junta, action, cierra) { texto ->
                        action.run {
                            modelo.save(junta.copy(note = texto))
                            action.yaEsta()
                            capa = null
                        }
                    }
                    // Si el aporte se borra en otro dispositivo con su hoja abierta, la hoja se va con él.
                    is CapaJunta.Aporte -> p.contributions.firstOrNull { it.id == abierta.id }?.let { aporte ->
                        Hoja(Money.format(aporte.amountMinor), cierra, Fechas.dia(aporte.day, hoy)) {
                            Accion(Iconos.trash2, stringResource(R.string.juntas_borrar_este_aporte), color = Stm.tokens.error) {
                                capa = null
                                action.run {
                                    modelo.delete(aporte)
                                    borrado = aporte
                                }
                            }
                        }
                    }
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.separacion)) {
            if (junta.kind == CircleKind.Pot) {
                TuParte(p, hoy, aportar)
            } else {
                // De lima a negra, con el mismo hueco.
                Box(Modifier.animateContentSize(Movimiento.reacomodo()).seFunde(p.awaitsPayout)) {
                    if (p.awaitsPayout) {
                        // Guardado, el botón sigue a la vista hasta que llega el dinero.
                        TeTocaCobrar(p, enabled = !action.busy && modelo.progress(junta).awaitsPayout) {
                            action.run {
                                conVibracion(vibra) {
                                    val traslado = trasladoDeCobro(p)
                                    dinero.oLleva(traslado) {
                                        finance.cobraTurno(junta)
                                        finance.deshacer.traslado = traslado
                                    }
                                }
                            }
                        }
                    } else {
                        TuCobro(p, hoy)
                    }
                }
                Turnos(p) { nav.go(Route.FormJunta(junta.id, orden = true)) }
                TuAporte(p, hoy, aportar)
                TusCuentas(p)
            }
            SeAbre(p.contributions.takeIf { it.isNotEmpty() }) { aportes -> TusAportes(aportes, junta.id, hoy) { capa = CapaJunta.Aporte(it.id) } }
            TuNota(junta) { capa = CapaJunta.Nota }
            Nota(stringResource(R.string.juntas_solo_lo_apunta))
        }
    }
}

/** Un dato a la izquierda y otro a la derecha o, con la letra grande, debajo. */
@Composable
private fun DosDatos(modifier: Modifier = Modifier, uno: @Composable (Modifier) -> Unit, otro: @Composable () -> Unit) {
    if (letraGrande()) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            uno(Modifier)
            otro()
        }
    } else {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            uno(Modifier.weight(1f))
            otro()
        }
    }
}

/** Bote común: lo puesto, lo que queda y el próximo aporte. */
@Composable
private fun TuParte(p: CircleProgress, hoy: LocalDate, onAportar: () -> Unit) = StmCard {
    val t = Stm.tokens
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.juntas_tu_parte), Modifier.semantics { heading() }, style = StmType.cabecera, color = t.texto)
        ImporteSuelto(Money.escrito(p.put), StmType.cifraGrande, t.texto, Modifier.sitioDelDinero(Cifras.parte(p.circle.id)), rueda = true)
        Progress(p.fraction, entrada = recuerdaEntrada("junta", cosa = p.circle.id), clave = "junta:${p.circle.id}")
        DosDatos(
            uno = { CifraQueRueda(if (p.isComplete) stringResource(R.string.juntas_ya_esta_todo) else stringResource(R.string.panel_te_quedan_cuanto, Money.format(p.remaining)), StmType.detalleFuerte, t.texto, it) },
            otro = { ImporteSuelto(ImporteEscrito.conPlantilla(stringResource(R.string.metas_de), Money.escrito(p.target)), StmType.detalle, t.texto2) },
        )
        if (!p.isComplete) {
            proximoAporte(p, hoy)?.let { Text(it, style = StmType.detalle, color = t.texto2) }
            BotonAportar(p, onAportar)
        }
    }
}

/** «Próximo aporte: 25,00 € el 1 de enero»; el primero aún no tiene importe. */
@Composable
internal fun proximoAporte(p: CircleProgress, hoy: LocalDate): String? {
    val dia = p.nextDay ?: return null
    val cuando = if (dia == hoy) stringResource(R.string.juntas_hoy) else stringResource(R.string.juntas_el_dia, diaDeMes(dia))
    val cuanto = p.suggested ?: return stringResource(R.string.juntas_proximo_aporte_sin_importe, cuando)
    return stringResource(R.string.juntas_proximo_aporte, Money.format(cuanto), cuando)
}

/** «Aportar 25,00 €»: abre el formulario con ese importe ya escrito. */
@Composable
private fun BotonAportar(p: CircleProgress, onClick: () -> Unit) {
    val cuanto = p.suggested
    Boton(if (cuanto == null) stringResource(R.string.metas_aportar) else stringResource(R.string.juntas_aportar_cuanto, Money.format(cuanto)), onClick, Modifier.fillMaxWidth())
}

/** Por turnos: cuándo se cobra y cuánto. Una vez cobrado, el día en que llegó. */
@Composable
private fun TuCobro(p: CircleProgress, hoy: LocalDate) {
    val t = Stm.tokens
    val dia = p.myDay ?: return
    val cobrado = p.circle.receivedDay
    StmCard(color = t.contraste) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(cuandoCobras(p), style = StmType.cabecera, color = t.sobreContraste)
            Importe(p.payout, Modifier.sitioDelDinero(Cifras.cobro(p.circle.id)), StmType.cifraGrande, contraste = true)
            val detalle = if (cobrado == null) {
                stringResource(R.string.juntas_el_dia_es_el_turno, Fechas.dia(dia, hoy), p.myTurn, p.circle.turns.orEmpty().size)
            } else {
                stringResource(R.string.juntas_recibido, Fechas.dia(cobrado, hoy))
            }
            Text(detalle, style = StmType.detalle, color = t.sobreContraste2)
        }
    }
}

/** Ha llegado el turno propio: se pregunta si ya se tiene el dinero. */
@Composable
private fun TeTocaCobrar(p: CircleProgress, enabled: Boolean, onRecibido: () -> Unit) {
    val t = Stm.tokens
    StmCard(color = t.lima, padding = 20.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StmIcon(Iconos.handCoins, t.sobreLima, size = 20.dp)
                Text(cuandoCobras(p), Modifier.weight(1f).semantics { heading() }, style = StmType.cabecera, color = t.sobreLima)
            }
            ImporteSuelto(Money.escrito(p.payout), StmType.cifraEnorme, t.sobreLima, Modifier.sitioDelDinero(Cifras.cobro(p.circle.id)), rueda = true)
            Text(stringResource(R.string.juntas_confirma), style = StmType.cuerpo, color = t.sobreLima)
            Boton(stringResource(R.string.juntas_ya_lo_he_recibido), onRecibido, Modifier.fillMaxWidth(), TipoBoton.Contraste, enabled = enabled)
        }
    }
}

@Composable
private fun Turnos(p: CircleProgress, onOrden: () -> Unit) = Lista(stringResource(R.string.juntas_turnos)) {
    val t = Stm.tokens
    val primero = p.turnDay(1)
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TodosLosTurnos(p, if (letraGrande()) 3 else 5)
        val quien = p.collector
        val texto = when {
            p.isFinished -> stringResource(R.string.juntas_han_pasado_todos)
            quien == null -> stringResource(R.string.juntas_empieza_el, diaDeMes(primero))
            p.isMyTurn -> stringResource(if (p.isThisMonth) R.string.juntas_segun_tu_orden_mes_tu else R.string.juntas_segun_tu_orden_ahora_tu)
            else -> stringResource(if (p.isThisMonth) R.string.juntas_segun_tu_orden_mes else R.string.juntas_segun_tu_orden_ahora, quien)
        }
        Text(texto, style = StmType.detalle, color = t.texto2)
        Boton(stringResource(R.string.juntas_cambiar_el_orden), onOrden, Modifier.fillMaxWidth(), TipoBoton.Secundario)
    }
}

/** Lo que toca poner en el turno en curso, con lo que faltara de los anteriores. */
@Composable
private fun TuAporte(p: CircleProgress, hoy: LocalDate, onAportar: () -> Unit) {
    val t = Stm.tokens
    val hasta = p.turnEnds
    if (p.isComplete || hasta == null) {
        // Aún no ha empezado: se puede aportar por adelantado, pero no toca todavía.
        if (!p.isComplete) BotonAportar(p, onAportar)
        return
    }
    StmCard {
        Column {
            val titulo = when {
                p.isFinished -> stringResource(R.string.juntas_te_falta_por_poner)
                p.circle.cadence == CircleCadence.Month -> stringResource(R.string.juntas_tu_aporte_de, Fechas.mes(p.turnDay(p.currentTurn)))
                else -> stringResource(R.string.juntas_tu_aporte_de_este_turno)
            }
            val detalle = when {
                p.due == 0L -> p.contributions.firstOrNull()?.let { stringResource(R.string.juntas_ultimo_aporte, Fechas.dia(it.day, hoy).lowercase()) }
                p.isFinished -> stringResource(R.string.juntas_han_pasado_todos)
                p.late > 0 -> stringResource(R.string.juntas_incluye_de_antes, Money.format(p.late))
                else -> stringResource(R.string.juntas_hasta_el, diaDeMes(hasta))
            }
            DosDatos(
                uno = { m ->
                    Column(m) {
                        Text(titulo, style = StmType.cuerpoFuerte, color = t.texto)
                        if (detalle != null) Text(detalle, style = StmType.detalle, color = t.texto2)
                    }
                },
                otro = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = if (letraGrande()) Alignment.Start else Alignment.End) {
                        Importe(-(if (p.due > 0) p.due else p.circle.contributionMinor ?: 0), Modifier.sitioDelDinero(Cifras.aporteDelTurno(p.circle.id)))
                        Box(Modifier.seFunde(p.due == 0L)) {
                            when {
                                p.due == 0L -> Etiqueta(Iconos.check, stringResource(R.string.juntas_aportado), t.lima, t.sobreLima)
                                p.late > 0 -> Etiqueta(Iconos.circleAlert, stringResource(R.string.juntas_atrasado), t.errorSuave, t.error)
                                else -> Etiqueta(Iconos.clock, cuandoVence(hasta, hoy), t.acentoSuave, t.texto)
                            }
                        }
                    }
                },
            )
            // Al cerrarse sigue diciendo lo que se ha aportado.
            SeAbre(p.takeIf { it.due > 0 }) { suya -> Box(Modifier.padding(top = 12.dp)) { BotonAportar(suya, onAportar) } }
        }
    }
}

@Composable
private fun TusCuentas(p: CircleProgress) = Lista(stringResource(R.string.juntas_tus_cuentas)) {
    val fila = @Composable { rotulo: Int, importe: Long ->
        DosDatos(
            Modifier.heightIn(min = 44.dp).semantics(mergeDescendants = true) {},
            { Text(stringResource(rotulo), it, style = StmType.cuerpo, color = Stm.tokens.texto) }, { Importe(-importe, rueda = true) },
        )
    }
    fila(R.string.juntas_has_puesto_hasta_hoy, p.put)
    Divider(inset = 0.dp, endInset = 0.dp)
    fila(R.string.juntas_te_falta_por_poner, p.remaining)
}

@Composable
private fun TusAportes(aportes: List<CircleContribution>, junta: String, hoy: LocalDate, onClick: (CircleContribution) -> Unit) = Lista(stringResource(R.string.juntas_tus_aportes)) {
    FilasVivas(aportes, { it.id }, lista = "junta:$junta", separador = { Divider(inset = 0.dp, endInset = 0.dp) }) { aporte ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).tap(StmShapes.interior) { onClick(aporte) }.padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(Fechas.dia(aporte.day, hoy), Modifier.weight(1f), style = StmType.cuerpo, color = Stm.tokens.texto)
            ImporteSuelto(Money.escrito(aporte.amountMinor), StmType.cuerpoFuerte, Stm.tokens.texto)
        }
    }
}

/** El apunte libre de quien creó la junta: nombres, fechas o lo que quiera recordar. */
@Composable
private fun TuNota(junta: SavingsCircle, onEditar: () -> Unit) = StmCard {
    val t = Stm.tokens
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.juntas_tu_nota), style = StmType.cuerpoFuerte, color = t.texto)
            Text(junta.note ?: stringResource(R.string.juntas_nota_vacia), style = StmType.cuerpo, color = t.texto2)
        }
        BotonIcono(Iconos.pencil, stringResource(R.string.juntas_editar_nota), onEditar)
    }
}

@Composable
private fun BoxScope.DialogoNota(junta: SavingsCircle, action: Action, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var texto by rememberSaveable { mutableStateOf(junta.note.orEmpty()) }
    val cambios = recuerdaCambios(texto, accion = action, cierra = onDismiss)
    val fallo = if (texto.trim().length > SavingsCircle.MAX_NOTE) junta.copy(note = texto).issue else null
    StmDialog(
        stringResource(R.string.juntas_tu_nota), onDismiss = onDismiss,
        actions = {
            DosBotones(
                Modifier.weight(1f),
                { Boton(stringResource(R.string.comun_cancelar), LocalCierraCapa.current ?: onDismiss, it, TipoBoton.Secundario) },
                { Boton(stringResource(R.string.comun_guardar), { onSave(texto) }, it, enabled = fallo == null, accion = action) },
            )
        },
    ) {
        cambios.EnEstaCapa()
        CampoNombre(stringResource(R.string.juntas_tu_nota), texto, { texto = it }, stringResource(R.string.juntas_solo_la_ves_tu), fallo ?: action.error, Modifier.padding(top = 12.dp), foco = true, lineas = 6)
    }
}
