package com.savethemoney.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Lo que manda la app a las funciones de los paneles y cómo lee las filas. Datos inventados. */
class RpcPanelesTest {
    private val vector = Json.parseToJsonElement(File("../../testdata/vectors/rpc_paneles.json").readText()).jsonObject
    private val seen = "2026-11-01T10:00:00.123456+00:00"
    private val settings = buildJsonObject { put("meta", "g1") }
    private val panel = Dashboard(
        "d1", "h", " Casa ", 2,
        listOf(DashboardWidget("w1", "total_balance", WidgetSize.Wide), DashboardWidget("w2", "de_otra_version", WidgetSize.Large, settings)), seen,
    )

    @Test
    fun lasClavesSonLosParametrosDeCadaFuncion() {
        val expected = vector.getValue("functions").jsonArray.associate { f ->
            f.jsonObject.getValue("name").jsonPrimitive.content to f.jsonObject.getValue("keys").jsonArray.map { it.jsonPrimitive.content }.toSet()
        }
        val calls = listOf(RpcEscrituras.createDashboard(panel), RpcEscrituras.renameDashboard(panel), RpcEscrituras.saveDashboardWidgets(panel))
        assertEquals(expected, calls.associate { it.function to it.params.keys })
    }

    @Test
    fun lasClavesDelPrimerPanel() {
        val f = Json.parseToJsonElement(File("../../testdata/vectors/rpc_un_solo_paso.json").readText()).jsonObject.getValue("functions").jsonArray
            .map { it.jsonObject }.single { it.getValue("name").jsonPrimitive.content == "create_first_dashboard" }
        val call = RpcEscrituras.createFirstDashboard(panel)
        assertEquals("create_first_dashboard", call.function)
        assertEquals(f.getValue("keys").jsonArray.map { it.jsonPrimitive.content }.toSet(), call.params.keys)
        assertEquals(JsonPrimitive("Casa"), call.params["label"])
    }

    @Test
    fun lasTarjetasVanEnOrdenConSusAjustesTambienLasDesconocidas() {
        val sent = RpcEscrituras.saveDashboardWidgets(panel).params.getValue("widgets").jsonArray.map { it.jsonObject }
        val keys = vector.getValue("widget_keys").jsonArray.map { it.jsonPrimitive.content }.toSet()
        sent.forEach { assertEquals(keys, it.keys) }
        assertEquals(listOf("total_balance", "de_otra_version"), sent.map { it.getValue("kind").jsonPrimitive.content })
        assertEquals(listOf("2x1", "2x2"), sent.map { it.getValue("size").jsonPrimitive.content })
        assertEquals(settings, sent[1]["settings"])
    }

    @Test
    fun cambiarElNombreDejaLaPosicionYDevuelveLaVersionTalCual() {
        val params = RpcEscrituras.renameDashboard(panel).params
        assertEquals(JsonNull, params["place"])
        assertEquals(JsonPrimitive(seen), params["seen"])
        assertEquals(JsonPrimitive("Casa"), params["label"])
    }

    @Test
    fun laFilaDelServidorOrdenaSusTarjetas() {
        val row = """{"id":"d1","household_id":"h","name":"Casa","position":2,"updated_at":"$seen","dashboard_widgets":[
            {"id":"w2","kind":"de_otra_version","size":"2x2","settings":{"meta":"g1"},"position":1},
            {"id":"w1","kind":"total_balance","size":"2x1","settings":{},"position":0}]}"""
        assertEquals(panel.copy(name = "Casa"), Json.decodeFromString<DashboardRow>(row).dashboard)
    }

    @Test
    fun faltanLasTablasSoloConSusCodigos() {
        listOf("PGRST205", "PGRST202", "42P01", "42883").forEach { assertTrue(it, AppError.Unknown(it).isMissingDashboards) }
        assertFalse(AppError.Unknown("42501").isMissingDashboards)
        assertFalse(AppError.Network.isMissingDashboards)
    }
}
