package com.savethemoney.android.ui.movimiento

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.resultado
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Dónde se pone la ficha respecto a una cifra: encima, por su derecha o su izquierda; al lado, si es grande; o en el centro de un dibujo. */
enum class Lado { Derecha, Izquierda, AlLado, Centro }

/** Un extremo del viaje: la [clave] de un [sitioDelDinero] y cómo se pone la ficha en él. */
class Parada(val clave: String, val lado: Lado = Lado.Derecha)

/** La esquina de una ficha de [ficha] píxeles junto a [cifra], sin salirse de [ancho]. [dp]: los píxeles de uno. */
internal fun esquinaDeFicha(cifra: Rect, ficha: IntSize, ancho: Int, lado: Lado, dp: Float): Offset {
    val x = when (lado) {
        // 12 es el relleno de la ficha: así su importe cae justo encima del otro.
        Lado.Derecha -> cifra.right - ficha.width + 12 * dp
        Lado.Izquierda -> cifra.left - 12 * dp
        Lado.AlLado -> cifra.right + 10 * dp
        Lado.Centro -> cifra.center.x - ficha.width / 2f
    }
    val margen = 4 * dp
    val tope = ancho - ficha.width - if (lado == Lado.AlLado) 12 * dp else margen
    return Offset(x.coerceAtMost(tope).coerceAtLeast(margen), cifra.center.y - ficha.height / 2f)
}

/** Una ficha en el aire. */
internal class Ficha(val importe: Long, val neutro: Boolean, val sale: Rect, val llega: Rect, val desde: Lado, val hasta: Lado) {
    /** 0, donde sale; 1, donde llega. */
    val camino = Animatable(0f)
    val tinta = Animatable(0f)
    val escala = Animatable(1f)
}

/**
 * El dinero que se ve moverse: una ficha negra con el importe va de la cifra que lo pierde a la que lo recibe, y las cifras cambian
 * al llegar. Si uno de los dos sitios no está a la vista no hay viaje. Sin movimiento, la ficha sale quieta junto a la cifra que
 * recibe. No se lee: lo que ha pasado lo dice el aviso.
 */
@Stable
class Dinero {
    private val sitios = HashMap<String, LayoutCoordinates>()
    internal var fichas by mutableStateOf(emptyList<Ficha>())
        private set

    internal fun pon(clave: String, donde: LayoutCoordinates) {
        sitios[clave] = donde
    }

    /** Solo si es el suyo: al cambiar de pantalla, el de la nueva puede haber llegado antes de irse este. */
    internal fun quita(clave: String, donde: LayoutCoordinates?) {
        if (sitios[clave] === donde) sitios.remove(clave)
    }

    private fun donde(clave: String): Rect? = sitios[clave]?.takeIf { it.isAttached }?.boundsInRoot()?.takeIf { !it.isEmpty }

    /** Ya está guardado: el viaje entero. [alLlegar] cambia las cifras. [neutro], si no es gasto ni ingreso. */
    suspend fun viaja(importe: Long, de: Parada, a: Parada, neutro: Boolean = false, alLlegar: () -> Unit) {
        val hecho = conFicha(importe, de, a, neutro) { ficha ->
            ficha.ve()
            if (sinMovimiento()) delay(LECTURA_MS)
            alLlegar()
        }
        if (!hecho) alLlegar()
    }

    /**
     * Un solo toque: la ficha sale ya y espera en el aire a que acabe [guarda]. Entonces baja y [alLlegar] cambia las cifras. Si no se
     * guarda, vuelve a donde salió y el error sigue su camino.
     */
    suspend fun <T> lleva(importe: Long, de: Parada, a: Parada, neutro: Boolean = false, guarda: suspend () -> T, alLlegar: (T) -> Unit) {
        val hecho = conFicha(importe, de, a, neutro) { ficha ->
            val guardado = coroutineScope {
                launch {
                    ficha.ve()
                    if (sinMovimiento()) delay(LECTURA_MS)
                }
                resultado { guarda() }
            }
            if (guardado.isFailure && !sinMovimiento()) ficha.camino.animateTo(0f, Movimiento.reacomodo())
            alLlegar(guardado.getOrThrow())
        }
        if (!hecho) alLlegar(guarda())
    }

    /** Falso, y sin hacer nada, si falta uno de los dos sitios. Se corte donde se corte, la ficha se apaga. */
    private suspend fun conFicha(importe: Long, de: Parada, a: Parada, neutro: Boolean, viaje: suspend (Ficha) -> Unit): Boolean {
        val ficha = Ficha(importe, neutro, donde(de.clave) ?: return false, donde(a.clave) ?: return false, de.lado, a.lado)
        fichas = fichas + ficha
        try {
            viaje(ficha)
        } finally {
            withContext(NonCancellable) {
                coroutineScope {
                    launch { ficha.escala.recorre(if (sinMovimiento()) 1f else 0.9f, Movimiento.rapido()) }
                    ficha.tinta.funde(0f, Movimiento.rapido())
                }
                fichas = fichas - ficha
            }
        }
        return true
    }

    private suspend fun Ficha.ve() {
        if (sinMovimiento()) {
            camino.snapTo(1f)
            tinta.funde(1f, Movimiento.rapido())
            return
        }
        escala.snapTo(0.8f)
        coroutineScope {
            launch { escala.animateTo(1f, Movimiento.rapido()) }
            tinta.animateTo(1f, Movimiento.rapido())
        }
        camino.animateTo(1f, Movimiento.reacomodo())
    }

    private companion object {
        /** Sin viaje, hace falta tiempo para leerla. */
        const val LECTURA_MS = 500L
    }
}

/** Nulo donde no hay [CapaDinero]: entonces no viaja nada. */
val LocalDinero = staticCompositionLocalOf<Dinero?> { null }

private class Sitio {
    var donde: LayoutCoordinates? = null
}

/** Una cifra, o un dibujo, de donde puede salir o a donde puede llegar dinero. */
@Composable
fun Modifier.sitioDelDinero(clave: String): Modifier {
    val dinero = LocalDinero.current ?: return this
    val sitio = remember(dinero, clave) { Sitio() }
    DisposableEffect(sitio) { onDispose { dinero.quita(clave, sitio.donde) } }
    return onGloballyPositioned {
        sitio.donde = it
        dinero.pon(clave, it)
    }
}

/** Las fichas en el aire, por encima de toda la app. No recoge toques. */
@Composable
fun CapaDinero(dinero: Dinero) {
    var capa by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { capa = it }.clearAndSetSemantics {}) {
        dinero.fichas.forEach { ficha ->
            key(ficha) {
                Box(
                    Modifier.layout { medible, limites ->
                        val pieza = medible.measure(Constraints())
                        val dp = density
                        layout(limites.maxWidth, limites.maxHeight) {
                            val origen = capa?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero
                            val medida = IntSize(pieza.width, pieza.height)
                            val sale = esquinaDeFicha(ficha.sale.translate(-origen), medida, limites.maxWidth, ficha.desde, dp)
                            val llega = esquinaDeFicha(ficha.llega.translate(-origen), medida, limites.maxWidth, ficha.hasta, dp)
                            pieza.place(lerp(sale, llega, ficha.camino.value).round())
                        }
                    },
                ) { PintaFicha(ficha) }
            }
        }
    }
}

@Composable
private fun PintaFicha(ficha: Ficha) {
    val t = Stm.tokens
    Box(
        Modifier.graphicsLayer {
            alpha = ficha.tinta.value
            scaleX = ficha.escala.value
            scaleY = ficha.escala.value
        }
            .shadow(8.dp, StmShapes.completo, ambientColor = t.sombraFuerte, spotColor = t.sombraFuerte).background(t.contraste, StmShapes.completo)
            .heightIn(min = 36.dp).padding(horizontal = 12.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Con los importes ocultos, los dos salen con puntos.
        if (ficha.neutro) Text(Money.format(ficha.importe), style = StmType.cuerpoFuerte, color = t.sobreContraste, maxLines = 1) else Importe(ficha.importe, contraste = true)
    }
}
