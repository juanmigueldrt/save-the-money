package com.savethemoney.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.MovementText
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.AvisoDeCampo
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.CifraQueRueda
import com.savethemoney.android.ui.movimiento.FilasVivas
import com.savethemoney.android.ui.movimiento.LocalCierraCapa
import com.savethemoney.android.ui.movimiento.SeAbre
import com.savethemoney.android.ui.movimiento.TicQueSeDibuja
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.asoma
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.panel.LETRA_GRANDE
import com.savethemoney.android.ui.panel.anuncia
import com.savethemoney.android.ui.panel.esqueletoVisible
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** «Grupo»: filas en una tarjeta, separadas por líneas. Las filas nulas no salen. */
@Composable
fun Grupo(titulo: String?, vararg filas: (@Composable () -> Unit)?) = Column(
    Modifier.fillMaxWidth().clip(StmShapes.tarjeta).background(Stm.tokens.superficie).padding(vertical = 4.dp),
) {
    if (titulo != null) {
        Text(titulo, Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp).semantics { heading() }, style = StmType.cabecera, color = Stm.tokens.texto)
    }
    Filas(16.dp, *filas)
}

/** Un [Grupo] con las filas de una lista, que se abren, se cierran y cambian de puesto en su sitio ([FilasVivas]). */
@Composable
fun <T : Any> GrupoVivo(titulo: String?, items: List<T>, id: (T) -> Any, lista: String, fila: @Composable (T) -> Unit) =
    Grupo(titulo, { FilasVivas(items, id, lista = lista, separador = { LineaFila() }, fila = fila) })

/** Las filas de un [Grupo], también sin tarjeta (en una hoja). La que deja de ser nula abre su hueco, y la que pasa a serlo lo cierra. */
@Composable
fun Filas(lado: Dp, vararg filas: (@Composable () -> Unit)?) {
    val primera = filas.indexOfFirst { it != null }
    filas.forEachIndexed { i, fila ->
        // Cada una conserva lo suyo (foco, texto) aunque aparezca otra encima.
        key(i) {
            SeAbre<@Composable () -> Unit>(fila) {
                Column {
                    if (i != primera) LineaFila(lado)
                    it()
                }
            }
        }
    }
}

@Composable
fun LineaFila(lado: Dp = 16.dp) = Box(Modifier.fillMaxWidth().padding(horizontal = lado).height(1.dp).background(Stm.tokens.borde))

/** El nombre y lo elegido, a los lados o, si no cabe o con la letra grande, uno debajo del otro ([AlLadoODebajo]). */
@Composable
private fun RowScope.NombreYValor(nombre: String, detalle: String?, valor: (@Composable () -> Unit)?) {
    val rotulo = @Composable { m: Modifier ->
        Column(m) {
            Text(nombre, style = StmType.cuerpo, color = Stm.tokens.texto)
            if (detalle != null) Text(detalle, style = StmType.detalle, color = Stm.tokens.texto2)
        }
    }
    if (valor == null) rotulo(Modifier.weight(1f)) else AlLadoODebajo(Modifier.weight(1f), nombre = { rotulo(Modifier) }, valor = valor)
}

/** Lo elegido, a la derecha; con la letra grande va debajo del nombre y empieza con él. */
@Composable
private fun ValorFila(valor: String) = Text(
    valor, Modifier.seFunde(valor), style = StmType.cuerpoFuerte, color = Stm.tokens.texto,
    textAlign = if (LocalDensity.current.fontScale > LETRA_GRANDE) TextAlign.Start else TextAlign.End,
)

/** Fila que abre algo: un selector o una pantalla. [valor] es lo elegido; [cifra], si es un importe. Con [error], lo que falta sale debajo. */
@Composable
fun FilaElegir(
    nombre: String,
    valor: String? = null,
    detalle: String? = null,
    icono: Icono? = null,
    lado: Dp = 16.dp,
    cifra: (@Composable () -> Unit)? = null,
    error: String? = null,
    leido: String? = null,
    onClick: () -> Unit,
) = Column(Modifier.traeSiFalta(error != null)) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).semantics {
            campoMal(error)
            // [leido]: lo que lee el lector en vez del nombre y el detalle (importes con «dólares» en vez de «$»).
            if (leido != null) contentDescription = leido
        }.tap(onClick = onClick).padding(horizontal = lado, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icono != null) StmIcon(icono, Stm.tokens.texto, size = 20.dp)
        val texto: (@Composable () -> Unit)? = if (valor == null) null else ({ ValorFila(valor) })
        NombreYValor(nombre, detalle, cifra ?: texto)
        StmIcon(Iconos.chevronRight, Stm.tokens.texto2, size = 18.dp)
    }
    LoQueFalta(error, Modifier.padding(start = lado, end = lado, bottom = 8.dp))
}

/** Fila con interruptor: se pulsa entera. Sin [onChange] está apagada. */
@Composable
fun FilaCambia(nombre: String, activo: Boolean, detalle: String? = null, lado: Dp = 16.dp, onChange: ((Boolean) -> Unit)?) {
    val vibra = recuerdaVibracion()
    Row(
        Modifier.alpha(if (onChange != null) 1f else 0.4f).fillMaxWidth().heightIn(min = 56.dp)
            .tapToggle(activo, Role.Switch, onChange?.let { cambia ->
                {
                    vibra(Vibra.Leve)
                    cambia(it)
                }
            }).padding(horizontal = lado, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        NombreYValor(nombre, detalle, null)
        StmSwitch(activo)
    }
}

/** Fila que solo enseña un dato. */
@Composable
fun FilaDato(nombre: String, detalle: String? = null, lado: Dp = 16.dp, valor: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 44.dp).semantics(mergeDescendants = true) {}.padding(horizontal = lado, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
) { NombreYValor(nombre, detalle, valor) }

@Composable
fun FilaDato(nombre: String, valor: String, detalle: String? = null) = FilaDato(nombre, detalle) { ValorFila(valor) }

/** Una fila con un importe suelto. */
@Composable
fun FilaDato(nombre: String, valor: ImporteEscrito, detalle: String? = null) =
    FilaDato(nombre, detalle) { ImporteSuelto(valor, StmType.cuerpoFuerte, Stm.tokens.texto) }

/** Como [FilaDato], con una cifra que rueda al cambiar. [clave], como en [CifraQueRueda]. */
@Composable
fun FilaCifra(nombre: String, valor: ImporteEscrito, detalle: String? = null, clave: String? = null, cifra: Modifier = Modifier) =
    FilaDato(nombre, detalle) { ImporteSuelto(valor, StmType.cuerpoFuerte, Stm.tokens.texto, cifra, rueda = true, clave = clave) }

/** Como [FilaCifra], con una cifra que no es dinero (participaciones, precio con más decimales): Outfit con el peso del estilo. */
@Composable
fun FilaCifra(nombre: String, valor: String, detalle: String? = null, clave: String? = null, cifra: Modifier = Modifier) =
    FilaDato(nombre, detalle) { CifraQueRueda(valor, StmType.cuerpoFuerte.numeros, Stm.tokens.texto, cifra, clave = clave) }

/** Fila con − y +, que siguen solos si se mantienen. El número rueda. Sin [onMenos] o sin [onMas], ese botón se apaga: se ha llegado al tope. */
@Composable
fun FilaPaso(nombre: String, valor: String, detalle: String? = null, onMenos: (() -> Unit)?, onMas: (() -> Unit)?) = FilaDato(nombre, detalle) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        BotonPaso(Iconos.minus, "${stringResource(R.string.planes_menos)}, $nombre", onPaso = onMenos)
        CifraQueRueda(valor, StmType.cuerpoFuerte.numeros.copy(textAlign = TextAlign.Center), Stm.tokens.texto, Modifier.widthIn(min = 48.dp).anuncia(valor), rapida = true)
        BotonPaso(Iconos.plus, "${stringResource(R.string.planes_mas)}, $nombre", onPaso = onMas)
    }
}

/**
 * Fila en la que se escribe. [ejemplo] sale mientras está vacía; las [sugerencias], debajo mientras se escribe en ella. Con [error],
 * lo que falta abre su hueco debajo.
 */
@Composable
fun FilaEscribir(
    nombre: String,
    valor: String,
    onValueChange: (String) -> Unit,
    ejemplo: String,
    detalle: String? = null,
    lineas: Int = 1,
    sugerencias: List<String> = emptyList(),
    onSugerencia: (String) -> Unit = onValueChange,
    error: String? = null,
    /** Se ve y se guarda en mayúsculas, como el concepto de un movimiento. */
    mayusculas: Boolean = false,
) {
    val t = Stm.tokens
    val grande = LocalDensity.current.fontScale > LETRA_GRANDE
    var enfocado by remember { mutableStateOf(false) }
    val escrito = recuerdaCampo(valor, if (mayusculas) MovementText::display else ({ it }))
    val pide = remember { FocusRequester() }
    val lado = if (grande) TextAlign.Start else TextAlign.End
    val escribe = @Composable { m: Modifier ->
        Box(m, contentAlignment = if (grande) Alignment.CenterStart else Alignment.CenterEnd) {
            if (valor.isEmpty()) Text(ejemplo, Modifier.clearAndSetSemantics {}, style = StmType.cuerpo, color = t.texto2, textAlign = lado)
            BasicTextField(
                escrito.campo, { escrito.escribe(it)?.let(onValueChange) },
                Modifier.fillMaxWidth().focusRequester(pide).onFocusChanged { enfocado = it.isFocused }
                    .semantics {
                        contentDescription = if (detalle == null) nombre else "$nombre. $detalle"
                        campoMal(error)
                    },
                singleLine = lineas == 1, maxLines = lineas, textStyle = StmType.cuerpoFuerte.copy(color = t.texto, textAlign = lado), cursorBrush = SolidColor(t.texto),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = if (lineas == 1) ImeAction.Done else ImeAction.Default),
                visualTransformation = if (mayusculas) EnMayusculas else VisualTransformation.None,
            )
        }
    }
    val rotulo = @Composable { m: Modifier ->
        Column(m.clearAndSetSemantics {}) {
            Text(nombre, style = StmType.cuerpo, color = t.texto)
            if (detalle != null) Text(detalle, style = StmType.detalle, color = t.texto2)
        }
    }
    Column(
        // Tocar el nombre también lleva al campo. TalkBack ya llega a él directamente.
        Modifier.fillMaxWidth().traeSiFalta(error != null, pide).pointerInput(Unit) { detectTapGestures { pide.requestFocus() } }.padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (grande) {
            Column(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                rotulo(Modifier)
                escribe(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                rotulo(Modifier.widthIn(max = 180.dp))
                escribe(Modifier.weight(1f))
            }
        }
        LoQueFalta(error)
        if (enfocado && sugerencias.isNotEmpty()) {
            ChipRow(Modifier.fillMaxWidth().padding(bottom = 6.dp)) { sugerencias.forEach { s -> Chip(s, onClick = { onSugerencia(s) }) } }
        }
    }
}

/** Texto gris de ayuda, con su dibujo si hace falta. */
@Composable
fun Ayuda(texto: String, icono: Icono? = null) = Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(8.dp)) {
    if (icono != null) StmIcon(icono, Stm.tokens.texto2, size = 18.dp)
    Text(texto, Modifier.weight(1f), style = StmType.detalle, color = Stm.tokens.texto2)
}

/** Lo que conviene mirar antes de seguir. Con [error], en rojo. TalkBack lo lee al salir. */
@Composable
fun Alerta(titulo: String, detalle: String? = null, error: Boolean = false, icono: Icono? = null) {
    val t = Stm.tokens
    val color = if (error) t.error else t.texto
    Row(
        Modifier.fillMaxWidth().clip(StmShapes.interior).background(if (error) t.errorSuave else t.acentoSuave)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 16.dp, vertical = 12.dp),
        Arrangement.spacedBy(10.dp),
    ) {
        StmIcon(icono ?: if (error) Iconos.circleAlert else Iconos.triangleAlert, color, size = 20.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(titulo, style = StmType.cuerpoFuerte, color = color)
            if (detalle != null) Text(detalle, style = StmType.detalle, color = t.texto)
        }
    }
}

/** El [aviso] de un campo, debajo de él, con su botón. No se lee solo: lo hace el campo al dejar de escribir. */
@Composable
internal fun AvisoDelCampo(aviso: AvisoDeCampo, onAccion: () -> Unit) {
    val t = Stm.tokens
    Row(
        Modifier.padding(top = 6.dp).fillMaxWidth().clip(StmShapes.interior).background(t.acentoSuave).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        Arrangement.spacedBy(10.dp),
    ) {
        StmIcon(Iconos.triangleAlert, t.texto, size = 20.dp)
        Column(Modifier.weight(1f)) {
            Column(Modifier.clearAndSetSemantics { contentDescription = aviso.leido }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(aviso.titulo, style = StmType.cuerpoFuerte, color = t.texto)
                Text(aviso.detalle, style = StmType.detalle, color = t.texto)
            }
            Box(Modifier.heightIn(min = Dimens.zonaTactil).tap(onClick = onAccion), contentAlignment = Alignment.CenterStart) {
                Text(aviso.accion, style = StmType.cuerpoFuerte, color = t.texto, textDecoration = TextDecoration.Underline)
            }
        }
    }
}

/** Lo que le falta a un campo: abre su hueco debajo, en rojo. TalkBack lo lee al salir. */
@Composable
internal fun LoQueFalta(error: String?, modifier: Modifier = Modifier) = SeAbre(error, modifier) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(6.dp)) {
        StmIcon(Iconos.circleAlert, Stm.tokens.error, size = 18.dp)
        Text(it, Modifier.weight(1f), style = StmType.detalle, color = Stm.tokens.error)
    }
}

/** El fallo de [accion], que abre su hueco. El que es de un campo sale en el campo. */
@Composable
fun FalloDe(accion: Action, modifier: Modifier = Modifier) = SeAbre(accion.fallo, modifier) { Alerta(it, error = true) }

/**
 * La acción fija de abajo en un formulario. Sube con el teclado. Con [accion], dice cómo va y, si falla, el error sale encima; ver
 * [Boton].
 */
@Composable
fun PieAccion(
    texto: String,
    enabled: Boolean = true,
    tipo: TipoBoton = TipoBoton.Primario,
    accion: Action? = null,
    cargando: String = stringResource(R.string.comun_guardando),
    hecho: String = stringResource(R.string.comun_guardado),
    onClick: () -> Unit,
) = Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp)) {
    if (accion != null) SeAbre(accion.fallo) { Box(Modifier.padding(bottom = 12.dp)) { Alerta(it, error = true) } }
    Boton(texto, onClick, Modifier.fillMaxWidth(), tipo, enabled = enabled, accion = accion, cargando = cargando, hecho = hecho, conTecla = true)
}

/** Una opción de [HojaElegir]. */
class Eleccion(val texto: String, val elegida: Boolean, val onPick: () -> Unit)

/** Hoja para elegir una opción, con la puesta marcada. Al elegir, el ✓ pasa a la nueva y la hoja se cierra sola. */
@Composable
fun BoxScope.HojaElegir(titulo: String, opciones: List<Eleccion>, onDismiss: () -> Unit) = Hoja(titulo, onDismiss) {
    val cierra = LocalCierraCapa.current ?: onDismiss
    val vibra = recuerdaVibracion()
    val scope = rememberCoroutineScope()
    val puesta = opciones.indexOfFirst { it.elegida }
    var tocada by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.selectableGroup()) {
        opciones.forEachIndexed { i, o ->
            val elegida = i == (tocada ?: puesta)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).tapSelect(elegida, Role.RadioButton) {
                    if (tocada != null) return@tapSelect
                    if (!elegida) vibra(Vibra.Seleccion)
                    tocada = i
                    scope.launch {
                        // Lo justo para ver el ✓.
                        if (i != puesta) delay(VER_TIC_MS)
                        o.onPick()
                        cierra()
                    }
                }.padding(vertical = 6.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Text(o.texto, Modifier.weight(1f), style = if (elegida) StmType.cuerpoFuerte else StmType.cuerpo, color = Stm.tokens.texto)
                TicQueSeDibuja(elegida, Stm.tokens.texto, size = 20.dp)
            }
        }
    }
}

private const val VER_TIC_MS = 160L

/**
 * Qué parte de [ancho] se lleva cada botón, según lo que necesita su palabra más larga: la mitad cada uno y, si a uno no le basta, en
 * proporción. Nulo si ni así caben, y van uno debajo del otro.
 */
internal fun repartoDeBotones(no: Float, si: Float, ancho: Float): Pair<Float, Float>? = when {
    maxOf(no, si) <= ancho / 2 -> 1f to 1f
    no + si <= ancho -> no to si
    else -> null
}

/**
 * Pregunta antes de algo que no se deshace. Con la letra grande, un botón debajo del otro. Con [marcha], la acción que lanza
 * [onConfirm], la pregunta sigue abierta mientras tanto: dice [haciendo] y [hecho] y, si falla, el motivo, con «Reintentar».
 */
@Composable
fun BoxScope.DialogoConfirmar(titulo: String, texto: String, accion: String, onDismiss: () -> Unit, tipo: TipoBoton = TipoBoton.Destructivo, marcha: Action? = null, haciendo: String = stringResource(R.string.comun_borrando), hecho: String = stringResource(R.string.comun_borrado), cancelar: String = stringResource(R.string.comun_cancelar), apilados: Boolean = false, onConfirm: () -> Unit) = StmDialog(
    titulo, texto, onDismiss = onDismiss,
    actions = {
        val cierra = LocalCierraCapa.current ?: onDismiss
        val reparto = if (apilados || LocalDensity.current.fontScale > LETRA_GRANDE) {
            null
        } else {
            val medidor = rememberTextMeasurer()
            val densidad = LocalDensity.current
            // La palabra más larga, con el relleno del botón. El giro y el ✓ van delante del texto.
            fun necesita(texto: String, dibujo: Boolean = false) = with(densidad) {
                texto.split(' ').maxOf { medidor.measure(it, StmType.cuerpoFuerte).size.width }.toDp().value + 42 + if (dibujo) 28 else 0
            }
            val delSi = listOfNotNull(necesita(accion), marcha?.let { necesita(haciendo, true) }, marcha?.let { necesita(hecho, true) }).max()
            repartoDeBotones(necesita(cancelar), delSi, (ANCHO_DIALOGO - 2 * RELLENO_DIALOGO - 8).toFloat())
        }
        val si = @Composable { m: Modifier ->
            Boton(if (marcha?.error == null) accion else stringResource(R.string.comun_reintentar), onConfirm, m, tipo, accion = marcha, cargando = haciendo, hecho = hecho)
        }
        val no = @Composable { m: Modifier -> Boton(cancelar, cierra, m, TipoBoton.Secundario, enabled = marcha?.busy != true) }
        if (reparto == null) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                no(Modifier.fillMaxWidth())
                si(Modifier.fillMaxWidth())
            }
        } else {
            no(Modifier.weight(reparto.first))
            si(Modifier.weight(reparto.second))
        }
    },
) {
    if (marcha != null) {
        // Un error de antes no es de esta pregunta, ni el suyo de lo que viene después.
        DisposableEffect(marcha) {
            if (!marcha.busy) marcha.error = null
            onDispose { if (!marcha.busy) marcha.error = null }
        }
        FalloDe(marcha, Modifier.padding(top = 12.dp))
    }
}

/** Vacío, sin resultados, con error o terminado: un dibujo, una frase y una acción, sin tarjeta. */
@Composable
fun EstadoPantalla(
    icono: Icono,
    frase: String,
    detalle: String,
    accion: String,
    iconoAccion: Icono? = null,
    error: Boolean = false,
    /** Lo que va entre el texto y el botón (un aviso, por ejemplo). */
    antesDeLaAccion: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) = Column(
    Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 72.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
) {
    Box(Modifier.size(112.dp).clip(StmShapes.completo).background(Stm.tokens.superficie), contentAlignment = Alignment.Center) { IconoGrande(icono, 72.dp) }
    Text(frase, Modifier.padding(top = 8.dp).semantics { heading() }, style = StmType.encabezado, color = Stm.tokens.texto, textAlign = TextAlign.Center)
    Text(detalle, Modifier.padding(bottom = 8.dp), style = StmType.cuerpo, color = Stm.tokens.texto2, textAlign = TextAlign.Center)
    antesDeLaAccion?.let { Box(Modifier.padding(bottom = 8.dp)) { it() } }
    Boton(accion, onClick, tipo = if (error) TipoBoton.Contraste else TipoBoton.Primario, icono = iconoAccion)
}

/** Cargando una lista: la forma de sus filas, quieta. */
@Composable
fun CargandoLista() {
    if (!esqueletoVisible()) return
    val lee = stringResource(R.string.comun_cargando)
    val barra = Stm.tokens.rellenoFuerte
    Column(
        Modifier.asoma().fillMaxWidth().clip(StmShapes.tarjeta).background(Stm.tokens.superficie).semantics { contentDescription = lee }.padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        repeat(5) {
            Row(Modifier.fillMaxWidth().height(60.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(StmShapes.completo).background(barra))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(120.dp, 14.dp).clip(StmShapes.grafico).background(barra))
                    Box(Modifier.size(80.dp, 12.dp).clip(StmShapes.grafico).background(barra))
                }
                Box(Modifier.size(64.dp, 16.dp).clip(StmShapes.grafico).background(barra))
            }
        }
    }
}
