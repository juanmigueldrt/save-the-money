package com.savethemoney.android.ui

import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.ChargeRejection
import com.savethemoney.android.data.ChargeStatus
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.MovementOrigin
import com.savethemoney.android.data.MovementSearch
import com.savethemoney.android.data.PaymentStatus
import com.savethemoney.android.data.RecurrenceUnit
import com.savethemoney.android.data.RecurringCharge
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.RecurringSeries
import com.savethemoney.android.data.ScheduledPayment
import com.savethemoney.android.data.TransferDraft
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** ORC-490: devolver un pago a «por pagar», borrar su movimiento y deshacerlo, con el servidor en memoria. Datos inventados. */
class PorPagarTest {
    /** [corta]: esa petición no llega. [pierde]: llega, pero se pierde la respuesta. Una vez cada una. */
    private class Servidor(val real: InMemoryFinance = InMemoryFinance()) : FinanceService by real {
        var corta: String? = null
        var pierde: String? = null
        var sinCargos = false

        /** Movimientos de hace meses: solo llegan si se piden por su id. */
        val lejos = mutableSetOf<String>()

        /** Lo que hace otro móvil justo después de apuntarse un movimiento. */
        var alApuntar: (suspend () -> Unit)? = null

        private suspend fun <T> pasa(que: String, hace: suspend () -> T): T {
            if (corta == que) {
                corta = null
                throw AppError.Network
            }
            val dado = hace()
            if (pierde == que) {
                pierde = null
                throw AppError.Network
            }
            return dado
        }

        override suspend fun unpayCharge(chargeId: String, movementId: String?, seen: String?, origin: MovementOrigin?) =
            pasa("devolver") { real.unpayCharge(chargeId, movementId, seen, origin) }

        override suspend fun relinkCharge(chargeId: String, movementId: String?, origin: MovementOrigin?, amount: Long?) =
            pasa("unir") { real.relinkCharge(chargeId, movementId, origin, amount) }

        override suspend fun addRejections(rejections: List<ChargeRejection>) = pasa("rechazos") { real.addRejections(rejections) }
        override suspend fun deleteMovement(movementId: String) = pasa("borrar") { real.deleteMovement(movementId) }
        override suspend fun addMovement(draft: MovementDraft, householdId: String) = pasa("apuntar") {
            real.addMovement(draft, householdId).also { alApuntar.also { alApuntar = null }?.invoke() }
        }

        override suspend fun recurringCharges(householdId: String) = if (sinCargos) throw AppError.Network else real.recurringCharges(householdId)
        override suspend fun movements(householdId: String, accountId: String?, limit: Int) = real.movements(householdId, accountId, limit).filter { it.id !in lejos }
        override suspend fun movements(householdId: String, accountId: String?, search: MovementSearch?, after: Movement?, limit: Int) =
            real.movements(householdId, accountId, search, after, limit).filter { it.id !in lejos }
    }

    private enum class SuMovimiento { Sigue, Borrado, Cambiado, DeHaceMeses }

    private enum class SuPago { Activo, Archivado, OtroDia, OtroImporte, UnaVez }

    private val hoy = LocalDate.of(2026, 12, 21)
    private val diciembre = YearMonth.of(2026, 12)

    private inner class Casa(val servidor: Servidor = Servidor()) {
        var finance = movil()
        lateinit var cuenta: Account
        val deshacer get() = finance.deshacer

        fun movil() = FinanceModel(Household("h", "Casa"), servidor, today = { hoy })

        /** Otro móvil, o este después de cerrar la app. */
        suspend fun otro() = movil().apply { load() }

        suspend fun prepara(vararg series: RecurringSeries) = apply {
            cuenta = servidor.real.createAccount(AccountDraft("Corriente", openingMinor = 100_000), "h")
            series.forEach { servidor.real.createRecurring(it) }
            finance.load()
        }

        suspend fun movimientos() = servidor.real.movements("h", null, 100)
        suspend fun recibo(importe: Long = -6_420, dia: String = "2026-12-19", texto: String = "Recibo", id: String = "recibo") =
            servidor.real.addMovement(MovementDraft(cuenta.id, null, LocalDate.parse(dia), importe, texto, id = id), "h")

        fun pagos(f: FinanceModel = finance): List<ScheduledPayment> = f.planning.schedule.month(diciembre).all
        fun pagado(nombre: String = "Luz"): RecurringCharge = pagos().single { it.series.name == nombre && it.status == PaymentStatus.Paid }.charge!!
        suspend fun devuelve(cargo: RecurringCharge = pagado()) = finance.pasaAPorPagar(cargo, cargo.transactionId?.let(finance::movement))

        /** Todo lo que hay en el servidor, sin los ids ni las versiones, que cambian al apuntarlo otra vez. */
        suspend fun foto(): List<Any?> {
            val hay = movimientos()
            return servidor.real.recurringCharges("h").sortedBy { it.dueOn }.map { c ->
                listOf(c.seriesId, c.dueOn, c.status, c.amountMinor, c.movementOrigin, hay.firstOrNull { it.id == c.transactionId }?.description)
            } + hay.map { it.toDraft().copy(id = "") }.sortedBy { it.toString() } + servidor.real.balances("h")
        }
    }

    private fun serie(nombre: String = "Luz", dia: String = "2026-12-18", tipo: RecurringKind = RecurringKind.Essential) =
        RecurringSeries(nombre, "h", nombre, tipo, 6_420, startsOn = dia, pendingFrom = "2026-12-01")

    /** Un pago pagado con ese origen; con nulo, como los de antes de guardarlo. */
    private suspend fun Casa.paga(origen: MovementOrigin?) {
        if (origen == MovementOrigin.Created) {
            finance.markPaid(pagos().single(), cuenta.id)
        } else {
            val recibo = recibo()
            finance.load()
            if (origen == null) servidor.real.relinkCharge(pagado().id, recibo.id, null, null)
        }
        deshacer.olvida()
        finance.load()
        assertEquals(origen, pagado().movementOrigin)
    }

    /** Todas las combinaciones: ni aparece ni desaparece un pago, el saldo solo cambia si se borra lo que apuntó la app, y «Deshacer» lo deja igual. */
    @Test
    fun devolverYDeshacerDejaTodoComoEstaba() = runBlocking {
        for (origen in listOf(MovementOrigin.Created, MovementOrigin.Matched, null)) for (movimiento in SuMovimiento.entries) for (pago in SuPago.entries) {
            val caso = "$origen, $movimiento, $pago"
            val casa = Casa().prepara(serie().let { if (pago == SuPago.UnaVez) it.copy(endsOn = it.startsOn) else it })
            with(casa) {
                paga(origen)
                val suya = finance.planning.series.single()
                when (pago) {
                    SuPago.Archivado -> servidor.real.updateRecurring(suya.copy(archivedAt = "2026-12-20T10:00:00Z"))
                    SuPago.OtroDia -> servidor.real.updateRecurring(suya.copy(startsOn = "2026-12-28"))
                    SuPago.OtroImporte -> servidor.real.updateRecurring(suya.copy(amountMinor = 7_000))
                    else -> Unit
                }
                val suMovimiento = pagado().transactionId!!
                if (movimiento == SuMovimiento.DeHaceMeses) {
                    servidor.lejos += suMovimiento
                    finance = otro()
                    assertNull(caso, finance.movement(suMovimiento))
                    finance.traeDePagos(listOf(suMovimiento))
                } else {
                    finance.load()
                }
                val cargo = pagado()
                val visto = finance.movement(suMovimiento)!!
                assertEquals(caso, 1, pagos().size)
                when (movimiento) {
                    SuMovimiento.Borrado -> servidor.real.deleteMovement(suMovimiento)
                    SuMovimiento.Cambiado -> servidor.real.updateMovement(visto.copy(description = "Otro nombre"))
                    else -> Unit
                }
                val antes = foto()
                assertFalse("$caso: se puede deshacer, y la pregunta no dice lo contrario", finance.planning.isCovered(cargo))
                val hecho = finance.pasaAPorPagar(cargo, visto)

                if (movimiento == SuMovimiento.Cambiado) {
                    assertFalse(caso, hecho)
                    assertEquals(caso, AppError.MovementChanged.message, deshacer.motivo)
                    assertEquals("$caso: no toca nada", antes, foto())
                    continue
                }
                assertTrue(caso, hecho)
                for (f in listOf(finance, otro())) {
                    assertEquals("$caso: sigue habiendo un pago", 1, pagos(f).size)
                    assertTrue("$caso: por pagar", pagos(f).single().isOpen)
                    assertEquals(caso, if (pago == SuPago.OtroDia) 28 else 18, pagos(f).single().due.dayOfMonth)
                }
                val quedan = if (origen == MovementOrigin.Created || movimiento == SuMovimiento.Borrado) 0 else 1
                assertEquals(caso, quedan, movimientos().size)
                assertEquals(caso, 100_000L - 6_420 * quedan, finance.balance(cuenta))

                if (movimiento == SuMovimiento.Borrado) continue
                servidor.lejos.clear()
                assertTrue("$caso: se deshace", deshacer.deshace())
                assertEquals("$caso: como estaba", antes, foto())
                assertEquals(caso, PaymentStatus.Paid, pagos().single().status)
                assertFalse(caso, deshacer.hayAviso)
            }
        }
    }

    @Test
    fun loSeparadoNoSeVuelveAUnirPeroOtroMovimientoSiLoPaga() = runBlocking {
        with(Casa().prepara(serie())) {
            paga(MovementOrigin.Matched)
            assertTrue(devuelve())
            deshacer.olvida()
            finance.load()
            finance.reloadAll(conCargos = true)
            assertEquals(PaymentStatus.Overdue, pagos().single().status)
            assertEquals("ni al abrir la app", PaymentStatus.Overdue, pagos(otro()).single().status)
            assertNull("no se enseña", finance.error)

            recibo(texto = "Recibo de verdad", id = "bueno")
            finance.load()
            assertEquals("bueno", pagado().transactionId)
        }
    }

    /** Un movimiento entre dos vencimientos de un pago semanal: si no es de uno, sigue pudiendo pagar el otro. */
    @Test
    fun unoSemanalSiguePagandoElOtroVencimiento() = runBlocking {
        with(Casa().prepara(serie(dia = "2026-12-14").copy(unit = RecurrenceUnit.Week))) {
            recibo(dia = "2026-12-17")
            finance.load()
            assertEquals("2026-12-14", pagado().dueOn)
            assertTrue(devuelve())
            assertTrue("con el aviso puesto no se empareja con nadie", pagos().filter { it.due.dayOfMonth <= 21 }.all { it.isOpen })
            deshacer.olvida()
            finance.load()
            assertEquals("2026-12-21", pagado().dueOn)
        }
    }

    /** «Pagado, sin movimiento»: al borrar una cuenta sus pagos siguen pagados, y se pueden devolver. */
    @Test
    fun pagadoSinMovimiento() = runBlocking {
        with(Casa().prepara(serie())) {
            paga(MovementOrigin.Matched)
            finance.deleteAccount(cuenta)
            assertNull(pagado().transactionId)
            val antes = foto()
            assertTrue(devuelve())
            assertTrue(pagos().single().isOpen)
            servidor.pierde = "unir"
            assertFalse(deshacer.deshace())
            assertTrue(deshacer.deshace())
            assertEquals(antes, foto())
        }
    }

    @Test
    fun sinConexionSigueComoPagadoYSeReintenta() = runBlocking {
        with(Casa().prepara(serie())) {
            paga(MovementOrigin.Created)
            val antes = foto()
            servidor.corta = "devolver"
            assertFalse(devuelve())
            assertEquals("Luz sigue como pagado. Revisa la conexión.", aviso())
            assertTrue(deshacer.pendiente)
            assertEquals(antes, foto())

            servidor.corta = "devolver"
            deshacer.deshace()
            assertTrue("sigue ofreciendo repetirlo", deshacer.pendiente)
            deshacer.deshace()
            assertFalse(deshacer.pendiente)
            assertEquals("Luz vuelve a «Por\u00A0pagar»", aviso())
            assertTrue(movimientos().isEmpty())
            assertTrue(deshacer.deshace())
            assertEquals(antes, foto())
        }
    }

    /** La respuesta se pierde y no se puede leer qué hay: repetirlo da por hecho lo que ya lo está. */
    @Test
    fun siSePierdeLaRespuestaSeRepiteSinHacerNadaMas() = runBlocking {
        for (leyendo in listOf(true, false)) for (origen in MovementOrigin.entries) {
            val caso = "$origen, leyendo $leyendo"
            with(Casa().prepara(serie())) {
                paga(origen)
                val antes = foto()
                servidor.pierde = "devolver"
                servidor.sinCargos = !leyendo
                assertEquals(caso, leyendo, devuelve())
                servidor.sinCargos = false
                if (!leyendo) deshacer.deshace()
                assertFalse(caso, deshacer.pendiente)
                assertTrue(caso, pagos().single().isOpen)
                assertTrue(caso, deshacer.deshace())
                assertEquals(caso, antes, foto())
            }
        }
    }

    /** Cortado en cada paso de «Deshacer», o con la respuesta perdida: «Reintentar» sigue por donde iba y no apunta nada dos veces. */
    @Test
    fun deshacerSeRepiteDesdeCualquierPaso() = runBlocking {
        for (borrando in listOf(true, false)) for (paso in listOf("apuntar", "rechazos", "unir")) for (seCorta in listOf(true, false)) {
            if (!borrando && paso == "rechazos") continue
            val caso = "borrando $borrando, $paso, se corta $seCorta"
            with(Casa().prepara(serie())) {
                paga(MovementOrigin.Created)
                val antes = foto()
                if (borrando) finance.delete(finance.recent.single()) else devuelve()
                assertTrue(caso, movimientos().isEmpty())
                if (seCorta) servidor.corta = paso else servidor.pierde = paso
                assertFalse(caso, deshacer.deshace())
                assertEquals(caso, Deshacer.Fallo.SinConexion, deshacer.fallo)
                assertTrue(caso, deshacer.deshace())
                assertEquals(caso, antes, foto())
            }
        }
    }

    @Test
    fun alBorrarSuMovimientoVuelveAPorPagarYDeshacerLosUne() = runBlocking {
        for (pierde in listOf(null, "borrar")) {
            with(Casa().prepara(serie())) {
                paga(MovementOrigin.Matched)
                val antes = foto()
                servidor.pierde = pierde
                finance.delete(finance.recent.single())
                assertEquals("Movimiento borrado. Luz vuelve a «Por\u00A0pagar».", aviso())
                assertTrue(pagos().single().isOpen)
                assertTrue(deshacer.deshace())
                assertEquals(antes, foto())
            }
        }
    }

    /** La respuesta del borrado se pierde y tampoco se puede mirar si llegó: al repetirlo no se olvida de qué pago era. */
    @Test
    fun repetirElBorradoSabeQueSuPagoVuelve() = runBlocking {
        with(Casa().prepara(serie())) {
            paga(MovementOrigin.Matched)
            val recibo = finance.recent.single()
            finance.antesDeBorrar[recibo.id] = AntesDeBorrar(listOf(pagado()), emptyList())
            servidor.real.deleteMovement(recibo.id)
            finance.delete(recibo)
            assertEquals("Movimiento borrado. Luz vuelve a «Por\u00A0pagar».", aviso())
            assertTrue(deshacer.deshace())
            assertEquals(PaymentStatus.Paid, pagos().single().status)
        }
    }

    /** Un movimiento separado de un pago se borra y vuelve con otro id: sigue sin ser de ese pago. */
    @Test
    fun alDeshacerElBorradoSigueSeparado() = runBlocking {
        with(Casa().prepara(serie())) {
            paga(MovementOrigin.Matched)
            devuelve()
            finance.delete(finance.recent.single())
            assertEquals("Movimiento borrado", aviso())
            assertTrue(deshacer.deshace())
            deshacer.olvida()
            finance.load()
            assertEquals(1, movimientos().size)
            assertEquals(PaymentStatus.Overdue, pagos().single().status)
        }
    }

    /** Mientras se ve el aviso, el pago devuelto no se une con otro movimiento: «Deshacer» chocaría. */
    @Test
    fun conElAvisoPuestoNoSeEmpareja() = runBlocking {
        with(Casa().prepara(serie())) {
            paga(MovementOrigin.Matched)
            val antes = pagado().transactionId
            recibo(texto = "Otro recibo", id = "otro")
            assertTrue(devuelve())
            finance.load()
            assertTrue(pagos().single().isOpen)
            assertTrue(deshacer.deshace())
            assertEquals(antes, pagado().transactionId)
        }
    }

    @Test
    fun siOtroMovilLoPagaDeshacerNoLoCobraDosVeces() = runBlocking {
        with(Casa().prepara(serie())) {
            paga(MovementOrigin.Created)
            assertTrue(devuelve())
            val otro = otro()
            val suyo = otro.markPaid(pagos(otro).single(), cuenta.id)!!
            assertFalse(deshacer.deshace())
            assertEquals(Deshacer.Fallo.HaCambiado, deshacer.fallo)
            assertEquals(listOf(suyo.movementId), movimientos().map { it.id })
            assertEquals(suyo.movementId, pagado().transactionId)
        }
    }

    /** Otro móvil lo empareja entre que se apunta otra vez y se une: queda con el origen que tenía. */
    @Test
    fun siOtroMovilLoEmparejaAntesDeUnirloQuedaComoEstaba() = runBlocking {
        with(Casa().prepara(serie())) {
            paga(MovementOrigin.Created)
            val antes = foto()
            assertTrue(devuelve())
            servidor.alApuntar = {
                otro()
                assertEquals(MovementOrigin.Matched, servidor.real.recurringCharges("h").single().movementOrigin)
            }
            assertTrue(deshacer.deshace())
            assertEquals(antes, foto())
        }
    }

    @Test
    fun conLaHojaAbiertaSiCambiaEnOtroMovilNoSeTocaNada() = runBlocking {
        for (cambio in listOf("lo paga con otro", "lo cambia")) {
            with(Casa().prepara(serie())) {
                paga(MovementOrigin.Matched)
                val cargo = pagado()
                val visto = finance.movement(cargo.transactionId!!)!!
                if (cambio == "lo cambia") {
                    servidor.real.updateMovement(visto.copy(amountMinor = -6_500))
                } else {
                    recibo(texto = "Otro recibo", id = "otro")
                    val suelto = servidor.real.unpayCharge(cargo.id, visto.id, visto.updatedAt, cargo.movementOrigin).single()
                    servidor.real.updateCharge(suelto, ChargeStatus.Confirmed, "otro")
                }
                val antes = foto()
                assertFalse(cambio, finance.pasaAPorPagar(cargo, visto))
                assertEquals(cambio, Deshacer.Fallo.NoSePuede, deshacer.fallo)
                assertEquals(cambio, AppError.MovementChanged.message, deshacer.motivo)
                assertEquals(cambio, antes, foto())
                assertEquals("se ha vuelto a leer", servidor.real.recurringCharges("h"), finance.planning.charges)
            }
        }
    }

    /** Si se borra el movimiento depende del origen: con otro que el que decía la pregunta, no se toca nada. */
    @Test
    fun siHaCambiadoElOrigenNoSeTocaNada() = runBlocking {
        for ((visto, ahora) in listOf(MovementOrigin.Matched to MovementOrigin.Created, MovementOrigin.Created to MovementOrigin.Matched, null to MovementOrigin.Created)) {
            with(Casa().prepara(serie())) {
                paga(visto)
                val cargo = pagado()
                servidor.real.relinkCharge(cargo.id, cargo.transactionId, ahora, null)
                val antes = foto()
                assertFalse("$visto, $ahora", devuelve(cargo))
                assertEquals("$visto, $ahora", AppError.MovementChanged.message, deshacer.motivo)
                assertEquals("$visto, $ahora", antes, foto())
                assertEquals("se ha vuelto a leer", ahora, pagado().movementOrigin)
            }
        }
    }

    /** Pagado el 18 y pasado después al 20, donde queda un cargo saltado. [hace] recibe cómo se pide devolverlo y ese cargo nuevo. */
    private fun pasadoAl20(origen: MovementOrigin, hace: suspend Casa.(pide: suspend (String?) -> List<RecurringCharge>, del20: RecurringCharge) -> Unit) = runBlocking {
        with(Casa().prepara(serie())) {
            paga(origen)
            val cargo = pagado()
            val visto = finance.movement(cargo.transactionId!!)!!
            servidor.real.updateRecurring(finance.planning.series.single().copy(startsOn = "2026-12-20"))
            val del20 = servidor.real.recurringCharges("h").single { it.dueOn == "2026-12-20" }
            assertEquals(ChargeStatus.Skipped, del20.status)
            hace({ servidor.real.unpayCharge(it ?: cargo.id, visto.id, visto.updatedAt, origen) }, del20)
        }
    }

    private val losDos = listOf("2026-12-18" to ChargeStatus.Skipped, "2026-12-20" to ChargeStatus.Pending)

    /** Como el servidor: también el cargo del día nuevo, aunque ya estuviera por pagar. */
    @Test
    fun alCambiarDeDiaVuelveTambienElCargoNuevoQueYaEstabaPorPagar() {
        for (origen in MovementOrigin.entries) pasadoAl20(origen) { pide, del20 ->
            servidor.real.updateCharge(del20, ChargeStatus.Pending, null)
            assertEquals("$origen", losDos, pide(null).map { it.dueOn to it.status })
        }
    }

    @Test
    fun alRepetirloVuelvenLosDosCargosComoLaPrimeraVez() {
        for (origen in MovementOrigin.entries) pasadoAl20(origen) { pide, _ ->
            val primera = pide(null)
            assertEquals("$origen", losDos, primera.map { it.dueOn to it.status })
            assertEquals("$origen", primera, pide(null))
        }
    }

    /** Separado del cargo del 18: pedirlo para el del 20 no es repetir lo mismo. */
    @Test
    fun soloEsUnaRepeticionConUnRechazoDeEseDia() = pasadoAl20(MovementOrigin.Matched) { pide, del20 ->
        pide(null)
        val fallo = try {
            pide(del20.id)
            null
        } catch (e: AppError) {
            e
        }
        assertEquals(AppError.MovementChanged, fallo)
    }

    /** Cambió de día después de pagarse y su mes ya lo cubre otro pagado: no hay nada por pagar, y el aviso lo dice. Sin «Deshacer». */
    @Test
    fun siYaLoCubreOtroElAvisoLoDice() = runBlocking {
        for ((tipo, texto) in listOf(
            RecurringKind.Essential to "Luz ya tiene otro pago el 20 de diciembre.",
            RecurringKind.Income to "Luz ya tiene otro cobro el 20 de diciembre.",
        )) {
            with(Casa().prepara(serie(tipo = tipo))) {
                finance.markPaid(pagos().single(), cuenta.id)
                deshacer.olvida()
                val cargo = pagado()
                servidor.real.updateRecurring(finance.planning.series.single().copy(startsOn = "2026-12-20"))
                val signo = if (tipo == RecurringKind.Income) 1 else -1
                recibo(signo * 6_420L, dia = "2026-12-20", id = "otro")
                val nuevo = servidor.real.recurringCharges("h").firstOrNull { it.dueOn == "2026-12-20" }
                    ?: servidor.real.createCharges(listOf(RecurringCharge(householdId = "h", seriesId = cargo.seriesId, dueOn = "2026-12-20", amountMinor = signo * 6_420L))).single()
                servidor.real.updateCharge(nuevo, ChargeStatus.Confirmed, "otro")
                finance.load()
                val suyo = finance.planning.charges.single { it.id == cargo.id }
                assertTrue("la pregunta dice que no se puede deshacer", finance.planning.isCovered(suyo))
                assertTrue(devuelve(suyo))
                assertEquals(texto, aviso())
                assertEquals(listOf(20), pagos().map { it.due.dayOfMonth })
                // Deshacerlo daría dos pagados en el mismo periodo, y el servidor no lo acepta: no se ofrece.
                assertFalse(deshacer.sePuede)
                assertEquals("no se cobra dos veces", listOf("otro"), movimientos().map { it.id })
            }
        }
    }

    private fun Casa.aviso() = deshacer.texto?.let { DeStringsXml.texto(it, *listOfNotNull(deshacer.dato, deshacer.otro).toTypedArray()) }

    @Test
    fun losAvisosEnGastosYEnIngresos() = runBlocking {
        val vuelve = mapOf(RecurringKind.Essential to "vuelve a «Por\u00A0pagar»", RecurringKind.Income to "vuelve a estar por cobrar")
        for ((tipo, texto) in vuelve) {
            with(Casa().prepara(serie("Nómina", tipo = tipo))) {
                finance.markPaid(pagos().single(), cuenta.id)
                servidor.corta = "devolver"
                devuelve(pagado("Nómina"))
                assertEquals(if (tipo == RecurringKind.Income) "Nómina sigue como cobrado. Revisa la conexión." else "Nómina sigue como pagado. Revisa la conexión.", aviso())
                deshacer.deshace()
                assertEquals("Nómina $texto", aviso())
                assertTrue(deshacer.deshace())
                finance.delete(finance.recent.single())
                assertEquals("Movimiento borrado. Nómina $texto.", aviso())
            }
        }
    }

    @Test
    fun laPreguntaAlBorrarVariosOUnaTransferencia() = runBlocking {
        with(Casa().prepara(serie("Luz"), serie("Agua"), serie("Nómina", tipo = RecurringKind.Income))) {
            pagos().forEach { finance.markPaid(it, cuenta.id) }
            fun vuelven(vararg nombres: String) = finance.queVuelven(finance.recent.filter { it.description in nombres }, DeStringsXml)
            assertNull(vuelven())
            assertEquals("Luz vuelve a «Por\u00A0pagar».", vuelven("Luz"))
            assertEquals("2 pagos vuelven a «Por\u00A0pagar».", vuelven("Luz", "Agua"))
            assertEquals("Luz vuelve a «Por\u00A0pagar». Nómina vuelve a estar por cobrar.", vuelven("Luz", "Nómina"))

            finance.delete(finance.recent)
            assertTrue(pagos().all { it.isOpen })
        }
        with(Casa().prepara(serie("Ahorro"))) {
            val hucha = servidor.real.createAccount(AccountDraft("Hucha"), "h")
            val patas = servidor.real.addTransfer(TransferDraft("t1", cuenta.id, hucha.id, null, LocalDate.of(2026, 12, 18), 6_420, "Ahorro", "Ahorro"), "h")
            finance.load()
            if (pagos().single().isOpen) servidor.real.updateCharge(finance.planning.charges.single(), ChargeStatus.Confirmed, patas.single { it.isExpense }.id)
            finance.load()
            // Desde la pata que no lo paga también se dice.
            val entrada = finance.recent.single { !it.isExpense }
            assertEquals("Ahorro vuelve a «Por\u00A0pagar».", finance.queVuelven(listOf(entrada), DeStringsXml))
            finance.delete(entrada)
            assertTrue(pagos().single().isOpen)
        }
    }
}
