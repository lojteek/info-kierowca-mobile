package io.github.lojteek.ikmobile

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Telephony
import com.google.firebase.firestore.ListenerRegistration
import io.github.lojteek.ikmobile.core.Access
import io.github.lojteek.ikmobile.core.Api
import io.github.lojteek.ikmobile.core.PzSms
import io.github.lojteek.ikmobile.core.Slot
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground service that checks for slots every few minutes. Each check is
 * woken by an alarm (which also fires in Doze), so the phone can sleep in between.
 */
class MonitorService : Service() {
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val checking = AtomicBoolean(false)
    private lateinit var store: Store
    private var poolListener: ListenerRegistration? = null
    private val ownerEpoch = Account.epoch
    private var poolVersion = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        stopPool()
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (ownerEpoch != Account.epoch || Account.needsSignIn() ||
            ((intent == null || intent.action == ACTION_CHECK_NOW) && !store.monitoringEnabled)) {
            stopSelf()
            return START_NOT_STICKY
        }
        goForeground(statusText())
        when (intent?.action) {
            ACTION_STOP -> {
                store.monitoringEnabled = false
                store.nextCheckAt = 0
                cancelAlarm(this)
                stopPool()
                Stats.event("monitoring_off")
                Stats.profile(store.config, false)
                store.log("Monitorowanie zatrzymane")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                if (!store.monitoringEnabled) {
                    store.awaitingAlertSince = System.currentTimeMillis()
                    store.log("Monitorowanie uruchomione")
                }
                store.monitoringEnabled = true
                Stats.profile(store.config, true)
                Stats.event("monitoring_on")
                startPool()
                checkNow()
            }
        }
        return START_STICKY
    }

    private fun goForeground(text: String) {
        val n = Notifications.monitor(this, text)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(Notifications.ID_MONITOR, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(Notifications.ID_MONITOR, n)
        }
    }

    private fun updateNotification() {
        if (!store.monitoringEnabled) return
        getSystemService(NotificationManager::class.java)
            .notify(Notifications.ID_MONITOR, Notifications.monitor(this, statusText()))
    }

    private fun statusText(): String {
        val outcome = Outcome.entries.firstOrNull { it.name == store.outcome }
        val last = if (store.lastCheckAt > 0) "Ostatnio ${Ui.time(store.lastCheckAt)}: ${outcome?.label ?: "—"}" else "Pierwsze sprawdzenie…"
        val detail = if (store.message.isNotBlank()) "\n${store.message}" else ""
        val next = if (store.nextCheckAt > 0) "\nNastępne ok. ${Ui.time(store.nextCheckAt)}" else ""
        return last + detail + next
    }

    /** Runs one cycle unless one is already running. Safe to call from the UI thread. */
    fun checkNow() {
        if (ownerEpoch != Account.epoch || !store.monitoringEnabled || !checking.compareAndSet(false, true)) return
        val wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ikmobile:check")
            .apply { acquire(3 * 60_000L) }
        executor.execute {
            try {
                cycle()
            } catch (e: Exception) {
                if (ownerEpoch == Account.epoch) store.log("Błąd: ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                checking.set(false)
                main.post {
                    if (ownerEpoch == Account.epoch && store.monitoringEnabled) {
                        scheduleNext()
                        updateNotification()
                    }
                }
                if (wake.isHeld) wake.release()
            }
        }
    }

    private fun cycle() {
        // Paid access ended: check the store once more (maybe bought on another phone), then stop.
        if (!Billing.hasAccess(this)) {
            main.post {
                if (ownerEpoch != Account.epoch) return@post
                Billing.refresh {
                    if (ownerEpoch != Account.epoch) return@refresh
                    if (Billing.hasAccess(this)) {
                        checkNow()
                    } else {
                        store.log("Dostęp do radaru wygasł")
                        Notifications.stopped(this, "Twój dostęp wygasł. Kup kolejne ${Access.DAYS} dni w zakładce Profil.")
                        stop(this)
                    }
                }
            }
            return
        }
        // With Profil Zaufany, log in again shortly before the ~1 h session ceiling.
        val expiry = Session.estimatedExpiry(store)
        if (expiry > 0 && System.currentTimeMillis() > expiry - Api.PROACTIVE_RELOGIN_LEAD_SECONDS * 1000) {
            main.post { if (ownerEpoch == Account.epoch && store.monitoringEnabled) Relogin.maybeStart(this, "sesja zaraz wygaśnie") { ok -> if (ok) checkNow() } }
        }

        if (ownerEpoch != Account.epoch || !store.monitoringEnabled) return
        when (Checker(this).run()) {
            Outcome.NO_SESSION, Outcome.AUTH_EXPIRED -> main.post { onSessionLost() }
            else -> {}
        }
    }

    private fun onSessionLost() {
        if (ownerEpoch != Account.epoch || !store.monitoringEnabled) return
        val started = Relogin.maybeStart(this, "sesja wygasła") { ok ->
            if (ok) checkNow()
            else if (store.monitoringEnabled && !store.authNotified && Notifications.canPost(this)) {
                Notifications.auth(this, "Sesja info-kierowca.pl wygasła", "Nie udało się odnowić sesji. Dotknij, aby się zalogować.")
                store.authNotified = true
            }
        }
        if (!started && !Relogin.running && !store.authNotified && Notifications.canPost(this)) {
            store.authNotified = true
            val why = when {
                !Credentials.has(this) -> "Zaloguj się w aplikacji (mObywatel lub Profil Zaufany)."
                !Features.readsSms(this) -> "Wpiszę login i hasło Profilu Zaufanego — podasz tylko kod z SMS-a."
                !store.autoRelogin -> "Automatyczne logowanie jest wyłączone."
                store.reloginPaused -> "Automatyczne logowanie wstrzymane: ${store.reloginLastError}."
                else -> "Automatyczne logowanie ponowi próbę o ${Ui.time(store.reloginNextAttemptAt)}."
            }
            Notifications.auth(this, "Sesja info-kierowca.pl wygasła", "$why Dotknij, aby się zalogować.")
        }
    }

    fun settingsChanged() {
        main.post {
            if (ownerEpoch == Account.epoch && store.monitoringEnabled && instance === this) {
                startPool()
                updateNotification()
            }
        }
    }

    /** Starts (or restarts) the shared-pool listener for the current settings. */
    private fun startPool() {
        stopPool()
        val config = store.config ?: return
        if (config.problems().isNotEmpty()) return
        val version = poolVersion
        val revision = store.revision
        poolListener = Pool.listen(config) { slots ->
            main.post {
                if (version == poolVersion && ownerEpoch == Account.epoch && revision == store.revision &&
                    Billing.hasAccess(this) && store.outcome !in setOf("AUTH_EXPIRED", "NO_SESSION")) {
                    onPoolSlots(slots)
                }
            }
        }
    }

    private fun stopPool() {
        poolVersion++
        poolListener?.remove()
        poolListener = null
    }

    /** A pooled (unverified) earlier slot from another user: notify once per slot. */
    private fun onPoolSlots(slots: List<Slot>) {
        if (!store.monitoringEnabled) return
        val config = store.config ?: return
        val better = slots.filter { it.isBetterThan(config.currentSlotDate) }
        if (better.isEmpty()) return
        val alreadyNotified = store.poolNotified.split(',').filter { it.isNotBlank() }.toMutableList()
        val fresh = better.filter { it.signature !in alreadyNotified && it.signature != store.lastNotifiedSignature }
        if (fresh.isEmpty()) return
        if (!Notifications.poolSlot(this, fresh.first(), fresh.take(Api.SHOWN_SLOTS))) return
        Stats.poolHit(fresh.size)
        alreadyNotified += fresh.map { it.signature }
        store.poolNotified = alreadyNotified.takeLast(80).joinToString(",")
        store.log("Pula: ${fresh.size} nowych wcześniejszych terminów (niezweryfikowane)")
    }

    private fun scheduleNext() {
        if (!store.monitoringEnabled) return
        val now = System.currentTimeMillis()
        val interval = (store.config?.effectivePollIntervalSeconds() ?: Api.DEFAULT_POLL_INTERVAL_SECONDS) * 1000L
        var at = now + interval
        val rateLimitedUntil = store.rateLimitUntil * 1000
        if (rateLimitedUntil > at) at = rateLimitedUntil + 2_000
        // Come back right after a pending relogin may run, so a lost session costs no extra wait.
        if (!Session.present() && store.reloginNextAttemptAt in (now + 1)..at) at = store.reloginNextAttemptAt + 1_000
        store.nextCheckAt = at
        scheduleAlarm(this, at)
    }

    companion object {
        const val ACTION_START = "io.github.lojteek.ikmobile.START"
        const val ACTION_STOP = "io.github.lojteek.ikmobile.STOP"
        const val ACTION_CHECK_NOW = "io.github.lojteek.ikmobile.CHECK_NOW"

        @Volatile var instance: MonitorService? = null
            private set

        fun start(context: Context, action: String = ACTION_START) {
            context.startForegroundService(Intent(context, MonitorService::class.java).setAction(action))
        }

        fun reset(context: Context) {
            cancelAlarm(context)
            instance?.let { service ->
                service.stopPool()
                service.stopForeground(STOP_FOREGROUND_REMOVE)
                service.stopSelf()
            }
        }

        fun stop(context: Context) {
            if (instance != null) {
                context.startService(Intent(context, MonitorService::class.java).setAction(ACTION_STOP))
            } else {
                Store(context).monitoringEnabled = false
                cancelAlarm(context)
            }
        }

        private fun alarmIntent(context: Context) = PendingIntent.getBroadcast(
            context, 200, Intent(context, AlarmReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun canScheduleExact(context: Context): Boolean =
            Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

        fun scheduleAlarm(context: Context, atMillis: Long) {
            val am = context.getSystemService(AlarmManager::class.java)
            if (canScheduleExact(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, alarmIntent(context))
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, alarmIntent(context))
            }
        }

        fun cancelAlarm(context: Context) {
            context.getSystemService(AlarmManager::class.java).cancel(alarmIntent(context))
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val service = MonitorService.instance
        if (service != null) {
            service.checkNow()
            return
        }
        if (!Store(context).monitoringEnabled) return
        try {
            MonitorService.start(context, MonitorService.ACTION_CHECK_NOW)
        } catch (e: Exception) {
            // Android may refuse to start a foreground service from the background.
            Notifications.stopped(context, "System zatrzymał sprawdzanie. Otwórz aplikację, aby wznowić.")
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!Store(context).monitoringEnabled) return
        try {
            MonitorService.start(context)
        } catch (e: Exception) {
            Notifications.stopped(context, "Otwórz aplikację, aby wznowić sprawdzanie po restarcie telefonu.")
        }
    }
}

/** Picks Profil Zaufany codes out of incoming SMS. Nothing else is read or kept. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val body = messages.joinToString("") { it.messageBody ?: "" }
        PzSms.extractCode(body)?.let { OtpInbox.add(it) }
    }
}
