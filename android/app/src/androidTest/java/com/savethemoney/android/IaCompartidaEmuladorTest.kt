package com.savethemoney.android

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.savethemoney.android.data.AlmacenEnMemoria
import com.savethemoney.android.data.ClaveIa
import com.savethemoney.android.data.CsvImporter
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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
import java.time.ZoneId
import javax.crypto.KeyGenerator

/**
 * Lo que la revisión del PR 235 (ORC-550) deja para el emulador: la hoja del permiso del servidor una sola vez (también
 * tras girar), cambiar de cuenta con una importación en marcha, más de 10 tandas que esperan sin error y se cortan con
 * «Parar», lo que leen TalkBack y la letra al 200 %, el aviso azul una sola vez y la renovación en una zona de América.
 * Servidor simulado y sin clave real: no sale nada a la red. Datos inventados.
 *
 * `./gradlew connectedDebugAndroidTest`, con un solo emulador en marcha.
 */
@RunWith(AndroidJUnit4::class)
class IaCompartidaEmuladorTest {
    @get:Rule
    val rule = createComposeRule()

    private val contexto = InstrumentationRegistry.getInstrumentation().targetContext
    private fun texto(id: Int, vararg args: Any) = contexto.getString(id, *args)

    private val dia = LocalDate.of(2026, 12, 17)
    private val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val conAcceso = "{\"autorizada\":true,\"activa\":true,\"es_dueno\":false,\"tope_centimos\":2000,\"gastado_centimos\":880,\"queda_centimos\":1120,\"limita\":\"persona\",\"mes\":\"2026-12\",\"renueva\":\"2027-01-01T00:00:00Z\"}"

    private fun lineas(cuerpo: String) = Json.parseToJsonElement(cuerpo).jsonObject["filas"]!!.jsonArray.map { it.jsonObject["fila"]!!.jsonPrimitive.content.toInt() }

    private fun nadaEncaja(cuerpo: String) = RespuestaHttp(200, "{\"entendida\":true,\"filas\":[],\"descartadas\":0,\"queda_centimos\":1120}").also { lineas(cuerpo) }

    /** `ia_estado` dice [estado]; cada `ia-importar` se apunta y lo contesta [alImportar]. */
    private class Servidor(val estado: String, val alImportar: suspend (Int, String) -> RespuestaHttp) : TransporteServidor {
        val cuerpos = java.util.Collections.synchronizedList(mutableListOf<String>())
        override suspend fun rpc(nombre: String, argumentos: JsonObject) = RespuestaHttp(200, estado)
        override suspend fun importar(cuerpo: String): RespuestaHttp {
            cuerpos += cuerpo
            return alImportar(cuerpos.size, cuerpo)
        }
        override suspend fun renuevaSesion() = true
    }

    private val sinRed = TransporteIa { _, _ -> RespuestaHttp(200, "{}") }

    private fun sesion(
        servidor: TransporteServidor,
        zona: ZoneId = ZoneId.of("Europe/Madrid"),
        almacen: AlmacenEnMemoria = AlmacenEnMemoria(),
        propia: TransporteIa = sinRed,
    ): Session {
        val ia = IaModel(ClaveIa(almacen) { aes }, propia, servidor, AlmacenEnMemoria(), { zona }) { dia }
        return Session(InMemoryBackend(), InMemoryFinance(), isDemo = true, today = { dia }, ia = ia)
    }

    /** Un extracto inventado de [n] filas, ya en «Revisar filas», con la petición escrita. */
    private suspend fun importando(session: Session, n: Int, csv: String = extracto(n)) {
        seedSample(session)
        session.start()
        val finance = session.finance!!
        val tabla = CsvTable.parse(csv)
        val cuenta = finance.activeAccounts.first().id
        finance.importacion = ImportacionCsv(cuenta, null).apply {
            textoCsv = csv
            nombre = "extracto-inventado.csv"
            this.tabla = tabla
            mapeo = CsvMapping.detect(tabla)!!
            revisando = true
            ia.texto = "Marca mis suscripciones"
        }
        check(CsvImporter.rows(tabla, CsvMapping.detect(tabla)!!, cuenta).size == n)
    }

    private fun extracto(n: Int) = buildString {
        append("Fecha;Concepto;Importe\n")
        for (i in 1..n) append("%02d/%02d/2026;COMPRA INVENTADA %d;-%d,%02d\n".format(1 + i % 28, 1 + i % 12, i, 1 + i % 90, i % 100))
    }

    private fun pinta(session: Session, ruta: Route, fuente: Float = 1f) {
        val nav = Nav(listOf(Route.Ajustes, ruta))
        rule.setContent { Pinta(session, nav, fuente) }
    }

    @androidx.compose.runtime.Composable
    private fun Pinta(session: Session, nav: Nav, fuente: Float) {
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density, fuente)) {
            StmTheme(false, Pareja.Original) {
                CompositionLocalProvider(LocalSession provides session) { ScreenFor(nav.current, nav) }
            }
        }
    }

    @Test
    fun laHojaDelServidorSaleLaPrimeraVezYNoVuelveTrasEnviarNiTrasGirar() {
        val servidor = Servidor(conAcceso) { _, c -> nadaEncaja(c) }
        val session = sesion(servidor)
        runBlocking { importando(session, 3) }
        val restaurar = StateRestorationTester(rule)
        val nav = Nav(listOf(Route.ImportarCsv()))
        restaurar.setContent { Pinta(session, nav, 1f) }

        rule.onNodeWithContentDescription(texto(R.string.ia_enviar)).performScrollTo().performClick()
        rule.onNodeWithText(texto(R.string.ia_antes_de_enviar)).assertIsDisplayed()
        // Girar con la hoja abierta: sigue ahí y no se ha enviado nada.
        restaurar.emulateSavedInstanceStateRestore()
        rule.onNodeWithText(texto(R.string.ia_antes_de_enviar)).assertIsDisplayed()
        assertEquals(0, servidor.cuerpos.size)

        rule.onNodeWithText(texto(R.string.ia_enviar)).performClick()
        rule.waitUntil(10_000) { servidor.cuerpos.size == 1 }
        restaurar.emulateSavedInstanceStateRestore()
        rule.onNodeWithContentDescription(texto(R.string.ia_enviar)).performScrollTo().performClick()
        rule.waitUntil(10_000) { servidor.cuerpos.size == 2 }

        assertEquals("no vuelve a salir", 0, rule.onAllNodesWithText(texto(R.string.ia_antes_de_enviar)).fetchSemanticsNodes().size)
    }

    /** Netflix (filas 1 y 2) va en la primera tanda con 148 compras de relleno; Spotify (151 y 152), en la segunda. */
    private val dosTandas = buildString {
        append("Fecha;Concepto;Importe\n")
        append("17/11/2026;NETFLIX.COM 17/11;-12,99\n17/12/2026;NETFLIX.COM 17/12;-12,99\n")
        for (i in 1..148) append("%02d/12/2026;COMPRA INVENTADA %d;-%d,00\n".format(1 + i % 28, i, 1 + i % 90))
        append("05/11/2026;SPOTIFY 05/11;-10,99\n05/12/2026;SPOTIFY 05/12;-10,99\n")
    }

    /** La función propone las suscripciones de la tanda; la segunda contesta [http] con [cuerpo]. */
    private fun cortaEnLaSegunda(http: Int, cuerpo: String) = Servidor(conAcceso) { n, c -> if (n == 2) RespuestaHttp(http, cuerpo) else propone(c) }

    /** Lo que contesta la función a una tanda: las suscripciones que lleva. */
    private fun propone(cuerpo: String): RespuestaHttp {
        val filas = Json.parseToJsonElement(cuerpo).jsonObject["filas"]!!.jsonArray.map { it.jsonObject }
        val f = filas.filter { o -> o["concepto"]!!.jsonPrimitive.content.let { "NETFLIX" in it || "SPOTIFY" in it } }
            .joinToString(",") { "{\"fila\":${it["fila"]!!.jsonPrimitive.content},\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"}" }
        return RespuestaHttp(200, "{\"entendida\":true,\"filas\":[$f],\"descartadas\":0,\"queda_centimos\":1120}")
    }

    private val dosSinMirar get() = contexto.resources.getQuantityString(R.plurals.ia_sin_mirar, 2, 2)

    /**
     * «Parar» mientras mira la segunda tanda: no sale nada más, lo de la primera (Netflix) se enseña a medias con lo que
     * falta, y «Reintentar» manda solo la segunda.
     */
    @Test
    fun pararAMitadEnsenaLoMiradoYReintentarSoloMandaLoQueFalta() {
        val enLaSegunda = CompletableDeferred<Unit>()
        val servidor = Servidor(conAcceso) { n, c ->
            if (n == 2) {
                enLaSegunda.complete(Unit)
                CompletableDeferred<Unit>().await()
            }
            propone(c)
        }
        val session = sesion(servidor)
        runBlocking { importando(session, 152, dosTandas) }
        session.ia.cambiaPermisoServidor(true)
        pinta(session, Route.ImportarCsv())

        rule.onNodeWithContentDescription(texto(R.string.ia_enviar)).performScrollTo().performClick()
        rule.waitUntil(10_000) { enLaSegunda.isCompleted }
        rule.onNodeWithContentDescription(texto(R.string.ia_parar)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(dosSinMirar).performScrollTo().assertIsDisplayed()
        Thread.sleep(1_000)
        assertEquals("tras «Parar» no sale nada más", 2, servidor.cuerpos.size)

        rule.onNodeWithText(texto(R.string.comun_reintentar)).performScrollTo().performClick()
        rule.waitUntil(10_000) { servidor.cuerpos.size == 3 }
        rule.waitForIdle()

        assertEquals("solo las dos de Spotify", 2, lineas(servidor.cuerpos[2]).size)
        assertEquals(0, rule.onAllNodesWithText(dosSinMirar).fetchSemanticsNodes().size)
    }

    /**
     * «Deshacer todo» mientras reintenta: corta lo que piensa, no sale nada más y lo ya mirado se descarta, así que
     * enviarlo otra vez lo manda todo.
     */
    @Test
    fun deshacerTodoMientrasReintentaLoCortaYLoDescartaTodo() {
        val enElReintento = CompletableDeferred<Unit>()
        val suelta = CompletableDeferred<Unit>()
        val servidor = Servidor(conAcceso) { n, c ->
            when (n) {
                2 -> RespuestaHttp(503, "")
                3 -> {
                    enElReintento.complete(Unit)
                    suelta.await()
                    propone(c)
                }
                else -> propone(c)
            }
        }
        val session = sesion(servidor)
        runBlocking { importando(session, 152, dosTandas) }
        session.ia.cambiaPermisoServidor(true)
        pinta(session, Route.ImportarCsv())

        rule.onNodeWithContentDescription(texto(R.string.ia_enviar)).performScrollTo().performClick()
        rule.waitUntil(10_000) { servidor.cuerpos.size == 2 }
        rule.onNodeWithText(dosSinMirar).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(texto(R.string.comun_reintentar)).performScrollTo().performClick()
        rule.waitUntil(10_000) { enElReintento.isCompleted }
        rule.onNodeWithText(texto(R.string.ia_deshacer_todo)).performScrollTo().performClick()
        suelta.complete(Unit)
        rule.waitForIdle()
        Thread.sleep(1_000)

        assertEquals("tras «Deshacer todo» no sale nada más", 3, servidor.cuerpos.size)
        assertEquals("lo que llega tarde no trae nada", 0, rule.onAllNodesWithText(dosSinMirar).fetchSemanticsNodes().size)

        rule.onNodeWithContentDescription(texto(R.string.ia_enviar)).performScrollTo().performClick()
        rule.waitUntil(10_000) { servidor.cuerpos.size == 5 }
        assertEquals("lo mirado se descartó: sale todo", 152, servidor.cuerpos.drop(3).sumOf { lineas(it).size })
    }

    /**
     * Con una propuesta a medias, «Reintentar» junto al aviso de lo que no se ha mirado manda solo lo que falta. Netflix va
     * en la primera tanda con las compras de relleno y Spotify, en la segunda, que la primera vez no responde.
     */
    @Test
    fun reintentarJuntoALaPropuestaAMediasSoloMandaLoQueFalta() {
        val servidor = cortaEnLaSegunda(503, "")
        val session = sesion(servidor)
        runBlocking { importando(session, 152, dosTandas) }
        session.ia.cambiaPermisoServidor(true)
        pinta(session, Route.ImportarCsv())

        rule.onNodeWithContentDescription(texto(R.string.ia_enviar)).performScrollTo().performClick()
        rule.waitUntil(10_000) { servidor.cuerpos.size == 2 }
        rule.onNodeWithText(dosSinMirar).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(texto(R.string.comun_reintentar)).performScrollTo().performClick()
        rule.waitUntil(10_000) { servidor.cuerpos.size == 3 }
        rule.waitForIdle()

        assertEquals("solo las dos de Spotify", 2, lineas(servidor.cuerpos[2]).size)
        assertEquals(0, rule.onAllNodesWithText(contexto.resources.getQuantityString(R.plurals.ia_sin_mirar, 2, 2)).fetchSemanticsNodes().size)
    }

    /** Anthropic de mentira para la clave propia: apunta cuántas filas lleva cada tanda y no propone nada. */
    private class Anthropic : TransporteIa {
        val tandas = java.util.Collections.synchronizedList(mutableListOf<Int>())
        override suspend fun envia(clave: String, cuerpo: String): RespuestaHttp {
            val n = Regex("""\\"fila\\":(\d+)""").findAll(cuerpo).count()
            // Sin filas es la comprobación de la clave: la acepta.
            if (n == 0) return RespuestaHttp(200, "{}")
            tandas += n
            val json = "{\"entendida\":true,\"filas\":[]}"
            return RespuestaHttp(200, "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":${com.savethemoney.android.data.AiRequest.jsonString(json)}}]}")
        }
    }

    /**
     * A medias tras un límite, la IA apagada o el acceso retirado, «Reintentar» no serviría y no sale: con su clave
     * guardada sale «Usar mi clave», que paga solo las dos filas que faltan; sin clave, [sinClave], lo de TEXTOS.md.
     */
    private fun aMediasSinReintentar(http: Int, cuerpo: String, conClave: Boolean, sinClave: Int = R.string.ia_usar_mi_propia_clave) {
        val sinMirar = contexto.resources.getQuantityString(R.plurals.ia_sin_mirar, 2, 2)
        val anthropic = Anthropic()
        val servidor = cortaEnLaSegunda(http, cuerpo)
        val session = sesion(servidor, propia = anthropic)
        runBlocking {
            importando(session, 152, dosTandas)
            if (conClave) {
                session.ia.comprueba("sk-ant-api03-clave-inventada-de-prueba-k7Qm")
                session.ia.cambiaPermiso(true)
                session.ia.elige(com.savethemoney.android.data.EleccionIa.Compartida)
            }
        }
        assertEquals(conClave, session.ia.guardada)
        session.ia.cambiaPermisoServidor(true)
        pinta(session, Route.ImportarCsv())

        rule.onNodeWithContentDescription(texto(R.string.ia_enviar)).performScrollTo().performClick()
        rule.waitUntil(10_000) { servidor.cuerpos.size == 2 }
        rule.onNodeWithText(sinMirar).performScrollTo().assertIsDisplayed()
        assertEquals("sin «Reintentar»", 0, rule.onAllNodesWithText(texto(R.string.comun_reintentar)).fetchSemanticsNodes().size)
        if (conClave) {
            rule.onNodeWithText(texto(R.string.ia_usar_mi_clave)).performScrollTo().performClick()
            rule.waitUntil(10_000) { anthropic.tandas.isNotEmpty() }
            rule.waitForIdle()
            assertEquals("solo las dos de Spotify, con su clave", listOf(2), anthropic.tandas.toList())
            assertEquals(2, servidor.cuerpos.size)
        } else {
            rule.onNodeWithText(texto(sinClave)).performScrollTo().assertIsDisplayed()
            assertEquals(0, anthropic.tandas.size)
        }
    }

    private val limite = "{\"error\":{\"codigo\":\"limite_persona\",\"queda_centimos\":0}}"
    private val apagada = "{\"error\":{\"codigo\":\"ia_desactivada\"}}"
    private val retirado = "{\"error\":{\"codigo\":\"sin_autorizar\"}}"

    @Test
    fun aMediasTrasElLimiteConClaveSaleUsarMiClave() = aMediasSinReintentar(402, limite, conClave = true)

    @Test
    fun aMediasTrasElLimiteSinClaveSaleUsarMiPropiaClave() = aMediasSinReintentar(402, limite, conClave = false)

    @Test
    fun aMediasConLaIaApagadaConClaveSaleUsarMiClave() = aMediasSinReintentar(403, apagada, conClave = true)

    @Test
    fun aMediasConLaIaApagadaSinClaveSaleUsarMiPropiaClave() = aMediasSinReintentar(403, apagada, conClave = false)

    @Test
    fun aMediasSinAccesoConClaveSaleUsarMiClave() = aMediasSinReintentar(403, retirado, conClave = true)

    @Test
    fun aMediasSinAccesoSinClaveSalePonerMiClave() = aMediasSinReintentar(403, retirado, conClave = false, sinClave = R.string.ia_poner_mi_clave)

    @Test
    fun alEntrarOtraCuentaConUnaImportacionEnMarchaNoSaleNingunaTandaMas() {
        val primera = CompletableDeferred<Unit>()
        val suelta = CompletableDeferred<Unit>()
        val servidor = Servidor(conAcceso) { n, c ->
            if (n == 1) {
                primera.complete(Unit)
                withContext(NonCancellable) { suelta.await() }
            }
            nadaEncaja(c)
        }
        val session = sesion(servidor)
        runBlocking { importando(session, 400) }
        session.ia.cambiaPermisoServidor(true)
        pinta(session, Route.ImportarCsv())

        rule.onNodeWithContentDescription(texto(R.string.ia_enviar)).performScrollTo().performClick()
        rule.waitUntil(10_000) { primera.isCompleted }
        // Como Session.signIn con otra cuenta: primero se corta, luego cambia el token.
        session.ia.entraOtraVez()
        session.ia.cuenta = "otra-cuenta-inventada"
        suelta.complete(Unit)
        rule.waitForIdle()
        Thread.sleep(1_000)

        assertEquals(1, servidor.cuerpos.size)
    }

    @Test
    fun unArchivoDeMasDeDiezTandasEsperaSinErrorYPararLoCorta() {
        val servidor = Servidor(conAcceso) { n, c ->
            if (n == 11) RespuestaHttp(429, "{\"error\":{\"codigo\":\"demasiadas_seguidas\",\"reintentar_en\":30}}", "30") else nadaEncaja(c)
        }
        val session = sesion(servidor)
        runBlocking { importando(session, 1_600) }
        session.ia.cambiaPermisoServidor(true)
        pinta(session, Route.ImportarCsv())

        rule.onNodeWithContentDescription(texto(R.string.ia_enviar)).performScrollTo().performClick()
        rule.waitUntil(20_000) { servidor.cuerpos.size == 11 }
        // Esperando los 30 s: el avance de siempre, sin «La IA no responde».
        Thread.sleep(2_000)
        assertEquals(0, rule.onAllNodesWithText(texto(R.string.ia_no_responde)).fetchSemanticsNodes().size)
        rule.onNodeWithContentDescription(texto(R.string.ia_parar)).performClick()
        Thread.sleep(35_000)

        assertEquals("tras «Parar» no sale nada más", 11, servidor.cuerpos.size)
    }

    @Test
    fun conLetraAl200LaTarjetaDeGastoSeLeeDeUnaVezYLaRenovacionVaEnHoraDeAmerica() {
        val session = sesion(Servidor(conAcceso) { _, c -> nadaEncaja(c) }, ZoneId.of("America/New_York"))
        runBlocking {
            seedSample(session)
            session.start()
            session.ia.cargaEstado()
        }
        pinta(session, Route.ClaveIa, fuente = 2f)

        // En Nueva York, las 00:00 UTC del 1 de enero aún son el 31 de diciembre.
        val leido = texto(R.string.ia_tu_gasto_leido, "diciembre", "8,80 dólares", "20", "11,20 dólares", "31 de diciembre")
        rule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(leido)), useUnmergedTree = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun elAvisoAzulSaleUnaSolaVez() {
        // Ya tenía su clave antes de la compartida: guardada sin cuenta, como la dejaba la versión anterior.
        val almacen = AlmacenEnMemoria()
        val antes = ClaveIa(almacen) { aes }.apply { cuenta = "x" }
        assertTrue(antes.guarda("sk-ant-api03-clave-inventada-de-prueba-k7Qm", dia))
        for (n in listOf("clave", "comprobada")) almacen.valores[n] = almacen.valores.remove("$n.x")!!
        val session = sesion(Servidor(conAcceso) { _, c -> nadaEncaja(c) }, almacen = almacen)
        runBlocking {
            seedSample(session)
            session.start()
            session.ia.cargaEstado()
        }
        assertTrue(session.ia.guardada)
        assertEquals(null, session.ia.eleccion)
        val nav = Nav(listOf(Route.Ajustes, Route.ClaveIa))
        rule.setContent { Pinta(session, nav, 1f) }
        rule.onNodeWithText(texto(R.string.ia_ya_puedes_sin_tu_clave)).assertIsDisplayed()

        // Cerrar la pantalla y volver a abrirla.
        rule.runOnIdle { nav.back() }
        rule.runOnIdle { nav.go(Route.ClaveIa) }
        rule.waitForIdle()

        assertEquals(0, rule.onAllNodesWithText(texto(R.string.ia_ya_puedes_sin_tu_clave)).fetchSemanticsNodes().size)
        assertEquals("cerrarla no elige nada", null, session.ia.eleccion)
    }
}
