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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import com.savethemoney.android.data.Dolares
import com.savethemoney.android.data.EleccionIa
import com.savethemoney.android.data.EstadoServidor
import com.savethemoney.android.data.FalloIa
import com.savethemoney.android.data.Via
import com.savethemoney.android.ui.Carga
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.IaModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.DosBotones
import com.savethemoney.android.ui.components.FilaCambia
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.LineaFila
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.Progress
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.components.tapSelect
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
 * 68 Ajustes › IA (ORC-518 y ORC-550). Sin acceso a la compartida es lo de siempre: poner, comprobar, cambiar y quitar la
 * propia clave. Con acceso, lo que se ha gastado este mes y, si tiene su clave, cuál se usa. Al dueño le lleva a «Quién
 * puede usar mi clave». Mientras está abierta no se pueden hacer capturas. La clave sale con puntos; el ojo la enseña
 * solo mientras se escribe, y guardada ya no se puede ver.
 */
@Composable
fun Pantalla68(nav: Nav) {
    val ia = LocalSession.current.ia
    // El aviso azul sale hasta que elige una clave o cierra la pantalla.
    var avisoEnsenado by remember { mutableStateOf(false) }
    DisposableEffect(ia) {
        ia.conClaveEnPantalla = true
        onDispose {
            ia.conClaveEnPantalla = false
            if (avisoEnsenado) ia.marcaAvisoVisto()
        }
    }
    // El gasto sale del servidor al abrir la pantalla.
    LaunchedEffect(ia) { ia.cargaEstado() }
    val scope = rememberCoroutineScope()
    val foco = LocalFocusManager.current
    val volverAImportar = nav.stack.getOrNull(nav.stack.size - 2) is Route.ImportarCsv
    // Lo escrito no se guarda al girar ni en el estado de la actividad: no sale del campo.
    var escrita by remember { mutableStateOf("") }
    // Desde «Importar» se llega para poner la clave: el campo, directamente.
    var cambiando by rememberSaveable { mutableStateOf(volverAImportar) }
    var comprobando by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var quitar by remember { mutableStateOf(false) }
    var trabajo by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val noValida = stringResource(R.string.ia_clave_no_valida)
    val sinRed = stringResource(R.string.ia_no_he_podido_comprobarla)
    val ocupado = stringResource(R.string.ia_ocupado_al_comprobar)
    val sinKeystore = stringResource(R.string.ia_no_se_puede_guardar)

    val acceso = ia.conAcceso
    val sinAcceso = (ia.estado as? Carga.Lista)?.valor == EstadoServidor.SinAcceso
    val escribiendo = cambiando || (sinAcceso && !ia.guardada)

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

    BackHandler(enabled = cambiando && (ia.guardada || acceso != null) && !volverAImportar) {
        cancelar()
        cambiando = false
        escrita = ""
        error = null
    }

    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.ia_titulo), nav::back) },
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
            ia.aviso == Comprobacion.SinSaldo && ia.via == Via.Propia -> {
                { PieAccion(stringResource(R.string.ia_volver_a_comprobar), tipo = TipoBoton.Contraste) { scope.launch { ia.vuelveAComprobar() } } }
            }
            else -> null
        },
        overlay = if (!quitar) null else ({
            DialogoConfirmar(
                stringResource(R.string.ia_quitar_pregunta),
                // Con acceso, al quitar la suya pasa a la compartida; sin acceso, deja de funcionar.
                stringResource(if (acceso != null) R.string.ia_quitar_texto_compartida else R.string.ia_quitar_texto),
                stringResource(R.string.ia_quitar),
                onDismiss = { quitar = false },
            ) {
                ia.quitaClave()
                quitar = false
            }
        }),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                escribiendo -> {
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
                    // Si no se ha podido guardar cifrada, la ayuda no sería cierta.
                    if (error != sinKeystore) Ayuda(stringResource(R.string.ia_se_guarda_cifrada), Iconos.lock)
                }
                sinAcceso -> {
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
                    Ayuda(stringResource(R.string.ia_se_guarda_cifrada), Iconos.lock)
                }
                acceso != null -> {
                    val avisoAzul = ia.guardada && ia.eleccion == null && !ia.avisoVisto
                    if (avisoAzul) LaunchedEffect(Unit) { avisoEnsenado = true }
                    ConAcceso(nav, ia, acceso, avisoAzul, { cambiando = true }, { quitar = true })
                }
                ia.estado == Carga.NoSeSabe -> {
                    // No se dice «sin acceso»: no se sabe. «Tu gasto» solo si la última vez tenía acceso; si no, nada que dé a
                    // entender que hay una clave compartida. La clave propia, si la hay, se puede cambiar o quitar.
                    AvisoIa(Iconos.wifiOff, stringResource(noPodemosCargar(ia.teniaAcceso)), "", error = true) {
                        Boton(stringResource(R.string.comun_reintentar), { scope.launch { ia.cargaEstado() } }, tipo = TipoBoton.Contraste, icono = Iconos.rotateCw)
                    }
                    if (ia.guardada) ClaveGuardada(ia, { cambiando = true }, { quitar = true })
                }
                else -> CargandoLista()
            }
        }
    }
}

/** Con acceso a la compartida: el dueño, quien solo tiene la compartida y quien además tiene su clave. */
@Composable
private fun ConAcceso(nav: Nav, ia: IaModel, acceso: EstadoServidor.ConAcceso, avisoAzul: Boolean, onUsarPropia: () -> Unit, onQuitar: () -> Unit) {
    val usaCompartida = ia.via == Via.Compartida
    if (acceso.esDueno) LaunchedEffect(ia) { ia.cargaPanel() }
    when {
        avisoAzul -> AvisoIa(Iconos.info, stringResource(R.string.ia_ya_puedes_sin_tu_clave), stringResource(R.string.ia_sigues_con_la_tuya))
        !usaCompartida -> AvisoCuenta(ia)
        !acceso.activa -> AvisoIa(Iconos.info, stringResource(R.string.ia_apagada_por_ahora), stringResource(R.string.ia_apagada_para_todos_detalle))
        ia.guardada -> Unit
        acceso.esDueno -> CabeceraLista(stringResource(R.string.ia_esta_lista), stringResource(R.string.ia_usa_tu_clave_servidor))
        else -> CabeceraLista(stringResource(R.string.ia_ya_puedes), stringResource(R.string.ia_no_necesitas_clave))
    }
    if (ia.guardada) QueClaveSeUsa(ia, acceso)
    if (acceso.esDueno) {
        val resumen = resumenPanel(ia)
        Grupo(null, {
            FilaElegir(stringResource(R.string.ia_quien_puede_usar), detalle = resumen?.first, leido = resumen?.second) { nav.go(Route.QuienPuedeUsarIa) }
        })
    } else if (usaCompartida) {
        TarjetaGasto(acceso, ia.zona())
    }
    if (ia.guardada) {
        Grupo(stringResource(R.string.ia_tu_clave_grupo), {
            DosBotones(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                { Boton(stringResource(R.string.ia_cambiar), onUsarPropia, it, TipoBoton.Secundario) },
                { Boton(stringResource(R.string.ia_quitar), onQuitar, it, TipoBoton.Destructivo) },
            )
        })
    }
    Grupo(
        stringResource(R.string.ia_que_puede_ver),
        if (usaCompartida) ({
            FilaCambia(stringResource(R.string.ia_las_filas_que_importas), ia.permisoServidor, stringResource(R.string.ia_las_filas_detalle)) { ia.cambiaPermisoServidor(it) }
        }) else ({
            FilaCambia(stringResource(R.string.ia_las_filas_que_importas), ia.permiso, stringResource(R.string.ia_las_filas_detalle)) { ia.cambiaPermiso(it) }
        }),
    )
    if (!ia.guardada) {
        val (nombre, detalle) = if (acceso.esDueno) R.string.ia_usar_otra_clave to R.string.ia_no_cuenta_en_el_limite else R.string.ia_usar_mi_propia_clave to R.string.ia_lo_pagarias_tu
        Grupo(null, { FilaElegir(stringResource(nombre), detalle = stringResource(detalle), onClick = onUsarPropia) })
    }
    val pie = when {
        !usaCompartida -> stringResource(R.string.ia_la_tuya_cifrada)
        acceso.esDueno -> stringResource(R.string.ia_clave_servidor_no_se_ensena)
        else -> stringResource(R.string.ia_dos_frases, stringResource(R.string.ia_servidor_no_guarda), stringResource(R.string.ia_quien_te_ha_dado))
    }
    Ayuda(pie, Iconos.lock)
}

/**
 * «2 personas y tú · 31,40 $ en diciembre», y lo que lee el lector, con «dólares». Sin el panel, nada: el servidor
 * decide quién lo ve.
 */
@Composable
private fun resumenPanel(ia: IaModel): Pair<String, String>? {
    val p = (ia.panel as? Carga.Lista)?.valor ?: return null
    val gasto = Dolares.texto(p.gastadoTotalCentimos)
    val mes = Fechas.mes(p.mes.atDay(1))
    val n = p.otras.size
    val visto = if (n == 0) stringResource(R.string.ia_solo_tu_gasto, gasto, mes) else pluralStringResource(R.plurals.ia_personas_y_tu, n, n, gasto, mes)
    val nombre = stringResource(R.string.ia_quien_puede_usar)
    return visto to "$nombre. ${LeidoIa.resumenPanel(textosIa(), n, p.gastadoTotalCentimos, mes)}"
}

/** El círculo con el ✓ y lo que dice: «Ya puedes usar la IA» o «La IA está lista». */
@Composable
private fun CabeceraLista(titulo: String, detalle: String) = StmCard {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(StmShapes.completo).background(Stm.tokens.lima), contentAlignment = Alignment.Center) {
            StmIcon(Iconos.check, Stm.tokens.sobreLima, size = 20.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(titulo, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
            Text(detalle, style = StmType.detalle, color = Stm.tokens.texto2)
        }
    }
}

/**
 * «Tu gasto en diciembre»: lo gastado de su límite, la barra y lo que queda. El lector lo lee de una vez y la barra no se
 * lee aparte. La fecha de renovación, en la hora del dispositivo.
 */
@Composable
private fun TarjetaGasto(acceso: EstadoServidor.ConAcceso, zona: java.time.ZoneId) = StmCard {
    val mes = Fechas.mes(acceso.mes.atDay(1))
    val tope = acceso.topeCentimos
    val renueva = diaDeMes(Dolares.renuevaLocal(acceso.renueva, zona))
    val leido = LeidoIa.tuGasto(textosIa(), mes, acceso.gastadoCentimos, tope ?: 0, acceso.quedaCentimos, renueva)
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = leido }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.ia_tu_gasto_en, mes), style = StmType.cabecera, color = Stm.tokens.texto)
        CifraYTope(acceso.gastadoCentimos, tope)
        if (tope != null && tope > 0) Progress((acceso.gastadoCentimos.toFloat() / tope).coerceIn(0f, 1f))
        Text(stringResource(R.string.ia_te_quedan_renueva, Dolares.texto(acceso.quedaCentimos), renueva), style = StmType.detalle, color = Stm.tokens.texto2)
    }
}

/** «8,80 $ de 20 $»: con la letra grande, el tope baja debajo. */
@Composable
internal fun CifraYTope(gastado: Long, tope: Long?) {
    val cifra = @Composable { Text(Dolares.texto(gastado), style = StmType.encabezado, color = Stm.tokens.texto) }
    val de = @Composable { if (tope != null) Text(stringResource(R.string.ia_de_tope, Dolares.texto(tope, sinCentimosSiEnteros = true)), style = StmType.detalle, color = Stm.tokens.texto2) }
    if (letraGrande()) {
        Column {
            cifra()
            de()
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            cifra()
            Box(Modifier.padding(bottom = 3.dp)) { de() }
        }
    }
}

/** «Qué clave se usa»: dos botones de opción. Solo la persona lo cambia: nunca se cambia solo. */
@Composable
private fun QueClaveSeUsa(ia: IaModel, acceso: EstadoServidor.ConAcceso) {
    val compartida = ia.via == Via.Compartida
    val tope = acceso.topeCentimos
    val detalle = if (tope == null) stringResource(R.string.ia_usa_tu_clave_servidor) else stringResource(R.string.ia_hasta_al_mes, Dolares.texto(tope, sinCentimosSiEnteros = true))
    val detalleLeido = if (tope == null) detalle else stringResource(R.string.ia_hasta_al_mes, Dolares.leido(tope, sinCentimosSiEnteros = true))
    Grupo(stringResource(R.string.ia_que_clave_se_usa), {
        Column(Modifier.selectableGroup()) {
            OpcionClave(stringResource(R.string.ia_la_compartida), detalle, detalleLeido, compartida) { ia.elige(EleccionIa.Compartida) }
            LineaFila()
            val tuya = stringResource(R.string.ia_la_tuya_detalle, ia.final.orEmpty())
            OpcionClave(stringResource(R.string.ia_la_tuya), tuya, tuya, !compartida) { ia.elige(EleccionIa.Propia) }
        }
    })
}

@Composable
private fun OpcionClave(titulo: String, detalle: String, detalleLeido: String, elegida: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).tapSelect(elegida, Role.RadioButton, onClick)
        .semantics { contentDescription = "$titulo. $detalleLeido" }.padding(horizontal = 16.dp, vertical = 8.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(titulo, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
        Text(detalle, style = StmType.detalle, color = Stm.tokens.texto2)
    }
    Circulo(elegida)
}

/** El círculo de un botón de opción. */
@Composable
private fun Circulo(elegido: Boolean) = Box(
    Modifier.size(22.dp).clip(StmShapes.completo).border(2.dp, if (elegido) Stm.tokens.texto else Stm.tokens.bordeControl, StmShapes.completo),
    contentAlignment = Alignment.Center,
) {
    if (elegido) Box(Modifier.size(10.dp).clip(StmShapes.completo).background(Stm.tokens.texto))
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
internal fun AvisoIa(
    icono: Icono,
    titulo: String,
    detalle: String,
    error: Boolean = false,
    gris: Boolean = false,
    leido: String? = null,
    acciones: (@Composable () -> Unit)? = null,
) {
    val t = Stm.tokens
    val color = if (error) t.error else t.texto
    Row(
        Modifier.fillMaxWidth().clip(StmShapes.interior).background(if (error) t.errorSuave else if (gris) t.relleno else t.acentoSuave)
            .semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 16.dp, vertical = 12.dp),
        Arrangement.spacedBy(10.dp),
    ) {
        StmIcon(icono, color, size = 20.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // [leido]: lo que lee el lector si lo escrito lleva importes con «$».
            Column(if (leido == null) Modifier.semantics(mergeDescendants = true) {} else Modifier.clearAndSetSemantics { contentDescription = leido }) {
                Text(titulo, style = StmType.cuerpoFuerte, color = color)
                if (detalle.isNotEmpty()) Text(detalle, style = StmType.detalle, color = t.texto)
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

/** El aviso sin conexión de Ajustes › IA (ORC-550). El de «tu gasto» sigue provisional hasta que lo apruebe el dueño. */
internal fun noPodemosCargar(teniaAcceso: Boolean) = if (teniaAcceso) R.string.ia_no_podemos_cargar_gasto else R.string.ia_no_podemos_cargar
