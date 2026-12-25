package com.savethemoney.android.ui

import com.savethemoney.android.data.ChargeStatus
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.MovementOrigin
import com.savethemoney.android.data.RecurringCharge
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.RecurringSeries
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** Los textos aprobados en ORC-490, en gastos y en ingresos, con los importes a la vista y ocultos. Datos inventados. */
class TextosPagoTest {
    private val hoy = LocalDate.of(2026, 12, 21)

    @After
    fun aLaVista() {
        Money.display = Money.Display.Standard
    }

    private fun textos(origen: MovementOrigin?, ingreso: Boolean = false, conMovimiento: Boolean = true, previsto: Long = 5_500): TextosPago {
        val signo = if (ingreso) 1 else -1
        val serie = RecurringSeries("s", "h", if (ingreso) "Nómina" else "Comunidad", if (ingreso) RecurringKind.Income else RecurringKind.Essential, 5_500, startsOn = "2026-12-18")
        val cargo = RecurringCharge("c", "h", "s", "2026-12-18", signo * 5_500L, ChargeStatus.Confirmed, "m".takeIf { conMovimiento }, expectedMinor = signo * previsto, movementOrigin = origen)
        return TextosPago(serie, cargo, DeStringsXml, hoy)
    }

    private fun movimiento(texto: String = "Floristería El Patio", dia: String = "2026-12-19", importe: Long = -5_500) = Movement("m", "h", "a", null, dia, importe, texto)

    @Test
    fun laFila() {
        val t = textos(MovementOrigin.Matched)
        assertEquals("Viernes 18 · con FLORISTERÍA EL PATIO", t.fila("Viernes 18", movimiento()))
        assertEquals("Viernes 18", t.fila("Viernes 18", movimiento("COMUNIDAD ")))
        assertEquals("sin cargar, solo el día", "Viernes 18", t.fila("Viernes 18", null))
        assertEquals("Viernes 18 · sin movimiento", textos(null, conMovimiento = false).fila("Viernes 18", null))
    }

    private fun hoja(t: TextosPago, m: Movement? = null) = listOf(t.detalle, "${t.estado} ${t.conQue}", t.porQue, t.boton, t.pregunta, t.quePasa(m, cubierto = false), t.si)

    @Test
    fun enUnGasto() {
        val pregunta = "¿Pasar Comunidad a «Por\u00A0pagar»?"
        val pasar = "Pasar a «Por\u00A0pagar»"
        val seQueda = "No se borra nada: el movimiento se queda en tu lista y tu saldo no cambia. La app no volverá a unirlos."
        val detalle = "Pago del viernes 18 de diciembre · 55,00 €"
        assertEquals(
            listOf(detalle, "Pagado con este movimiento", "La app los unió sola porque se parecen en el importe y en la fecha.", "No es este movimiento", pregunta, seQueda, pasar),
            hoja(textos(MovementOrigin.Matched), movimiento()),
        )
        assertEquals(
            listOf(
                detalle, "Pagado con este movimiento", "La app lo apuntó cuando lo marcaste como pagado.", "No está pagado", pregunta,
                "También se borra su movimiento de 64,20 €, que la app apuntó al marcarlo como pagado.", "Pasar y borrar el movimiento",
            ),
            hoja(textos(MovementOrigin.Created), movimiento(importe = -6_420)),
        )
        assertEquals(
            listOf(detalle, "Pagado sin movimiento", "Su movimiento se borró. Si lo has pagado, déjalo así.", "No está pagado", pregunta, "No se borra nada y tu saldo no cambia.", pasar),
            hoja(textos(null, conMovimiento = false)),
        )
        // No se sabe quién lo apuntó: no se dice por qué, y nunca se borra.
        assertEquals(listOf(detalle, "Pagado con este movimiento", null, "No es este movimiento", pregunta, seQueda, pasar), hoja(textos(null), movimiento()))
        assertEquals("Pago del viernes 18 de diciembre · previsto 60,00 €", textos(null, previsto = 6_000).detalle)
    }

    /** Otro pago ya cubre su periodo: no hay «Deshacer», y se dice antes. */
    @Test
    fun siNoSePuedeDeshacerLoDiceLaPregunta() {
        for (ingreso in listOf(false, true)) for (t in listOf(textos(MovementOrigin.Matched, ingreso), textos(MovementOrigin.Created, ingreso), textos(null, ingreso, conMovimiento = false))) {
            assertEquals("${t.quePasa(movimiento(), cubierto = false)} No se puede deshacer.", t.quePasa(movimiento(), cubierto = true))
        }
    }

    @Test
    fun enUnIngreso() {
        val pregunta = "¿Pasar Nómina a por cobrar?"
        val detalle = "Cobro del viernes 18 de diciembre · 55,00 €"
        assertEquals(
            listOf(
                detalle, "Cobrado con este movimiento", "La app lo apuntó cuando lo marcaste como cobrado.", "No está cobrado", pregunta,
                "También se borra su movimiento de 55,00 €, que la app apuntó al marcarlo como cobrado.", "Pasar y borrar el movimiento",
            ),
            hoja(textos(MovementOrigin.Created, ingreso = true), movimiento(importe = 5_500)),
        )
        val sin = textos(null, ingreso = true, conMovimiento = false)
        assertEquals(
            listOf(detalle, "Cobrado sin movimiento", "Su movimiento se borró. Si lo has cobrado, déjalo así.", "No está cobrado", pregunta, "No se borra nada y tu saldo no cambia.", "Pasar a por cobrar"),
            hoja(sin),
        )
        assertEquals("Cobrado con", sin.pagadoCon)
        assertEquals("Es el cobro de Nómina" to "Del viernes 18 de diciembre", sin.esElPago to sin.delDia)
        assertEquals("Cobro del viernes 18 de diciembre · previsto 60,00 €", textos(null, ingreso = true, previsto = 6_000).detalle)
    }

    @Test
    fun enElDiaYEnElMovimiento() {
        val t = textos(MovementOrigin.Matched)
        assertEquals("Pagado con", t.pagadoCon)
        assertEquals("FLORISTERÍA EL PATIO, sábado 19", t.movimiento(movimiento()))
        assertEquals("FLORISTERÍA EL PATIO, hoy", t.movimiento(movimiento(dia = "2026-12-21")))
        assertEquals("de otro mes, con su mes", "Sábado, 28 de noviembre", t.cuando(movimiento(dia = "2026-11-28")))
        assertEquals("Es el pago de Comunidad" to "Del viernes 18 de diciembre", t.esElPago to t.delDia)
    }

    @Test
    fun conLosImportesOcultos() {
        Money.display = Money.Display(hidesAmounts = true)
        for (ingreso in listOf(false, true)) {
            val t = textos(MovementOrigin.Created, ingreso)
            val que = if (ingreso) "Cobro" else "Pago"
            val como = if (ingreso) "cobrado" else "pagado"
            assertEquals("$que del viernes 18 de diciembre · •••• €", t.detalle)
            assertEquals("$que del viernes 18 de diciembre · importe oculto", leido(t.detalle))
            assertEquals("También se borra su movimiento de •••• €, que la app apuntó al marcarlo como $como.", t.quePasa(movimiento(), cubierto = false))
            assertEquals("También se borra su movimiento de importe oculto, que la app apuntó al marcarlo como $como.", leido(t.quePasa(movimiento(), cubierto = false)))
        }
        assertNull(textos(null).porQue)
    }

    @Test
    fun loQueLeeTalkBack() {
        assertEquals("menos 55,00 €", leido(Money.format(-5_500)))
        assertEquals("55,00 €", leido(Money.format(5_500)))
    }

    /** «29,90 €» quedaba con la cifra al final de una línea y el «€» en la otra. */
    @Test
    fun unImporteNoSeParteEntreDosLineas() {
        assertEquals("Se borra su movimiento de 29,90\u00A0€, y quedan ••••\u00A0€.", sinPartir("Se borra su movimiento de 29,90 €, y quedan •••• €."))
    }
}
