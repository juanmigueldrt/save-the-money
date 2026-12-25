package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.CardInstallment
import com.savethemoney.android.data.CardPurchase
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.CategoryLearner
import com.savethemoney.android.data.MerchantDirectory
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.MovementTags
import com.savethemoney.android.data.MovementText
import com.savethemoney.android.data.Payee
import com.savethemoney.android.data.Recurrence
import com.savethemoney.android.data.SimilarMovements
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.MovementForm
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.cierraConDinero
import com.savethemoney.android.ui.components.Alerta
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.Chip
import com.savethemoney.android.ui.components.ChipRow
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.Eleccion
import com.savethemoney.android.ui.components.FalloDe
import com.savethemoney.android.ui.components.FilaCambia
import com.savethemoney.android.ui.components.FilaCifra
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.FilaEscribir
import com.savethemoney.android.ui.components.FilaPaso
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.HojaElegir
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.LocalDinero
import com.savethemoney.android.ui.movimiento.SeAbreSi
import com.savethemoney.android.ui.movimiento.Traslado
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.traslado
import com.savethemoney.android.ui.trasladoEntreCuentas
import java.time.Instant
import kotlin.math.abs

/** 07 Nuevo o editar movimiento: tipo, importe, concepto, categoría, cuenta, fecha y extras. */
@Composable
fun Pantalla07(nav: Nav, route: Route.FormMovimiento) {
    val session = LocalSession.current
    val finance = session.finance ?: return
    // Antes de comprobar que existe: al borrarlo, lo que falta por hacer (volver) no se corta.
    val action = rememberAction()
    val dinero = LocalDinero.current
    val movimiento = rememberFila(route.movementId, action.busy, finance::movement)
    if (route.movementId != null && movimiento == null) return NoEncontrado(nav)
    val form = remember { MovementForm(movimiento, route.accountId, route.transfer, route.toAccountId) }
    val base = remember { form.movement }
    var tipo by rememberSaveable { mutableIntStateOf(if (form.transfer) 2 else if (base?.let { !it.isExpense } ?: route.income) 1 else 0) }
    var importe by rememberSaveable { mutableStateOf(base?.let { Money.input(abs(it.amountMinor)) } ?: "") }
    var concepto by rememberSaveable { mutableStateOf(base?.description.orEmpty()) }
    var categoria by rememberSaveable { mutableStateOf(base?.categoryId) }
    var autoCategoria by rememberSaveable { mutableStateOf<String?>(null) }
    var cuenta by rememberSaveable { mutableStateOf(form.accountId ?: base?.accountId ?: finance.defaultAccount?.id) }
    var destino by rememberSaveable { mutableStateOf(form.toAccountId) }
    var fecha by rememberSaveable { mutableStateOf(base?.day ?: finance.today()) }
    var notas by rememberSaveable { mutableStateOf(base?.notes ?: "") }
    var beneficiario by rememberSaveable { mutableStateOf(base?.payee ?: "") }
    var etiquetas by rememberSaveable { mutableStateOf(MovementTags.text(base?.tags.orEmpty())) }
    var excluido by rememberSaveable { mutableStateOf(base?.excluded ?: false) }
    var revisado by rememberSaveable { mutableStateOf(base?.isReviewed ?: false) }
    // Tras cambiar la categoría: otros con el mismo concepto a los que ofrecer el mismo cambio.
    var parecidos by remember { mutableStateOf(emptyList<Movement>()) }
    var selector by remember { mutableStateOf<String?>(null) }
    var eligeFecha by remember { mutableStateOf(false) }
    // Sólo gasto nuevo en una tarjeta: normal (0), a plazos (1) o recurrente (2).
    var compra by rememberSaveable { mutableIntStateOf(0) }
    var plazos by rememberSaveable { mutableIntStateOf(CardPurchase.DEFAULT_MONTHS) }
    var cadaCompra by remember { mutableStateOf(Recurrence.Monthly) }
    var confirmaBorrar by remember { mutableStateOf(false) }
    recuerdaCambios(tipo, importe, concepto, categoria, cuenta, destino, fecha, notas, beneficiario, etiquetas, excluido, revisado, compra, plazos, cadaCompra, accion = action)
    // Uno por formulario: si «Guardar» se repite tras un fallo de red, la transferencia no se guarda dos veces.
    val idTransferencia = rememberSaveable { java.util.UUID.randomUUID().toString() }
    // Lo mismo para un movimiento nuevo: el reintento lleva el mismo identificador y no se apunta dos veces.
    val idMovimiento = rememberSaveable { java.util.UUID.randomUUID().toString() }
    val hoy = finance.today()
    val enTarjeta = form.movement == null && tipo == 0 && finance.account(cuenta)?.kind == AccountKind.CreditCard
    val tipoCategoria = if (tipo == 1) CategoryKind.Income else CategoryKind.Expense
    val elegida = finance.category(categoria)
    val resources = LocalResources.current

    // Los campos se comprueban en el orden en que se ven: se avisa del primero.
    fun guardar() = action.run {
        var traslado: Traslado? = null
        val valor = Money.entered(importe)?.takeIf { it != 0L }?.let(::abs) ?: noVale(resources.getString(R.string.form_movimiento_escribe_un_importe_por_ejemplo_12), "importe")
        // Una transferencia puede ir sin concepto, y ahí va debajo de las cuentas.
        if (tipo != 2) MovementDraft("", null, fecha, valor, concepto).issue?.let { noVale(it, "concepto") }
        val origen = cuenta ?: noVale(resources.getString(R.string.form_movimiento_elige_una_cuenta), "cuenta")
        val nota = notas.trim().ifEmpty { null }
        val quien = Payee.clean(beneficiario)
        val marcas = MovementTags.normalize(etiquetas)
        if (tipo == 2) {
            val hacia = destino ?: noVale(resources.getString(R.string.form_movimiento_elige_la_cuenta_de_destino), "destino")
            if (hacia == origen) noVale(resources.getString(R.string.form_movimiento_elige_dos_cuentas_distintas), "destino")
            val cat = finance.categories(CategoryKind.Transfer).firstOrNull()?.id
            val texto = concepto.ifBlank { "Transferencia" }
            finance.transfer(
                com.savethemoney.android.data.TransferDraft(
                    idTransferencia, origen, hacia, cat, fecha, valor, texto, texto, nota, excluido, quien, marcas,
                ),
            )
            traslado = trasladoEntreCuentas(valor, origen, hacia)
        } else {
            val draft = MovementDraft(
                origen, categoria, fecha, if (tipo == 0) -valor else valor, concepto, nota,
                excluded = excluido, payee = quien, tags = marcas, id = idMovimiento,
            )
            draft.issue?.let { noVale(it) }
            val editando = form.movement
            if (editando != null) {
                val cambiado = editando.copy(
                    accountId = draft.accountId, categoryId = draft.categoryId, bookedOn = draft.bookedOn.toString(),
                    amountMinor = draft.amountMinor, description = draft.description, notes = draft.notes,
                    excluded = draft.excluded, payee = draft.payee, tags = draft.tags,
                    reviewedAt = if (revisado) editando.reviewedAt ?: Instant.now().toString() else null,
                )
                finance.update(cambiado)
                if (editando.categoryId != draft.categoryId) {
                    val iguales = SimilarMovements.matches(cambiado, finance.recent, draft.categoryId)
                    if (iguales.isNotEmpty()) {
                        nav.sinGuardar.deja()
                        parecidos = iguales
                        return@run
                    }
                }
            } else if (enTarjeta && compra != 0) {
                finance.addCardPurchase(draft, if (compra == 1) CardPurchase.Installments(plazos) else CardPurchase.Recurring(cadaCompra))
                traslado = finance.traslado(draft)
            } else {
                finance.add(draft)
                traslado = finance.traslado(draft)
            }
        }
        // Un cambio no mueve dinero, y no toca el viaje de lo que aún se puede deshacer.
        traslado?.let { action.cierraConDinero(nav, finance, dinero, it) } ?: action.cierra(nav)
    }

    fun borrar(m: Movement) = action.run {
        finance.delete(m)
        val sale = {
            nav.back()
            // Su detalle ya no tiene nada que enseñar.
            if ((nav.current as? Route.DetalleMovimiento)?.movementId == m.id) nav.back()
        }
        // Con pregunta, deja ver el ✓. Sin ella se ve en la lista, que enseña «Deshacer».
        if (confirmaBorrar) action.cierra(nav, sale) else nav.sinPreguntar(sale)
    }

    val sinCategoria = stringResource(R.string.comun_sin_categoria)
    val eligeCuenta = stringResource(R.string.comun_elige_una_cuenta)
    val opcional = stringResource(R.string.form_movimiento_opcional)
    val soloEste = { nav.sinPreguntar(nav::back) }
    val esTransferencia = base?.transferId != null
    StmScreen(
        topBar = { CabeceraInterna(stringResource(if (form.movement != null) R.string.form_movimiento_editar_movimiento else R.string.form_movimiento_nuevo_movimiento), nav::back) },
        bottomBar = { PieAccion(stringResource(R.string.comun_guardar), accion = action, onClick = ::guardar) },
        overlay = when {
            parecidos.isNotEmpty() -> {
                {
                    // El movimiento ya está guardado: cerrar es «Solo este».
                    Hoja(stringResource(R.string.form_movimiento_cambiar_tambien_los_otros), soloEste) {
                        Text(
                            pluralStringResource(R.plurals.form_movimiento_hay_mas_con_el_concepto, parecidos.size, parecidos.size, MovementText.display(concepto), elegida?.name ?: sinCategoria),
                            style = StmType.cuerpo, color = Stm.tokens.texto2,
                        )
                        FalloDe(action)
                        Boton(stringResource(R.string.form_movimiento_cambiar_los_n, parecidos.size + 1), {
                            action.run {
                                finance.update(parecidos.map { it.copy(categoryId = categoria) })
                                action.cierra(nav)
                            }
                        }, Modifier.fillMaxWidth(), accion = action)
                        Boton(stringResource(R.string.form_movimiento_solo_este), soloEste, Modifier.fillMaxWidth(), TipoBoton.Secundario)
                    }
                }
            }
            confirmaBorrar && form.movement != null -> {
                {
                    DialogoConfirmar(
                        stringResource(R.string.movimientos_borrar_la_transferencia), alBorrar(listOf(form.movement), finance, stringResource(R.string.movimientos_aviso_borrar_transferencia)), stringResource(R.string.comun_borrar), { confirmaBorrar = false }, marcha = action,
                    ) {
                        borrar(form.movement)
                    }
                }
            }
            else -> selector?.let { campo ->
                {
                    val cerrar = { selector = null }
                    when (campo) {
                        "categoria" -> HojaElegir(
                            stringResource(R.string.comun_categoria),
                            listOf(Eleccion(sinCategoria, categoria == null) { categoria = null }) +
                                (finance.categories(tipoCategoria) + finance.categories(CategoryKind.Transfer)).map { cat -> Eleccion(cat.name, categoria == cat.id) { categoria = cat.id } },
                            cerrar,
                        )
                        "cadaCompra" -> HojaElegir(stringResource(R.string.form_movimiento_se_repite), Recurrence.Common.map { rec -> Eleccion(rec.title, rec == cadaCompra) { cadaCompra = rec } }, cerrar)
                        "destino" -> HojaElegir(stringResource(R.string.form_movimiento_cuenta_de_destino), finance.activeAccounts.map { a -> Eleccion(a.name, destino == a.id) { destino = a.id } }, cerrar)
                        else -> HojaElegir(stringResource(R.string.comun_cuenta), finance.activeAccounts.map { a -> Eleccion(a.name, cuenta == a.id) { cuenta = a.id } }, cerrar)
                    }
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (esTransferencia) {
                // La salida es siempre un gasto y la entrada un ingreso: aquí no se cambia.
                Ayuda(stringResource(R.string.form_movimiento_nota_transferencia), Iconos.info)
            } else {
                val tipos = listOf(stringResource(R.string.form_movimiento_gasto), stringResource(R.string.form_movimiento_ingreso))
                Segmented(if (form.movement != null) tipos else tipos + stringResource(R.string.form_movimiento_transferencia), tipo, { nuevo ->
                    tipo = nuevo
                    // Una categoría de ingreso no vale para un gasto; las de transferencia sirven para los dos.
                    val kind = elegida?.kind
                    if (kind != null && kind != CategoryKind.Transfer && kind != (if (nuevo == 1) CategoryKind.Income else CategoryKind.Expense)) categoria = null
                })
            }
            CampoImporte(importe, { importe = it }, foco = form.movement == null && importe.isEmpty(), error = action.falta("importe", importe))
            val filaConcepto = @Composable {
                FilaEscribir(stringResource(R.string.comun_concepto), concepto, { texto ->
                    concepto = MovementText.display(texto)
                    // Comercio conocido o concepto ya usado: pone la categoría sola si no la elegiste a mano.
                    if (tipo == 0 && (categoria == null || categoria == autoCategoria)) {
                        val sugerida = MerchantDirectory.suggestedCategory(concepto, true, finance.categories, CategoryLearner(finance.recent))?.id
                        categoria = sugerida ?: if (categoria == autoCategoria) null else categoria
                        autoCategoria = sugerida
                    }
                }, if (tipo == 2) opcional else stringResource(R.string.form_movimiento_que_es), error = action.falta("concepto", concepto))
            }
            val filaCuenta = @Composable {
                FilaElegir(
                    stringResource(if (tipo == 2) R.string.movimientos_desde_2 else R.string.comun_cuenta), finance.account(cuenta)?.name ?: eligeCuenta, error = action.falta("cuenta", cuenta),
                ) { selector = "cuenta" }
            }
            val filaFecha = @Composable { FilaElegir(stringResource(R.string.comun_fecha), if (fecha == hoy) Fechas.dia(fecha, hoy) else Fechas.largo(fecha, hoy)) { eligeFecha = true } }
            val puestas = MovementTags.normalize(etiquetas)
            val filaEtiquetas = @Composable {
                FilaEscribir(
                    stringResource(R.string.movimientos_etiquetas), etiquetas, { etiquetas = it }, stringResource(R.string.movimientos_ninguna), detalle = stringResource(R.string.form_movimiento_separadas_por_comas),
                    sugerencias = finance.knownTags.filter { it !in puestas }.take(6), onSugerencia = { etiquetas = MovementTags.text(puestas + it) },
                )
            }
            val filaBeneficiario = @Composable {
                val escrito = beneficiario.trim()
                val propuestos = if (escrito.isEmpty()) emptyList() else finance.knownPayees.filter { it.contains(escrito, ignoreCase = true) && !it.equals(escrito, ignoreCase = true) }.take(4)
                FilaEscribir(stringResource(R.string.movimientos_beneficiario), beneficiario, { beneficiario = it }, opcional, sugerencias = propuestos)
            }
            val filaNota = @Composable { FilaEscribir(stringResource(R.string.form_movimiento_nota), notas, { notas = it }, opcional, lineas = 6) }
            Column {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (tipo == 2) {
                        Grupo(
                            null, filaCuenta,
                            { FilaElegir(stringResource(R.string.movimientos_hacia_2), finance.account(destino)?.name ?: eligeCuenta, error = action.falta("destino", cuenta to destino)) { selector = "destino" } },
                            filaFecha, filaConcepto, filaEtiquetas, filaBeneficiario, filaNota,
                        )
                        Ayuda(stringResource(R.string.form_movimiento_se_apuntan_dos), Iconos.info)
                    } else {
                        Grupo(
                            null, filaConcepto, filaFecha, filaCuenta,
                            {
                                val sugerida = categoria != null && categoria == autoCategoria
                                FilaElegir(
                                    stringResource(R.string.comun_categoria), elegida?.name ?: sinCategoria,
                                    detalle = if (sugerida) stringResource(R.string.form_movimiento_sugerida) else null,
                                ) { selector = "categoria" }
                            },
                            filaEtiquetas, filaBeneficiario, filaNota,
                        )
                    }
                }
                SeAbreSi(enTarjeta) {
                    Column(Modifier.padding(top = 16.dp)) {
                        Text(
                            stringResource(R.string.form_movimiento_como_la_pagas), Modifier.padding(start = 4.dp, end = 4.dp, bottom = 16.dp).semantics { heading() },
                            style = StmType.cuerpoFuerte, color = Stm.tokens.texto,
                        )
                        Segmented(listOf(stringResource(R.string.form_movimiento_normal), stringResource(R.string.form_movimiento_a_plazos), stringResource(R.string.form_movimiento_se_repite)), compra, { compra = it })
                        SeAbreSi(compra == 1) {
                            APlazos(Money.entered(importe)?.let(::abs) ?: 0L, plazos, finance.cards.terms[cuenta]?.installmentRate ?: 14.0) { plazos = it }
                        }
                        SeAbreSi(compra == 2) {
                            Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(16.dp)) {
                                Grupo(null, { FilaElegir(stringResource(R.string.form_movimiento_se_repite), cadaCompra.title) { selector = "cadaCompra" } })
                                Ayuda(stringResource(R.string.form_movimiento_se_crea_un_pago_fijo_con), Iconos.info)
                            }
                        }
                    }
                }
            }
            Grupo(
                null,
                if (form.movement == null) null else ({ FilaCambia(stringResource(R.string.movimientos_revisado), revisado) { revisado = it } }),
                {
                    FilaCambia(stringResource(R.string.acciones_movimiento_excluir_del_presupuesto), excluido, stringResource(R.string.form_movimiento_sigue_contando)) { excluido = it }
                },
            )
            if (form.movement != null) {
                Boton(stringResource(if (esTransferencia) R.string.form_movimiento_borrar_transferencia else R.string.form_movimiento_borrar), {
                    if (esTransferencia) confirmaBorrar = true else borrar(form.movement)
                }, Modifier.fillMaxWidth(), TipoBoton.Destructivo, accion = action)
            }
        }
    }
    if (eligeFecha) SelectorFecha(fecha, { fecha = it }) { eligeFecha = false }
}

/** Una compra a plazos: en cuántos meses y lo que sale cada uno. */
@Composable
private fun APlazos(principal: Long, meses: Int, tin: Double, onMeses: (Int) -> Unit) = Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(16.dp)) {
    val cuota = CardPurchase.quote(principal, meses, tin)
    ChipRow(Modifier.fillMaxWidth()) {
        CardInstallment.commonMonths.forEach { m -> Chip(stringResource(R.string.form_movimiento_meses, m), selected = m == meses, onClick = { onMeses(m) }) }
    }
    Grupo(
        null,
        {
            // Los atajos no llegan a todos los plazos que da un banco.
            FilaPaso(
                stringResource(R.string.form_movimiento_plazos), "$meses",
                onMenos = if (meses > CardPurchase.MONTHS.first) ({ onMeses(meses - 1) }) else null, onMas = if (meses < CardPurchase.MONTHS.last) ({ onMeses(meses + 1) }) else null,
            )
        },
        { FilaCifra(stringResource(R.string.form_movimiento_cuota_al_mes), Money.format(cuota.monthly)) },
        { FilaCifra(stringResource(R.string.form_movimiento_total), Money.format(cuota.total)) },
        { FilaCifra(stringResource(R.string.form_movimiento_intereses), Money.format(cuota.interest), stringResource(R.string.form_movimiento_tin, tin.toString().removeSuffix(".0").replace('.', ','))) },
    )
    if (principal in 1 until CardPurchase.USUAL_MINIMUM) {
        Alerta(stringResource(R.string.form_movimiento_muchos_contratos_solo_aplazan))
    } else {
        Ayuda(stringResource(R.string.form_movimiento_la_cuota_se_suma))
    }
}
