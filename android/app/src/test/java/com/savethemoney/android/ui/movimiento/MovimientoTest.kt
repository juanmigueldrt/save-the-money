package com.savethemoney.android.ui.movimiento

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Lo que las piezas de movimiento deciden sin pantalla. */
class MovimientoTest {
    private fun ms(spec: FiniteAnimationSpec<Float>) = (spec as TweenSpec<Float>).durationMillis

    /** El freno de la tabla, a partir de lo que se le da a Compose. */
    private fun freno(spec: FiniteAnimationSpec<Float>) = (spec as SpringSpec<Float>).let { 2 * it.dampingRatio * Math.sqrt(it.stiffness.toDouble()) }

    @Test
    fun lasDuracionesSonLasDeLaTabla() {
        assertEquals(listOf(100, 160, 240, 600), listOf(ms(Movimiento.toque()), ms(Movimiento.rapido()), ms(Movimiento.normal()), ms(Movimiento.grafico())))
        assertEquals(27.0, freno(Movimiento.soltar()), 0.01)
        assertEquals(30.0, freno(Movimiento.reacomodo()), 0.01)
        assertEquals(32.0, freno(Movimiento.levantar()), 0.01)
        assertEquals(100, ms(Movimiento.fundido()))
    }

    // La primera vez del día.

    private var guardado: String? = null
    private val primera = PrimeraVez({ guardado }) { guardado = it }
    private val hoy = LocalDate.of(2026, 12, 24)

    @Test
    fun cadaGraficoEntraUnaVezAlDia() {
        assertTrue(primera.falta("saldo", hoy))
        primera.apunta("saldo", hoy)
        assertFalse(primera.falta("saldo", hoy))
        assertTrue("los demás no han entrado", primera.falta("comparar", hoy))
        primera.apunta("comparar", hoy)
        assertFalse(primera.falta("saldo", hoy))
        assertFalse(primera.falta("comparar", hoy))
    }

    @Test
    fun alCambiarDeDiaVuelvenAEntrarTodos() {
        primera.apunta("saldo", hoy)
        val manana = hoy.plusDays(1)
        assertTrue(primera.falta("saldo", manana))
        primera.apunta("comparar", manana)
        assertTrue("lo de ayer no se guarda", primera.falta("saldo", manana))
        assertFalse(primera.falta("comparar", manana))
    }

    @Test
    fun apuntarDosVecesNoLoRepite() {
        primera.apunta("saldo", hoy)
        val antes = guardado
        primera.apunta("saldo", hoy)
        assertEquals(antes, guardado)
    }

    @Test
    fun loQueNoSeEntiendeEsComoSiNoHubieraEntradoNada() {
        guardado = "otra cosa"
        assertTrue(primera.falta("saldo", hoy))
    }

    @Test
    fun loQueEsDeUnaCosaEntraUnaVezPorCadaUnaYNoSeGuarda() {
        primera.apunta("cuenta", hoy, "a")
        assertFalse(primera.falta("cuenta", hoy, "a"))
        assertTrue("la segunda cuenta también entra", primera.falta("cuenta", hoy, "b"))
        assertTrue("una meta con el mismo id no es la cuenta", primera.falta("meta", hoy, "a"))
        assertNull("los ids no se guardan", guardado)
        assertTrue(primera.falta("cuenta", hoy.plusDays(1), "a"))
    }

    @Test
    fun alCerrarSesionSeOlvidaTodo() {
        primera.apunta("saldo", hoy)
        primera.apunta("cuenta", hoy, "a")
        primera.olvida()
        assertTrue(primera.falta("saldo", hoy))
        assertTrue(primera.falta("cuenta", hoy, "a"))
    }

    /** Con «Quitar animaciones» el gráfico solo se funde. Aquí están quitadas: ver el `ValueAnimator` de pruebas. */
    @Test
    fun siElBloqueoCortaElFundidoAlVolverTermina() = runBlocking {
        assertTrue(sinMovimiento())
        val reloj = BroadcastFrameClock()
        var ahora = 0L
        suspend fun pasa(fotogramas: Int) = repeat(fotogramas) {
            repeat(5) { yield() }
            ahora += 16_000_000
            reloj.sendFrame(ahora)
            repeat(5) { yield() }
        }
        val entrada = Entrada(falta = true, Movimiento.GRAFICO_MS, Movimiento.curvaGrafico)
        assertEquals("aún no ha entrado", 0f, entrada.tinta, 0f)
        val corta = launch(reloj) { entrada.entra(3) }
        pasa(4)
        assertTrue("a medias: ${entrada.tinta}", entrada.tinta > 0f && entrada.tinta < 1f)
        corta.cancelAndJoin()
        val sigue = launch(reloj) { entrada.entra(3) }
        pasa(12)
        assertTrue(sigue.isCompleted)
        assertEquals(1f, entrada.tinta, 0f)
        assertEquals(1f, entrada.crece(2), 0f)
    }

    // Una pieza detrás de otra.

    @Test
    fun cadaPiezaEmpieza40MsDespues() {
        fun avance(i: Int, ms: Float) = avanceDePieza(i, ms, Movimiento.GRAFICO_MS, Movimiento.curvaGrafico)
        assertEquals(0f, avance(1, 40f), 0f)
        assertTrue(avance(1, 60f) > 0f)
        assertEquals("todas hacen lo mismo, con su retraso", avance(0, 200f), avance(3, 320f), 0.0001f)
        assertEquals(1f, avance(3, 720f), 0f)
        assertEquals(1f, avance(0, 5_000f), 0f)
    }

    // La ficha del dinero, de 100 × 36 en una pantalla de 360.

    private val ficha = IntSize(100, 36)
    private fun esquina(cifra: Rect, lado: Lado, dp: Float = 1f) = esquinaDeFicha(cifra, ficha, 360, lado, dp)

    @Test
    fun laFichaCaeConSuImporteEncimaDelOtro() {
        val cifra = Rect(200f, 100f, 280f, 120f)
        assertEquals(Offset(192f, 92f), esquina(cifra, Lado.Derecha))
        assertEquals(Offset(188f, 92f), esquina(cifra, Lado.Izquierda))
        assertEquals(Offset(190f, 92f), esquina(cifra, Lado.Centro))
        assertEquals(Offset(130f, 92f), esquina(Rect(40f, 100f, 120f, 120f), Lado.AlLado))
    }

    @Test
    fun laFichaNoSeSaleDeLaPantalla() {
        assertEquals(256f, esquina(Rect(300f, 0f, 358f, 20f), Lado.Derecha).x, 0f)
        assertEquals(4f, esquina(Rect(2f, 0f, 40f, 20f), Lado.Izquierda).x, 0f)
        assertEquals("al lado de una cifra ancha deja más margen", 248f, esquina(Rect(16f, 0f, 340f, 40f), Lado.AlLado).x, 0f)
        assertEquals("los márgenes van en dp", 252f, esquina(Rect(300f, 0f, 358f, 20f), Lado.Derecha, dp = 2f).x, 0f)
    }
}
