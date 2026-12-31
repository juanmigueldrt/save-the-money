package com.savethemoney.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.AiFailure
import com.savethemoney.android.data.AvisoServidor
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.CsvImportRow
import com.savethemoney.android.data.CsvRowReview
import com.savethemoney.android.data.Dolares
import com.savethemoney.android.data.ErrorIa
import com.savethemoney.android.data.FalloIa
import com.savethemoney.android.data.ImportPaymentKind
import com.savethemoney.android.data.ProposalDoubt
import com.savethemoney.android.data.Recurrence
import com.savethemoney.android.data.RecurrenceUnit
import com.savethemoney.android.data.Via
import com.savethemoney.android.ui.EstadoIa
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.IaModel
import com.savethemoney.android.ui.PagoPropuesto
import com.savethemoney.android.ui.PeticionIa
import com.savethemoney.android.ui.Propuesta
import com.savethemoney.android.ui.components.AlLadoODebajo
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.Chip
import com.savethemoney.android.ui.components.ChipRow
import com.savethemoney.android.ui.components.DosBotones
import com.savethemoney.android.ui.components.Eleccion
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.Filas
import com.savethemoney.android.ui.components.HojaElegir
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.LineaFila
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.tapToggle
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType

// La IA al importar en «Revisar filas» (ORC-518): pedirlo con palabras, el permiso, la propuesta y cada pago. Decisión:
// docs/decisiones/ia-al-importar.md. Nada de esto guarda nada: solo «Importar».

/** Lo que se ve encima de la lista mientras no hay propuesta (o con «Pedir otra cosa»): pedirlo y cómo ha ido. */
@Composable
internal fun CajaIa(
    pet: PeticionIa,
    ia: IaModel,
    filas: Int,
    onPedir: () -> Unit,
    onPonerClave: () -> Unit,
    onUsarPropia: () -> Unit = onPonerClave,
    onReintentar: () -> Unit = onPedir,
) = StmCard {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        StmIcon(Iconos.sparkles, Stm.tokens.texto, size = 22.dp)
        Text(stringResource(R.string.ia_pideselo), Modifier.weight(1f).semantics { heading() }, style = StmType.cabecera, color = Stm.tokens.texto)
    }
    // Sin acceso a la compartida ni clave: lo de siempre. Si no se sabe, no se dice que no tenga acceso.
    if (pet.via(ia) == Via.PonerClave) {
        Text(stringResource(R.string.ia_sin_clave_texto), Modifier.padding(top = 12.dp), style = StmType.cuerpo, color = Stm.tokens.texto)
        Boton(stringResource(R.string.ia_poner_mi_clave), onPonerClave, Modifier.padding(top = 12.dp), TipoBoton.Contraste, icono = Iconos.key)
        return@StmCard
    }
    val pensando = pet.estado as? EstadoIa.Pensando
    Box(Modifier.padding(top = 12.dp)) { CampoPeticion(pet, pensando != null, onPedir) }
    when (val estado = pet.estado) {
        is EstadoIa.Pensando -> Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            StmIcon(Iconos.loaderCircle, Stm.tokens.texto2, size = 18.dp)
            Text(
                pluralStringResource(R.plurals.ia_mirando, estado.filas, estado.filas).let { mirando ->
                    if (estado.tandas > 1) stringResource(R.string.ia_mirando_tanda, mirando, estado.tanda + 1, estado.tandas) else mirando
                },
                Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = StmType.detalle, color = Stm.tokens.texto2,
            )
            Boton(stringResource(R.string.comun_cancelar), pet::cancela, tipo = TipoBoton.Secundario)
        }
        EstadoIa.Nada -> {
            if (pet.texto.isEmpty()) Ejemplos(pet) else Ayuda(pluralStringResource(R.plurals.ia_se_envian, filas, filas))
        }
        EstadoIa.NoEncaja -> Box(Modifier.padding(top = 12.dp)) {
            Respuesta(Iconos.info, stringResource(R.string.ia_ninguna_encaja), stringResource(R.string.ia_ninguna_encaja_detalle))
        }
        EstadoIa.NoEntendida -> {
            Box(Modifier.padding(top = 12.dp)) { Respuesta(Iconos.info, stringResource(R.string.ia_no_se_que), stringResource(R.string.ia_no_se_que_detalle)) }
            Ejemplos(pet)
        }
        is EstadoIa.Fallo -> Box(Modifier.padding(top = 12.dp)) { RespuestaFallo(estado.fallo, ia, onReintentar, onPonerClave, onUsarPropia) }
        is EstadoIa.Parcial -> Unit
    }
}

/** La petición: crece hasta cuatro líneas y la flecha la envía; mientras piensa, el cuadrado la corta. */
@Composable
private fun CampoPeticion(pet: PeticionIa, pensando: Boolean, onPedir: () -> Unit) {
    val t = Stm.tokens
    var enfocado by remember { mutableStateOf(false) }
    val nombre = stringResource(R.string.ia_di_que_filas)
    // Radio fijo, la mitad del alto mínimo: con una línea es redonda; con varias (texto grande) no recorta las letras.
    val forma = RoundedCornerShape(26.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(forma).background(t.superficie)
            .border(if (enfocado) 2.dp else 1.dp, if (enfocado) t.foco else t.bordeControl, forma)
            .padding(start = 18.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
            if (pet.texto.isEmpty()) Text(nombre, style = StmType.cuerpo, color = t.texto2)
            BasicTextField(
                pet.texto, { if (!pensando) pet.texto = it.replace('\n', ' ') },
                Modifier.fillMaxWidth().onFocusChanged { enfocado = it.isFocused }.semantics { contentDescription = nombre },
                readOnly = pensando, maxLines = 4, textStyle = StmType.cuerpo.copy(color = t.texto), cursorBrush = SolidColor(t.texto),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onPedir() }),
            )
        }
        if (pensando) {
            BotonIcono(Iconos.square, stringResource(R.string.ia_parar), pet::cancela, tipo = TipoBoton.Contraste)
        } else {
            BotonIcono(Iconos.arrowUp, stringResource(R.string.ia_enviar), onPedir, tipo = TipoBoton.Contraste, enabled = pet.texto.isNotBlank())
        }
    }
}

/** Ejemplos: tocarlos escribe en el campo, no envía. */
@Composable
private fun Ejemplos(pet: PeticionIa) = Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(stringResource(R.string.ia_por_ejemplo), style = StmType.detalle, color = Stm.tokens.texto2)
    ChipRow {
        listOf(R.string.ia_ej_suscripciones, R.string.ia_ej_impuestos, R.string.ia_ej_recibos).forEach { id ->
            val texto = stringResource(id)
            Chip(texto, onClick = { pet.texto = texto })
        }
    }
}

/** Cuánto esperar: hasta 90 segundos, en segundos; más, en minutos hacia arriba. Si Anthropic no lo dice, «un minuto». */
@Composable
private fun esperaOcupado(segundos: Int?): String = when {
    segundos == null || segundos < 1 -> stringResource(R.string.ia_ocupado_detalle)
    segundos <= 90 -> pluralStringResource(R.plurals.ia_ocupado_segundos, segundos, segundos)
    else -> ((segundos + 59) / 60).let { pluralStringResource(R.plurals.ia_ocupado_minutos, it, it) }
}

/** Lo que ha dicho la IA cuando no hay propuesta. */
@Composable
private fun Respuesta(icono: Icono, titulo: String, detalle: String, error: Boolean = false, leido: String? = null, acciones: (@Composable () -> Unit)? = null) =
    // Lo que dice la IA va en gris; en rojo solo si la persona tiene que hacer algo (sin red o la clave). Captura 69.
    AvisoIa(icono, titulo, detalle, error, gris = !error, acciones = acciones, leido = leido)

@Composable
private fun RespuestaFallo(fallo: FalloIa, ia: IaModel, onReintentar: () -> Unit, onPonerClave: () -> Unit, onUsarPropia: () -> Unit) {
    val reintentar = @Composable { Boton(stringResource(R.string.comun_reintentar), onReintentar, tipo = TipoBoton.Contraste, icono = Iconos.rotateCw) }
    if (fallo is FalloIa.DelServidor) return RespuestaServidor(fallo.error, ia, reintentar, onUsarPropia)
    when (val f = (fallo as? FalloIa.DeLaApi)?.fallo) {
        null -> Respuesta(Iconos.wifiOff, stringResource(R.string.ia_sin_conexion), stringResource(R.string.ia_sin_conexion_detalle), error = true, acciones = reintentar)
        is AiFailure.Busy -> Respuesta(
            Iconos.clock, stringResource(R.string.ia_ocupado),
            esperaOcupado(f.retryAfter),
            acciones = reintentar,
        )
        AiFailure.SpendCap -> Respuesta(Iconos.triangleAlert, stringResource(R.string.ia_tope), stringResource(R.string.ia_tope_detalle)) {
            EnlaceFuera(stringResource(R.string.ia_ver_mi_tope), ConsolaAnthropic.LIMITES)
        }
        AiFailure.NoCredit -> Respuesta(Iconos.triangleAlert, stringResource(R.string.ia_sin_saldo), stringResource(R.string.ia_sin_saldo_pedir)) {
            BotonesIa {
                reintentar()
                EnlaceFuera(stringResource(R.string.ia_anadir_saldo), ConsolaAnthropic.SALDO)
            }
        }
        AiFailure.InvalidKey -> Respuesta(Iconos.circleAlert, stringResource(R.string.ia_ya_no_vale), stringResource(R.string.ia_ya_no_vale_detalle), error = true) {
            Boton(stringResource(R.string.ia_cambiar_la_clave), onPonerClave, tipo = TipoBoton.Contraste, icono = Iconos.key)
        }
        else -> Respuesta(Iconos.info, stringResource(R.string.ia_no_ha_salido), stringResource(R.string.ia_no_ha_salido_detalle))
    }
}

/**
 * Lo que ha dicho el servidor de la compartida (ORC-550). Ninguno bloquea: las filas, lo escrito y lo marcado se quedan, e
 * «Importar» sigue ahí. «Reintentar» solo si la IA no responde. Nunca se pasa sola a la clave propia: «Usar mi clave» se
 * toca, y solo entonces paga esa persona.
 */
@Composable
private fun RespuestaServidor(error: ErrorIa, ia: IaModel, reintentar: @Composable () -> Unit, onUsarPropia: () -> Unit) {
    val acceso = ia.conAcceso
    val renueva = diaDeMes(Dolares.renuevaLocal(error.renueva ?: acceso?.renueva ?: siguienteMes(), ia.zona()))
    val propia = @Composable { BotonPropia(AvisoServidor.de(error), ia, onUsarPropia, TipoBoton.Texto) }
    when (AvisoServidor.de(error)) {
        AvisoServidor.SesionCaducada -> Respuesta(Iconos.circleAlert, stringResource(R.string.ia_sesion_caducada), stringResource(R.string.ia_sesion_caducada_detalle), error = true)
        // Con su clave guardada el botón es «Usar mi clave», y el texto no le pide que la ponga.
        AvisoServidor.SinAcceso -> Respuesta(
            Iconos.circleAlert, stringResource(R.string.ia_ya_no_tienes_acceso),
            stringResource(if (ia.guardada) R.string.ia_ya_no_tienes_acceso_con_clave else R.string.ia_ya_no_tienes_acceso_detalle),
        ) {
            BotonPropia(AvisoServidor.SinAcceso, ia, onUsarPropia, TipoBoton.Contraste)
        }
        AvisoServidor.Apagada -> Respuesta(Iconos.info, stringResource(R.string.ia_apagada_por_ahora), stringResource(R.string.ia_apagada_por_ahora_detalle), acciones = propia)
        // Una sola frase, como en el diseño.
        AvisoServidor.QuedaPoco -> {
            val queda = error.quedaCentimos ?: 0
            Respuesta(
                Iconos.triangleAlert, stringResource(R.string.ia_queda_poco, Dolares.texto(queda), renueva), "",
                leido = LeidoIa.quedaPoco(textosIa(), queda, renueva), acciones = propia,
            )
        }
        AvisoServidor.LimitePersona -> {
            val tope = error.topeCentimos ?: acceso?.topeCentimos ?: Dolares.TOPE_INICIAL
            Respuesta(
                Iconos.triangleAlert, stringResource(R.string.ia_limite_persona),
                stringResource(R.string.ia_limite_persona_detalle, Dolares.texto(tope, sinCentimosSiEnteros = true), renueva),
                leido = LeidoIa.limitePersona(textosIa(), tope, renueva), acciones = propia,
            )
        }
        AvisoServidor.LimiteTotal -> Respuesta(Iconos.triangleAlert, stringResource(R.string.ia_limite_total), stringResource(R.string.ia_limite_total_detalle, renueva), acciones = propia)
        // Tras esperar varias veces lo que pedía el servidor, o sin poder comprobar el límite: no se ha llamado a Anthropic.
        AvisoServidor.NoResponde -> Respuesta(Iconos.wifiOff, stringResource(R.string.ia_no_responde), stringResource(R.string.ia_no_responde_detalle), error = true, acciones = reintentar)
        AvisoServidor.NoHaSalido -> Respuesta(Iconos.info, stringResource(R.string.ia_no_ha_salido), stringResource(R.string.ia_no_ha_salido_detalle))
    }
}

/**
 * Los cortes del servidor en los que «Reintentar» no serviría (TEXTOS.md, «Cuándo hay "Reintentar"»): solo queda la
 * clave propia. Nulo en los demás.
 */
internal fun sinReintentar(fallo: FalloIa?): AvisoServidor? = (fallo as? FalloIa.DelServidor)?.let { AvisoServidor.de(it.error) }
    ?.takeIf { it in setOf(AvisoServidor.SinAcceso, AvisoServidor.Apagada, AvisoServidor.LimitePersona, AvisoServidor.QuedaPoco, AvisoServidor.LimiteTotal) }

/**
 * Lo que dice el botón de la clave propia tras [aviso] (TEXTOS.md): con su clave guardada, «Usar mi clave»; sin ella,
 * «Poner mi clave» si ya no tiene acceso y «Usar mi propia clave» en los demás.
 */
internal fun textoPropia(aviso: AvisoServidor, guardada: Boolean): Int = when {
    guardada -> R.string.ia_usar_mi_clave
    aviso == AvisoServidor.SinAcceso -> R.string.ia_poner_mi_clave
    else -> R.string.ia_usar_mi_propia_clave
}

@Composable
private fun BotonPropia(aviso: AvisoServidor, ia: IaModel, onUsarPropia: () -> Unit, tipo: TipoBoton) = Boton(
    stringResource(textoPropia(aviso, ia.guardada)), onUsarPropia, tipo = tipo,
    icono = if (tipo == TipoBoton.Texto) null else Iconos.key,
)

/** El día 1 del mes que viene en UTC, por si el servidor no dice cuándo se renueva. */
private fun siguienteMes(): java.time.Instant = java.time.YearMonth.now(java.time.ZoneOffset.UTC).plusMonths(1).atDay(1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant()

/**
 * «Antes de enviar nada»: sale la primera vez, después de escribir y antes de enviar. «Ahora no» cierra y deja lo
 * escrito; se retira en «Ajustes › IA». Con [servidor], el de la compartida (ORC-550), que es otro permiso.
 */
@Composable
internal fun BoxScope.HojaPermiso(filas: Int, onEnviar: () -> Unit, onDismiss: () -> Unit, servidor: Boolean = false, esDueno: Boolean = false) = Hoja(stringResource(R.string.ia_antes_de_enviar), onDismiss) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Por el servidor las filas pasan por otro sitio: se pregunta otra vez, aunque ya dijera que sí con su clave.
        Text(stringResource(if (servidor) R.string.ia_para_buscar_servidor else R.string.ia_para_buscar), style = StmType.cuerpo, color = Stm.tokens.texto)
        LoQueSale(Iconos.list, pluralStringResource(R.plurals.ia_las_n_filas, filas, filas), stringResource(R.string.ia_filas_tapadas))
        LineaFila(0.dp)
        LoQueSale(Iconos.pencil, stringResource(R.string.ia_lo_que_has_escrito), stringResource(R.string.ia_tu_peticion))
        AvisoIa(Iconos.info, stringResource(R.string.ia_nombres), stringResource(R.string.ia_nombres_detalle))
        Ayuda(stringResource(if (servidor) R.string.ia_no_se_envian_servidor else R.string.ia_no_se_envian), Iconos.lock)
        // Al dueño no: nadie le ha dado acceso.
        if (servidor && !esDueno) Ayuda(stringResource(R.string.ia_quien_te_ha_dado), Iconos.eye)
        Text(stringResource(R.string.ia_se_pregunta_una_vez), style = StmType.detalle, color = Stm.tokens.texto2)
        DosBotones(stringResource(R.string.ia_ahora_no), onDismiss, stringResource(R.string.ia_enviar), TipoBoton.Primario, onEnviar)
    }
}

@Composable
private fun LoQueSale(icono: Icono, titulo: String, detalle: String) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp)) {
    StmIcon(icono, Stm.tokens.texto, size = 20.dp)
    Column(Modifier.weight(1f)) {
        Text(titulo, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
        Text(detalle, style = StmType.detalle, color = Stm.tokens.texto2)
    }
}

/**
 * Un botón y un enlace de la IA: a la par si caben y, si no, el segundo debajo; con la letra grande, uno debajo del
 * otro (captura 75). Nunca se parte una palabra.
 */
@Composable
private fun BotonesIa(contenido: @Composable () -> Unit) {
    if (letraGrande()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { contenido() }
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { contenido() }
    }
}

/** Dos botones a la par; apilados ([DosBotones]), el de [si] encima. */
@Composable
private fun DosBotones(no: String, onNo: () -> Unit, si: String, tipoSi: TipoBoton, onSi: () -> Unit) = DosBotones(
    Modifier.fillMaxWidth(),
    { Boton(no, onNo, it, if (tipoSi == TipoBoton.Primario) TipoBoton.Secundario else TipoBoton.Destructivo) },
    { Boton(si, onSi, it, tipoSi) },
    alReves = true,
)

/** «Propuesta de la IA»: cuántos pagos crea y en cuántas filas, «Pedir otra cosa» y «Deshacer todo». */
@Composable
internal fun ResumenPropuesta(
    p: Propuesta,
    sinMirar: EstadoIa.Parcial?,
    ia: IaModel,
    onPedirOtra: () -> Unit,
    onDeshacer: () -> Unit,
    onReintentar: () -> Unit = {},
    onUsarPropia: () -> Unit = {},
) {
    val t = Stm.tokens
    Column(
        Modifier.fillMaxWidth().clip(StmShapes.tarjeta).background(t.lima).padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            StmIcon(Iconos.sparkles, t.sobreLima, size = 20.dp)
            Text(stringResource(R.string.ia_propuesta), style = StmType.detalleFuerte, color = t.sobreLima)
        }
        val pagos = p.creados.size
        val filas = p.filasDePagos
        Text(
            if (pagos == 0) {
                stringResource(R.string.ia_ningun_pago_nuevo)
            } else {
                stringResource(R.string.ia_pagos_en_filas, pluralStringResource(R.plurals.ia_n_pagos, pagos, pagos), pluralStringResource(R.plurals.ia_en_n_filas, filas, filas))
            },
            Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
            style = StmType.encabezado, color = t.sobreLima,
        )
        val sueltos = p.impuestosSueltos
        Text(
            if (sueltos > 0) {
                // Sin pagos: «Hay 1 impuesto suelto.»; con pagos, detrás del título: «Y 1 impuesto suelto.»
                val frase = if (pagos == 0) R.plurals.ia_hay_impuestos_sueltos else R.plurals.ia_impuestos_sueltos
                stringResource(R.string.ia_dos_frases, pluralStringResource(frase, sueltos, sueltos), stringResource(R.string.ia_nada_se_guarda))
            } else {
                stringResource(R.string.ia_nada_se_guarda)
            },
            style = StmType.detalle, color = t.sobreLima,
        )
        if (sinMirar != null) {
            Text(
                pluralStringResource(R.plurals.ia_sin_mirar, sinMirar.sinMirar.size, sinMirar.sinMirar.size),
                style = StmType.detalle, color = t.sobreLima,
            )
            // Las dos mandan solo las filas que faltan: lo ya mirado no se paga otra vez. Tras un límite, la IA apagada o
            // sin acceso, «Reintentar» no serviría: sale la clave propia.
            val aviso = sinReintentar(sinMirar.fallo)
            if (aviso != null) {
                BotonPropia(aviso, ia, onUsarPropia, TipoBoton.Contraste)
            } else {
                Boton(stringResource(R.string.comun_reintentar), onReintentar, tipo = TipoBoton.Contraste, icono = Iconos.rotateCw)
            }
        }
        Box(Modifier.padding(top = 4.dp)) {
            BotonesIa {
                Boton(stringResource(R.string.ia_pedir_otra), onPedirOtra, tipo = TipoBoton.Contraste)
                // Apilado, el texto empieza donde «Pedir otra cosa»: se quita el relleno de 20 dp del botón de texto.
                Boton(stringResource(R.string.ia_deshacer_todo), onDeshacer, if (letraGrande()) Modifier.offset(x = (-20).dp) else Modifier, TipoBoton.Texto)
            }
        }
    }
}

/** Los pagos de la propuesta por tipo, y debajo los dudosos. */
@Composable
internal fun PagosPropuestos(p: Propuesta, filas: Map<Int, CsvImportRow>, onMarca: (PagoPropuesto, Boolean) -> Unit, onAbre: (PagoPropuesto) -> Unit) {
    val claros = p.pagos.filter { !it.dudoso }
    listOf(
        ImportPaymentKind.Subscription to R.string.suscripciones_suscripciones,
        ImportPaymentKind.Recurring to R.string.ia_pagos_recurrentes,
        ImportPaymentKind.Tax to R.string.ia_impuestos,
    ).forEach { (tipo, titulo) ->
        val estos = claros.filter { it.tipo == tipo }
        if (estos.isNotEmpty()) GrupoPagos(stringResource(titulo), null, estos, filas, onMarca, onAbre)
    }
    val dudosos = p.pagos.filter { it.dudoso }
    if (dudosos.isNotEmpty()) {
        val n = dudosos.sumOf { it.lineas.size }
        GrupoPagos(stringResource(R.string.ia_no_lo_tengo_claro), pluralStringResource(R.plurals.ia_n_filas, n, n), dudosos, filas, onMarca, onAbre) {
            Text(stringResource(R.string.ia_sin_marcar), Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = StmType.detalle, color = Stm.tokens.texto2)
        }
    }
}

@Composable
private fun GrupoPagos(
    titulo: String,
    cuenta: String?,
    pagos: List<PagoPropuesto>,
    filas: Map<Int, CsvImportRow>,
    onMarca: (PagoPropuesto, Boolean) -> Unit,
    onAbre: (PagoPropuesto) -> Unit,
    pie: (@Composable () -> Unit)? = null,
) = StmCard(padding = 0.dp) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(titulo, Modifier.weight(1f).semantics { heading() }, style = StmType.cabecera, color = Stm.tokens.texto)
        if (cuenta != null) Text(cuenta, style = StmType.detalle, color = Stm.tokens.texto2)
    }
    pagos.forEachIndexed { i, pago ->
        if (i > 0) LineaFila()
        FilaPago(pago, filas, onMarca, onAbre)
    }
    if (pie != null) {
        LineaFila()
        pie()
    }
}

/** Un pago: su marca, nombre, cada cuánto y cuántas filas, el importe y quién lo ha marcado. «›» abre su hoja. */
@Composable
private fun FilaPago(p: PagoPropuesto, filas: Map<Int, CsvImportRow>, onMarca: (PagoPropuesto, Boolean) -> Unit, onAbre: (PagoPropuesto) -> Unit) {
    val grande = letraGrande()
    val detalle = detallePago(p)
    // Apilada (letra grande), la marca y «›» van arriba, a la altura de la primera línea, como en el diseño.
    val alto = if (grande) Alignment.Top else Alignment.CenterVertically
    Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = alto) {
        Row(
            Modifier.weight(1f).heightIn(min = 60.dp)
                .let { if (p.grupo.existing) it else it.tapToggle(p.marcado, Role.Checkbox) { si -> onMarca(p, si) } }
                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            Arrangement.spacedBy(10.dp), alto,
        ) {
            if (p.grupo.existing) {
                Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) { StmIcon(Iconos.calendarCheck, Stm.tokens.texto2, size = 22.dp) }
            } else {
                MarcaElegido(p.marcado)
            }
            Column(Modifier.weight(1f)) {
                Text(p.grupo.name, style = StmType.cuerpoFuerte, color = Stm.tokens.texto, maxLines = if (grande) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
                Text(detalle, style = StmType.detalle, color = Stm.tokens.texto2)
                if (grande) {
                    Importe(-p.grupo.amountMinor)
                    QuienMarca(p)
                }
            }
            if (!grande) {
                Column(horizontalAlignment = Alignment.End) {
                    Importe(-p.grupo.amountMinor)
                    QuienMarca(p)
                }
            }
        }
        BotonIcono(Iconos.chevronRight, stringResource(R.string.importar_csv_opciones_de, p.grupo.name), { onAbre(p) }, tipo = TipoBoton.Texto)
    }
}

/** «IA» con el destello o «Tú» con la persona. */
@Composable
private fun QuienMarca(p: PagoPropuesto) {
    if (p.grupo.existing) return
    val lee = stringResource(if (p.tuyo) R.string.ia_marca_tu_lee else R.string.ia_marca_ia_lee)
    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = lee }, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        StmIcon(if (p.tuyo) Iconos.user else Iconos.sparkles, Stm.tokens.texto2, size = 14.dp)
        Text(stringResource(if (p.tuyo) R.string.ia_marca_tu else R.string.ia_marca_ia), style = StmType.detalle, color = Stm.tokens.texto2)
    }
}

@Composable
private fun detallePago(p: PagoPropuesto): String {
    val n = p.lineas.size
    val cuantas = pluralStringResource(R.plurals.ia_n_filas, n, n)
    val f = p.frecuencia
    return when {
        p.dudoso -> stringResource(R.string.ia_frase_y_detalle, cuantas, motivo(p, enHoja = false))
        p.grupo.existing -> stringResource(R.string.ia_ya_lo_tienes, cuantas)
        f == null -> stringResource(R.string.ia_una_vez_categoria)
        p.preguntaFrecuencia -> stringResource(R.string.ia_solo_una_fila, f.title)
        else -> stringResource(R.string.ia_frecuencia_filas, f.title, cuantas)
    }
}

/** Por qué es dudoso. En la hoja sale arriba, en lugar de la razón. */
@Composable
private fun motivo(p: PagoPropuesto, enHoja: Boolean): String = when (p.grupo.doubt) {
    ProposalDoubt.Irregular -> stringResource(R.string.ia_motivo_irregular)
    ProposalDoubt.NameClash -> stringResource(R.string.ia_motivo_nombre)
    ProposalDoubt.OtherNumbers -> stringResource(if (enHoja) R.string.ia_motivo_numeros_hoja else R.string.ia_motivo_numeros)
    ProposalDoubt.ExistingOtherNumber -> stringResource(R.string.ia_motivo_existe_otro_numero, p.grupo.existingName.orEmpty())
    ProposalDoubt.ExistingUnclear -> stringResource(R.string.ia_motivo_existe_cual, p.grupo.existingName.orEmpty())
    ProposalDoubt.LowConfidence, null -> stringResource(if (p.lineas.size == 1) R.string.ia_motivo_suelta else R.string.ia_motivo_baja)
}

/** Por qué la app los ha juntado. La calcula la app con las filas; no la escribe la IA. */
@Composable
private fun razon(p: PagoPropuesto): String {
    val r = p.grupo.reason
    if (p.lineas.size == 1) return stringResource(R.string.ia_razon_una)
    val dia = r.dayOfMonth?.takeIf { p.frecuencia?.unit == RecurrenceUnit.Month && p.frecuencia.every == 1 }
    return when {
        r.sameConcept && r.sameAmount && dia != null -> stringResource(R.string.ia_razon_concepto_importe_dia, dia)
        r.sameConcept && r.sameAmount -> stringResource(R.string.ia_razon_concepto_importe)
        r.sameConcept && dia != null -> stringResource(R.string.ia_razon_concepto_dia, dia)
        r.sameConcept -> stringResource(R.string.ia_razon_concepto)
        r.sameAmount && dia != null -> stringResource(R.string.ia_razon_importe_dia, dia)
        r.sameAmount -> stringResource(R.string.ia_razon_importe)
        dia != null -> stringResource(R.string.ia_razon_recibo_dia, dia)
        else -> stringResource(R.string.ia_razon_recibo)
    }
}

/**
 * La hoja de un pago: qué es, cada cuánto, su categoría y sus filas. «Listo» lo deja marcado (y, si era dudoso, ya no
 * lo es); «Quitar» lo saca de la propuesta y sus filas se importan como movimientos normales.
 */
@Composable
internal fun BoxScope.HojaPago(
    p: PagoPropuesto,
    filas: Map<Int, CsvImportRow>,
    revision: CsvRowReview,
    onRevision: (CsvRowReview) -> Unit,
    finance: FinanceModel,
    onCambia: ((PagoPropuesto) -> PagoPropuesto) -> Unit,
    onQuitar: () -> Unit,
    onDismiss: () -> Unit,
) {
    var selector by remember { mutableStateOf<String?>(null) }
    val ultima = filas[p.lineas.last()]?.draft?.let { revision.apply(it, p.lineas.last()) }
    val sinCategoria = stringResource(R.string.comun_sin_categoria)
    // El pago recuerda la categoría de antes: quitarlo o «Deshacer todo» la devuelve.
    fun ponCategoria(id: String?) {
        val (pago, nueva) = p.conCategoria(id, revision)
        onRevision(nueva)
        onCambia { pago }
    }
    val unaVez = stringResource(R.string.ia_una_vez)
    when (selector) {
        "frecuencia" -> HojaElegir(
            stringResource(R.string.ia_se_repite),
            (if (p.tipo == ImportPaymentKind.Tax) listOf(Eleccion(unaVez, p.frecuencia == null) { onCambia { it.conFrecuencia(null) } }) else emptyList()) +
                Recurrence.Common.map { r -> Eleccion(r.title, p.frecuencia == r && !p.preguntaFrecuencia) { onCambia { it.conFrecuencia(r) } } },
        ) { selector = null }
        "categoria" -> HojaElegir(
            stringResource(R.string.comun_categoria),
            listOf(Eleccion(sinCategoria, ultima?.categoryId == null) { ponCategoria(null) }) +
                finance.categories(CategoryKind.Expense).map { c ->
                    Eleccion(c.name, ultima?.categoryId == c.id) { ponCategoria(c.id) }
                },
        ) { selector = null }
        else -> Hoja(
            p.grupo.name, onDismiss,
            // Con una fila, «1 fila»: no hay nada que juntar.
            if (p.lineas.size == 1) pluralStringResource(R.plurals.ia_n_filas, 1, 1) else pluralStringResource(R.plurals.ia_filas_un_pago, p.lineas.size, p.lineas.size),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    p.grupo.existing -> Ayuda(stringResource(R.string.ia_ya_lo_tienes, pluralStringResource(R.plurals.ia_n_filas, p.lineas.size, p.lineas.size)), Iconos.sparkles)
                    p.dudoso -> Ayuda(motivo(p, enHoja = true), Iconos.info)
                    else -> Ayuda(razon(p), Iconos.sparkles)
                }
                if (!p.grupo.existing) {
                    Text(stringResource(R.string.ia_que_es), Modifier.semantics { heading() }, style = StmType.detalleFuerte, color = Stm.tokens.texto)
                    ChipRow {
                        listOf(
                            ImportPaymentKind.Subscription to R.string.ia_suscripcion,
                            ImportPaymentKind.Recurring to R.string.ia_pago_recurrente,
                            ImportPaymentKind.Tax to R.string.ia_impuesto,
                        ).forEach { (tipo, nombre) -> Chip(stringResource(nombre), p.tipo == tipo, { onCambia { it.conTipo(tipo) } }) }
                    }
                    Filas(
                        0.dp,
                        { FilaElegir(stringResource(R.string.ia_se_repite), p.frecuencia?.title ?: unaVez, lado = 0.dp) { selector = "frecuencia" } },
                        if (p.tipo == ImportPaymentKind.Tax) null else ({
                            FilaElegir(stringResource(R.string.comun_categoria), finance.category(ultima?.categoryId)?.name ?: sinCategoria, lado = 0.dp) { selector = "categoria" }
                        }),
                    )
                }
                Text(stringResource(R.string.ia_filas_de_este_pago), Modifier.semantics { heading() }, style = StmType.detalleFuerte, color = Stm.tokens.texto)
                Column {
                    p.lineas.reversed().forEachIndexed { i, linea ->
                        val d = filas[linea]?.draft ?: return@forEachIndexed
                        if (i > 0) LineaFila(0.dp)
                        AlLadoODebajo(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {},
                            nombre = { Text(Fechas.corto(d.bookedOn), style = StmType.cuerpo, color = Stm.tokens.texto) },
                            valor = { Importe(d.amountMinor) },
                        )
                    }
                }
                DosBotones(stringResource(R.string.ia_quitar), onQuitar, stringResource(R.string.ia_listo), TipoBoton.Primario) {
                    if (!p.grupo.existing && (p.dudoso || !p.marcado)) onCambia { it.copy(marcado = true, dudoso = false, tuyo = true) }
                    onDismiss()
                }
            }
        }
    }
}
