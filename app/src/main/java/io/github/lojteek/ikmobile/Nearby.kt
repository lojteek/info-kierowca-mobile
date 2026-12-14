package io.github.lojteek.ikmobile

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import io.github.lojteek.ikmobile.core.Api

/** One coarse fix, only on request. No location is saved. */
class Nearby(private val activity: Activity) {
    private val manager = activity.getSystemService(LocationManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var callback: ((List<Int>) -> Unit)? = null
    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val result = callback ?: return
            cancel()
            val nearest = Catalog.centers(activity).sortedBy { center ->
                val distance = FloatArray(1)
                Location.distanceBetween(location.latitude, location.longitude, center.lat, center.lon, distance)
                distance[0]
            }.take(Api.MAX_WATCHED_CENTERS)
            AlertDialog.Builder(activity).setTitle("Najbliższe ośrodki")
                .setMessage(nearest.joinToString("\n") { it.name } + "\n\nWedług położenia miejscowości. Zastąpić bieżący wybór?")
                .setNegativeButton("Anuluj", null)
                .setPositiveButton("Wybierz") { _, _ -> result(nearest.map { it.id }) }.show()
        }
        @Deprecated("Unused location callback")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }
    fun cancel() {
        handler.removeCallbacksAndMessages(null)
        runCatching { manager.removeUpdates(listener) }
        callback = null
    }
    fun locate(done: (List<Int>) -> Unit) {
        cancel()
        callback = done
        if (allowed()) resume() else activity.requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), REQUEST)
    }
    private fun allowed() = activity.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    private fun unavailable() {
        cancel()
        Toast.makeText(activity, "Brak lokalizacji. Włącz lokalizację lub wybierz ośrodki ręcznie.", Toast.LENGTH_LONG).show()
    }
    @Suppress("MissingPermission", "DEPRECATION")
    fun resume() {
        if (callback == null) return
        if (!allowed()) return unavailable()
        val provider = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) } ?: return unavailable()
        runCatching {
            manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
            handler.postDelayed({ unavailable() }, 20000)
        }.onFailure { unavailable() }
    }

    fun map(pick: (Int) -> Unit) {
        val web = WebView(activity)
        val dialog = AlertDialog.Builder(activity).setTitle("WORD · przybliżone położenie")
            .setView(web).setNegativeButton("Zamknij", null).create()
        web.settings.javaScriptEnabled = true
        web.settings.blockNetworkLoads = true
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (url.scheme == "radar" && url.host == "center") {
                    url.lastPathSegment?.toIntOrNull()?.let { pick(it) }
                    dialog.dismiss()
                }
                return true
            }
        }
        dialog.setOnDismissListener { web.destroy() }
        dialog.show()
        dialog.window?.setLayout(-1, (activity.resources.displayMetrics.heightPixels * .8).toInt())
        web.loadUrl("file:///android_asset/index.html?app=1")
    }
    companion object { const val REQUEST = 691 }
}
