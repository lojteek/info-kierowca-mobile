package io.github.lojteek.ikmobile

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import io.github.lojteek.ikmobile.core.Api
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class HttpResult(val status: Int?, val body: String, private val headers: Map<String, List<String>>) {
    fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()

    val networkError get() = status == null
}

/**
 * Calls info-kierowca.pl with the same cookies the in-app browser uses, so a
 * login in the WebView is the poller's session and token refreshes made here
 * keep the browser logged in too.
 */
object Http {
    private const val TIMEOUT_MS = 25_000

    @Volatile private var userAgent: String? = null

    private fun userAgent(context: Context): String =
        userAgent ?: try {
            WebSettings.getDefaultUserAgent(context)
        } catch (e: Exception) {
            "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        }.also { userAgent = it }

    fun request(context: Context, url: String, method: String = "GET", jsonBody: String? = null): HttpResult {
        val epoch = Account.epoch
        val session = Session.generation
        val cookies = CookieManager.getInstance()
        val conn = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: IOException) {
            return HttpResult(null, e.toString(), emptyMap())
        }
        return try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.requestMethod = method
            conn.useCaches = false
            conn.setRequestProperty("User-Agent", userAgent(context))
            conn.setRequestProperty("Accept", "application/json, text/plain, */*")
            conn.setRequestProperty("Accept-Language", "pl-PL,pl;q=0.9")
            conn.setRequestProperty("Referer", Api.RESERVATION_URL)
            conn.setRequestProperty("Origin", Api.BASE)
            cookies.getCookie(url)?.let { conn.setRequestProperty("Cookie", it) }
            if (jsonBody != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(jsonBody.toByteArray()) }
            }
            val status = conn.responseCode
            val stream = if (status >= 400) conn.errorStream else conn.inputStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            val headers = conn.headerFields.filterKeys { it != null }
            // Only ever accept cookies from info-kierowca.pl itself.
            synchronized(Store.lock) {
                if (Account.epoch != epoch || Session.generation != session || !Api.isOwnHost(conn.url.host)) return HttpResult(null, "", emptyMap())
                headers.entries.filter { it.key.equals("Set-Cookie", ignoreCase = true) }
                    .flatMap { it.value }
                    .forEach { cookies.setCookie(Api.BASE, it) }
                cookies.flush()
            }
            HttpResult(status, body, headers)
        } catch (e: IOException) {
            HttpResult(null, e.toString(), emptyMap())
        } finally {
            conn.disconnect()
        }
    }
}

object Session {
    @Volatile var generation = 0L
        private set

    fun cookies(): Map<String, String> {
        val raw = CookieManager.getInstance().getCookie(Api.BASE) ?: return emptyMap()
        return raw.split(';').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i).trim() to part.substring(i + 1).trim()
        }.toMap()
    }

    fun present(): Boolean {
        if (Demo.active) return true
        val c = cookies()
        return Api.SESSION_COOKIES.all { !c[it].isNullOrEmpty() }
    }

    fun accessToken(): String? = cookies()[Api.ACCESS_TOKEN_COOKIE]

    /** Estimated end of the current login (millis), or 0 if unknown. */
    fun estimatedExpiry(store: Store): Long =
        if (store.sessionCapturedAt == 0L) 0L else store.sessionCapturedAt + Api.SESSION_LIFETIME_SECONDS * 1000

    /** Logs out locally: forgets info-kierowca.pl cookies (keeps other sites' cookies). */
    fun clear() = synchronized(Store.lock) {
        generation++
        val cm = CookieManager.getInstance()
        for (name in cookies().keys) {
            cm.setCookie(Api.BASE, "$name=; Max-Age=0; Path=/; Secure")
            if (!name.startsWith("__Host-")) {
                cm.setCookie(Api.BASE, "$name=; Max-Age=0; Domain=info-kierowca.pl; Path=/; Secure")
            }
        }
        cm.flush()
    }
}
