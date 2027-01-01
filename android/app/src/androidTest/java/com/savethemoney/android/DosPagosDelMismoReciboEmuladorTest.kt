package com.savethemoney.android

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import javax.crypto.KeyGenerator

/**
 * ORC-550 en la pantalla de verdad (IdsDePagoTest prueba la lógica): dos pagos del mismo recibo. Se cambia el de Netflix de
 * noviembre, «Pedir otra cosa» trae el de diciembre, la hoja de cada uno abre el suyo, «Quitar» cierra la hoja y quita solo
 * ese, y «Deshacer» lo devuelve. Cambiar «Qué es» no deja la hoja en blanco. Guarda una captura por paso en los archivos de
 * la app (`capturas-ids/`). Servidor de mentira y extracto inventado; sin red ni claves reales.
 *
 * `./gradlew connectedDebugAndroidTest`, con un solo emulador en marcha.
 */
@RunWith(AndroidJUnit4::class)
class DosPagosDelMismoReciboEmuladorTest {
    @get:Rule
    val rule = createComposeRule()

    private val contexto = InstrumentationRegistry.getInstrumentation().targetContext
    private fun texto(id: Int, vararg args: Any) = contexto.getString(id, *args)

    private val dia = LocalDate.of(2026, 12, 17)
    private val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val conAcceso = "{\"autorizada\":true,\"activa\":true,\"es_dueno\":false,\"tope_centimos\":2000,\"gastado_centimos\":880,\"queda_centimos\":1120,\"limita\":\"persona\",\"mes\":\"2026-12\",\"renueva\":\"2027-01-01T00:00:00Z\"}"

    /** Netflix de noviembre y de diciembre, Disney y compras de relleno en septiembre: una sola tanda. */
    private val extracto = buildString {
        append("Fecha;Concepto;Importe\n")
        append("17/11/2026;NETFLIX.COM 17/11;-12,99\n17/12/2026;NETFLIX.COM 17/12;-12,99\n")
        append("09/11/2026;DISNEY PLUS 09/11;-8,99\n09/12/2026;DISNEY PLUS 09/12;-8,99\n")
        for (i in 1..26) append("%02d/09/2026;COMPRA INVENTADA %d;-%d,00\n".format(i, i, 1 + i % 90))
    }

    /** Con [NOVIEMBRE] en la petición marca solo Netflix de noviembre; con otra, Netflix y Disney. */
    private class Servidor(val estado: String) : TransporteServidor {
        val cuerpos = java.util.Collections.synchronizedList(mutableListOf<String>())
        override suspend fun rpc(nombre: String, argumentos: JsonObject) = RespuestaHttp(200, estado)
        override suspend fun importar(cuerpo: String): RespuestaHttp {
            cuerpos += cuerpo
            val filas = Json.parseToJsonElement(cuerpo).jsonObject["filas"]!!.jsonArray.map { it.jsonObject }
            val marca = filas.filter { o ->
                val c = o["concepto"]!!.jsonPrimitive.content
                if (NOVIEMBRE in cuerpo) c == "NETFLIX.COM 17/11" else "NETFLIX" in c || "DISNEY" in c
            }
            val f = marca.joinToString(",") { "{\"fila\":${it["fila"]!!.jsonPrimitive.content},\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"}" }
            return RespuestaHttp(200, "{\"entendida\":true,\"filas\":[$f],\"descartadas\":0,\"queda_centimos\":1120}")
        }
        override suspend fun renuevaSesion() = true
    }

    private val carpeta by lazy { File(contexto.getExternalFilesDir(null), "capturas-ids").apply { deleteRecursively(); mkdirs() } }

    /** La pantalla entera, como `adb screencap`: en el emulador sin ventana, la captura de Compose no funciona. */
    private fun captura(nombre: String) {
        rule.waitForIdle()
        Thread.sleep(600)
        val pantalla = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        File(carpeta, "$nombre.png").outputStream().use { pantalla.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /**
     * Los botones con «Opciones de NETFLIX…»: primero los «›» de los pagos, que van encima, y después los «⋯» de las filas
     * de «Las demás» (las de un pago quitado vuelven ahí).
     */
    private fun netflix() = rule.onAllNodes(hasContentDescription(texto(R.string.importar_csv_opciones_de, "NETFLIX"), substring = true))

    private lateinit var peticion: com.savethemoney.android.ui.PeticionIa

    /** Cuántos pagos de Netflix hay en la propuesta. */
    private fun pagosNetflix() = peticion.propuesta?.pagos.orEmpty().count { "NETFLIX" in it.grupo.name }
    private fun fechas(f: String) = rule.onAllNodesWithText(f, substring = true, useUnmergedTree = true).fetchSemanticsNodes().size
    private val enHoja get() = rule.onAllNodesWithText(texto(R.string.ia_filas_de_este_pago)).fetchSemanticsNodes().size

    /**
     * Abre la hoja del pago de Netflix número [i] y dice qué fila enseña: «17 nov» o «17 dic». Lo que hay detrás (una fila de
     * Netflix en «Las demás») también lleva fecha: cuenta lo que la hoja añade.
     */
    private fun abre(i: Int): String {
        val nov = fechas("17 nov")
        val dic = fechas("17 dic")
        netflix()[i].performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("la hoja está abierta", 1, enHoja)
        val masNov = fechas("17 nov") - nov
        val masDic = fechas("17 dic") - dic
        assertEquals("la hoja enseña una sola fila de Netflix", 1, masNov + masDic)
        return if (masNov == 1) "17 nov" else "17 dic"
    }

    private fun cierra() {
        rule.onNodeWithText(texto(R.string.ia_listo)).performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("la hoja se ha cerrado", 0, enHoja)
    }

    @Test
    fun dosPagosDelMismoReciboSeTocanPorSeparado() {
        val servidor = Servidor(conAcceso)
        val ia = IaModel(ClaveIa(AlmacenEnMemoria()) { aes }, TransporteIa { _, _ -> RespuestaHttp(200, "{}") }, servidor, AlmacenEnMemoria()) { dia }
        val session = Session(InMemoryBackend(), InMemoryFinance(), isDemo = true, today = { dia }, ia = ia)
        runBlocking {
            seedSample(session)
            session.start()
            val finance = session.finance!!
            val tabla = CsvTable.parse(extracto)
            finance.importacion = ImportacionCsv(finance.activeAccounts.first().id, null).apply {
                textoCsv = extracto
                nombre = "extracto-inventado.csv"
                this.tabla = tabla
                mapeo = CsvMapping.detect(tabla)!!
                revisando = true
                this.ia.texto = NOVIEMBRE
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

        // 1. Solo Netflix de noviembre; se cambia a «Pago recurrente» desde su hoja.
        rule.onNodeWithContentDescription(texto(R.string.ia_enviar)).performScrollTo().performClick()
        rule.waitUntil(10_000) { pagosNetflix() == 1 }
        captura("1-solo-noviembre")
        assertEquals("17 nov", abre(0))
        rule.onNodeWithText(texto(R.string.ia_pago_recurrente)).performScrollTo().performClick()
        rule.waitForIdle()
        captura("2-hoja-tras-cambiar-que-es")
        assertEquals("cambiar «Qué es» no deja la hoja en blanco", 1, enHoja)
        assertEquals("sigue enseñando su fila", 1, fechas("17 nov"))
        cierra()

        // 2. «Pedir otra cosa» trae Netflix de diciembre: dos pagos del mismo recibo.
        rule.onNodeWithText(texto(R.string.ia_pedir_otra)).performScrollTo().performClick()
        rule.runOnIdle { peticion.texto = "Marca mis suscripciones" }
        rule.onNodeWithContentDescription(texto(R.string.ia_enviar)).performScrollTo().performClick()
        rule.waitUntil(10_000) { pagosNetflix() == 2 }
        captura("3-dos-pagos-de-netflix")

        // 3. La hoja de cada uno abre el suyo.
        val primero = abre(0)
        captura("4-hoja-del-primero")
        cierra()
        val segundo = abre(1)
        captura("5-hoja-del-segundo")
        cierra()
        assertEquals("cada hoja es de su pago", setOf("17 nov", "17 dic"), setOf(primero, segundo))

        // 4. «Quitar» el de diciembre cierra la hoja y quita solo ese.
        val deDiciembre = if (segundo == "17 dic") 1 else 0
        abre(deDiciembre)
        rule.onNodeWithText(texto(R.string.ia_quitar)).performScrollTo().performClick()
        rule.waitForIdle()
        captura("6-tras-quitar-diciembre")
        assertEquals("«Quitar» cierra la hoja", 0, enHoja)
        assertEquals("queda un pago de Netflix", 1, pagosNetflix())
        assertEquals("y es el de noviembre", "17 nov", abre(0))
        cierra()

        // 5. «Deshacer» lo devuelve, y cada hoja sigue abriendo el suyo.
        rule.onNodeWithText(texto(R.string.comun_deshacer)).performClick()
        rule.waitUntil(5_000) { pagosNetflix() == 2 }
        captura("7-tras-deshacer")
        val tras = (0..1).map { abre(it).also { cierra() } }
        assertEquals("vuelven los dos, cada uno con el suyo", setOf("17 nov", "17 dic"), tras.toSet())
    }

    private companion object {
        const val NOVIEMBRE = "Marca solo Netflix de noviembre"
    }
}
