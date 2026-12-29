package com.savethemoney.android.ui.screens

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.savethemoney.android.R
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.HouseholdInvite
import com.savethemoney.android.data.InviteCode
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.DosBotones
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.LeeAlCambiar
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.resultado
import com.savethemoney.android.ui.theme.Brand
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.delay

/** Lo que dice «Copiado» antes de volver. */
private const val COPIADO_MS = 2000L

/** 29 Invitar: el QR y el código de una invitación, para compartirla o copiarla. */
@Composable
fun Pantalla29(nav: Nav) {
    val t = Stm.tokens
    val session = LocalSession.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val clipboard = LocalClipboardManager.current
    var intento by remember { mutableIntStateOf(0) }
    val vibra = recuerdaVibracion()
    var copias by remember { mutableIntStateOf(0) }
    var copiado by remember { mutableStateOf(false) }
    LaunchedEffect(copias) {
        if (copias == 0) return@LaunchedEffect
        copiado = true
        delay(COPIADO_MS)
        copiado = false
    }
    // Reutiliza la invitación pendiente si la hay; si no, pide una nueva al servidor.
    val carga by produceState<Result<HouseholdInvite?>?>(null, session.household?.id, intento) {
        value = null
        value = resultado { session.household?.let { h -> session.backend.pendingInvites(h.id).firstOrNull() ?: session.backend.createInvite(h.id) } }
    }
    val invitacion = carga?.getOrNull()
    val code = invitacion?.code?.let(InviteCode::parse)
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.invitar_invitar), nav::back) },
        bottomBar = if (code == null) null else ({
            DosBotones(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                { m ->
                    Boton(stringResource(R.string.invitar_compartir_enlace), {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, resources.getString(R.string.invitar_unete_a_nuestro_hogar_en_save, code.link, code.value))
                        context.startActivity(Intent.createChooser(send, resources.getString(R.string.invitar_compartir_enlace)))
                    }, m)
                },
                { m ->
                    val texto = stringResource(if (copiado) R.string.invitar_codigo_copiado else R.string.invitar_copiar_codigo)
                    LeeAlCambiar(texto.takeIf { copiado })
                    Boton(texto, {
                        clipboard.setText(AnnotatedString(code.value))
                        vibra(Vibra.Leve)
                        copias++
                    }, m, TipoBoton.Secundario, listo = copiado)
                },
            )
        }),
    ) {
        when {
            code != null -> Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                Text(stringResource(R.string.invitar_que_lo_escanee), Modifier.semantics { heading() }, style = StmType.encabezado, color = t.texto, textAlign = TextAlign.Center)
                // El QR va siempre en tinta sobre papel (igual en claro y oscuro) para que se pueda escanear.
                val lee = stringResource(R.string.invitar_qr)
                Box(Modifier.clip(StmShapes.tarjeta).background(Brand.paper).border(1.dp, t.borde, StmShapes.tarjeta).semantics { contentDescription = lee }.padding(20.dp)) { QrCode(code.link) }
                Text(codigoLegible(code.value), style = StmType.cifraEnorme, color = t.texto, textAlign = TextAlign.Center)
                invitacion?.let { caducidad(it.expiresAt) }?.let {
                    Text(stringResource(R.string.invitar_caduca_el, fechaLarga(it.toLocalDate(), resources), hora(it)), style = StmType.detalle, color = t.texto2, textAlign = TextAlign.Center)
                }
                Ayuda(stringResource(R.string.hogar_cada_persona_ve_solo), Iconos.lock)
            }
            carga == null -> CargandoLista()
            else -> EstadoPantalla(
                Iconos.circleAlert, stringResource(R.string.invitar_no_se_ha_podido),
                (carga?.exceptionOrNull() as? AppError)?.message ?: stringResource(R.string.panel_revisa_la_conexion), stringResource(R.string.comun_reintentar), Iconos.rotateCw, error = true,
            ) { intento++ }
        }
    }
}

/**
 * QR real del enlace de invitación (zxing), en tinta sobre papel. Los tres buscadores se pintan
 * redondeados como en el diseño; su geometría no cambia, así que se sigue leyendo.
 */
@Composable
private fun QrCode(text: String) {
    val matrix = remember(text) {
        QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
    }
    Canvas(Modifier.size(200.dp)) {
        val n = matrix.width
        val m = size.width / n
        for (y in 0 until n) for (x in 0 until n) {
            if (inFinder(x, y, n) || !matrix[x, y]) continue
            drawRect(Brand.ink, Offset(x * m, y * m), Size(m, m))
        }
        val far = (n - 7) * m
        listOf(Offset(0f, 0f), Offset(far, 0f), Offset(0f, far)).forEach { finder(it, m) }
    }
}

/** Buscador: anillo de 7 módulos y centro de 3, con esquinas redondeadas como en el diseño. */
private fun DrawScope.finder(at: Offset, m: Float) {
    drawRoundRect(Brand.ink, at, Size(7 * m, 7 * m), CornerRadius(2 * m))
    drawRoundRect(Brand.paper, at + Offset(m, m), Size(5 * m, 5 * m), CornerRadius(1.2f * m))
    drawRoundRect(Brand.ink, at + Offset(2 * m, 2 * m), Size(3 * m, 3 * m), CornerRadius(0.8f * m))
}

/** Zona de un buscador más su separador de un módulo. */
private fun inFinder(x: Int, y: Int, n: Int): Boolean {
    val far = n - 8
    return (x < 8 && y < 8) || (x >= far && y < 8) || (x < 8 && y >= far)
}
