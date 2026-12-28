package com.savethemoney.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/** Los renglones de un importe que no cabe en una línea (ORC-530), con `testdata/vectors/amount_lines.json`. */
class LineasDelImporteTest {
    private val piezas = mapOf(
        "sign" to Pieza.Signo, "integer" to Pieza.Entero, "group" to Pieza.Miles, "decimal" to Pieza.Decimal,
        "fraction" to Pieza.Fraccion, "currency" to Pieza.Moneda, "space" to Pieza.Espacio, "text" to Pieza.Texto,
    )

    @Test
    fun cortaSoloEntreLosDosImportes() {
        val casos = Json.parseToJsonElement(File("../../testdata/vectors/amount_lines.json").readText()).jsonObject["lines"]!!.jsonArray
        assertFalse(casos.isEmpty())
        casos.forEach { caso ->
            val o = caso.jsonObject
            val escrito = ImporteEscrito(o["pieces"]!!.jsonArray.map { Trozo(piezas.getValue(it.jsonArray[0].jsonPrimitive.content), it.jsonArray[1].jsonPrimitive.content) })
            val esperado = o["expected"]!!.jsonArray.map { it.jsonPrimitive.content }
            assertEquals(o["name"]!!.jsonPrimitive.content, esperado, escrito.lineas().map { it.texto })
        }
    }

    /** Cada renglón conserva lo que es cada trozo, para que el peso siga siendo el de siempre. */
    @Test
    fun losRenglonesConservanLosPesos() {
        val escrito = ImporteEscrito.conPlantilla("%1\$s de %2\$s", Money.escrito(123456), Money.escrito(150000))
        val (primero, segundo) = escrito.lineas()
        assertEquals(Money.escrito(123456).tramos(), primero.tramos())
        assertEquals((ImporteEscrito.texto("de ") + Money.escrito(150000)).tramos(), segundo.tramos())
    }
}
