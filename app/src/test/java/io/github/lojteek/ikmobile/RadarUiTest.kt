package io.github.lojteek.ikmobile

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35], qualifiers="pl-rPL-w360dp-h800dp")
class RadarUiTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    @Before fun init() { Demo.enable(app) }
    @After fun reset() { Demo.disable() }
    private fun start() = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    private fun all(v: View):List<View> = listOf(v) + if(v is ViewGroup)(0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf()
    private fun labels(a: android.app.Activity) = all(a.window.decorView).filterIsInstance<TextView>().map{it.text.toString()}
    private fun tap(a:android.app.Activity,label:String) {
        var v: View=all(a.window.decorView).filterIsInstance<TextView>().firstOrNull{ it.text.toString()==label } ?: error("No $label in "+labels(a))
        while(!v.isClickable) v=v.parent as View
        assertTrue(v.performClick())
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(450))
    }
    @Test fun tabs(){
        val a=start()
        assertTrue(labels(a).any{it.contains("36 dni wcześniej")})
        tap(a,"Terminy")
        tap(a,"Profil")
        tap(a,"Ustawienia")
        assertTrue(labels(a).contains("Sprawdź teraz"))
        a.onBackPressedDispatcher.onBackPressed()
        assertTrue(labels(a).contains("Profil"))
    }
    @Test fun pauseResume(){
        val a=start()
        tap(a,"Wstrzymaj")
        assertFalse(Store(a).monitoringEnabled)
        tap(a,"Włącz")
        assertTrue(Store(a).monitoringEnabled)
    }
    @Test fun slotNotification(){
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        Demo.postSampleNotification(app)
        val n=app.getSystemService(NotificationManager::class.java).activeNotifications.first().notification
        assertEquals("36 dni wcześniej",n.extras.getString(Notification.EXTRA_TITLE))
    }
    @Test fun filterChange(){
        val a=start()
        val store=Store(a)
        store.editConfig { it.copy(organizationIds=listOf(21)) }
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertTrue(labels(a).contains("MORD Kraków"))
        assertFalse("Old center must not be shown",labels(a).any { it.contains("Bemowo") })
    }
    @Test fun sessionLoss(){
        val a=start()
        val store=Store(a)
        store.outcome=Outcome.AUTH_EXPIRED.name
        store.message="Sesja wygasła"
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertTrue(labels(a).contains("Sesja wygasła"))
        assertFalse("Old slot shown as current",labels(a).any { it.contains("Możesz zdawać") })
    }
    @Test fun widgetShowsChanges(){
        val demo=Store(app)
        val c=demo.config
        val h=demo.hits
        Demo.disable()
        val s=Store(app)
        s.config=c
        s.hits=h
        s.monitoringEnabled=true
        s.outcome=Outcome.SLOT_FOUND.name
        val mgr = Shadows.shadowOf(android.appwidget.AppWidgetManager.getInstance(app))
        val id=mgr.createWidget(RadarWidget::class.java,R.layout.radar_widget)
        fun status(): String {
            RadarWidget.refresh(app)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            return mgr.getViewFor(id).findViewById<TextView>(R.id.radar_status).text.toString()
        }
        assertEquals("36 dni wcześniej",status())
        s.outcome=Outcome.AUTH_EXPIRED.name
        assertEquals("Zaloguj ponownie",status())
        s.monitoringEnabled=false
        assertEquals("Radar wyłączony",status())
    }
    @Test fun firstUse(){
        Demo.disable()
        val a=start()
        val next=Shadows.shadowOf(a).nextStartedActivity
        assertEquals(OnboardingActivity::class.java.name,next.component?.className)
        val setup=Robolectric.buildActivity(OnboardingActivity::class.java,next).setup().get()
        tap(setup,"Zrobię to później")
        assertTrue(labels(setup).contains("Wybierz ośrodek"))
        tap(setup,"MORD Kraków")
        assertEquals(listOf(21),Store(app).config?.organizationIds)
        tap(setup,"Dalej")
        assertTrue(labels(setup).contains("Uzupełnij numer PKK"))
        tap(setup,"Uzupełnij numer PKK")
        assertTrue(labels(setup).contains("Numer PKK"))
        assertFalse(Store(app).onboarded)
    }
    @Test fun zeroPlaces(){
        val conf=Store(app).config!!.copy(organizationIds=listOf(26))
        val day=java.time.LocalDate.now().plusDays(6)
        fun result(n:Int) = io.github.lojteek.ikmobile.core.Search.parse(
            """{"examCollectionForDay":[{"examCollections":[{"organizationName":"WORD TEST","examType":"Practice","practiceDateTime":"${day}T10:00:00","placePracticeAmount":$n}]}]}""",
            conf,day).filter{it.isBetterThan(conf.currentSlotDate)}
        assertEquals(1,result(1).size)
        assertEquals(0,result(0).size)
    }
    @Test fun offlineState(){
        val a=start()
        val store=Store(a)
        store.outcome=Outcome.NETWORK_ERROR.name
        store.lastCheckAt=System.currentTimeMillis()
        store.message="Brak sieci"
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        tap(a,"Terminy")
        assertFalse("Failed network request should not confirm old results",
            labels(a).any { it.contains("sprawdzono przed chwilą") } && labels(a).any{it.contains("Najbliższy wolny termin")})
    }
    @Test fun nearest(){
        Demo.disable()
        val a=Robolectric.buildActivity(OnboardingActivity::class.java).setup().get()
        tap(a,"Zrobię to później")
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        val loc = Shadows.shadowOf(a.getSystemService(android.location.LocationManager::class.java))
        loc.setLocationEnabled(true)
        loc.setProviderEnabled("network",true)
        tap(a,"Najbliższe")
        for (provider in listOf("network","fused")){
            loc.simulateLocation(android.location.Location(provider).apply {
                latitude=50.07
                longitude=19.95
                accuracy=150.0f
                time=System.currentTimeMillis()
                elapsedRealtimeNanos=android.os.SystemClock.elapsedRealtimeNanos()
            })
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(450))
            if(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()!=null) break
        }
        val dlg=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(dlg)
        dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(450))
        val ids=Store(app).config!!.organizationIds
        assertEquals(3,ids.size)
        assertEquals(setOf(21,22),ids.take(2).toSet())
    }
    @Test fun sessionNotification(){
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        Notifications.createChannels(app)
        Notifications.auth(app,"Sesja info-kierowca.pl wygasła","Zaloguj ponownie")
        val mgr = app.getSystemService(NotificationManager::class.java)
        val n=mgr.activeNotifications.single().notification
        assertEquals("Sesja info-kierowca.pl wygasła",n.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(WebActivity::class.java.name,Shadows.shadowOf(n.contentIntent).savedIntent.component?.className)
        Notifications.cancelAuth(app)
        assertTrue(mgr.activeNotifications.isEmpty())
    }
}
