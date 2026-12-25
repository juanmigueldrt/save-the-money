package com.savethemoney.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Los casos de `testdata/vectors/undo.json`. */
class UndoTest {
    private val file = Json.parseToJsonElement(File("../../testdata/vectors/undo.json").readText()).jsonObject

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.contentOrNull

    private fun check(group: String, step: (JsonObject) -> UndoStep) =
        file.getValue(group).jsonArray.map { it.jsonObject }.forEach { assertEquals(it.text("name"), it.text("step"), step(it).name.lowercase()) }

    @Test
    fun createdRowsFollowSharedVectors() = check("created") { UndoStep.created(it.text("saved"), it.text("now") != null, it.text("now")) }

    @Test
    fun changedRowsFollowSharedVectors() = check("changed") {
        UndoStep.changed(it.text("saved"), it.text("now") != null, it.text("now"), it.getValue("asBefore").jsonPrimitive.boolean)
    }
}
