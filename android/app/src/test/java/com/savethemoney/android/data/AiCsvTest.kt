package com.savethemoney.android.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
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

/**
 * De punta a punta con los extractos inventados de `testdata/ia/`: el CSV se lee como en la app, la petición sale a un
 * servidor falso que contesta lo que diría la IA, y la propuesta tiene que ser la esperada. Los mismos archivos sirven
 * para probar a mano con una clave de verdad.
 */
class AiCsvTest {
    private val dir = File("../../testdata/ia")

    private fun json(name: String) = Json.parseToJsonElement(File(dir, name).readText()).jsonObject

    private fun filas(csv: String): List<CsvImportRow> {
        val table = CsvTable.parse(File(dir, "Fixtures/$csv").readText())
        val mapping = CsvMapping.detect(table)!!
        return CsvImporter.rows(table, mapping, "cuenta")
    }

    private fun contesta(texto: String) =
        RespuestaHttp(200, "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":${AiRequest.jsonString(texto)}}]}")

    private fun lineasEnviadas(cuerpo: String): List<Int> {
        val texto = Json.parseToJsonElement(cuerpo).jsonObject["messages"]!!.jsonArray.single().jsonObject["content"]!!.jsonPrimitive.content
        return Regex("\\{\"fila\":(\\d+),").findAll(texto).map { it.groupValues[1].toInt() }.toList()
    }

    @Test
    fun extractoCorto() = runBlocking {
        val f = json("extracto-corto.json")
        val filas = filas(f["csv"]!!.jsonPrimitive.content)
        val cuerpos = mutableListOf<String>()
        val respuesta = f["answer"]!!.toString()
        val cliente = ClienteIa { _, cuerpo -> cuerpos += cuerpo; contesta(respuesta) }

        val pedido = cliente.pide("clave-de-prueba", f["request"]!!.jsonPrimitive.content, filas, f["currency"]!!.jsonPrimitive.content)

        val sent = f["sent"]!!.jsonObject
        assertEquals(sent["chunks"]!!.jsonPrimitive.int, cuerpos.size)
        assertEquals(sent["rows"]!!.jsonPrimitive.int, cuerpos.flatMap(::lineasEnviadas).size)
        for (nunca in sent["never"]!!.jsonArray.map { it.jsonPrimitive.content }) assertTrue(nunca, cuerpos.none { it.contains(nunca) })
        for (tapado in sent["masked"]!!.jsonArray.map { it.jsonPrimitive.content }) assertTrue(tapado, cuerpos.any { it.contains(tapado) })

        val answer = pedido.respuesta!!
        assertNull(pedido.fallo)
        assertEquals("la nómina y la fila que no existe se tiran", f["discarded"]!!.jsonPrimitive.int, answer.discarded)
        val existentes = f["existing"]!!.jsonArray.map { RecurringSeries("x", "h", it.jsonPrimitive.content, amountMinor = 100, startsOn = "2026-01-01") }
        val grupos = AiProposal.build(filas, answer.picks, existentes)
        val esperados = f["groups"]!!.jsonArray.map { it.jsonObject }
        assertEquals(esperados.map { it.str("name") }, grupos.map { it.name })
        for ((e, g) in esperados.zip(grupos)) {
            val n = g.name
            assertEquals(n, e["lines"]!!.jsonArray.map { it.jsonPrimitive.int }, g.lines)
            assertEquals(n, e.str("kind"), g.kind.name.replaceFirstChar { it.lowercase() })
            assertEquals(n, e["amount"]!!.jsonPrimitive.long, g.amountMinor)
            assertEquals(n, recurrence(e["recurrence"]), g.recurrence)
            assertEquals(n, e["existing"]!!.jsonPrimitive.boolean, g.existing)
            assertEquals(n, e["doubt"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.content, g.doubt?.name?.replaceFirstChar { it.lowercase() })
        }
    }

    @Test
    fun extractoLargoSeParteYSeDiceLaTandaQueFalla() = runBlocking {
        val f = json("extracto-largo.json")
        val filas = filas(f["csv"]!!.jsonPrimitive.content)
        assertEquals(f["rows"]!!.jsonPrimitive.int, filas.count { it.draft != null })
        val enviadas = mutableListOf<List<Int>>()
        val cliente = ClienteIa { _, cuerpo ->
            val lineas = lineasEnviadas(cuerpo)
            enviadas += lineas
            if (enviadas.size == 2) {
                RespuestaHttp(529, "{}")
            } else {
                contesta("{\"entendida\":true,\"filas\":[${lineas.joinToString(",") { "{\"fila\":$it,\"tipo\":\"suscripcion\",\"seguridad\":\"baja\"}" }}]}")
            }
        }

        val pedido = cliente.pide("clave-de-prueba", f["request"]!!.jsonPrimitive.content, filas, f["currency"]!!.jsonPrimitive.content)

        assertEquals(f["chunks"]!!.jsonPrimitive.int, enviadas.size)
        assertTrue(enviadas.all { it.size <= AiRequest.MAX_ROWS })
        val todas = filas.filter { it.draft != null }.map { it.line }
        assertEquals("ni se pierde ni se repite ninguna", todas.sorted(), enviadas.flatten().sorted())
        assertEquals("se dicen las de la tanda que ha fallado", enviadas[1].sorted(), pedido.sinMirar)
        assertEquals(todas.toSet() - enviadas[1].toSet(), pedido.respuesta!!.picks.map { it.line }.toSet())
        assertFalse(pedido.sinMirar.isEmpty())
    }

    private fun JsonObject.str(key: String) = this[key]!!.jsonPrimitive.content

    private fun recurrence(e: JsonElement?): Recurrence? = e?.takeUnless { it is JsonNull }?.jsonObject?.let {
        val unit = when (it.str("unit")) {
            "week" -> RecurrenceUnit.Week
            "month" -> RecurrenceUnit.Month
            else -> RecurrenceUnit.Year
        }
        Recurrence(it["every"]!!.jsonPrimitive.int, unit)
    }
}
