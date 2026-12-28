package com.savethemoney.android.ui.graficos

import com.savethemoney.android.R
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Rio
import com.savethemoney.android.ui.TextosComparar
import com.savethemoney.android.ui.leido

/**
 * Lo que dice TalkBack de cada gráfico nuevo: una frase con su resultado (GRAFICOS.md, «Lector»). Después se leen las filas de
 * debajo, con los mismos datos. Con los importes ocultos dice «importe oculto»; los nombres y los porcentajes se quedan.
 */
class FrasesGraficos(private val frases: TextosComparar.Frases, private val vista: Money.Display) {
    private fun euros(minor: Long) = leido(Money.format(minor, options = vista))

    /** «Flujo de caja de diciembre. Han entrado 2.150,00 €, han salido 1.284,60 € y te quedan 865,40 €. El mayor gasto es Vivienda.» */
    fun rio(rio: Rio, periodo: String): String {
        val cifras = when {
            rio.teQueda > 0 -> frases.texto(R.string.flujo_lector_queda, periodo, euros(rio.entrado), euros(rio.salido), euros(rio.teQueda))
            rio.teFaltan > 0 -> frases.texto(R.string.flujo_lector_faltan, periodo, euros(rio.entrado), euros(rio.salido), euros(rio.teFaltan))
            else -> frases.texto(R.string.flujo_lector_justo, periodo, euros(rio.entrado), euros(rio.salido))
        }
        val mayor = rio.mayorGasto ?: return cifras
        return "$cifras ${frases.texto(R.string.flujo_lector_mayor, mayor.nombre)}"
    }
}
