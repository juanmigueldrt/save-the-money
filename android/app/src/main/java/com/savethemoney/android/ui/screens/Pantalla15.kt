package com.savethemoney.android.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Budget
import com.savethemoney.android.data.BudgetCategory
import com.savethemoney.android.data.BudgetGroup
import com.savethemoney.android.data.BudgetTemplate
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.BudgetModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.Alerta
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.DosBotones
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.FilaCambia
import com.savethemoney.android.ui.components.FilaPaso
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.LoQueFalta
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.campoMal
import com.savethemoney.android.ui.components.traeSiFalta
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.iconoCategoria
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.recuerdaColor
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.panel.anuncia
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros

/** 15 Editar presupuesto: ingresos previstos, reparto, arrastre, avisos y límites por categoría. [deCero]: sin partir del último. */
@Composable
fun Pantalla15(nav: Nav, deCero: Boolean = false) {
    val finance = LocalSession.current.finance ?: return
    val budgets = finance.budgets
    val action = rememberAction()
    val inicial = if (deCero && budgets.budget == null) Budget(budgets.household.id, budgets.period) else budgets.draft
    // Lo escrito solo se rehace al llegar lo guardado, no al guardar ni al recargar.
    var income by rememberSaveable(inicial.period, budgets.isLoaded) { mutableStateOf(if (inicial.expectedIncome == 0L) "" else Money.input(inicial.expectedIncome)) }
    var partes by rememberSaveable(inicial.period, budgets.isLoaded) { mutableStateOf(BudgetGroup.entries.map { inicial.template.percentage(it) }) }
    val limites = rememberSaveable(inicial.period, budgets.isLoaded, saver = mapaSaver) { mutableStateMapOf<String, String>().apply { inicial.limits.forEach { (k, v) -> put(k, Money.input(v)) } } }
    var arrastre by rememberSaveable(inicial.period, budgets.isLoaded) { mutableStateOf(inicial.carryOver) }
    var aviso by rememberSaveable(inicial.period, budgets.isLoaded) { mutableIntStateOf(inicial.warnPercent) }
    var propuesta by remember { mutableStateOf<String?>(null) }
    val suma = partes.sum()
    val gastos = finance.categories(CategoryKind.Expense)
    val resources = LocalResources.current

    fun guardar() = action.run {
        val previstos = if (income.isBlank()) 0L else Money.entered(income)?.takeIf { it >= 0 }
            ?: noVale(resources.getString(R.string.editar_presupuesto_los_ingresos_previstos_no_son_un), "ingresos")
        val leidos = limites.filterValues { it.isNotBlank() }.mapValues { (id, texto) ->
            Money.entered(texto)?.takeIf { it >= 0 }
                ?: noVale(resources.getString(R.string.editar_presupuesto_el_limite_no_es_valido, finance.category(id)?.name ?: resources.getString(R.string.editar_presupuesto_una_categoria)), id)
        }.filterValues { it > 0 }
        val (necesidades, deseos, ahorro) = partes
        budgets.save(inicial.copy(expectedIncome = previstos, template = BudgetTemplate(necesidades, deseos, ahorro), limits = leidos, carryOver = arrastre, warnPercent = aviso))
        action.cierra(nav)
    }
    fun proponer() {
        val sugeridos = budgets.suggestedLimits(finance.categories)
        if (sugeridos.isEmpty()) {
            propuesta = resources.getString(R.string.editar_presupuesto_aun_no_hay_gastos_en_los)
        } else {
            propuesta = null
            limites.clear()
            sugeridos.forEach { (k, v) -> limites[k] = Money.input(v) }
        }
    }
    LaunchedEffect(Unit) { if (!budgets.isLoaded) budgets.load() }
    // Hasta que llega lo guardado no se puede editar: se escribiría encima de un presupuesto que ya existe.
    if (!budgets.isLoaded) return SinCargar(stringResource(R.string.presupuesto_editar_presupuesto), budgets, action, nav)
    recuerdaCambios(income, partes, limites.filterValues { it.isNotBlank() }.toSortedMap(), arrastre, aviso, accion = action, clave = inicial.period to budgets.isLoaded)
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.presupuesto_editar_presupuesto), nav::back) },
        bottomBar = { PieAccion(stringResource(R.string.comun_guardar), enabled = suma == 100, accion = action, onClick = ::guardar) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CampoNombre(stringResource(R.string.editar_presupuesto_ingresos_previstos), income, { income = it }, stringResource(R.string.editar_presupuesto_vacio_usa_lo_que_entre), action.falta("ingresos", income), dinero = true)
            Grupo(
                stringResource(R.string.editar_presupuesto_reparto),
                *BudgetGroup.entries.mapIndexed { i, grupo ->
                    @Composable {
                        fun pon(n: Int) { partes = partes.mapIndexed { j, p -> if (i == j) n.coerceIn(0, 100) else p } }
                        val parte = partes[i]
                        FilaPaso(grupo.title, "$parte\u00A0%", onMenos = if (parte > 0) ({ pon(parte - PASO) }) else null, onMas = if (parte < 100) ({ pon(parte + PASO) }) else null)
                    }
                }.toTypedArray(),
                {
                    val texto = stringResource(if (suma == 100) R.string.editar_presupuesto_suma_100 else R.string.editar_presupuesto_suma_mal, suma)
                    // Con la letra grande no caben los dos: el botón pasa a la línea de debajo.
                    FlowRow(Modifier.fillMaxWidth().padding(start = 16.dp), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                        Text(texto, Modifier.anuncia(texto), style = StmType.detalleFuerte, color = if (suma == 100) Stm.tokens.texto else Stm.tokens.error)
                        Boton(stringResource(R.string.editar_presupuesto_volver_a_50), { partes = listOf(50, 30, 20) }, tipo = TipoBoton.Texto)
                    }
                },
            )
            Grupo(
                stringResource(R.string.editar_presupuesto_arrastre_y_avisos),
                { FilaCambia(stringResource(R.string.editar_presupuesto_pasar_lo_que_sobre), arrastre, stringResource(R.string.editar_presupuesto_se_suma_al_siguiente)) { arrastre = it } },
                {
                    FilaPaso(
                        stringResource(R.string.editar_presupuesto_avisarme_al), "$aviso\u00A0%", stringResource(R.string.editar_presupuesto_del_limite_de_cada_categoria),
                        onMenos = if (aviso > 50) ({ aviso = (aviso - PASO).coerceAtLeast(50) }) else null, onMas = if (aviso < 100) ({ aviso = (aviso + PASO).coerceAtMost(100) }) else null,
                    )
                },
            )
            Text(stringResource(R.string.editar_presupuesto_limites_por_categoria), Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp).semantics { heading() }, style = StmType.cabecera, color = Stm.tokens.texto)
            DosBotones(
                Modifier.fillMaxWidth(),
                { m -> Boton(stringResource(R.string.editar_presupuesto_proponer_limites), ::proponer, m, TipoBoton.Tarjeta, Iconos.sparkles) },
                { m -> Boton(stringResource(R.string.editar_presupuesto_vaciar), { limites.clear() }, m, TipoBoton.Tarjeta, enabled = limites.values.any { it.isNotBlank() }) },
            )
            propuesta?.let { Alerta(it) }
            Ayuda(stringResource(R.string.editar_presupuesto_usa_tu_gasto_medio))
            BudgetGroup.entries.forEach { grupo ->
                val filas = gastos.filter { it.budgetGroup == grupo }
                if (filas.isNotEmpty()) {
                    Grupo(grupo.title, *filas.map { cat -> @Composable { FilaLimite(cat, limites[cat.id].orEmpty(), action.falta(cat.id, limites[cat.id].orEmpty())) { limites[cat.id] = it } } }.toTypedArray())
                }
            }
        }
    }
}

private const val PASO = 5

/** Lo escrito en los límites, para que sobreviva a un giro. */
private val mapaSaver = listSaver<SnapshotStateMap<String, String>, String>(
    save = { mapa -> mapa.entries.flatMap { listOf(it.key, it.value) } },
    restore = { lista -> mutableStateMapOf<String, String>().apply { lista.chunked(2).forEach { (k, v) -> put(k, v) } } },
)

@Composable
internal fun SinCargar(titulo: String, budgets: BudgetModel, action: Action, nav: Nav) = StmScreen(topBar = { CabeceraInterna(titulo, nav::back) }) {
    if (budgets.error == null) {
        CargandoLista()
    } else {
        EstadoPantalla(
            Iconos.circleAlert, stringResource(R.string.presupuesto_no_llega), stringResource(R.string.prestado_revisa_la_conexion), stringResource(R.string.comun_reintentar), Iconos.rotateCw, error = true,
        ) { action.run { budgets.load() } }
    }
}

/** Una categoría y su límite. Vacío, no tiene. */
@Composable
private fun FilaLimite(categoria: BudgetCategory, valor: String, error: String?, onChange: (String) -> Unit) {
    val pide = remember { FocusRequester() }
    Column(Modifier.traeSiFalta(error != null, pide)) {
        val t = Stm.tokens
        val borde by recuerdaColor(if (error != null) t.error else t.bordeControl)
        val lee = stringResource(R.string.editar_presupuesto_limite_de, categoria.name)
        val campo = @Composable { m: Modifier ->
            BasicTextField(
                valor, onChange,
                m.focusRequester(pide).semantics {
                    contentDescription = lee
                    campoMal(error)
                },
                textStyle = StmType.cuerpoFuerte.numeros.copy(color = t.texto, textAlign = TextAlign.End), singleLine = true, cursorBrush = SolidColor(t.texto),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next), visualTransformation = ConEuro,
                decorationBox = { dentro ->
                    Box(Modifier.heightIn(min = 48.dp).border(if (error != null) 2.dp else 1.dp, borde, StmShapes.interior).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterEnd) {
                        if (valor.isEmpty()) Text(stringResource(R.string.editar_presupuesto_sin_limite), Modifier.clearAndSetSemantics {}, style = StmType.cuerpo, color = t.texto2)
                        dentro()
                    }
                },
            )
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            StmIcon(iconoCategoria(categoria), t.texto)
            if (letraGrande()) {
                Column(Modifier.weight(1f)) {
                    Text(categoria.name, style = StmType.cuerpo, color = t.texto)
                    campo(Modifier.fillMaxWidth())
                }
            } else {
                Text(categoria.name, Modifier.weight(1f), style = StmType.cuerpo, color = t.texto)
                campo(Modifier.width(120.dp))
            }
        }
        LoQueFalta(error, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
    }
}
