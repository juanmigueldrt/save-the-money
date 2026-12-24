package com.savethemoney.android.ui.screens

import com.savethemoney.android.data.BudgetCategory
import com.savethemoney.android.data.BudgetGroup
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.ui.iconoCategoria
import org.junit.Assert.assertEquals
import org.junit.Test

class IconosDeCategoriaTest {
    private fun dibujo(simbolo: String) = iconoCategoria(BudgetCategory("c", "h", "Prueba", CategoryKind.Expense, BudgetGroup.Needs, simbolo))

    @Test fun cadaIconoSeDibujaDistinto() {
        assertEquals(ICONOS_DE_CATEGORIA.size, ICONOS_DE_CATEGORIA.map { dibujo(it.first) }.toSet().size)
    }

    @Test fun unIconoDeLaListaNoLaCambia() = assertEquals(ICONOS_DE_CATEGORIA, iconosPara("cart", ::dibujo))

    /** «cross.case» se dibuja con el corazón: ocupa su sitio, y guardar sin tocarlo no lo cambia. */
    @Test fun elQueSeDibujaIgualOcupaSuSitio() {
        val iconos = iconosPara("cross.case", ::dibujo).map { it.first }
        assertEquals(ICONOS_DE_CATEGORIA.map { if (it.first == "heart") "cross.case" else it.first }, iconos)
    }

    @Test fun elQueNoEstaVaElPrimero() {
        assertEquals(listOf("creditcard") + ICONOS_DE_CATEGORIA.map { it.first }, iconosPara("creditcard", ::dibujo).map { it.first })
    }
}
