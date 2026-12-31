package com.savethemoney.android.ui.screens

import com.savethemoney.android.R
import com.savethemoney.android.ui.DeStringsXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * Lo que lee TalkBack en Ajustes › IA, «Quién puede usar mi clave» y los avisos del límite al importar: cada importe con
 * «dólares», nunca con «$» ni suelto. Con los textos de `strings.xml`; importes inventados.
 */
class LeidoIaTest {
    private val xml = File("src/main/res/values/strings.xml").readText()
    private val plurales = R.plurals::class.java.fields.associate { it.getInt(null) to it.name }

    private val t = object : TextosIa {
        override fun texto(id: Int, datos: List<Any>) = DeStringsXml.texto(id, *datos.toTypedArray())

        override fun plural(id: Int, cuantos: Int, datos: List<Any>) =
            xml.substringAfter("<plurals name=\"${plurales.getValue(id)}\">").substringBefore("</plurals>")
                .substringAfter("quantity=\"${if (cuantos == 1) "one" else "other"}\">").substringBefore("</item>").format(*datos.toTypedArray())
    }

    private val renueva = "1 de enero"

    private fun sinDolarSuelto(leido: String) = assertFalse(leido, "$" in leido)

    @Test
    fun tuGastoLlevaDolaresTambienEnLoQueQueda() {
        val leido = LeidoIa.tuGasto(t, "diciembre", 880, 2000, 1120, renueva)
        assertEquals("Tu gasto en diciembre: 8,80 dólares de 20. Te quedan 11,20 dólares. Se renueva el 1 de enero.", leido)
        sinDolarSuelto(leido)
    }

    /** En la hoja de otra persona no es «tu» gasto: «Le quedan», como lo escrito. */
    @Test
    fun laHojaDeUnaPersonaDiceLeQuedanConDolares() {
        val leido = LeidoIa.suGasto(t, "diciembre", 880, 2000, 1120, renueva)
        assertEquals("Gasto en diciembre: 8,80 dólares de 20. Le quedan 11,20 dólares. Se renueva el 1 de enero.", leido)
        sinDolarSuelto(leido)
    }

    @Test
    fun elGastoDeTodosLeeDolaresEnLoQueQuedaEntreTodos() {
        val conOtras = LeidoIa.gastoTotal(t, "diciembre", 3140, 10000, 6860, renueva, conOtras = true)
        assertEquals("Gasto en diciembre: 31,40 dólares de 100. Quedan 68,60 dólares entre todos. Se renueva el 1 de enero.", conOtras)
        val solo = LeidoIa.gastoTotal(t, "diciembre", 3140, 10000, 6860, renueva, conOtras = false)
        assertEquals("Gasto en diciembre: 31,40 dólares de 100. Quedan 68,60 dólares. Se renueva el 1 de enero.", solo)
        sinDolarSuelto(conOtras)
        sinDolarSuelto(solo)
    }

    @Test
    fun cadaPersonaLlevaLaUnidadEnSuLimite() {
        assertEquals("ivan. 8,80 dólares gastados, límite de 20 dólares.", LeidoIa.persona(t, "ivan", 880, 2000, enSuLimite = false))
        assertEquals("nora. Ha llegado a su límite de 10 dólares.", LeidoIa.persona(t, "nora", 1000, 1000, enSuLimite = true))
        assertEquals("marta (tú). 12,60 dólares gastados, sin límite propio.", LeidoIa.persona(t, "marta (tú)", 1260, null, enSuLimite = false))
        assertEquals("lucia. 0,40 dólares gastados, límite de 1 dólar.", LeidoIa.persona(t, "lucia", 40, 100, enSuLimite = false))
    }

    @Test
    fun laFilaDeQuienPuedeUsarLeeDolares() {
        assertEquals("2 personas y tú · 31,40 dólares en diciembre", LeidoIa.resumenPanel(t, 2, 3140, "diciembre"))
        assertEquals("1 persona y tú · 31,40 dólares en diciembre", LeidoIa.resumenPanel(t, 1, 3140, "diciembre"))
        assertEquals("Solo tú · 31,40 dólares en diciembre", LeidoIa.resumenPanel(t, 0, 3140, "diciembre"))
    }

    @Test
    fun losAvisosDelLimiteAlImportarLeenDolares() {
        assertEquals("Te quedan 0,03 dólares y esta petición puede costar más. Se renueva el 1 de enero.", LeidoIa.quedaPoco(t, 3, renueva))
        assertEquals(
            "Has llegado a tu límite de este mes. Son 20 dólares y se renueva el 1 de enero. Mientras, sigue a mano.",
            LeidoIa.limitePersona(t, 2000, renueva),
        )
    }

    /** Las pantallas no arman lo leído a mano: pasan por [LeidoIa], que es lo que se prueba aquí. */
    @Test
    fun lasPantallasUsanLeidoIa() {
        val leidos = listOf("ia_tu_gasto_leido", "ia_su_gasto_leido", "ia_gasto_total_leido", "ia_persona_leida", "ia_persona_en_su_limite_leida", "ia_persona_sin_limite_leida")
        for (pantalla in listOf("Pantalla68.kt", "QuienPuedeUsar.kt", "ImportarConIa.kt")) {
            val codigo = File("src/main/java/com/savethemoney/android/ui/screens/$pantalla").readText()
            for (l in leidos) assertFalse("$pantalla arma $l a mano", "R.string.$l" in codigo)
        }
    }
}
