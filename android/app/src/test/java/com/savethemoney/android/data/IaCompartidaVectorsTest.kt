package com.savethemoney.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Vector `testdata/vectors/ia_compartida.json` (ORC-550): por dónde va lo que se pide, cada código de error, cómo se
 * leen el estado y el panel, los dólares y el día de renovación. Lo leerá también iOS (pendiente).
 */
class IaCompartidaVectorsTest {
    private val v: JsonObject = Json.parseToJsonElement(File("../../testdata/vectors/ia_compartida.json").readText()).jsonObject

    private fun casos(nombre: String) = v[nombre]!!.jsonArray.map { it.jsonObject }
    private fun JsonObject.txt(k: String) = this[k]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull
    private fun JsonObject.entero(k: String) = this[k]?.takeIf { it !is JsonNull }?.jsonPrimitive?.longOrNull

    /** «sin_acceso» → «SinAcceso». */
    private fun enum(texto: String) = texto.split('_').joinToString("") { it.replaceFirstChar(Char::uppercase) }

    @Test
    fun porDondeVaLoQueSePide() {
        for (c in casos("via")) {
            val estado = when (c.txt("estado")) {
                "sin_acceso" -> EstadoServidor.SinAcceso
                "con_acceso" -> EstadoServidor.ConAcceso(true, false, 2000, 0, 2000, false, java.time.YearMonth.of(2026, 12), Instant.parse("2027-01-01T00:00:00Z"))
                else -> null
            }
            val eleccion = c.txt("eleccion")?.let { EleccionIa.valueOf(enum(it)) }
            val via = Via.de(estado, c["propia"]!!.jsonPrimitive.booleanOrNull!!, eleccion)
            assertEquals(c.txt("caso"), Via.valueOf(enum(c.txt("via")!!)), via)
        }
    }

    @Test
    fun cadaCodigoTieneSuAccionYSuAviso() {
        val vistos = mutableSetOf<CodigoIa>()
        for (c in casos("errores")) {
            val e = ErrorIa.lee(c.txt("cuerpo"), http = c.entero("http")?.toInt())
            val caso = c.txt("caso")
            assertEquals(caso, c.txt("codigo"), if (e.codigo == CodigoIa.Desconocido) "desconocido" else e.codigo.texto)
            assertEquals(caso, AccionIa.valueOf(enum(c.txt("accion")!!)), AccionIa.de(e.codigo))
            assertEquals(caso, AvisoServidor.valueOf(enum(c.txt("aviso")!!)), AvisoServidor.de(e))
            c.entero("queda_centimos")?.let { assertEquals(caso, it, e.quedaCentimos) }
            c.entero("tope_centimos")?.let { assertEquals(caso, it, e.topeCentimos) }
            c.txt("renueva")?.let { assertEquals(caso, Instant.parse(it), e.renueva) }
            c["reintentar_en"]?.jsonPrimitive?.intOrNull?.let { assertEquals(caso, it, e.reintentarEn) }
            vistos += e.codigo
        }
        // Todos los códigos del contrato están en el vector, y el desconocido también.
        assertEquals(CodigoIa.entries.toSet(), vistos)
    }

    @Test
    fun comoSeLeeElEstado() {
        for (c in casos("estado")) {
            val leido = EstadoServidor.lee(c.txt("respuesta")!!)
            val caso = c.txt("caso")
            when (c.txt("lee")) {
                null -> assertNull(caso, leido)
                "sin_acceso" -> assertEquals(caso, EstadoServidor.SinAcceso, leido)
                else -> {
                    val a = leido as EstadoServidor.ConAcceso
                    assertEquals(caso, c.entero("tope_centimos"), a.topeCentimos)
                    assertEquals(caso, c.entero("gastado_centimos"), a.gastadoCentimos)
                    assertEquals(caso, c.entero("queda_centimos"), a.quedaCentimos)
                    assertEquals(caso, c["es_dueno"]!!.jsonPrimitive.booleanOrNull, a.esDueno)
                    assertEquals(caso, c["activa"]!!.jsonPrimitive.booleanOrNull, a.activa)
                    assertEquals(caso, c["limita_todos"]!!.jsonPrimitive.booleanOrNull, a.limitaTodos)
                }
            }
        }
    }

    @Test
    fun comoSeLeeElPanelConElNombreVisible() {
        for (c in casos("panel")) {
            val p = PanelIa.lee(c.txt("respuesta")!!)
            val caso = c.txt("caso")
            if (c["lee"]!!.jsonPrimitive.booleanOrNull != true) {
                assertNull(caso, p)
                continue
            }
            assertNotNull(caso, p)
            val esperadas = c["personas"]!!.jsonArray.map { it.jsonObject }
            assertEquals(caso, esperadas.map { it.txt("usuario") }, p!!.personas.map { it.usuario })
            assertEquals(caso, esperadas.map { it.txt("nombre") }, p.personas.map { it.nombre })
        }
    }

    @Test
    fun dolaresConElFormatoDeLasLaminas() {
        for (c in casos("dolares")) {
            val centimos = c.entero("centimos")!!
            val enteros = c["sin_centimos_si_enteros"]?.jsonPrimitive?.booleanOrNull == true
            // Con espacio de no separación delante del símbolo: «8,80 $» no se parte en dos líneas.
            assertEquals(c.txt("texto"), Dolares.texto(centimos, enteros).replace('\u00A0', ' '))
            assertTrue(Dolares.texto(centimos, enteros).contains('\u00A0'))
            assertEquals(c.txt("leido"), Dolares.leido(centimos, enteros))
        }
    }

    @Test
    fun elLimiteQueSeEscribe() {
        for (c in casos("limite")) assertEquals("«${c.txt("escrito")}»", c.entero("centimos"), Dolares.limite(c.txt("escrito")!!))
    }

    @Test
    fun laFechaDeRenovacionEnHoraLocal() {
        for (c in casos("renueva")) {
            assertEquals(c.txt("caso"), LocalDate.parse(c.txt("dia_local")), Dolares.renuevaLocal(Dolares.instante(c.txt("renueva")!!), ZoneId.of(c.txt("zona"))))
        }
    }
}
