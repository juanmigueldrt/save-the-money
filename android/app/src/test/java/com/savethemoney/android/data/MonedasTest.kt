package com.savethemoney.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** Las monedas de una meta: `testdata/vectors/monedas.json`, compartido con iOS. */
class MonedasTest {
    private operator fun JsonElement.get(key: String): JsonElement? = jsonObject[key]?.takeUnless { it is JsonNull }
    private fun JsonElement.long(key: String) = this[key]!!.jsonPrimitive.long

    @Test
    fun vectoresCompartidos() {
        val vectores = Json.parseToJsonElement(File("../../testdata/vectors/monedas.json").readText()).jsonObject["vectors"]!!.jsonArray
        assertFalse(vectores.isEmpty())
        for (v in vectores) {
            val nombre = v["name"]!!.jsonPrimitive.content
            val meta = Goal("m", "hogar", nombre, targetMinor = v.long("target"), startingMinor = v.long("starting"))
            val aportes = v["contributions"]!!.jsonArray.mapIndexed { i, c ->
                GoalContribution("$i", "hogar", "m", c.jsonArray[0].jsonPrimitive.long, c.jsonArray[1].jsonPrimitive.content)
            }
            val monedas = Monedas(meta, aportes + GoalContribution("otra", "hogar", "otra-meta", 999_999, "2026-12-01"))
            assertEquals(nombre, v.long("ahorrado"), monedas.ahorrado)
            assertEquals(nombre, v["llenas"]!!.jsonPrimitive.int, monedas.llenas)
            assertEquals(nombre, v.long("valorMoneda"), monedas.valorMoneda)
            assertEquals(nombre, v.long("teFalta"), monedas.teFalta)
            assertEquals(nombre, v["conseguida"]!!.jsonPrimitive.boolean, monedas.conseguida)
            assertEquals(nombre, v["conseguidaEl"]?.jsonPrimitive?.content?.let(LocalDate::parse), monedas.conseguidaEl)
            // Solo cuentan las enteras, de abajo arriba y de izquierda a derecha.
            assertEquals(nombre, monedas.llenas, (0 until Monedas.TOTAL).count(monedas::llena))
            assertTrue(nombre, monedas.llenas in 0..Monedas.TOTAL)
        }
    }

    @Test
    fun seLlenanDeAbajoArribaYDeIzquierdaADerecha() {
        assertEquals(0 to 0, Monedas.sitio(0))
        assertEquals(9 to 0, Monedas.sitio(9))
        assertEquals(0 to 1, Monedas.sitio(10))
        assertEquals(9 to 9, Monedas.sitio(99))
    }
}
