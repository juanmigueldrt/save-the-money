package com.savethemoney.android.ui

import com.savethemoney.android.data.AiRequest
import com.savethemoney.android.data.AlmacenEnMemoria
import com.savethemoney.android.data.ClaveIa
import com.savethemoney.android.data.CsvImportRow
import com.savethemoney.android.data.CsvRowReview
import com.savethemoney.android.data.EleccionIa
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.Recurrence
import com.savethemoney.android.data.RecurrenceUnit
import com.savethemoney.android.data.RespuestaHttp
import com.savethemoney.android.data.TransporteIa
import com.savethemoney.android.data.TransporteServidor
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import javax.crypto.KeyGenerator

/**
 * Cada pago de la propuesta tiene un id que no se repite: su hoja, «Quitar», «Deshacer» y cada cambio lo buscan por él.
 * El caso: la persona cambia un pago con una fila de un recibo (Netflix de noviembre) y luego «Pedir otra cosa» trae otra
 * fila del mismo recibo (Netflix de diciembre). Sin ids distintos, los dos pagos se tocaban a la vez: cambiar uno cambiaba
 * el otro, y «Quitar» los quitaba los dos y «Deshacer» solo devolvía uno. Con las dos claves, antes y después de quitar,
 * recuperar, «Reintentar» y «Deshacer todo». Servidor y Anthropic simulados, sin clave real; datos inventados.
 */
class IdsDePagoTest {
    private val clave = "sk-ant-api03-clave-inventada-de-prueba-p3Wn"
    private val dia = LocalDate.of(2026, 12, 17)
    private val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val conAcceso = "{\"autorizada\":true,\"activa\":true,\"es_dueno\":false,\"tope_centimos\":2000,\"gastado_centimos\":880,\"queda_centimos\":1120,\"limita\":\"persona\",\"mes\":\"2026-12\",\"renueva\":\"2027-01-01T00:00:00Z\"}"
    private val anual = Recurrence(1, RecurrenceUnit.Year)

    /** Netflix (1 y 2) y Disney (3 y 4) van en la primera tanda; Spotify (151 y 152), en la segunda. */
    private val noviembre = setOf(1)
    private val diciembre = setOf(2)
    private val disney = setOf(3, 4)
    private val spotify = setOf(151, 152)
    private val suscripcion = noviembre + diciembre + disney + spotify

    private val filas = (1..152).map { l ->
        val (fecha, concepto) = when (l) {
            1 -> dia.minusMonths(1) to "NETFLIX.COM 17/11"
            2 -> dia to "NETFLIX.COM 17/12"
            3 -> dia.minusMonths(1) to "DISNEY PLUS 09/11"
            4 -> dia to "DISNEY PLUS 09/12"
            151 -> dia.minusMonths(1) to "SPOTIFY 05/11"
            152 -> dia to "SPOTIFY 05/12"
            else -> dia.minusDays(l.toLong() % 28) to "Compra $l"
        }
        CsvImportRow(l, MovementDraft("cuenta", null, fecha, if (l in suscripcion) -1_299 else -(1_000L + l), concepto, importHash = "h$l"))
    }

    private enum class Clave { Compartida, Propia }

    private fun conLasDos(prueba: suspend (Clave) -> Unit) = runBlocking { for (c in Clave.entries) prueba(c) }

    /**
     * La IA de mentira. Con [NOVIEMBRE] en el texto marca solo la fila 1; con otro, todas las suscripciones de la tanda.
     * Con [aMedias], la primera tanda de Spotify con otro texto no responde: queda a medias para «Reintentar».
     */
    private inner class Ia(val c: Clave, var aMedias: Boolean = false) {
        private suspend fun llama(cuerpo: String, lineas: List<Int>): RespuestaHttp {
            val marca = if (NOVIEMBRE in cuerpo) lineas.filter { it in noviembre } else lineas.filter { it in suscripcion }
            if (aMedias && NOVIEMBRE !in cuerpo && lineas.any { it in spotify }) {
                aMedias = false
                return RespuestaHttp(if (c == Clave.Compartida) 503 else 529, "")
            }
            val f = marca.joinToString(",") { "{\"fila\":$it,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"}" }
            return if (c == Clave.Compartida) {
                RespuestaHttp(200, "{\"entendida\":true,\"filas\":[$f],\"descartadas\":0,\"queda_centimos\":1120}")
            } else {
                val json = "{\"entendida\":true,\"filas\":[$f]}"
                RespuestaHttp(200, "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":${AiRequest.jsonString(json)}}]}")
            }
        }

        private val servidor = object : TransporteServidor {
            override suspend fun rpc(nombre: String, argumentos: JsonObject) = RespuestaHttp(200, conAcceso)
            override suspend fun importar(cuerpo: String) =
                llama(cuerpo, Json.parseToJsonElement(cuerpo).jsonObject["filas"]!!.jsonArray.map { it.jsonObject["fila"]!!.jsonPrimitive.content.toInt() })
            override suspend fun renuevaSesion() = true
        }

        private val anthropic = TransporteIa { _, cuerpo ->
            val l = Regex("""\\"fila\\":(\d+)""").findAll(cuerpo).map { it.groupValues[1].toInt() }.toList()
            // Sin filas es la comprobación de la clave: la acepta.
            if (l.isEmpty()) RespuestaHttp(200, "{}") else llama(cuerpo, l)
        }

        suspend fun modelo(): IaModel {
            val ia = IaModel(ClaveIa(AlmacenEnMemoria()) { aes }, anthropic, servidor, AlmacenEnMemoria()) { dia }
            ia.cuenta = "cuenta-a"
            if (c == Clave.Propia) {
                assertEquals(null, ia.comprueba(clave).second)
                ia.cambiaPermiso(true)
            }
            ia.cargaEstado()
            if (c == Clave.Propia) ia.elige(EleccionIa.Propia) else ia.cambiaPermisoServidor(true)
            return ia
        }
    }

    private suspend fun PeticionIa.pideTodo(ia: IaModel, loQueFalta: Boolean = false) =
        pide(ia, filas, "EUR", emptyList(), loQueFalta = loQueFalta) { emptySet() }

    private fun PeticionIa.pagoDe(lineas: Set<Int>) = propuesta!!.pagos.single { it.lineas.toSet() == lineas }

    /** Lo que abre la hoja del pago: el primero con ese id (Pantalla32). */
    private fun PeticionIa.hojaDe(lineas: Set<Int>) = propuesta!!.pagos.first { it.id == pagoDe(lineas).id }

    private fun PeticionIa.sinIdsRepetidos(caso: String) {
        val ids = propuesta!!.pagos.map { it.id }
        assertEquals("$caso: ids repetidos en $ids", ids.size, ids.toSet().size)
        for (p in propuesta!!.pagos) assertEquals("$caso: la hoja de ${p.lineas} abre ese pago", p.lineas, hojaDe(p.lineas.toSet()).lineas)
    }

    /**
     * Pide Netflix de noviembre, le cambia la frecuencia a anual (ya es de la persona) y «Pedir otra cosa» con todas las
     * suscripciones: Netflix de diciembre sale como pago aparte del mismo recibo.
     */
    private suspend fun cambiadoYOtraCosa(ia: Ia): Pair<IaModel, PeticionIa> {
        val modelo = ia.modelo()
        val pet = PeticionIa().apply { texto = NOVIEMBRE }
        pet.pideTodo(modelo)
        assertEquals("${ia.c}: solo noviembre", noviembre, pet.propuesta!!.lineas)
        pet.cambia(pet.pagoDe(noviembre).id) { it.conFrecuencia(anual) }
        pet.sinIdsRepetidos("${ia.c}, antes de pedir otra cosa")

        pet.pidiendoOtra = true
        pet.texto = "Marca mis suscripciones"
        pet.pideTodo(modelo)
        assertTrue("${ia.c}: diciembre sale aparte", pet.propuesta!!.pagos.any { it.lineas.toSet() == diciembre })
        return modelo to pet
    }

    @Test
    fun pedirOtraCosaTrasCambiarUnPagoNoRepiteIds() = conLasDos { c ->
        val (_, pet) = cambiadoYOtraCosa(Ia(c))

        pet.sinIdsRepetidos("$c, tras pedir otra cosa")
        assertEquals("$c: noviembre sigue anual", anual, pet.pagoDe(noviembre).frecuencia)
    }

    /** Cambiar uno no cambia el otro del mismo recibo. */
    @Test
    fun cambiarUnoNoCambiaElOtroDelMismoRecibo() = conLasDos { c ->
        val (_, pet) = cambiadoYOtraCosa(Ia(c))

        pet.cambia(pet.pagoDe(diciembre).id) { it.copy(marcado = false, tuyo = true) }

        assertEquals("$c: diciembre desmarcado", false, pet.pagoDe(diciembre).marcado)
        assertEquals("$c: noviembre sigue marcado", true, pet.pagoDe(noviembre).marcado)
        assertEquals("$c: y anual", anual, pet.pagoDe(noviembre).frecuencia)
    }

    /** «Quitar» quita solo ese y «Deshacer» lo devuelve sin perder el otro. */
    @Test
    fun quitarYRecuperarSoloTocaEsePago() = conLasDos { c ->
        for (quitado in listOf(noviembre, diciembre)) {
            val (_, pet) = cambiadoYOtraCosa(Ia(c))
            val caso = "$c, quitando $quitado"
            val todas = pet.propuesta!!.lineas

            val revision = pet.quita(pet.pagoDe(quitado).id, CsvRowReview())
            assertEquals("$caso: solo sale ese", todas - quitado, pet.propuesta!!.lineas)
            pet.sinIdsRepetidos("$caso, tras quitar")

            pet.deshazQuitar(revision, emptySet(), filas)
            assertEquals("$caso: vuelven todos", todas, pet.propuesta!!.lineas)
            pet.sinIdsRepetidos("$caso, tras recuperar")
            assertEquals("$caso: noviembre sigue anual", anual, pet.pagoDe(noviembre).frecuencia)
        }
    }

    /** A medias tras «Pedir otra cosa»: «Reintentar» junta Spotify sin repetir ids, y quitar luego sigue tocando uno. */
    @Test
    fun reintentarTrasPedirOtraCosaNoRepiteIds() = conLasDos { c ->
        val ia = Ia(c, aMedias = true)
        val (modelo, pet) = cambiadoYOtraCosa(ia)
        assertTrue("$c: a medias", pet.estado is EstadoIa.Parcial)
        pet.sinIdsRepetidos("$c, a medias")

        pet.pideTodo(modelo, loQueFalta = true)

        assertEquals("$c: todo", suscripcion, pet.propuesta!!.lineas)
        pet.sinIdsRepetidos("$c, tras reintentar")
        assertEquals("$c: noviembre sigue anual", anual, pet.pagoDe(noviembre).frecuencia)
        pet.quita(pet.pagoDe(diciembre).id, CsvRowReview())
        assertEquals("$c: solo sale diciembre", suscripcion - diciembre, pet.propuesta!!.lineas)
    }

    /** «Deshacer todo» y recuperarlo devuelve los mismos pagos, sin ids repetidos; y pedir de nuevo tampoco los repite. */
    @Test
    fun deshacerTodoYRecuperarNoRepiteIds() = conLasDos { c ->
        val (modelo, pet) = cambiadoYOtraCosa(Ia(c))
        val antes = pet.propuesta!!.pagos.map { it.lineas to it.frecuencia }.toSet()

        pet.deshazTodo(CsvRowReview())
        pet.recupera(CsvRowReview(), emptySet(), filas)
        assertEquals("$c: los mismos pagos", antes, pet.propuesta!!.pagos.map { it.lineas to it.frecuencia }.toSet())
        pet.sinIdsRepetidos("$c, tras recuperar todo")

        pet.deshazTodo(CsvRowReview())
        pet.pideTodo(modelo)
        pet.sinIdsRepetidos("$c, tras deshacer todo y pedir")
    }

    private companion object {
        const val NOVIEMBRE = "Marca solo Netflix de noviembre"
    }
}
