package com.savethemoney.android.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Dos botones juntos: a la par solo si a los dos les cabe en su mitad la palabra más larga. */
class DosBotonesTest {
    @Test
    fun siAAlgunoNoLeCabeSuPalabraMasLargaVanUnoDebajoDelOtro() {
        // 256 de ancho y 8 de separación: 124 cada mitad.
        assertFalse(vanApilados(124, 90, 256, 8, letraGrande = false))
        assertTrue("«Cancelar» no cabe en su mitad", vanApilados(125, 90, 256, 8, letraGrande = false))
        assertTrue("el otro tampoco", vanApilados(90, 140, 256, 8, letraGrande = false))
        assertTrue("con la letra grande, siempre", vanApilados(10, 10, 256, 8, letraGrande = true))
    }

    /** Ningún par de botones se reparte la fila a medias por su cuenta: pasan por [DosBotones], que mira la palabra más larga. */
    @Test
    fun ningunParDeBotonesSeRepartePorSuCuenta() {
        val aMedias = Regex("""\bBoton\(.*Modifier\.weight\(1f\)""")
        val sueltos = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.flatMap { archivo ->
            val lineas = archivo.readLines()
            lineas.indices.drop(1).filter { aMedias.containsMatchIn(lineas[it]) && aMedias.containsMatchIn(lineas[it - 1]) }.map { "${archivo.name}:${it + 1}" }
        }.toList()
        assertEquals(emptyList<String>(), sueltos)
    }
}
