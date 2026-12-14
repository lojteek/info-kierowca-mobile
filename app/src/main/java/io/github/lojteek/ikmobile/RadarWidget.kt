package io.github.lojteek.ikmobile

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import io.github.lojteek.ikmobile.core.Access
import io.github.lojteek.ikmobile.core.gain

class RadarWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)

    companion object {
        fun refresh(context: Context) {
            if (Demo.active) return
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, RadarWidget::class.java))
            if (ids.isEmpty()) return
            val store = Store(context)
            val current = store.config?.currentSlotDate
            val slot = store.hits.firstOrNull { it.isBetterThan(current) }
            val gain = slot?.gain(current)
            val status = when {
                !store.monitoringEnabled -> "Radar wyłączony"
                !Billing.hasAccess(context) -> "Dostęp wygasł"
                store.outcome in listOf("AUTH_EXPIRED", "NO_SESSION") -> "Zaloguj ponownie"
                store.outcome == "SLOT_FOUND" && gain != null -> "${Access.daysLabel(gain)} wcześniej"
                store.outcome == "SLOT_FOUND" && slot != null -> "Wykryto termin"
                store.outcome == "NO_SLOT" -> "Radar aktywny"
                else -> Outcome.entries.find { it.name == store.outcome }?.label ?: "Radar aktywny"
            }
            val detail = when {
                store.lastCheckAt <= 0 -> "Otwórz aplikację"
                store.confirmed -> "Sprawdzono: " + Ui.dateTime(store.lastCheckAt)
                else -> "Próba: " + Ui.dateTime(store.lastCheckAt)
            }
            val views = RemoteViews(context.packageName, R.layout.radar_widget)
            views.setTextViewText(R.id.radar_status, status)
            views.setTextViewText(R.id.radar_detail, detail)
            views.setOnClickPendingIntent(R.id.open_radar, Notifications.openApp(context))
            manager.updateAppWidget(ids, views)
        }
    }
}
