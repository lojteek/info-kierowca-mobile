package io.github.lojteek.ikmobile

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import io.github.lojteek.ikmobile.Ui.addFull
import io.github.lojteek.ikmobile.Ui.addWeighted
import io.github.lojteek.ikmobile.core.Api
import io.github.lojteek.ikmobile.core.AuthFailure
import io.github.lojteek.ikmobile.core.AuthUrls
import io.github.lojteek.ikmobile.core.ProfilZaufanyLogin
import io.github.lojteek.ikmobile.core.StaticData
import kotlin.concurrent.thread

/**
 * The in-app browser. Used to log in (by hand with mObywatel / Profil Zaufany,
 * or automatically with stored Profil Zaufany credentials) and to open the
 * reservation page already logged in.
 */
class WebActivity : ComponentActivity() {
    private lateinit var store: Store
    private lateinit var webView: WebView
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private var loginMode = false
    private var startToken: String? = null
    private var finishedLogin = false
    /** Whether the login chain was entered; a token refresh alone must not count as a login. */
    private var sawAuthPage = false
    private var autoBrowser: WebViewAuthBrowser? = null

    private val pollLogin = object : Runnable {
        override fun run() {
            if (finishedLogin || isFinishing) return
            val token = Session.accessToken()
            val fresh = token != startToken && (startToken == null || sawAuthPage)
            if (Session.present() && fresh && Api.isOwnHost(Uri.parse(webView.url ?: "").host)) {
                verifyLogin()
            } else {
                webView.postDelayed(this, 1500)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })
        store = Store(this)
        loginMode = intent.getStringExtra(EXTRA_MODE) == MODE_LOGIN
        title = if (loginMode) "Logowanie do info-kierowca.pl" else "info-kierowca.pl"

        Ui.styleWindow(this)
        val pal = Ui.palette(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addFull(Ui.topBar(this, if (loginMode) "Logowanie" else "Rezerwacja", "info-kierowca.pl", back = true))
        val bar = Ui.card(this, 14)
        val statusRow = Ui.row(this).apply { gravity = android.view.Gravity.TOP }
        statusRow.addView(Ui.iconBadge(this, if (loginMode) R.drawable.ic_shield else R.drawable.ic_calendar, Palette.BLUE, 36))
        status = Ui.text(this, "", 14f, color = pal.text)
        statusRow.addWeighted(status)
        (status.layoutParams as LinearLayout.LayoutParams).leftMargin = Ui.dp(this, 12)
        bar.addFull(statusRow)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(Palette.BLUE)
        }
        bar.addFull(progress, 6)
        if (loginMode) {
            if (Credentials.has(this)) {
                bar.addFull(
                    Ui.pillButton(
                        this, "Zaloguj automatycznie (Profil Zaufany)", R.drawable.ic_key,
                        Ui.gradient(intArrayOf(Palette.BLUE, Palette.INDIGO), Ui.dp(this, 50).toFloat()), 0xFFFFFFFF.toInt(),
                    ) { startAutoLogin() },
                    6,
                )
            }
            bar.addFull(
                Ui.pillButton(this, "Zacznij od nowa", R.drawable.ic_refresh, Ui.rounded(pal.cardAlt, Ui.dp(this, 50).toFloat()), pal.text) {
                    webView.loadUrl(Api.LOGIN_URL)
                },
                8,
            )
        }
        root.addView(
            bar,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                val m = Ui.dp(this@WebActivity, 12)
                setMargins(m, m / 2, m, m)
            },
        )

        webView = WebView(this)
        webView.configureForInfoKierowca()
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.scheme == "http" || uri.scheme == "https") return false
                // mObywatel and other apps are opened through intent:// or custom schemes.
                return try {
                    val target = if (uri.scheme == "intent") Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, uri)
                    target.addCategory(Intent.CATEGORY_BROWSABLE)
                    target.component = null
                    target.selector = null
                    startActivity(target)
                    true
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(this@WebActivity, "Brak aplikacji do otwarcia tego linku", Toast.LENGTH_SHORT).show()
                    true
                } catch (e: Exception) {
                    true
                }
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                progress.visibility = android.view.View.VISIBLE
                if (AuthUrls.isAllowedAuthPage(url) && !AuthUrls.isInfoKierowca(url)) sawAuthPage = true
            }

            override fun onPageFinished(view: WebView, url: String?) {
                progress.visibility = android.view.View.GONE
                if (!loginMode) status.text = Uri.parse(url ?: "").host ?: ""
            }
        }
        root.addView(webView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.fitsSystemWindows = true
        setContentView(root)

        if (loginMode) {
            startToken = Session.accessToken()
            status.text = "Zaloguj się przez login.gov.pl (Profil Zaufany lub mObywatel). " +
                "Po zalogowaniu okno zamknie się samo."
            webView.loadUrl(intent.getStringExtra(EXTRA_URL) ?: Api.LOGIN_URL)
            webView.postDelayed(pollLogin, 3000)
            if (intent.getBooleanExtra(EXTRA_AUTO, false) && Credentials.has(this)) {
                webView.postDelayed({ startAutoLogin() }, 300)
            }
        } else {
            webView.loadUrl(intent.getStringExtra(EXTRA_URL) ?: Api.RESERVATION_URL)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getStringExtra(EXTRA_MODE) != this.intent.getStringExtra(EXTRA_MODE) ||
            intent.getStringExtra(EXTRA_URL) != this.intent.getStringExtra(EXTRA_URL)
        ) {
            setIntent(intent)
            recreate()
        }
    }

    override fun onDestroy() {
        autoBrowser?.closed = true
        webView.removeCallbacks(pollLogin)
        webView.destroy()
        super.onDestroy()
    }

    private fun startAutoLogin() {
        if (autoBrowser != null) return
        val creds = Credentials.load(this) ?: run {
            Toast.makeText(this, "Brak zapisanych danych Profilu Zaufanego", Toast.LENGTH_LONG).show()
            return
        }
        if (!Features.readsSms(this)) {
            // Shown once the form asks for the code.
        } else if (checkSelfPermission(Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECEIVE_SMS), 1)
            status.text = "Bez zgody na SMS wpisz kod ręcznie, gdy przyjdzie."
        }
        val browser = WebViewAuthBrowser(webView)
        autoBrowser = browser
        status.text = "Loguję automatycznie…"
        thread(name = "pz-visible-login") {
            try {
                ProfilZaufanyLogin(
                    browser, OtpInbox, creds.username, creds.password,
                    log = { line -> runOnUiThread { if (!finishedLogin) status.text = "Loguję automatycznie… ${line.substringAfter("-> ")}" } },
                ).authenticate()
            } catch (e: AuthFailure) {
                if (e.reason != "browser_closed") {
                    runOnUiThread {
                        if (!finishedLogin) status.text = "${ProfilZaufanyLogin.describe(e.reason)}. Możesz dokończyć ręcznie."
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Błąd: ${e.message}. Możesz dokończyć ręcznie." }
            } finally {
                runOnUiThread { autoBrowser = null }
            }
        }
    }

    /** Cookies look fresh: confirm with the API, then finish. */
    private fun verifyLogin() {
        val epoch = Account.epoch
        status.text = "Sprawdzam sesję…"
        val app = applicationContext
        thread {
            val ok = Http.request(app, Api.REFRESH_URL).status in listOf(200, 204)
            val profiles = if (ok) ConfigUi.loadProfiles(app).first else emptyList()
            runOnUiThread {
                if (isFinishing || isDestroyed || epoch != Account.epoch) return@runOnUiThread
                if (!ok) {
                    startToken = Session.accessToken()
                    status.text = "Sesja jeszcze nieaktywna, czekam…"
                    webView.postDelayed(pollLogin, 2000)
                    return@runOnUiThread
                }
                finishedLogin = true
                autoBrowser?.closed = true
                store.onSuccessfulLogin()
                store.log("Zalogowano w aplikacji")
                Notifications.cancelAuth(app)
                prefillFromProfiles(profiles)
                MonitorService.instance?.checkNow()
                Toast.makeText(app, "Zalogowano", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    /** First login: fill in the PKK number and category from the account. */
    private fun prefillFromProfiles(profiles: List<io.github.lojteek.ikmobile.core.PkkProfile>) {
        val profile = profiles.firstOrNull() ?: return
        val config = store.config
        if (config != null && config.profileNumber.isNotBlank()) return
        val category = StaticData.categoryIdForName(Catalog.categories(this), profile.categoryName) ?: 5
        store.prefs.edit()
            .putString("prefill_pkk", profile.pkkNumber)
            .putInt("prefill_category", category)
            .apply()
        if (profiles.size > 1) store.log("Konto ma ${profiles.size} profile PKK — wybierz właściwy w ustawieniach")
        store.log("Pobrano numer PKK z konta (kat. ${profile.categoryName})")
    }

    companion object {
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_URL = "url"
        private const val EXTRA_AUTO = "auto"
        private const val MODE_LOGIN = "login"
        private const val MODE_BROWSE = "browse"

        fun login(context: Context, auto: Boolean): Intent = Intent(context, WebActivity::class.java)
            .putExtra(EXTRA_MODE, MODE_LOGIN)
            .putExtra(EXTRA_AUTO, auto)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

        fun browse(context: Context, url: String): Intent = Intent(context, WebActivity::class.java)
            .putExtra(EXTRA_MODE, MODE_BROWSE)
            .putExtra(EXTRA_URL, url)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}
