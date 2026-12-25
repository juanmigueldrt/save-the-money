package com.savethemoney.android.ui

import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.ChargeStatus
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.MonthlyBills
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.PaymentStatus
import com.savethemoney.android.data.RecurringCharge
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.RecurringSeries
import com.savethemoney.android.data.ScheduledPayment
import com.savethemoney.android.ui.panel.EstadoTarjeta
import com.savethemoney.android.ui.panel.datosPagos
import com.savethemoney.android.ui.panel.datosPdfPagos
import com.savethemoney.android.ui.panel.semanasDe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** Marcar un pago como pagado, deshacerlo y los pagos de una vez, con el servidor en memoria. Datos inventados. */
class PagosTest {
    /** Una petición a medias: avisa en [llega] y no responde hasta [sigue]. */
    private class Parada {
        val llega = CompletableDeferred<Unit>()
        val sigue = CompletableDeferred<Unit>()

        suspend fun espera() {
            llega.complete(Unit)
            sigue.await()
        }
    }

    private class Servidor(val real: InMemoryFinance = InMemoryFinance()) : FinanceService by real {
        var fallaBorrar = false
        var fallanCargos = false
        var fallanSeries = false
        var pierdeConfirmacion = false
        var fallaCrearCargo = false
        var fallaCambiarA: ChargeStatus? = null
        var pierdeCambio = false
        var fallaCambio = false
        var lecturasDeCargos = 0
        var paraCambio: Parada? = null
        var paraLectura: Parada? = null
        var paraBorrar: Parada? = null

        /** Como el servidor de ORC-447: al cambiar de día un pago de una vez, mueve también su cargo. */
        var mueveElCargo = false

        /** Lee antes de esperar: lo que devuelve es de cuando empezó. Solo se para la primera; las siguientes pasan. */
        override suspend fun recurringSeries(householdId: String) =
            if (fallanSeries) throw AppError.Network else real.recurringSeries(householdId).also { paraLectura.also { paraLectura = null }?.espera() }

        override suspend fun updateCharge(charge: RecurringCharge, status: ChargeStatus, transactionId: String?) =
            if (status == fallaCambiarA) throw AppError.Network else real.updateCharge(charge, status, transactionId)

        override suspend fun createCharges(charges: List<RecurringCharge>) = if (fallaCrearCargo) throw AppError.Network else real.createCharges(charges)
        override suspend fun updateRecurring(series: RecurringSeries): RecurringSeries {
            paraCambio?.espera()
            if (fallaCambio) throw AppError.Network
            val antes = real.recurringSeries(series.householdId).single { it.id == series.id }
            val saved = real.updateRecurring(series)
            if (mueveElCargo && antes.isOneOff && saved.isOneOff && antes.startsOn != saved.startsOn) mueve(antes, saved)
            if (pierdeCambio) throw AppError.Network
            return saved
        }

        private suspend fun mueve(antes: RecurringSeries, saved: RecurringSeries) {
            val cargo = real.recurringCharges(saved.householdId)
                .firstOrNull { it.seriesId == saved.id && it.dueOn == antes.startsOn && it.status != ChargeStatus.Skipped } ?: return
            if (cargo.status == ChargeStatus.Confirmed) {
                val nuevo = real.createCharges(listOf(cargo.copy(dueOn = saved.startsOn))).single()
                real.updateCharge(nuevo, ChargeStatus.Confirmed, cargo.transactionId)
            }
            real.updateCharge(cargo, ChargeStatus.Skipped, null)
        }

        override suspend fun deleteMovement(movementId: String) {
            paraBorrar?.espera()
            if (fallaBorrar) throw AppError.Network
            real.deleteMovement(movementId)
        }

        override suspend fun recurringCharges(householdId: String): List<RecurringCharge> {
            lecturasDeCargos++
            return if (fallanCargos) throw AppError.Network else real.recurringCharges(householdId)
        }

        override suspend fun confirmCharge(chargeId: String, draft: MovementDraft) =
            real.confirmCharge(chargeId, draft).also { if (pierdeConfirmacion) throw AppError.Network }

        suspend fun deEsteMes() = real.movements("h", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))
    }

    private val hoy = LocalDate.of(2026, 12, 21)
    private val servidor = Servidor()
    private val finance = FinanceModel(Household("h", "Casa"), servidor, today = { hoy })
    private lateinit var cuenta: Account

    private suspend fun prepara(vararg series: RecurringSeries) {
        cuenta = servidor.real.createAccount(AccountDraft("Cuenta"), "h")
        series.forEach { servidor.real.createRecurring(it) }
        finance.load()
    }

    private fun serie(nombre: String, empieza: String, termina: String? = null, desde: String = "2026-12-01") =
        RecurringSeries("", "h", nombre, RecurringKind.Essential, 6420, startsOn = empieza, endsOn = termina, pendingFrom = desde)

    private fun delMes(): List<ScheduledPayment> = finance.planning.schedule.month(YearMonth.of(2026, 12)).all
    private suspend fun cargos() = servidor.real.recurringCharges("h")

    /** Para las pruebas que esperan a una [Parada]: si algo se bloquea, falla en vez de quedarse en marcha. */
    private fun conLimite(prueba: suspend CoroutineScope.() -> Unit) = runBlocking { withTimeout(10_000, prueba) }

    @Test
    fun marcarAntesDeSuDiaApuntaElMovimientoHoyYSeDeshace() = runBlocking {
        prepara(serie("Luz", "2026-12-23"))
        assertEquals(PaymentStatus.Due, delMes().single().status)

        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        assertEquals("lleva la fecha de hoy, no la de un día que no ha llegado", hoy, servidor.deEsteMes().single { it.id == paid.movementId }.day)
        assertEquals(-6420L, finance.balance(cuenta))
        assertEquals(PaymentStatus.Paid, delMes().single().status)
        assertTrue("ya no está entre los próximos", finance.planning.upcoming.none { it.due == LocalDate.of(2026, 12, 23) })

        finance.undoPaid(paid)
        assertEquals(0L, finance.balance(cuenta))
        assertEquals(PaymentStatus.Due, delMes().single().status)
        assertTrue("un cargo que no ha llegado no pide confirmación", finance.planning.pending.isEmpty())

        finance.markPaid(delMes().single(), cuenta.id)
        assertEquals("repetir no crea otro cargo", 1, cargos().size)
        assertEquals(-6420L, finance.balance(cuenta))
    }

    @Test
    fun loVencidoSeApuntaConSuFecha() = runBlocking {
        prepara(serie("Comunidad", "2026-12-18"))
        val vencido = delMes().single()
        assertEquals(PaymentStatus.Overdue, vencido.status)
        finance.markPaid(vencido, cuenta.id)
        assertEquals(LocalDate.of(2026, 12, 18), servidor.deEsteMes().single().day)
        assertTrue(finance.planning.pending.isEmpty())
    }

    /** Otro dispositivo lo pagó mientras este lo tenía delante: no se paga dos veces y se ve lo que hay. */
    @Test
    fun siYaLoPagoOtroDispositivoNoSeDuplica() = runBlocking {
        prepara(serie("Luz", "2026-12-23"))
        val visto = delMes().single()
        FinanceModel(Household("h", "Casa"), servidor, today = { hoy }).apply { load() }.markPaid(visto, cuenta.id)
        try {
            finance.markPaid(visto, cuenta.id)
            fail("tenía que fallar")
        } catch (e: AppError) {
            assertEquals(AppError.MovementChanged, e)
        }
        assertEquals(PaymentStatus.Paid, delMes().single().status)
        assertEquals(-6420L, servidor.real.balances("h")[cuenta.id])
    }

    /** Se tocan dos casillas sin esperar a que se guarde la primera: se marcan las dos y «Deshacer» es de la última. */
    @Test
    fun dosPagosSeguidosSeMarcanLosDos() = conLimite {
        prepara(serie("Luz", "2026-12-19"), serie("Agua", "2026-12-20"))
        val (luz, agua) = delMes().sortedBy { it.due }
        val primero = launch { finance.markPaid(luz, cuenta.id) }
        val segundo = launch { finance.markPaid(agua, cuenta.id) }
        primero.join()
        segundo.join()
        assertTrue(delMes().all { it.status == PaymentStatus.Paid })
        assertEquals(2, servidor.deEsteMes().size)

        assertEquals("Agua", finance.deshacer.dato)
        assertEquals(agua.id, finance.deshacer.clave)
        assertTrue(finance.deshacer.deshace())
        assertEquals(listOf(luz.id), delMes().filter { it.status == PaymentStatus.Paid }.map { it.id })
    }

    /** Se toca «Deshacer» en Luz con Agua a medio guardar: la casilla que se vacía es la de Luz, aunque lo último sea ya Agua. */
    @Test
    fun loQueSeDeshaceNoCambiaAlGuardarseOtro() = conLimite {
        prepara(serie("Luz", "2026-12-19"), serie("Agua", "2026-12-20"))
        val (luz, agua) = delMes().sortedBy { it.due }
        finance.markPaid(luz, cuenta.id)
        val borrado = Parada().also { servidor.paraBorrar = it }
        val deshacer = finance.deshacer
        val quita = launch { deshacer.deshace() }
        borrado.llega.await()
        val paga = launch { finance.markPaid(agua, cuenta.id) }
        assertEquals(luz.id, deshacer.deshaciendo)

        // Lo que hace el guardado de otro pago al acabar.
        deshacer.ofrece(1, "Agua", agua.id) {}
        assertEquals(agua.id to luz.id, deshacer.clave to deshacer.deshaciendo)
        borrado.sigue.complete(Unit)
        quita.join()
        paga.join()
        assertNull(deshacer.deshaciendo)
        assertEquals(agua.id, deshacer.clave)
        assertEquals(listOf(agua.id), delMes().filter { it.status == PaymentStatus.Paid }.map { it.id })
    }

    /** Otro dispositivo lo emparejó con un movimiento importado, igual en todo: está pagado, pero no se ofrece borrarlo. */
    @Test
    fun siYaLoEmparejoUnoImportadoNoSePuedeDeshacer() = runBlocking {
        prepara(serie("Luz", "2026-12-18"))
        val visto = delMes().single()
        servidor.real.importMovements(listOf(MovementDraft(cuenta.id, null, LocalDate.of(2026, 12, 18), -6420, "Luz", importHash = "huella")), "h")
        FinanceModel(Household("h", "Casa"), servidor, today = { hoy }).load()
        assertEquals("lo empareja el otro dispositivo", ChargeStatus.Confirmed, cargos().single().status)

        assertNull(finance.markPaid(visto, cuenta.id))
        assertEquals("se dice, pero sin «Deshacer»", "Luz" to false, finance.deshacer.dato to finance.deshacer.sePuede)
        assertEquals(PaymentStatus.Paid, delMes().single().status)
        assertEquals("huella", servidor.deEsteMes().single().importHash)
        assertEquals(-6420L, finance.balance(cuenta))
    }

    /** Lo mismo con uno apuntado a mano en otro día y con otro concepto. */
    @Test
    fun siYaLoEmparejoOtroMovimientoNoSePuedeDeshacer() = runBlocking {
        prepara(serie("Luz", "2026-12-18"))
        val visto = delMes().single()
        servidor.real.addMovement(MovementDraft(cuenta.id, null, LocalDate.of(2026, 12, 19), -6420, "Recibo"), "h")
        FinanceModel(Household("h", "Casa"), servidor, today = { hoy }).load()

        assertNull(finance.markPaid(visto, cuenta.id))
        assertEquals(PaymentStatus.Paid, delMes().single().status)
        assertEquals("Recibo", servidor.deEsteMes().single().description)
    }

    @Test
    fun siDeshacerNoBorraElMovimientoSigueComoPagado() = runBlocking {
        prepara(serie("Luz", "2026-12-21"))
        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        servidor.fallaBorrar = true
        try {
            finance.undoPaid(paid)
            fail("tenía que fallar")
        } catch (e: AppError) {
            assertEquals(AppError.Network, e)
        }
        assertEquals(PaymentStatus.Paid, delMes().single().status)
        assertEquals(paid.movementId, cargos().single().transactionId)
    }

    /** Sin conexión a mitad de «Deshacer», con el pago adelantado (no se empareja solo): volver a pagarlo no lo apunta dos veces. */
    @Test
    fun deshacerAMediasYVolverAPagarNoDuplica() = runBlocking {
        prepara(serie("Luz", "2026-12-30"))
        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        servidor.fallaBorrar = true
        val errores = mutableListOf<AppError>()
        suspend fun intenta(block: suspend () -> Unit) = try {
            block()
        } catch (e: AppError) {
            errores += e
        }
        intenta { finance.undoPaid(paid) }
        assertEquals(PaymentStatus.Scheduled, delMes().single().status)
        intenta { finance.markPaid(delMes().single(), cuenta.id) }
        assertEquals("no se paga otra vez si el movimiento sigue ahí", listOf<AppError>(AppError.Network, AppError.Network), errores)
        assertEquals(1, servidor.deEsteMes().size)

        servidor.fallaBorrar = false
        finance.markPaid(delMes().single(), cuenta.id)
        assertEquals(1, servidor.deEsteMes().size)
        assertEquals(-6420L, finance.balance(cuenta))
    }

    /** El pago llegó y se perdió la respuesta: repetirlo lo da por pagado, sin error y sin otro movimiento. */
    @Test
    fun repetirUnPagoQueYaLlegoLoDaPorPagado() = runBlocking {
        prepara(serie("Luz", "2026-12-23"))
        servidor.pierdeConfirmacion = true
        servidor.fallanCargos = true
        try {
            finance.markPaid(delMes().single(), cuenta.id)
            fail("tenía que fallar")
        } catch (e: AppError) {
            assertEquals(AppError.Network, e)
        }
        servidor.pierdeConfirmacion = false
        servidor.fallanCargos = false
        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        assertEquals(PaymentStatus.Paid, delMes().single().status)
        assertEquals(paid.movementId, servidor.deEsteMes().single().id)
    }

    @Test
    fun unPagoDeUnaVezYaPagadoSigueEstandoloAlCambiarDeDia() = runBlocking {
        prepara(serie("Matrícula", "2026-12-22", "2026-12-22"))
        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        finance.planning.save(finance.planning.series.single().copy(startsOn = "2026-12-28", endsOn = "2026-12-28"))
        val pago = delMes().single()
        assertEquals(LocalDate.of(2026, 12, 28), pago.due)
        assertEquals(PaymentStatus.Paid, pago.status)
        assertEquals(paid.movementId, pago.charge?.transactionId)
        assertEquals(1, servidor.deEsteMes().size)
    }

    /** Se corta al cambiarlo de día, con el cargo nuevo ya pagado y el anterior sin saltar: al volver a cargar queda uno. */
    @Test
    fun siSeCortaAlCambiarDeDiaUnPagoYaPagadoSeReparaAlCargar() = runBlocking {
        prepara(serie("Matrícula", "2026-12-22", "2026-12-22"))
        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        servidor.fallaCambiarA = ChargeStatus.Skipped
        finance.planning.save(finance.planning.series.single().copy(startsOn = "2026-12-28", endsOn = "2026-12-28"))
        assertEquals("los dos con el mismo movimiento", listOf(paid.movementId, paid.movementId), cargos().map { it.transactionId })

        servidor.fallaCambiarA = null
        // La app se cerró y no recuerda el cambio.
        val otra = FinanceModel(Household("h", "Casa"), servidor, today = { hoy }).apply { load() }
        val pago = otra.planning.schedule.month(YearMonth.of(2026, 12)).all.single()
        assertEquals(LocalDate.of(2026, 12, 28), pago.due)
        assertEquals(PaymentStatus.Paid, pago.status)
        assertEquals(paid.movementId, pago.charge?.transactionId)
        assertEquals(1, servidor.deEsteMes().size)
    }

    private val cortes = listOf<Pair<String, (Boolean) -> Unit>>(
        "al crear el cargo" to { falla -> servidor.fallaCrearCargo = falla },
        "al darlo por pagado" to { falla -> servidor.fallaCambiarA = ChargeStatus.Confirmed.takeIf { falla } },
        "al saltar el anterior" to { falla -> servidor.fallaCambiarA = ChargeStatus.Skipped.takeIf { falla } },
    )

    /** Paga un pago de una vez del día 22, lo pasa al 28 y lo corta. Devuelve su movimiento. */
    private suspend fun cortaElCambioDeDia(nombre: String, corta: (Boolean) -> Unit): String {
        finance.planning.save(serie(nombre, "2026-12-22", "2026-12-22").copy(id = nombre))
        val paid = finance.markPaid(delMes().single { it.series.id == nombre }, cuenta.id)!!
        corta(true)
        finance.planning.save(finance.planning.series.single { it.id == nombre }.copy(startsOn = "2026-12-28", endsOn = "2026-12-28"))
        return paid.movementId
    }

    private suspend fun sigueSiendoUnSoloPago(nombre: String, movimiento: String) {
        val pago = delMes().single { it.series.id == nombre }
        assertEquals(nombre, LocalDate.of(2026, 12, 28), pago.due)
        assertEquals(nombre, PaymentStatus.Paid, pago.status)
        assertEquals(nombre, movimiento, pago.charge?.transactionId)
        assertEquals(nombre, 1, servidor.deEsteMes().count { it.description == nombre })
    }

    @Test
    fun unCambioDeDiaCortadoEnCualquierPasoSeAcabaAlCargar() = runBlocking {
        prepara()
        for ((nombre, corta) in cortes) {
            val movimiento = cortaElCambioDeDia(nombre, corta)
            corta(false)
            finance.load()
            sigueSiendoUnSoloPago(nombre, movimiento)
        }
    }

    /** Sin volver a cargar: o se acaba el cambio o no se paga, pero nunca dos veces. */
    @Test
    fun unCambioDeDiaCortadoNoSePagaDosVeces() = runBlocking {
        prepara()
        for ((nombre, corta) in cortes) {
            val movimiento = cortaElCambioDeDia(nombre, corta)
            val visto = delMes().single { it.series.id == nombre && it.due == LocalDate.of(2026, 12, 28) }
            try {
                finance.markPaid(visto, cuenta.id)
                fail("tenía que fallar: $nombre")
            } catch (e: AppError) {
                assertEquals(nombre, AppError.Network, e)
            }
            corta(false)
            assertNull("ya estaba pagado: $nombre", finance.markPaid(visto, cuenta.id))
            sigueSiendoUnSoloPago(nombre, movimiento)
        }
    }

    /** El cambio de día llegó y se perdió la respuesta. */
    @Test
    fun siSePierdeLaRespuestaDelCambioDeDiaSiguePagado() = runBlocking {
        prepara()
        try {
            cortaElCambioDeDia("Matrícula") { servidor.pierdeCambio = it }
            fail("tenía que fallar")
        } catch (e: AppError) {
            assertEquals(AppError.Network, e)
        }
        servidor.pierdeCambio = false
        finance.load()
        sigueSiendoUnSoloPago("Matrícula", servidor.deEsteMes().single().id)
    }

    /** El cambio no llegó: sigue pagado en su día y no queda nada que acabar en cada carga. */
    @Test
    fun siElCambioDeDiaNoLlegaNoSeQuedaApuntado() = runBlocking {
        prepara()
        try {
            cortaElCambioDeDia("Matrícula") { servidor.fallaCambio = it }
            fail("tenía que fallar")
        } catch (e: AppError) {
            assertEquals(AppError.Network, e)
        }
        servidor.lecturasDeCargos = 0
        finance.load()
        assertEquals("una sola lectura de los cargos", 1, servidor.lecturasDeCargos)
        val pago = delMes().single()
        assertEquals(LocalDate.of(2026, 12, 22), pago.due)
        assertEquals(PaymentStatus.Paid, pago.status)
    }

    /** Una carga entera cabe dentro del guardado y lee el día viejo: el cambio no se olvida. */
    @Test
    fun cargarMientrasSeGuardaElCambioDeDiaNoLoOlvida() = conLimite {
        prepara(serie("Matrícula", "2026-12-22", "2026-12-22").copy(id = "Matrícula"))
        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        val cambio = Parada().also { servidor.paraCambio = it }
        val guardado = launch { finance.planning.save(finance.planning.series.single().copy(startsOn = "2026-12-28", endsOn = "2026-12-28")) }
        cambio.llega.await()
        finance.load()
        assertEquals("leyó el día viejo", LocalDate.of(2026, 12, 22), delMes().single().due)

        cambio.sigue.complete(Unit)
        guardado.join()
        sigueSiendoUnSoloPago("Matrícula", paid.movementId)
        finance.load()
        sigueSiendoUnSoloPago("Matrícula", paid.movementId)
    }

    /** El primer guardado falló y se repite con una carga ya empezada, que acaba antes que él: tampoco se olvida. */
    @Test
    fun repetirElCambioDeDiaConUnaCargaEmpezadaNoLoOlvida() = conLimite {
        prepara()
        try {
            cortaElCambioDeDia("Matrícula") { servidor.fallaCambio = it }
            fail("tenía que fallar")
        } catch (e: AppError) {
            assertEquals(AppError.Network, e)
        }
        servidor.fallaCambio = false
        val movimiento = servidor.deEsteMes().single().id
        val lectura = Parada().also { servidor.paraLectura = it }
        val cambio = Parada().also { servidor.paraCambio = it }
        val carga = launch { finance.load() }
        lectura.llega.await()
        val guardado = launch { finance.planning.save(finance.planning.series.single().copy(startsOn = "2026-12-28", endsOn = "2026-12-28")) }
        cambio.llega.await()
        lectura.sigue.complete(Unit)
        carga.join()
        assertEquals("leyó el día viejo", LocalDate.of(2026, 12, 22), delMes().single().due)

        cambio.sigue.complete(Unit)
        guardado.join()
        sigueSiendoUnSoloPago("Matrícula", movimiento)
        finance.load()
        sigueSiendoUnSoloPago("Matrícula", movimiento)
    }

    private suspend fun intenta(block: suspend () -> Unit): AppError? = try {
        block()
        null
    } catch (e: AppError) {
        e
    }

    private suspend fun alDia28() = finance.planning.save(finance.planning.series.single().copy(startsOn = "2026-12-28", endsOn = "2026-12-28"))

    /** Otro dispositivo lo pagó y aquí no se sabe: al cambiarlo de día sigue pagado. Si no se puede mirar, no se cambia. */
    @Test
    fun cambiarDeDiaUnPagoQuePagoOtroDispositivoNoLoCobraOtraVez() = runBlocking {
        prepara(serie("Matrícula", "2026-12-22", "2026-12-22").copy(id = "Matrícula"))
        val otro = FinanceModel(Household("h", "Casa"), servidor, today = { hoy }).apply { load() }
        val suyo = otro.markPaid(delMes().single(), cuenta.id)!!

        servidor.fallanCargos = true
        assertEquals(AppError.Network, intenta { alDia28() })
        assertEquals("no se ha cambiado", "2026-12-22", servidor.real.recurringSeries("h").single().startsOn)

        servidor.fallanCargos = false
        alDia28()
        sigueSiendoUnSoloPago("Matrícula", suyo.movementId)
    }

    /** «Deshacer» después de cambiarlo de día, o con el cambio cortado: queda un solo pago, sin pagar y en el día nuevo. */
    @Test
    fun deshacerUnPagoQueHaCambiadoDeDia() = runBlocking {
        prepara()
        for ((nombre, corta) in cortes + ("entero" to { _: Boolean -> })) {
            finance.planning.save(serie(nombre, "2026-12-22", "2026-12-22").copy(id = nombre))
            val paid = finance.markPaid(delMes().single { it.series.id == nombre }, cuenta.id)!!
            corta(true)
            finance.planning.save(finance.planning.series.single { it.id == nombre }.copy(startsOn = "2026-12-28", endsOn = "2026-12-28"))
            if (nombre != "entero") assertEquals(nombre, AppError.Network, intenta { finance.undoPaid(paid) })
            corta(false)

            finance.undoPaid(paid)
            val pago = delMes().single { it.series.id == nombre }
            assertEquals(nombre, LocalDate.of(2026, 12, 28) to PaymentStatus.Scheduled, pago.due to pago.status)
            assertTrue(nombre, servidor.deEsteMes().isEmpty())
            assertTrue("$nombre: ningún cargo se queda pagado", cargos().none { it.status == ChargeStatus.Confirmed })
        }
    }

    /** «Deshacer» a medias y después cambia de día: al pagarlo en el nuevo se borra el movimiento que quedaba. */
    @Test
    fun deshacerAMediasYCambiarDeDiaNoDuplica() = runBlocking {
        prepara(serie("Matrícula", "2026-12-30", "2026-12-30"))
        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        servidor.fallaBorrar = true
        assertEquals(AppError.Network, intenta { finance.undoPaid(paid) })
        servidor.fallaBorrar = false

        alDia28()
        val otraVez = finance.markPaid(delMes().single(), cuenta.id)!!
        assertEquals(listOf(otraVez.movementId), servidor.deEsteMes().map { it.id })
        assertEquals(-6420L, finance.balance(cuenta))
    }

    /** «Deshacer» a medias con otro pago vencido del mismo importe: ese no se da por pagado con el movimiento que quedaba. */
    @Test
    fun deshacerAMediasNoPagaOtroPagoDelMismoImporte() = runBlocking {
        prepara(serie("Dentista", "2026-12-18", "2026-12-18"), serie("Seguro", "2026-12-30", "2026-12-30"))
        fun pago(nombre: String) = delMes().single { it.series.name == nombre }
        val paid = finance.markPaid(pago("Seguro"), cuenta.id)!!
        servidor.fallaBorrar = true
        assertEquals(AppError.Network, intenta { finance.undoPaid(paid) })
        servidor.fallaBorrar = false
        finance.load()
        assertEquals("nadie ha pagado el dentista", PaymentStatus.Overdue, pago("Dentista").status)

        val otraVez = finance.markPaid(pago("Seguro"), cuenta.id)!!
        assertEquals(listOf(otraVez.movementId), servidor.deEsteMes().map { it.id })
        assertEquals(PaymentStatus.Overdue, pago("Dentista").status)
        assertEquals(-6420L, finance.balance(cuenta))
    }

    /** Apartar el movimiento a medio deshacer no tapa el que sí es del otro pago, por ejemplo uno importado. */
    @Test
    fun deshacerAMediasDejaEmparejarElOtroPagoConElSuyo() = runBlocking {
        prepara(serie("Dentista", "2026-12-18", "2026-12-18"), serie("Seguro", "2026-12-30", "2026-12-30"))
        val paid = finance.markPaid(delMes().single { it.series.name == "Seguro" }, cuenta.id)!!
        servidor.fallaBorrar = true
        assertEquals(AppError.Network, intenta { finance.undoPaid(paid) })
        // Más lejos de su día que el que quedaba a medias (18 al 21): con los dos en la lista ganaría el otro.
        servidor.real.importMovements(listOf(MovementDraft(cuenta.id, null, LocalDate.of(2026, 12, 14), -6420, "Clínica", importHash = "huella")), "h")
        finance.load()

        val suyo = servidor.deEsteMes().single { it.description == "Clínica" }.id
        assertEquals(suyo, cargos().single { it.dueOn == "2026-12-18" }.transactionId)
        assertEquals(PaymentStatus.Paid, delMes().single { it.series.name == "Dentista" }.status)
    }

    /** «Deshacer» a medias y otro dispositivo paga ese cargo: repetirlo borra solo el movimiento que quedaba. */
    @Test
    fun deshacerAMediasNoSueltaElPagoDeOtroDispositivo() = runBlocking {
        prepara(serie("Luz", "2026-12-30"))
        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        servidor.fallaBorrar = true
        assertEquals(AppError.Network, intenta { finance.undoPaid(paid) })
        servidor.fallaBorrar = false
        val otro = FinanceModel(Household("h", "Casa"), servidor, today = { hoy }).apply { load() }
        val suyo = otro.markPaid(otro.planning.schedule.month(YearMonth.of(2026, 12)).all.single(), cuenta.id)!!
        finance.load()

        finance.undoPaid(paid)
        assertEquals(listOf(suyo.movementId), servidor.deEsteMes().map { it.id })
        assertEquals(suyo.movementId, cargos().single().transactionId)
        assertEquals(PaymentStatus.Paid, delMes().single().status)
    }

    /** «Deshacer» a medias y otro dispositivo enlaza otra vez el movimiento, sin saberlo este: pagarlo no lo borra ni apunta otro. */
    @Test
    fun deshacerAMediasNoBorraElMovimientoQueVuelveATenerCargo() = runBlocking {
        prepara(serie("Luz", "2026-12-30"))
        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        servidor.fallaBorrar = true
        assertEquals(AppError.Network, intenta { finance.undoPaid(paid) })
        servidor.fallaBorrar = false
        servidor.real.updateCharge(cargos().single(), ChargeStatus.Confirmed, paid.movementId)

        finance.markPaid(delMes().single(), cuenta.id)
        assertEquals(listOf(paid.movementId), servidor.deEsteMes().map { it.id })
        assertEquals(paid.movementId, cargos().single().transactionId)
        assertEquals(PaymentStatus.Paid, delMes().single().status)
    }

    /** El cambio de día llegó y se perdió la respuesta, y a veces también la lectura de después: queda un solo día por pagar. */
    @Test
    fun cambioDeDiaSinLeerNoDejaDosDiasPorPagar() = runBlocking {
        prepara()
        for ((estabaPagado, sinLeer) in listOf(false to false, false to true, true to false, true to true)) {
            val nombre = "pagado $estabaPagado, sin leer $sinLeer"
            fun suyos() = delMes().filter { it.series.id == nombre }.map { it.due to it.status }
            finance.planning.save(serie(nombre, "2026-12-18", "2026-12-18").copy(id = nombre))
            finance.load()
            assertEquals(nombre, 1, cargos().count { it.seriesId == nombre })
            val paid = if (estabaPagado) finance.markPaid(delMes().single { it.series.id == nombre }, cuenta.id)!! else null

            servidor.pierdeCambio = true
            servidor.fallanSeries = sinLeer
            val nueva = finance.planning.series.single { it.id == nombre }.copy(startsOn = "2026-12-28", endsOn = "2026-12-28")
            assertEquals(nombre, AppError.Network, intenta { finance.planning.save(nueva) })
            servidor.pierdeCambio = false
            assertEquals(nombre, listOf(if (sinLeer) LocalDate.of(2026, 12, 18) else LocalDate.of(2026, 12, 28)), suyos().map { it.first })
            if (sinLeer && paid != null) assertEquals(nombre, AppError.Network, intenta { finance.undoPaid(paid) })
            servidor.fallanSeries = false

            if (paid != null) finance.undoPaid(paid)
            finance.load()
            assertEquals(nombre, listOf(LocalDate.of(2026, 12, 28) to PaymentStatus.Scheduled), suyos())
            assertTrue(nombre, finance.planning.pending.isEmpty())
            assertTrue(nombre, servidor.deEsteMes().isEmpty())
        }
    }

    /** El servidor de ORC-447 mueve el cargo al guardar: se ve en el día nuevo sin volver a cargar, también si se pierde la respuesta. */
    @Test
    fun siElServidorMueveElCargoSeVeEnElDiaNuevo() = runBlocking {
        prepara()
        servidor.mueveElCargo = true
        for ((estabaPagado, pierde) in listOf(false to false, false to true, true to false, true to true)) {
            val nombre = "pagado $estabaPagado, pierde $pierde"
            finance.planning.save(serie(nombre, "2026-12-18", "2026-12-18").copy(id = nombre))
            finance.load()
            val paid = if (estabaPagado) finance.markPaid(delMes().single { it.series.id == nombre }, cuenta.id)!! else null

            servidor.pierdeCambio = pierde
            val nueva = finance.planning.series.single { it.id == nombre }.copy(startsOn = "2026-12-28", endsOn = "2026-12-28")
            assertEquals(nombre, if (pierde) AppError.Network else null, intenta { finance.planning.save(nueva) })
            servidor.pierdeCambio = false

            val pago = delMes().single { it.series.id == nombre }
            assertEquals(nombre, LocalDate.of(2026, 12, 28), pago.due)
            assertEquals(nombre, if (estabaPagado) PaymentStatus.Paid else PaymentStatus.Scheduled, pago.status)
            assertEquals(nombre, paid?.movementId, pago.charge?.transactionId)
            assertEquals(nombre, if (estabaPagado) 1 else 0, servidor.deEsteMes().count { it.description == nombre })
        }
    }

    /** Lo que se pagó cuando era mensual no paga el de una vez, tampoco al cambiarlo de día. */
    @Test
    fun unaSerieMensualQuePasaASerDeUnaVezNoSaleComoPagada() = runBlocking {
        prepara(serie("Clases", "2026-12-18"))
        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        for (dia in listOf("2026-12-28", "2026-12-30")) {
            finance.planning.save(finance.planning.series.single().copy(startsOn = dia, endsOn = dia))
            finance.load()
            assertEquals(
                listOf(LocalDate.of(2026, 12, 18) to PaymentStatus.Paid, LocalDate.parse(dia) to PaymentStatus.Scheduled),
                delMes().map { it.due to it.status },
            )
            assertEquals(paid.movementId, cargos().single { it.status == ChargeStatus.Confirmed }.transactionId)
        }
    }

    @Test
    fun unPagoDeUnaVezSoloSaleUnDiaYAlMoverloNoSeRepite() = runBlocking {
        prepara(serie("Matrícula", "2026-12-18", "2026-12-18"))
        val serie = finance.planning.series.single()
        assertTrue(serie.isOneOff)
        assertEquals(1, delMes().size)
        assertNull(serie.nextDue(hoy))

        finance.planning.save(serie.copy(startsOn = "2026-12-30", endsOn = "2026-12-30"))
        assertEquals(listOf(LocalDate.of(2026, 12, 30)), delMes().map { it.due })
        assertTrue(finance.planning.pending.isEmpty())
        assertEquals(listOf(ChargeStatus.Skipped), cargos().map { it.status })
    }

    @Test
    fun laTarjetaDistingueVaciaErrorYLista() = runBlocking {
        prepara()
        assertEquals(EstadoTarjeta.Vacia, datosPagos(finance))
        finance.planning.save(serie("Luz", "2026-12-23").copy(id = "s1"))
        val datos = (datosPagos(finance) as EstadoTarjeta.Lista).datos
        assertEquals(-6420L, datos.month.openTotal)
        assertEquals(-6420L, datos.week.openTotal)
        assertEquals("Luz", datos.next?.series?.name)
        assertEquals(0, datos.overdue)
    }

    /** Sin los cargos, lo ya pagado parecería vencido: es mejor decir que no llegan. */
    @Test
    fun sinLosCargosEsError() = runBlocking {
        servidor.fallanCargos = true
        prepara(serie("Luz", "2026-12-18"))
        assertEquals(EstadoTarjeta.Error, datosPagos(finance))
    }

    /** Sin haber leído los cargos no hay PDF; si ya habían llegado y falla una recarga, vale lo último leído. */
    @Test
    fun elPdfDePagosEsperaALosCargos() = runBlocking {
        val mes = YearMonth.of(2026, 12)
        fun estados() = (datosPdfPagos(finance, mes) as? EstadoTarjeta.Lista<MonthlyBills>)?.datos?.lines?.map { it.status }
        servidor.fallanCargos = true
        prepara(serie("Luz", "2026-12-18"))
        assertEquals(EstadoTarjeta.Error, datosPdfPagos(finance, mes))

        servidor.fallanCargos = false
        finance.load()
        assertEquals(listOf(PaymentStatus.Overdue), estados())
        finance.markPaid(delMes().single(), cuenta.id)
        servidor.fallanCargos = true
        finance.load()
        assertEquals(listOf(PaymentStatus.Paid), estados())
    }

    @Test
    fun lasSemanasVanDeLunesADomingo() {
        val diciembre = semanasDe(YearMonth.of(2026, 12))
        assertEquals(5, diciembre.size)
        assertNull(diciembre[0][0])
        assertEquals(LocalDate.of(2026, 12, 1), diciembre[0][1])
        assertTrue(diciembre.all { it.size == 7 })
        assertEquals("seis filas", 6, semanasDe(YearMonth.of(2026, 8)).size)
        assertEquals("21 a 27 dic", Fechas.semana(LocalDate.of(2026, 12, 21)))
        assertEquals("28 dic a 3 ene", Fechas.semana(LocalDate.of(2026, 12, 28)))
    }
}
