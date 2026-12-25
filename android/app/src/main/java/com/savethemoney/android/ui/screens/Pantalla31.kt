package com.savethemoney.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.BudgetCategory
import com.savethemoney.android.data.BudgetGroup
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.Chip
import com.savethemoney.android.ui.components.ChipRow
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.GrupoVivo
import com.savethemoney.android.ui.components.LeadIcon
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.components.tapSelect
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.iconoCategoria
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.CambiaDeLado
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import java.util.UUID

/** 31 Categorías: gastos o ingresos, por grupo del presupuesto; tocar una para editarla. */
@Composable
fun Pantalla31(nav: Nav) {
    val finance = LocalSession.current.finance ?: return
    var ingresos by rememberSaveable { mutableStateOf(false) }
    val nueva = { nav.go(Route.FormCategoria(ingreso = ingresos)) }
    StmScreen(
        topBar = {
            CabeceraInterna(stringResource(R.string.categorias_categorias), nav::back) { BotonIcono(Iconos.plus, stringResource(R.string.categorias_nueva_categoria), nueva, tipo = TipoBoton.Tarjeta) }
        },
        destino = Destino(Tab.Mas, nav),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Segmentos(listOf(stringResource(R.string.categorias_gastos), stringResource(R.string.categorias_ingresos)), if (ingresos) 1 else 0) { ingresos = it == 1 }
            CambiaDeLado(if (ingresos) 1 else 0) { puesto -> ListaDeCategorias(finance, puesto == 1, nueva) { nav.go(Route.FormCategoria(it)) } }
        }
    }
}

@Composable
private fun ListaDeCategorias(finance: FinanceModel, ingresos: Boolean, onNueva: () -> Unit, onAbre: (String) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val lista = finance.categories(if (ingresos) CategoryKind.Income else CategoryKind.Expense)
    if (lista.isEmpty()) {
        EstadoPantalla(Iconos.tag, stringResource(R.string.categorias_no_hay), stringResource(R.string.categorias_crea_la_primera), stringResource(R.string.categorias_nueva_categoria), Iconos.plus, onClick = onNueva)
    }
    val grupos = lista.groupBy { it.budgetGroup }
    (BudgetGroup.entries + null).forEach { grupo ->
        val filas = grupos[grupo] ?: return@forEach
        GrupoVivo(grupo?.title ?: if (ingresos) null else stringResource(R.string.categorias_sin_grupo), filas, { it.id }, "categorias:$ingresos:${grupo?.name}") { cat ->
            FilaCategoria(cat) { onAbre(cat.id) }
        }
    }
}

@Composable
private fun FilaCategoria(categoria: BudgetCategory, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 52.dp).tap(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val t = Stm.tokens
    LeadIcon(iconoCategoria(categoria), t.relleno, t.texto, 36.dp)
    Text(categoria.name, Modifier.weight(1f), style = StmType.cuerpo, color = t.texto)
    StmIcon(Iconos.chevronRight, t.texto2, size = 18.dp)
}

/** Los iconos para elegir, con el nombre que guarda la base de datos (son los símbolos del iPhone) y cómo los lee TalkBack. */
internal val ICONOS_DE_CATEGORIA = listOf(
    "tag" to R.string.icono_etiqueta, "cart" to R.string.icono_carrito, "fork.knife" to R.string.icono_cubiertos, "house" to R.string.icono_casa,
    "bus" to R.string.icono_autobus, "car" to R.string.icono_coche, "airplane" to R.string.icono_avion, "ticket" to R.string.icono_musica,
    "tv" to R.string.icono_television, "dumbbell" to R.string.icono_pesa, "gift" to R.string.icono_regalo, "heart" to R.string.icono_corazon,
    "shield" to R.string.icono_escudo, "bolt" to R.string.icono_rayo, "drop" to R.string.icono_gotas, "cloud" to R.string.icono_nube,
    "briefcase" to R.string.icono_maletin, "umbrella" to R.string.icono_paraguas, "flag" to R.string.icono_bandera, "newspaper" to R.string.icono_periodico,
)

/**
 * [ICONOS_DE_CATEGORIA] con el icono [puesto] en el sitio del que se dibuja igual o, si no hay ninguno, el primero: así
 * guardar sin tocarlo no lo cambia.
 */
internal fun iconosPara(puesto: String?, dibujo: (String) -> Any): List<Pair<String, Int>> {
    if (puesto == null || ICONOS_DE_CATEGORIA.any { it.first == puesto }) return ICONOS_DE_CATEGORIA
    val igual = ICONOS_DE_CATEGORIA.indexOfFirst { dibujo(it.first) == dibujo(puesto) }
    if (igual < 0) return listOf(puesto to R.string.icono_actual) + ICONOS_DE_CATEGORIA
    return ICONOS_DE_CATEGORIA.mapIndexed { i, par -> if (i == igual) puesto to par.second else par }
}

/** 66 Nueva categoría o editar [categoriaId]. El tipo solo se elige al crearla. */
@Composable
fun Pantalla66(nav: Nav, categoriaId: String?, deIngreso: Boolean) {
    val finance = LocalSession.current.finance ?: return
    val action = rememberAction()
    val editando = rememberFila(categoriaId, action.busy) { finance.category(it) }
    var confirmar by remember { mutableStateOf(false) }
    // Identificador de la categoría nueva, uno por formulario y guardado al girar: reintentar el alta con el mismo no crea otra.
    val idNueva = rememberSaveable { UUID.randomUUID().toString() }
    if (categoriaId != null && editando == null) return NoEncontrado(nav)
    val partida = remember { editando ?: BudgetCategory(idNueva, finance.household.id, "", if (deIngreso) CategoryKind.Income else CategoryKind.Expense, BudgetGroup.Needs, "tag") }
    var nombre by rememberSaveable { mutableStateOf(partida.name) }
    var tipo by rememberSaveable { mutableStateOf(partida.kind) }
    var grupo by rememberSaveable { mutableStateOf(partida.budgetGroup) }
    var icono by rememberSaveable { mutableStateOf(partida.icon) }
    recuerdaCambios(nombre, tipo, grupo, icono, accion = action)
    StmScreen(
        topBar = { CabeceraInterna(stringResource(if (editando == null) R.string.categorias_nueva_categoria else R.string.categorias_editar_categoria), nav::back) },
        bottomBar = {
            PieAccion(stringResource(R.string.comun_guardar), accion = action) {
                action.run {
                    val nueva = partida.copy(name = nombre, kind = tipo, budgetGroup = if (tipo == CategoryKind.Expense) grupo else null, icon = icono)
                    nueva.issue(finance.categories)?.let { noVale(it, "nombre") }
                    finance.save(nueva)
                    action.cierra(nav)
                }
            }
        },
        overlay = if (confirmar && editando != null) {
            {
                val usos = finance.recent.count { it.categoryId == editando.id }
                DialogoConfirmar(
                    stringResource(R.string.categorias_borrar, editando.name),
                    if (usos > 0) pluralStringResource(R.plurals.categorias_la_usan, usos, usos) else stringResource(R.string.categorias_los_movimientos_se_quedan),
                    stringResource(R.string.comun_borrar), { confirmar = false }, marcha = action,
                ) {
                    action.run {
                        finance.delete(editando)
                        action.cierra(nav)
                    }
                }
            }
        } else {
            null
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CampoNombre(
                stringResource(R.string.comun_nombre), nombre, { nombre = it }, null, action.falta("nombre", nombre), foco = editando == null,
            )
            if (editando == null) {
                Segmentos(listOf(CategoryKind.Expense.title, CategoryKind.Income.title), if (tipo == CategoryKind.Income) 1 else 0) { tipo = if (it == 1) CategoryKind.Income else CategoryKind.Expense }
            }
            if (tipo == CategoryKind.Expense) {
                Text(stringResource(R.string.categorias_grupo_del_presupuesto), Modifier.semantics { heading() }, style = StmType.detalleFuerte, color = Stm.tokens.texto)
                ChipRow {
                    BudgetGroup.entries.forEach { g -> Chip(g.title, selected = g == grupo, onClick = { grupo = g }) }
                    Chip(stringResource(R.string.categorias_sin_grupo), selected = grupo == null, onClick = { grupo = null })
                }
            }
            Lista(stringResource(R.string.categorias_icono)) {
                FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp).selectableGroup(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp), maxItemsInEachRow = 5) {
                    val iconos = iconosPara(partida.icon) { iconoCategoria(partida.copy(icon = it)) }
                    iconos.forEach { (simbolo, lee) ->
                        CasillaIcono(iconoCategoria(partida.copy(kind = tipo, icon = simbolo)), stringResource(lee), simbolo == icono, Modifier.weight(1f)) { icono = simbolo }
                    }
                    // La última fila, con el ancho de las demás.
                    repeat((5 - iconos.size % 5) % 5) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (editando != null) Boton(stringResource(R.string.categorias_borrar_categoria), { confirmar = true }, Modifier.fillMaxWidth(), TipoBoton.Destructivo, accion = action)
        }
    }
}

@Composable
private fun CasillaIcono(icono: Icono, descripcion: String, elegido: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val t = Stm.tokens
    Box(
        modifier.height(48.dp).clip(StmShapes.interior).background(if (elegido) t.contraste else t.relleno).tapSelect(elegido, Role.RadioButton, onClick).semantics { contentDescription = descripcion },
        contentAlignment = Alignment.Center,
    ) { StmIcon(icono, if (elegido) t.sobreContraste else t.texto, size = 22.dp) }
}
