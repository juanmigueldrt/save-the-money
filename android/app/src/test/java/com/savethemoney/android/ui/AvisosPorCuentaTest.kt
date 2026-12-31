package com.savethemoney.android.ui

import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.Backend
import com.savethemoney.android.data.BudgetAlert
import com.savethemoney.android.data.HabitSettings
import com.savethemoney.android.data.InMemoryBackend
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.Notifier
import com.savethemoney.android.data.PlannedReminder
import com.savethemoney.android.data.SignUpForm
import com.savethemoney.android.data.Username
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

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

        override fun muestra(id: String, titulo: String, texto: String) {
            bandeja += id
        }

        fun reinicia() = alarmas.clear()
    }

    /** El servidor rechaza la sesión mientras [rechaza]; sin red mientras [sinRed]. */
    private class Servidor(val memory: InMemoryBackend) : Backend by memory {
        var rechaza = false
        var sinRed = false
        val perdida = MutableSharedFlow<Unit>()
        override val sessionEnded get() = perdida
        override suspend fun myProfile() = when {
            sinRed -> throw AppError.Network
            rechaza -> throw AppError.NotSignedIn
            else -> memory.myProfile()
        }
    }

    private val clave = "secreto123"
    private fun usuario(nombre: String) = Username.parse(nombre).getOrThrow()

    /** Aviso de una tarjeta: su modelo no se carga al entrar, así que solo lo cambia la limpieza. */
    private val deTarjeta = PlannedReminder("stm.card.cuenta-1.2027-03-05", "2099-03-04", 9, "Mañana: cargo de Tarjeta de prueba", "Son 123,45 €")

    private class Mundo(val servidor: Servidor, val movil: MovilDePrueba) {
        var exportadosBorrados = 0

        /** Abrir la app (otra vez): proceso nuevo, mismo disco. */
        fun abre(): Session {
            AvisosPorCuenta(movil).terminaLoPendiente()
            return Session(
                servidor, InMemoryFinance(servidor.memory), isDemo = true, notifier = movil,
                avisosDeCuenta = AvisosPorCuenta(movil), borrarExportados = { exportadosBorrados++ },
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
        movil.replaceReminders(listOf(deTarjeta), "stm.card.")
        movil.budgetAlerts(listOf(BudgetAlert("stm.budget.comida.80", "Comida al 80 %", "Llevas 160 € de 200 €")))
        assertTrue(deTarjeta.id in movil.alarmas)
        assertEquals(setOf("stm.budget.comida.80"), movil.bandeja)
        return mundo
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
        mundo.servidor.rechaza = true
        val session = mundo.abre()
        session.start()

        assertEquals(Session.State.SignedOut, session.state)
        mundo.movil.apagado()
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
        mundo.servidor.rechaza = true
        session.start()

        assertEquals(Session.State.SignedOut, session.state)
        mundo.movil.apagado()
        mundo.movil.noVuelve()
        assertEquals(1, mundo.exportadosBorrados)
    }

    @Test
    fun rechazadaConLaAppAbiertaApagaLosAvisos() = runBlocking {
        val mundo = anaConAvisos()
        val session = mundo.abre()
        session.start()
        val vigilancia = launch { session.watchSession() }
        yield()
        mundo.servidor.rechaza = true
        mundo.servidor.perdida.emit(Unit)
        yield()
        vigilancia.cancel()

        assertEquals(Session.State.SignedOut, session.state)
        mundo.movil.apagado()
        mundo.movil.noVuelve()
        assertTrue(mundo.exportadosBorrados >= 1)
    }

    // 2. Si entra otra cuenta, también nueva, no hereda nada.

    private fun MovilDePrueba.sinNadaDeAna(bea: String?) {
        assertEquals("la tarjeta de Ana no está", emptyList<PlannedReminder>(), pendientes.filter { it.id.startsWith("stm.card.") })
        assertFalse("ni su alarma", deTarjeta.id in alarmas)
        assertEquals("ni su recordatorio", HabitSettings(), habits)
        assertEquals("ni los límites que se le avisaron", emptySet<String>(), enviados)
        assertTrue(bandeja.isEmpty())
        assertEquals(bea, dueno)
    }

    @Test
    fun otraCuentaTrasElRechazoNoHeredaNada() = runBlocking {
        val mundo = anaConAvisos()
        mundo.servidor.rechaza = true
        val session = mundo.abre()
        session.start()
        mundo.servidor.rechaza = false

        session.signIn("bea", clave)

        assertTrue(session.state is Session.State.Ready)
        mundo.movil.sinNadaDeAna(session.profile?.id)
    }

    @Test
    fun cuentaNuevaTrasElRechazoNoHeredaNada() = runBlocking {
        val mundo = anaConAvisos()
        mundo.servidor.rechaza = true
        val session = mundo.abre()
        session.start()
        mundo.servidor.rechaza = false

        session.signUp(SignUpForm(username = "carla", password = clave, passwordConfirmation = clave))

        mundo.movil.sinNadaDeAna(session.profile?.id)
    }

    // 3. Si vuelve la misma, conserva sus preferencias y sus avisos se vuelven a programar.

    @Test
    fun laMismaCuentaRecuperaSusAvisos() = runBlocking {
        val mundo = anaConAvisos()
        val ana = mundo.servidor.memory.currentUserId()
        mundo.servidor.rechaza = true
        val session = mundo.abre()
        session.start()
        mundo.movil.apagado()
        mundo.servidor.rechaza = false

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
        val servidor = Servidor(memory).apply { rechaza = true }
        Mundo(servidor, movil).abre().start()
        assertFalse(movil.hayDatos)
        movil.apagado()

        // No hay sesión guardada y se entra con usuario y contraseña.
        val otro = movilDeAntes()
        val memoria = InMemoryBackend()
        memoria.signUp(usuario("ana"), clave, null)
        memoria.signOut()
        val session = Mundo(Servidor(memoria), otro).abre()
        session.start()
        session.signIn("ana", clave)
        assertEquals(HabitSettings(), otro.habits)
        assertFalse(deTarjeta.id in otro.alarmas)
    }

    @Test
    fun loDeAntesYEntrarConContrasenaSinPasarPorElArranqueSeBorra() = runBlocking {
        // Sin red al arrancar no se sabe de quién es; si luego se entra con usuario y contraseña, no es de esa sesión.
        val movil = movilDeAntes()
        val memory = InMemoryBackend()
        memory.signUp(usuario("ana"), clave, null)
        val servidor = Servidor(memory)
        val session = Mundo(servidor, movil).abre()
        session.signIn("ana", clave)
        assertEquals(HabitSettings(), movil.habits)
        assertFalse(deTarjeta.id in movil.alarmas)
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
        mundo.servidor.rechaza = true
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
        mundo.servidor.rechaza = true
        val session = mundo.abre()
        session.start()
        mundo.servidor.rechaza = false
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
