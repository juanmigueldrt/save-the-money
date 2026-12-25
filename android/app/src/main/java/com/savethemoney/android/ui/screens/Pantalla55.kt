package com.savethemoney.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.CircleCadence
import com.savethemoney.android.data.CircleKind
import com.savethemoney.android.data.CircleProgress
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.SavingsCircle
import com.savethemoney.android.ui.EnEstaCapa
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.BotonPaso
import com.savethemoney.android.ui.components.Divider
import com.savethemoney.android.ui.components.IconoGrande
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmDialog
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.eligeOpcion
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.CambiaDeLado
import com.savethemoney.android.ui.movimiento.CifraQueRueda
import com.savethemoney.android.ui.movimiento.FilasVivas
import com.savethemoney.android.ui.movimiento.Guardado
import com.savethemoney.android.ui.movimiento.LocalCierraCapa
import com.savethemoney.android.ui.movimiento.PuntoDeOpcion
import com.savethemoney.android.ui.movimiento.bordeDeOpcion
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import java.time.LocalDate
import java.util.UUID

private enum class PasoJunta { Tipo, Datos, Orden }

/** Cuántas personas propone una junta por turnos nueva. */
private const val PERSONAS = 5

/**
 * 55 Nueva junta, por pasos: qué forma tiene, sus datos y, por turnos, quién cobra cuándo. Al editar [circleId] la forma no se
 * puede cambiar; con [orden], se abre directamente en el orden.
 */
@Composable
fun Pantalla55(nav: Nav, circleId: String?, orden: Boolean) {
    val finance = LocalSession.current.finance ?: return
    val modelo = finance.circles
    val hoy = finance.today()
    val base = rememberRow(circleId, modelo::circle)
    if (circleId != null && base == null) return NoEncontrado(nav)
    val resources = LocalResources.current
    val primero = when {
        base == null -> PasoJunta.Tipo
        orden && base.kind == CircleKind.Rotating -> PasoJunta.Orden
        else -> PasoJunta.Datos
    }
    // Uno por formulario: repetir el alta con el mismo no crea otra junta.
    val id = rememberSaveable { UUID.randomUUID().toString() }
    var paso by rememberSaveable(base) { mutableStateOf(primero) }
    var kind by rememberSaveable(base) { mutableStateOf(base?.kind ?: CircleKind.Pot) }
    var nombre by rememberSaveable(base) { mutableStateOf(base?.name.orEmpty()) }
    var importe by rememberSaveable(base) { mutableStateOf((base?.myTargetMinor ?: base?.contributionMinor)?.let(Money::input).orEmpty()) }
    var cadencia by rememberSaveable(base) { mutableStateOf(base?.cadence ?: CircleCadence.Month) }
    var empieza by rememberSaveable(base) { mutableStateOf(base?.startDay ?: hoy) }
    // Bote común: es opcional decirlo.
    var personas by rememberSaveable(base) { mutableStateOf(base?.people) }
    val otra = { n: Int -> resources.getString(R.string.juntas_persona_n, n) }
    var turnos by rememberSaveable(base) { mutableStateOf(base?.turns ?: (listOf(resources.getString(R.string.juntas_tu)) + (2..PERSONAS).map(otra))) }
    var mio by rememberSaveable(base) { mutableStateOf((base?.myTurn ?: 1) - 1) }
    var eligeFecha by remember { mutableStateOf(false) }
    var renombra by rememberSaveable { mutableStateOf<Int?>(null) }
    val action = rememberAction()
    recuerdaCambios(kind, nombre, importe, cadencia, empieza, personas, turnos, mio, accion = action, clave = base)
    val porTurnos = kind == CircleKind.Rotating

    /** La junta como quedaría ahora. */
    fun borrador(): SavingsCircle {
        val dinero = Money.entered(importe)?.takeIf { it > 0 }
        val partida = base ?: SavingsCircle(id, finance.household.id, nombre, kind, startsOn = empieza.toString())
        val nueva = partida.copy(
            name = nombre, kind = kind, cadence = cadencia, startsOn = empieza.toString(), myTargetMinor = dinero.takeIf { !porTurnos }, people = personas.takeIf { !porTurnos },
            contributionMinor = dinero.takeIf { porTurnos }, turns = turnos.takeIf { porTurnos }, myTurn = (mio + 1).takeIf { porTurnos },
        )
        // Si el turno propio pasa a ser más adelante, no puede estar cobrado.
        val aunNoToca = CircleProgress(nueva, emptyList(), hoy).myDay?.isAfter(hoy) == true
        return if (aunNoToca) nueva.copy(payoutReceivedOn = null) else nueva
    }

    val atras: () -> Unit = { if (paso == primero) nav.back() else paso = PasoJunta.entries[paso.ordinal - 1] }
    BackHandler(enabled = paso != primero, onBack = atras)
    val ultimo = paso == PasoJunta.Orden || (paso == PasoJunta.Datos && !porTurnos)
    val seguir: () -> Unit = {
        action.run {
            if (paso != PasoJunta.Tipo) borrador().let { b -> b.issue?.let { noVale(it, if (b.trimmedName.isEmpty()) "nombre" else if ((b.myTargetMinor ?: b.contributionMinor ?: 0) <= 0) "importe" else null) } }
            if (ultimo) {
                val guardada = modelo.save(borrador())
                action.cierra(nav) {
                    nav.back()
                    // La recién creada se abre: lo siguiente es apuntar el primer aporte.
                    if (base == null) nav.go(Route.Junta(guardada.id))
                }
            } else {
                paso = PasoJunta.entries[paso.ordinal + 1]
            }
        }
    }

    StmScreen(
        topBar = { CabeceraInterna(stringResource(if (base == null) R.string.juntas_nueva else if (orden) R.string.juntas_cambiar_el_orden else R.string.juntas_editar), atras) },
        bottomBar = {
            val texto = if (!ultimo) R.string.juntas_seguir else if (base == null) R.string.juntas_crear else R.string.comun_guardar
            PieAccion(stringResource(texto), accion = action, onClick = seguir)
        },
        overlay = renombra?.let { i ->
            {
                var quien by rememberSaveable(i) { mutableStateOf(turnos[i]) }
                val cierra = { renombra = null }
                val cambios = recuerdaCambios(quien, clave = i, cierra = cierra)
                val guarda: () -> Unit = {
                    if (quien.isNotBlank()) {
                        turnos = turnos.mapIndexed { n, antes -> if (n == i) quien.trim() else antes }
                        renombra = null
                    }
                }
                StmDialog(
                    stringResource(R.string.panel_cambiar_nombre), onDismiss = cierra,
                    actions = {
                        DosBotones(
                            Modifier.weight(1f),
                            { Boton(stringResource(R.string.comun_cancelar), LocalCierraCapa.current ?: cierra, it, TipoBoton.Secundario) },
                            { Boton(stringResource(R.string.comun_guardar), guarda, it, enabled = quien.isNotBlank()) },
                        )
                    },
                ) {
                    cambios.EnEstaCapa()
                    CampoNombre(
                        stringResource(R.string.comun_nombre), quien, { quien = it }, stringResource(R.string.juntas_no_se_avisa), null, Modifier.padding(top = 12.dp), foco = true, onDone = guarda,
                    )
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (base == null) {
                Text(stringResource(R.string.juntas_paso, paso.ordinal + 1, if (porTurnos) 3 else 2), style = StmType.detalle, color = Stm.tokens.texto2)
            }
            CambiaDeLado(paso.ordinal) { puesto ->
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    when (PasoJunta.entries[puesto]) {
                        PasoJunta.Tipo -> Tipo(kind) { kind = it }
                        PasoJunta.Datos -> {
                            if (!porTurnos) Pregunta(stringResource(R.string.juntas_que_pones_tu))
                            CampoNombre(stringResource(R.string.comun_nombre), nombre, { nombre = it }, null, action.falta("nombre", nombre))
                            CampoNombre(
                                stringResource(if (porTurnos) R.string.juntas_aporte_de_cada_persona else R.string.juntas_tu_parte), importe, { importe = it },
                                if (porTurnos) null else stringResource(R.string.juntas_lo_que_pones_en_total), action.falta("importe", importe), dinero = true,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(if (porTurnos) R.string.juntas_cada_cuanto else R.string.juntas_cada_cuanto_aportas), style = StmType.detalleFuerte, color = Stm.tokens.texto)
                                Segmented(
                                    listOf(stringResource(R.string.juntas_semana), stringResource(R.string.juntas_15_dias), stringResource(R.string.juntas_mes)), cadencia.ordinal,
                                    { cadencia = CircleCadence.entries[it] },
                                )
                                if (!porTurnos) Text(stringResource(R.string.juntas_cuanto_pones_cada_vez), style = StmType.detalle, color = Stm.tokens.texto2)
                            }
                            CampoDia(stringResource(if (porTurnos) R.string.juntas_primer_turno else R.string.juntas_primer_aporte), Fechas.largo(empieza, hoy)) { eligeFecha = true }
                            if (porTurnos) {
                                val cuantas = turnos.size
                                Personas(
                                    cuantas, puedeMenos = cuantas > SavingsCircle.PEOPLE.first,
                                    // Se quita la última que no sea la propia.
                                    onMenos = {
                                        val quita = if (mio == cuantas - 1) cuantas - 2 else cuantas - 1
                                        turnos = turnos.filterIndexed { i, _ -> i != quita }
                                        if (quita < mio) mio -= 1
                                    },
                                    onMas = { turnos = turnos + otra(cuantas + 1) },
                                )
                                Money.entered(importe)?.takeIf { it > 0 }?.let { Cuentas(it, cuantas, cadencia, empieza) }
                            } else {
                                Personas(
                                    personas, puedeMenos = personas != null,
                                    onMenos = { personas = personas?.let { if (it <= SavingsCircle.PEOPLE.first) null else it - 1 } },
                                    onMas = { personas = personas?.plus(1) ?: SavingsCircle.PEOPLE.first },
                                )
                            }
                        }
                        PasoJunta.Orden -> {
                            Pregunta(stringResource(R.string.juntas_quien_cobra_cuando))
                            Orden(
                                turnos, mio, cuando = { cadencia.recurrence.occurrence(it, empieza) }, mes = cadencia == CircleCadence.Month, onNombre = { renombra = it },
                                onMover = { de, a ->
                                    turnos = turnos.toMutableList().apply { add(a, removeAt(de)) }
                                    mio = if (mio == de) a else if (mio == a) de else mio
                                },
                            )
                            Nota(stringResource(R.string.juntas_usa_las_flechas))
                        }
                    }
                }
            }
        }
    }
    if (eligeFecha) SelectorFecha(empieza, { empieza = it }) { eligeFecha = false }
}

@Composable
private fun Pregunta(texto: String) = Text(texto, Modifier.semantics { heading() }, style = StmType.titulo, color = Stm.tokens.texto)

@Composable
private fun Tipo(kind: CircleKind, onKind: (CircleKind) -> Unit) {
    val t = Stm.tokens
    val pot = kind == CircleKind.Pot
    Pregunta(stringResource(R.string.juntas_como_sera))
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Opcion(Iconos.piggyBank, stringResource(R.string.juntas_bote_comun), stringResource(R.string.juntas_bote_comun_detalle), pot) { onKind(CircleKind.Pot) }
        Opcion(Iconos.repeat, stringResource(R.string.juntas_por_turnos), stringResource(R.string.juntas_por_turnos_detalle), !pot) { onKind(CircleKind.Rotating) }
    }
    StmCard {
        Column(Modifier.seFunde(kind).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(if (pot) R.string.juntas_ejemplo_bote else R.string.juntas_ejemplo_turnos), style = StmType.cuerpoFuerte, color = t.texto)
            Text(stringResource(if (pot) R.string.juntas_ejemplo_bote_detalle else R.string.juntas_ejemplo_turnos_detalle), style = StmType.cuerpo, color = t.texto2)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StmIcon(Iconos.info, t.texto2, size = 18.dp)
        Text(stringResource(R.string.juntas_apunte_solo_tuyo), style = StmType.detalle, color = t.texto2)
    }
}

@Composable
private fun Opcion(icono: Icono, titulo: String, detalle: String, elegida: Boolean, onClick: () -> Unit) {
    val t = Stm.tokens
    Row(
        Modifier.fillMaxWidth().clip(StmShapes.interior).background(t.superficie).bordeDeOpcion(elegida)
            .eligeOpcion(elegida, onClick).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        IconoGrande(icono)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(titulo, style = StmType.cuerpoFuerte, color = t.texto)
            Text(detalle, style = StmType.detalle, color = t.texto2)
        }
        PuntoDeOpcion(elegida)
    }
}

/** Cuántas personas son. Sin decirlo ([cuantas] nulo), una raya. */
@Composable
private fun Personas(cuantas: Int?, puedeMenos: Boolean, onMenos: () -> Unit, onMas: () -> Unit) {
    val t = Stm.tokens
    val leido = if (cuantas == null) stringResource(R.string.juntas_sin_decir) else pluralStringResource(R.plurals.juntas_personas, cuantas, cuantas)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.juntas_cuantas_personas), style = StmType.cuerpoFuerte, color = t.texto)
            Text(stringResource(if (cuantas == null) R.string.juntas_contigo_incluido_opcional else R.string.juntas_contigo_incluido), style = StmType.detalle, color = t.texto2)
        }
        BotonPaso(Iconos.minus, stringResource(R.string.juntas_una_menos), TipoBoton.Tarjeta, onMenos.takeIf { puedeMenos })
        CifraQueRueda(
            cuantas?.toString() ?: "–", StmType.cifra.copy(textAlign = TextAlign.Center), t.texto,
            Modifier.widthIn(min = 32.dp).semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = leido
            },
            rapida = true,
        )
        BotonPaso(Iconos.plus, stringResource(R.string.juntas_una_mas), TipoBoton.Tarjeta, onMas.takeIf { cuantas == null || cuantas < SavingsCircle.PEOPLE.last })
    }
}

/** Lo que sale de esos datos: cuánto cobra cada persona, cuánto se pone en total y cuánto dura. */
@Composable
private fun Cuentas(aporte: Long, cuantas: Int, cadencia: CircleCadence, empieza: LocalDate) = StmCard {
    val t = Stm.tokens
    val fila = @Composable { rotulo: Int, valor: @Composable () -> Unit ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(rotulo), Modifier.weight(1f), style = StmType.cuerpo, color = t.texto)
            valor()
        }
    }
    val raya = @Composable { Divider(inset = 0.dp, endInset = 0.dp) }
    val total = aporte * cuantas
    fila(R.string.juntas_cobra_cada_persona) { Importe(total) }
    raya()
    fila(R.string.juntas_pones_en_total) { Importe(-total) }
    raya()
    fila(R.string.juntas_ultimo_turno) {
        Text(Fechas.dia(cadencia.recurrence.occurrence(cuantas - 1, empieza), empieza), Modifier.weight(1f), style = StmType.cuerpoFuerte, color = t.texto, textAlign = TextAlign.End)
    }
}

/** Los turnos en orden: las flechas los mueven y el nombre se toca para cambiarlo. */
@Composable
private fun Orden(turnos: List<String>, mio: Int, cuando: (Int) -> LocalDate, mes: Boolean, onNombre: (Int) -> Unit, onMover: (Int, Int) -> Unit) = StmCard(padding = 12.dp) {
    val t = Stm.tokens
    // Dos personas pueden llamarse igual: cada fila se sigue por el puesto en el que empezó.
    var puestos by remember { mutableStateOf(turnos.indices.map { "turno:$it" }) }
    val mueve = { de: Int, a: Int ->
        Guardado.apunta(puestos[de])
        puestos = puestos.toMutableList().apply { add(a, removeAt(de)) }
        onMover(de, a)
    }
    FilasVivas(puestos, { it }, separador = { Divider(inset = 0.dp, endInset = 0.dp) }) { puesto ->
        val i = puestos.indexOf(puesto)
        // Al volver atrás esta lista aún se ve, y puede que ya haya una persona menos.
        val nombre = turnos.getOrNull(i) ?: return@FilasVivas
        val propio = i == mio
        val quien = if (propio) stringResource(R.string.juntas_tu) else nombre
        val dia = cuando(i)
        Row(Modifier.fillMaxWidth().heightIn(min = Dimens.zonaTactil), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = Dimens.zonaTactil).tap(StmShapes.interior, enabled = !propio) { onNombre(i) }.padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${i + 1}", Modifier.widthIn(min = 18.dp), style = StmType.cuerpoFuerte, color = t.texto2)
                Column(Modifier.weight(1f)) {
                    Text(quien, style = StmType.cuerpoFuerte, color = t.texto)
                    Text(if (mes) "${Fechas.mesTitulo(dia)} ${dia.year}" else "${Fechas.corto(dia)} ${dia.year}", style = StmType.detalle, color = t.texto2)
                }
            }
            BotonIcono(Iconos.arrowUp, stringResource(R.string.juntas_subir_a, quien), { mueve(i, i - 1) }, tipo = TipoBoton.Tarjeta, enabled = i > 0)
            BotonIcono(Iconos.arrowDown, stringResource(R.string.juntas_bajar_a, quien), { mueve(i, i + 1) }, tipo = TipoBoton.Tarjeta, enabled = i < turnos.lastIndex)
        }
    }
}
