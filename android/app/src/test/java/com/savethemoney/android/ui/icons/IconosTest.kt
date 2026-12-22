package com.savethemoney.android.ui.icons

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IconosTest {
    private val todos = Iconos::class.java.methods.filter { it.returnType == Icono::class.java }.map { it.invoke(Iconos) as Icono }

    private fun puntos(v: ImageVector) = (v.root[0] as VectorPath).pathData.size

    @Test
    fun todosLosTrazadosSeLeen() {
        assertEquals(92, todos.size)
        todos.forEach { i ->
            listOfNotNull(i.trazo(16f), i.trazo(24f), i.trazo(48f), i.mancha, i.reserva).forEach { assertTrue(i.nombre, puntos(it) > 3) }
        }
    }

    @Test
    fun elTamanoEligeElDibujo() {
        val casa = Iconos.house
        listOf(14f to 16f, 20f to 16f, 21f to 24f, 24f to 24f, 31f to 24f, 32f to 48f, 72f to 48f).forEach { (lado, dibujo) ->
            assertEquals("a $lado", dibujo, casa.trazo(lado).viewportWidth)
        }
    }

    @Test
    fun losSignosYLosAvisosNoLlevanMancha() {
        listOf(Iconos.plus, Iconos.x, Iconos.check, Iconos.arrowLeft, Iconos.ellipsis, Iconos.circleAlert, Iconos.triangleAlert, Iconos.wifiOff)
            .forEach { assertNull(it.nombre, it.mancha) }
        listOf(Iconos.house, Iconos.piggyBank, Iconos.umbrella).forEach {
            assertNotNull(it.nombre, it.mancha)
            assertNotNull(it.nombre, it.reserva)
        }
    }

    /** Los nombres anteriores apuntan todos a un icono del diseño. */
    @Test
    fun losNombresAnterioresExisten() {
        StmIcons::class.java.methods.filter { it.returnType == Icono::class.java }.forEach { assertTrue(it.name, it.invoke(StmIcons) in todos) }
    }
}
