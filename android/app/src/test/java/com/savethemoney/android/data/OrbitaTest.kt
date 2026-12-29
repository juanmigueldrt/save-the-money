package com.savethemoney.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/** Los próximos 14 días de Pagos: `testdata/vectors/orbita.json`, compartido con iOS, y dónde va cada pago. */
class OrbitaTest {
    private operator fun JsonElement.get(key: String): JsonElement? = jsonObject[key]?.takeUnless { it is JsonNull }
    private fun JsonElement.str(key: String) = this[key]!!.jsonPrimitive.content
    private fun JsonElement.flag(key: String) = this[key]?.jsonPrimitive?.boolean ?: false

    private val origenes = mapOf("fijo" to Orbita.Origen.Fijo, "tarjeta" to Orbita.Origen.Tarjeta, "inversion" to Orbita.Origen.Inversion)

    private fun entradas(lista: JsonElement?) = lista?.jsonArray.orEmpty().map {
        Orbita.Entrada(it.str("name"), it["amount"]!!.jsonPrimitive.long, LocalDate.parse(it.str("day")), origenes.getValue(it.str("source")), it.flag("paid"), it.flag("overdue"))
    }

    private fun orbita(v: JsonElement) = Orbita(entradas(v["entries"]), LocalDate.parse(v.str("today")), entradas(v["later"]))

    @Test
    fun vectoresCompartidos() {
        val vectores = Json.parseToJsonElement(File("../../testdata/vectors/orbita.json").readText()).jsonObject["vectors"]!!.jsonArray
        assertFalse(vectores.isEmpty())
        for (v in vectores) {
            val nombre = v.str("name")
            val o = orbita(v)
            assertEquals(
                nombre,
                v["list"]!!.jsonArray.map { Triple(it.jsonArray[0].jsonPrimitive.content, it.jsonArray[1].jsonPrimitive.long, it.jsonArray[2].jsonPrimitive.intOrNull) },
                o.lista.map { Triple(it.nombre, it.importe, it.dias) },
            )
            assertEquals(nombre, v["drawn"]!!.jsonArray.map { it.jsonPrimitive.content }, o.dibujados.map { it.nombre })
            assertEquals(nombre, v["total"]!!.jsonPrimitive.long, o.total)
            assertEquals(nombre, v["count"]!!.jsonPrimitive.long.toInt(), o.proximos.size)
            assertEquals(nombre, v.flag("empty"), o.vacia)
            assertEquals(
                nombre,
                v["next"]?.jsonArray?.let { Triple(it[0].jsonPrimitive.content, it[1].jsonPrimitive.long, LocalDate.parse(it[2].jsonPrimitive.content)) },
                o.siguiente?.let { Triple(it.nombre, it.importe, it.dia) },
            )
            // Lo dibujado es lo mismo que la lista, en su orden, y nunca lo vencido.
            assertEquals(nombre, o.proximos.take(Orbita.DIBUJADOS), o.dibujados)
            assertTrue(nombre, o.dibujados.none { it.vencido })
            assertTrue(nombre, o.proximos.all { it.dias!! in 0..Orbita.PLAZO })
        }
    }

    private val hoy = LocalDate.of(2026, 12, 21)
    private fun pagos(vararg p: Pair<Int, Long>) = Orbita(p.mapIndexed { i, (dias, importe) -> Orbita.Entrada("P$i", -importe, hoy.plusDays(dias.toLong()), Orbita.Origen.Fijo) }, hoy)

    @Test
    fun laDistanciaSonLosDiasYElAreaElImporte() {
        val dibujo = OrbitaDibujo(pagos(0 to 64_000, 7 to 16_000, 14 to 1), 356.0, 356.0, grande = false)
        val (hoyMismo, semana, plazo) = dibujo.piezas
        // El de hoy no cabe a su distancia sin pisar «Hoy»: se aparta lo justo (ningunoPisaHoy...).
        assertTrue(hypot(hoyMismo.x - dibujo.cx, hoyMismo.y - dibujo.cy) >= dibujo.centro + hoyMismo.radio + OrbitaDibujo.HUECO - 1e-6)
        assertEquals(dibujo.aro(7), hypot(semana.x - dibujo.cx, semana.y - dibujo.cy), 1e-6)
        assertEquals(dibujo.aro(14), hypot(plazo.x - dibujo.cx, plazo.y - dibujo.cy), 1e-6)
        assertEquals(dibujo.r1, dibujo.aro(14), 1e-9)
        // El mayor, al 23,5 % del radio; la cuarta parte del importe, la mitad del radio.
        assertEquals(dibujo.r1 * .235, hoyMismo.radio, 1e-6)
        assertEquals(hoyMismo.radio / 2, semana.radio, 1e-6)
        // Lo diminuto se ve: 10 de diámetro.
        assertEquals(OrbitaDibujo.MINIMO, plazo.radio, 1e-9)
    }

    @Test
    fun losAngulosSeRepartenYNingunoVaArriba() {
        for (n in 1..Orbita.DIBUJADOS) {
            val angulos = (0 until n).map { OrbitaDibujo.angulo(it, n) % (2 * PI) }
            assertEquals("$n", n, angulos.map { Math.round(it * 1000) }.toSet().size)
            assertTrue("$n", angulos.none { abs(it - PI / 2) < 1e-6 })
            // Dos seguidos, nunca en huecos de al lado. Con cuatro o menos no se puede: siempre hay dos vecinos.
            if (n > 4) angulos.zipWithNext { a, b -> assertTrue("$n", abs(Math.IEEEremainder(a - b, 2 * PI)) > 2 * PI / n + 1e-6) }
        }
    }

    @Test
    fun conMasDeSeisSeDibujanSeis() {
        val dibujo = OrbitaDibujo(pagos(*Array(9) { it + 1 to 100L }), 356.0, 356.0, grande = false)
        assertEquals(Orbita.DIBUJADOS, dibujo.piezas.size)
        assertEquals(900L, dibujo.orbita.total)
    }

    @Test
    fun siAbajoNoCabeElRotuloVaEncima() {
        // Uno solo va abajo del todo; a 14 días, su rótulo no cabe debajo.
        val dibujo = OrbitaDibujo(pagos(14 to 100), 356.0, 356.0, grande = false)
        assertTrue(dibujo.piezas.single().rotuloArriba)
        assertFalse(OrbitaDibujo(pagos(1 to 100), 356.0, 356.0, grande = false).piezas.single().rotuloArriba)
    }

    @Test
    fun conLaLetraGrandeNingunoTapaHoy() {
        val dibujo = OrbitaDibujo(pagos(0 to 100, 0 to 200), 356.0, 356.0, grande = true)
        assertTrue(dibujo.piezas.all { it.distancia >= dibujo.centro + 10 })
    }

    @Test
    fun unoSoloDeHoySeApartaLoJusto() {
        // Uno solo va abajo del todo y su rótulo, debajo, se aleja de «Hoy»: la distancia es la del sol, su radio y el hueco.
        for (grande in listOf(false, true)) {
            val dibujo = OrbitaDibujo(pagos(0 to 65_000), 356.0, 356.0, grande)
            val pago = dibujo.piezas.single()
            assertEquals(dibujo.centro + pago.radio + OrbitaDibujo.HUECO, pago.distancia, 1e-9)
            assertFalse(pago.rotuloArriba)
        }
    }

    /** Pagos de hoy y mañana, uno o muchos, grandes al lado de pequeños, y los del diseño. */
    private val juntos = listOf(
        pagos(0 to 65_000),
        pagos(0 to 64_000, 0 to 6_420, 0 to 699, 0 to 2_499, 0 to 28_016, 0 to 100),
        pagos(0 to 64_000, 1 to 6_420, 0 to 699, 1 to 2_499, 0 to 28_016, 1 to 3_000),
        pagos(0 to 300, 1 to 64_000),
        pagos(1 to 100, 1 to 100, 1 to 100, 1 to 100, 1 to 100, 1 to 100),
        pagos(2 to 6_420, 7 to 699, 9 to 2_499, 11 to 64_000, 11 to 28_016),
        pagos(*Array(9) { 14 to 50_000L }),
    )

    /**
     * Lo que vale para cualquier dibujo: ningún pago pisa «Hoy» ni a otro, ni pasa del aro de 14 días, ni queda más cerca que
     * sus días; uno que vence antes nunca queda más lejos que uno que vence después; ningún rótulo tapa «Hoy» ni se sale, y
     * todos los círculos van a la misma escala del importe.
     */
    private fun compruebaDibujo(dibujo: OrbitaDibujo, caso: String) {
        val k = dibujo.r1 * .235 / sqrt((dibujo.piezas.maxOfOrNull { it.pago.importe } ?: 1).toDouble()) * dibujo.escala
        dibujo.piezas.forEachIndexed { i, p ->
            val d = hypot(p.x - dibujo.cx, p.y - dibujo.cy)
            val dias = p.pago.dias!!
            assertTrue("$caso: el pago $i pisa «Hoy»", d >= dibujo.centro + p.radio + OrbitaDibujo.HUECO - 1e-6)
            assertTrue("$caso: el pago $i pasa del aro de 14 días", d <= dibujo.aro(Orbita.PLAZO) + 1e-6)
            assertTrue("$caso: el pago $i está más cerca que sus días", d >= dibujo.aro(dias) - 1e-6)
            assertEquals("$caso: el pago $i no va a la escala de los demás", max(OrbitaDibujo.MINIMO, sqrt(p.pago.importe.toDouble()) * k), p.radio, 1e-6)
            dibujo.aros.filter { !it.encima }.forEach { aro ->
                assertFalse("$caso: el pago $i tapa el rótulo del aro de ${aro.dias}", OrbitaDibujo.circuloPisa(p.x, p.y, p.radio, aro.caja))
            }
            dibujo.rotulos[i]?.let { encima ->
                val r = dibujo.rotulo(p, OrbitaDibujo.anchoRotulo(p.pago), encima)
                assertTrue("$caso: el rótulo $i se sale", r[1] >= 0 && r[3] <= dibujo.alto)
                assertFalse("$caso: el rótulo $i tapa «Hoy»", pisa(r, caja(dibujo.cx, dibujo.cy, dibujo.centro)))
                OrbitaDibujo.AROS.forEach { assertFalse("$caso: el rótulo $i tapa los días del aro de $it", pisa(r, dibujo.diasDelAro(it))) }
                dibujo.piezas.forEachIndexed { j, q -> if (j != i) assertFalse("$caso: el rótulo $i pisa el pago $j", pisa(r, caja(q.x, q.y, q.radio))) }
                for ((j, encimaJ) in dibujo.rotulos) {
                    if (j < i) assertFalse("$caso: los rótulos $j y $i se pisan", pisa(r, dibujo.rotulo(dibujo.piezas[j], OrbitaDibujo.anchoRotulo(dibujo.piezas[j].pago), encimaJ)))
                }
            }
            for (j in 0 until i) {
                val q = dibujo.piezas[j]
                assertTrue("$caso: los pagos $j y $i se pisan", hypot(p.x - q.x, p.y - q.y) >= p.radio + q.radio + OrbitaDibujo.HUECO - 1e-6)
                val (antes, despues) = if (q.pago.dias!! <= dias) q to p else p to q
                if (antes.pago.dias!! < despues.pago.dias!!) {
                    assertTrue("$caso: ${antes.pago.nombre} vence antes y queda más lejos que ${despues.pago.nombre}", antes.distancia <= despues.distancia + 1e-6)
                }
            }
        }
    }

    /** Los rótulos de los aros: enteros, dentro del dibujo, sin pisar «Hoy» ni entre ellos. */
    private fun compruebaAros(dibujo: OrbitaDibujo, caso: String) {
        val (siete, catorce) = dibujo.aros
        for (aro in dibujo.aros) {
            val c = aro.caja
            assertEquals("$caso: el rótulo del aro de ${aro.dias} no sale entero", dibujo.anchoAro, c[2] - c[0], 1e-9)
            if (!aro.encima) {
                assertTrue("$caso: el rótulo del aro de ${aro.dias} se sale", c[0] >= 0 && c[1] >= 0 && c[2] <= dibujo.ancho && c[3] <= dibujo.alto)
                assertFalse("$caso: el rótulo del aro de ${aro.dias} tapa «Hoy»", OrbitaDibujo.circuloPisa(dibujo.cx, dibujo.cy, dibujo.centro, c))
            }
        }
        assertFalse("$caso: los rótulos de los aros se pisan", !siete.encima && !catorce.encima && OrbitaDibujo.pisa(siete.caja, catorce.caja))
    }

    @Test
    fun losRotulosDeLosArosSeLeenEnterosYNingunPagoLosTapa() {
        // La captura del 200 %: 296 de ancho, «14 días» de unos 92 × 34, el seguro de hoy, grande, sobre «7 días».
        val hoyGrande = Orbita(
            listOf(0 to 32_400, 1 to 2_990, 3 to 699, 5 to 450, 8 to 18_750, 9 to 6_000).mapIndexed { i, (dias, importe) ->
                Orbita.Entrada("P$i", -importe.toLong(), hoy.plusDays(dias.toLong()), Orbita.Origen.Fijo)
            },
            hoy,
        )
        val dibujo = OrbitaDibujo(hoyGrande, 296.0, 296.0, grande = true, anchoAro = 92.0, altoAro = 34.0)
        compruebaDibujo(dibujo, "captura")
        compruebaAros(dibujo, "captura")
        assertTrue("hay sitio para los dos sin pagos encima", dibujo.aros.none { it.encima })
        // Con el rótulo en su sitio de siempre (arriba), el seguro lo tapaba.
        val r7 = dibujo.aro(7)
        val arriba = doubleArrayOf(dibujo.cx - 46, dibujo.cy - r7 - 17, dibujo.cx + 46, dibujo.cy - r7 + 17)
        assertTrue("sin el arreglo, un pago tapaba «7 días»", dibujo.piezas.any { OrbitaDibujo.circuloPisa(it.x, it.y, it.radio, arriba) })
    }

    @Test
    fun losRotulosDeLosArosAlAzar() {
        val azar = java.util.Random(532)
        var encima = 0
        repeat(300) { vuelta ->
            val entradas = List(1 + azar.nextInt(9)) { i ->
                Orbita.Entrada("P$i", -(100L + azar.nextInt(300_000)), hoy.plusDays(azar.nextInt(Orbita.PLAZO + 1).toLong()), Orbita.Origen.Fijo)
            }
            for (lado in lados) for ((grande, a) in listOf(false to (56.0 to 18.0), true to (92.0 to 34.0))) {
                val dibujo = OrbitaDibujo(Orbita(entradas, hoy), lado, lado, grande, a.first, a.second)
                compruebaDibujo(dibujo, "vuelta $vuelta, $lado, grande=$grande")
                compruebaAros(dibujo, "vuelta $vuelta, $lado, grande=$grande")
                encima += dibujo.aros.count { it.encima }
            }
        }
        // Casi siempre hay un sitio libre en el aro; encima de los pagos es lo raro.
        assertTrue("$encima de 3.600 rótulos encima de los pagos", encima < 36)
    }

    private fun caja(x: Double, y: Double, r: Double) = doubleArrayOf(x - r, y - r, x + r, y + r)
    private fun pisa(a: DoubleArray, b: DoubleArray) = a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3]

    @Test
    fun unRotuloQuePisariaVaAlOtroLadoONoVa() {
        // Con la letra grande no hay rótulos; con la normal, los del diseño llevan todos el suyo, cada uno en su sitio.
        assertTrue(OrbitaDibujo(juntos[5], 356.0, 356.0, grande = true).rotulos.isEmpty())
        val diseno = OrbitaDibujo(juntos[5], 356.0, 356.0, grande = false)
        assertEquals(diseno.piezas.indices.toSet(), diseno.rotulos.keys)
        diseno.piezas.forEachIndexed { i, p -> assertEquals(p.rotuloArriba, diseno.rotulos[i]) }
        // Dos pagos grandes el mismo día y uno pequeño al lado: alguno pierde el rótulo o lo cambia de lado, y ninguno pisa nada.
        val apretado = OrbitaDibujo(pagos(3 to 90_000, 3 to 80_000, 4 to 70_000, 4 to 60_000, 5 to 50_000, 5 to 40_000), 312.0, 312.0, grande = false)
        assertTrue(apretado.rotulos.size < apretado.piezas.size || apretado.piezas.indices.any { apretado.rotulos[it] != apretado.piezas[it].rotuloArriba })
        compruebaDibujo(apretado, "apretado")
    }

    /** 312, 356 y 380: la tarjeta en un móvil de 360 y de 412 de ancho, y el diseño. */
    private val lados = listOf(312.0, 356.0, 380.0)

    @Test
    fun ningunoPisaHoyNiAOtroNiSeSaleDelPlazo() {
        for (lado in lados) for (grande in listOf(false, true)) for ((n, orbita) in juntos.withIndex()) {
            compruebaDibujo(OrbitaDibujo(orbita, lado, lado, grande), "caso $n, $lado, grande=$grande")
        }
    }

    @Test
    fun elDeHoyNoQuedaMasLejosQueElDeManana() {
        // Antes del arreglo, el alquiler de hoy quedaba a 61 y la luz de mañana a 40: lo contrario de lo que dice la tarjeta.
        val dibujo = OrbitaDibujo(pagos(0 to 64_000, 1 to 6_420), 380.0, 380.0, grande = false)
        val (alquiler, luz) = dibujo.piezas
        assertTrue(alquiler.distancia <= luz.distancia)
    }

    @Test
    fun alAzarConSemillaFija() {
        // De 1 a 9 pagos, de vencidos a 14 días, de 1 € a 3.000 €, en los tres anchos y con las dos letras.
        val azar = java.util.Random(531)
        repeat(400) { vuelta ->
            val entradas = List(1 + azar.nextInt(9)) { i ->
                val dias = azar.nextInt(Orbita.PLAZO + 2) - 1
                Orbita.Entrada("P$i", -(100L + azar.nextInt(300_000)), hoy.plusDays(dias.toLong()), Orbita.Origen.Fijo, vencido = dias < 0)
            }
            val orbita = Orbita(entradas, hoy)
            for (lado in lados) for (grande in listOf(false, true)) {
                val dibujo = OrbitaDibujo(orbita, lado, lado, grande)
                compruebaDibujo(dibujo, "vuelta $vuelta, $lado, grande=$grande")
                assertEquals("vuelta $vuelta: a estos anchos caben sin encoger", 1.0, dibujo.escala, 0.0)
            }
        }
    }

    @Test
    fun siNoCabenSeEncogenTodosALaVez() {
        // Con la letra grande y 106 de ancho, el sol y el aro de 14 días dejan menos sitio que el círculo mayor.
        val dibujo = OrbitaDibujo(pagos(0 to 144_000, 0 to 100_000, 1 to 100_000), 106.0, 106.0, grande = true)
        assertTrue(dibujo.escala < 1.0)
        compruebaDibujo(dibujo, "encogido")
        // El área sigue siendo la del importe: 1,44 veces el importe, 1,2 veces el radio.
        assertEquals(1.2, dibujo.piezas[0].radio / dibujo.piezas[1].radio, 1e-9)
    }

    @Test
    fun losDelDisenoNoSeApartan() {
        // Con el rótulo encima cuando abajo tapa «Hoy», cada pago del diseño queda a la distancia de sus días.
        val dibujo = OrbitaDibujo(juntos[5], 356.0, 356.0, grande = false)
        dibujo.piezas.forEach { assertEquals(dibujo.aro(it.pago.dias!!), it.distancia, 1e-9) }
        assertTrue("Luz, a 2 días, lleva el rótulo encima", dibujo.piezas[0].rotuloArriba)
    }

    @Test
    fun elAnchoDelRotuloEsElDeLargo() {
        // Como largo() de nucleo.py: «Luz» y «−64,20 €»; manda el importe, y el nombre largo se corta a 120.
        assertEquals(.68 + .58 + .58, OrbitaDibujo.largo("Luz"), 1e-9)
        val luz = dibujoDe(pagos(2 to 6_420)).piezas.single().pago
        assertEquals(OrbitaDibujo.largo("${Money.MINUS}64,20 €") * 12 + 10, OrbitaDibujo.anchoRotulo(luz), 1e-9)
        val largo = Orbita(listOf(Orbita.Entrada("Seguro del hogar de la casa del pueblo", -100, hoy, Orbita.Origen.Fijo)), hoy).dibujados.single()
        assertEquals(OrbitaDibujo.ROTULO_ANCHO, OrbitaDibujo.anchoRotulo(largo), 1e-9)
    }

    private fun dibujoDe(orbita: Orbita) = OrbitaDibujo(orbita, 356.0, 356.0, grande = false)

    @Test
    fun tocarUnPago() {
        val dibujo = OrbitaDibujo(pagos(2 to 6_420, 9 to 2_499), 356.0, 356.0, grande = false)
        val luz = dibujo.piezas[0]
        assertEquals(0, dibujo.tocado(luz.x, luz.y))
        assertEquals(1, dibujo.tocado(dibujo.piezas[1].x + 3, dibujo.piezas[1].y))
        assertNull(dibujo.tocado(0.0, 0.0))
    }
}
