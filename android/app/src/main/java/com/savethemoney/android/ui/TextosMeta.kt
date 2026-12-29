package com.savethemoney.android.ui

import com.savethemoney.android.R
import com.savethemoney.android.data.GoalKind
import com.savethemoney.android.data.GoalProgress
import com.savethemoney.android.data.Money
import java.time.LocalDate

/**
 * Lo que se dice de una meta en su pantalla (GRAFICOS.md, «Monedas»): la fecha en que se consiguió y cómo va frente a su
 * fecha límite. Las fechas llevan el año cuando no es el de [hoy]: una meta dura años.
 */
class TextosMeta(private val frases: TextosComparar.Frases, private val hoy: LocalDate, private val vista: Money.Display = Money.display) {
    /** La fila de la fecha límite: «Para el 30 de junio de 2027» y cómo se va. */
    data class Plazo(val nombre: String, val estado: String, val mal: Boolean)

    /** «Meta conseguida el 21 de diciembre» o, si es de una deuda, «Deuda pagada el…». */
    fun conseguida(kind: GoalKind, dia: LocalDate): String =
        frases.texto(if (kind == GoalKind.Savings) R.string.monedas_conseguida_el else R.string.monedas_pagada_el, Fechas.fecha(dia, hoy))

    /**
     * Nulo si la meta no tiene fecha límite o ya está conseguida. Si no, «Vas bien» si lo que se aporta al mes llega,
     * «Necesitas 120,00 € al mes» si no llega o aún no hay ritmo, y «Ya ha pasado» si la fecha es anterior a hoy.
     */
    fun plazo(p: GoalProgress): Plazo? {
        val limite = p.goal.targetDay ?: return null
        if (p.isReached) return null
        val nombre = frases.texto(R.string.monedas_para_el, Fechas.fecha(limite, hoy))
        if (limite < hoy) return Plazo(nombre, frases.texto(R.string.monedas_ya_ha_pasado), true)
        if (p.isOnTrack == true) return Plazo(nombre, frases.texto(R.string.monedas_vas_bien), false)
        val necesitas = p.neededMonthly ?: p.remaining
        return Plazo(nombre, frases.texto(R.string.monedas_necesitas_al_mes, Money.format(necesitas, decimals = necesitas % 100 != 0L, options = vista)), true)
    }
}
