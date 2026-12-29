package com.savethemoney.android.data

import java.text.Collator

/**
 * La escalera de Presupuesto (GRAFICOS.md, «Escalera»): de los ingresos con los que se calcula «Te queda» a lo que queda,
 * en céntimos. La primera barra son esos ingresos ([BudgetReport.base]: los previstos o, si no hay, los cobrados), después los
 * tres gastos mayores y «Otros», y al final «Te queda» = ingresos − gastado (decisión del dueño del 28-dic). Las categorías
 * de Ahorro cuentan como gasto; transferencias y excluidos, no. «Otros» es todo lo demás que se ha gastado, neto: con un
 * reembolso que deja una categoría a favor puede quedar en negativo y entonces sube. Así los escalones acaban siempre justo
 * en «Te queda». Se comparte con iOS por `testdata/vectors/escalera.json`.
 */
class Escalera(val ingresos: Long, gastos: List<Rio.Gasto>, val gastado: Long) {
    enum class Tipo { Ingresos, Gasto, Otros, TeQueda }

    /** Una barra; [importe] positivo baja (o sube, si es de [Tipo.Ingresos] o [Tipo.TeQueda]). «Otros» en negativo sube. */
    data class Barra(val nombre: String, val importe: Long, val tipo: Tipo)

    /** Ingresos − gastado: negativo si sale más de lo que entra («Te faltan»). */
    val teQueda: Long = ingresos - gastado

    /** Sin ingresos no hay dibujo: se pide el primero. */
    val vacia: Boolean get() = ingresos <= 0

    /** Los gastos con algo, de mayor a menor; a igual importe, por nombre. */
    val mayores: List<Rio.Gasto>

    val barras: List<Barra>

    init {
        val orden = Collator.getInstance(Region.locale)
        mayores = gastos.filter { it.importe > 0 }
            .sortedWith(compareBy<Rio.Gasto> { -it.importe }.thenBy(orden) { it.nombre }.thenBy { it.categoriaId.orEmpty() })
            .take(MAYORES)
        val otros = gastado - mayores.sumOf { it.importe }
        barras = listOf(Barra(INGRESOS, ingresos, Tipo.Ingresos)) +
            mayores.map { Barra(it.nombre, it.importe, Tipo.Gasto) } +
            listOfNotNull(if (otros != 0L) Barra(OTROS, otros, Tipo.Otros) else null) +
            Barra(if (teQueda < 0) TE_FALTAN else TE_QUEDA, teQueda, Tipo.TeQueda)
    }

    companion object {
        const val MAYORES = 3
        const val INGRESOS = "Ingresos"
        const val OTROS = "Otros"
        const val TE_QUEDA = "Te queda"
        const val TE_FALTAN = "Te faltan"

        /** Del informe del periodo, con las mismas cifras que «Tus cifras». */
        fun de(report: BudgetReport): Escalera {
            val sinGrupo = report.lines.filter { it.category.budgetGroup == null }
            val suelto = report.uncategorized - sinGrupo.sumOf { it.spent }
            val gastos = report.lines.map { Rio.Gasto(it.category.id, it.category.name, it.spent) } +
                listOfNotNull(if (suelto > 0) Rio.Gasto(null, Rio.SIN_CATEGORIA, suelto) else null)
            return Escalera(report.base, gastos, report.totalSpent)
        }
    }
}

/**
 * Dónde va cada barra para un tamaño dado, en dp y sin Compose. Mismas medidas que `escalera()` de `cinco.py`: todas a la misma
 * escala; si algo baja de cero (lo que falta, o un escalón por debajo antes de acabar), una raya marca el cero y el dibujo deja
 * sitio debajo. Con [grande], sin sitio para cifras ni nombres.
 */
class EscaleraDibujo(escalera: Escalera, val ancho: Double, val alto: Double, grande: Boolean) {
    data class Pieza(
        val barra: Escalera.Barra,
        /** Centro de la barra. */
        val x: Double,
        val arriba: Double,
        val altura: Double,
        /** Donde acaba el nivel tras esta barra: de ahí sale la raya a la siguiente. */
        val fin: Double,
        /** Largo de esa raya; cero en la última. */
        val enlace: Double,
        /** Altura de su cifra, ya apartada de la de al lado si se pisan. */
        val cifra: Double,
    ) {
        /** Lo que se pinta: nunca menos de [MINIMO]. */
        val pintada: Double get() = maxOf(altura, MINIMO)
    }

    val paso: Double = ancho / escalera.barras.size
    val anchoBarra: Double = minOf(84.0, paso * .74)
    val base: Double = alto - if (grande) 4.0 else 24.0

    /** Altura de la línea de cero; nula si nada baja de ella. */
    val cero: Double?
    val piezas: List<Pieza>

    /** Si las barras son estrechas: la primera dice «Entra» en vez de «Ingresos», y la última, «Queda» o «Faltan». */
    val corto: Boolean = paso < 54

    /**
     * Dónde va el centro de la cifra de una barra centrada en [x] y de [anchoCifra]: encima de su barra, pero sin salirse del
     * dibujo ni por la izquierda ni por la derecha. Si la cifra es más ancha que el dibujo, centrada.
     */
    fun xDeCifra(x: Double, anchoCifra: Double): Double = if (anchoCifra >= ancho) ancho / 2 else x.coerceIn(anchoCifra / 2, ancho - anchoCifra / 2)

    /** Lo ancho del nombre de cada barra: nunca más que su franja, con [ENTRE_NOMBRES] hasta la de al lado. */
    val anchoNombre: Double = minOf(NOMBRE_ANCHO, paso - ENTRE_NOMBRES)

    init {
        val barras = escalera.barras
        // El nivel más bajo y el más alto que se alcanzan, en céntimos: si baja de cero, se deja sitio debajo.
        var nivel = 0L
        var minimo = 0L
        var maximo = 0L
        for (b in barras) {
            nivel = when (b.tipo) {
                Escalera.Tipo.Ingresos, Escalera.Tipo.TeQueda -> b.importe
                else -> nivel - b.importe
            }
            minimo = minOf(minimo, nivel)
            maximo = maxOf(maximo, nivel)
        }
        val bajo = -minimo.toDouble()
        val arribaLibre = if (grande) 4.0 else if (paso < 66) 38.0 else 22.0
        val tope = maximo.toDouble()
        val k = if (tope + bajo > 0) (base - arribaLibre) / (tope + bajo) else 0.0
        val y0 = base - bajo * k
        cero = if (bajo > 0) y0 else null
        var n = 0.0
        val sinCifra = barras.mapIndexed { i, b ->
            val h = Math.abs(b.importe) * k
            val arriba: Double
            when (b.tipo) {
                Escalera.Tipo.Ingresos, Escalera.Tipo.TeQueda -> {
                    arriba = y0 - maxOf(b.importe, 0) * k
                    n = b.importe * k
                }
                else -> if (b.importe >= 0) {
                    arriba = y0 - n
                    n -= h
                } else {
                    n += h
                    arriba = y0 - n
                }
            }
            Pieza(b, paso * (i + .5), arriba, h, y0 - n, if (i < barras.size - 1) paso - anchoBarra - 4 else 0.0, arriba - 19)
        }
        // Con barras estrechas, si dos cifras vecinas se pisan, la de la izquierda sube.
        val cifras = sinCifra.map { it.cifra }.toMutableList()
        if (paso < 66) {
            for (i in cifras.size - 2 downTo 0) if (Math.abs(cifras[i] - cifras[i + 1]) < 16) cifras[i] = cifras[i + 1] - 16
        }
        piezas = sinCifra.mapIndexed { i, p -> p.copy(cifra = cifras[i]) }
    }

    /** La barra de esa x: cada una tiene su franja. */
    fun tocada(x: Double): Int? = if (piezas.isEmpty() || x < 0 || x > ancho) null else (x / paso).toInt().coerceIn(0, piezas.size - 1)

    companion object {
        const val MINIMO = 3.0

        /** Lo más ancho que es un nombre, y lo que queda entre uno y el de al lado. */
        const val NOMBRE_ANCHO = 80.0
        const val ENTRE_NOMBRES = 2.0

        /** Lo más que encoge la letra de un nombre antes de cortarse con «…». */
        const val ENCOGE_NOMBRE = .9

        /**
         * A qué parte de su tamaño va la letra de un nombre que mide [ancho] en una caja de [caja]: entero si cabe; si no,
         * lo justo para caber, pero no menos de [ENCOGE_NOMBRE] (ahí se corta con «…»).
         */
        fun escalaDelNombre(ancho: Double, caja: Double): Double = if (ancho <= caja) 1.0 else maxOf(ENCOGE_NOMBRE, caja / ancho)
    }
}
