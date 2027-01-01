package com.savethemoney.android

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.savethemoney.android.data.AlmacenEnMemoria
import com.savethemoney.android.data.ClaveIa
import com.savethemoney.android.data.CsvMapping
import com.savethemoney.android.data.CsvTable
import com.savethemoney.android.data.InMemoryBackend
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.RespuestaHttp
import com.savethemoney.android.data.TransporteIa
import com.savethemoney.android.data.TransporteServidor
import com.savethemoney.android.ui.IaModel
import com.savethemoney.android.ui.ImportacionCsv
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.Session
import com.savethemoney.android.ui.screens.ScreenFor
import com.savethemoney.android.ui.theme.Pareja
import com.savethemoney.android.ui.theme.StmTheme
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import javax.crypto.KeyGenerator

/**
 * ORC-550 en la pantalla de verdad: en una propuesta a medias, quitar un pago desde su hoja y tocar «Reintentar» solo
 * manda lo que falta, y el pago quitado no vuelve. La lógica la prueba QuitarYReintentarTest; esto mira los botones.
 * Servidor de mentira y extracto inventado; sin red ni claves reales.
 *
 * `./gradlew connectedDebugAndroidTest`, con un solo emulador en marcha.
 */
@RunWith(AndroidJUnit4::class)
class QuitarYReintentarEmuladorTest {
    @get:Rule
    val rule = createComposeRule()

    private val contexto = InstrumentationRegistry.getInstrumentation().targetContext
    private fun texto(id: Int, vararg args: Any) = contexto.getString(id, *args)

    private val dia = LocalDate.of(2026, 12, 17)
    private val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val conAcceso = "{\"autorizada\":true,\"activa\":true,\"es_dueno\":false,\"tope_centimos\":2000,\"gastado_centimos\":880,\"queda_centimos\":1120,\"limita\":\"persona\",\"mes\":\"2026-12\",\"renueva\":\"2027-01-01T00:00:00Z\"}"

    /**
     * Netflix y Disney van en la primera tanda con 146 compras de relleno; Spotify (las dos últimas filas), en la
     * segunda. Con Disney, quitar Netflix no deja la propuesta vacía.
     */
    private val dosTandas = buildString {
        append("Fecha;Concepto;Importe\n")
        append("17/11/2026;NETFLIX.COM 17/11;-12,99\n17/12/2026;NETFLIX.COM 17/12;-12,99\n")
        append("09/11/2026;DISNEY PLUS 09/11;-8,99\n09/12/2026;DISNEY PLUS 09/12;-8,99\n")
        for (i in 1..146) append("%02d/12/2026;COMPRA INVENTADA %d;-%d,00\n".format(1 + i % 28, i, 1 + i % 90))
        append("05/11/2026;SPOTIFY 05/11;-10,99\n05/12/2026;SPOTIFY 05/12;-10,99\n")
    }

    /** La función de la IA: la segunda tanda no responde la primera vez (503); las demás proponen las suscripciones. */
    private class Servidor(val estado: String) : TransporteServidor {
        val cuerpos = java.util.Collections.synchronizedList(mutableListOf<String>())
        override suspend fun rpc(nombre: String, argumentos: JsonObject) = RespuestaHttp(200, estado)
        override suspend fun importar(cuerpo: String): RespuestaHttp {
            cuerpos += cuerpo
            if (cuerpos.size == 2) return RespuestaHttp(503, "")
            val filas = Json.parseToJsonElement(cuerpo).jsonObject["filas"]!!.jsonArray.map { it.jsonObject }
            val f = filas.filter { o -> o["concepto"]!!.jsonPrimitive.content.let { "NETFLIX" in it || "DISNEY" in it || "SPOTIFY" in it } }
                .joinToString(",") { "{\"fila\":${it["fila"]!!.jsonPrimitive.content},\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"}" }
            return RespuestaHttp(200, "{\"entendida\":true,\"filas\":[$f],\"descartadas\":0,\"queda_centimos\":1120}")
        }
        override suspend fun renuevaSesion() = true
    }

    private fun lineas(cuerpo: String) = Json.parseToJsonElement(cuerpo).jsonObject["filas"]!!.jsonArray.map { it.jsonObject["fila"]!!.jsonPrimitive.content.toInt() }

    /**
     * Los botones con «Opciones de [nombre]…»: primero los «›» de los pagos, que van encima, y después los «⋯» de las filas
     * de «Las demás» (las de un pago quitado vuelven ahí).
     */
    private fun opcionesDe(nombre: String) = rule.onAllNodes(hasContentDescription(texto(R.string.importar_csv_opciones_de, nombre), substring = true))

    private lateinit var peticion: com.savethemoney.android.ui.PeticionIa

    /** Cuántos pagos de la propuesta se llaman [nombre]. */
    private fun pagos(nombre: String) = peticion.propuesta?.pagos.orEmpty().count { nombre in it.grupo.name }

    @Test
    fun unPagoQuitadoNoVuelveAlReintentar() {
        val servidor = Servidor(conAcceso)
        val ia = IaModel(ClaveIa(AlmacenEnMemoria()) { aes }, TransporteIa { _, _ -> RespuestaHttp(200, "{}") }, servidor, AlmacenEnMemoria()) { dia }
        val session = Session(InMemoryBackend(), InMemoryFinance(), isDemo = true, today = { dia }, ia = ia)
        runBlocking {
            seedSample(session)
            session.start()
            val finance = session.finance!!
            val tabla = CsvTable.parse(dosTandas)
            finance.importacion = ImportacionCsv(finance.activeAccounts.first().id, null).apply {
                textoCsv = dosTandas
                nombre = "extracto-inventado.csv"
                this.tabla = tabla
                mapeo = CsvMapping.detect(tabla)!!
                revisando = true
                this.ia.texto = "Marca mis suscripciones"
            }
        }
        peticion = session.finance!!.importacion!!.ia
        session.ia.cambiaPermisoServidor(true)
        val nav = Nav(listOf(Route.Ajustes, Route.ImportarCsv()))
        rule.setContent {
            StmTheme(false, Pareja.Original) {
                CompositionLocalProvider(LocalSession provides session) { ScreenFor(nav.current, nav) }
            }
        }

        // A medias: Netflix y Disney propuestos, las dos de Spotify sin mirar.
        rule.onNodeWithContentDescription(texto(R.string.ia_enviar)).performScrollTo().performClick()
        rule.waitUntil(10_000) { servidor.cuerpos.size == 2 }
        rule.waitForIdle()
        assertEquals("Netflix propuesto", 1, pagos("NETFLIX"))

        // Quitar Netflix desde su hoja.
        opcionesDe("NETFLIX").onFirst().performScrollTo().performClick()
        rule.onNodeWithText(texto(R.string.ia_quitar)).performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("ya no está propuesto", 0, pagos("NETFLIX"))

        rule.onNodeWithText(texto(R.string.comun_reintentar)).performScrollTo().performClick()
        rule.waitUntil(10_000) { servidor.cuerpos.size == 3 }
        rule.waitForIdle()
        rule.waitUntil(10_000) { pagos("SPOTIFY") == 1 }

        // Van por su línea del CSV, con la cabecera en la 1: Spotify está en la 152 y la 153.
        assertEquals("solo las dos de Spotify", listOf(152, 153), lineas(servidor.cuerpos[2]).sorted())
        assertEquals("Netflix no vuelve", 0, pagos("NETFLIX"))
        assertEquals("Disney sigue", 1, pagos("DISNEY"))
        assertTrue("ni queda a medias", rule.onAllNodesWithText(contexto.resources.getQuantityString(R.plurals.ia_sin_mirar, 2, 2)).fetchSemanticsNodes().isEmpty())
    }
}
