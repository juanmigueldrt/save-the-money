package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Goal
import com.savethemoney.android.data.GoalKind
import com.savethemoney.android.data.GoalProgress
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Btn
import com.savethemoney.android.ui.components.BtnKind
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.FilledField
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.ListCard
import com.savethemoney.android.ui.components.ListItem
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.SelectorSheet
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.TopBar
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.icons.StmIcons
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.trasGuardar
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** 24 Nueva o editar meta: tipo, nombre, importe (con error), fecha, aporte necesario y datos opcionales. */
@Composable
fun Pantalla24(nav: Nav, goalId: String?) {
    val session = LocalSession.current
    val finance = session.finance ?: return
    val planning = finance.planning
    val c = Stm.colors
    val action = rememberAction()
    val vibra = recuerdaVibracion()
    val editando = rememberFila(goalId, action.busy, planning::goal)
    if (goalId != null && editando == null) return NoEncontrado(nav)
    // Identificador de la meta nueva, uno por formulario: reintentar el alta con el mismo no crea otra.
    val idMeta = rememberSaveable { java.util.UUID.randomUUID().toString() }
    val base = editando
    val hoy = planning.today()
    var kind by rememberSaveable(base) { mutableIntStateOf(if (base?.kind == GoalKind.Debt) 1 else 0) }
    var name by rememberSaveable(base) { mutableStateOf(base?.name ?: "") }
    var target by rememberSaveable(base) { mutableStateOf(base?.let { Money.format(it.targetMinor, symbol = false) } ?: "") }
    var fecha by rememberSaveable(base) { mutableStateOf(base?.targetDay) }
    var starting by rememberSaveable(base) { mutableStateOf(base?.startingMinor?.takeIf { it != 0L }?.let { Money.format(it, symbol = false) } ?: "") }
    var plan by rememberSaveable(base) { mutableStateOf(base?.monthlyPlanMinor?.let { Money.format(it, symbol = false) } ?: "") }
    var cuenta by rememberSaveable(base) { mutableStateOf(base?.accountId) }
    var eligeFecha by remember { mutableStateOf(false) }
    var eligeCuenta by remember { mutableStateOf(false) }
    var confirmar by remember { mutableStateOf(false) }
    recuerdaCambios(kind, name, target, fecha, starting, plan, cuenta, accion = action, clave = base)
    val deuda = kind == 1
    val invalid = target.isNotEmpty() && (Money.entered(target) ?: 0) <= 0
    val objetivo = Money.entered(target)?.takeIf { it > 0 } ?: base?.targetMinor
    val limite = fecha
    val necesario = if (limite != null && objetivo != null) {
        GoalProgress(
            Goal(editando?.id ?: "", "", name, targetMinor = objetivo, startingMinor = Money.entered(starting) ?: 0, targetOn = limite.toString()),
            planning.contributions, hoy,
        ).neededMonthly
    } else {
        null
    }
    val resources = LocalResources.current

    // Los campos se comprueban en el orden en que se ven: se avisa del primero.
    fun guardar() = action.run {
        Goal("", "", name, targetMinor = 1).issue?.let { noVale(it, "nombre") }
        val meta = Money.entered(target)?.takeIf { it > 0 } ?: noVale(resources.getString(if (deuda) R.string.form_meta_indica_cuanto_se_debia else R.string.form_meta_indica_cuanto_quieres_juntar), "objetivo")
        // Un campo vacío es cero o nada; lo que no se entiende, se avisa.
        val inicio = if (starting.isBlank()) 0 else Money.entered(starting) ?: noVale(resources.getString(R.string.form_meta_algun_importe_no_es_valido), "inicio")
        val previsto = if (plan.isBlank()) null else Money.entered(plan) ?: noVale(resources.getString(R.string.form_meta_algun_importe_no_es_valido), "previsto")
        val item = (editando ?: Goal(idMeta, planning.household.id, name, targetMinor = meta)).copy(
            name = name, kind = if (deuda) GoalKind.Debt else GoalKind.Savings, targetMinor = meta, startingMinor = inicio,
            monthlyPlanMinor = previsto, targetOn = fecha?.toString(), accountId = cuenta,
        )
        item.issue?.let { noVale(it) }
        planning.save(item)
        action.cierra(nav)
    }

    StmScreen(
        topBar = {
            TopBar(if (editando != null) stringResource(R.string.form_meta_editar_meta) else stringResource(R.string.form_meta_nueva_meta), navIcon = StmIcons.close, onNav = nav::back) {
                Btn(stringResource(R.string.comun_guardar), ::guardar, kind = BtnKind.Text, accion = action)
            }
        },
        snackbar = action.fallo?.let { e -> { Snackbar(e) } },
        overlay = when {
            confirmar && editando != null -> {
                {
                    DialogoConfirmar(
                        stringResource(R.string.metas_borrar_esta_meta), stringResource(R.string.metas_se_borran_tambien_sus_aportaciones),
                        stringResource(R.string.comun_borrar), { confirmar = false }, marcha = action,
                    ) {
                        action.run {
                            planning.delete(editando)
                            action.cierra(nav) {
                                // Se sale también del detalle, que ya no existe.
                                nav.back()
                                nav.back()
                            }
                        }
                    }
                }
            }
            eligeCuenta -> {
                {
                    SelectorSheet(
                        stringResource(R.string.form_meta_cuenta_asociada),
                        listOf<Pair<String, () -> Unit>>(stringResource(R.string.form_meta_ninguna) to { cuenta = null }) + finance.activeAccounts.map { a -> a.name to { cuenta = a.id } },
                        { eligeCuenta = false },
                    )
                }
            }
            else -> null
        },
    ) {
        Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Segmented(listOf(stringResource(R.string.form_meta_ahorro), stringResource(R.string.form_meta_pagar_deuda)), kind, { kind = it })
            val sinNombre = action.falta("nombre", name)
            FilledField(
                stringResource(R.string.form_meta_nombre_de_la_meta), name, { name = it },
                supporting = sinNombre ?: stringResource(R.string.form_meta_lo_veras_en_tu_lista_de), error = sinNombre != null,
            )
            val sinObjetivo = if (invalid) stringResource(R.string.form_meta_escribe_un_importe_por_ejemplo_150) else action.falta("objetivo", target)
            FilledField(
                if (deuda) stringResource(R.string.form_meta_cuanto_se_debia_al_empezar) else stringResource(R.string.form_meta_importe_objetivo), target, { target = it }, keyboard = KeyboardType.Decimal, calculator = true,
                trailing = if (sinObjetivo != null) StmIcons.error else null, supporting = sinObjetivo, error = sinObjetivo != null,
            )
            FilledField(
                stringResource(R.string.form_meta_fecha_limite), limite?.let { "${Fechas.mesTitulo(it)} ${it.year}" } ?: stringResource(R.string.form_meta_sin_fecha),
                trailing = StmIcons.calendarToday, onClick = { eligeFecha = true },
            )
            if (necesario != null && limite != null) {
                val meses = maxOf(1, ChronoUnit.MONTHS.between(YearMonth.from(hoy), YearMonth.from(limite)).toInt())
                StmCard(color = c.surfaceContainerHighest) {
                    Text(stringResource(R.string.form_meta_aporte_mensual_necesario), style = StmType.labelMedium, color = c.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    // «41,66 €/mes» es un importe suelto: los euros en negrita y «/mes» en normal.
                    ImporteSuelto(ImporteEscrito.conPlantilla(stringResource(R.string.form_meta_mes), importeEscrito(necesario)), StmType.titleLarge, c.onSurface)
                    Spacer(Modifier.height(4.dp))
                    Text(pluralStringResource(R.plurals.form_meta_durante_meses, meses, meses), style = StmType.bodySmall, color = c.onSurfaceVariant)
                }
            }
            ListCard {
                ListItem(stringResource(R.string.form_meta_solo_tu_ves_esta_meta))
            }
            // Lo que el diseño no dibuja y iOS sí permite va debajo, para no mover lo anterior.
            if (limite != null) Btn(stringResource(R.string.form_meta_quitar_la_fecha), { fecha = null }, kind = BtnKind.Text)
            val malInicio = action.falta("inicio", starting)
            FilledField(
                stringResource(if (deuda) R.string.form_meta_lo_que_ya_has_pagado_opcional else R.string.form_meta_lo_que_ya_tienes_opcional), starting, { starting = it },
                keyboard = KeyboardType.Decimal, calculator = true, supporting = malInicio, error = malInicio != null,
            )
            val malPrevisto = action.falta("previsto", plan)
            FilledField(
                stringResource(R.string.form_meta_aportacion_mensual_prevista), plan, { plan = it }, keyboard = KeyboardType.Decimal, calculator = true,
                supporting = malPrevisto, error = malPrevisto != null,
            )
            FilledField(stringResource(R.string.form_meta_cuenta_asociada), finance.account(cuenta)?.name ?: stringResource(R.string.form_meta_ninguna), trailing = StmIcons.arrowDropDown, onClick = { eligeCuenta = true })
            if (editando != null) {
                Btn(
                    if (editando.isArchived) stringResource(R.string.comun_desarchivar) else stringResource(R.string.comun_archivar),
                    {
                        action.run {
                            nav.trasGuardar({
                                finance.cambiaArchivado(editando)
                                vibra(Vibra.Leve)
                            }) {
                                nav.back()
                                // Lo archivado se ve en la lista, no en su detalle.
                                if (!editando.isArchived && (nav.current as? Route.Meta)?.goalId == editando.id) nav.back()
                            }
                        }
                    },
                    kind = BtnKind.Text,
                )
                Btn(stringResource(R.string.metas_borrar_meta_y_aportaciones), { confirmar = true }, kind = BtnKind.Text, color = c.error)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
    if (eligeFecha) SelectorFecha(limite ?: hoy.plusYears(1), { fecha = it }) { eligeFecha = false }
}
