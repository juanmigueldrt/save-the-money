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

/** Lo que manda la app a las funciones de las juntas y cómo lee las filas. Datos inventados. */
class RpcJuntasTest {
    private val seen = "2026-11-01T10:00:00.123456+00:00"
    private val turnos = SavingsCircle(
        "j1", "h", " Oficina ", CircleKind.Rotating, CircleCadence.Fortnight, "2026-10-05", contributionMinor = 5_000, turns = listOf(" Nora ", "Tú"), myTurn = 2, note = "  ", updatedAt = seen,
    )

    @Test
    fun lasClavesSonLosParametrosDeCadaFuncion() {
        val expected = Json.parseToJsonElement(File("../../testdata/vectors/rpc_juntas.json").readText()).jsonObject.getValue("functions").jsonArray.associate { f ->
            f.jsonObject.getValue("name").jsonPrimitive.content to f.jsonObject.getValue("keys").jsonArray.map { it.jsonPrimitive.content }.toSet()
        }
        val calls = listOf(
            RpcEscrituras.createSavingsCircle(turnos), RpcEscrituras.updateSavingsCircle(turnos),
            RpcEscrituras.createCircleContribution(CircleContribution("k1", "h", "j1", 5_000, "2026-12-01")),
        )
        assertEquals(expected, calls.associate { it.function to it.params.keys })
    }

    @Test
    fun mandaLimpioYConLosNulos() {
        val params = RpcEscrituras.updateSavingsCircle(turnos).params
        assertEquals(JsonPrimitive(seen), params["seen"])
        assertEquals(JsonPrimitive("Oficina"), params["label"])
        assertEquals(JsonPrimitive("fortnight"), params["cadence_kind"])
        assertEquals(listOf("Nora", "Tú"), params.getValue("turn_names").jsonArray.map { it.jsonPrimitive.content })
        assertEquals("una nota en blanco no se guarda", JsonNull, params["remark"])
        assertEquals("nulo: aún no ha llegado", JsonNull, params["received"])
        assertEquals(JsonNull, params["my_target"])
        val bote = SavingsCircle("j2", "h", "Viaje", CircleKind.Pot, startsOn = "2026-10-01", myTargetMinor = 20_000)
        val alta = RpcEscrituras.createSavingsCircle(bote).params
        assertEquals(JsonPrimitive("pot"), alta["circle_kind"])
        assertEquals(JsonNull, alta["turn_names"])
    }

    @Test
    fun laFilaDelServidorSeLee() {
        val row = """{"id":"j1","household_id":"h","name":"Oficina","kind":"rotating","cadence":"fortnight","starts_on":"2026-10-05","my_target_minor":null,
            "people":null,"contribution_minor":5000,"turns":["Nora","Tú"],"my_turn":2,"payout_received_on":null,"note":null,"archived_at":null,"updated_at":"$seen"}"""
        assertEquals(turnos.clean, Json.decodeFromString<SavingsCircle>(row))
    }
}
