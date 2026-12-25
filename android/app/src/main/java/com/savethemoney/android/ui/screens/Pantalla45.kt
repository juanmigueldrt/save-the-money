package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.ExtraBudget
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.FilaCambia
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.tapToggle
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.movimiento.LocalCierraCapa
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import java.util.UUID

/** 45 Crear o editar un presupuesto extra. */
@Composable
fun Pantalla45(nav: Nav, extraId: String?) {
    val session = LocalSession.current
    val finance = session.finance ?: return
    val budgets = finance.budgets
    val action = rememberAction()
    val hoy = finance.today()
    val editando = rememberFila(extraId, action.busy) { id -> budgets.extraBudgets.firstOrNull { it.id == id } }
    if (extraId != null && editando == null) return NoEncontrado(nav)
    // Identificador del extra nuevo, uno por formulario y guardado al girar: reintentar el alta con el mismo no crea otro.
    val idExtra = rememberSaveable { UUID.randomUUID().toString() }
    val extra = remember { editando ?: ExtraBudget(idExtra, budgets.household.id, startsOn = budgets.period.start) }
    var nombre by rememberSaveable { mutableStateOf(extra.name) }
    var limite by rememberSaveable { mutableStateOf(if (extra.limit == 0L) "" else Money.input(extra.limit)) }
    var desde by rememberSaveable { mutableStateOf(extra.startsOn) }
    var conFin by rememberSaveable { mutableStateOf(extra.endsOn != null) }
    var hasta by rememberSaveable { mutableStateOf(extra.endsOn ?: extra.startsOn.plusDays(30)) }
    val categorias = remember { mutableStateListOf<String>().apply { addAll(extra.categoryIds) } }
    val cuentas = remember { mutableStateListOf<String>().apply { addAll(extra.accountIds) } }
    var favorito by rememberSaveable { mutableStateOf(extra.isFavorite) }
    var eligeFecha by remember { mutableStateOf<String?>(null) }
    var selector by remember { mutableStateOf<String?>(null) }
    var confirmar by remember { mutableStateOf(false) }
    recuerdaCambios(nombre, limite, desde, conFin, hasta, categorias.sorted(), cuentas.sorted(), favorito, accion = action)
    val resources = LocalResources.current
    // Los campos se comprueban en el orden en que se ven: se avisa del primero.
    val guardar = {
        action.run {
            ExtraBudget("", "", nombre, limit = 1, startsOn = desde).issue?.let { noVale(it, "nombre") }
            val amount = Money.entered(limite)?.takeIf { it > 0 } ?: noVale(resources.getString(R.string.form_extra_escribe_un_limite_por_ejemplo_800), "limite")
            val updated = extra.copy(
                name = nombre, limit = amount, startsOn = desde, endsOn = if (conFin) hasta else null,
                categoryIds = categorias.sorted(), accountIds = cuentas.sorted(), isFavorite = favorito,
            )
            updated.issue?.let { noVale(it) }
            budgets.save(updated)
            action.cierra(nav)
        }
    }
    val todas = stringResource(R.string.movimientos_todas)
    val cuantas = @Composable { n: Int -> if (n == 0) todas else pluralStringResource(R.plurals.form_extra_elegidas, n, n) }
    StmScreen(
        topBar = { CabeceraInterna(if (editando == null) stringResource(R.string.form_extra_nuevo_presupuesto_extra) else editando.name, nav::back) },
        bottomBar = { PieAccion(stringResource(R.string.comun_guardar), accion = action, onClick = guardar) },
        overlay = if (confirmar && editando != null) {
            {
                DialogoConfirmar(stringResource(R.string.form_extra_borrar, editando.name), stringResource(R.string.form_extra_los_movimientos_no_se_borran), stringResource(R.string.comun_borrar), { confirmar = false }, marcha = action) {
                    action.run {
                        budgets.delete(editando)
                        action.cierra(nav)
                    }
                }
            }
        } else selector?.let { campo ->
            {
                if (campo == "categorias") {
                    HojaVarias(stringResource(R.string.categorias_categorias), stringResource(R.string.form_extra_sin_elegir_cuenta_todo), finance.categories(CategoryKind.Expense).map { it.id to it.name }, categorias) { selector = null }
                } else {
                    HojaVarias(stringResource(R.string.form_extra_cuentas), stringResource(R.string.form_extra_si_no_eliges_ninguna_cuentan_todas), finance.activeAccounts.map { it.id to it.name }, cuentas) { selector = null }
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CampoNombre(stringResource(R.string.form_extra_nombre), nombre, { nombre = it }, null, action.falta("nombre", nombre))
            CampoNombre(stringResource(R.string.form_extra_limite), limite, { limite = it }, null, action.falta("limite", limite), dinero = true)
            Grupo(null, { FilaCambia(stringResource(R.string.form_extra_favorito), favorito) { favorito = it } })
            Grupo(
                stringResource(R.string.movimientos_fechas),
                { FilaElegir(stringResource(R.string.form_extra_desde), Fechas.largo(desde, hoy)) { eligeFecha = "desde" } },
                { FilaCambia(stringResource(R.string.form_extra_con_fecha_de_fin), conFin) { conFin = it } },
                if (!conFin) null else ({ FilaElegir(stringResource(R.string.form_extra_hasta), Fechas.largo(hasta, hoy)) { eligeFecha = "hasta" } }),
            )
            Grupo(
                stringResource(R.string.form_extra_que_cuenta),
                { FilaElegir(stringResource(R.string.categorias_categorias), cuantas(categorias.size), stringResource(R.string.form_extra_sin_elegir_cuenta_todo)) { selector = "categorias" } },
                { FilaElegir(stringResource(R.string.form_extra_cuentas), cuantas(cuentas.size)) { selector = "cuentas" } },
            )
            if (editando != null) {
                Boton(stringResource(R.string.form_extra_borrar_presupuesto_extra), { confirmar = true }, Modifier.fillMaxWidth(), TipoBoton.Destructivo, accion = action)
            }
        }
    }
    eligeFecha?.let { campo ->
        SelectorFecha(if (campo == "hasta") hasta else desde, { if (campo == "hasta") hasta = it else desde = it }) { eligeFecha = null }
    }
}

/** Hoja para marcar varias: cada toque marca o desmarca. */
@Composable
private fun BoxScope.HojaVarias(titulo: String, detalle: String, opciones: List<Pair<String, String>>, puestas: MutableList<String>, onDismiss: () -> Unit) = Hoja(titulo, onDismiss, detalle) {
    val vibra = recuerdaVibracion()
    Column {
        opciones.forEach { (id, nombre) ->
            val puesta = id in puestas
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).tapToggle(puesta, Role.Checkbox) { si ->
                    vibra(Vibra.Leve)
                    if (si) puestas += id else puestas -= id
                }.padding(vertical = 6.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                MarcaElegido(puesta)
                Text(nombre, Modifier.weight(1f), style = if (puesta) StmType.cuerpoFuerte else StmType.cuerpo, color = Stm.tokens.texto)
            }
        }
    }
    Boton(stringResource(R.string.comun_aceptar), LocalCierraCapa.current ?: onDismiss, Modifier.fillMaxWidth())
}
