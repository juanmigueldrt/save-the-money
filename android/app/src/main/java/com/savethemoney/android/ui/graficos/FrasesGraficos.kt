package com.savethemoney.android.ui.graficos

import com.savethemoney.android.R
import com.savethemoney.android.data.Escalera
import com.savethemoney.android.data.MesEnPuntos
import com.savethemoney.android.data.Monedas
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Orbita
import com.savethemoney.android.data.Rio
import com.savethemoney.android.ui.Fechas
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

    /**
     * Lo que se dice de un mes sin puntos, en la tarjeta y al leerlo, según [MesEnPuntos.porQueVacio]: «Diciembre no tiene
     * gastos todavía…» solo si no hay ninguno; «Sin contar Vivienda, diciembre no tiene gastos todavía.» si solo los hay de
     * la que no cuenta; «En diciembre, lo devuelto compensa lo gastado.» si los reembolsos dejan cada día a cero o a favor. En
     * pasado si el mes ya acabó. Nulo si hay puntos.
     */
    fun vacioMesEnPuntos(puntos: MesEnPuntos, sinContar: String?): String? {
        val mes = Fechas.mes(puntos.mes.atDay(1))
        val pasado = puntos.pasado
        return when (puntos.porQueVacio) {
            null -> null
            MesEnPuntos.Vacio.Devuelto -> frases.texto(if (pasado) R.string.puntos_vacio_devuelto_pasado else R.string.puntos_vacio_devuelto, mes)
            MesEnPuntos.Vacio.SinContar -> frases.texto(if (pasado) R.string.puntos_vacio_sin_contar_pasado else R.string.puntos_vacio_sin_contar, sinContar.orEmpty(), mes)
            MesEnPuntos.Vacio.Nada -> frases.texto(if (pasado) R.string.puntos_vacio_pasado else R.string.puntos_vacio, mes.replaceFirstChar { it.uppercase() })
        }
    }

    /**
     * «Gasto por día de diciembre, sin contar Vivienda: 589,60 €. El día de más gasto es el sábado 12, con 117,10 €.»
     * [sinContar] es el nombre de la categoría que no cuenta.
     */
    fun mesEnPuntos(puntos: MesEnPuntos, sinContar: String?): String {
        val mes = Fechas.mes(puntos.mes.atDay(1))
        vacioMesEnPuntos(puntos, sinContar)?.let { return frases.texto(R.string.puntos_lector_vacio, mes, it) }
        val total = if (sinContar == null) {
            frases.texto(R.string.puntos_lector, mes, euros(puntos.total))
        } else {
            frases.texto(R.string.puntos_lector_sin_contar, mes, sinContar, euros(puntos.total))
        }
        val alto = puntos.altos.firstOrNull() ?: return total
        return "$total ${frases.texto(R.string.puntos_lector_mayor, Fechas.diaSemana(alto.fecha).lowercase(), euros(alto.importe))}"
    }

    /**
     * «Próximos 14 días: 5 pagos, 1.016,34 €. El primero es Luz, 64,20 €, dentro de 2 días.» Sin pagos en el plazo, dice cuál
     * es el siguiente ([Orbita.siguiente]), si lo hay. Lo vencido no está: no tiene distancia y lo leen las filas de debajo.
     */
    fun orbita(orbita: Orbita): String {
        val primero = orbita.proximos.firstOrNull()
        if (primero == null) {
            val vacio = frases.texto(R.string.orbita_lector_vacio)
            return orbitaSiguiente(orbita)?.let { "$vacio $it" } ?: vacio
        }
        val cuantos = frases.plural(R.plurals.orbita_pagos, orbita.proximos.size)
        val cuando = when (val dias = primero.dias ?: 0) {
            0 -> frases.texto(R.string.orbita_cuando_hoy)
            1 -> frases.texto(R.string.orbita_cuando_manana)
            else -> frases.texto(R.string.orbita_cuando_dias, dias)
        }
        return "${frases.texto(R.string.orbita_lector, cuantos, euros(orbita.total))} ${frases.texto(R.string.orbita_lector_primero, primero.nombre, euros(primero.importe), cuando)}"
    }

    /** «El siguiente es Luz, el 23 de enero.», en la tarjeta y al leerla; nulo si no hay siguiente. */
    fun orbitaSiguiente(orbita: Orbita): String? =
        orbita.siguiente?.let { frases.texto(R.string.orbita_siguiente, it.nombre, Fechas.fecha(it.dia, orbita.hoy)) }
}
