package io.github.lojteek.ikmobile

import io.github.lojteek.ikmobile.core.gain

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import io.github.lojteek.ikmobile.core.MonitorConfig
import io.github.lojteek.ikmobile.core.Slot

/**
 * Owner analytics. Writes a small per-user profile and a log of high-value
 * events (registration, monitoring on/off, caught slots) to Firestore, so the
 * app owner can see how many people use the app, how many WORD centers each
 * watches, how many slots were caught and at what times.
 *
 * Stores no PKK, PESEL, login or password — only the account id, e-mail (already
 * held for the account), platform and activity facts. Only the owner's account
 * can read these collections (see firestore.rules). Inert until Firebase is
 * configured and the user is signed in; every call is best-effort.
 */
object Stats {
    const val USERS = "stats_users"
    const val EVENTS = "stats_events"

    private fun db(): FirebaseFirestore? {
        if (!Account.configured || Account.user == null) return null
        return runCatching { FirebaseFirestore.getInstance() }.getOrNull()
    }

    private fun uid(): String? = Account.user?.uid

    /** Records the account the first time it is seen, with its e-mail and platform. */
    fun register() {
        val db = db() ?: return
        val uid = uid() ?: return
        val data = hashMapOf<String, Any?>(
            "uid" to uid,
            "email" to (Account.user?.email ?: ""),
            "platform" to "android",
            "appVersion" to BuildConfig.VERSION_NAME,
            "createdAt" to Account.user?.metadata?.creationTimestamp,
            "lastActiveAt" to System.currentTimeMillis(),
        )
        runCatching { db.collection(USERS).document(uid).set(data, SetOptions.merge()) }

    }

    /** Updates the profile with the current settings and monitoring state. */
    fun profile(config: MonitorConfig?, monitoring: Boolean) {
        val db = db() ?: return
        val uid = uid() ?: return
        val data = hashMapOf<String, Any?>(
            "lastActiveAt" to System.currentTimeMillis(),
            "monitoringEnabled" to monitoring,
        )
        if (config != null) {
            data["watchedCenters"] = config.organizationIds.distinct()
            data["watchedCount"] = config.organizationIds.distinct().size
            data["category"] = config.category
            data["examTypes"] = config.examTypes.map { it.apiName }
        }
        runCatching { db.collection(USERS).document(uid).set(data, SetOptions.merge()) }
    }

    /** Own, verified earlier slots: bump the counter and log each one with its time. */
    fun caught(slots: List<Slot>, current: java.time.LocalDate?) {
        val db = db() ?: return
        val uid = uid() ?: return
        if (slots.isEmpty()) return
        runCatching {
            db.collection(USERS).document(uid).set(
                hashMapOf<String, Any?>("caughtTotal" to FieldValue.increment(slots.size.toLong()), "lastCaughtAt" to System.currentTimeMillis()),
                SetOptions.merge(),
            )
        }
        slots.forEach { event("caught", it, it.gain(current)) }
    }

    /** Slots surfaced from the shared pool (unverified): counted separately. */
    fun poolHit(count: Int) {
        val db = db() ?: return
        val uid = uid() ?: return
        if (count <= 0) return
        runCatching {
            db.collection(USERS).document(uid).set(
                hashMapOf<String, Any?>("poolHitsTotal" to FieldValue.increment(count.toLong())),
                SetOptions.merge(),
            )
        }
    }

    fun status(code: String) {
        val user = uid() ?: return
        val data = mapOf("checkStatus" to code, "checkedAt" to System.currentTimeMillis())
        db()?.collection(USERS)?.document(user)?.set(data, SetOptions.merge())
        if (code in listOf("NETWORK_ERROR", "UNEXPECTED")) event(code)
    }

    fun event(type: String, slot: Slot? = null, gain: Int? = null, waitSeconds: Long? = null) {
        val db = db() ?: return
        val uid = uid() ?: return
        val data = hashMapOf<String, Any?>(
            "uid" to uid,
            "type" to type,
            "ts" to System.currentTimeMillis(),
        )
        if (slot != null) {
            if (waitSeconds != null) data["waitSeconds"] = waitSeconds
            if (gain != null) data["gain"] = gain
            data["wordId"] = slot.wordId
            data["examType"] = slot.examType.apiName
            data["slotDateTime"] = slot.dateTime.toString()
        }
        runCatching { db.collection(EVENTS).add(data) }
    }
}
