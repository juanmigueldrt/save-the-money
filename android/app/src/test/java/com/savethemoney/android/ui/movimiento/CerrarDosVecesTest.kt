package com.savethemoney.android.ui.movimiento

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Atrás o Escape dos veces seguidas (ORC-532). Mientras una hoja o un diálogo se va, su velo sigue con Atrás puesto y va antes que
 * el de la pantalla: el segundo cierre no hace nada y no llega a la pantalla de debajo.
 */
class CerrarDosVecesTest {
    private object Reloj : MonotonicFrameClock {
        private var ahora = 0L

        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            delay(1)
            ahora += 16_000_000
            return onFrame(ahora)
        }
    }

    @Test
    fun unSegundoCierreMientrasSeVaNoHaceNada() = runBlocking {
        val hojas = Job()
        var cerrada = 0
        val capa = Capa(CoroutineScope(coroutineContext + Reloj + hojas), mutableStateOf<() -> Unit>({ cerrada++ }), Movimiento.normal())
        withContext(Reloj) { capa.entra() }
        capa.cierra()
        capa.cierra()
        withTimeout(5_000) { while (cerrada == 0) delay(1) }
        delay(200)
        assertEquals("quien la abrió se entera una sola vez", 1, cerrada)
        hojas.cancel()
    }
}
