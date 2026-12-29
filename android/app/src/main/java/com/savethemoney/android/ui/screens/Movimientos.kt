package com.savethemoney.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.MovementBulkEdit
import com.savethemoney.android.data.MovementDay
import com.savethemoney.android.data.MovementText
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.Bloqueo
import com.savethemoney.android.ui.Cifras
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.MismaPantallaSegura
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.Vista
import com.savethemoney.android.ui.components.AlLadoODebajo
import com.savethemoney.android.ui.components.Alerta
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.Btn
import com.savethemoney.android.ui.components.BtnKind
import com.savethemoney.android.ui.components.DesenfocaVentana
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.LineaFila
import com.savethemoney.android.ui.components.MerchantLogo
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.fondoDeOtraVentana
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.components.tapToggle
import com.savethemoney.android.ui.frases
import com.savethemoney.android.ui.iconoCategoria
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.CasillaRedonda
import com.savethemoney.android.ui.movimiento.FilasVivas
import com.savethemoney.android.ui.movimiento.LocalCierraCapa
import com.savethemoney.android.ui.movimiento.SeAbreSi
import com.savethemoney.android.ui.movimiento.TicQueSeDibuja
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.conSuDinero
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.movimiento.seVa
import com.savethemoney.android.ui.movimiento.sitioDelDinero
import com.savethemoney.android.ui.panel.Accion
import com.savethemoney.android.ui.queVuelven
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.trasGuardar
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

// ───────────────────────── Piezas de estas pantallas ─────────────────────────

/**
 * Al final de la lista de Movimientos: «Cargar más» pide la página siguiente. Si falla, el aviso y «Reintentar»: nunca
 * parece que la lista se ha acabado (ORC-85).
 */
@Composable
internal fun PieLista(finance: FinanceModel) {
    val action = rememberAction()
    val error = finance.listError
    if (error != null) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Alerta(stringResource(R.string.movimientos_no_se_han_podido_cargar, error), error = true)
            Boton(stringResource(R.string.comun_reintentar), { action.run { finance.retryList() } }, Modifier.fillMaxWidth(), TipoBoton.Contraste, Iconos.rotateCw, enabled = !finance.isLoadingList)
        }
    } else if (finance.list.hasMore) {
        Boton(
            stringResource(if (finance.isLoadingList) R.string.comun_cargando else R.string.movimientos_cargar_mas_movimientos), { action.run { finance.loadMoreList() } },
            Modifier.fillMaxWidth(), TipoBoton.Tarjeta, enabled = !finance.isLoadingList,
        )
    }
}

/**
 * Movimientos agrupados por día («Hoy», «Ayer», «Sábado, 19 de diciembre») con lo que suma cada día, sin transferencias. Las filas y
 * los días se abren y se cierran en su sitio; [lista] distingue esta lista de las demás al volver de un formulario.
 */
@Composable
internal fun ListaMovimientos(
    items: List<Movement>,
    finance: FinanceModel,
    lista: String,
    /** En modo «Seleccionar», los elegidos; nulo fuera de ese modo. */
    seleccion: Set<String>? = null,
    onClick: (Movement) -> Unit,
) {
    val t = Stm.tokens
    FilasVivas(MovementDay.group(items, finance.categories), { it.day }, lista = lista, hueco = 12.dp) { (dia, delDia, total) ->
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AlLadoODebajo(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics(mergeDescendants = true) { heading() }, hueco = 8.dp,
                nombre = { Text(Fechas.diaLargo(dia, finance.today()), style = StmType.cuerpoFuerte, color = t.texto) },
                valor = {
                    if (total != 0L) {
                        // La primera fila de un día abre también su total: sale con su importe.
                        val suyo = delDia.singleOrNull()?.let { Modifier.conSuDinero(Cifras.movimiento(it.id)) } ?: Modifier
                        ImporteSuelto(Money.escrito(total, signed = true), StmType.detalle, t.texto2, suyo, clave = "$lista:$dia:total")
                    }
                },
            )
            StmCard(padding = 0.dp) {
                FilasVivas(delDia, { it.id }, lista = "$lista:$dia", separador = { LineaFila() }) { m ->
                    FilaMovimiento(m, finance, elegido = seleccion?.contains(m.id), onClick = { onClick(m) })
                }
            }
        }
    }
}

/** Un movimiento. Con [elegido] no nulo se marca al tocarlo. Con la letra grande no se corta nada y el importe va debajo. */
@Composable
internal fun FilaMovimiento(m: Movement, finance: FinanceModel, detalle: String? = null, elegido: Boolean? = null, onClick: () -> Unit) {
    val t = Stm.tokens
    val grande = letraGrande()
    val cat = finance.category(m.categoryId)
    // En una pata de transferencia, la cuenta de la otra pata: «Hacia Ahorro» o «Desde Nómina».
    val otra = m.transferId?.let { id -> finance.recent.firstOrNull { it.transferId == id && it.id != m.id } ?: finance.list.rows.firstOrNull { it.transferId == id && it.id != m.id } }
        ?.let { finance.account(it.accountId)?.name }
    val partes = listOfNotNull(
        detalle ?: cat?.name ?: stringResource(R.string.comun_sin_categoria),
        if (detalle == null && otra == null) finance.account(m.accountId)?.name else null,
        otra?.let { stringResource(if (m.isExpense) R.string.movimientos_hacia else R.string.movimientos_desde, it) },
        m.payee,
        m.tags.takeIf { it.isNotEmpty() }?.joinToString(" ") { "#$it" },
    )
    // Lo que ya estaba al salir la fila no se vuelve a dibujar.
    val yaRevisado = remember { m.isReviewed }
    val aplazado = finance.cards.installment(m) != null
    val importe = @Composable {
        Column(horizontalAlignment = if (grande) Alignment.Start else Alignment.End) {
            // Una transferencia no es gasto ni ingreso, y lo excluido no cuenta.
            Box(Modifier.sitioDelDinero(Cifras.movimiento(m.id)).seFunde(m.excluded)) {
                if (m.excluded) {
                    ImporteSuelto(Money.escrito(m.amountMinor, signed = true), StmType.cuerpoFuerte, t.texto2, rueda = true)
                } else {
                    Importe(m.amountMinor, neutro = m.transferId != null || (!m.isExpense && !Vista.ingresosEnVerde), rueda = true)
                }
            }
            SeAbreSi(m.excluded) { EstadoMovimiento(stringResource(R.string.movimientos_excluido)) { StmIcon(Iconos.eyeOff, t.texto2, size = 14.dp) } }
            SeAbreSi(m.isReviewed) {
                EstadoMovimiento(stringResource(R.string.movimientos_revisado)) { TicQueSeDibuja(true, t.texto2, size = 14.dp, estrena = !yaRevisado) }
            }
            SeAbreSi(aplazado) { EstadoMovimiento(stringResource(R.string.form_movimiento_a_plazos)) { StmIcon(Iconos.calendarDays, t.texto2, size = 14.dp) } }
        }
    }
    val base = Modifier.fillMaxWidth().heightIn(min = 64.dp)
    Row(
        (if (elegido == null) base.tap(onClick = onClick) else base.tapToggle(elegido, Role.Checkbox) { onClick() }).padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.seFunde(elegido == null)) {
            if (elegido == null) MerchantLogo(m.description, iconoCategoria(cat), t.relleno, t.texto, 44.dp) else MarcaElegido(elegido)
        }
        val nombre = @Composable { modifier: Modifier ->
            Column(modifier) {
                val lineas = if (grande) Int.MAX_VALUE else 1
                Text(MovementText.display(m.description), style = StmType.cuerpoFuerte, color = t.texto, maxLines = lineas, overflow = TextOverflow.Ellipsis)
                Text(partes.joinToString(" · "), style = StmType.detalle, color = t.texto2, maxLines = lineas, overflow = TextOverflow.Ellipsis)
                if (grande) importe()
            }
        }
        // Si el importe no cabe al lado del nombre, baja debajo: un importe no se parte ni encoge.
        if (grande) nombre(Modifier.weight(1f)) else AlLadoODebajo(Modifier.weight(1f), nombre = { nombre(Modifier) }, valor = importe)
    }
}

@Composable
private fun EstadoMovimiento(texto: String, icono: @Composable () -> Unit) = Row(
    Modifier.padding(top = 2.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
) {
    icono()
    Text(texto, style = StmType.micro, color = Stm.tokens.texto2)
}

/** El círculo de una fila que se puede marcar. No se lee: la fila ya dice si está marcada. */
@Composable
internal fun MarcaElegido(elegido: Boolean) = CasillaRedonda(elegido, Stm.tokens.contraste, Stm.tokens.sobreContraste, lado = 28.dp)

/**
 * Lo que se puede hacer con un movimiento. La hoja se cierra al elegir, y el cambio se ve en la lista; [fuera], además, cuando ya
 * no es este el que toca ver: se ha borrado o se ha hecho una copia.
 */
@Composable
internal fun AccionesDeMovimiento(m: Movement, finance: FinanceModel, nav: Nav, action: Action, cerrar: () -> Unit, fuera: () -> Unit = {}, onBorrarTransferencia: () -> Unit) = Column {
    // El de la copia: si «Duplicar» se repite tras un fallo de red, no se apunta dos veces.
    val idCopia = rememberSaveable(m.id) { UUID.randomUUID().toString() }
    val baja = LocalCierraCapa.current ?: cerrar
    val vibra = recuerdaVibracion()
    // Mientras se guarda lo de otro movimiento, esperan: la hoja no se cierra sin hacer nada.
    val libre = !action.busy
    fun cambia(cambio: MovementBulkEdit) {
        baja()
        vibra(Vibra.Leve)
        action.run { finance.update(cambio.changes(listOf(m))) }
    }
    Accion(Iconos.pencil, stringResource(R.string.comun_editar)) {
        cerrar()
        nav.go(Route.FormMovimiento(movementId = m.id))
    }
    Accion(Iconos.check, stringResource(if (m.isReviewed) R.string.acciones_movimiento_marcar_sin_revisar else R.string.acciones_movimiento_marcar_revisado), enabled = libre) {
        cambia(MovementBulkEdit(reviewed = !m.isReviewed))
    }
    Accion(
        if (m.excluded) Iconos.eye else Iconos.eyeOff,
        stringResource(if (m.excluded) R.string.acciones_movimiento_volver_a_contar_en_el_presupuesto else R.string.acciones_movimiento_excluir_del_presupuesto),
        enabled = libre,
    ) { cambia(MovementBulkEdit(excluded = !m.excluded)) }
    // Duplicar una pata apuntaría solo un lado de la transferencia.
    if (m.transferId == null) {
        Accion(Iconos.copy, stringResource(R.string.detalle_movimiento_duplicar), enabled = libre) {
            baja()
            action.run {
                nav.trasGuardar({
                    finance.add(m.toDraft().copy(importHash = null, id = idCopia))
                    vibra(Vibra.Exito)
                }, fuera)
            }
        }
    }
    if (sePuedeAplazar(m, finance.account(m.accountId))) {
        Accion(Iconos.creditCard, stringResource(R.string.acciones_movimiento_pagar_a_plazos)) {
            cerrar()
            nav.go(Route.AplazarCompra(m.accountId, m.id))
        }
    }
    Accion(Iconos.trash2, stringResource(R.string.comun_borrar), color = Stm.tokens.error, enabled = libre) {
        if (m.transferId != null) {
            onBorrarTransferencia()
        } else {
            // La lista enseña «Deshacer», se borre desde donde se borre.
            baja()
            vibra(Vibra.Leve)
            action.run { nav.trasGuardar({ finance.delete(m) }, fuera) }
        }
    }
}

/** «Pagar a plazos» solo se ofrece en un gasto de una tarjeta en uso. Si esa compra no se puede aplazar, lo explica su pantalla. */
internal fun sePuedeAplazar(m: Movement, cuenta: Account?): Boolean =
    m.isExpense && m.transferId == null && cuenta?.kind == AccountKind.CreditCard && !cuenta.isArchived

/**
 * El movimiento [id] mientras exista. Al borrarlo sigue siendo el último que se vio hasta que [ocupado] acaba: sin esto, la
 * pantalla diría que no lo encuentra justo antes de cerrarse.
 */
@Composable
internal fun rememberMovimiento(id: String, finance: FinanceModel, ocupado: Boolean): Movement? {
    val ultimo = remember(id) { arrayOfNulls<Movement>(1) }
    val actual = finance.movement(id)
    if (actual != null || !(ocupado || seVa())) ultimo[0] = actual
    return ultimo[0]
}

/** Lo que avisa la pregunta: [antes], qué pagos vuelven a «Por pagar» y que no se puede deshacer. Sigue igual mientras se borra. */
@Composable
internal fun alBorrar(movimientos: List<Movement>, finance: FinanceModel, antes: String?): String {
    val frases = LocalResources.current.frases()
    val vuelven = remember { finance.queVuelven(movimientos, frases) }
    return listOfNotNull(antes, vuelven, stringResource(R.string.movimientos_no_se_puede_deshacer)).joinToString(" ")
}

/** Antes de borrar una pata de transferencia: avisa de que se borran las dos. */
@Composable
internal fun BoxScope.DialogoBorrarTransferencia(m: Movement, finance: FinanceModel, action: Action, onDismiss: () -> Unit, onDeleted: () -> Unit) = DialogoConfirmar(
    stringResource(R.string.movimientos_borrar_la_transferencia), alBorrar(listOf(m), finance, stringResource(R.string.movimientos_aviso_borrar_transferencia)), stringResource(R.string.comun_borrar), onDismiss, marcha = action,
) {
    action.run {
        finance.delete(m)
        action.yaEsta()
        onDismiss()
        onDeleted()
    }
}

/** Texto gris para listas vacías. */
@Composable
fun Vacio(texto: String) {
    Text(texto, Modifier.padding(vertical = 8.dp), style = StmType.bodyMedium, color = Stm.colors.onSurfaceVariant)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectorFecha(inicial: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = inicial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    // Bloqueada, el diálogo (otra ventana) no se pinta; la fecha elegida se conserva y vuelve al desbloquear.
    if (Bloqueo.app.bloqueada) return
    // Es otra ventana: el desenfoque lo pone el sistema, si el fabricante lo deja (ORC-532).
    val (fondo, cristal) = fondoDeOtraVentana()
    DatePickerDialog(
        onDismissRequest = onDismiss,
        colors = DatePickerDefaults.colors(containerColor = fondo),
        confirmButton = {
            Btn(stringResource(R.string.comun_aceptar), {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onDismiss()
            }, kind = BtnKind.Text)
        },
        dismissButton = { Btn(stringResource(R.string.comun_cancelar), onDismiss, kind = BtnKind.Text) },
    ) {
        DesenfocaVentana(cristal, 24.dp)
        MismaPantallaSegura()
        DatePicker(state, colors = DatePickerDefaults.colors(containerColor = fondo))
    }
}

/** Buscador: píldora con lupa, texto de ejemplo y, con algo escrito, la ✕ que lo borra. */
@Composable
internal fun CampoBusqueda(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier.padding(horizontal = 16.dp), autoFocus: Boolean = false) {
    val t = Stm.tokens
    val foco = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { foco.requestFocus() }
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).background(t.superficie, StmShapes.completo).border(1.dp, t.bordeControl, StmShapes.completo).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StmIcon(Iconos.search, t.texto2, size = 20.dp)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, Modifier.clearAndSetSemantics {}, style = StmType.cuerpo, color = t.texto2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value, onValueChange, Modifier.fillMaxWidth().focusRequester(foco).semantics { contentDescription = placeholder }, singleLine = true,
                textStyle = StmType.cuerpo.copy(color = t.texto), cursorBrush = SolidColor(t.texto),
            )
        }
        if (value.isEmpty()) {
            Spacer(Modifier.width(16.dp))
        } else {
            Box(Modifier.size(48.dp).tap(CircleShape) { onValueChange("") }, contentAlignment = Alignment.Center) {
                StmIcon(Iconos.x, t.texto, size = 18.dp, contentDescription = stringResource(R.string.movimientos_borrar_busqueda))
            }
        }
    }
}

/** «Cifra principal» (100 dp): etiqueta, cifra y nota. */
@Composable
internal fun CifraCuenta(label: String, value: String, note: String) =
    CifraCuenta(label, note) { Text(value, style = StmType.displaySmall, color = Stm.colors.onSurface) }

@Composable
internal fun CifraCuenta(label: String, note: String, cifra: @Composable () -> Unit) {
    val c = Stm.colors
    Column(Modifier.fillMaxWidth().heightIn(min = 100.dp).padding(top = 8.dp)) {
        Text(label, style = StmType.labelMedium, color = c.onSurfaceVariant)
        Spacer(Modifier.height(3.5.dp))
        cifra()
        Spacer(Modifier.height(4.5.dp))
        Text(note, style = StmType.bodyMedium, color = c.onSurfaceVariant)
    }
}
