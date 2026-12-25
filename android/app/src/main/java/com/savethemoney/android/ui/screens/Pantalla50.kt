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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Loan
import com.savethemoney.android.data.LoanBook
import com.savethemoney.android.data.LoanDirection
import com.savethemoney.android.data.LoanStatus
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Avatar
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.Divider
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmDialog
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.duracionDeAviso
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.CambiaDeLado
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.panel.Accion
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.panel.cuandoVence
import com.savethemoney.android.ui.panel.inicial
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.delay
import java.time.LocalDate

/** Lo que hay abierto encima de Prestado. */
private sealed interface CapaPrestado {
    val id: String

    data class Acciones(override val id: String) : CapaPrestado
    data class Borrar(override val id: String) : CapaPrestado
}

/** 50 Prestado: lo que me deben y lo que debo, con lo pendiente primero. */
@Composable
fun Pantalla50(nav: Nav) {
    val finance = LocalSession.current.finance ?: return
    val modelo = finance.loans
    val hoy = finance.today()
    // Hasta que se toca, se abre el lado que tiene algo; si los dos, «Me deben».
    var elegido by rememberSaveable { mutableStateOf<LoanDirection?>(null) }
    val meDeben = modelo.book(LoanDirection.OwedToMe)
    val debo = modelo.book(LoanDirection.IOwe)
    val lado = elegido ?: if (meDeben.open.isEmpty() && debo.open.isNotEmpty()) LoanDirection.IOwe else LoanDirection.OwedToMe
    var capa by remember { mutableStateOf<CapaPrestado?>(null) }
    var cambiaFecha by remember { mutableStateOf<Loan?>(null) }
    var devuelto by remember { mutableStateOf<Loan?>(null) }
    val action = rememberAction()
    val recarga = rememberAction()
    val vibra = recuerdaVibracion()
    val cierra = { capa = null }
    val apuntar = { nav.go(Route.FormPrestamo(direction = lado)) }

    val devuelve: (Loan) -> Unit = { prestamo ->
        elegido = lado
        action.run {
            devuelto = modelo.settle(prestamo)
            vibra(Vibra.Exito)
        }
    }
    val duracion = duracionDeAviso(conBoton = devuelto != null)
    LaunchedEffect(devuelto, action.error) {
        if (devuelto != null || action.error != null) {
            delay(duracion)
            // Tras un error, «Deshacer» vuelve a salir: se puede intentar otra vez.
            if (action.error != null) action.error = null else devuelto = null
        }
    }
    val aviso: (@Composable () -> Unit)? = when {
        action.error != null -> {
            { Snackbar(action.error.orEmpty()) }
        }
        devuelto != null -> {
            {
                devuelto?.let { hecho ->
                    Snackbar(stringResource(R.string.prestado_marcado, hecho.trimmedPerson), stringResource(R.string.comun_deshacer), Iconos.circleCheck) {
                        action.run {
                            modelo.reopen(modelo.loan(hecho.id) ?: hecho)
                            devuelto = null
                        }
                    }
                }
            }
        }
        else -> null
    }

    StmScreen(
        topBar = {
            CabeceraInterna(stringResource(R.string.prestado_prestado), nav::back) {
                BotonIcono(Iconos.plus, stringResource(R.string.prestado_apuntar), apuntar, tipo = TipoBoton.Tarjeta)
            }
        },
        destino = Destino(Tab.Mas, nav),
        snackbar = aviso?.let { { Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { it() } } },
        // Si el préstamo se borra en otro dispositivo con su hoja abierta, la hoja se va con él.
        overlay = capa?.let { abierta ->
            modelo.loan(abierta.id)?.let { prestamo ->
                {
                    when (abierta) {
                        is CapaPrestado.Acciones -> Hoja(prestamo.trimmedPerson, cierra, Money.format(prestamo.amountMinor)) {
                            AccionesPrestamo(
                                prestamo,
                                onDevuelto = {
                                    capa = null
                                    devuelve(prestamo)
                                },
                                onReabrir = {
                                    capa = null
                                    elegido = lado
                                    action.run { modelo.reopen(prestamo) }
                                },
                                onFecha = {
                                    capa = null
                                    cambiaFecha = prestamo
                                },
                                onEditar = {
                                    capa = null
                                    elegido = lado
                                    nav.go(Route.FormPrestamo(prestamo.id))
                                },
                                onBorrar = { capa = CapaPrestado.Borrar(prestamo.id) },
                            )
                        }
                        is CapaPrestado.Borrar -> StmDialog(
                            stringResource(R.string.prestado_borrar_este, prestamo.trimmedPerson), stringResource(R.string.prestado_borrar_aviso), onDismiss = cierra,
                            actions = {
                                DosBotones(
                                    Modifier.weight(1f),
                                    { Boton(stringResource(R.string.comun_cancelar), cierra, it, TipoBoton.Secundario) },
                                    {
                                        Boton(stringResource(R.string.comun_borrar), {
                                            capa = null
                                            elegido = lado
                                            action.run { modelo.delete(prestamo) }
                                        }, it, TipoBoton.Destructivo, accion = action)
                                    },
                                )
                            },
                        )
                    }
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.separacion)) {
            Segmented(
                listOf(stringResource(R.string.prestado_me_deben), stringResource(R.string.prestado_debo)), if (lado == LoanDirection.OwedToMe) 0 else 1,
                { elegido = if (it == 0) LoanDirection.OwedToMe else LoanDirection.IOwe },
            )
            CambiaDeLado(if (lado == LoanDirection.OwedToMe) 0 else 1) { puesto ->
                val suyo = if (puesto == 0) LoanDirection.OwedToMe else LoanDirection.IOwe
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.separacion)) Lado@{
                    val libro = if (puesto == 0) meDeben else debo
                    if (!modelo.isLoaded) {
                        if (modelo.isLoading || recarga.busy) {
                            CargandoPrestado()
                        } else {
                            Recado(Iconos.circleAlert, stringResource(R.string.prestado_no_llegan), stringResource(R.string.prestado_revisa_la_conexion), stringResource(R.string.comun_reintentar)) {
                                recarga.run { finance.load() }
                            }
                        }
                        return@Lado
                    }
                    AvisoDatosViejos(finance, modelo.error, recarga.busy) { recarga.run { finance.load() } }
                    if (libro.open.isEmpty() && libro.settled.isEmpty()) {
                        val frase = when {
                            modelo.loans.isEmpty() -> R.string.prestado_nadie_debe_nada
                            suyo == LoanDirection.OwedToMe -> R.string.prestado_nadie_te_debe_nada
                            else -> R.string.prestado_no_debes_nada
                        }
                        Recado(Iconos.handCoins, stringResource(frase), stringResource(R.string.prestado_apunta_lo_que_prestes), stringResource(R.string.prestado_apuntar), apuntar)
                        return@Lado
                    }
                    Resumen(libro, hoy)
                    val abre = { prestamo: Loan -> capa = CapaPrestado.Acciones(prestamo.id) }
                    if (libro.open.isNotEmpty()) {
                        Lista(stringResource(if (libro.open.size == 1) R.string.prestado_pendiente else R.string.prestado_pendientes)) {
                            libro.open.forEachIndexed { i, prestamo ->
                                key(prestamo.id) {
                                    if (i > 0) Divider(inset = 0.dp, endInset = 0.dp)
                                    FilaPrestado(prestamo, hoy) { abre(prestamo) }
                                    // Lo vencido pide hacer algo: sus dos salidas van a la vista. En lo demás, al tocar la fila.
                                    if (prestamo.status(hoy) == LoanStatus.Overdue) {
                                        Box(Modifier.padding(bottom = 12.dp)) {
                                            DosBotones(
                                                Modifier.fillMaxWidth(),
                                                { Boton(stringResource(yaDevuelto(prestamo)), { devuelve(prestamo) }, it, accion = action) },
                                                { Boton(stringResource(R.string.prestado_cambiar_fecha), { cambiaFecha = prestamo }, it, TipoBoton.Secundario, accion = action) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (libro.settled.isNotEmpty()) {
                        Lista(stringResource(R.string.prestado_ya_devueltos)) {
                            libro.settled.forEachIndexed { i, prestamo ->
                                key(prestamo.id) {
                                    if (i > 0) Divider(inset = 0.dp, endInset = 0.dp)
                                    FilaPrestado(prestamo, hoy) { abre(prestamo) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    cambiaFecha?.let { prestamo ->
        SelectorFecha(maxOf(prestamo.dueDay ?: hoy, hoy), { dia ->
            elegido = lado
            action.run { modelo.save(prestamo.copy(dueOn = dia.toString())) }
        }) { cambiaFecha = null }
    }
}

private fun yaDevuelto(prestamo: Loan) = if (prestamo.direction == LoanDirection.OwedToMe) R.string.prestado_ya_me_lo_devolvio else R.string.prestado_ya_lo_devolvi

/** Lo que se puede hacer con un préstamo, en su hoja. */
@Composable
private fun AccionesPrestamo(prestamo: Loan, onDevuelto: () -> Unit, onReabrir: () -> Unit, onFecha: () -> Unit, onEditar: () -> Unit, onBorrar: () -> Unit) = Column {
    if (prestamo.isSettled) {
        Accion(Iconos.clock, stringResource(R.string.prestado_aun_no_esta_devuelto), onClick = onReabrir)
    } else {
        Accion(Iconos.check, stringResource(yaDevuelto(prestamo)), onClick = onDevuelto)
        Accion(Iconos.calendarDays, stringResource(if (prestamo.dueDay == null) R.string.prestado_poner_fecha else R.string.prestado_cambiar_fecha), onClick = onFecha)
    }
    Accion(Iconos.pencil, stringResource(R.string.comun_editar), onClick = onEditar)
    Accion(Iconos.trash2, stringResource(R.string.comun_borrar), color = Stm.tokens.error, onClick = onBorrar)
}

/** Dos botones lado a lado o, con la letra grande, uno debajo de otro. */
@Composable
internal fun DosBotones(modifier: Modifier, uno: @Composable (Modifier) -> Unit, otro: @Composable (Modifier) -> Unit) {
    if (letraGrande()) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            uno(Modifier.fillMaxWidth())
            otro(Modifier.fillMaxWidth())
        }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            uno(Modifier.weight(1f))
            otro(Modifier.weight(1f))
        }
    }
}

/** El total de un lado, de cuántas personas y lo que más urge. */
@Composable
private fun Resumen(libro: LoanBook, hoy: LocalDate) = StmCard {
    val t = Stm.tokens
    val meDeben = libro.direction == LoanDirection.OwedToMe
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(if (meDeben) R.string.prestado_te_tienen_que_devolver else R.string.prestado_tienes_que_devolver), style = StmType.detalle, color = t.texto2)
        Importe(libro.signedTotal, style = StmType.cifraGrande)
        Text(resumen(libro, meDeben, hoy), style = StmType.detalle, color = t.texto2)
    }
}

@Composable
private fun resumen(libro: LoanBook, meDeben: Boolean, hoy: LocalDate): String {
    if (libro.open.isEmpty()) return stringResource(R.string.prestado_nada_pendiente)
    val cuantas = libro.people.size
    val personas = when {
        cuantas == 1 -> stringResource(if (meDeben) R.string.prestado_de_una_persona else R.string.prestado_a_una_persona)
        meDeben -> stringResource(R.string.prestado_de_personas, cuantas)
        else -> stringResource(R.string.prestado_a_personas, cuantas)
    }
    val solo = libro.open.size == 1
    val vencidos = libro.overdue
    val primero = vencidos.singleOrNull()
    val vencio = primero?.dueDay?.let { cuandoVence(it, hoy) }
    val proximo = libro.next
    val dia = proximo?.dueDay
    val urge = when {
        primero != null && vencio != null -> if (solo) "$vencio." else stringResource(R.string.prestado_el_de, primero.trimmedPerson, vencio.lowercase())
        vencidos.isNotEmpty() -> stringResource(R.string.prestado_vencidos, vencidos.size)
        proximo == null || dia == null -> null
        dia == hoy -> if (solo) stringResource(R.string.prestado_acordasteis_hoy) else stringResource(R.string.prestado_la_proxima_hoy, proximo.trimmedPerson)
        else -> {
            val fecha = stringResource(R.string.comun_dia_de_mes, dia.dayOfMonth, Fechas.mes(dia))
            if (solo) stringResource(R.string.prestado_acordasteis_el, fecha) else stringResource(R.string.prestado_la_proxima, proximo.trimmedPerson, fecha)
        }
    }
    return listOfNotNull(personas, urge).joinToString(" ")
}

/** Un préstamo: quién, cuánto, cuándo y cómo está. Con la letra grande, todo en una columna. Al tocarlo se abren sus acciones. */
@Composable
private fun FilaPrestado(prestamo: Loan, hoy: LocalDate, onClick: () -> Unit) {
    val t = Stm.tokens
    val grande = letraGrande()
    val fecha = Fechas.cercana(prestamo.lentDay, hoy)
    val prestado = stringResource(if (prestamo.direction == LoanDirection.OwedToMe) R.string.prestado_prestado_el else R.string.prestado_te_lo_dejo_el, fecha)
    val devuelto = prestamo.settledDay
    val acordado = prestamo.dueDay
    val plazo = when {
        devuelto != null -> stringResource(R.string.prestado_devuelto_el, Fechas.cercana(devuelto, hoy))
        acordado != null -> stringResource(R.string.prestado_acordado, Fechas.cercana(acordado, hoy))
        else -> stringResource(R.string.prestado_sin_fecha_acordada)
    }
    val importe = @Composable {
        // Lo devuelto ya no entra ni sale: va sin signo ni color.
        if (prestamo.isSettled) Text(Money.format(prestamo.amountMinor), style = StmType.cuerpoFuerte, color = t.texto) else Importe(prestamo.signedAmount)
    }
    Column(Modifier.fillMaxWidth().tap(StmShapes.interior, onClick = onClick).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(inicial(prestamo.trimmedPerson), t.relleno, t.texto, 44.dp)
            Column(Modifier.weight(1f)) {
                Text(prestamo.trimmedPerson, style = StmType.cuerpoFuerte, color = t.texto)
                Text(prestado, style = StmType.detalle, color = t.texto2)
            }
            if (!grande) importe()
        }
        if (grande) {
            importe()
            Text(plazo, style = StmType.detalle, color = t.texto2)
            EstadoPrestamo(prestamo, hoy)
        } else {
            Row(Modifier.padding(start = 56.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(plazo, Modifier.weight(1f), style = StmType.detalle, color = t.texto2)
                EstadoPrestamo(prestamo, hoy)
            }
        }
    }
}

@Composable
private fun EstadoPrestamo(prestamo: Loan, hoy: LocalDate) {
    val t = Stm.tokens
    val estado = prestamo.status(hoy)
    val cuando = prestamo.dueDay?.takeIf { estado == LoanStatus.Overdue || estado == LoanStatus.Due }?.let { cuandoVence(it, hoy) }
    when (estado) {
        LoanStatus.Settled -> Etiqueta(Iconos.check, stringResource(R.string.prestado_devuelto), t.lima, t.sobreLima)
        LoanStatus.Overdue -> Etiqueta(Iconos.circleAlert, cuando.orEmpty(), t.errorSuave, t.error)
        LoanStatus.Due -> Etiqueta(Iconos.clock, cuando.orEmpty(), t.acentoSuave, t.texto)
        LoanStatus.Pending -> Etiqueta(Iconos.clock, stringResource(R.string.prestado_pendiente), t.relleno, t.texto)
    }
}

/** Cargando: la forma del total y de la lista, quietas. Sale a los 300 ms, para no parpadear. */
@Composable
private fun CargandoPrestado() {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(300)
        visible = true
    }
    if (!visible) return
    val lee = stringResource(R.string.comun_cargando)
    Box(Modifier.fillMaxWidth().height(112.dp).clip(StmShapes.tarjeta).background(Stm.tokens.superficie).semantics { contentDescription = lee })
    StmCard {
        repeat(5) {
            Box(Modifier.fillMaxWidth().padding(vertical = 14.dp).height(20.dp).clip(StmShapes.grafico).background(Stm.tokens.rellenoFuerte))
        }
    }
}
