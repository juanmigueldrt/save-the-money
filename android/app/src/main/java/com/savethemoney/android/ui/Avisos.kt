package com.savethemoney.android.ui

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.edit
import com.savethemoney.android.MainActivity
import com.savethemoney.android.R
import com.savethemoney.android.data.BudgetAlert
import com.savethemoney.android.data.HabitReminderPlanner
import com.savethemoney.android.data.HabitSettings
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Notifier
import com.savethemoney.android.data.PlannedReminder
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Avisos locales con AlarmManager. Lo pendiente se guarda porque Android no deja listar
 * las alarmas ni las conserva al reiniciar. Sin permiso de notificaciones, no se ve nada.
 */
class LocalNotifier(private val context: Context) : Notifier, AvisosDelMovil {
    private val prefs get() = context.getSharedPreferences("avisos", Context.MODE_PRIVATE)
    private val alarms get() = context.getSystemService(AlarmManager::class.java)

    // Las marcas de AvisosPorCuenta van con commit: tienen que estar en disco si la app muere justo después.
    override var dueno: String?
        get() = prefs.getString(KEY_OWNER, null)
        set(value) {
            prefs.edit(commit = true) { putString(KEY_OWNER, value) }
        }

    override var dormidos: Boolean
        get() = prefs.getBoolean(KEY_ASLEEP, false)
        set(value) {
            prefs.edit(commit = true) { putBoolean(KEY_ASLEEP, value) }
        }

    override var borrando: Boolean
        get() = prefs.getBoolean(KEY_WIPING, false)
        set(value) {
            prefs.edit(commit = true) { putBoolean(KEY_WIPING, value) }
        }

    override val hayDatos: Boolean
        get() = prefs.all.keys.any { it !in MARCAS }

    override fun programa() = arm()

    /** Cancela lo pendiente y quita lo mostrado; las preferencias y la lista de pendientes siguen. */
    override fun apaga() {
        pending().forEach { alarms.cancel(alarm(it)) }
        context.getSystemService(NotificationManager::class.java).cancelAll()
    }

    override fun olvida() {
        prefs.edit(commit = true) { clear() }
    }

    override fun muestra(id: String, titulo: String, texto: String) = showReminder(id, titulo, texto)

    override var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    // Antes había un solo interruptor: si estaba apagado, los límites también empiezan apagados.
    override var budgetAlertsEnabled: Boolean
        get() = prefs.getBoolean(KEY_BUDGET, prefs.getBoolean(KEY_ENABLED, true))
        set(value) = prefs.edit().putBoolean(KEY_BUDGET, value).apply()

    override var habits: HabitSettings
        get() = HabitSettings(
            HabitSettings.LogReminder.entries.firstOrNull { it.name == prefs.getString(KEY_LOG, null) } ?: HabitSettings.LogReminder.Off,
            prefs.getInt(KEY_LOG_HOUR, 21), prefs.getBoolean(KEY_WEEKLY, true),
        )
        set(value) = prefs.edit().putString(KEY_LOG, value.logReminder.name).putInt(KEY_LOG_HOUR, value.logHour)
            .putBoolean(KEY_WEEKLY, value.weeklySummary).apply()

    override fun replaceReminders(reminders: List<PlannedReminder>, prefix: String) {
        // Los de hábito tienen sus propios interruptores; el resto, el de «Avisos de pagos fijos».
        val habit = prefix == HabitReminderPlanner.PREFIX
        val (old, others) = pending().partition {
            it.id.startsWith(prefix) || (!enabled && !habit && !it.id.startsWith(HabitReminderPlanner.PREFIX))
        }
        old.forEach { alarms.cancel(alarm(it)) }
        prefs.edit().putString(KEY_PENDING, Json.encodeToString(others + if (enabled || habit) reminders else emptyList())).apply()
        arm()
    }

    override fun hideAmounts() {
        prefs.edit().putString(KEY_PENDING, Json.encodeToString(pending().map { it.hidingAmounts() })).apply()
        // Las alarmas llevan el texto dentro: al volver a ponerlas, el nuevo sustituye al de antes.
        arm()
        ocultaLosDeLaBandeja()
    }

    /** Los que ya se ven, también con el teléfono bloqueado: se cambian sin sonar y al tocarlos abren lo mismo. */
    private fun ocultaLosDeLaBandeja() {
        val manager = context.getSystemService(NotificationManager::class.java)
        for (aviso in manager.activeNotifications) {
            val extras = aviso.notification.extras
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: continue
            val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            val oculto = Money.hide(body)
            if (Money.hide(title) == title && oculto == body) continue
            manager.notify(
                aviso.tag, aviso.id,
                Notification.Builder.recoverBuilder(context, aviso.notification).setContentTitle(Money.hide(title))
                    .setContentText(oculto).setStyle(Notification.BigTextStyle().bigText(oculto)).setOnlyAlertOnce(true).build(),
            )
        }
    }

    /**
     * Programa lo guardado y muestra ya lo de hoy cuya hora ha pasado. [AvisosReceiver] lo llama al reiniciar
     * el teléfono, al actualizar la app y al cambiar la hora o la zona horaria.
     */
    fun arm() {
        // Sesión rechazada: lo de esa cuenta no sale hasta que vuelva (ORC-555).
        if (dormidos || borrando) return
        val (due, later) = split(pending(), shown(), LocalDateTime.now())
        for (reminder in later) {
            val at = reminder.at().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            // Inexacta a propósito: un aviso a las 9:00 no necesita el permiso de alarma exacta.
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(reminder))
        }
        due.forEach { showReminder(it.id, it.title, it.body) }
    }

    /**
     * Muestra un aviso programado una sola vez; si Android no deja mostrarlo, sigue pendiente para el próximo [arm]. Si ya no
     * está pendiente (se canceló o se borró con su cuenta, ORC-555), una alarma que haya quedado no enseña nada.
     */
    fun showReminder(id: String, title: String, body: String) {
        val ids = pending().mapTo(mutableSetOf()) { it.id }
        if (id !in ids || id in shown() || !show(id, title, body)) return
        // Sólo los que siguen pendientes, para que la lista no crezca sin fin.
        prefs.edit { putStringSet(KEY_SHOWN, (shown() + id).filterTo(mutableSetOf()) { it in ids }) }
    }

    override fun budgetAlerts(alerts: List<BudgetAlert>) {
        if (!budgetAlertsEnabled || dormidos || borrando) return
        val sent = prefs.getStringSet(KEY_SENT, emptySet()).orEmpty()
        val updated = sendAlerts(alerts, sent) { show(it.id, it.title, it.body) }
        if (updated == sent) return
        // Sólo los últimos, para que la lista no crezca sin fin.
        prefs.edit { putStringSet(KEY_SENT, updated.sorted().takeLast(300).toSet()) }
    }

    /** Sin permiso de notificaciones (Android 13+) o con los avisos de la app apagados en Ajustes, no se ve nada. */
    val canShow: Boolean
        get() = context.getSystemService(NotificationManager::class.java).let {
            it.areNotificationsEnabled() && it.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }

    /** Devuelve false si Android no deja mostrarla. */
    fun show(id: String, title: String, body: String): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.avisos_canal), NotificationManager.IMPORTANCE_DEFAULT))
        if (!canShow) return false
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        manager.notify(
            id.hashCode(),
            Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_aviso).setContentTitle(title)
                .setContentText(body).setStyle(Notification.BigTextStyle().bigText(body)).setContentIntent(open).setAutoCancel(true).build(),
        )
        return true
    }

    private fun shown(): Set<String> = prefs.getStringSet(KEY_SHOWN, emptySet()).orEmpty()

    private fun pending(): List<PlannedReminder> =
        prefs.getString(KEY_PENDING, null)?.let { runCatching { Json.decodeFromString<List<PlannedReminder>>(it) }.getOrNull() }.orEmpty()

    private fun alarm(reminder: PlannedReminder): PendingIntent {
        val intent = Intent(context, AvisosReceiver::class.java).setData(Uri.fromParts("aviso", reminder.id, null))
            .putExtra(EXTRA_TITLE, reminder.title).putExtra(EXTRA_BODY, reminder.body)
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        private const val CHANNEL = "avisos"
        private const val KEY_ENABLED = "activos"
        private const val KEY_BUDGET = "limites"
        private const val KEY_PENDING = "pendientes"
        private const val KEY_SENT = "enviados"
        private const val KEY_SHOWN = "mostrados"
        private const val KEY_LOG = "habito_apuntar"
        private const val KEY_LOG_HOUR = "habito_hora"
        private const val KEY_WEEKLY = "habito_semanal"
        private const val KEY_OWNER = "cuenta"
        private const val KEY_ASLEEP = "dormidos"
        private const val KEY_WIPING = "borrando"
        private val MARCAS = setOf(KEY_OWNER, KEY_ASLEEP, KEY_WIPING)
        const val EXTRA_TITLE = "titulo"
        const val EXTRA_BODY = "cuerpo"

        /**
         * Separa lo pendiente en lo que hay que mostrar ya (hoy, con la hora pasada) y lo que hay que programar.
         * Lo ya mostrado y lo de días anteriores se descarta: Android no avisa de lo que se perdió con el teléfono apagado.
         */
        internal fun split(
            pending: List<PlannedReminder>,
            shown: Set<String>,
            now: LocalDateTime,
        ): Pair<List<PlannedReminder>, List<PlannedReminder>> = pending
            .filter { it.id !in shown && !LocalDate.parse(it.fireOn).isBefore(now.toLocalDate()) }
            .partition { !it.at().isAfter(now) }

        /** Devuelve los ids enviados más los de las alertas que [show] ha podido mostrar; las demás se reintentan. */
        internal fun sendAlerts(alerts: List<BudgetAlert>, sent: Set<String>, show: (BudgetAlert) -> Boolean): Set<String> =
            sent + alerts.filter { it.id !in sent && show(it) }.map { it.id }

        private fun PlannedReminder.at(): LocalDateTime = LocalDate.parse(fireOn).atTime(hour, 0)
    }
}

class AvisosReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Con la sesión rechazada no se programa ni se enseña nada de esa cuenta (ORC-555).
        val avisos = AvisosPorCuenta(LocalNotifier(context))
        when (intent.action) {
            // Android borra las alarmas al reiniciar; al actualizar la app o cambiar la zona, la hora local se recalcula.
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED ->
                avisos.alReiniciar()
            else -> avisos.suena(intent.data?.schemeSpecificPart.orEmpty(), intent.getStringExtra(LocalNotifier.EXTRA_TITLE).orEmpty(), intent.getStringExtra(LocalNotifier.EXTRA_BODY).orEmpty())
        }
    }
}
