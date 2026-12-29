package com.savethemoney.android.ui.graficos

import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Orbita
import com.savethemoney.android.ui.DeStringsXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** Lo que dice TalkBack de los próximos 14 días de Pagos. */
class GraficoOrbitaTest {
    private val hoy = LocalDate.of(2026, 12, 21)
    private val frases = FrasesGraficos(DeStringsXml, Money.Display.Standard)
    private fun pago(nombre: String, importe: Long, dias: Long, vencido: Boolean = false) =
        Orbita.Entrada(nombre, -importe, hoy.plusDays(dias), Orbita.Origen.Fijo, vencido = vencido)

    private val diseno = Orbita(
        listOf(
            pago("Comunidad", 5_500, -3, vencido = true), pago("Luz", 6_420, 2), pago("Música", 699, 7), pago("Gimnasio", 2_499, 9),
            pago("Alquiler", 64_000, 11), Orbita.Entrada("Tarjeta de diario", -28_016, hoy.plusDays(11), Orbita.Origen.Tarjeta),
        ),
        hoy,
    )

    @Test
    fun laFraseDelDiseno() {
        // Lo vencido no cuenta: no tiene distancia.
        assertEquals("Próximos 14 días: 5 pagos, 1.016,34 €. El primero es Luz, 64,20 €, dentro de 2 días.", frases.orbita(diseno))
    }

    @Test
    fun hoyMananaYUnSoloPago() {
        assertEquals("Próximos 14 días: 1 pago, 64,20 €. El primero es Luz, 64,20 €, hoy.", frases.orbita(Orbita(listOf(pago("Luz", 6_420, 0)), hoy)))
        assertEquals("Próximos 14 días: 1 pago, 64,20 €. El primero es Luz, 64,20 €, mañana.", frases.orbita(Orbita(listOf(pago("Luz", 6_420, 1)), hoy)))
        assertEquals("Próximos 14 días: 1 pago, 1,00 €. El primero es Fin, 1,00 €, dentro de 14 días.", frases.orbita(Orbita(listOf(pago("Fin", 100, 14)), hoy)))
    }

    @Test
    fun sinPagosDiceElSiguiente() {
        val vencido = listOf(pago("Comunidad", 5_500, -3, vencido = true))
        assertEquals("Próximos 14 días: sin pagos.", frases.orbita(Orbita(vencido, hoy)))
        assertNull(frases.orbitaSiguiente(Orbita(vencido, hoy)))
        val conLuz = Orbita(vencido, hoy, listOf(pago("Luz", 6_420, 33)))
        assertEquals("Próximos 14 días: sin pagos. El siguiente es Luz, el 23 de enero de 2027.", frases.orbita(conLuz))
    }

    @Test
    fun elSiguientePuedeSerUnaTarjetaOUnaInversion() {
        val tarjeta = Orbita.Entrada("Tarjeta de diario", -28_016, LocalDate.of(2027, 1, 20), Orbita.Origen.Tarjeta)
        val inversion = Orbita.Entrada("Plan indexado", -10_000, LocalDate.of(2027, 1, 10), Orbita.Origen.Inversion)
        val luz = pago("Luz", 6_420, 33)
        assertEquals("El siguiente es Tarjeta de diario, el 20 de enero de 2027.", frases.orbitaSiguiente(Orbita(emptyList(), hoy, listOf(luz, tarjeta))))
        assertEquals("El siguiente es Plan indexado, el 10 de enero de 2027.", frases.orbitaSiguiente(Orbita(emptyList(), hoy, listOf(luz, tarjeta, inversion))))
        // Con algo en el plazo, la frase es la de siempre y no hay siguiente.
        assertNull(frases.orbitaSiguiente(Orbita(listOf(pago("Agua", 300, 2)), hoy, listOf(tarjeta))))
    }

    @Test
    fun conLosImportesOcultos() {
        assertEquals(
            "Próximos 14 días: 5 pagos, importe oculto. El primero es Luz, importe oculto, dentro de 2 días.",
            FrasesGraficos(DeStringsXml, Money.Display(hidesAmounts = true)).orbita(diseno),
        )
    }

    @Test
    fun losRotulosLlevanElMenos() {
        assertEquals("${Money.MINUS}64,20 €", importeDe(diseno.dibujados.first()).texto)
    }
}
