package com.savethemoney.android.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.savethemoney.android.StmApp
import com.savethemoney.android.data.BudgetAlert
import com.savethemoney.android.data.HabitSettings
import com.savethemoney.android.data.PlannedReminder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/**
 * ORC-555 en un Android de verdad: LocalNotifier, AvisosReceiver y StmApp.onCreate con la bandeja, las alarmas y las
 * preferencias reales. Sin red ni cuentas: las cuentas son ids inventados y nada llama al servidor.
 *
 * Se ejecuta en un emulador con `./gradlew connectedDebugAndroidTest`; CI solo la compila. Borra las preferencias de avisos
 * y la bandeja de la app instalada.
 */
@RunWith(AndroidJUnit4::class)
class AvisosEnElMovilTest {
    private val instrumentacion = InstrumentationRegistry.getInstrumentation()
    private val contexto: Context = instrumentacion.targetContext
    private val bandeja get() = contexto.getSystemService(NotificationManager::class.java)
    private lateinit var movil: LocalNotifier
    private lateinit var avisos: AvisosPorCuenta

    @Before
    fun prepara() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentacion.uiAutomation.grantRuntimePermission(contexto.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        movil = LocalNotifier(contexto)
        limpia()
        avisos = AvisosPorCuenta(movil)
        assertTrue("sin permiso de notificaciones la prueba no ve nada", movil.canShow)
    }

    @After
    fun limpia() {
        movil.apaga()
        movil.olvida()
        bandeja.cancelAll()
        borrarExportados(contexto)
    }

    /** Un aviso de hoy cuya hora ya ha pasado: al programarlo se enseña enseguida. */
    private fun deHoy(id: String) = PlannedReminder(id, LocalDate.now().toString(), 0, "Aviso de prueba", "Texto inventado")

    private fun enBandeja(id: String) = bandeja.activeNotifications.any { it.id == id.hashCode() }

    /** La bandeja se actualiza aparte: se espera hasta 5 s a que se cumpla [condicion]. */
    private fun espera(que: String, condicion: () -> Boolean) {
        val hasta = System.currentTimeMillis() + 5_000
        while (!condicion()) {
            if (System.currentTimeMillis() > hasta) throw AssertionError(que)
            Thread.sleep(100)
        }
    }

    /** Lo que haría falta para que se enseñara algo: se da tiempo antes de mirar que sigue vacía. */
    private fun sigueVacia(que: String) {
        Thread.sleep(1_000)
        assertEquals(que, 0, bandeja.activeNotifications.size)
    }

    private fun recibe(intent: Intent) = AvisosReceiver().onReceive(contexto, intent)

    private fun suena(id: String) = recibe(
        Intent(contexto, AvisosReceiver::class.java).setData(Uri.fromParts("aviso", id, null))
            .putExtra(LocalNotifier.EXTRA_TITLE, "Aviso de prueba").putExtra(LocalNotifier.EXTRA_BODY, "Texto inventado"),
    )

    private fun abreLaApp() = instrumentacion.runOnMainSync { (contexto.applicationContext as StmApp).onCreate() }

    @Test
    fun alRechazarseSeVaciaLaBandejaYNadaVuelveHastaQueEntraLaMisma() {
        avisos.entra("cuenta-de-prueba-a", alArrancar = false)
        movil.replaceReminders(listOf(deHoy("stm.prueba.uno")), "stm.prueba.uno")
        espera("con la sesión, se enseña") { enBandeja("stm.prueba.uno") }

        avisos.rechazada()
        espera("al rechazarse, la bandeja se vacía") { bandeja.activeNotifications.isEmpty() }

        // Una carga que acaba tarde con la sesión ya rechazada: se guarda, pero no sale.
        movil.replaceReminders(listOf(deHoy("stm.prueba.dos")), "stm.prueba.dos")
        movil.budgetAlerts(listOf(BudgetAlert("stm.prueba.limite", "Límite de prueba", "Al 80 %")))
        recibe(Intent(Intent.ACTION_BOOT_COMPLETED))
        recibe(Intent(Intent.ACTION_TIME_CHANGED))
        recibe(Intent(Intent.ACTION_TIMEZONE_CHANGED))
        recibe(Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        suena("stm.prueba.dos")
        sigueVacia("ni al reiniciar, ni al cambiar la hora, ni al sonar la alarma")

        // Si vuelve la misma cuenta, sale lo suyo: lo de arriba no estaba vacío por casualidad.
        avisos.entra("cuenta-de-prueba-a", alArrancar = false)
        espera("al volver la misma, se programa") { enBandeja("stm.prueba.dos") }
    }

    /** Una alarma que haya quedado de un aviso cancelado o borrado no enseña nada; una de un aviso pendiente, sí. */
    @Test
    fun soloSeEnsenaLaAlarmaDeUnAvisoPendiente() {
        avisos.entra("cuenta-de-prueba-a", alArrancar = false)
        val manana = LocalDate.now().plusDays(1).toString()
        val pendiente = PlannedReminder("stm.prueba.manana", manana, 9, "Aviso de prueba", "Texto inventado")
        val quitado = PlannedReminder("stm.prueba.quitado", manana, 9, "Aviso de prueba", "Texto inventado")
        movil.replaceReminders(listOf(pendiente, quitado), "stm.prueba.")
        movil.replaceReminders(listOf(pendiente), "stm.prueba.")

        suena("stm.prueba.quitado")
        suena("stm.prueba.nunca")
        sigueVacia("lo que ya no está pendiente no sale")

        suena("stm.prueba.manana")
        espera("lo pendiente sí sale al sonar") { enBandeja("stm.prueba.manana") }
    }

    @Test
    fun otraCuentaNoHeredaNada() {
        avisos.entra("cuenta-de-prueba-a", alArrancar = false)
        movil.habits = HabitSettings(HabitSettings.LogReminder.Daily, 20, weeklySummary = false)
        movil.replaceReminders(listOf(deHoy("stm.prueba.uno")), "stm.prueba.uno")
        avisos.rechazada()

        avisos.entra("cuenta-de-prueba-b", alArrancar = false)

        assertEquals(HabitSettings(), movil.habits)
        assertFalse("las marcas no cuentan como datos", movil.hayDatos)
        assertEquals("cuenta-de-prueba-b", movil.dueno)
        movil.programa()
        sigueVacia("no sale nada de la cuenta anterior")
    }

    @Test
    fun siMuereAMitadDeApagarlosAlAbrirLaAppLoTermina() {
        avisos.entra("cuenta-de-prueba-a", alArrancar = false)
        movil.replaceReminders(listOf(deHoy("stm.prueba.uno")), "stm.prueba.uno")
        espera("se enseña") { enBandeja("stm.prueba.uno") }
        val exportado = File(File(contexto.cacheDir, "exportar").apply { mkdirs() }, "prueba.csv").apply { writeText("inventado") }
        // Murió tras la marca y antes de apagarlos.
        movil.dormidos = true

        abreLaApp()

        espera("al abrir la app, la bandeja se vacía") { bandeja.activeNotifications.isEmpty() }
        assertFalse("y no quedan exportados", exportado.exists())
        assertTrue("lo de la cuenta sigue guardado para cuando vuelva", movil.hayDatos && movil.dormidos)
        recibe(Intent(Intent.ACTION_BOOT_COMPLETED))
        sigueVacia("y no vuelve al reiniciar")
    }

    @Test
    fun siMuereAMitadDeBorrarloAlAbrirLaAppLoTermina() {
        avisos.entra("cuenta-de-prueba-a", alArrancar = false)
        movil.habits = HabitSettings(HabitSettings.LogReminder.Daily, 20, weeklySummary = false)
        movil.replaceReminders(listOf(deHoy("stm.prueba.uno")), "stm.prueba.uno")
        espera("se enseña") { enBandeja("stm.prueba.uno") }
        // Murió tras la marca y antes de borrar.
        movil.borrando = true

        abreLaApp()

        espera("al abrir la app, la bandeja se vacía") { bandeja.activeNotifications.isEmpty() }
        assertFalse(movil.hayDatos)
        assertNull(movil.dueno)
        assertEquals(HabitSettings(), movil.habits)
    }

    @Test
    fun siMuereAMitadDeBorrarloAlReiniciarLoTermina() {
        avisos.entra("cuenta-de-prueba-a", alArrancar = false)
        movil.replaceReminders(listOf(deHoy("stm.prueba.uno")), "stm.prueba.uno")
        movil.borrando = true

        recibe(Intent(Intent.ACTION_BOOT_COMPLETED))

        espera("la bandeja se vacía") { bandeja.activeNotifications.isEmpty() }
        assertFalse(movil.hayDatos)
        sigueVacia("y no se programa nada")
    }
}
