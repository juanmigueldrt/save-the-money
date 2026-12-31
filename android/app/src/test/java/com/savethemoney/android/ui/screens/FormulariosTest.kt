package com.savethemoney.android.ui.screens

import com.savethemoney.android.ui.Cambios
import com.savethemoney.android.ui.foto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * La lista de formularios que preguntan antes de salir. Un formulario nuevo va aquí y lleva `recuerdaCambios` con todos sus campos:
 * si falta una de las dos cosas, falla.
 */
class FormulariosTest {
    /** Cada formulario y lo que recuerda sin ser un campo: qué hay abierto encima, en qué paso está o lo que pone la app sola (un id, por ejemplo). */
    private val formularios: Map<String, Set<String>> = mapOf(
        "DialogoNombre" to emptySet(),
        "Pantalla02" to emptySet(),
        "Pantalla03" to emptySet(),
        "EditarVarios" to setOf("selector", "eligeFecha"),
        "HojaAjusteSaldo" to emptySet(),
        "HojaIncluye" to emptySet(),
        "Pantalla07" to setOf("autoCategoria", "parecidos", "selector", "eligeFecha", "confirmaBorrar"),
        "Pantalla09" to emptySet(),
        "HojaPago" to setOf("eligeCuenta", "eligeDia"),
        "Pantalla12" to setOf("elige"),
        "Pantalla13" to setOf("eligiendo", "quitando"),
        "Pantalla15" to setOf("propuesta"),
        "Pantalla21" to setOf("selector", "eligeFecha", "confirmar"),
        "Pantalla24" to setOf("eligeFecha", "eligeCuenta", "confirmar"),
        "HojaPrecio" to setOf("eligeFecha"),
        "DialogoEscribir" to emptySet(),
        "Pantalla66" to setOf("confirmar"),
        "Pantalla32" to setOf("selector", "tocada", "pagoAbierto", "preguntaPermiso", "loQueFaltaAlEnviar"),
        "Pantalla35" to setOf("eligeFecha"),
        "Pantalla38" to setOf("eligeFecha"),
        "Pantalla39" to setOf("encima"),
        "Pantalla41" to setOf("eligeFecha", "eligeCuenta"),
        "Pantalla42" to setOf("encima", "eligeFecha"),
        "Pantalla44" to setOf("haLlegado", "eligeFecha"),
        "Pantalla45" to setOf("eligeFecha", "selector", "confirmar"),
        "rememberConfirmacion" to emptySet(),
        "Pantalla48" to setOf("tocado"),
        "Pantalla51" to setOf("eligeFecha"),
        "DialogoNota" to emptySet(),
        "Pantalla55" to setOf("paso", "eligeFecha", "renombra"),
        "Pantalla56" to setOf("eligeFecha"),
        "Pantalla62" to emptySet(),
        "Pantalla67" to setOf("idCompra", "eligeCuenta", "eligeFecha"),
        "HojaDarAcceso" to setOf("errorUsuario", "errorLimite", "errorGeneral", "enviando"),
        "HojaPersona" to setOf("errorLimite", "errorGeneral", "enviando"),
    )

    /** Se escribe, pero no hay nada que guardar. */
    private val noGuardan = mapOf(
        "Pantalla01" to "entrar en la cuenta",
        "Pantalla20" to "búsqueda",
        "HojaAnadir" to "búsqueda",
        "Pantalla33" to "la palabra que confirma el borrado",
        "Pantalla65" to "la contraseña que confirma el borrado",
        "CampoClave" to "la clave de Anthropic: se guarda al comprobarla y lo escrito no se conserva",
        "CampoPeticion" to "la petición a la IA, que vive con la importación hasta «Importar»",
    )

    private class Funcion(val nombre: String, val texto: String) {
        /** Los argumentos de cada `recuerdaCambios`, sin la acción ni la clave. */
        val cambios = Regex("""(?m)recuerdaCambios\((.*)\)$""").findAll(texto).map { it.groupValues[1].replace(Regex(""", (accion|clave|ocupado|cierra) = .*"""), "") }.toList()

        /** Lo que recuerda y puede cambiar. */
        val estados = Regex("""va[rl] (\w+)(?: by| =) remember(?:Saveable)?(?:\([^\n]*?\))? \{ mutable\w+""").findAll(texto).map { it.groupValues[1] }.toList()

        val seEscribe = Regex("""\bCampo(?:Nombre|Numero|Importe)\(|\bBasicTextField\(|\bCampoBusqueda\(|\b(?:Filled|Outlined)Field\(""").containsMatchIn(texto.substringAfter('\n'))
        val guarda = "R.string.comun_guardar)" in texto
    }

    private val funciones = File("src/main/java/com/savethemoney/android/ui").walk()
        .filter { it.extension == "kt" && it.name != "SinGuardar.kt" }
        .flatMap { archivo ->
            val texto = archivo.readText()
            val inicios = Regex("""(?m)^(?:(?:private|internal|suspend|inline) )*fun (?:<[^>]*> )?(?:\w+\.)?(\w+)\(""").findAll(texto).toList()
            inicios.mapIndexed { i, m -> Funcion(m.groupValues[1], texto.substring(m.range.first, inicios.getOrNull(i + 1)?.range?.first ?: texto.length)) }
        }.toList()

    @Test
    fun laListaTieneTodosLosFormularios() {
        assertEquals(formularios.keys.sorted(), funciones.filter { it.cambios.isNotEmpty() }.map { it.nombre }.sorted())
    }

    /** Un formulario nuevo: guarda con un botón, o se escribe en algo que recuerda él mismo. */
    @Test
    fun ningunFormularioSeQuedaFuera() {
        val fuera = funciones.filter { it.cambios.isEmpty() && it.nombre !in noGuardan && (it.guarda || it.seEscribe) && it.estados.any { e -> Regex("""\{ $e = it""").containsMatchIn(it.texto) } }
            .map { it.nombre }.filter { it !in piezas }
        assertEquals("sin `recuerdaCambios`", emptyList<String>(), fuera)
    }

    /** Los propios campos: lo que recuerdan es si tienen el foco. */
    private val piezas = setOf("CampoNombre", "CampoImporte", "FilaEscribir", "FilledField", "OutlinedField", "FieldText", "SuffixField", "CampoPanel")

    @Test
    fun cadaFormularioMiraTodosSusCampos() = funciones.filter { it.cambios.isNotEmpty() }.forEach { f ->
        val mirados = f.cambios.joinToString()
        val sinMirar = f.estados.filterNot { Regex("""\b$it\b""").containsMatchIn(mirados) }.toSet()
        assertEquals(f.nombre, formularios[f.nombre], sinMirar)
    }

    /** «Importar del banco» guarda sus campos en el modelo. */
    @Test
    fun importarMiraLoQueSeElige() {
        val mirados = funciones.single { it.nombre == "Pantalla32" }.cambios.single()
        val campos = Regex("""(?m)^    var (\w+) by""").findAll(File("src/main/java/com/savethemoney/android/ui/ImportacionCsv.kt").readText()).map { it.groupValues[1] }.toSet()
        // El texto va con su nombre, y lo demás es cómo va la importación.
        val otros = setOf("textoCsv", "formatoGuardado", "aviso", "revisando", "empezada", "enCurso", "error", "hecho")
        assertEquals(campos - otros, Regex("""\be\.(\w+)""").findAll(mirados).map { it.groupValues[1] }.toSet())
    }

    /** Cambiar uno solo de los campos, sea cual sea, ya es un cambio. */
    @Test
    fun cualquierCampoCuenta() = funciones.flatMap { f -> f.cambios.map { f.nombre to it } }.forEach { (nombre, argumentos) ->
        val campos = argumentos.split(", ")
        campos.indices.forEach { i ->
            val cambios = Cambios()
            cambios.mira(foto(campos), foto(campos.mapIndexed { j, c -> if (j == i) "otro" else c }), null)
            assertTrue("$nombre: ${campos[i]}", cambios.hay)
        }
    }

    /** Un enlace cierra el formulario que haya. El que no ocupa toda la pantalla dice cómo; volver atrás se llevaría también la de debajo. */
    @Test
    fun soloElDeTodaLaPantallaSeCierraVolviendoAtras() {
        val llamada = Regex("""(?m)recuerdaCambios\((.*)\)$""")
        funciones.forEach { f ->
            llamada.findAll(f.texto).forEach { m ->
                val dentro = f.texto.substring(0, m.range.first).endsWith("val cambios = ") || f.nombre == "EditarVarios"
                assertEquals(f.nombre, dentro, ", cierra = " in m.groupValues[1])
            }
        }
    }

    /** Con lo escrito a la vista, un id nuevo apuntaría la compra otra vez si se vuelve a tocar «Comprar» (al girar el móvil antes de cerrarse, por ejemplo). */
    @Test
    fun elIdDeLaCompraSoloCambiaAlVaciarElImporte() {
        val comprar = funciones.single { it.nombre == "Pantalla67" }.texto.substringAfter("fun comprar(").substringBefore("\n    }\n")
        val cambio = "idCompra = UUID.randomUUID().toString()"
        val siFaltaElPlan = comprar.substringAfter("if (!completa) {").substringBefore("\n        }\n")
        assertEquals("solo cambia ahí", 1, comprar.split(cambio).size - 1)
        assertTrue("cambia al quedarse abierta", cambio in siFaltaElPlan)
        assertTrue("y a la vez se vacía", "escrito = \"\"" in siFaltaElPlan)
    }

    /** Lo que va en una hoja o un diálogo pregunta también al cerrarla. */
    @Test
    fun lasHojasPreguntanAlCerrarse() {
        val enHoja = funciones.filter { it.cambios.isNotEmpty() && ("val cambios = recuerdaCambios(" in it.texto) && it.nombre != "rememberConfirmacion" }
        enHoja.forEach { assertTrue(it.nombre, "cambios.EnEstaCapa()" in it.texto) }
        assertTrue("form.cambios.EnEstaCapa()" in funciones.single { it.nombre == "HojaConfirmar" }.texto)
        val hojas = formularios.keys.filter { it.startsWith("Hoja") || it.startsWith("Dialogo") }
        assertEquals(emptyList<String>(), hojas - enHoja.map { it.nombre }.toSet())
    }
}
