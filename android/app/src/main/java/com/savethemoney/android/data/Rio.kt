package com.savethemoney.android.data

import java.text.Collator

/**
 * El río de Flujo de caja (GRAFICOS.md, «Río»): lo que ha entrado, a dónde ha ido y lo que queda, en céntimos y con
 * movimientos reales. Transferencias y excluidos ya no llegan: los quita [BudgetReport]. Cada categoría cuenta lo neto: una
 * de gasto con saldo a favor (un reembolso de más) sale en lo que ha entrado, con su nombre, y una fuente de ingreso que
 * queda en negativo (un ingreso devuelto) sale en lo que ha salido. Así siempre `entrado − salido` es lo que entra menos lo
 * gastado en el informe del periodo. Se comparte con iOS por `testdata/vectors/rio.json`.
 */
class Rio(entradas: List<Entrada>, gastos: List<Gasto>) {
    /** Lo que ha entrado por una fuente; [devuelto] si es una categoría de gasto que ha quedado a favor. */
    data class Entrada(val nombre: String, val importe: Long, val devuelto: Boolean = false)

    /**
     * Lo que ha salido por una categoría; [categoriaId] nulo es «Sin categoría» o una fuente de ingreso. [devuelto] si es un
     * ingreso que ha quedado en negativo.
     */
    data class Gasto(val categoriaId: String?, val nombre: String, val importe: Long, val devuelto: Boolean = false)

    enum class Tipo { Gasto, Otros, TeQueda }

    /** Un cauce del dibujo, de arriba abajo. */
    data class Cauce(val nombre: String, val importe: Long, val tipo: Tipo)

    /** Lo que ha entrado, de mayor a menor; a igual importe, por nombre. Es la lista de «Entra». */
    val entradas: List<Entrada>

    /** Todas las categorías con gasto, de mayor a menor; a igual importe, por nombre. Es la lista de «Sale». */
    val gastos: List<Gasto>

    val entrado: Long
    val salido: Long

    /** Lo que entra menos lo que sale, si sobra. */
    val teQueda: Long get() = maxOf(0, entrado - salido)

    /** Lo que sale de más: el hueco de la izquierda y «Te faltan». */
    val teFaltan: Long get() = maxOf(0, salido - entrado)

    /** Las categorías, con «Otros» si hay más de [MAXIMO], y «Te queda» al final si sobra algo. */
    val cauces: List<Cauce>

    val vacio: Boolean get() = entrado == 0L && salido == 0L

    init {
        val orden = Collator.getInstance(Region.locale)
        this.entradas = entradas.filter { it.importe > 0 }.sortedWith(compareBy<Entrada> { -it.importe }.thenBy(orden) { it.nombre })
        this.gastos = gastos.filter { it.importe > 0 }
            .sortedWith(compareBy<Gasto> { -it.importe }.thenBy(orden) { it.nombre }.thenBy { it.categoriaId.orEmpty() })
        entrado = this.entradas.sumOf { it.importe }
        salido = this.gastos.sumOf { it.importe }
        val principales = if (this.gastos.size > MAXIMO) this.gastos.take(MAXIMO - 1) else this.gastos
        val resto = this.gastos.drop(principales.size).sumOf { it.importe }
        cauces = principales.map { Cauce(it.nombre, it.importe, Tipo.Gasto) } +
            listOfNotNull(
                if (resto > 0) Cauce(OTROS, resto, Tipo.Otros) else null,
                if (teQueda > 0) Cauce(TE_QUEDA, teQueda, Tipo.TeQueda) else null,
            )
    }

    /** Parte de lo que ha salido, de 0 a 100, redondeada hacia abajo: «54 % del gasto». */
    fun porcentaje(importe: Long): Int = porcentajeEntero(importe, salido)

    /** El cauce más ancho que es un gasto: «El mayor gasto es Vivienda». Nulo si no ha salido nada. */
    val mayorGasto: Gasto? get() = gastos.firstOrNull()

    companion object {
        /** Más de cinco categorías no caben: las cuatro mayores y «Otros». */
        const val MAXIMO = 5
        const val OTROS = "Otros"
        const val TE_QUEDA = "Te queda"

        /**
         * Del informe del periodo: lo neto de cada fuente de ingreso y de cada categoría de gasto, con o sin grupo, y lo que
         * no tiene categoría. Lo que queda del lado contrario cambia de lista.
         */
        fun de(report: BudgetReport): Rio {
            val conGrupo = report.lines.filter { it.category.budgetGroup != null }
            val sinGrupo = report.lines.filter { it.category.budgetGroup == null }
            // [BudgetReport.uncategorized] junta lo que no tiene categoría con las categorías sin grupo: aquí van aparte.
            val suelto = report.uncategorized - sinGrupo.sumOf { it.spent }
            val categorias = conGrupo + sinGrupo
            val entradas = report.incomeTotals.filter { it.second > 0 }.map { (nombre, importe) -> Entrada(nombre, importe) } +
                categorias.filter { it.spent < 0 }.map { Entrada(it.category.name, -it.spent, devuelto = true) }
            val gastos = categorias.filter { it.spent > 0 }.map { Gasto(it.category.id, it.category.name, it.spent) } +
                listOfNotNull(if (suelto > 0) Gasto(null, SIN_CATEGORIA, suelto) else null) +
                report.incomeTotals.filter { it.second < 0 }.map { (nombre, importe) -> Gasto(null, nombre, -importe, devuelto = true) }
            return Rio(entradas, gastos)
        }

        const val SIN_CATEGORIA = "Sin categoría"
    }
}

/**
 * Dónde va cada parte del río para un tamaño dado, en dp y sin Compose, para probarlo. Mismas medidas que `rio()` de
 * `cinco.py`: el ancho de cada cauce es su importe, con un mínimo de [MINIMO_CAUCE]; a la derecha, cada cauce acaba en
 * un hueco de al menos [SITIO] para su rótulo. [rotulos] es el ancho que se deja para ellos; con la letra grande, ninguno.
 * Si sale más de lo que entra, la barra de la izquierda se llena hasta lo que ha entrado y el resto queda hueco.
 */
class RioDibujo(rio: Rio, val ancho: Double, val alto: Double, rotulos: Double) {
    data class Trazo(
        val cauce: Rio.Cauce,
        /** Centro y grosor a la izquierda, donde sale de la barra. */
        val y0: Double,
        val grosor: Double,
        /** Centro a la derecha, en su hueco. */
        val y1: Double,
        /** Puntos que bajan por él: de 2 en adelante, más cuanto más dinero. */
        val gotas: Int,
        val radioGota: Double,
    ) {
        /** Grosor que se pinta: nunca menos de [MINIMO_CAUCE]. */
        val pintado: Double get() = maxOf(grosor, MINIMO_CAUCE)

        /** Alto de la marca del final. */
        val tapa: Double get() = maxOf(4.0, grosor)
    }

    /** Donde empieza la barra de la izquierda y lo que mide entera (lo que ha entrado más lo que falta). */
    val boca: Double
    val bocaAlto: Double

    /** De la barra, lo que está lleno: lo que ha entrado. Si falta, hay un hueco de 2 antes de lo que falta. */
    val lleno: Double
    val falta: Boolean

    /** x donde sale el agua, donde llega y donde acaba cada cauce. */
    val xa: Double = 10.0
    val xb: Double
    val xFin: Double

    val trazos: List<Trazo>

    init {
        val r = maxOf(rotulos, -8.0)
        xFin = ancho - r - 14
        xb = xFin - 4
        val valores = rio.cauces.map { it.importe.toDouble() }
        val total = valores.sum()
        var k = if (total > 0) (alto - 8) / total else 0.0
        if (total > 0) {
            repeat(30) {
                val sitioDeMas = valores.sumOf { maxOf(0.0, SITIO - it * k) }
                k = maxOf(0.0, (alto - sitioDeMas - (valores.size - 1) * HUECO) / total)
            }
        }
        boca = (alto - total * k) / 2
        bocaAlto = total * k
        falta = rio.teFaltan > 0
        lleno = (if (falta) rio.entrado.toDouble() else total) * k
        var a = boca
        var b = 0.0
        trazos = rio.cauces.map { cauce ->
            val g = cauce.importe * k
            val sitio = maxOf(g, SITIO)
            val trazo = Trazo(
                cauce, a + g / 2, g, b + sitio / 2,
                gotas = maxOf(2, Math.round(cauce.importe * GOTAS / maxOf(total, 1.0)).toInt()),
                radioGota = (g * .3).coerceIn(2.0, 4.5),
            )
            a += g
            b += sitio + HUECO
            trazo
        }
    }

    /** El cauce más cercano a un punto tocado: el que pasa por esa altura en esa x. */
    fun tocado(x: Double, y: Double): Int? {
        if (trazos.isEmpty()) return null
        val s = ((x - xa) / (xb - xa)).coerceIn(0.0, 1.0)
        val suave = s * s * (3 - 2 * s)
        return trazos.indices.minByOrNull { i -> val t = trazos[i]; Math.abs(y - (t.y0 + (t.y1 - t.y0) * suave)) }
    }

    companion object {
        const val MINIMO_CAUCE = 1.5
        const val SITIO = 40.0
        const val HUECO = 8.0

        /** Puntos de todo el río: con 2.150 €, uno por cada 17 €, como en el diseño. */
        const val GOTAS = 126.0
    }
}
