package com.savethemoney.android.ui.components

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.savethemoney.android.data.MovementText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** Teclear en un campo no pierde ni desordena letras, guarde lo que guarde el formulario (ORC-508). */
class CampoEscritoTest {
    /**
     * El teclado, el campo y su formulario. Como en Compose: si al pintar el campo trae otro texto que el del teclado, este se reinicia
     * y la tecla que venía de camino se pierde.
     */
    private class Tecleo(var valor: String = "", comoSeGuarda: (String) -> String = { it }) {
        val escrito = CampoEscrito(valor, comoSeGuarda)
        private var teclado = escrito.campo
        private var reiniciado = false

        fun pinta() {
            escrito.recibe(valor)
            reiniciado = escrito.campo.text != teclado.text
            teclado = escrito.campo
        }

        private fun manda(nuevo: TextFieldValue) {
            if (reiniciado) {
                reiniciado = false
                return
            }
            teclado = nuevo
            escrito.escribe(nuevo)?.let { valor = it }
        }

        /** Sin pausas: cada tecla llega nada más pintar la anterior. Con [juntas], se pinta una vez cada tantas. */
        fun teclea(letras: String, juntas: Int = 1) = letras.forEachIndexed { i, letra ->
            val donde = teclado.selection.start
            manda(TextFieldValue(teclado.text.replaceRange(donde, donde, letra.toString()), TextRange(donde + 1)))
            if (i % juntas == juntas - 1) pinta()
        }

        fun borra() {
            val donde = teclado.selection.start
            manda(TextFieldValue(teclado.text.removeRange(donde - 1, donde), TextRange(donde - 1)))
            pinta()
        }

        fun cursor(donde: Int) {
            manda(teclado.copy(selection = TextRange(donde)))
            pinta()
        }
    }

    private val formas = mapOf<String, (String) -> String>("tal cual" to { it }, "en mayúsculas" to MovementText::display, "sin espacios" to { it.replace(" ", "") })

    @Test
    fun tecleandoSinPausasNoSePierdeNada() = formas.forEach { (forma, comoSeGuarda) ->
        listOf(1, 2, 3).forEach { juntas ->
            val t = Tecleo(comoSeGuarda = comoSeGuarda)
            t.teclea("rueba rueba", juntas)
            t.pinta()
            assertEquals(forma, comoSeGuarda("rueba rueba"), t.valor)
            assertEquals(forma, TextRange(11), t.escrito.campo.selection)
        }
    }

    @Test
    fun borrarYEscribirEnMedioDejaElCursorDondeEstaba() = formas.forEach { (forma, comoSeGuarda) ->
        val t = Tecleo(comoSeGuarda = comoSeGuarda)
        t.teclea("supermecado")
        t.cursor(7)
        t.teclea("xr")
        assertEquals(forma, TextRange(9), t.escrito.campo.selection)
        t.cursor(8)
        t.borra()
        t.cursor(8)
        assertEquals(forma, comoSeGuarda("supermercado"), t.valor)
        assertEquals(forma, TextRange(8), t.escrito.campo.selection)
    }

    /** Al editar un movimiento importado, su concepto no está en mayúsculas: mirarlo no lo cambia. */
    @Test
    fun abrirYMoverElCursorNoCambiaNada() {
        val t = Tecleo("Panadería", MovementText::display)
        t.pinta()
        t.cursor(3)
        assertEquals("Panadería", t.valor)
        assertEquals(TextRange(3), t.escrito.campo.selection)
        assertNull(t.escrito.escribe(t.escrito.campo.copy(selection = TextRange(1))))
    }

    @Test
    fun loQuePoneElFormularioSiCambiaElCampo() {
        val t = Tecleo(comoSeGuarda = MovementText::display)
        t.teclea("pan")
        t.valor = "12,50"
        t.pinta()
        assertEquals(TextFieldValue("12,50", TextRange(5)), t.escrito.campo)
        t.valor = ""
        t.pinta()
        assertEquals("", t.escrito.campo.text)
    }

    @Test
    fun enMayusculasCadaLetraSigueEnSuSitio() {
        assertEquals("CAFÉ Y PIÑA 2", mayusculasEnSuSitio("café y piña 2"))
        assertEquals("STRAßE", mayusculasEnSuSitio("straße"))
    }

    /** Ningún otro sitio lleva por su cuenta lo escrito ni le devuelve al campo otro texto. */
    @Test
    fun todosLosCamposSiguenLaRegla() {
        val fuentes = File("src/main/java/com/savethemoney/android/ui").walk().filter { it.extension == "kt" && it.name != "CampoEscrito.kt" }.associate { it.name to it.readText() }
        assertEquals(emptySet<String>(), fuentes.filterValues { "TextFieldValue(" in it }.keys)
        val cambiaAlEscribir = Regex("""(?:\{|->)\s*\w+ = (?:MovementText\.display\((?:it|texto)\)|(?:it|texto)\.(?:uppercase|lowercase|filter|take|trim|replace)\b)""")
        assertEquals(emptyList<String>(), fuentes.flatMap { (nombre, texto) -> cambiaAlEscribir.findAll(texto).map { "$nombre: ${it.value}" } })
    }
}
