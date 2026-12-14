package io.github.lojteek.ikmobile.core

import java.net.URI

/** A page the login can drive. Implemented on Android by a WebView. */
interface AuthBrowser {
    fun currentUrl(): String?
    fun navigate(url: String)

    /** Runs `(function)(args...)` in the page and returns its string result, or null. */
    fun call(function: String, vararg args: String): String?

    /** The info-kierowca.pl cookies the browser currently holds. */
    fun sessionCookies(): Map<String, String>
    fun isClosed(): Boolean = false
}

data class ReceivedCode(val code: String, val receivedAtMillis: Long)

/** Where SMS codes come from. Implemented on Android by an SMS receiver. */
fun interface OtpSource {
    fun codesSince(sinceMillis: Long): List<ReceivedCode>
}

enum class PzState {
    START, OPEN_LOGIN, SELECT_IDENTITY_PROVIDER, SELECT_PROFIL_ZAUFANY, WAIT_FOR_CREDENTIAL_FORM,
    SUBMIT_CREDENTIALS, WAIT_FOR_SMS_CHALLENGE, WAIT_FOR_SMS, SUBMIT_SMS, WAIT_FOR_AUTH_REDIRECT,
    WAIT_FOR_INFO_KIEROWCA_SESSION, SUCCESS, FAILED,
}

class AuthFailure(val reason: String, val state: PzState) : Exception("$reason in $state")

object AuthUrls {
    private fun parse(url: String?): URI? = try {
        if (url.isNullOrBlank()) null else URI(url)
    } catch (e: Exception) {
        null
    }

    private fun hostMatches(host: String, suffix: String) = host == suffix || host.endsWith(".$suffix")

    fun host(url: String?): String = parse(url)?.host?.lowercase() ?: ""

    private fun httpsHostIn(url: String?, suffixes: List<String>): Boolean {
        val u = parse(url) ?: return false
        val host = u.host?.lowercase() ?: return false
        return u.scheme == "https" && suffixes.any { hostMatches(host, it) }
    }

    /** Pages where Profil Zaufany credentials may be typed. */
    fun isPzOrigin(url: String?) = httpsHostIn(url, listOf("login.gov.pl", "pz.gov.pl"))

    /** Pages the login chain may pass through. */
    fun isAllowedAuthPage(url: String?) = httpsHostIn(url, listOf("gov.pl", "pwpw.pl", "info-kierowca.pl"))

    fun isInfoKierowca(url: String?) = httpsHostIn(url, listOf("info-kierowca.pl"))

    fun isTransient(url: String?) = url.isNullOrBlank() || url == "about:blank"

    fun isNoProfileAlert(url: String?): Boolean {
        val u = parse(url) ?: return false
        return hostMatches(u.host?.lowercase() ?: "", "pz.gov.pl") && u.path == "/ui/au/alert" &&
            (u.rawQuery ?: "").contains("case=pzip-wk-login-no-profile")
    }
}

/** Page scripts. Each is a JS function expression that returns a string or null. */
object PzScripts {
    private const val USERNAME = """#username,input[formcontrolname="login"],input[name="login"],#login,input[data-testid="username-input"] input"""
    private const val PASSWORD = """#password,input[formcontrolname="password"],input[name="password"],input[data-testid="password-input"] input"""
    private const val OTP = """input[data-testid="sms-code-input"],#smsInput"""

    private const val VISIBLE = """var visible=function(e){var r=e.getBoundingClientRect();var s=getComputedStyle(e);return r.width>0&&r.height>0&&s.visibility!=='hidden'&&s.display!=='none';};"""
    private const val BODY = """var body=(document.body&&document.body.innerText||'').toLowerCase();"""
    private const val NO_PROFILE = """if(body.indexOf('nie masz ważnego profilu zaufanego')>=0||body.indexOf('nie masz waznego profilu zaufanego')>=0)return 'no_valid_profile';"""
    private const val SET_VALUE = """var setv=function(f,v){f.focus();var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');d.set.call(f,v);f.dispatchEvent(new Event('input',{bubbles:true}));f.dispatchEvent(new Event('change',{bubbles:true}));};"""

    /** info-kierowca.pl → "Zaloguj się" → PWPW chooser → login.gov.pl tile. */
    val SELECT_IDENTITY_PROVIDER = """
function(){$VISIBLE
  var cards=Array.from(document.querySelectorAll('mat-card.auth-card'));
  var gov=cards.find(function(e){var t=(e.innerText||e.textContent||'').trim().toLowerCase();return visible(e)&&t.indexOf('login.gov.pl')>=0;});
  if(gov){gov.click();return 'clicked';}
  var controls=Array.from(document.querySelectorAll('button,a,[role="button"]'));
  var login=controls.find(function(e){var t=(e.innerText||e.textContent||'').trim().toLowerCase();return visible(e)&&t.indexOf('zaloguj się')>=0;});
  if(login){login.click();}
  return null;
}"""

    /** Clicks exactly one visible control whose label matches; 'clicked', 'ambiguous' or 'not_found'. */
    val CLICK_LABEL = """
function(label){$VISIBLE
  var norm=function(t){return (t||'').replace(/\s+/g,' ').trim().toLowerCase();};
  var controls=[];
  Array.from(document.querySelectorAll('button,a,[role="button"]')).forEach(function(n){
    var c=n;while(c.parentElement&&c.parentElement.matches('button,a,[role="button"]'))c=c.parentElement;
    if(visible(c)&&controls.indexOf(c)<0)controls.push(c);});
  var l=norm(label);
  var exact=controls.filter(function(e){return norm(e.innerText||e.textContent)===l;});
  var m=exact.length?exact:controls.filter(function(e){return norm(e.innerText||e.textContent).indexOf(l)>=0;});
  if(m.length===1){m[0].click();return 'clicked';}
  return m.length>1?'ambiguous':'not_found';
}"""

    val FORM_STATUS = """
function(){$BODY$NO_PROFILE
  if(document.querySelector('.alertPage,[class*="alertPage"],.wkProcessUsed')||body.indexOf('został już użyty')>=0)return 'expired';
  var u=document.querySelector('$USERNAME');var p=document.querySelector('$PASSWORD');
  return u&&p?'ready':null;
}"""

    /** Types one credential ('username' or 'password'); 'ready' or 'fields_missing'. */
    val SET_CREDENTIAL = """
function(kind,value){$SET_VALUE
  var u=document.querySelector('$USERNAME');var p=document.querySelector('$PASSWORD');
  if(!u||!p||u.disabled||p.disabled)return 'fields_missing';
  setv(kind==='username'?u:p,value);return 'ready';
}"""

    val SUBMIT_CREDENTIALS = """
function(username,password){
  var u=document.querySelector('$USERNAME');var p=document.querySelector('$PASSWORD');
  if(!u||!p||u.disabled||p.disabled)return 'fields_missing';
  if(u.value!==username||p.value!==password)return 'value_mismatch';
  var form=u.form||p.form;if(u.form&&p.form&&u.form!==p.form)return 'form_mismatch';
  var root=form||document;
  var b=root.querySelector('button[data-testid="login-confirm-btn"],button[aria-label="Zaloguj się"],button[type="submit"].gds-button--primary');
  if(b&&!b.disabled)b.click();else if(form&&form.requestSubmit)form.requestSubmit();else return 'submit_missing';
  return 'submitted';
}"""

    val CHALLENGE_STATUS = """
function(){$BODY$NO_PROFILE
  if(document.querySelector('$OTP'))return 'sms';
  if(document.querySelector('.alertPage,[class*="alertPage"],.wkProcessUsed')||body.indexOf('został już użyty')>=0)return 'expired';
  if((body.indexOf('nieprawidł')>=0||body.indexOf('błędn')>=0)&&document.querySelector('#password,input[type="password"]'))return 'invalid_credentials';
  return null;
}"""

    val SET_OTP = """
function(code){$SET_VALUE
  var i=document.querySelector('$OTP');if(!i||i.disabled)return 'field_missing';
  setv(i,code);return i.value===code?'ready':'value_mismatch';
}"""

    val SUBMIT_OTP = """
function(code){
  var i=document.querySelector('$OTP');if(!i||i.value!==code)return 'value_mismatch';
  var form=i.form;var root=form||i.closest('[role="dialog"]')||document;
  var b=root.querySelector('button[data-testid="sms-code-submit-btn"],button[aria-label="Potwierdź"]');
  if(b&&!b.disabled)b.click();else if(form&&form.requestSubmit)form.requestSubmit();else return 'submit_missing';
  return 'submitted';
}"""

    val REDIRECT_STATUS = """
function(){$BODY$NO_PROFILE
  if(document.querySelector('$OTP')){
    if(body.indexOf('nieprawidł')>=0||body.indexOf('błędn')>=0)return 'otp_rejected';
    return null;}
  if(document.querySelector('.alertPage,[class*="alertPage"],.wkProcessUsed'))return 'expired';
  return null;
}"""
}

/** Quotes a Kotlin string as a JavaScript string literal. */
fun jsString(value: String): String {
    val sb = StringBuilder("\"")
    for (c in value) {
        when (c) {
            '\\' -> sb.append("\\\\")
            '"' -> sb.append("\\\"")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            '<' -> sb.append("\\u003c")
            ' ' -> sb.append("\\u2028")
            ' ' -> sb.append("\\u2029")
            else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
        }
    }
    return sb.append('"').toString()
}

/**
 * Logs in to info-kierowca.pl with Profil Zaufany: clicks through the identity
 * provider choosers, types the stored credentials, waits for the SMS code to
 * arrive on this phone and submits it. A port of the desktop app's state machine.
 */
class ProfilZaufanyLogin(
    private val browser: AuthBrowser,
    private val otp: OtpSource,
    private val username: String,
    private val password: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: (Long) -> Unit = Thread::sleep,
    private val log: (String) -> Unit = {},
    private val cancelled: () -> Boolean = { false },
    private val overallTimeoutMillis: Long = 240_000,
    private val otpSettleMillis: Long = 3_000,
) {
    var state = PzState.START
        private set

    private var deadline = 0L
    private val usedCodes = mutableSetOf<String>()

    private val timeouts = mapOf(
        PzState.SELECT_IDENTITY_PROVIDER to 25_000L,
        PzState.SELECT_PROFIL_ZAUFANY to 25_000L,
        PzState.WAIT_FOR_CREDENTIAL_FORM to 25_000L,
        PzState.WAIT_FOR_SMS_CHALLENGE to 25_000L,
        PzState.WAIT_FOR_SMS to 120_000L,
        PzState.WAIT_FOR_AUTH_REDIRECT to 40_000L,
        PzState.WAIT_FOR_INFO_KIEROWCA_SESSION to 20_000L,
    )

    private fun transition(to: PzState) {
        log("PZ: $state -> $to")
        state = to
    }

    private fun fail(reason: String): Nothing {
        val at = state
        transition(PzState.FAILED)
        throw AuthFailure(reason, at)
    }

    private fun checkAlive() {
        if (cancelled()) fail("cancelled")
        if (browser.isClosed()) fail("browser_closed")
    }

    private fun <T : Any> waitFor(to: PzState, timeoutReason: () -> String, probe: () -> T?): T {
        transition(to)
        val until = minOf(deadline, clock() + (timeouts[to] ?: 20_000L))
        while (clock() < until) {
            checkAlive()
            probe()?.let { return it }
            sleep(minOf(500L, maxOf(0L, until - clock())))
        }
        if (clock() >= deadline) fail("global_deadline")
        fail(timeoutReason())
    }

    private fun pause(millis: Long) {
        val until = minOf(deadline, clock() + millis)
        while (clock() < until) {
            checkAlive()
            sleep(minOf(500L, maxOf(0L, until - clock())))
        }
    }

    /** Fails unless the page is still a Profil Zaufany page, right before typing into it. */
    private fun requirePzOrigin() {
        if (!AuthUrls.isPzOrigin(browser.currentUrl())) fail("unexpected_auth_page")
    }

    /**
     * Runs the whole login. Returns the new session cookies; throws [AuthFailure].
     * Must not run on the browser's UI thread.
     */
    fun authenticate(): Map<String, String> {
        val startedAt = clock()
        deadline = startedAt + overallTimeoutMillis
        val oldToken = browser.sessionCookies()[Api.ACCESS_TOKEN_COOKIE]

        transition(PzState.OPEN_LOGIN)
        checkAlive()
        browser.navigate(Api.LOGIN_URL)

        waitFor(PzState.SELECT_IDENTITY_PROVIDER, { "identity_provider_timeout" }) {
            val url = browser.currentUrl()
            when {
                AuthUrls.isPzOrigin(url) -> "ready"
                AuthUrls.isTransient(url) -> null
                !AuthUrls.isAllowedAuthPage(url) -> fail("unexpected_auth_page")
                else -> browser.call(PzScripts.SELECT_IDENTITY_PROVIDER)
            }
        }

        fun freshSession(): Map<String, String>? {
            val c = browser.sessionCookies()
            return if (Api.SESSION_COOKIES.all { it in c } && c[Api.ACCESS_TOKEN_COOKIE] != oldToken) c else null
        }

        // login.gov.pl may still remember us and send us straight back, skipping the form.
        val chooser = waitFor(PzState.SELECT_PROFIL_ZAUFANY, { "profil_zaufany_chooser_timeout" }) {
            val url = browser.currentUrl()
            when {
                AuthUrls.isInfoKierowca(url) && freshSession() != null -> "already_logged_in"
                !AuthUrls.isPzOrigin(url) -> if (AuthUrls.isAllowedAuthPage(url) || AuthUrls.isTransient(url)) null else fail("unexpected_auth_page")
                browser.call(PzScripts.FORM_STATUS) == "ready" -> "ready"
                browser.call(PzScripts.CLICK_LABEL, jsString("profil zaufany")) == "clicked" -> "clicked"
                else -> null
            }
        }

        if (chooser == "already_logged_in") {
            transition(PzState.SUCCESS)
            return freshSession()!!
        }

        val form = waitFor(PzState.WAIT_FOR_CREDENTIAL_FORM, { "credential_form_timeout" }) {
            val url = browser.currentUrl()
            if (AuthUrls.isInfoKierowca(url) && freshSession() != null) {
                "already_logged_in"
            } else if (!AuthUrls.isPzOrigin(url)) {
                if (AuthUrls.isAllowedAuthPage(url) || AuthUrls.isTransient(url)) null else fail("unexpected_auth_page")
            } else browser.call(PzScripts.FORM_STATUS)
        }
        when (form) {
            "ready" -> {}
            "already_logged_in" -> {
                transition(PzState.SUCCESS)
                return freshSession()!!
            }
            "expired" -> fail("auth_transaction_expired")
            "no_valid_profile" -> fail("profil_zaufany_inactive")
            else -> fail("unexpected_auth_page")
        }

        // Codes that arrived before this login can never be the right one.
        otp.codesSince(startedAt - 270_000).forEach { usedCodes.add(it.code) }

        transition(PzState.SUBMIT_CREDENTIALS)
        val submittedAt = clock()
        for ((kind, value) in listOf("username" to username, "password" to password)) {
            requirePzOrigin()
            if (browser.call(PzScripts.SET_CREDENTIAL, jsString(kind), jsString(value)) != "ready") fail("credential_form_timeout")
        }
        requirePzOrigin()
        if (browser.call(PzScripts.SUBMIT_CREDENTIALS, jsString(username), jsString(password)) != "submitted") {
            fail("credential_form_timeout")
        }

        when (waitFor(PzState.WAIT_FOR_SMS_CHALLENGE, { "sms_challenge_timeout" }) {
            if (AuthUrls.isPzOrigin(browser.currentUrl())) browser.call(PzScripts.CHALLENGE_STATUS) else null
        }) {
            "sms" -> {}
            "invalid_credentials" -> fail("invalid_credentials")
            "expired" -> fail("auth_transaction_expired")
            "no_valid_profile" -> fail("profil_zaufany_inactive")
            else -> fail("unexpected_auth_page")
        }

        val code = waitFor(PzState.WAIT_FOR_SMS, { "sms_timeout" }) {
            otp.codesSince(submittedAt - 20_000)
                .filter { it.code !in usedCodes && PzSms.CODE_FORMAT.matches(it.code) }
                .maxByOrNull { it.receivedAtMillis }
                ?.code
        }
        usedCodes.add(code)

        transition(PzState.SUBMIT_SMS)
        pause(otpSettleMillis)
        requirePzOrigin()
        if (browser.call(PzScripts.SET_OTP, jsString(code)) != "ready") fail("sms_challenge_timeout")
        requirePzOrigin()
        if (browser.call(PzScripts.SUBMIT_OTP, jsString(code)) != "submitted") fail("sms_challenge_timeout")

        when (waitFor(PzState.WAIT_FOR_AUTH_REDIRECT, { "auth_redirect_timeout" }) {
            val url = browser.currentUrl()
            when {
                AuthUrls.isInfoKierowca(url) -> "redirected"
                AuthUrls.isNoProfileAlert(url) -> "no_valid_profile"
                AuthUrls.isTransient(url) -> null
                !AuthUrls.isAllowedAuthPage(url) -> fail("unexpected_auth_page")
                !AuthUrls.isPzOrigin(url) -> null
                else -> browser.call(PzScripts.REDIRECT_STATUS)
            }
        }) {
            "redirected" -> {}
            "otp_rejected" -> fail("otp_rejected")
            "expired" -> fail("auth_transaction_expired")
            "no_valid_profile" -> fail("profil_zaufany_inactive")
            else -> fail("unexpected_auth_page")
        }

        val cookies = waitFor(PzState.WAIT_FOR_INFO_KIEROWCA_SESSION, { "session_capture_timeout" }) { freshSession() }
        transition(PzState.SUCCESS)
        return cookies
    }

    companion object {
        /** Polish message for a failure reason. */
        fun describe(reason: String): String = when (reason) {
            "invalid_credentials" -> "Profil Zaufany odrzucił login lub hasło"
            "profil_zaufany_inactive" -> "Profil Zaufany jest nieaktywny"
            "sms_timeout" -> "Nie przyszedł SMS z kodem (sprawdź uprawnienie do SMS)"
            "otp_rejected" -> "Kod SMS został odrzucony"
            "auth_transaction_expired" -> "Sesja logowania wygasła"
            "no_credentials" -> "Brak zapisanego loginu Profilu Zaufanego"
            "unexpected_auth_page" -> "Nieoczekiwana strona podczas logowania"
            "cancelled" -> "Logowanie przerwane"
            "browser_closed" -> "Okno logowania zostało zamknięte"
            else -> "Logowanie nie powiodło się ($reason)"
        }
    }
}
