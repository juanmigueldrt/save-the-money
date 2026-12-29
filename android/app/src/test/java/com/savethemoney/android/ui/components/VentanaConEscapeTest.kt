package com.savethemoney.android.ui.components

import android.view.Window
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

/** La ventana con Escape delante sigue pasando todo lo demás a la actividad, también los métodos `default` de Java. */
class VentanaConEscapeTest {
    @Test
    fun todoLoQueNoEsEscapeLlegaALaActividad() {
        val llegan = mutableListOf<String>()
        val actividad = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Window.Callback::class.java)) { _, metodo, _ ->
            llegan += metodo.name + metodo.parameterTypes.size
            when (metodo.returnType) {
                Boolean::class.javaPrimitiveType -> false
                else -> null
            }
        } as Window.Callback
        val ventana = VentanaConEscape(actividad) { true }
        val metodos = Window.Callback::class.java.methods.filter { it.name != "dispatchKeyEvent" }
        metodos.forEach { m ->
            val args = m.parameterTypes.map { cualquiera(it) }.toTypedArray()
            // Si no se pasa a la actividad, corre el `default` de la interfaz (en las pruebas, el del android.jar, que lanza): no llega.
            runCatching { m.invoke(ventana, *args) }
        }
        assertEquals(metodos.map { it.name + it.parameterTypes.size }.sorted(), llegan.sorted())
    }

    /** Un valor cualquiera del tipo, sin nulos donde se comprueban: las clases de Android de las pruebas no se pueden construir, así que se reservan. */
    private fun cualquiera(tipo: Class<*>): Any? = when {
        tipo == Boolean::class.javaPrimitiveType -> false
        tipo == Int::class.javaPrimitiveType -> 0
        tipo == List::class.java -> mutableListOf<Any>()
        tipo.isInterface -> Proxy.newProxyInstance(javaClass.classLoader, arrayOf(tipo)) { _, _, _ -> null }
        // Las abstractas (ActionMode) no se pueden reservar; la ventana no las mira.
        java.lang.reflect.Modifier.isAbstract(tipo.modifiers) -> null
        else -> reserva.invoke(inseguro, tipo)
    }

    private val claseInsegura = Class.forName("sun.misc.Unsafe")
    private val inseguro = claseInsegura.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
    private val reserva = claseInsegura.getMethod("allocateInstance", Class::class.java)
}
