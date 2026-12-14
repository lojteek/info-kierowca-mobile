package io.github.lojteek.ikmobile

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.QuerySnapshot
import io.github.lojteek.ikmobile.core.Api
import io.github.lojteek.ikmobile.core.ExamType
import io.github.lojteek.ikmobile.core.MonitorConfig
import io.github.lojteek.ikmobile.core.PooledSlot
import io.github.lojteek.ikmobile.core.SharedPool
import io.github.lojteek.ikmobile.core.Slot
import io.github.lojteek.ikmobile.core.parseApiDateTime
import java.time.LocalDate

/**
 * Shared observation pool (Cloud Firestore).
 *
 * Devices publish only facts about free slots — center, category, exam type,
 * date-time, free places and when they were last seen — so everyone watching the
 * same WORD learns about a slot between their own (rate-limited) searches. No
 * session, cookie, PKK or PESEL ever leaves the device, and info-kierowca.pl is
 * not queried any more often because of the pool.
 *
 * Inert until the build carries a Firebase configuration ([Account.configured]);
 * every call is best-effort and never throws into the caller.
 */
object Pool {
    val enabled: Boolean get() = Account.configured

    private fun db(): FirebaseFirestore? = if (enabled) runCatching { FirebaseFirestore.getInstance() }.getOrNull() else null

    /** Publishes what this device just observed. Best-effort; failures are ignored. */
    fun publish(slots: List<Slot>, category: Int) {
        val db = db() ?: return
        val now = System.currentTimeMillis()
        for (slot in slots) {
            val data = hashMapOf<String, Any?>(
                "wordId" to slot.wordId,
                "wordName" to slot.wordName,
                "category" to category,
                "examType" to slot.examType.apiName,
                "dateTime" to slot.dateTime.toString(),
                "places" to slot.places,
                "lastSeen" to now,
            )
            runCatching { db.collection(Api.POOL_COLLECTION).document(SharedPool.docId(slot, category)).set(data) }
        }
    }

    /**
     * Listens for pooled slots matching [config] and reports the fresh ones on
     * every change. Returns a registration to [ListenerRegistration.remove] when
     * monitoring stops, or null when the pool is off or cannot start.
     */
    fun listen(config: MonitorConfig, onSlots: (List<Slot>) -> Unit): ListenerRegistration? {
        val db = db() ?: return null
        val centers = config.organizationIds.distinct().take(10)
        if (centers.isEmpty()) return null
        return runCatching {
            db.collection(Api.POOL_COLLECTION)
                .whereEqualTo("category", config.category)
                .whereIn("wordId", centers)
                .addSnapshotListener { snap: QuerySnapshot?, _: FirebaseFirestoreException? ->
                    if (snap == null) return@addSnapshotListener
                    val pooled = snap.documents.mapNotNull { doc ->
                        val type = ExamType.fromApi(doc.getString("examType")) ?: return@mapNotNull null
                        val dt = parseApiDateTime(doc.getString("dateTime")) ?: return@mapNotNull null
                        val slot = Slot(
                            wordId = (doc.getLong("wordId") ?: return@mapNotNull null).toInt(),
                            wordName = doc.getString("wordName") ?: "",
                            examType = type,
                            dateTime = dt,
                            places = doc.getLong("places")?.toInt(),
                            examId = null,
                        )
                        PooledSlot(slot, (doc.getLong("category") ?: return@mapNotNull null).toInt(), doc.getLong("lastSeen") ?: 0L)
                    }
                    val fresh = SharedPool.freshSlots(
                        pooled, config, LocalDate.now(),
                        System.currentTimeMillis(), Api.POOL_FRESHNESS_SECONDS * 1000,
                    )
                    onSlots(fresh)
                }
        }.getOrNull()
    }
}
