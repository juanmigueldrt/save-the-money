package com.savethemoney.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Account
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.InvestmentBalance
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.LineaFila
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.duracionDeAviso
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.components.tapSelect
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.FilasVivas
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.movimiento.seVa
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.delay

/** Lo que se acaba de contestar sobre el saldo de una cuenta de inversión: cómo quedó y qué había [antes], para «Deshacer». */
internal class Contestada(val cuenta: Account, val antes: InvestmentBalance?)

/** Lo último que se ha contestado. Se olvida solo al pasar el tiempo del aviso, que no corre mientras [action] guarda. */
@Composable
internal fun rememberContestada(action: Action): MutableState<Contestada?> {
    val estado = remember { mutableStateOf<Contestada?>(null) }
    val duracion = duracionDeAviso(conBoton = true)
    LaunchedEffect(estado.value, action.error, action.busy) {
        if (estado.value != null && !action.busy) {
            delay(duracion)
            // Tras un error, «Deshacer» vuelve a salir: se puede intentar otra vez.
            if (action.error != null) action.error = null else estado.value = null
        }
    }
    return estado
}

/** Guarda la respuesta y deja a mano «Deshacer». [hecho], cuando ya está guardada. */
internal fun Action.contesta(finance: FinanceModel, cuenta: Account, incluye: InvestmentBalance, estado: MutableState<Contestada?>, hecho: suspend () -> Unit = {}) = run {
    estado.value = null
    val guardada = finance.setBalanceIncludes(cuenta, incluye)
    estado.value = Contestada(guardada, cuenta.investmentBalance)
    hecho()
}

/** «Guardado. Lo cambias en la cuenta Bróker.», con «Deshacer». */
@Composable
internal fun AvisoContestada(estado: MutableState<Contestada?>, finance: FinanceModel, action: Action) {
    val hecha = estado.value ?: return
    AvisoAbajo(stringResource(R.string.patrimonio_guardado_lo_cambias, hecha.cuenta.name), stringResource(R.string.comun_deshacer)) {
        action.deshace(finance, hecha, estado)
    }
}

/** Vuelve a lo que había [Contestada.antes]. Si falla, la respuesta sigue en [estado] y se puede repetir. */
internal fun Action.deshace(finance: FinanceModel, hecha: Contestada, estado: MutableState<Contestada?>) = run {
    finance.setBalanceIncludes(hecha.cuenta, hecha.antes)
    estado.value = null
}

/** «¿El saldo de «Bróker» ya incluye tus inversiones?». Mientras no se conteste, solo cuentan las inversiones. */
@Composable
internal fun PreguntaBroker(cuenta: Account, enabled: Boolean, onContesta: (InvestmentBalance) -> Unit) {
    val t = Stm.tokens
    Column(Modifier.fillMaxWidth().clip(StmShapes.tarjeta).background(t.acentoSuave).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StmIcon(Iconos.circleAlert, t.texto, size = 20.dp)
            Text(stringResource(R.string.patrimonio_el_saldo_ya_incluye, cuenta.name), Modifier.weight(1f).semantics { heading() }, style = StmType.cuerpoFuerte, color = t.texto)
        }
        Text(stringResource(R.string.patrimonio_asi_no_las_contamos_dos_veces), style = StmType.detalle, color = t.texto)
        DosBotones(
            Modifier.fillMaxWidth(),
            { m -> Boton(stringResource(R.string.patrimonio_si_todo), { onContesta(InvestmentBalance.Everything) }, m, TipoBoton.Contraste, enabled = enabled) },
            { m -> Boton(stringResource(R.string.patrimonio_no_solo_efectivo), { onContesta(InvestmentBalance.Cash) }, m, TipoBoton.Secundario, enabled = enabled) },
        )
    }
}

/** Por qué el saldo de [cuenta] no suma, o nulo si suma. */
@Composable
internal fun porQueNoSuma(cuenta: Account, finance: FinanceModel): String? = when {
    cuenta.isArchived -> null
    !cuenta.includeInNetWorth -> stringResource(R.string.patrimonio_fuera_no_suma)
    !finance.investments.isLoaded || finance.counts(cuenta) -> null
    cuenta.investmentBalance == null -> stringResource(R.string.patrimonio_sin_contestar_no_suma)
    else -> stringResource(R.string.patrimonio_incluye_no_suma)
}

/** Un grupo con su total al lado del título, que rueda al cambiar. [lista], como en [FilasVivas]. */
@Composable
internal fun <T : Any> GrupoConTotal(titulo: String, total: ImporteEscrito, items: List<T>, id: (T) -> Any, lista: String, fila: @Composable (T) -> Unit) = StmCard(padding = 0.dp) {
    val t = Stm.tokens
    val base = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { heading() }.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)
    if (letraGrande()) {
        Column(base) {
            Text(titulo, style = StmType.cabecera, color = t.texto)
            ImporteSuelto(total, StmType.cuerpoFuerte, t.texto, rueda = true, clave = lista)
        }
    } else {
        Row(base, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(titulo, Modifier.weight(1f), style = StmType.cabecera, color = t.texto)
            ImporteSuelto(total, StmType.cuerpoFuerte, t.texto, rueda = true, clave = lista)
        }
    }
    FilasVivas(items, id, lista = lista, separador = { LineaFila() }, fila = fila)
}

/** Una cuenta, un activo…: dibujo en un círculo, nombre, detalle y su cifra. Con la letra grande, uno debajo de otro. */
@Composable
internal fun FilaConIcono(icono: Icono, nombre: String, detalle: String? = null, onClick: (() -> Unit)? = null, cifra: @Composable () -> Unit) {
    val t = Stm.tokens
    val base = Modifier.fillMaxWidth().heightIn(min = 60.dp).tap(onClick = onClick).semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 8.dp)
    val dibujo = @Composable {
        Box(Modifier.size(44.dp).clip(StmShapes.completo).background(t.relleno), contentAlignment = Alignment.Center) { StmIcon(icono, t.texto, size = 20.dp) }
    }
    val textos = @Composable { m: Modifier ->
        Column(m) {
            Text(nombre, style = StmType.cuerpoFuerte, color = t.texto)
            if (detalle != null) Text(detalle, style = StmType.detalle, color = t.texto2)
        }
    }
    if (letraGrande()) {
        Column(base, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            dibujo()
            textos(Modifier)
            cifra()
        }
    } else {
        Row(base, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            dibujo()
            textos(Modifier.weight(1f))
            cifra()
        }
    }
}

/** La cifra de una fila; [apagada] si no suma. */
@Composable
internal fun CifraFila(escrito: ImporteEscrito, apagada: Boolean = false) =
    ImporteSuelto(escrito, StmType.cuerpoFuerte, if (apagada) Stm.tokens.texto2 else Stm.tokens.texto)

/** Los periodos de un gráfico: segmentos o, con la letra grande, uno debajo de otro para que no se corten. */
@Composable
internal fun Periodos(opciones: List<String>, elegido: Int, onSelect: (Int) -> Unit) {
    if (!letraGrande()) return Segmented(opciones, elegido, onSelect)
    val t = Stm.tokens
    val vibra = recuerdaVibracion()
    Column(Modifier.fillMaxWidth().clip(StmShapes.interior).background(t.rellenoFuerte).padding(4.dp).selectableGroup()) {
        opciones.forEachIndexed { i, texto ->
            val puesto = i == elegido
            Box(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(StmShapes.interior).background(if (puesto) t.superficie else t.rellenoFuerte)
                    .tapSelect(puesto, Role.RadioButton) {
                        if (!puesto) vibra(Vibra.Seleccion)
                        onSelect(i)
                    }.padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) { Text(texto, style = if (puesto) StmType.detalleFuerte else StmType.detalle, color = t.texto) }
        }
    }
}

/** Una subida o bajada y, detrás, [texto] («en 6 meses»); con la letra grande, debajo. */
@Composable
internal fun Cambio(minor: Long, texto: String) {
    val resto = @Composable { Text(texto, Modifier.seFunde(texto), style = StmType.detalle, color = Stm.tokens.texto2) }
    val base = Modifier.semantics(mergeDescendants = true) {}
    if (letraGrande()) {
        Column(base) {
            Importe(minor, style = StmType.detalleFuerte, rueda = true)
            resto()
        }
    } else {
        Row(base, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Importe(minor, style = StmType.detalleFuerte, rueda = true)
            resto()
        }
    }
}

/** Lo que lee TalkBack de un gráfico: de qué cifra a qué cifra va. */
@Composable
internal fun deCifraACifra(primera: String, ultima: String) = stringResource(R.string.patrimonio_grafico_de_a, primera, ultima)

/** Un texto corto en gris dentro de una tarjeta. */
@Composable
internal fun Etiqueta(texto: String) = Text(texto, style = StmType.detalle, color = Stm.tokens.texto2)

/** La fila [id] mientras exista, siempre lo último. Al borrarla sigue siendo la última que se vio hasta que [ocupado] acaba (como [rememberMovimiento]). */
@Composable
internal fun <T : Any> rememberMientras(id: String, ocupado: Boolean, find: (String) -> T?): T? {
    val ultima = remember(id) { mutableListOf<T>() }
    val actual = find(id)
    if (actual != null || !(ocupado || seVa())) {
        ultima.clear()
        if (actual != null) ultima += actual
    }
    return ultima.firstOrNull()
}

/** Como [rememberRow], pero no se pierde mientras [ocupado]: al borrarla desde su formulario, la fila deja de estar antes de que se cierre. */
@Composable
internal fun <T : Any> rememberFila(id: String?, ocupado: Boolean, find: (String) -> T?): T? {
    val fila = rememberRow(id, find)
    val ultima = remember(id) { mutableListOf<T>() }
    if (fila != null || !(ocupado || seVa())) {
        ultima.clear()
        if (fila != null) ultima += fila
    }
    return ultima.firstOrNull()
}
