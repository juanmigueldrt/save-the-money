package com.savethemoney.android.data

import java.text.Collator
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Lo que vas a pagar en los próximos [PLAZO] días (GRAFICOS.md, «Órbita»), en céntimos: pagos fijos, cargos de tarjeta y
 * aportaciones automáticas. Fuera quedan los ingresos, lo ya pagado y lo que no se sabe si se pagó. Lo vencido no tiene
 * distancia: va el primero en la lista y no suma en el total (diseño). Se dibujan los [DIBUJADOS] primeros; la lista los tiene
 * todos y el total los suma todos. [despues] es lo que viene más tarde, hasta un año: de ahí sale el [siguiente]. Se comparte
 * con iOS por `testdata/vectors/orbita.json`.
 */
class Orbita(entradas: List<Entrada>, val hoy: LocalDate, despues: List<Entrada> = emptyList()) {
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

    /**
     * Si no hay nada en el plazo, el primer pago después y hasta dentro de un año, de todo lo que cuenta la órbita: pagos
     * fijos, tarjetas e inversiones. A igual día, en el orden de la lista. Es el «El siguiente es…»; nulo si hay algo en el plazo.
     */
    val siguiente: Pago?

    init {
        val orden = compareBy<Pago> { !it.vencido }.thenBy { it.dia }.thenBy { -it.importe }.thenBy(Collator.getInstance(Region.locale)) { it.nombre }
        val hasta = hoy.plusDays(PLAZO.toLong())
        fun pago(e: Entrada) = Pago(e, -e.importe, if (e.vencido) null else ChronoUnit.DAYS.between(hoy, e.dia).toInt())
        lista = entradas.filter { it.importe < 0 && !it.pagado && (it.vencido || it.dia in hoy..hasta) }.map(::pago).sortedWith(orden)
        siguiente = if (lista.any { !it.vencido }) null else despues.filter { it.importe < 0 && !it.pagado && !it.vencido && it.dia > hasta && it.dia <= hoy.plusYears(1) }
            .map(::pago).sortedWith(orden).firstOrNull()
    }

    companion object {
        const val PLAZO = 14
        const val DIBUJADOS = 6

        /**
         * De lo que ya sabe Pagos: lo vencido y los cargos de los pagos fijos ([schedule]), y lo que también se espera ([otros]):
         * los cargos de tarjeta, con el extracto abierto, y las aportaciones de los planes de inversión. Para el siguiente, el
         * día del próximo pago fijo ([PaymentSchedule.next]) con todos los de ese día, y lo de [otros] hasta dentro de un año.
         */
        fun de(schedule: PaymentSchedule, otros: PaymentCalendar, hoy: LocalDate): Orbita {
            val hasta = hoy.plusDays(PLAZO.toLong())
            fun fijo(p: ScheduledPayment, vencido: Boolean = false) = Entrada(p.series.trimmedName, p.amount, p.due, Origen.Fijo, vencido = vencido, pago = p)
            fun otro(c: CalendarPayment) =
                Entrada(c.name, c.amount, c.day, if (c.source == PaymentCalendar.FUENTE_INVERSION) Origen.Inversion else Origen.Tarjeta, fuente = c.source)
            val vencidos = schedule.overdue.map { fijo(it, vencido = true) }
            val fijos = schedule.between(hoy, hasta).filter { it.isExpense && it.isOpen }.map { fijo(it) }
            val siguienteFijo = schedule.next?.due?.let { d -> schedule.between(d, d).filter { it.isExpense && it.isOpen } }.orEmpty().map { fijo(it) }
            val despues = otros.between(hasta.plusDays(1), hoy.plusYears(1)).map(::otro)
            return Orbita(vencidos + fijos + otros.between(hoy, hasta).map(::otro), hoy, siguienteFijo + despues)
        }
    }
}

/**
 * Dónde va cada pago en un dibujo de [ancho] × [alto] (`orbita()` de `cinco.py`): «Hoy» en el centro y dos aros, a 7 y a 14
 * días. La distancia al centro son los días que faltan; el área, el importe, con 10 de diámetro como mínimo. El ángulo no
 * significa nada: reparte los pagos a partes iguales, sin ninguno arriba del todo (ahí van los rótulos de los aros), y dos
 * seguidos quedan lejos. Ningún pago pisa «Hoy» ni a otro pago, y ningún rótulo tapa «Hoy»: si a su distancia chocan, el pago
 * se aparta hacia fuera, sin pasar del aro de [Orbita.PLAZO] días (es la regla del tamaño grande de `cinco.py`, para todos).
 * Antes de apartarlo se prueba con el rótulo encima. Uno que vence antes nunca queda más lejos que uno que vence después,
 * como dice la tarjeta («Más cerca del centro, antes se cobra»); si así no caben, se encogen todos ([escala]).
 */
class OrbitaDibujo(
    val orbita: Orbita,
    val ancho: Double,
    val alto: Double,
    val grande: Boolean,
    /** Lo que mide el rótulo de los días de un aro («14 días») con la letra de quien lo usa. */
    val anchoAro: Double = ARO_ROTULO_ANCHO,
    val altoAro: Double = ARO_ROTULO_ALTO,
) {
    /** Un pago: su centro, su radio y si su rótulo va encima (cuando abajo no cabe). */
    data class Pieza(val pago: Orbita.Pago, val angulo: Double, val distancia: Double, val x: Double, val y: Double, val radio: Double, val rotuloArriba: Boolean)

    val cx: Double = ancho / 2
    val cy: Double = alto / 2 - if (grande || orbita.vacia) 0.0 else 8.0
    val r1: Double = minOf(ancho, alto) / 2 - 20

    /** El círculo de «Hoy». */
    val centro: Double = if (grande) 24.0 else 19.0

    /** El radio de los [dias] que faltan. */
    fun aro(dias: Int): Double = 30 + dias.toDouble() / Orbita.PLAZO * (r1 - 30)

    /**
     * Lo que se han encogido todos los círculos para caber antes del aro de [Orbita.PLAZO] días: 1 si caben a su tamaño. Se
     * encogen todos a la vez, así que el área sigue siendo la del importe; los diminutos no bajan de [MINIMO].
     */
    val escala: Double

    val piezas: List<Pieza>

    init {
        val pagos = orbita.dibujados
        val mayor = sqrt((pagos.maxOfOrNull { it.importe } ?: 1).toDouble())
        val k = r1 * .235 / mayor
        var e = 1.0
        var intento = coloca(pagos, k)
        while (!intento.second && mayor * k * e > MINIMO) {
            e *= ENCOGE
            intento = coloca(pagos, k * e)
        }
        escala = e
        piezas = intento.first
    }

    /** El rótulo de los días de un aro: dónde va y si se pinta encima de los pagos (cuando no hay sitio sin ninguno). */
    class RotuloDeAro(val dias: Int, val caja: DoubleArray, val encima: Boolean)

    /**
     * Los rótulos de los dos aros, siempre enteros, de [anchoAro] × [altoAro]. Cada uno va arriba de su aro, como en el diseño;
     * si ahí lo tapa un pago, «Hoy» o el otro rótulo, o se sale del dibujo, abajo, a un lado o en otro punto del aro, y si no,
     * pegado al aro por fuera o por dentro: en el primer sitio libre. Si no hay ninguno, arriba y encima de los pagos, para que se siga leyendo.
     */
    val aros: List<RotuloDeAro> = run {
        val puestos = mutableListOf<RotuloDeAro>()
        for (dias in AROS) {
            // Sobre el aro y, si ahí no cabe, pegado a él por fuera y por dentro (fuera del de 14 días nunca hay pagos).
            val sitios = listOf(0.0, altoAro / 2 + HUECO, -altoAro / 2 - HUECO).flatMap { aparte ->
                val r = aro(dias) + aparte
                SITIOS_DEL_ARO.map { g ->
                    val x = cx + cos(g) * r
                    val y = cy - sin(g) * r
                    doubleArrayOf(x - anchoAro / 2, y - altoAro / 2, x + anchoAro / 2, y + altoAro / 2)
                }
            }
            val libre = sitios.firstOrNull { c ->
                c[0] >= 0 && c[1] >= 0 && c[2] <= ancho && c[3] <= alto && !circuloPisa(cx, cy, centro, c) &&
                    piezas.none { circuloPisa(it.x, it.y, it.radio, c) } && puestos.none { pisa(c, it.caja) }
            }
            puestos += RotuloDeAro(dias, libre ?: sitios.first(), encima = libre == null)
        }
        puestos
    }

    /**
     * Los pagos que llevan rótulo, y si va encima, como `PaymentOrbitChart.labels` de iOS. Por orden, en su sitio (debajo, o
     * encima si abajo no cabe) y, si ahí pisa otro rótulo, otro pago, «Hoy» o los días de un aro, al otro lado. Si tampoco
     * cabe, va sin rótulo: se ve al tocarlo y en la lista. Con la letra grande, ninguno.
     */
    val rotulos: Map<Int, Boolean> = if (grande) emptyMap() else rotulosSinChoques()

    private fun rotulosSinChoques(): Map<Int, Boolean> {
        fun caja(x: Double, y: Double, r: Double) = doubleArrayOf(x - r, y - r, x + r, y + r)
        val ocupado = (listOf(caja(cx, cy, centro)) + AROS.map { diasDelAro(it) }).toMutableList()
        val circulos = piezas.map { caja(it.x, it.y, it.radio) }
        val elegidos = mutableMapOf<Int, Boolean>()
        piezas.forEachIndexed { i, p ->
            val anchura = anchoRotulo(p.pago)
            for (arriba in listOf(p.rotuloArriba, !p.rotuloArriba)) {
                val r = rotulo(p, anchura, arriba)
                if (r[0] < 0 || r[1] < 0 || r[2] > ancho || r[3] > alto || ocupado.any { pisa(r, it) } || circulos.indices.any { it != i && pisa(r, circulos[it]) }) continue
                elegidos[i] = arriba
                ocupado += r
                break
            }
        }
        return elegidos
    }

    /** El rótulo con los días del aro de [dias] («7 días»): dónde ha ido a parar. */
    fun diasDelAro(dias: Int): DoubleArray = aros.first { it.dias == dias }.caja

    /**
     * Coloca [pagos], que vienen por día, con los círculos a [k] por la raíz del importe. Cada uno parte de lo más lejos entre
     * sus días, lo que no pisa «Hoy» y el más lejano de los que vencen antes: uno que vence antes nunca queda más lejos que
     * uno que vence después. Si choca, prueba el rótulo encima y después se aparta hacia fuera. Dice si todos caben antes del
     * aro de [Orbita.PLAZO] días sin pisar «Hoy» ni a otro.
     */
    private fun coloca(pagos: List<Orbita.Pago>, k: Double): Pair<List<Pieza>, Boolean> {
        val puestas = mutableListOf<Pieza>()
        var caben = true
        val plazo = aro(Orbita.PLAZO)
        pagos.forEachIndexed { i, pago ->
            val g = angulo(i, pagos.size)
            val r = max(MINIMO, sqrt(pago.importe.toDouble()) * k)
            val dias = pago.dias ?: 0
            val anchoDelRotulo = anchoRotulo(pago)
            // El rótulo va debajo, como en el diseño; encima si abajo no cabe o si abajo tapa «Hoy» y encima no.
            fun en(d: Double): Pieza {
                val x = cx + cos(g) * d
                val y = cy - sin(g) * d
                val abajo = Pieza(pago, g, d, x, y, r, y + r + HUECO + ROTULO > alto)
                val arriba = abajo.copy(rotuloArriba = true)
                val sube = !grande && !abajo.rotuloArriba && rotuloTapaHoy(abajo, anchoDelRotulo) && y - r - HUECO - ROTULO >= 0 && !rotuloTapaHoy(arriba, anchoDelRotulo)
                return if (sube) arriba else abajo
            }
            fun choca(p: Pieza) = (!grande && rotuloTapaHoy(p, anchoDelRotulo)) || puestas.any { hypot(p.x - it.x, p.y - it.y) < p.radio + it.radio + HUECO }
            val antes = puestas.filter { (it.pago.dias ?: 0) < dias }.maxOfOrNull { it.distancia } ?: 0.0
            var d = maxOf(aro(dias), centro + r + HUECO, antes)
            if (d > plazo) caben = false
            while (d < plazo && choca(en(d))) d += 1.0
            val puesta = en(minOf(d, plazo))
            if (choca(puesta)) caben = false
            puestas += puesta
        }
        return puestas to caben
    }

    /** El rectángulo del rótulo de [p] (izquierda, arriba, derecha, abajo), de [anchura], debajo o, con [encima], encima del pago. */
    fun rotulo(p: Pieza, anchura: Double, encima: Boolean = p.rotuloArriba): DoubleArray {
        val arriba = if (encima) p.y - p.radio - HUECO - ROTULO else p.y + p.radio + HUECO
        return doubleArrayOf(p.x - anchura / 2, arriba, p.x + anchura / 2, arriba + ROTULO)
    }

    /** Si el rótulo de [p], de [anchura], pisa el círculo de «Hoy». */
    fun rotuloTapaHoy(p: Pieza, anchura: Double): Boolean {
        val (x1, y1, x2, y2) = rotulo(p, anchura).toList()
        return hypot(cx.coerceIn(x1, x2) - cx, cy.coerceIn(y1, y2) - cy) < centro
    }

    /** El pago que hay bajo [x], [y], o nulo. Si se pisan, gana el de encima, que es el último dibujado. */
    fun tocado(x: Double, y: Double): Int? =
        piezas.indices.lastOrNull { i -> piezas[i].let { (it.x - x) * (it.x - x) + (it.y - y) * (it.y - y) <= max(it.radio, TOQUE) * max(it.radio, TOQUE) } }

    companion object {
        const val MINIMO = 5.0
        const val ROTULO = 32.0

        /**
         * Dónde se prueba el rótulo de un aro, por orden: arriba, abajo, a los lados y después cada 15 grados, de lo más
         * cerca de arriba a lo más lejos.
         */
        val SITIOS_DEL_ARO = (listOf(90, 270, 0, 180) + (0 until 360 step 15).filter { it % 90 != 0 }.sortedBy { minOf(Math.abs(it - 90), 360 - Math.abs(it - 90)) })
            .map { it * PI / 180 }

        /** Si dos rectángulos (izquierda, arriba, derecha, abajo) se pisan. */
        fun pisa(a: DoubleArray, b: DoubleArray) = a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3]

        /** Si el círculo de centro [x], [y] y radio [r] pisa el rectángulo [c], con [HUECO] de margen. */
        fun circuloPisa(x: Double, y: Double, r: Double, c: DoubleArray) = hypot(x.coerceIn(c[0], c[2]) - x, y.coerceIn(c[1], c[3]) - y) < r + HUECO

        /** Los dos aros: a una semana y al final del plazo. */
        val AROS = listOf(7, Orbita.PLAZO)

        /** El rótulo de los días de un aro, con la letra normal. */
        const val ARO_ROTULO_ANCHO = 56.0
        const val ARO_ROTULO_ALTO = 18.0

        /** Lo que queda entre un pago y lo que tiene al lado: «Hoy», otro pago o su rótulo. */
        const val HUECO = 2.0

        /** Lo más ancho que es un rótulo: el nombre largo se corta. */
        const val ROTULO_ANCHO = 120.0

        /**
         * Lo ancho del rótulo de [pago] en Micro (12): el nombre o el importe, el más largo, con el ancho aproximado de
         * `largo()` de `nucleo.py` y 5 de margen a cada lado.
         */
        fun anchoRotulo(pago: Orbita.Pago): Double =
            minOf(ROTULO_ANCHO, max(largo(pago.nombre), largo(Money.format(-pago.importe, signed = true, options = Money.Display.Standard))) * 12 + 10)

        /** El ancho aproximado de [s] en em, como `largo()` de `nucleo.py`: solo para saber si cabe. */
        fun largo(s: String): Double = s.sumOf { c ->
            when {
                c in " .,·:ijlíI\u00a0" -> .27
                c in "frt-" -> .4
                c in "mMwW" -> .88
                c.isUpperCase() || c in "–−+€" -> .68
                c.isDigit() -> .63
                else -> .58
            }
        }

        /** Lo que se encogen los círculos en cada intento, cuando no caben. */
        const val ENCOGE = .9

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
