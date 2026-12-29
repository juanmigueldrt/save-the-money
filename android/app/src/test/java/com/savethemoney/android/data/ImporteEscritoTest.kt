package com.savethemoney.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/** Los pesos de un importe suelto (ORC-530), con `testdata/vectors/amount_parts.json`, el mismo vector que lee iOS. */
class ImporteEscritoTest {
    private val vector = Json.parseToJsonElement(File("../../testdata/vectors/amount_parts.json").readText()).jsonObject

    private fun casos(clave: String): JsonArray = vector[clave]!!.jsonArray.also { assertFalse("$clave sin casos", it.isEmpty()) }

    private fun JsonElement.tramos(): List<Pair<String, Boolean>> =
        jsonArray.map { it.jsonArray[0].jsonPrimitive.content to it.jsonArray[1].jsonPrimitive.boolean }

    private fun JsonElement.opcion(clave: String, siNo: Boolean) = jsonObject[clave]?.jsonPrimitive?.boolean ?: siNo

    private val piezas = mapOf(
        "sign" to Pieza.Signo, "integer" to Pieza.Entero, "group" to Pieza.Miles, "decimal" to Pieza.Decimal,
        "fraction" to Pieza.Fraccion, "currency" to Pieza.Moneda, "space" to Pieza.Espacio, "text" to Pieza.Texto,
    )

    @Test
    fun elCorteSaleDeLosTrozosDelFormato() = casos("cut").forEach { caso ->
        val trozos = caso.jsonObject["pieces"]!!.jsonArray.map { Trozo(piezas.getValue(it.jsonArray[0].jsonPrimitive.content), it.jsonArray[1].jsonPrimitive.content) }
        assertEquals(caso.jsonObject["name"]!!.jsonPrimitive.content, caso.jsonObject["expected"]!!.tramos(), ImporteEscrito(trozos).tramos())
    }

    @Test
    fun losEurosDeLaApp() = casos("euros").forEach { caso ->
        val vista = Money.Display(
            hidesAmounts = caso.opcion("hidden", false),
            roundsToUnits = caso.opcion("roundsToUnits", false),
            plusSign = caso.opcion("plusSign", true),
        )
        val escrito = Money.escrito(
            caso.jsonObject["minor"]!!.jsonPrimitive.long, caso.opcion("decimals", true), caso.opcion("signed", false), caso.opcion("symbol", true), vista,
        )
        val nombre = caso.jsonObject["name"]!!.jsonPrimitive.content
        assertEquals(nombre, caso.jsonObject["expected"]!!.tramos(), escrito.tramos())
        // El texto es el de siempre: lo que lee TalkBack y lo que va en las frases.
        assertEquals(nombre, Money.format(caso.jsonObject["minor"]!!.jsonPrimitive.long, caso.opcion("decimals", true), caso.opcion("signed", false), caso.opcion("symbol", true), vista), escrito.texto)
    }

    /**
     * Con el formato de moneda de otras regiones (el de Java, que no es el de Android ni el de iOS, así que no se comparan textos):
     * en negrita solo el signo, las cifras enteras y sus separadores de miles; los céntimos y el símbolo, nunca.
     */
    @Test
    fun conElFormatoDeOtrasRegiones() {
        val casos = listOf(
            Triple(-123456L, "USD", Locale.US),
            Triple(-123456L, "EUR", Locale.GERMANY),
            Triple(123456L, "EUR", Locale.FRANCE),
            Triple(-123456L, "CHF", Locale.forLanguageTag("de-CH")),
            Triple(123456L, "JPY", Locale.JAPAN),
            Triple(0L, "EUR", Locale.forLanguageTag("es-ES")),
            Triple(123456L, "INR", Locale.forLanguageTag("hi-IN")),
        )
        for ((minor, codigo, region) in casos) {
            val moneda = Currency.getInstance(codigo)
            val escrito = ImporteEscrito.conFormato(minor, moneda, region)
            val formato = NumberFormat.getCurrencyInstance(region).apply {
                currency = moneda
                minimumFractionDigits = moneda.defaultFractionDigits
                maximumFractionDigits = moneda.defaultFractionDigits
            }
            val nombre = "$codigo en $region"
            assertEquals(nombre, formato.format(java.math.BigDecimal.valueOf(minor, moneda.defaultFractionDigits)), escrito.texto)
            val simbolos = DecimalFormatSymbols(region)
            val fuerte = escrito.tramos().filter { it.second }.joinToString("") { it.first }
            val normal = escrito.tramos().filterNot { it.second }.joinToString("") { it.first }
            assertTrue("$nombre: «$fuerte» solo cifras enteras, signo y miles", fuerte.all { it.isDigit() || it == simbolos.groupingSeparator || it == simbolos.minusSign || it == '-' })
            assertTrue("$nombre: las cifras enteras van en negrita", fuerte.any { it.isDigit() })
            if (moneda.defaultFractionDigits == 0) {
                assertFalse("$nombre: sin decimales, no hay nada que no sea cifra en negrita fuera del símbolo", normal.any { it.isDigit() })
            } else {
                assertTrue("$nombre: la coma o el punto decimal va en normal", simbolos.monetaryDecimalSeparator in normal || simbolos.decimalSeparator in normal)
            }
        }
    }

    @Test
    fun unaPlantillaConDosImportes() {
        val escrito = ImporteEscrito.conPlantilla("%1\$s de %2\$s", Money.escrito(98290, symbol = false), Money.escrito(150000))
        assertEquals("982,90 de 1.500,00 €", escrito.texto)
        assertEquals(listOf("982" to true, ",90 de " to false, "1.500" to true, ",00 €" to false), escrito.tramos())
        assertEquals("41,66 €/mes", ImporteEscrito.conPlantilla("%s/mes", Money.escrito(4166)).texto)
    }
}
