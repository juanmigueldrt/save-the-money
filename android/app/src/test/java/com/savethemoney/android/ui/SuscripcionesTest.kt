package com.savethemoney.android.ui

import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.BudgetCategory
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.RecurringSeries
import com.savethemoney.android.data.RpcEscrituras
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.panel.EstadoTarjeta
import com.savethemoney.android.ui.panel.datosSuscripciones
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** El icono de un pago fijo y la tarjeta Suscripciones, con el servidor en memoria. Datos inventados. */
class SuscripcionesTest {
    private class Servidor(val real: InMemoryFinance = InMemoryFinance()) : FinanceService by real {
        var sinRed = false
        var fallaElIcono = false
        override suspend fun recurringSeries(householdId: String) = if (sinRed) throw AppError.Network else real.recurringSeries(householdId)
        override suspend fun setRecurringIcon(series: RecurringSeries, icon: String?) =
            if (fallaElIcono) throw AppError.Network else real.setRecurringIcon(series, icon)
    }

    private val servidor = Servidor()
    private val finance = FinanceModel(Household("h", "Casa"), servidor, today = { LocalDate.of(2026, 12, 21) })
    private val planning get() = finance.planning

    private fun suscripcion(id: String = "s1", startsOn: String = "2026-01-28", icon: String? = null) =
        RecurringSeries(id, "h", "Música", amountMinor = 699, startsOn = startsOn, icon = icon)

    @Test
    fun elIconoSeGuardaAlApuntarYAlCambiar() = runBlocking {
        finance.load()
        planning.save(suscripcion(icon = "music.note"))
        assertEquals("music.note", servidor.real.recurringSeries("h").single().icon)

        // Cambiar otra cosa no lo quita, y la versión leída sirve para el siguiente cambio.
        planning.save(planning.series.single().copy(amountMinor = 799))
        assertEquals("music.note", planning.series.single().icon)

        planning.save(planning.series.single().copy(icon = null))
        assertNull(servidor.real.recurringSeries("h").single().icon)
        assertEquals(799L, planning.series.single().amountMinor)
    }

    @Test
    fun siFallaElIconoLoDemasQuedaGuardadoYSeDice() = runBlocking {
        finance.load()
        servidor.fallaElIcono = true
        planning.save(suscripcion(icon = "music.note"))
        assertEquals(1, planning.series.size)
        assertEquals(PlanningModel.ICON_NOT_SAVED, planning.error)

        servidor.fallaElIcono = false
        planning.save(planning.series.single().copy(icon = "music.note"))
        assertEquals("music.note", planning.series.single().icon)
    }

    @Test
    fun lasClavesDelIconoSonLasDeLaFuncion() {
        val expected = Json.parseToJsonElement(File("../../testdata/vectors/rpc_suscripciones.json").readText()).jsonObject.getValue("functions").jsonArray.single().jsonObject
        val call = RpcEscrituras.setRecurringIcon(suscripcion(), null)
        assertEquals(expected.getValue("name").jsonPrimitive.content, call.function)
        assertEquals(expected.getValue("keys").jsonArray.map { it.jsonPrimitive.content }.toSet(), call.params.keys)
        assertEquals("quitarlo se manda, no se omite", JsonNull, call.params["icon_name"])
    }

    @Test
    fun queIconoSeVe() {
        val salud = BudgetCategory("c1", "h", "Salud", icon = "cross.case")
        assertEquals("el elegido manda", Iconos.cloud, iconoPago(suscripcion(icon = "cloud"), salud))
        assertEquals("sin elegir, el de su categoría", Iconos.heart, iconoPago(suscripcion(), salud))
        assertEquals("sin nada, el de su tipo", Iconos.tv, iconoPago(suscripcion()))
        assertEquals("uno que esta versión no conoce", Iconos.house, iconoPago(suscripcion(icon = "pawprint").copy(kind = RecurringKind.Essential)))
        assertEquals("ninguno repetido", ICONOS_DE_PAGO.size, ICONOS_DE_PAGO.map { it.simbolo }.toSet().size)
    }

    @Test
    fun laTarjetaDistingueCargarFallarYVacio() = runBlocking {
        servidor.sinRed = true
        finance.load()
        assertEquals(EstadoTarjeta.Error, datosSuscripciones(finance))
        servidor.sinRed = false
        finance.load()
        assertEquals(EstadoTarjeta.Vacia, datosSuscripciones(finance))
        planning.save(suscripcion("futura", startsOn = "2027-01-15"))
        val soloFutura = (datosSuscripciones(finance) as EstadoTarjeta.Lista).datos.list
        assertTrue("aún no suma nada", soloFutura.ranking.isEmpty())
        assertEquals("pero se ve", listOf("futura"), soloFutura.later.map { it.series.id })
        planning.save(suscripcion())
        assertEquals(1, (datosSuscripciones(finance) as EstadoTarjeta.Lista).datos.list.ranking.size)
    }
}
