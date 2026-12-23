package com.savethemoney.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Lo que manda la app a las funciones de los préstamos y cómo lee las filas. Datos inventados. */
class RpcPrestamosTest {
    private val seen = "2026-11-01T10:00:00.123456+00:00"
    private val loan = Loan("l1", "h", LoanDirection.IOwe, " Lucía ", 4500, "2026-11-28", updatedAt = seen)

    @Test
    fun lasClavesSonLosParametrosDeCadaFuncion() {
        val expected = Json.parseToJsonElement(File("../../testdata/vectors/rpc_prestamos.json").readText()).jsonObject.getValue("functions").jsonArray.associate { f ->
            f.jsonObject.getValue("name").jsonPrimitive.content to f.jsonObject.getValue("keys").jsonArray.map { it.jsonPrimitive.content }.toSet()
        }
        assertEquals(expected, listOf(RpcEscrituras.createLoan(loan), RpcEscrituras.updateLoan(loan)).associate { it.function to it.params.keys })
    }

    @Test
    fun elCambioMandaLaVersionTalCualYLosNulos() {
        val params = RpcEscrituras.updateLoan(loan).params
        assertEquals(JsonPrimitive(seen), params["seen"])
        assertEquals(JsonPrimitive("i_owe"), params["loan_direction"])
        assertEquals(JsonPrimitive("Lucía"), params["person_name"])
        assertEquals("nulo: vuelve a estar pendiente", JsonNull, params["settled"])
        assertEquals(JsonNull, params["due"])
    }

    @Test
    fun laFilaDelServidorSeLee() {
        val row = """{"id":"l1","household_id":"h","direction":"i_owe","person":"Lucía","amount_minor":4500,"lent_on":"2026-11-28",
            "due_on":null,"remind":false,"settled_on":null,"note":null,"updated_at":"$seen"}"""
        assertEquals(loan.copy(person = "Lucía"), Json.decodeFromString<Loan>(row))
    }
}
