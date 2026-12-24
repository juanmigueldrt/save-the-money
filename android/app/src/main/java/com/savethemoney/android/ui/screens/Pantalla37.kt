package com.savethemoney.android.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.savethemoney.android.R
import com.savethemoney.android.data.InviteCode
import com.savethemoney.android.ui.CamaraQr
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.panel.anuncia
import com.savethemoney.android.ui.theme.Brand
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.launch

/** Escanear el QR de invitación; al leerlo, vuelve a «Tu hogar» con el código escrito. */
@Composable
fun Pantalla37(nav: Nav) {
    val session = LocalSession.current
    val context = LocalContext.current
    val resources = LocalResources.current
    var permiso by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var aviso by remember { mutableStateOf<String?>(null) }
    var leido by remember { mutableStateOf(false) }
    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { concedido ->
        permiso = concedido
        if (!concedido) aviso = resources.getString(R.string.escaner_qr_sin_permiso_de_camara_no_se)
    }
    LaunchedEffect(Unit) { if (!permiso) pedir.launch(Manifest.permission.CAMERA) }
    // La cámara va sobre oscuro en los dos temas: los iconos del sistema, claros.
    val ventana = LocalActivity.current?.window
    DisposableEffect(ventana) {
        val barras = ventana?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val antes = barras?.isAppearanceLightStatusBars to barras?.isAppearanceLightNavigationBars
        barras?.isAppearanceLightStatusBars = false
        barras?.isAppearanceLightNavigationBars = false
        onDispose {
            barras?.isAppearanceLightStatusBars = antes.first == true
            barras?.isAppearanceLightNavigationBars = antes.second == true
        }
    }
    Column(
        Modifier.fillMaxSize().background(Brand.ink).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = Dimens.margenPantalla),
        Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            BotonIcono(Iconos.x, stringResource(R.string.panel_cerrar), nav::back, tipo = TipoBoton.Tarjeta)
            Text(stringResource(R.string.escaner_qr_escanear_qr), Modifier.weight(1f).semantics { heading() }, style = StmType.encabezado, color = Brand.paper)
        }
        val conCamara = permiso && aviso == null
        if (conCamara) {
            Visor {
                CamaraQr(
                    Modifier.fillMaxSize(),
                    onTexto = { texto ->
                        val codigo = InviteCode.parse(texto)
                        if (codigo != null && !leido) {
                            leido = true
                            session.pendingInvite = codigo
                            nav.back()
                        }
                    },
                    onError = { aviso = resources.getString(R.string.escaner_qr_este_dispositivo_no_tiene_camara) },
                )
            }
        }
        val texto = if (conCamara) stringResource(R.string.escaner_qr_apunta_al_qr) else aviso
        if (texto != null) Text(texto, Modifier.padding(top = if (conCamara) 0.dp else 72.dp).anuncia(texto), style = StmType.cuerpoFuerte, color = Brand.paper, textAlign = TextAlign.Center)
        Boton(stringResource(R.string.escaner_qr_escribir_el_codigo), nav::back, tipo = TipoBoton.Secundario)
    }
}

/** El hueco de la cámara, con sus cuatro esquinas marcadas. */
@Composable
private fun Visor(camara: @Composable () -> Unit) {
    val lima = Stm.tokens.lima
    Box(
        Modifier.padding(top = 48.dp).size(280.dp).drawWithContent {
            drawContent()
            val grosor = 5.dp.toPx()
            val largo = 44.dp.toPx()
            val r = 20.dp.toPx()
            val m = grosor / 2
            val esquina = Path().apply {
                moveTo(m, largo)
                lineTo(m, m + r)
                quadraticTo(m, m, m + r, m)
                lineTo(largo, m)
            }
            repeat(4) { i -> rotate(90f * i) { drawPath(esquina, lima, style = Stroke(grosor, cap = StrokeCap.Round, join = StrokeJoin.Round)) } }
        }.padding(12.dp),
    ) { camara() }
}
