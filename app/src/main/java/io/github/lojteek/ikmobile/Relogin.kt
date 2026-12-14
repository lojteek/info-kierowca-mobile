package io.github.lojteek.ikmobile

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import io.github.lojteek.ikmobile.core.AuthBrowser
import io.github.lojteek.ikmobile.core.AuthFailure
import io.github.lojteek.ikmobile.core.OtpSource
import io.github.lojteek.ikmobile.core.ProfilZaufanyLogin
import io.github.lojteek.ikmobile.core.ReceivedCode
import io.github.lojteek.ikmobile.core.ReloginBackoff
import org.json.JSONArray
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** Profil Zaufany codes received by SMS while the app runs. Kept in memory only. */
object OtpInbox : OtpSource {
    private val codes = mutableListOf<ReceivedCode>()

    @Synchronized
    fun clear() = codes.clear()

    @Synchronized
    fun add(code: String, at: Long = System.currentTimeMillis()) {
        codes.add(ReceivedCode(code, at))
        codes.removeAll { at - it.receivedAtMillis > 10 * 60_000 }
    }

    @Synchronized
    override fun codesSince(sinceMillis: Long): List<ReceivedCode> = codes.filter { it.receivedAtMillis >= sinceMillis }
}

/** Drives a WebView from a background thread; every call hops to the UI thread. */
class WebViewAuthBrowser(private val webView: WebView) : AuthBrowser {
    private val main = Handler(Looper.getMainLooper())

    @Volatile var closed = false

    private fun <T> onMain(timeoutSeconds: Long = 10, block: (CountDownLatch, AtomicReference<T?>) -> Unit): T? {
        check(Looper.myLooper() != Looper.getMainLooper()) { "WebViewAuthBrowser must not be used on the UI thread" }
        val latch = CountDownLatch(1)
        val ref = AtomicReference<T?>(null)
        main.post {
            if (closed) latch.countDown() else try {
                block(latch, ref)
            } catch (e: Exception) {
                latch.countDown()
            }
        }
        latch.await(timeoutSeconds, TimeUnit.SECONDS)
        return ref.get()
    }

    override fun currentUrl(): String? = onMain { latch, ref ->
        ref.set(webView.url)
        latch.countDown()
    }

    override fun navigate(url: String) {
        main.post { if (!closed) webView.loadUrl(url) }
    }

    override fun call(function: String, vararg args: String): String? = onMain<String> { latch, ref ->
        webView.evaluateJavascript("(${function.trim()})(${args.joinToString(",")})") { result ->
            ref.set(decode(result))
            latch.countDown()
        }
    }

    override fun sessionCookies(): Map<String, String> = Session.cookies()

    override fun isClosed() = closed

    private fun decode(result: String?): String? {
        if (result == null || result == "null" || result == "undefined") return null
        return try {
            JSONArray("[$result]").opt(0) as? String
        } catch (e: Exception) {
            null
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
fun WebView.configureForInfoKierowca() {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.loadWithOverviewMode = true
    settings.useWideViewPort = true
    settings.setSupportMultipleWindows(false)
    settings.javaScriptCanOpenWindowsAutomatically = true
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
}

/**
 * Logs in again in the background with Profil Zaufany, using a WebView that is
 * never shown. Falls back to a notification that opens the same login on screen.
 */
object Relogin {
    private val main = Handler(Looper.getMainLooper())

    @Volatile var running = false
        private set

    private var cancelActive: (() -> Unit)? = null

    fun cancel() {
        cancelActive?.invoke()
        cancelActive = null
    }

    /** Starts a background login if allowed now. [onDone] runs on the UI thread. */
    fun maybeStart(context: Context, why: String, onDone: (Boolean) -> Unit = {}): Boolean {
        val app = context.applicationContext
        val store = Store(app)
        if (running || !store.autoRelogin || store.reloginPaused) return false
        // Without SMS access the code can only be typed by the user, so log in on screen instead.
        if (!Features.readsSms(app)) return false
        if (System.currentTimeMillis() < store.reloginNextAttemptAt) return false
        val creds = Credentials.load(app)
        if (creds == null) {
            if (Credentials.has(app)) store.log("Nie można odczytać zapisanych danych PZ — zapisz je ponownie")
            return false
        }
        val epoch = Account.epoch
        running = true
        store.log("Automatyczne logowanie (Profil Zaufany): $why")
        val wake = app.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ikmobile:relogin")
            .apply { acquire(5 * 60_000L) }

        main.post {
            if (epoch != Account.epoch) {
                running = false
                if (wake.isHeld) wake.release()
                return@post
            }
            val webView = WebView(app)
            webView.configureForInfoKierowca()
            webView.webViewClient = WebViewClient()
            // Never attached to a window: give it a phone-sized viewport so pages lay out.
            webView.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY),
            )
            webView.layout(0, 0, 1080, 2200)
            webView.resumeTimers()
            val browser = WebViewAuthBrowser(webView)
            cancelActive = {
                browser.closed = true
                webView.stopLoading()
                webView.destroy()
                running = false
            }

            thread(name = "pz-relogin") {
                val ok = try {
                    ProfilZaufanyLogin(browser, OtpInbox, creds.username, creds.password, log = { android.util.Log.d("ikmobile", it) })
                        .authenticate()
                    synchronized(Store.lock) {
                        if (epoch == Account.epoch) {
                            store.onSuccessfulLogin()
                            store.log("Zalogowano automatycznie")
                            Notifications.cancelAuth(app)
                        }
                    }
                    true
                } catch (e: AuthFailure) {
                    synchronized(Store.lock) { if (epoch == Account.epoch) onFailure(app, store, e.reason) }
                    false
                } catch (e: Exception) {
                    synchronized(Store.lock) { if (epoch == Account.epoch) onFailure(app, store, "error_${e.javaClass.simpleName}") }
                    false
                }
                main.post completion@{
                    if (wake.isHeld) wake.release()
                    if (epoch != Account.epoch || browser.closed) return@completion
                    cancelActive = null
                    browser.closed = true
                    webView.stopLoading()
                    webView.destroy()
                    running = false
                    onDone(ok)
                }
            }
        }
        return true
    }

    private fun onFailure(context: Context, store: Store, reason: String) {
        val failures = store.reloginFailures + 1
        store.reloginFailures = failures
        store.reloginLastError = reason
        val message = ProfilZaufanyLogin.describe(reason)
        if (ReloginBackoff.isPermanent(reason) || failures >= ReloginBackoff.MAX_FAILURES) {
            store.reloginPaused = true
            store.log("Automatyczne logowanie wstrzymane: $message")
            Notifications.auth(context, "Zaloguj się ponownie", "$message. Dotknij, aby dokończyć logowanie — monitorowanie ruszy samo.")
        } else {
            val delay = ReloginBackoff.delaySeconds(failures)
            store.reloginNextAttemptAt = System.currentTimeMillis() + delay * 1000
            store.log("Logowanie nieudane ($message), ponowię za ${delay / 60} min")
        }
    }
}
