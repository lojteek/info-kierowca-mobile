package io.github.lojteek.ikmobile

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager

/**
 * What this build may do. The Google Play build ("play" flavor) does not
 * declare SMS access or the battery-exemption request, which Play restricts;
 * the sideloaded build ("full" flavor) does.
 */
object Features {
    /** The app can read the Profil Zaufany SMS code itself (full build). */
    fun readsSms(context: Context): Boolean = declares(context, Manifest.permission.RECEIVE_SMS)

    /** The app may show the system "ignore battery optimizations?" dialog (full build). */
    fun asksBatteryExemption(context: Context): Boolean =
        declares(context, Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)

    private fun declares(context: Context, permission: String): Boolean = try {
        context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions?.contains(permission) == true
    } catch (e: Exception) {
        false
    }
}
