package com.savethemoney.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.AiFailure
import com.savethemoney.android.data.Comprobacion
import com.savethemoney.android.data.FalloIa
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.IaModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.DosBotones
import com.savethemoney.android.ui.components.FilaCambia
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.launch

/** Páginas de la consola de Anthropic. Redirigen a la página actual si cambia. */
internal object ConsolaAnthropic {
    const val CLAVES = "https://platform.claude.com/settings/keys"
    const val SALDO = "https://platform.claude.com/settings/billing"
    const val GASTO = "https://platform.claude.com/usage"
    const val LIMITES = "https://platform.claude.com/settings/limits"
}

/**
 * 68 Tu clave de Anthropic (ORC-518): ponerla, comprobarla, cambiarla y quitarla. Mientras está abierta no se pueden
 * hacer capturas. La clave sale con puntos; el ojo la enseña solo mientras se escribe, y guardada ya no se puede ver.
 */
@Composable
fun Pantalla68(nav: Nav) {
    val ia = LocalSession.current.ia
    DisposableEffect(ia) {
        ia.conClaveEnPantalla = true
        onDispose { ia.conClaveEnPantalla = false }
    }
    val scope = rememberCoroutineScope()
    val foco = LocalFocusManager.current
    // Lo escrito no se guarda al girar ni en el estado de la actividad: no sale del campo.
    var escrita by remember { mutableStateOf("") }
    var cambiando by rememberSaveable { mutableStateOf(false) }
    var comprobando by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var quitar by remember { mutableStateOf(false) }
    var trabajo by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val noValida = stringResource(R.string.ia_clave_no_valida)
    val sinRed = stringResource(R.string.ia_no_he_podido_comprobarla)
    val ocupado = stringResource(R.string.ia_ocupado_al_comprobar)
    val sinKeystore = stringResource(R.string.ia_no_se_puede_guardar)

    val escribiendo = !ia.guardada || cambiando
    val volverAImportar = nav.stack.getOrNull(nav.stack.size - 2) is Route.ImportarCsv

    fun comprobar() {
        if (comprobando || escrita.isBlank()) return
        foco.clearFocus()
        error = null
        comprobando = true
        trabajo = scope.launch {
            try {
                val (resultado, fallo) = ia.comprueba(escrita)
                when {
                    resultado == Comprobacion.Mala -> error = noValida
                    resultado != null -> {
                        escrita = ""
                        cambiando = false
                        if (volverAImportar && resultado == Comprobacion.Buena) nav.back()
                    }
                    fallo == FalloIa.SinConexion -> error = sinRed
                    (fallo as? FalloIa.DeLaApi)?.fallo == AiFailure.Rejected -> error = sinKeystore
                    else -> error = ocupado
                }
            } finally {
                comprobando = false
            }
        }
    }
    fun cancelar() {
        trabajo?.cancel()
        comprobando = false
    }

    BackHandler(enabled = cambiando && ia.guardada) {
        cancelar()
        cambiando = false
        escrita = ""
        error = null
    }

    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.ia_tu_clave), nav::back) },
        destino = if (escribiendo || ia.aviso == Comprobacion.SinSaldo) null else Destino(Tab.Mas, nav),
        bottomBar = when {
            escribiendo -> {
                {
                    PieAccion(
                        if (comprobando) stringResource(R.string.ia_comprobando) else stringResource(R.string.ia_comprobar_y_guardar),
                        enabled = escrita.isNotBlank() && !comprobando, onClick = ::comprobar,
                    )
                }
            }
            ia.aviso == Comprobacion.SinSaldo -> {
                { PieAccion(stringResource(R.string.ia_volver_a_comprobar), tipo = TipoBoton.Contraste) { scope.launch { ia.vuelveAComprobar() } } }
            }
            else -> null
        },
        overlay = if (!quitar) null else ({
            DialogoConfirmar(
                stringResource(R.string.ia_quitar_pregunta), stringResource(R.string.ia_quitar_texto), stringResource(R.string.ia_quitar),
                onDismiss = { quitar = false },
            ) {
                ia.borra()
                quitar = false
            }
        }),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (escribiendo) {
                Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(48.dp).clip(StmShapes.completo).background(Stm.tokens.lima), contentAlignment = Alignment.Center) {
                        StmIcon(Iconos.key, Stm.tokens.sobreLima, size = 24.dp)
                    }
                    Text(stringResource(R.string.ia_funciona_con_tu_cuenta), style = StmType.cuerpo, color = Stm.tokens.texto)
                    CampoClave(escrita, { escrita = it; error = null }, error, !comprobando, ::comprobar)
                    if (comprobando) {
                        Boton(stringResource(R.string.comun_cancelar), ::cancelar, Modifier.fillMaxWidth(), TipoBoton.Secundario)
                    } else {
                        BotonPegar(if (error == noValida) stringResource(R.string.ia_pegar_otra) else stringResource(R.string.ia_pegar)) {
                            escrita = it
                            error = null
                            foco.clearFocus()
                        }
                    }
                    EnlaceFuera(stringResource(R.string.ia_crear_clave), ConsolaAnthropic.CLAVES)
                }
            } else {
                AvisoCuenta(ia)
                ClaveGuardada(ia, { cambiando = true }, { quitar = true })
                Grupo(
                    stringResource(R.string.ia_que_puede_ver),
                    { FilaCambia(stringResource(R.string.ia_las_filas_que_importas), ia.permiso, stringResource(R.string.ia_las_filas_detalle)) { ia.cambiaPermiso(it) } },
                )
                Grupo(
                    stringResource(R.string.ia_en_tu_cuenta),
                    { FilaFuera(stringResource(R.string.ia_ver_gastado), ConsolaAnthropic.GASTO) },
                    { FilaFuera(stringResource(R.string.ia_poner_limite), ConsolaAnthropic.LIMITES) },
                )
            }
            // Si no se ha podido guardar cifrada, la ayuda no sería cierta.
            if (error != sinKeystore) Ayuda(stringResource(R.string.ia_se_guarda_cifrada), Iconos.lock)
        }
    }
}

/** Sin saldo, en el tope o con una clave que ya no vale: lo último que ha dicho Anthropic. */
@Composable
private fun AvisoCuenta(ia: IaModel) {
    when {
        ia.yaNoVale -> AvisoIa(Iconos.circleAlert, stringResource(R.string.ia_ya_no_vale), stringResource(R.string.ia_ya_no_vale_detalle), error = true)
        ia.aviso == Comprobacion.SinSaldo -> AvisoIa(Iconos.triangleAlert, stringResource(R.string.ia_sin_saldo), stringResource(R.string.ia_sin_saldo_clave)) {
            EnlaceFuera(stringResource(R.string.ia_anadir_saldo), ConsolaAnthropic.SALDO)
        }
        ia.aviso == Comprobacion.Tope -> AvisoIa(Iconos.triangleAlert, stringResource(R.string.ia_tope), stringResource(R.string.ia_tope_detalle)) {
            EnlaceFuera(stringResource(R.string.ia_ver_mi_tope), ConsolaAnthropic.LIMITES)
        }
    }
}

/** «Clave guardada», cómo termina y cuándo se comprobó, con «Cambiar» y «Quitar». */
@Composable
private fun ClaveGuardada(ia: IaModel, onCambiar: () -> Unit, onQuitar: () -> Unit) = StmCard {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(StmShapes.completo).background(Stm.tokens.lima), contentAlignment = Alignment.Center) {
            StmIcon(Iconos.check, Stm.tokens.sobreLima, size = 20.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.ia_clave_guardada), style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
            val final = ia.final.orEmpty()
            val dia = ia.comprobada
            Text(
                if (dia == null || dia == java.time.LocalDate.now()) stringResource(R.string.ia_termina_en_hoy, final) else stringResource(R.string.ia_termina_en_dia, final, Fechas.corto(dia)),
                style = StmType.detalle, color = Stm.tokens.texto2,
            )
        }
    }
    DosBotones(
        Modifier.fillMaxWidth().padding(top = 12.dp),
        { Boton(stringResource(R.string.ia_cambiar), onCambiar, it, TipoBoton.Secundario) },
        { Boton(stringResource(R.string.ia_quitar), onQuitar, it, TipoBoton.Destructivo) },
    )
}

/**
 * El campo de la clave: teclado de contraseña, sin sugerencias ni autocorrección, que no aprende lo escrito. Sale con
 * puntos y el ojo la enseña. Lo escrito no se puede copiar ni cortar, solo pegar.
 */
@Composable
private fun CampoClave(valor: String, onCambia: (String) -> Unit, error: String?, enabled: Boolean, onHecho: () -> Unit) {
    val t = Stm.tokens
    var ver by remember { mutableStateOf(false) }
    var enfocado by remember { mutableStateOf(false) }
    val nombre = stringResource(R.string.ia_clave)
    val sistema = LocalTextToolbar.current
    val soloPegar = remember(sistema) { SoloPegar(sistema) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(nombre, style = StmType.detalleFuerte, color = if (enabled) t.texto else t.texto2)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(StmShapes.interior).background(t.superficie)
                .border(if (enfocado || error != null) 2.dp else 1.dp, if (error != null) t.error else if (enfocado) t.foco else t.bordeControl, StmShapes.interior)
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                if (valor.isEmpty()) Text(stringResource(R.string.ia_pega_aqui), style = StmType.cuerpo, color = t.texto2)
                CompositionLocalProvider(LocalTextToolbar provides soloPegar) {
                    BasicTextField(
                        valor, { onCambia(it.filterNot { c -> c == '\n' }) },
                        Modifier.fillMaxWidth().onFocusChanged { enfocado = it.isFocused }.semantics {
                            contentDescription = nombre
                            if (error != null) error(error)
                        },
                        enabled = enabled, singleLine = true, textStyle = StmType.cuerpo.copy(color = t.texto), cursorBrush = SolidColor(t.texto),
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onHecho() }),
                        visualTransformation = if (ver) VisualTransformation.None else PasswordVisualTransformation(),
                    )
                }
            }
            if (valor.isNotEmpty()) {
                BotonIcono(
                    if (ver) Iconos.eyeOff else Iconos.eye, stringResource(if (ver) R.string.ia_ocultar_clave else R.string.ia_ver_clave), { ver = !ver },
                    tipo = TipoBoton.Texto,
                )
            } else if (error != null) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { StmIcon(Iconos.circleAlert, t.error, size = 20.dp) }
            }
        }
        if (error != null) {
            Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = StmType.detalle, color = t.error)
        }
    }
}

/** Menú de texto sin «Copiar» ni «Cortar»: la clave escrita solo se puede pegar. */
private class SoloPegar(private val sistema: TextToolbar) : TextToolbar by sistema {
    override fun showMenu(rect: Rect, onCopyRequested: (() -> Unit)?, onPasteRequested: (() -> Unit)?, onCutRequested: (() -> Unit)?, onSelectAllRequested: (() -> Unit)?) =
        sistema.showMenu(rect, null, onPasteRequested, null, onSelectAllRequested)

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
        onAutofillRequested: (() -> Unit)?,
    ) = sistema.showMenu(rect, null, onPasteRequested, null, onSelectAllRequested, onAutofillRequested)
}

/** «Pegar»: lo copiado, sin espacios delante ni detrás. No se comprueba solo. */
@Composable
private fun BotonPegar(texto: String, onPega: (String) -> Unit) {
    @Suppress("DEPRECATION")
    val portapapeles = LocalClipboardManager.current
    Boton(texto, { portapapeles.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let(onPega) }, Modifier.fillMaxWidth(), TipoBoton.Secundario, icono = Iconos.copy)
}

/** Un aviso de la cuenta de Anthropic con su enlace o botón debajo. */
@Composable
internal fun AvisoIa(icono: Icono, titulo: String, detalle: String, error: Boolean = false, gris: Boolean = false, acciones: (@Composable () -> Unit)? = null) {
    val t = Stm.tokens
    val color = if (error) t.error else t.texto
    Row(
        Modifier.fillMaxWidth().clip(StmShapes.interior).background(if (error) t.errorSuave else if (gris) t.relleno else t.acentoSuave)
            .semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 16.dp, vertical = 12.dp),
        Arrangement.spacedBy(10.dp),
    ) {
        StmIcon(icono, color, size = 20.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Text(titulo, style = StmType.cuerpoFuerte, color = color)
                Text(detalle, style = StmType.detalle, color = t.texto)
            }
            acciones?.invoke()
        }
    }
}

/** Texto subrayado con la flecha: abre la página en el navegador. */
@Composable
internal fun EnlaceFuera(texto: String, url: String) {
    val uri = LocalUriHandler.current
    val fuera = stringResource(R.string.ia_se_abre_en_el_navegador)
    Boton(texto, { runCatching { uri.openUri(url) } }, Modifier.semantics { contentDescription = "$texto. $fuera" }, TipoBoton.Texto, icono = Iconos.arrowUpRight)
}

/** Fila de un grupo que abre una página de Anthropic en el navegador. */
@Composable
private fun FilaFuera(texto: String, url: String) {
    val uri = LocalUriHandler.current
    val fuera = stringResource(R.string.ia_se_abre_en_el_navegador)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).tap { runCatching { uri.openUri(url) } }.semantics(mergeDescendants = true) { contentDescription = "$texto. $fuera" }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(texto, Modifier.weight(1f), style = StmType.cuerpo, color = Stm.tokens.texto)
        StmIcon(Iconos.arrowUpRight, Stm.tokens.texto2, size = 18.dp)
    }
}
