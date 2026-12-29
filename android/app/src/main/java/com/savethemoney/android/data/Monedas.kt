package com.savethemoney.android.data

import java.time.LocalDate

/**
 * Las monedas de una meta (GRAFICOS.md, «Monedas»), en céntimos. Siempre cien: cada una es el 1 % del objetivo y vale
 * objetivo ÷ 100, redondeado hacia abajo al céntimo. Las llenas son el porcentaje de lo ahorrado (lo que había al empezar más
 * los aportes), redondeado hacia abajo y nunca más de cien: solo cuenta la moneda entera. Se llenan de abajo arriba y de
 * izquierda a derecha. El saldo de la cuenta asociada no cuenta. Se comparte con iOS por `testdata/vectors/monedas.json`.
 */
class Monedas(goal: Goal, contributions: List<GoalContribution>) {
    private val propias = contributions.filter { it.goalId == goal.id }

    val objetivo: Long = goal.targetMinor
    val ahorrado: Long = goal.startingMinor + propias.sumOf { it.amountMinor }

    /** De 0 a [TOTAL]. */
    val llenas: Int = porcentajeEntero(ahorrado, objetivo)

    /** Lo que vale cada moneda: «Cada moneda son 12,00 €». */
    val valorMoneda: Long = maxOf(0, objetivo / TOTAL)

    val teFalta: Long = maxOf(0, objetivo - ahorrado)
    val conseguida: Boolean = objetivo > 0 && ahorrado >= objetivo

    /**
     * El día del aporte con el que llegó al objetivo, si sigue ahí. Si una retirada la dejó por debajo, cuenta la última vez
     * que volvió a llegar. Nulo si no ha llegado o si ya bastaba con lo que había al empezar.
     */
    val conseguidaEl: LocalDate? = run {
        if (!conseguida) return@run null
        var suma = goal.startingMinor
        var desde: LocalDate? = null
        for (aporte in propias.sortedBy { it.day }) {
            val antes = suma
            suma += aporte.amountMinor
            if (antes < objetivo && suma >= objetivo) desde = aporte.day
            if (suma < objetivo) desde = null
        }
        desde
    }

    /** Si la moneda [i] (de 0 a 99) está llena. */
    fun llena(i: Int): Boolean = i < llenas

    companion object {
        const val TOTAL = 100
        const val POR_FILA = 10

        /** Columna (de izquierda a derecha) y fila (de abajo arriba) de la moneda [i]. */
        fun sitio(i: Int): Pair<Int, Int> = i % POR_FILA to i / POR_FILA
    }
}
