package com.savethemoney.android.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Un icono del diseño con sus tres dibujos. El tamaño en pantalla decide cuál se usa: hasta 20, el de 16;
 * hasta 31, el de 24; desde 32, el de 48, que puede llevar detrás una mancha lima y la reserva que la separa del trazo.
 */
class Icono internal constructor(
    val nombre: String,
    trazo16: String,
    trazo24: String,
    trazo48: String,
    mancha48: String? = null,
    reserva48: String? = null,
) {
    private val pequeno by lazy { vector(16, trazo16) }
    private val medio by lazy { vector(24, trazo24) }
    private val grande by lazy { vector(48, trazo48) }

    /** Nulo en los signos y en los avisos, que nunca llevan mancha. */
    val mancha: ImageVector? by lazy { mancha48?.let { vector(48, it) } }
    val reserva: ImageVector? by lazy { reserva48?.let { vector(48, it) } }

    fun trazo(lado: Float): ImageVector = when {
        lado <= 20f -> pequeno
        lado < DESDE_MANCHA -> medio
        else -> grande
    }

    private fun vector(lado: Int, trazado: String): ImageVector =
        ImageVector.Builder(nombre, lado.dp, lado.dp, lado.toFloat(), lado.toFloat())
            .addPath(addPathNodes(trazado), fill = SolidColor(Color.Black)).build()

    companion object {
        /** Tamaño en dp desde el que se ve la mancha. */
        const val DESDE_MANCHA = 32f
    }
}
