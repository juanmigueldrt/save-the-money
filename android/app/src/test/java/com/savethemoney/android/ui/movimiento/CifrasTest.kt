package com.savethemoney.android.ui.movimiento

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Qué dígitos ruedan, hacia dónde y sobre qué medida. */
class CifrasTest {
    /** «↑3<2» es un 3 que entra subiendo donde había un 2; «↓1<·», un 1 donde no había nada. */
    private fun rueda(viejo: String, nuevo: String): String? = when (val c = Cambio.entre(viejo, nuevo)) {
        null -> null
        Cambio.Asoma -> "asoma"
        is Cambio.Rueda -> c.casillas.joinToString(" ") { (if (it.sube) "↑" else "↓") + nuevo[it.nuevo] + "<" + (it.viejo?.let(viejo::get) ?: '·') }
    }

    @Test
    fun soloLosQueCambian() {
        assertEquals("↑5<4", rueda("1.234,56 €", "1.235,56 €"))
        assertEquals("↓2<9 ↓7<6 ↓9<0 ↓5<3", rueda("2.960,35 €", "2.279,55 €"))
        assertNull(rueda("12,00 €", "12,00 €"))
    }

    @Test
    fun haciaArribaSiSubeYHaciaAbajoSiBaja() {
        assertEquals("↑3<2", rueda("20,00 €", "30,00 €"))
        assertEquals("↓2<3", rueda("30,00 €", "20,00 €"))
        // La dirección es la de la cifra entera, no la de cada dígito.
        assertEquals("↑2<1 ↑0<9", rueda("19,00 €", "20,00 €"))
    }

    @Test
    fun conDistintoLargoSeComparaDesdeLasUnidades() {
        assertEquals("↑1<· ↑.<· ↑0<9 ↑0<9 ↑0<9", rueda("999,50 €", "1.000,50 €"))
        assertEquals("↓9<0 ↓9<0 ↓9<0", rueda("1.000,50 €", "999,50 €"))
        assertEquals("lo que sobra se va sin más", null, rueda("10 €", "0 €"))
    }

    @Test
    fun losDecimalesSeComparanDesdeLaComa() {
        assertEquals("↑,<· ↑5<· ↑0<·", rueda("684 €", "684,50 €"))
        assertEquals("↓3<4", rueda("684,50 €", "683 €"))
    }

    @Test
    fun negativasMandaLoQueSeLee() {
        assertEquals("gasta más", "↑3<2", rueda("−20,00 €", "−30,00 €"))
        assertEquals("gasta menos", "↓2<3", rueda("−30,00 €", "−20,00 €"))
        assertEquals("el signo se queda quieto", "↑1<· ↑0<9", rueda("−9,00 €", "−10,00 €"))
    }

    @Test
    fun alCruzarElCeroMandaElValor() {
        assertEquals("↑2<5", rueda("−50,00 €", "20,00 €"))
        assertEquals("↓−<· ↓5<2", rueda("20,00 €", "−50,00 €"))
        assertEquals("↓−<+", rueda("+20,00 €", "−20,00 €"))
        assertEquals("un gasto que se queda en nada baja", "↓0<5", rueda("−5,00 €", "0,00 €"))
    }

    @Test
    fun ocultasNoRuedanNiDicenQueHanCambiado() {
        assertNull(rueda("•••• €", "•••• €"))
        assertNull(rueda("−•••• €", "•••• €"))
        assertNull(rueda("Usado •••• €", "Quedan •••• €"))
    }

    @Test
    fun alOcultarOEnsenarSeFunden() {
        assertEquals("asoma", rueda("1.234,56 €", "•••• €"))
        assertEquals("asoma", rueda("•••• €", "1.234,56 €"))
    }

    @Test
    fun siCambiaDosVecesSinMedirseNoRueda() {
        val medidas = Medidas<String> { it }
        medidas.mide("9,00 €")
        medidas.mide("10,00 €")
        assertEquals("9,00 €", medidas.viejo("9,00 €"))
        assertEquals("10,00 €", medidas.nuevo("10,00 €"))
        // Pasa por «1.000,00 €» sin llegar a medirse: lo último medido es más corto que el texto de partida.
        medidas.mide("1.200,00 €")
        assertNull(medidas.viejo("1.000,00 €"))
        assertNull("aún sin medir", medidas.nuevo("1.300,00 €"))
        // La siguiente vez ya se sabe de dónde sale.
        medidas.mide("1.300,00 €")
        assertEquals("1.200,00 €", medidas.viejo("1.200,00 €"))
    }

    @Test
    fun alVolverSeMideLoUltimoQueSeVio() {
        val medidas = Medidas<String> { it }
        assertNull("sin medir el nuevo no hay cómo", medidas.viejo("9,00 €") { "9,00 €" })
        medidas.mide("10,00 €")
        assertEquals("9,00 €", medidas.viejo("9,00 €") { "9,00 €" })
    }

    @Test
    fun dentroDeUnaFrase() {
        assertEquals("↑9<8", rueda("Usado 84,20 €", "Usado 94,20 €"))
        assertEquals("cada cifra por su lado", "↑9<8 ↓1<2", rueda("84 de 200 €", "94 de 100 €"))
        assertNull("con otras palabras no es la misma cifra", rueda("Te quedan 5,00 €", "Te has pasado 5,20 €"))
        assertEquals("↑3<2", rueda("12 %", "13 %"))
    }
}
