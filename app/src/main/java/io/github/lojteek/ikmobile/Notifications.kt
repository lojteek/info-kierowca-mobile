package io.github.lojteek.ikmobile

import io.github.lojteek.ikmobile.core.gain

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import io.github.lojteek.ikmobile.core.Api
import io.github.lojteek.ikmobile.core.Slot
import io.github.lojteek.ikmobile.core.describe

object Notifications {
    const val CHANNEL_MONITOR = "monitor"
    const val CHANNEL_SLOTS = "slots"
    const val CHANNEL_AUTH = "auth"
    const val CHANNEL_LIMIT = "limit"

    const val ID_MONITOR = 1
    const val ID_SLOT = 2
    const val ID_POOL = 6
    const val ID_AUTH = 3
    const val ID_STOPPED = 4
    const val ID_LIMIT = 5

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_MONITOR, "Monitorowanie w tle", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Stałe powiadomienie, gdy aplikacja sprawdza terminy"
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_SLOTS, "Wolne terminy", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Znaleziono wcześniejszy termin egzaminu"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 400, 200, 400, 200, 800)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_AUTH, "Logowanie", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Sesja wygasła lub automatyczne logowanie się nie udało"
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_LIMIT, "Limit wyszukiwań", NotificationManager.IMPORTANCE_LOW).apply {
                description = "info-kierowca.pl chwilowo wstrzymał wyszukiwanie"
                setShowBadge(false)
            },
        )
    }

    fun canPost(context: Context) =
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    private fun activity(context: Context, requestCode: Int, intent: Intent) =
        PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun openApp(context: Context) =
        activity(context, 100, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))

    fun monitor(context: Context, text: String): Notification {
        val stop = PendingIntent.getService(
            context, 101, Intent(context, MonitorService::class.java).setAction(MonitorService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val check = PendingIntent.getService(
            context, 102, Intent(context, MonitorService::class.java).setAction(MonitorService.ACTION_CHECK_NOW),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Szukam wcześniejszego terminu")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(context))
            .addAction(Notification.Action.Builder(null, "Sprawdź teraz", check).build())
            .addAction(Notification.Action.Builder(null, "Zatrzymaj", stop).build())
            .build()
    }

    fun cancelSlots(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.cancel(ID_SLOT)
        manager.cancel(ID_POOL)
    }

    private fun postSlot(context: Context, id: Int, notification: Notification): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!canPost(context) || manager.getNotificationChannel(CHANNEL_SLOTS)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        return try {
            manager.notify(id, notification)
            true
        } catch (_: SecurityException) {
            false // Permission was revoked between the check and notify().
        }
    }

    fun slotFound(context: Context, best: Slot, all: List<Slot>): Boolean {
        if ((best.places ?: 1) <= 0 || !canPost(context)) return false
        val open = activity(context, 103, WebActivity.browse(context, Api.RESERVATION_URL))
        val advance = best.gain(Store(context).config?.currentSlotDate)?.let {
            if (it == 1) "1 dzień wcześniej" else "$it dni wcześniej"
        }
        val lines = all.take(6).joinToString("\n") { it.describe() } + if (all.size > 6) "\n… i ${all.size - 6} więcej" else ""
        val n = Notification.Builder(context, CHANNEL_SLOTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(advance ?: "Wolny termin")
            .setContentText(best.describe())
            .setStyle(Notification.BigTextStyle().bigText(lines + "\n\nDotknij, aby otworzyć rezerwację."))
            .setCategory(Notification.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Pokaż w aplikacji", openApp(context)).build())
            .build()
        if (!postSlot(context, ID_SLOT, n)) return false
        val store = Store(context)
        val start = store.awaitingAlertSince
        if (!Demo.active && store.monitoringEnabled && start > 0) {
            store.awaitingAlertSince = 0L
            Stats.event("first_alert", best, waitSeconds = (System.currentTimeMillis() - start) / 1000)
        }
        return true
    }

    /**
     * A slot reported by another user through the shared pool. It has NOT been
     * verified on this device's own account, so the text says so.
     */
    fun poolSlot(context: Context, best: Slot, all: List<Slot>): Boolean {
        if ((best.places ?: 1) <= 0 || !canPost(context)) return false
        val open = activity(context, 106, WebActivity.browse(context, Api.RESERVATION_URL))
        val advance = best.gain(Store(context).config?.currentSlotDate)?.let {
            if (it == 1) "1 dzień wcześniej" else "$it dni wcześniej"
        }
        val lines = all.take(6).joinToString("\n") { it.describe() } + if (all.size > 6) "\n… i ${all.size - 6} więcej" else ""
        val n = Notification.Builder(context, CHANNEL_SLOTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Z puli: ${advance ?: "wolny termin"}")
            .setContentText("${best.describe()} · niezweryfikowane")
            .setStyle(Notification.BigTextStyle().bigText(lines + "\n\nTermin z puli (niezweryfikowany). Dotknij, aby otworzyć rezerwację i potwierdzić."))
            .setCategory(Notification.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Pokaż w aplikacji", openApp(context)).build())
            .build()
        return postSlot(context, ID_POOL, n)
    }

    fun auth(context: Context, title: String, text: String) {
        if (!canPost(context)) return
        val login = activity(context, 104, WebActivity.login(context, auto = Credentials.has(context)))
        val n = Notification.Builder(context, CHANNEL_AUTH)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(login)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_AUTH, n)
    }

    fun cancelAuth(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID_AUTH)

    /** info-kierowca.pl hit the per-account limit; show a live countdown to when it lifts. */
    fun rateLimited(context: Context, untilMillis: Long) {
        if (!canPost(context)) return
        val at = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(untilMillis))
        val n = Notification.Builder(context, CHANNEL_LIMIT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("info-kierowca.pl wstrzymał wyszukiwanie")
            .setContentText("Radar wznowi sam o $at")
            .setWhen(untilMillis)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_LIMIT, n)
    }

    fun cancelRateLimit(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID_LIMIT)

    fun stopped(context: Context, text: String) {
        if (!canPost(context)) return
        val n = Notification.Builder(context, CHANNEL_AUTH)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Monitorowanie wstrzymane")
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_STOPPED, n)
    }
}
