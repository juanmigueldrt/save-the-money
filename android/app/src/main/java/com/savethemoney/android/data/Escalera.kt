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
 *
 * Cada cifra mide [medidas] de ancho (una por barra; si faltan, lo que mide su franja) por [altoCifra]. Va centrada encima de su barra
 * sin salirse del dibujo ([xDeCifra]); si así pisa otra barra, sube hasta quedar [HUECO_CIFRA] por encima, y si pisa otra cifra, sube
 * por encima de ella. Si las cifras no caben arriba, se deja más sitio libre y la escala baja. `escalera.json` («cifras»), con iOS.
 */
class EscaleraDibujo(
    escalera: Escalera,
    val ancho: Double,
    val alto: Double,
    grande: Boolean,
    medidas: List<Double> = emptyList(),
    val altoCifra: Double = ALTO_CIFRA,
) {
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
        /** Arriba de su cifra, ya por encima de las barras y cifras que pisaría. */
        val cifra: Double,
        /** Centro de su cifra, dentro del dibujo. */
        val cifraX: Double = x,
    ) {
        /** Lo que se pinta: nunca menos de [MINIMO]. */
        val pintada: Double get() = maxOf(altura, MINIMO)
    }

    val paso: Double = ancho / escalera.barras.size
    val anchoBarra: Double = minOf(84.0, paso * .74)
    val base: Double = alto - if (grande) 4.0 else 24.0

    /** Lo que se deja libre encima de la barra más alta: lo de siempre, o más si las cifras no caben. */
    val arribaLibre: Double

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

    /** Lo ancho de cada cifra. */
    val anchosCifra: List<Double> = escalera.barras.indices.map { medidas.getOrNull(it) ?: paso }

    init {
        var libre = if (grande) 4.0 else if (paso < 66) 38.0 else 22.0
        var hecho = colocar(escalera.barras, libre)
        // Si alguna cifra se sale por arriba, más sitio libre; con la escala más baja vuelven a bajar, así que se repite.
        var vueltas = 0
        while (!grande && vueltas++ < 20) {
            val sobra = -(hecho.second.minOfOrNull { it.cifra } ?: 0.0)
            if (sobra <= 1e-9 || libre + sobra >= base) break
            libre += sobra
            hecho = colocar(escalera.barras, libre)
        }
        arribaLibre = libre
        cero = hecho.first
        piezas = hecho.second
    }

    /** La línea de cero y las piezas, dejando [libre] encima de la barra más alta. */
    private fun colocar(barras: List<Escalera.Barra>, libre: Double): Pair<Double?, List<Pieza>> {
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
        val tope = maximo.toDouble()
        val k = if (tope + bajo > 0) (base - libre) / (tope + bajo) else 0.0
        val y0 = base - bajo * k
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
            val x = paso * (i + .5)
            Pieza(b, x, arriba, h, y0 - n, if (i < barras.size - 1) paso - anchoBarra - 4 else 0.0, arriba - HUECO_CIFRA - altoCifra, xDeCifra(x, anchosCifra[i]))
        }
        return (if (bajo > 0) y0 else null) to conCifras(sinCifra)
    }

    /** Sube cada cifra lo justo para no pisar ninguna barra ni ninguna otra cifra. */
    private fun conCifras(piezas: List<Pieza>): List<Pieza> {
        fun seCruzan(a1: Double, a2: Double, b1: Double, b2: Double) = minOf(a2, b2) - maxOf(a1, b1) > 1e-9
        val izq = piezas.mapIndexed { i, p -> p.cifraX - anchosCifra[i] / 2 }
        val der = piezas.mapIndexed { i, p -> p.cifraX + anchosCifra[i] / 2 }
        // Primero, por encima de toda barra que pisaría (la suya ya lo está).
        val y = piezas.indices.map { i ->
            piezas.indices.filter { j -> seCruzan(izq[i], der[i], piezas[j].x - anchoBarra / 2, piezas[j].x + anchoBarra / 2) }
                .fold(piezas[i].cifra) { tope, j -> minOf(tope, piezas[j].arriba - HUECO_CIFRA - altoCifra) }
        }.toMutableList()
        // Después, por orden: las que no han subido antes que las que sí; de abajo arriba; a igual altura, la de la derecha
        // antes. Cada una sube por encima de las ya puestas que pisa.
        val orden = piezas.indices.sortedWith(compareBy<Int> { if (y[it] < piezas[it].cifra) 1 else 0 }.thenBy { -y[it] }.thenBy { -it })
        val puestas = mutableListOf<Int>()
        for (i in orden) {
            while (true) {
                val pisada = puestas.firstOrNull { j -> seCruzan(izq[i], der[i], izq[j], der[j]) && seCruzan(y[i], y[i] + altoCifra, y[j], y[j] + altoCifra) } ?: break
                y[i] = y[pisada] - altoCifra
            }
            puestas += i
        }
        return piezas.mapIndexed { i, p -> p.copy(cifra = y[i]) }
    }

    /** La barra de esa x: cada una tiene su franja. */
    fun tocada(x: Double): Int? = if (piezas.isEmpty() || x < 0 || x > ancho) null else (x / paso).toInt().coerceIn(0, piezas.size - 1)

    companion object {
        const val MINIMO = 3.0

        /** Lo alto de una cifra con la letra normal, y lo que queda entre ella y la barra de debajo. */
        const val ALTO_CIFRA = 16.0
        const val HUECO_CIFRA = 3.0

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
