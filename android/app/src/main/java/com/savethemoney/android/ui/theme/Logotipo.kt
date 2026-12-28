package com.savethemoney.android.ui.theme

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R

/** Letras del logotipo: las de la guía de marca, no `texto`. */
private val LetrasSobreClaro = Color(0xFF141414)
private val LetrasSobreOscuro = Color(0xFFFFFFFF)

/** El dibujo del logotipo con estos colores. La moneda es `moneda`: no cambia con la pareja de colores. */
internal fun logotipoVector(letras: Color, moneda: Color): ImageVector = ImageVector.Builder(
    "Logotipo", LogotipoTrazos.ANCHO.dp, LogotipoTrazos.ALTO.dp, LogotipoTrazos.ANCHO, LogotipoTrazos.ALTO,
).apply {
    group(scaleX = LogotipoTrazos.ESCALA, scaleY = LogotipoTrazos.ESCALA) {
        LogotipoTrazos.trazos.forEach {
            group(translationX = it.x, translationY = it.y) {
                addPath(addPathNodes(it.datos), fill = SolidColor(if (it.moneda) moneda else letras))
            }
        }
    }
}.build()

/**
 * «Save the Money» en una línea, como dibujo: el nombre ya no se escribe en Inter ni lleva el icono al lado.
 * Lo lee el lector de pantalla como el nombre de la app. La guía pide al menos 140 de ancho: con 16 de alto mide 187.
 */
@Composable
fun Logotipo(modifier: Modifier = Modifier, alto: Dp = 16.dp) {
    val t = Stm.tokens
    val letras = if (t.fondo.luminance() < 0.5f) LetrasSobreOscuro else LetrasSobreClaro
    val vector = remember(letras, t.moneda) { logotipoVector(letras, t.moneda) }
    Image(
        rememberVectorPainter(vector), stringResource(R.string.app_name),
        modifier.height(alto).aspectRatio(LogotipoTrazos.ANCHO / LogotipoTrazos.ALTO),
    )
}
