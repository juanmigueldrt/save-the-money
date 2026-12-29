package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.HouseholdInvite
import com.savethemoney.android.data.HouseholdMember
import com.savethemoney.android.data.MONTH_START_DAYS
import com.savethemoney.android.data.MemberRole
import com.savethemoney.android.data.RemovedHousehold
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.EnEstaCapa
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.Session
import com.savethemoney.android.ui.components.Avatar
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.DosBotones
import com.savethemoney.android.ui.components.Eleccion
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.HojaElegir
import com.savethemoney.android.ui.components.IconoGrande
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmDialog
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.LocalCierraCapa
import com.savethemoney.android.ui.panel.Accion
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.resultado
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType

/** Lo que se abre encima de Hogar. */
private sealed interface EnHogar {
    data class Opciones(val miembro: HouseholdMember) : EnHogar
    data class Traspasar(val miembro: HouseholdMember) : EnHogar
    data class Quitar(val miembro: HouseholdMember) : EnHogar
    data object Salir : EnHogar
    data object NombreDelHogar : EnHogar
    data object TuNombre : EnHogar
    data object InicioDelMes : EnHogar
    data object Abierto : EnHogar
}

private class DatosHogar(val hogar: String, val miembros: List<HouseholdMember>, val invitaciones: List<HouseholdInvite>)

/** 28 Hogar: quién está, invitaciones pendientes, ajustes del hogar y salir. */
@Composable
fun Pantalla28(nav: Nav) {
    val session = LocalSession.current
    val hogar = session.household ?: return
    val yo = session.profile?.id
    var recarga by remember { mutableIntStateOf(0) }
    // Con el id del hogar: al cambiar de hogar, lo del anterior no se enseña mientras carga lo del nuevo.
    val carga by produceState<Result<DatosHogar>?>(null, hogar.id, recarga) {
        if (value?.isFailure == true) value = null
        value = resultado {
            // Sin las invitaciones se puede usar lo demás.
            DatosHogar(hogar.id, session.backend.members(hogar.id), resultado { session.backend.pendingInvites(hogar.id) }.getOrDefault(emptyList()))
        }
    }
    val datos = carga?.getOrNull()?.takeIf { it.hogar == hogar.id }
    var encima by remember { mutableStateOf<EnHogar?>(null) }
    val action = rememberAction()
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.hogar_hogar), nav::back) },
        destino = Destino(Tab.Mas, nav),
        // Con un nombre a medio escribir, el fallo sale en su campo.
        snackbar = action.error?.takeIf { encima == null }?.let { e -> { AvisoAbajo(e) } },
        overlay = encima?.let { abierta ->
            { CapaDeHogar(abierta, hogar, datos?.miembros.orEmpty().size == 1, session, action, { recarga++ }) { encima = it } }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                datos != null -> Contenido(hogar, datos, yo, session, action, nav, { recarga++ }) {
                    action.error = null
                    encima = it
                }
                carga?.isFailure == true -> EstadoPantalla(
                    Iconos.circleAlert, stringResource(R.string.hogar_no_llega), stringResource(R.string.prestado_revisa_la_conexion), stringResource(R.string.comun_reintentar), Iconos.rotateCw, error = true,
                ) { recarga++ }
                else -> CargandoLista()
            }
        }
    }
}

@Composable
private fun Contenido(hogar: Household, datos: DatosHogar, yo: String?, session: Session, action: Action, nav: Nav, recargar: () -> Unit, abrir: (EnHogar) -> Unit) {
    val t = Stm.tokens
    val miembros = datos.miembros.sortedBy { it.profile.id != yo }
    // Solo el propietario cambia el nombre y el inicio del mes, y quita o traspasa: el servidor también lo comprueba.
    val soyDueno = miembros.any { it.profile.id == yo && it.role == MemberRole.Owner }
    StmCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                IconoGrande(Iconos.house)
                Column(Modifier.weight(1f)) {
                    Text(hogar.name, Modifier.semantics { heading() }, style = StmType.encabezado, color = t.texto)
                    Text(pluralStringResource(R.plurals.juntas_personas, miembros.size, miembros.size), style = StmType.detalle, color = t.texto2)
                }
                if (soyDueno) BotonIcono(Iconos.pencil, stringResource(R.string.hogar_cambiar_el_nombre_del_hogar), { abrir(EnHogar.NombreDelHogar) })
            }
            Ayuda(stringResource(R.string.hogar_cada_persona_ve_solo), Iconos.lock)
        }
    }
    Grupo(
        stringResource(R.string.hogar_miembros),
        *miembros.map { m -> @Composable { FilaMiembro(m, m.profile.id == yo, if (soyDueno && m.profile.id != yo) ({ abrir(EnHogar.Opciones(m)) }) else null, enabled = !action.busy) } }.toTypedArray(),
        {
            Boton(
                stringResource(R.string.invitar_invitar), { nav.go(Route.Invitar) }, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 12.dp),
                if (soyDueno) TipoBoton.Primario else TipoBoton.Secundario, Iconos.userPlus,
            )
        },
    )
    if (datos.invitaciones.isNotEmpty()) {
        Grupo(
            stringResource(R.string.hogar_invitaciones_pendientes),
            *datos.invitaciones.map { inv ->
                @Composable {
                    FilaInvitacion(inv, enabled = !action.busy) {
                        action.run {
                            session.backend.revokeInvite(inv.id)
                            recargar()
                        }
                    }
                }
            }.toTypedArray(),
        )
    }
    val dia = stringResource(R.string.hogar_dia, hogar.monthStartDay)
    Grupo(
        stringResource(R.string.hogar_ajustes_del_hogar),
        if (soyDueno) {
            { FilaElegir(stringResource(R.string.hogar_inicio_del_mes), dia, stringResource(R.string.hogar_presupuestos_e_informes)) { abrir(EnHogar.InicioDelMes) } }
        } else {
            { FilaDato(stringResource(R.string.hogar_inicio_del_mes), dia, stringResource(R.string.hogar_solo_el_propietario)) }
        },
        { FilaElegir(stringResource(R.string.hogar_tu_nombre), session.profile?.name, stringResource(R.string.hogar_como_te_ven)) { abrir(EnHogar.TuNombre) } },
        if (session.households.size < 2) null else ({
            FilaElegir(stringResource(R.string.hogar_hogar_abierto), hogar.name, stringResource(R.string.hogar_tienes_hogares, session.households.size)) { abrir(EnHogar.Abierto) }
        }),
    )
    if (soyDueno && miembros.size > 1) {
        // El propietario no puede salir con otros dentro (ORC-59): el servidor también lo impide.
        StmCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column {
                    Text(stringResource(R.string.hogar_eres_el_propietario), style = StmType.cuerpoFuerte, color = t.texto)
                    Text(stringResource(R.string.hogar_antes_de_salir), style = StmType.detalle, color = t.texto2)
                }
                Boton(stringResource(R.string.hogar_salir_del_hogar_2), {}, Modifier.fillMaxWidth(), TipoBoton.Secundario, enabled = false)
            }
        }
    } else {
        Boton(stringResource(R.string.hogar_salir_del_hogar_2), { abrir(EnHogar.Salir) }, Modifier.fillMaxWidth(), TipoBoton.Destructivo, accion = action)
    }
}

/** Una persona del hogar. Con [onOpciones], el botón para traspasarle el hogar o quitarla; apagado con otra acción en marcha, que descartaría esta. */
@Composable
private fun FilaMiembro(m: HouseholdMember, soyYo: Boolean, onOpciones: (() -> Unit)?, enabled: Boolean) = Row(
    Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val t = Stm.tokens
    Row(Modifier.weight(1f).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        // La inicial no se lee: ya va el nombre.
        Box(Modifier.clearAndSetSemantics {}) { Avatar(m.profile.name.take(1).uppercase(), t.relleno, t.texto, 44.dp) }
        Column(Modifier.weight(1f)) {
            Text(if (soyYo) stringResource(R.string.hogar_tu, m.profile.name) else m.profile.name, style = StmType.cuerpoFuerte, color = t.texto)
            Text(stringResource(m.role.papel), style = StmType.detalle, color = t.texto2)
        }
    }
    if (onOpciones != null) BotonIcono(Iconos.ellipsis, stringResource(R.string.panel_mas_opciones_de, m.profile.name), onOpciones, enabled = enabled)
}

private val MemberRole.papel: Int get() = if (this == MemberRole.Owner) R.string.hogar_propietario else R.string.hogar_miembro

@Composable
private fun FilaInvitacion(invitacion: HouseholdInvite, enabled: Boolean, onAnular: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val t = Stm.tokens
    val codigo = codigoLegible(invitacion.code)
    val lee = stringResource(R.string.hogar_anular_el, codigo)
    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
        Text(codigo, style = StmType.cuerpoFuerte, color = t.texto)
        caducidad(invitacion.expiresAt)?.let { Text(stringResource(R.string.hogar_caduca_el, Fechas.corto(it.toLocalDate()), hora(it)), style = StmType.detalle, color = t.texto2) }
    }
    Box(Modifier.heightIn(min = Dimens.zonaTactil).tap(enabled = enabled, onClick = onAnular).semantics { contentDescription = lee }.padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.hogar_anular), Modifier.clearAndSetSemantics {}, style = StmType.cuerpoFuerte, color = t.error, textDecoration = TextDecoration.Underline)
    }
}

@Composable
private fun BoxScope.CapaDeHogar(abierta: EnHogar, hogar: Household, soloYo: Boolean, session: Session, action: Action, recargar: () -> Unit, abrir: (EnHogar?) -> Unit) {
    val cierra = { abrir(null) }
    when (abierta) {
        is EnHogar.Opciones -> Hoja(abierta.miembro.profile.name, cierra, stringResource(abierta.miembro.role.papel)) {
            Column {
                Accion(Iconos.key, stringResource(R.string.hogar_hacer_propietario)) { abrir(EnHogar.Traspasar(abierta.miembro)) }
                Accion(Iconos.x, stringResource(R.string.hogar_quitar_del_hogar), color = Stm.tokens.error) { abrir(EnHogar.Quitar(abierta.miembro)) }
            }
        }
        is EnHogar.Traspasar -> DialogoConfirmar(
            stringResource(R.string.hogar_hacer_propietario_a, abierta.miembro.profile.name), stringResource(R.string.hogar_aviso_traspasar), stringResource(R.string.comun_aceptar), cierra, TipoBoton.Primario, haciendo = stringResource(R.string.comun_un_momento), hecho = stringResource(R.string.comun_hecho), marcha = action,
        ) {
            action.run {
                session.backend.transferHousehold(hogar.id, abierta.miembro.profile.id)
                recargar()
                action.yaEsta()
                cierra()
            }
        }
        is EnHogar.Quitar -> DialogoConfirmar(
            stringResource(R.string.hogar_quitar_a_del_hogar, abierta.miembro.profile.name), stringResource(R.string.hogar_aviso_quitar_miembro, RemovedHousehold.EXPORT_DAYS), stringResource(R.string.hogar_quitar), cierra, haciendo = stringResource(R.string.comun_un_momento), hecho = stringResource(R.string.comun_hecho), marcha = action,
        ) {
            action.run {
                session.backend.removeMember(hogar.id, abierta.miembro.profile.id)
                recargar()
                action.yaEsta()
                cierra()
            }
        }
        EnHogar.Salir -> DialogoConfirmar(
            stringResource(R.string.hogar_salir_de, hogar.name),
            stringResource(R.string.hogar_aviso_salir) + if (soloYo) " " + stringResource(R.string.hogar_aviso_ultimo_miembro) else "",
            stringResource(R.string.hogar_salir_y_borrar), cierra, haciendo = stringResource(R.string.comun_un_momento), hecho = stringResource(R.string.comun_hecho), marcha = action,
        ) {
            action.run { session.leaveHousehold(hogar) }
        }
        EnHogar.NombreDelHogar -> DialogoEscribir(stringResource(R.string.hogar_nombre_del_hogar), stringResource(R.string.hogar_lo_veran_todos_los_miembros), hogar.name, action, cierra) { session.renameHousehold(hogar, it) }
        EnHogar.TuNombre -> DialogoEscribir(stringResource(R.string.hogar_tu_nombre), stringResource(R.string.hogar_es_como_te_ven_los_demas), session.profile?.displayName.orEmpty(), action, cierra) {
            session.setDisplayName(it)
            // La lista de miembros lleva el nombre: se vuelve a pedir.
            recargar()
        }
        EnHogar.InicioDelMes -> HojaElegir(
            stringResource(R.string.hogar_inicio_del_mes),
            MONTH_START_DAYS.map { d -> Eleccion(stringResource(R.string.hogar_dia, d), d == hogar.monthStartDay) { if (d != hogar.monthStartDay) action.run { session.setMonthStartDay(d) } } }, cierra,
        )
        EnHogar.Abierto -> HojaElegir(stringResource(R.string.hogar_hogar_abierto), session.households.map { h -> Eleccion(h.name, h.id == hogar.id) { action.run { session.open(h) } } }, cierra)
    }
}

/** Escribir un nombre. Si falla sigue abierto y lo dice en el campo. */
@Composable
private fun BoxScope.DialogoEscribir(titulo: String, detalle: String, inicial: String, action: Action, onDismiss: () -> Unit, onSave: suspend (String) -> Unit) {
    var texto by rememberSaveable { mutableStateOf(inicial) }
    val cambios = recuerdaCambios(texto, accion = action, cierra = onDismiss)
    val guarda: () -> Unit = {
        action.run {
            onSave(texto)
            action.yaEsta()
            onDismiss()
        }
    }
    StmDialog(
        titulo, detalle, onDismiss = onDismiss,
        actions = {
            DosBotones(
                Modifier.weight(1f),
                { m -> Boton(stringResource(R.string.comun_cancelar), LocalCierraCapa.current ?: onDismiss, m, TipoBoton.Secundario) },
                { m -> Boton(stringResource(R.string.comun_guardar), guarda, m, accion = action, conTecla = true) },
            )
        },
    ) {
        cambios.EnEstaCapa()
        CampoNombre(stringResource(R.string.comun_nombre), texto, { texto = it }, null, action.error, Modifier.padding(top = 12.dp), foco = true, onDone = { action.conTecla(guarda) })
    }
}
