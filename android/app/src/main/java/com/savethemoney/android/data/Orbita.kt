package com.savethemoney.android.data

import java.text.Collator
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Lo que vas a pagar en los próximos [PLAZO] días (GRAFICOS.md, «Órbita»), en céntimos: pagos fijos, cargos de tarjeta y
 * aportaciones automáticas. Fuera quedan los ingresos, lo ya pagado y lo que no se sabe si se pagó. Lo vencido no tiene
 * distancia: va el primero en la lista y no suma en el total (diseño). Se dibujan los [DIBUJADOS] primeros; la lista los tiene
 * todos y el total los suma todos. Se comparte con iOS por `testdata/vectors/orbita.json`.
 */
class Orbita(entradas: List<Entrada>, val hoy: LocalDate) {
    enum class Origen { Fijo, Tarjeta, Inversion }

    /**
     * Un cargo previsto. [importe] con signo: negativo si sale dinero. [vencido]: su día pasó y sigue sin pagar. [pago] es el
     * pago fijo del que sale, para marcarlo como pagado desde la lista; [fuente], lo que dice la lista de los demás
     * («Tarjeta de crédito», «Inversión»).
     */
    data class Entrada(
        val nombre: String,
        val importe: Long,
        val dia: LocalDate,
        val origen: Origen,
        val pagado: Boolean = false,
        val vencido: Boolean = false,
        val pago: ScheduledPayment? = null,
        val fuente: String = "",
    )

    /** Un pago de la órbita: lo que sale, en positivo, y a cuántos días está (nulo si está vencido). */
    data class Pago(val entrada: Entrada, val importe: Long, val dias: Int?) {
        val nombre: String get() = entrada.nombre
        val dia: LocalDate get() = entrada.dia
        val vencido: Boolean get() = dias == null
    }

    /** Primero lo vencido, por día; después lo que viene, por día, de mayor a menor y por nombre. */
    val lista: List<Pago>

    /** Lo que viene, sin lo vencido. */
    val proximos: List<Pago> get() = lista.filter { !it.vencido }

    /** Los que salen en el dibujo: los primeros de [proximos]. Los mismos y en el mismo orden que en la lista. */
    val dibujados: List<Pago> get() = proximos.take(DIBUJADOS)

    /** Lo que suman los próximos, dibujados o no. */
    val total: Long get() = proximos.sumOf { it.importe }

    val vacia: Boolean get() = proximos.isEmpty()

    init {
        val orden = Collator.getInstance(Region.locale)
        val hasta = hoy.plusDays(PLAZO.toLong())
        lista = entradas.filter { it.importe < 0 && !it.pagado && (it.vencido || it.dia in hoy..hasta) }
            .map { Pago(it, -it.importe, if (it.vencido) null else ChronoUnit.DAYS.between(hoy, it.dia).toInt()) }
            .sortedWith(compareBy<Pago> { !it.vencido }.thenBy { it.dia }.thenBy { -it.importe }.thenBy(orden) { it.nombre })
    }

    companion object {
        const val PLAZO = 14
        const val DIBUJADOS = 6

        /**
         * De lo que ya sabe Pagos: lo vencido y los cargos de los pagos fijos ([schedule]), y lo que también se espera ([otros]):
         * los cargos de tarjeta, con el extracto abierto, y las aportaciones de los planes de inversión.
         */
        fun de(schedule: PaymentSchedule, otros: PaymentCalendar, hoy: LocalDate): Orbita {
            val hasta = hoy.plusDays(PLAZO.toLong())
            val vencidos = schedule.overdue.map { Entrada(it.series.trimmedName, it.amount, it.due, Origen.Fijo, vencido = true, pago = it) }
            val fijos = schedule.between(hoy, hasta).filter { it.isExpense && it.isOpen }.map { Entrada(it.series.trimmedName, it.amount, it.due, Origen.Fijo, pago = it) }
            val demas = otros.between(hoy, hasta).map {
                Entrada(it.name, it.amount, it.day, if (it.source == PaymentCalendar.FUENTE_INVERSION) Origen.Inversion else Origen.Tarjeta, fuente = it.source)
            }
            return Orbita(vencidos + fijos + demas, hoy)
        }
    }
}

/**
 * Dónde va cada pago en un dibujo de [ancho] × [alto] (`orbita()` de `cinco.py`): «Hoy» en el centro y dos aros, a 7 y a 14
 * días. La distancia al centro son los días que faltan; el área, el importe, con 10 de diámetro como mínimo. El ángulo no
 * significa nada: reparte los pagos a partes iguales, sin ninguno arriba del todo (ahí van los rótulos de los aros), y dos
 * seguidos quedan lejos. Con la letra [grande], ningún pago tapa «Hoy».
 */
class OrbitaDibujo(val orbita: Orbita, val ancho: Double, val alto: Double, val grande: Boolean) {
    /** Un pago: su centro, su radio y si su rótulo va encima (cuando abajo no cabe). */
    data class Pieza(val pago: Orbita.Pago, val angulo: Double, val distancia: Double, val x: Double, val y: Double, val radio: Double, val rotuloArriba: Boolean)

    val cx: Double = ancho / 2
    val cy: Double = alto / 2 - if (grande || orbita.vacia) 0.0 else 8.0
    val r1: Double = minOf(ancho, alto) / 2 - 20

    /** El círculo de «Hoy». */
    val centro: Double = if (grande) 24.0 else 19.0

    /** El radio de los [dias] que faltan. */
    fun aro(dias: Int): Double = 30 + dias.toDouble() / Orbita.PLAZO * (r1 - 30)

    val piezas: List<Pieza> = run {
        val pagos = orbita.dibujados
        val mayor = pagos.maxOfOrNull { it.importe } ?: 1
        val k = r1 * .235 / sqrt(mayor.toDouble())
        pagos.mapIndexed { i, pago ->
            val g = angulo(i, pagos.size)
            val d = aro(pago.dias ?: 0).let { if (grande) max(it, centro + 10) else it }
            val x = cx + cos(g) * d
            val y = cy - sin(g) * d
            val r = max(MINIMO, sqrt(pago.importe.toDouble()) * k)
            Pieza(pago, g, d, x, y, r, y + r + 2 + ROTULO > alto)
        }
    }

    /** El pago que hay bajo [x], [y], o nulo. Si se pisan, gana el de encima, que es el último dibujado. */
    fun tocado(x: Double, y: Double): Int? =
        piezas.indices.lastOrNull { i -> piezas[i].let { (it.x - x) * (it.x - x) + (it.y - y) * (it.y - y) <= max(it.radio, TOQUE) * max(it.radio, TOQUE) } }

    companion object {
        const val MINIMO = 5.0
        const val ROTULO = 32.0

        /** Medio dedo: un pago pequeño también se puede tocar. */
        const val TOQUE = 22.0

        /**
         * El ángulo del pago [i] de [n]: huecos iguales, empezando medio hueco a la izquierda de arriba. Los pares van en orden
         * y los impares, en la otra mitad, así que dos días seguidos quedan separados.
         */
        fun angulo(i: Int, n: Int): Double {
            val hueco = (i / 2) + if (i % 2 == 1) (n + 1) / 2 else 0
            return PI / 2 + PI / n + hueco * 2 * PI / n
        }
    }
}
