package com.savethemoney.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Dolares
import com.savethemoney.android.data.PanelIa
import com.savethemoney.android.data.PersonaIa
import com.savethemoney.android.data.RespuestaPanel
import com.savethemoney.android.ui.Carga
import com.savethemoney.android.ui.EnEstaCapa
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.IaModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.Avatar
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.DosBotones
import com.savethemoney.android.ui.components.FilaCambia
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.LineaFila
import com.savethemoney.android.ui.components.Progress
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.launch

// «Quién puede usar mi clave» (ORC-550): solo la cuenta del dueño. Lo comprueba la base de datos, no la app: a cualquier
// otra el servidor no le da el panel y sale «No podemos cargar los accesos». La clave no se enseña ni se escribe aquí.
// Contrato: docs/ia-en-el-servidor.md#el-panel-del-dueño.

/** Lo que hay abierto encima de la lista. */
private sealed interface CapaQuien {
    data object Anadir : CapaQuien

    data class Persona(val id: String) : CapaQuien

    data class Quitar(val id: String) : CapaQuien
}

/** 70 Quién puede usar mi clave: encenderla y apagarla, lo gastado entre todos y cada persona con su límite. */
@Composable
fun Pantalla70(nav: Nav) {
    val ia = LocalSession.current.ia
    val scope = rememberCoroutineScope()
    LaunchedEffect(ia) { ia.cargaPanel() }
    var encima by remember { mutableStateOf<CapaQuien?>(null) }
    var avisoInterruptor by remember { mutableStateOf<String?>(null) }
    val noApagar = stringResource(R.string.ia_no_se_ha_podido_apagar)
    val noEncender = stringResource(R.string.ia_no_se_ha_podido_encender)
    val panel = (ia.panel as? Carga.Lista)?.valor

    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.ia_quien_puede_usar), nav::back) },
        destino = Destino(Tab.Mas, nav),
        snackbar = avisoInterruptor?.let { { AvisoAbajo(it) } },
        overlay = capa(ia, panel, encima) { encima = it },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (val carga = ia.panel) {
                is Carga.Lista -> Panel(carga.valor, ia.zona(), onInterruptor = { activa ->
                    avisoInterruptor = null
                    scope.launch { if (!ia.interruptor(activa)) avisoInterruptor = if (activa) noEncender else noApagar }
                }, onPersona = { encima = CapaQuien.Persona(it.id) }) { encima = CapaQuien.Anadir }
                Carga.NoSeSabe -> AvisoIa(Iconos.wifiOff, stringResource(R.string.ia_no_cargan_accesos), stringResource(R.string.ia_no_cargan_accesos_detalle), error = true) {
                    Boton(stringResource(R.string.comun_reintentar), { scope.launch { ia.cargaPanel() } }, tipo = TipoBoton.Contraste, icono = Iconos.rotateCw)
                }
                else -> CargandoLista()
            }
        }
    }
}

/** La hoja o el diálogo abierto encima de la lista, si lo hay. */
private fun capa(ia: IaModel, panel: PanelIa?, encima: CapaQuien?, cambia: (CapaQuien?) -> Unit): (@Composable BoxScope.() -> Unit)? {
    if (panel == null || encima == null) return null
    val id = (encima as? CapaQuien.Persona)?.id ?: (encima as? CapaQuien.Quitar)?.id
    val persona = id?.let { i -> panel.personas.firstOrNull { it.id == i } }
    return when {
        encima == CapaQuien.Anadir -> ({ HojaDarAcceso(ia) { cambia(null) } })
        persona == null -> null
        encima is CapaQuien.Persona -> ({ HojaPersona(ia, panel, persona, onQuitar = { cambia(CapaQuien.Quitar(persona.id)) }) { cambia(null) } })
        else -> ({ DialogoQuitar(ia, panel, persona) { cambia(null) } })
    }
}

@Composable
private fun Panel(p: PanelIa, zona: java.time.ZoneId, onInterruptor: (Boolean) -> Unit, onPersona: (PersonaIa) -> Unit, onAnadir: () -> Unit) {
    if (p.claveRechazada) {
        AvisoIa(Iconos.circleAlert, stringResource(R.string.ia_clave_servidor_falla), stringResource(R.string.ia_clave_servidor_falla_detalle), error = true)
    }
    Grupo(null, { FilaCambia(stringResource(R.string.ia_clave_encendida), p.activa, stringResource(R.string.ia_al_apagarla), onChange = onInterruptor) })
    if (!p.activa) {
        // Se anuncia al apagarla, sin mover el foco.
        AvisoIa(Iconos.info, stringResource(R.string.ia_apagada_para_todos), stringResource(R.string.ia_apagada_para_todos_detalle))
    }
    GastoTotal(p, zona)
    val otras = p.otras
    if (otras.isEmpty()) {
        StmCard {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.ia_solo_la_usas_tu), Modifier.semantics { heading() }, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
                Text(stringResource(R.string.ia_solo_la_usas_tu_detalle), style = StmType.detalle, color = Stm.tokens.texto2)
                Boton(stringResource(R.string.ia_anadir_a_alguien), onAnadir, Modifier.fillMaxWidth().padding(top = 8.dp), TipoBoton.Contraste, icono = Iconos.userPlus)
            }
        }
    } else {
        Grupo(stringResource(R.string.ia_personas), {
            Column {
                p.personas.forEachIndexed { i, persona ->
                    if (i > 0) LineaFila()
                    FilaPersona(persona) { onPersona(persona) }
                }
                Boton(
                    stringResource(R.string.ia_anadir_a_alguien), onAnadir,
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), TipoBoton.Contraste, icono = Iconos.userPlus,
                )
            }
        })
    }
}

/** «Gasto en diciembre»: lo de todos, la barra y lo que queda entre todos. Se lee de una vez. */
@Composable
private fun GastoTotal(p: PanelIa, zona: java.time.ZoneId) = StmCard {
    val mes = Fechas.mes(p.mes.atDay(1))
    val renueva = diaDeMes(Dolares.renuevaLocal(p.renueva, zona))
    val queda = Dolares.texto(p.quedaTotalCentimos)
    val pie = if (p.otras.isEmpty()) stringResource(R.string.ia_quedan, queda, renueva) else stringResource(R.string.ia_quedan_entre_todos, queda, renueva)
    val leido = stringResource(R.string.ia_gasto_total_leido, mes, Dolares.leido(p.gastadoTotalCentimos), Dolares.numero(p.topeTotalCentimos, sinCentimosSiEnteros = true), pie)
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = leido }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.ia_gasto_en, mes), style = StmType.cabecera, color = Stm.tokens.texto)
        CifraYTope(p.gastadoTotalCentimos, p.topeTotalCentimos)
        if (p.topeTotalCentimos > 0) Progress((p.gastadoTotalCentimos.toFloat() / p.topeTotalCentimos).coerceIn(0f, 1f))
        Text(pie, style = StmType.detalle, color = Stm.tokens.texto2)
    }
}

/** Una persona: su inicial, el usuario, su límite y lo gastado. La del dueño no se abre: no tiene límite propio. */
@Composable
private fun FilaPersona(persona: PersonaIa, onClick: () -> Unit) {
    val t = Stm.tokens
    val tope = persona.topeCentimos
    val nombre = if (persona.esDueno) stringResource(R.string.ia_tu_sufijo, persona.usuario) else persona.usuario
    val detalle = when {
        tope == null -> stringResource(R.string.ia_sin_limite_propio)
        persona.enSuLimite -> stringResource(R.string.ia_ha_llegado_a_su_limite, Dolares.texto(tope, sinCentimosSiEnteros = true))
        else -> stringResource(R.string.ia_limite_de, Dolares.texto(tope, sinCentimosSiEnteros = true))
    }
    val leido = when {
        tope == null -> stringResource(R.string.ia_persona_sin_limite_leida, nombre, Dolares.leido(persona.gastadoCentimos))
        persona.enSuLimite -> stringResource(R.string.ia_persona_en_su_limite_leida, nombre, Dolares.leido(tope, sinCentimosSiEnteros = true))
        else -> stringResource(R.string.ia_persona_leida, nombre, Dolares.leido(persona.gastadoCentimos), Dolares.numero(tope, sinCentimosSiEnteros = true))
    }
    val abre = !persona.esDueno
    val grande = letraGrande()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp)
            .let { if (abre) it.tap(onClick = onClick) else it }
            .clearAndSetSemantics {
                contentDescription = leido
                if (abre) role = Role.Button
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(12.dp), if (grande) Alignment.Top else Alignment.CenterVertically,
    ) {
        Avatar(persona.usuario.take(1).uppercase(), t.relleno, t.texto, 36.dp)
        Column(Modifier.weight(1f)) {
            Text(nombre, style = StmType.cuerpoFuerte, color = t.texto)
            Text(detalle, style = StmType.detalle, color = if (persona.enSuLimite) t.error else t.texto2)
            // Con la letra grande, el gasto baja debajo del nombre.
            if (grande) Text(Dolares.texto(persona.gastadoCentimos), style = StmType.cuerpoFuerte, color = t.texto)
        }
        if (!grande) Text(Dolares.texto(persona.gastadoCentimos), style = StmType.cuerpoFuerte, color = t.texto)
        if (abre) StmIcon(Iconos.chevronRight, t.texto2, size = 18.dp)
    }
}

/** «Añadir a alguien»: el usuario exacto con el que entra y su límite al mes, 20 $ si no se cambia. */
@Composable
private fun BoxScope.HojaDarAcceso(ia: IaModel, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var usuario by rememberSaveable { mutableStateOf("") }
    var limite by rememberSaveable { mutableStateOf(Dolares.numero(Dolares.TOPE_INICIAL, sinCentimosSiEnteros = true)) }
    var errorUsuario by remember { mutableStateOf<String?>(null) }
    var errorLimite by remember { mutableStateOf<String?>(null) }
    var errorGeneral by remember { mutableStateOf<String?>(null) }
    var enviando by remember { mutableStateOf(false) }
    val noExiste = stringResource(R.string.ia_no_existe_usuario)
    val yaTiene = stringResource(R.string.ia_ya_tiene_acceso)
    val cantidad = stringResource(R.string.ia_cantidad_no_valida)
    val noSeHaPodido = stringResource(R.string.ia_no_se_ha_podido_guardar)
    fun dar() {
        if (enviando) return
        errorGeneral = null
        val tope = Dolares.limite(limite)
        if (tope == null) {
            errorLimite = cantidad
            return
        }
        if (usuario.isBlank()) {
            errorUsuario = noExiste
            return
        }
        enviando = true
        scope.launch {
            try {
                when (val r = ia.darAcceso(usuario, tope)) {
                    RespuestaPanel.Hecho -> onDismiss()
                    is RespuestaPanel.Error -> when (r.codigo) {
                        "no_existe" -> errorUsuario = noExiste
                        "ya_tiene_acceso" -> errorUsuario = yaTiene
                        "cantidad_no_valida" -> errorLimite = cantidad
                        else -> errorGeneral = noSeHaPodido
                    }
                    RespuestaPanel.NoSeHaPodido -> errorGeneral = noSeHaPodido
                }
            } finally {
                enviando = false
            }
        }
    }
    val cambios = recuerdaCambios(usuario, limite, ocupado = enviando, cierra = onDismiss)
    Hoja(stringResource(R.string.ia_anadir_a_alguien), onDismiss) {
        cambios.EnEstaCapa()
        CampoPanel(stringResource(R.string.ia_usuario), usuario, { usuario = it; errorUsuario = null }, stringResource(R.string.ia_usuario_ayuda), errorUsuario, KeyboardType.Ascii)
        CampoPanel(stringResource(R.string.ia_limite_al_mes), limite, { limite = it; errorLimite = null }, stringResource(R.string.ia_limite_ayuda), errorLimite, KeyboardType.Decimal)
        Ayuda(stringResource(R.string.ia_veras_cuanto_gasta), Iconos.info)
        errorGeneral?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = StmType.detalle, color = Stm.tokens.error) }
        DosBotones(
            Modifier.fillMaxWidth(),
            { Boton(stringResource(R.string.comun_cancelar), onDismiss, it, TipoBoton.Secundario) },
            { Boton(stringResource(R.string.ia_dar_acceso), ::dar, it, TipoBoton.Primario, enabled = !enviando) },
        )
    }
}

/** La hoja de una persona: a quién (usuario y nombre visible), lo gastado y su límite, con «Quitar acceso» y «Guardar». */
@Composable
private fun BoxScope.HojaPersona(ia: IaModel, p: PanelIa, persona: PersonaIa, onQuitar: () -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val tope = persona.topeCentimos ?: Dolares.TOPE_INICIAL
    var limite by rememberSaveable(persona.id) { mutableStateOf(Dolares.numero(tope, sinCentimosSiEnteros = true)) }
    var errorLimite by remember { mutableStateOf<String?>(null) }
    var errorGeneral by remember { mutableStateOf<String?>(null) }
    var enviando by remember { mutableStateOf(false) }
    val cantidad = stringResource(R.string.ia_cantidad_no_valida)
    val noSeHaPodido = stringResource(R.string.ia_no_se_ha_podido_guardar)
    val zona = ia.zona()
    val renuevaDia = Dolares.renuevaLocal(p.renueva, zona)
    val renueva = diaDeMes(renuevaDia)
    fun guardar() {
        if (enviando) return
        errorGeneral = null
        val nuevo = Dolares.limite(limite) ?: run {
            errorLimite = cantidad
            return
        }
        if (nuevo == persona.topeCentimos) return onDismiss()
        enviando = true
        scope.launch {
            try {
                when (val r = ia.cambiarLimite(persona.id, nuevo)) {
                    RespuestaPanel.Hecho -> onDismiss()
                    is RespuestaPanel.Error -> if (r.codigo == "cantidad_no_valida") errorLimite = cantidad else errorGeneral = noSeHaPodido
                    RespuestaPanel.NoSeHaPodido -> errorGeneral = noSeHaPodido
                }
            } finally {
                enviando = false
            }
        }
    }
    // Para que el dueño vea a quién da acceso: el nombre visible, si lo tiene, junto al usuario.
    val detalle = persona.nombre?.let { stringResource(R.string.ia_nombre_y_puede, it) } ?: stringResource(R.string.ia_puede_usar_tu_clave)
    val cambios = recuerdaCambios(limite, clave = persona.id, ocupado = enviando, cierra = onDismiss)
    Hoja(persona.usuario, onDismiss, detalle) {
        cambios.EnEstaCapa()
        StmCard(padding = 16.dp) {
            val queda = persona.quedaCentimos ?: 0
            val leido = stringResource(R.string.ia_tu_gasto_leido, Fechas.mes(p.mes.atDay(1)), Dolares.leido(persona.gastadoCentimos), Dolares.numero(tope, sinCentimosSiEnteros = true), Dolares.numero(queda), renueva)
            Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = leido }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.ia_gasto_en, Fechas.mes(p.mes.atDay(1))), style = StmType.cabecera, color = Stm.tokens.texto)
                CifraYTope(persona.gastadoCentimos, tope)
                Progress((persona.gastadoCentimos.toFloat() / tope).coerceIn(0f, 1f))
                Text(stringResource(R.string.ia_le_quedan, Dolares.texto(queda), renueva), style = StmType.detalle, color = Stm.tokens.texto2)
            }
        }
        CampoPanel(
            stringResource(R.string.ia_limite_al_mes), limite, { limite = it; errorLimite = null },
            stringResource(R.string.ia_si_pones_menos, Fechas.mes(renuevaDia)), errorLimite, KeyboardType.Decimal,
        )
        errorGeneral?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = StmType.detalle, color = Stm.tokens.error) }
        DosBotones(
            Modifier.fillMaxWidth(),
            { Boton(stringResource(R.string.ia_quitar_acceso), onQuitar, it, TipoBoton.Destructivo) },
            { Boton(stringResource(R.string.comun_guardar), ::guardar, it, TipoBoton.Primario, enabled = !enviando) },
        )
    }
}

/** «¿Quitar el acceso a ivan?»: vale desde la petición siguiente; lo gastado sigue contando en el mes. */
@Composable
private fun BoxScope.DialogoQuitar(ia: IaModel, p: PanelIa, persona: PersonaIa, onDismiss: () -> Unit) {
    // Un segundo toque mientras va el primero no manda otra llamada, y el botón dice «Quitando…».
    val marcha = rememberAction()
    val noSeHaPodido = stringResource(R.string.ia_no_se_ha_podido_guardar)
    var error by remember { mutableStateOf<String?>(null) }
    DialogoConfirmar(
        stringResource(R.string.ia_quitar_acceso_pregunta, persona.usuario),
        error ?: stringResource(R.string.ia_quitar_acceso_texto, Fechas.mes(p.mes.atDay(1))),
        stringResource(R.string.ia_quitar),
        onDismiss = onDismiss,
        marcha = marcha,
        haciendo = stringResource(R.string.ia_quitando),
        hecho = stringResource(R.string.ia_quitado),
    ) {
        error = null
        marcha.run {
            if (ia.quitarAcceso(persona.id) == RespuestaPanel.Hecho) {
                marcha.yaEsta()
                onDismiss()
            } else {
                error = noSeHaPodido
            }
        }
    }
}

/**
 * Un campo de la hoja con su nombre encima y la ayuda o el error debajo. Con error, el borde se pone rojo, sale el texto
 * (el rojo no es la única señal), el foco va al campo y se lee.
 */
@Composable
private fun CampoPanel(nombre: String, valor: String, onCambia: (String) -> Unit, ayuda: String, error: String?, teclado: KeyboardType) {
    val t = Stm.tokens
    var enfocado by remember { mutableStateOf(false) }
    val pide = remember { FocusRequester() }
    LaunchedEffect(error) { if (error != null) runCatching { pide.requestFocus() } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(nombre, style = StmType.detalleFuerte, color = t.texto)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(StmShapes.interior).background(t.superficie)
                .border(if (enfocado || error != null) 2.dp else 1.dp, if (error != null) t.error else if (enfocado) t.foco else t.bordeControl, StmShapes.interior)
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                valor, { onCambia(it.filterNot { c -> c == '\n' }) },
                Modifier.weight(1f).padding(vertical = 12.dp).focusRequester(pide).onFocusChanged { enfocado = it.isFocused }.semantics {
                    contentDescription = nombre
                    if (error != null) error(error)
                },
                singleLine = true, textStyle = StmType.cuerpo.copy(color = t.texto), cursorBrush = SolidColor(t.texto),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = teclado, imeAction = ImeAction.Done),
            )
            if (error != null) Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { StmIcon(Iconos.circleAlert, t.error, size = 20.dp) }
        }
        Text(
            error ?: ayuda,
            Modifier.semantics { if (error != null) liveRegion = LiveRegionMode.Polite },
            style = StmType.detalle, color = if (error != null) t.error else t.texto2,
        )
    }
}
