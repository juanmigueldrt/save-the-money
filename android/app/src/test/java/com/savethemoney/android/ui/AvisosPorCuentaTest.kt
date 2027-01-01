package com.savethemoney.android.ui

import com.savethemoney.android.data.AiRequest
import com.savethemoney.android.data.AlmacenEnMemoria
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.Backend
import com.savethemoney.android.data.BudgetAlert
import com.savethemoney.android.data.ClaveIa
import com.savethemoney.android.data.HabitSettings
import com.savethemoney.android.data.InMemoryBackend
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.Notifier
import com.savethemoney.android.data.PlannedReminder
import com.savethemoney.android.data.RespuestaHttp
import com.savethemoney.android.data.SignUpForm
import com.savethemoney.android.data.TransporteIa
import com.savethemoney.android.data.Username
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import javax.crypto.KeyGenerator

/**
 * ORC-555: si el servidor rechaza la sesión, los avisos y sus preferencias se apagan y no los hereda otra cuenta; si vuelve
 * la misma, los recupera. Cuentas, importes y conceptos inventados.
 */
class AvisosPorCuentaTest {
    /** La app muere justo aquí. Error y no Exception: nada de la app lo recoge. */
    private class Muerte : Error()

    /**
     * Como [LocalNotifier], en memoria: lo guardado (preferencias y pendientes), las alarmas programadas y la bandeja.
     * Las alarmas y la bandeja siguen aunque la app muera; al reiniciar el móvil se pierden las alarmas.
     */
    private class MovilDePrueba : Notifier, AvisosDelMovil {
        val prefs = mutableMapOf<String, Any>()
        val pendientes = mutableListOf<PlannedReminder>()
        val alarmas = mutableSetOf<String>()
        val bandeja = mutableSetOf<String>()
        var muereEn: String? = null

        private fun quizaMuere(paso: String) {
            if (muereEn == paso) {
                muereEn = null
                throw Muerte()
            }
        }

        override var dueno: String? = null
        override var dormidos = false
        override var borrando = false
        override val hayDatos get() = prefs.isNotEmpty() || pendientes.isNotEmpty()

        override var enabled: Boolean
            get() = prefs["activos"] as? Boolean ?: true
            set(value) {
                prefs["activos"] = value
            }
        override var budgetAlertsEnabled: Boolean
            get() = prefs["limites"] as? Boolean ?: true
            set(value) {
                prefs["limites"] = value
            }
        override var habits: HabitSettings
            get() = prefs["habitos"] as? HabitSettings ?: HabitSettings()
            set(value) {
                prefs["habitos"] = value
            }

        @Suppress("UNCHECKED_CAST")
        val enviados: Set<String> get() = prefs["enviados"] as? Set<String> ?: emptySet()

        override fun replaceReminders(reminders: List<PlannedReminder>, prefix: String) {
            val viejos = pendientes.filter { it.id.startsWith(prefix) }
            pendientes -= viejos.toSet()
            alarmas -= viejos.map { it.id }.toSet()
            pendientes += reminders
            programa()
        }

        override fun hideAmounts() = Unit

        override fun budgetAlerts(alerts: List<BudgetAlert>) {
            if (!budgetAlertsEnabled || dormidos || borrando) return
            val nuevos = alerts.filter { it.id !in enviados }
            bandeja += nuevos.map { it.id }
            prefs["enviados"] = enviados + nuevos.map { it.id }
        }

        override fun programa() {
            if (dormidos || borrando) return
            alarmas += pendientes.map { it.id }
        }

        override fun apaga() {
            quizaMuere("apaga")
            alarmas.clear()
            bandeja.clear()
        }

        override fun olvida() {
            quizaMuere("olvida")
            prefs.clear()
            pendientes.clear()
            dueno = null
            dormidos = false
            borrando = false
        }

        // Como LocalNotifier.showReminder: solo lo que sigue pendiente.
        override fun muestra(id: String, titulo: String, texto: String) {
            if (pendientes.any { it.id == id }) bandeja += id
        }

        fun reinicia() = alarmas.clear()
    }

    /**
     * Como SupabaseBackend. Al rechazar el refresco ([rechaza]), supabase-kt borra la sesión guardada: currentUserId() da
     * nulo y avisa por sessionEnded. Sin red ([sinRed]), usuarioConSesion() lanza Network sin perder la sesión. Con
     * [rechazaConsultas], el servidor rechaza las consultas (PGRST301) con la sesión aún guardada.
     */
    private class Servidor(val memory: InMemoryBackend) : Backend by memory {
        var rechazaConsultas = false
        var sinRed = false
        val perdida = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        override val sessionEnded get() = perdida

        suspend fun rechaza() {
            memory.signOut()
            perdida.tryEmit(Unit)
        }

        override suspend fun currentUserId() = if (sinRed) throw AppError.Network else memory.currentUserId()
        override suspend fun myProfile() = if (rechazaConsultas) throw AppError.NotSignedIn else memory.myProfile()

        /** La app muere en cuanto el servidor borra la cuenta, antes de borrar nada en el dispositivo. */
        var muereTrasBorrar = false

        /** Sin red al borrar la cuenta: no llega al servidor. */
        var borrarSinRed = false

        override suspend fun deleteAccount(currentPassword: String) {
            if (borrarSinRed) throw AppError.Network
            memory.deleteAccount(currentPassword)
            if (muereTrasBorrar) throw Muerte()
        }
    }

    private val clave = "secreto123"
    private fun usuario(nombre: String) = Username.parse(nombre).getOrThrow()

    /** Aviso de una tarjeta: su modelo no se carga al entrar, así que solo lo cambia la limpieza. */
    private val deTarjeta = PlannedReminder("stm.card.cuenta-1.2027-03-05", "2099-03-04", 9, "Mañana: cargo de Tarjeta de prueba", "Son 123,45 €")
    private val dePrestamo = PlannedReminder("stm.loan.prestamo-1.2027-03-10", "2099-03-09", 9, "Mañana: cuota del Préstamo de prueba", "Son 250,00 €")
    private val deInversion = PlannedReminder("stm.investment.plan-1.2027-03-15", "2099-03-14", 9, "Mañana: aportación a Fondo de prueba", "Son 50,00 €")

    /** Los que solo vuelven a programar sus modelos al cargarse: un rechazo no puede vaciarlos. */
    private val sinCargar get() = listOf(deTarjeta, dePrestamo, deInversion)

    private class Mundo(val servidor: Servidor, val movil: MovilDePrueba) {
        var exportadosBorrados = 0

        /** Abrir la app (otra vez): proceso nuevo, mismo disco. */
        fun abre(ia: IaModel = IaModel.enMemoria()): Session {
            AvisosPorCuenta(movil).terminaLoPendiente()
            return Session(
                servidor, InMemoryFinance(servidor.memory), isDemo = true, notifier = movil,
                avisosDeCuenta = AvisosPorCuenta(movil), borrarExportados = { exportadosBorrados++ }, ia = ia,
            )
        }
    }

    /** Ana entra, deja un aviso de tarjeta programado, uno de límite en la bandeja y el recordatorio diario. Bea existe. */
    private suspend fun anaConAvisos(movil: MovilDePrueba = MovilDePrueba()): Mundo {
        val memory = InMemoryBackend()
        memory.signUp(usuario("bea"), clave, null)
        memory.createHousehold("Casa de Bea")
        memory.signOut()
        memory.signUp(usuario("ana"), clave, null)
        memory.createHousehold("Casa de Ana")
        val mundo = Mundo(Servidor(memory), movil)
        val session = mundo.abre()
        session.start()
        assertTrue(session.state is Session.State.Ready)
        movil.habits = HabitSettings(HabitSettings.LogReminder.Daily, 20, weeklySummary = false)
        movil.replaceReminders(HabitSettings(HabitSettings.LogReminder.Daily, 20, false).plan(LocalDate.now()), "stm.habit.")
        movil.conTarjetaPrestamoEInversion()
        movil.budgetAlerts(listOf(BudgetAlert("stm.budget.comida.80", "Comida al 80 %", "Llevas 160 € de 200 €")))
        assertTrue(deTarjeta.id in movil.alarmas)
        assertEquals(setOf("stm.budget.comida.80"), movil.bandeja)
        return mundo
    }

    /** Lo que programarían esos modelos con datos. Al cargarse con los de prueba (sin tarjetas) lo cambian: va después. */
    private fun MovilDePrueba.conTarjetaPrestamoEInversion() {
        replaceReminders(listOf(deTarjeta), "stm.card.")
        replaceReminders(listOf(dePrestamo), "stm.loan.")
        replaceReminders(listOf(deInversion), "stm.investment.")
    }

    private fun MovilDePrueba.apagado() {
        assertEquals("nada programado", emptySet<String>(), alarmas)
        assertEquals("nada en la bandeja", emptySet<String>(), bandeja)
    }

    /** Y tampoco vuelven al reiniciar, al cambiar la hora ni si suena una alarma que quedó. */
    private fun MovilDePrueba.noVuelve() {
        reinicia()
        AvisosPorCuenta(this).alReiniciar()
        AvisosPorCuenta(this).alReiniciar()
        AvisosPorCuenta(this).suena(deTarjeta.id, deTarjeta.title, deTarjeta.body)
        apagado()
    }

    // 1. Al rechazarse la sesión, por cualquier camino, se apagan los avisos y no vuelven mientras nadie entra.

    @Test
    fun rechazadaAlArrancarApagaLosAvisosYNoVuelvenAlReiniciar() = runBlocking {
        val mundo = anaConAvisos()
        mundo.servidor.rechaza()
        val session = mundo.abre()
        session.start()

        assertEquals(Session.State.SignedOut, session.state)
        mundo.movil.apagado()
        assertTrue("se guardan apagados, no se borran", mundo.movil.dormidos && mundo.movil.hayDatos)
        mundo.movil.noVuelve()
        assertEquals(1, mundo.exportadosBorrados)
    }

    /** El servidor rechaza una consulta (PGRST301) con la sesión aún guardada: lo mismo. */
    @Test
    fun rechazadaEnUnaConsultaAlArrancarTambienLosApaga() = runBlocking {
        val mundo = anaConAvisos()
        mundo.servidor.rechazaConsultas = true
        val session = mundo.abre()
        session.start()

        assertEquals(Session.State.SignedOut, session.state)
        mundo.movil.apagado()
        assertTrue(mundo.movil.dormidos && mundo.movil.hayDatos)
        mundo.movil.noVuelve()
        assertEquals(1, mundo.exportadosBorrados)
    }

    @Test
    fun rechazadaEnReintentarApagaLosAvisos() = runBlocking {
        val mundo = anaConAvisos()
        mundo.servidor.sinRed = true
        val session = mundo.abre()
        session.start()
        assertTrue(session.state is Session.State.Offline)

        mundo.servidor.sinRed = false
        mundo.servidor.rechaza()
        session.start()

        assertEquals(Session.State.SignedOut, session.state)
        mundo.movil.apagado()
        assertTrue(mundo.movil.dormidos && mundo.movil.hayDatos)
        mundo.movil.noVuelve()
        assertEquals(1, mundo.exportadosBorrados)
    }

    /** Por watchSession se apagan y se guardan, como por los otros caminos: si vuelve Ana, los recupera. */
    @Test(timeout = 30_000)
    fun rechazadaConLaAppAbiertaLosGuardaApagadosParaLaMisma() = runBlocking {
        val mundo = anaConAvisos()
        val ana = mundo.servidor.memory.currentUserId()
        val session = mundo.abre()
        session.start()
        mundo.movil.conTarjetaPrestamoEInversion()
        val vigilancia = launch { session.watchSession() }
        yield()
        mundo.servidor.rechaza()
        yield()
        vigilancia.cancel()

        assertEquals(Session.State.SignedOut, session.state)
        mundo.movil.apagado()
        assertTrue("se guardan apagados, no se borran", mundo.movil.dormidos && mundo.movil.hayDatos)
        assertTrue("tarjetas, préstamos e inversiones siguen guardados", mundo.movil.pendientes.containsAll(sinCargar))
        mundo.movil.noVuelve()
        assertEquals(1, mundo.exportadosBorrados)

        session.signIn("ana", clave)
        assertEquals(ana, mundo.movil.dueno)
        assertEquals(HabitSettings(HabitSettings.LogReminder.Daily, 20, weeklySummary = false), mundo.movil.habits)
        assertTrue(mundo.movil.alarmas.any { it.startsWith("stm.habit.log.") })
        assertEquals(setOf("stm.budget.comida.80"), mundo.movil.enviados)
    }

    /**
     * Con la unión del PR 235 (ORC-550): un rechazo con la sesión borrada por Supabase, al arrancar o en «Reintentar» y con
     * la app abierta, no borra la clave de Anthropic ni el permiso, ni vacía los avisos. Falla si la unión deja
     * `notifier.replaceReminders(emptyList())` o `ia.borra()` en la rama del rechazo, o si el rechazo se toma por salir.
     */
    @Test(timeout = 30_000)
    fun rechazoConLaSesionBorradaConservaLaClaveYLosAvisosDeLaMisma() = runBlocking {
        val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val json = "{\"entendida\":true,\"filas\":[{\"fila\":2,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"},{\"fila\":3,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"}]}"
        val responde = RespuestaHttp(200, "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":${AiRequest.jsonString(json)}}]}")
        for (conLaAppAbierta in listOf(true, false)) {
            val caso = if (conLaAppAbierta) "con la app abierta" else "al arrancar o en «Reintentar»"
            val mundo = anaConAvisos()
            val almacen = AlmacenEnMemoria()
            val ia = IaModel(ClaveIa(almacen) { aes }, TransporteIa { _, _ -> responde }) { LocalDate.of(2026, 12, 17) }
            val session = mundo.abre(ia)
            session.start()
            mundo.movil.conTarjetaPrestamoEInversion()
            ia.comprueba("sk-ant-api03-clave-inventada-de-prueba-k7Qm")
            ia.cambiaPermiso(true)
            assertTrue("$caso: Ana tiene su clave", ia.guardada)

            if (conLaAppAbierta) {
                val vigilancia = launch { session.watchSession() }
                yield()
                mundo.servidor.rechaza()
                yield()
                vigilancia.cancel()
            } else {
                mundo.servidor.rechaza()
                session.start()
            }

            assertEquals(caso, Session.State.SignedOut, session.state)
            assertFalse("$caso: sin sesión nadie ve la clave", ia.guardada)
            assertTrue("$caso: la clave sigue guardada", almacen.valores.isNotEmpty())
            assertTrue("$caso: los avisos siguen guardados, apagados", mundo.movil.dormidos)
            assertTrue("$caso: también tarjetas, préstamos e inversiones", mundo.movil.pendientes.containsAll(sinCargar))
            mundo.movil.apagado()

            session.signIn("ana", clave)
            assertTrue("$caso: Ana recupera su clave", ia.guardada)
            assertTrue("$caso: y su permiso", ia.permiso)
            assertFalse(mundo.movil.dormidos)
            assertEquals(HabitSettings(HabitSettings.LogReminder.Daily, 20, weeklySummary = false), mundo.movil.habits)
        }
    }

    // 2. Si entra otra cuenta, también nueva, no hereda nada.

    private fun MovilDePrueba.sinNadaDeAna(bea: String?) {
        assertEquals(
            "ni su tarjeta, ni su préstamo, ni su inversión",
            emptyList<PlannedReminder>(),
            pendientes.filter { it.id in sinCargar.map(PlannedReminder::id) },
        )
        assertTrue("ni sus alarmas", sinCargar.none { it.id in alarmas })
        assertEquals("ni su recordatorio", HabitSettings(), habits)
        assertEquals("ni los límites que se le avisaron", emptySet<String>(), enviados)
        assertTrue(bandeja.isEmpty())
        assertEquals(bea, dueno)
    }

    @Test
    fun otraCuentaTrasElRechazoNoHeredaNada() = runBlocking {
        val mundo = anaConAvisos()
        mundo.servidor.rechaza()
        val session = mundo.abre()
        session.start()

        session.signIn("bea", clave)

        assertTrue(session.state is Session.State.Ready)
        mundo.movil.sinNadaDeAna(session.profile?.id)
    }

    @Test
    fun cuentaNuevaTrasElRechazoNoHeredaNada() = runBlocking {
        val mundo = anaConAvisos()
        mundo.servidor.rechaza()
        val session = mundo.abre()
        session.start()

        session.signUp(SignUpForm(username = "carla", password = clave, passwordConfirmation = clave))

        mundo.movil.sinNadaDeAna(session.profile?.id)
    }

    // 3. Si vuelve la misma, conserva sus preferencias y sus avisos se vuelven a programar.

    @Test
    fun laMismaCuentaRecuperaSusAvisos() = runBlocking {
        val mundo = anaConAvisos()
        val ana = mundo.servidor.memory.currentUserId()
        mundo.servidor.rechaza()
        val session = mundo.abre()
        session.start()
        mundo.movil.apagado()

        session.signIn("ana", clave)

        assertEquals(ana, mundo.movil.dueno)
        assertEquals(HabitSettings(HabitSettings.LogReminder.Daily, 20, weeklySummary = false), mundo.movil.habits)
        assertTrue("su recordatorio diario vuelve a estar programado", mundo.movil.alarmas.any { it.startsWith("stm.habit.log.") })
        assertEquals(setOf("stm.budget.comida.80"), mundo.movil.enviados)
    }

    /**
     * Tarjetas, préstamos e inversiones se vuelven a programar al cargar sus modelos, pero si esa carga falla o aún no ha
     * llegado: al entrar la misma cuenta ya está programado lo suyo; al entrar otra, ya no está lo de la anterior.
     */
    @Test
    fun antesDeCargarNadaYaEstaLoSuyoYNoLoDeOtra() {
        val movil = MovilDePrueba()
        val avisos = AvisosPorCuenta(movil)
        avisos.entra("cuenta-ana", alArrancar = true)
        movil.replaceReminders(listOf(deTarjeta), "stm.card.")
        avisos.rechazada()
        movil.apagado()

        avisos.entra("cuenta-ana", alArrancar = false)
        assertEquals(setOf(deTarjeta.id), movil.alarmas)

        avisos.rechazada()
        avisos.entra("cuenta-bea", alArrancar = false)
        assertEquals(emptyList<PlannedReminder>(), movil.pendientes)
        assertEquals(emptySet<String>(), movil.alarmas)
        assertEquals("cuenta-bea", movil.dueno)
    }

    /** Ana vuelve a entrar, pero la carga falla por la red: sus avisos se encienden igual, también tras reiniciar. */
    @Test(timeout = 30_000)
    fun laMismaCuentaSinRedAlCargarRecuperaSusAvisos() = runBlocking {
        val mundo = anaConAvisos()
        val session = mundo.abre()
        session.start()
        mundo.movil.conTarjetaPrestamoEInversion()
        val vigilancia = launch { session.watchSession() }
        yield()
        mundo.servidor.rechaza()
        yield()
        vigilancia.cancel()
        mundo.movil.apagado()

        mundo.servidor.sinRed = true
        try {
            session.signIn("ana", clave)
        } catch (_: AppError.Network) {
            // Se avisa en el formulario de entrar.
        }

        assertTrue(session.state is Session.State.Offline)
        assertFalse(mundo.movil.dormidos)
        assertTrue("sin esperar a la carga", sinCargar.all { it.id in mundo.movil.alarmas })
        mundo.movil.reinicia()
        AvisosPorCuenta(mundo.movil).alReiniciar()
        assertTrue("y al reiniciar", sinCargar.all { it.id in mundo.movil.alarmas })
    }

    // 4. Lo guardado antes de ORC-555 no tiene dueño.

    /** Un móvil que se actualiza con avisos guardados por la versión anterior, sin dueño. */
    private fun movilDeAntes() = MovilDePrueba().apply {
        habits = HabitSettings(HabitSettings.LogReminder.Weekly, 19, weeklySummary = true)
        pendientes += deTarjeta
        alarmas += deTarjeta.id
    }

    @Test
    fun loDeAntesEsDeLaSesionAbiertaAlActualizar() = runBlocking {
        val movil = movilDeAntes()
        val memory = InMemoryBackend()
        val ana = memory.signUp(usuario("ana"), clave, null)
        memory.createHousehold("Casa de Ana")
        val session = Mundo(Servidor(memory), movil).abre()

        session.start()

        assertEquals(ana, movil.dueno)
        assertEquals(HabitSettings(HabitSettings.LogReminder.Weekly, 19, weeklySummary = true), movil.habits)
        assertTrue(movil.alarmas.any { it.startsWith("stm.habit.log.") })
    }

    @Test
    fun loDeAntesSinSesionAbiertaSeBorra() = runBlocking {
        // La sesión guardada no vale.
        val movil = movilDeAntes()
        val memory = InMemoryBackend()
        memory.signUp(usuario("ana"), clave, null)
        val servidor = Servidor(memory)
        servidor.rechaza()
        Mundo(servidor, movil).abre().start()
        assertFalse(movil.hayDatos)
        movil.apagado()

        // No hay sesión guardada: se borra al arrancar, antes de que entre nadie.
        val otro = movilDeAntes()
        val session = Mundo(Servidor(InMemoryBackend()), otro).abre()
        session.start()
        assertEquals(Session.State.SignedOut, session.state)
        assertFalse(otro.hayDatos)
        otro.apagado()
    }

    @Test
    fun loDeAntesYEntrarConContrasenaSinPasarPorElArranqueSeBorra() = runBlocking {
        // Sin red al arrancar no se sabe de quién es; si luego se entra con usuario y contraseña, no es de esa sesión.
        val movil = movilDeAntes()
        val memory = InMemoryBackend()
        memory.signUp(usuario("ana"), clave, null)
        val servidor = Servidor(memory).apply { sinRed = true }
        val session = Mundo(servidor, movil).abre()
        session.start()
        assertTrue(session.state is Session.State.Offline)
        assertEquals("sin red no se toca", HabitSettings(HabitSettings.LogReminder.Weekly, 19, weeklySummary = true), movil.habits)
        assertTrue(deTarjeta.id in movil.alarmas)

        servidor.sinRed = false
        session.signIn("ana", clave)
        assertEquals(HabitSettings(), movil.habits)
        assertFalse(deTarjeta.id in movil.alarmas)
    }

    // Lo que programa tarde una carga de la cuenta anterior.

    @Test
    fun lasFinanzasDeAnaNoProgramanNadaSiAcabanDespuesDeSalir() = runBlocking {
        val mundo = anaConAvisos()
        val session = mundo.abre()
        session.start()
        val deAna = session.finance!!
        deAna.reschedule()
        assertTrue("con la sesión de Ana sí programa", mundo.movil.pendientes.any { it.id.startsWith("stm.habit.log.") })

        session.signOut()
        // Una carga de las finanzas de Ana que acaba ahora.
        deAna.reschedule()

        assertEquals(emptyList<PlannedReminder>(), mundo.movil.pendientes)
        mundo.movil.apagado()
        mundo.movil.noVuelve()
    }

    @Test
    fun lasFinanzasDeAnaNoProgramanNadaSiAcabanCuandoYaHaEntradoBea() = runBlocking {
        val mundo = anaConAvisos()
        val session = mundo.abre()
        session.start()
        val deAna = session.finance!!
        mundo.servidor.rechaza()
        session.start()
        session.signIn("bea", clave)
        val deBea = mundo.movil.pendientes.toList()

        deAna.reschedule()

        assertEquals("lo de Bea, sin nada de Ana", deBea, mundo.movil.pendientes)
        mundo.movil.sinNadaDeAna(session.profile?.id)
    }

    // 5. Sin conexión o con otro fallo del servidor no se borra nada.

    @Test
    fun sinConexionNoSeBorraNada() = runBlocking {
        val mundo = anaConAvisos()
        mundo.servidor.sinRed = true
        val session = mundo.abre()
        session.start()

        assertTrue(session.state is Session.State.Offline)
        assertTrue(deTarjeta.id in mundo.movil.alarmas)
        assertEquals(setOf("stm.budget.comida.80"), mundo.movil.bandeja)
        assertEquals(HabitSettings(HabitSettings.LogReminder.Daily, 20, weeklySummary = false), mundo.movil.habits)
        assertFalse(mundo.movil.dormidos)
        assertEquals(0, mundo.exportadosBorrados)
    }

    @Test
    fun conUnFalloDelServidorQueNoEsRechazoNoSeBorraNada() = runBlocking {
        val mundo = anaConAvisos()
        val fallo = object : Backend by mundo.servidor {
            override suspend fun myProfile() = throw AppError.Unknown("app")
        }
        val session = Session(
            fallo, InMemoryFinance(mundo.servidor.memory), isDemo = true, notifier = mundo.movil,
            avisosDeCuenta = AvisosPorCuenta(mundo.movil), borrarExportados = { mundo.exportadosBorrados++ },
        )
        session.start()

        assertTrue(session.state is Session.State.Offline)
        assertTrue(deTarjeta.id in mundo.movil.alarmas)
        assertEquals(HabitSettings(HabitSettings.LogReminder.Daily, 20, weeklySummary = false), mundo.movil.habits)
        assertEquals(0, mundo.exportadosBorrados)
    }

    // La app muere a mitad de la limpieza y al volver la termina.

    @Test
    fun siMuereAMitadDeApagarlosAlVolverLoTermina() = runBlocking {
        val mundo = anaConAvisos()
        mundo.servidor.rechaza()
        mundo.movil.muereEn = "apaga"
        val session = mundo.abre()
        try {
            session.start()
        } catch (_: Muerte) {
            // La app ha muerto aquí.
        }
        assertTrue("murió con la alarma aún programada", deTarjeta.id in mundo.movil.alarmas)

        // Si la alarma suena antes de abrir la app, no se enseña.
        AvisosPorCuenta(mundo.movil).suena(deTarjeta.id, deTarjeta.title, deTarjeta.body)
        assertFalse(deTarjeta.id in mundo.movil.bandeja)

        mundo.abre()
        mundo.movil.apagado()
        mundo.movil.noVuelve()
    }

    @Test
    fun siMuereAMitadDeBorrarloAlVolverLoTermina() = runBlocking {
        val mundo = anaConAvisos()
        mundo.servidor.rechaza()
        val session = mundo.abre()
        session.start()
        mundo.movil.muereEn = "olvida"
        try {
            session.signIn("bea", clave)
        } catch (_: Muerte) {
            // La app ha muerto aquí.
        }
        assertTrue("murió con lo de Ana aún guardado", mundo.movil.hayDatos)

        // Al reiniciar el móvil antes de abrir la app: no se programa lo de Ana y se termina de borrar.
        mundo.movil.reinicia()
        AvisosPorCuenta(mundo.movil).alReiniciar()
        mundo.movil.apagado()
        assertFalse(mundo.movil.hayDatos)

        val otra = mundo.abre()
        otra.start()
        mundo.movil.sinNadaDeAna(otra.profile?.id)
        assertNull(mundo.movil.pendientes.firstOrNull { it.id == deTarjeta.id })
    }

    /** Murió tras cerrar la sesión en el servidor y antes de borrar: sin sesión al volver, no es un rechazo y se borra. */
    @Test
    fun siMuereAMitadDeCerrarSesionAlVolverSeBorra() = runBlocking {
        val mundo = anaConAvisos()
        // Lo que hace signOut() antes de borrar nada: la marca, y el servidor cierra la sesión.
        AvisosPorCuenta(mundo.movil).vaASalir()
        mundo.servidor.memory.signOut()

        val session = mundo.abre()
        session.start()

        assertEquals(Session.State.SignedOut, session.state)
        assertFalse(mundo.movil.hayDatos)
        assertNull(mundo.movil.dueno)
        mundo.movil.apagado()
    }

    /** Ana tiene su clave de Anthropic guardada en [almacen]. Como en el móvil, la clave sigue en disco al reabrir. */
    private class ConClave {
        val almacen = AlmacenEnMemoria()
        private val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        fun ia() = IaModel(ClaveIa(almacen) { aes }, TransporteIa { _, _ -> RespuestaHttp(200, "{}") }) { LocalDate.of(2026, 12, 17) }
    }

    /**
     * Murió tras borrar la cuenta en el servidor y antes de borrar en el dispositivo: al volver no hay sesión y no es un
     * rechazo, así que no quedan ni los avisos ni la clave de una cuenta que ya no existe.
     */
    @Test
    fun siMuereTrasBorrarLaCuentaAlVolverNoQuedaNada() = runBlocking {
        val mundo = anaConAvisos()
        val disco = ConClave()
        val ia = disco.ia()
        val session = mundo.abre(ia)
        session.start()
        mundo.movil.conTarjetaPrestamoEInversion()
        ia.comprueba("sk-ant-api03-clave-inventada-de-prueba-k7Qm")
        assertTrue(ia.guardada)

        mundo.servidor.muereTrasBorrar = true
        try {
            session.deleteAccount(clave)
        } catch (_: Muerte) {
            // La app muere aquí.
        }

        val otraVez = mundo.abre(disco.ia())
        otraVez.start()
        assertEquals(Session.State.SignedOut, otraVez.state)
        assertFalse("ni avisos ni preferencias", mundo.movil.hayDatos)
        assertNull(mundo.movil.dueno)
        mundo.movil.apagado()
        assertTrue("ni la clave de Anthropic", disco.almacen.valores.isEmpty())
    }

    /** Sin red al borrar la cuenta: la sesión sigue, y no se pierde nada suyo ni queda como si hubiera salido. */
    @Test
    fun siNoSeBorraLaCuentaNoSePierdeNada() = runBlocking {
        val mundo = anaConAvisos()
        val ana = mundo.servidor.memory.currentUserId()
        val disco = ConClave()
        val ia = disco.ia()
        val session = mundo.abre(ia)
        session.start()
        mundo.movil.conTarjetaPrestamoEInversion()
        ia.comprueba("sk-ant-api03-clave-inventada-de-prueba-k7Qm")

        mundo.servidor.borrarSinRed = true
        try {
            session.deleteAccount(clave)
            fail("sin red no se borra")
        } catch (_: AppError.Network) {
            // Se avisa en Ajustes.
        }

        assertTrue(session.state is Session.State.Ready)
        assertFalse("no queda marcada como salida", mundo.movil.borrando)
        assertEquals(ana, mundo.movil.dueno)
        assertTrue(sinCargar.all { it.id in mundo.movil.alarmas })
        assertTrue(ia.guardada)

        // Y si la app se cierra ahora, al abrirla sigue todo.
        val iaOtraVez = disco.ia()
        val otraVez = mundo.abre(iaOtraVez)
        otraVez.start()
        assertTrue(otraVez.state is Session.State.Ready)
        assertEquals(ana, mundo.movil.dueno)
        assertEquals(HabitSettings(HabitSettings.LogReminder.Daily, 20, weeklySummary = false), mundo.movil.habits)
        assertTrue(mundo.movil.alarmas.any { it.startsWith("stm.habit.log.") })
        assertTrue("la clave sigue", iaOtraVez.guardada)
    }

    @Test
    fun cerrarSesionLoBorraTodo() = runBlocking {
        val mundo = anaConAvisos()
        val session = mundo.abre()
        session.start()
        session.signOut()
        assertFalse(mundo.movil.hayDatos)
        assertNull(mundo.movil.dueno)
        mundo.movil.apagado()
    }
}
