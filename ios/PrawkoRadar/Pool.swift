import Foundation
import FirebaseCore
import FirebaseFirestore
import IKCore

/// Shared observation pool (Cloud Firestore).
///
/// Devices publish only facts about free slots — center, category, exam type,
/// date-time, free places and when they were last seen — so everyone watching the
/// same WORD learns about a slot between their own (rate-limited) searches. No
/// session, cookie, PKK or PESEL ever leaves the device, and info-kierowca.pl is
/// not queried any more often because of the pool.
///
/// Inert until Firebase is configured; every call is best-effort.
enum Pool {
    // Checked directly (not via Account.configured, which is main-actor isolated)
    // so the pool can be used from any context.
    static var enabled: Bool { FirebaseApp.app() != nil }

    private static var db: Firestore? { enabled ? Firestore.firestore() : nil }

    /// Publishes what this device just observed. Best-effort; failures are ignored.
    static func publish(_ slots: [Slot], category: Int) {
        guard let db else { return }
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        for slot in slots {
            let data: [String: Any] = [
                "wordId": slot.wordId,
                "wordName": slot.wordName,
                "category": category,
                "examType": slot.examType.rawValue,
                "dateTime": slot.dateTime.iso,
                "places": slot.places as Any,
                "lastSeen": now,
            ]
            db.collection(Api.poolCollection).document(SharedPool.docId(slot, category: category)).setData(data) { error in
                if error != nil { NSLog("PrawkoRadar: nie udało się zapisać terminu we wspólnej puli") }
            }
        }
    }

    /// Listens for pooled slots matching `config`, reporting the fresh ones on
    /// every change. Returns a registration to remove when monitoring stops.
    static func listen(_ config: MonitorConfig, onSlots: @escaping ([Slot]) -> Void) -> ListenerRegistration? {
        guard let db else { return nil }
        let centers = Array(Set(config.organizationIds)).prefix(10)
        guard !centers.isEmpty else { return nil }
        return db.collection(Api.poolCollection)
            .whereField("category", isEqualTo: config.category)
            .whereField("wordId", in: Array(centers))
            .addSnapshotListener { snapshot, _ in
                guard let snapshot else { return }
                let pooled: [PooledSlot] = snapshot.documents.compactMap { doc in
                    let d = doc.data()
                    guard let wordId = (d["wordId"] as? NSNumber)?.intValue,
                          let rawType = d["examType"] as? String, let type = ExamType(rawValue: rawType),
                          let iso = d["dateTime"] as? String, let dt = SlotDateTime(api: iso),
                          let category = (d["category"] as? NSNumber)?.intValue else { return nil }
                    let places = (d["places"] as? NSNumber)?.intValue
                    let lastSeen = ((d["lastSeen"] as? NSNumber)?.doubleValue ?? 0) / 1000
                    let slot = Slot(wordId: wordId, wordName: d["wordName"] as? String ?? "",
                                    examType: type, dateTime: dt, places: places, examId: nil)
                    return PooledSlot(slot: slot, category: category, lastSeen: Date(timeIntervalSince1970: lastSeen))
                }
                let fresh = SharedPool.freshSlots(pooled, config: config, today: LocalDay.today(),
                                                  now: Date(), freshness: Api.poolFreshnessSeconds)
                onSlots(fresh)
            }
    }
}
