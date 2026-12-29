package com.savethemoney.android.data

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * El gasto de cada día de un mes del hogar (GRAFICOS.md, «Mes en puntos»), en céntimos. Cuenta como Informes
 * ([SpendingReport]): sin transferencias ni excluidos, y un reembolso resta en su día. [sinContar] es la categoría que no
 * cuenta («No cuenta»; al abrirlo, Vivienda). Si el mes es el de [hoy], solo cuenta hasta hoy y los días que faltan van
 * vacíos. El mes empieza el [monthStartDay] del hogar, así que puede tener de 28 a 31 días y empezar a mitad de mes natural.
 * Se comparte con iOS por `testdata/vectors/mes_en_puntos.json`.
 */
class MesEnPuntos(
    movements: List<Movement>,
    categories: List<BudgetCategory>,
    val mes: YearMonth,
    hoy: LocalDate,
    val sinContar: String? = null,
    monthStartDay: Int = 1,
) {
    /** Un día: lo gastado (cero o negativo, sin punto), si aún no ha llegado y si es hoy. */
    data class Dia(val fecha: LocalDate, val importe: Long, val futuro: Boolean, val hoy: Boolean)

    /**
     * Por qué no hay ningún punto: no hay ningún gasto ([Nada]), solo los hay de la categoría que no cuenta ([SinContar]), o
     * lo devuelto deja cada día a cero o a favor ([Devuelto]). Cada uno se dice distinto: «no tiene gastos» solo es verdad
     * en el primero.
     */
    enum class Vacio { Nada, SinContar, Devuelto }

    /** Uno de los días de más gasto, con la categoría que más pesa ese día («Sábado 12 · Juguetes y libros»). */
    data class Alto(val fecha: LocalDate, val importe: Long, val categoria: String?)

    val rango: ClosedRange<LocalDate> = mes.period(monthStartDay)

    val dias: List<Dia>

    /** Lo gastado en el mes, neto, sin [sinContar]. */
    val total: Long

    /** Lo del día de más gasto; cero si no hay ninguno con algo. */
    val tope: Long

    /** Los [ALTOS] días de más gasto, de mayor a menor; a igual importe, el primero. */
    val altos: List<Alto>

    /** La columna del primer día: 0 el lunes, 6 el domingo. */
    val primero: Int = rango.start.dayOfWeek.value - 1

    /** Filas de la cuadrícula: de 4 (un febrero que empieza en lunes) a 6. */
    val filas: Int get() = (primero + dias.size + 6) / 7

    /** Sin un solo día con gasto: el mes con sus días vacíos y 0,00 €. */
    val vacio: Boolean get() = tope <= 0

    /** Por qué está [vacio]; nulo si no lo está. */
    val porQueVacio: Vacio?

    /** El mes ya ha acabado: lo que se dice va en pasado. */
    val pasado: Boolean = hoy > rango.endInclusive

    init {
        val hasta = if (hoy in rango) hoy else rango.endInclusive
        val cuenta = if (hoy < rango.start) null else rango.start..hasta
        fun informe(r: ClosedRange<LocalDate>, solo: String? = null) =
            SpendingReport(movements, categories, r, ReportKind.Expense, setOfNotNull(solo), monthStartDay)
        val todo = cuenta?.let { informe(it) }
        val fuera = if (cuenta != null && sinContar != null) informe(cuenta, sinContar) else null
        val porDia = todo?.byDay.orEmpty().mapValues { (d, v) -> v - (fuera?.byDay?.get(d) ?: 0) }
        val n = ChronoUnit.DAYS.between(rango.start, rango.endInclusive).toInt() + 1
        dias = List(n) { i ->
            val d = rango.start.plusDays(i.toLong())
            Dia(d, porDia[d] ?: 0, d > hoy, d == hoy)
        }
        total = (todo?.total ?: 0) - (fuera?.total ?: 0)
        tope = max(0, dias.maxOfOrNull { it.importe } ?: 0)
        // Una fila de una categoría es que tiene algún movimiento, aunque sume cero o quede a favor.
        val cuentan = todo?.byCategory.orEmpty().any { it.id != sinContar }
        val quitados = fuera?.byCategory.orEmpty().isNotEmpty()
        porQueVacio = when {
            tope > 0 -> null
            cuentan -> Vacio.Devuelto
            quitados -> Vacio.SinContar
            else -> Vacio.Nada
        }
        altos = dias.filter { it.importe > 0 }.sortedWith(compareBy({ -it.importe }, { it.fecha })).take(ALTOS).map { dia ->
            val categoria = informe(dia.fecha..dia.fecha).byCategory.firstOrNull { it.id != sinContar && it.amount > 0 }
            Alto(dia.fecha, dia.importe, categoria?.title)
        }
    }

    /** La parte del radio mayor que lleva [dia]: el área es lo gastado, así que es la raíz. Cero si no tiene gasto. */
    fun radio(dia: Dia): Double = if (dia.importe <= 0 || tope <= 0) 0.0 else sqrt(dia.importe.toDouble() / tope)

    companion object {
        const val ALTOS = 3

        /**
         * Lo que no cuenta al abrirlo por primera vez: la categoría de gasto «Vivienda», si el hogar la tiene (el alquiler, en
         * un solo día, dejaría los demás en puntos mínimos). Después manda lo que elija cada uno en «No cuenta».
         */
        fun sinContarAlAbrir(categories: List<BudgetCategory>): String? =
            categories.firstOrNull { it.kind == CategoryKind.Expense && it.trimmedName.equals(VIVIENDA, ignoreCase = true) }?.id

        private const val VIVIENDA = "Vivienda"
    }
}

/**
 * Dónde va cada día en un dibujo de [ancho] × [alto] (`puntos()` de `cinco.py`): siete columnas, de lunes a domingo, bajo una
 * fila de 22 con las iniciales. El círculo de fondo tiene el radio que cabe; el punto, ese radio por [MesEnPuntos.radio], con
 * un mínimo de 4 (8 de diámetro). Si el punto es pequeño, baja al fondo del círculo y deja ver el número. Con la letra
 * [grande], el número va encima del círculo y el punto se queda en su centro; [numero] es lo alto que sale el número con esa
 * letra, y cada fila le deja ese sitio, así que nunca monta sobre su círculo ni sobre el de encima ([altoDe] dice lo alto
 * que queda el dibujo).
 */
class MesEnPuntosDibujo(val puntos: MesEnPuntos, val ancho: Double, val alto: Double, val grande: Boolean, val numero: Double = NUMERO) {
    /** Un día del dibujo: su centro, el radio de su punto (cero si no tiene), dónde va el punto y si el número va dentro. */
    data class Pieza(val dia: MesEnPuntos.Dia, val columna: Int, val fila: Int, val x: Double, val y: Double, val radio: Double, val yPunto: Double) {
        val chico: Boolean get() = radio > 0 && radio <= CHICO

        /** El número va sobre el punto (en `sobreAcento`) solo si el punto es grande. */
        val numeroDentro: Boolean get() = radio > CHICO
    }

    val columna: Double = ancho / 7

    /** Lo alto de la fila de las iniciales: con la letra grande, lo que mide una letra y un poco. */
    val cabecera: Double = if (grande) max(CABECERA, numero + 4) else CABECERA
    val fila: Double = (alto - cabecera) / puntos.filas

    /** El radio del círculo de fondo. Con la letra grande, en lo que deja el número en su fila. */
    val fondo: Double = min(min(columna, if (grande) fila - numero - HUECO else fila), 60.0) / 2 - 1.5

    val piezas: List<Pieza> = puntos.dias.mapIndexed { i, dia ->
        val c = i + puntos.primero
        val x = columna * (c % 7 + .5)
        val y = if (grande) cabecera + fila * (c / 7) + numero + HUECO + fondo + 1.5 else cabecera + fila * (c / 7 + .5)
        val r = puntos.radio(dia).let { if (it > 0) max(MINIMO, fondo * it) else 0.0 }
        val chico = !grande && r > 0 && r <= CHICO
        Pieza(dia, c % 7, c / 7, x, y, r, if (chico) y + fondo - r - 3 else y)
    }

    /** Dónde empieza el número de [p]: con la letra grande, encima de su círculo y a [HUECO]; si no, dentro. */
    fun arribaDelNumero(p: Pieza): Double = if (grande) p.y - fondo - 1.5 - HUECO - numero else p.y - 8 - if (p.chico) 5 else 0

    /** El día que hay bajo [x], [y], o nulo si es un hueco de la cuadrícula. */
    fun tocado(x: Double, y: Double): Int? {
        if (y < cabecera || x < 0 || x >= ancho) return null
        val c = (x / columna).toInt()
        val f = ((y - cabecera) / fila).toInt()
        val i = f * 7 + c - puntos.primero
        return i.takeIf { it in puntos.dias.indices }
    }

    companion object {
        const val CABECERA = 22.0
        const val MINIMO = 4.0
        const val CHICO = 8.5

        /** Lo alto del número de un día con la letra normal (Micro, 16 de línea), y lo que queda entre él y su círculo. */
        const val NUMERO = 16.0
        const val HUECO = 3.0

        /**
         * Lo alto del dibujo: 300 con la letra normal; con la grande, las iniciales y, por fila, el número de [numero] de alto
         * y un círculo de hasta 44.
         */
        fun altoDe(ancho: Double, filas: Int, grande: Boolean, numero: Double = NUMERO): Double =
            if (!grande) 300.0 else max(CABECERA, numero + 4) + filas * (numero + HUECO + min(ancho / 7, 44.0))
    }
}
