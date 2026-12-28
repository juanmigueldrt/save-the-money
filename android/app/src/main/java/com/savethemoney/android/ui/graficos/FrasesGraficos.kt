package com.savethemoney.android.ui.graficos

import com.savethemoney.android.R
import com.savethemoney.android.data.Escalera
import com.savethemoney.android.data.Monedas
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

    /**
     * «Lo que queda del mes. De 2.150,00 € de ingresos te quedan 865,40 €. Los mayores gastos son Vivienda, Supermercado y
     * Regalos.» [nombres] son los de los gastos mayores, como se enseñan.
     */
    fun escalera(escalera: Escalera, nombres: List<String> = escalera.mayores.map { it.nombre }): String {
        val cifras = if (escalera.teQueda < 0) {
            frases.texto(R.string.escalera_lector_faltan, euros(escalera.ingresos), euros(-escalera.teQueda))
        } else {
            frases.texto(R.string.escalera_lector_queda, euros(escalera.ingresos), euros(escalera.teQueda))
        }
        val mayores = when (nombres.size) {
            0 -> return cifras
            1 -> frases.texto(R.string.escalera_lector_mayor, nombres[0])
            else -> frases.texto(R.string.escalera_lector_mayores, nombres.dropLast(1).joinToString(", "), nombres.last())
        }
        return "$cifras $mayores"
    }

    /** «Vacaciones, 57 %. Llevas 684,00 € de 1.200,00 €.» Las de pagar una deuda dicen «Llevas pagado». */
    fun monedas(nombre: String, monedas: Monedas, deuda: Boolean): String = frases.texto(
        if (deuda) R.string.monedas_lector_deuda else R.string.monedas_lector_ahorro,
        nombre, monedas.llenas, euros(monedas.ahorrado), euros(monedas.objetivo),
    )
}
