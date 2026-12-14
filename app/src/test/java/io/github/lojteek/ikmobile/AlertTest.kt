package io.github.lojteek.ikmobile

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.time.LocalDate

object FakeInput {
    var connected=true
    var refresh:Int?=200
    var status:Int?=200
    var places=1
    var count=1
    @Suppress("UNUSED_PARAMETER")
    fun response(context:Context,url:String,method:String="GET",jsonBody:String?=null):HttpResult {
        if(method=="GET")return HttpResult(refresh,"",emptyMap())
        val day=LocalDate.now().plusDays(6)
        val exams = (0 until count).joinToString(",") { minute ->
            val start = day.atTime(10, minute)
            """{"organizationName":"WORD TEST","examType":"Practice","practiceDateTime":"$start:00","placePracticeAmount":$places}"""
        }
        return HttpResult(status,"""{"examCollectionForDay":[{"examCollections":[$exams]}]}""",emptyMap())
    }
}
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35], qualifiers="pl-rPL-w360dp-h800dp")
class AlertTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val nm get() = app.getSystemService(NotificationManager::class.java)
    private fun checkNow() = Checker(app, { FakeInput.connected }, FakeInput::response).run()
    private val permission=android.Manifest.permission.POST_NOTIFICATIONS
    @Before fun init(){
        Demo.enable(app)
        val c=Store(app).config!!.copy(organizationIds=listOf(26))
        Demo.disable()
        Store(app).apply{ config=c;monitoringEnabled=true }
        Shadows.shadowOf(app).grantPermissions(permission)
        Notifications.createChannels(app)
        FakeInput.connected=true
        FakeInput.refresh=200
        FakeInput.status=200
        FakeInput.places=1
        FakeInput.count=1
    }
    @Test fun rememberAllMatchesAcrossFailedPolls(){
        FakeInput.count = 25
        val store = Store(app)
        assertEquals(Outcome.SLOT_FOUND, checkNow())
        val matches = store.previousMatches
        val history = store.caught
        assertEquals(25, matches.size)
        assertEquals(20, store.caught.size)
        val success = store.lastSuccessAt
        FakeInput.refresh = null
        assertEquals(Outcome.NETWORK_ERROR, checkNow())
        assertEquals(success, store.lastSuccessAt)
        assertTrue(store.hits.isEmpty())
        assertEquals(matches, store.previousMatches)
        FakeInput.refresh = 200
        assertEquals(Outcome.SLOT_FOUND, checkNow())
        assertEquals(matches, store.previousMatches)
        assertEquals(history,store.caught)
        FakeInput.count = 0
        assertEquals(Outcome.NO_SLOT, checkNow())
        assertTrue(store.previousMatches.isEmpty())
    }

    @Test fun ignoreResponseAfterChange(){
        val store = Store(app)
        Checker(app, { true }) { ctx, url, method, body ->
            if (method == "POST") store.editConfig { it.copy(organizationIds = listOf(21)) }
            FakeInput.response(ctx, url, method, body)
        }.run()
        assertTrue(store.hits.isEmpty())
        assertTrue(store.caught.isEmpty())
        assertEquals("", store.outcome)
        assertTrue(nm.activeNotifications.isEmpty())
    }

    @Test fun newAccountDoesNotInheritData(){
        val store = Store(app)
        Account.bind(app, "A", restoring = true)
        assertEquals(Outcome.SLOT_FOUND, checkNow())
        assertTrue(store.caught.isNotEmpty())
        store.prefs.edit().putString("pz_credentials", "test").apply()
        store.sessionCapturedAt = 123
        store.accessUntil = 456
        Account.bind(app, "B")
        assertNull(store.config)
        assertFalse(store.monitoringEnabled)
        assertFalse(store.onboarded)
        assertFalse(Credentials.has(app))
        assertTrue(store.hits.isEmpty() && store.caught.isEmpty() && store.previousMatches.isEmpty())
        assertEquals(0L,store.sessionCapturedAt)
        assertEquals(0L,store.accessUntil)
        assertTrue(nm.activeNotifications.isEmpty())
    }

    @Test fun ignoreResultsOfPreviousUser(){
        Account.bind(app, "A", restoring = true)
        val store = Store(app)
        Checker(app, { true }) { ctx, url, method, body ->
            if (method == "POST") Account.bind(app, "B")
            FakeInput.response(ctx, url, method, body)
        }.run()
        assertTrue(store.hits.isEmpty() && store.caught.isEmpty())
        assertTrue(store.searchTimes.isEmpty())
        assertNull(store.config)
        assertTrue(nm.activeNotifications.isEmpty())
    }

    @Test fun matchingSlotOnce(){
        assertEquals(Outcome.SLOT_FOUND,checkNow())
        val n=nm.activeNotifications.single().notification
        assertEquals("36 dni wcześniej",n.extras.getString(Notification.EXTRA_TITLE))
        nm.cancelAll()
        assertEquals(Outcome.SLOT_FOUND,checkNow())
        assertTrue(nm.activeNotifications.isEmpty())
        assertEquals(1,Store(app).caught.size)
    }
    @Test fun sessionStates(){
        FakeInput.connected=false
        assertEquals(Outcome.NO_SESSION,checkNow())
        FakeInput.connected=true
        FakeInput.refresh=401
        assertEquals(Outcome.AUTH_EXPIRED,checkNow())
        FakeInput.refresh=null
        assertEquals(Outcome.NETWORK_ERROR,checkNow())
        assertTrue(nm.activeNotifications.isEmpty())
    }
    @Test fun recoverNotifications(){
        Shadows.shadowOf(app).denyPermissions(permission)
        assertFalse(Notifications.canPost(app))
        assertEquals(Outcome.SLOT_FOUND,checkNow())
        assertTrue(nm.activeNotifications.isEmpty())
        Shadows.shadowOf(app).grantPermissions(permission)
        assertTrue(Notifications.canPost(app))
        assertEquals(Outcome.SLOT_FOUND,checkNow())
        assertEquals("First alert after permission granted",1,nm.activeNotifications.size)
    }
    @Test fun noAlertWhenNoPlaces(){
        FakeInput.places=0
        checkNow()
        assertTrue("Unexpected notification for zero places",nm.activeNotifications.isEmpty())
    }
    @Test fun honorRateLimit(){
        FakeInput.status=429
        assertEquals(Outcome.RATE_LIMITED,checkNow())
        assertTrue(Store(app).rateLimitUntil > System.currentTimeMillis()/1000)
        FakeInput.status=200
        assertEquals(Outcome.RATE_LIMITED,checkNow())
    }
}
