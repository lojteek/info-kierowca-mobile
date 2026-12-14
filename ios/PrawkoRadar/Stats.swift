import Foundation
import FirebaseAuth
import FirebaseCore
import FirebaseFirestore
import IKCore

/// Owner analytics. Writes a small per-user profile and a log of high-value
/// events (registration, monitoring on/off, caught slots) to Firestore, so the
/// app owner can see how many people use the app, how many WORD centers each
/// watches, how many slots were caught and at what times.
///
/// Stores no PKK, PESEL, login or password — only the account id, e-mail,
/// platform and activity facts. Only the owner's account can read these
/// collections (see firestore.rules). Inert until Firebase is configured and a
/// user is signed in; every call is best-effort.
enum Stats {
    static let users = "stats_users"
    static let events = "stats_events"

    private static var ready: Bool { FirebaseApp.app() != nil && Auth.auth().currentUser != nil }
    private static var db: Firestore? { ready ? Firestore.firestore() : nil }
    private static var uid: String? { Auth.auth().currentUser?.uid }

    static func register(appVersion: String) {
        guard let db, let uid else { return }
        let data: [String: Any] = [
            "uid": uid,
            "email": Auth.auth().currentUser?.email ?? "",
            "platform": "ios",
            "appVersion": appVersion,
            "createdAt": (Auth.auth().currentUser?.metadata.creationDate ?? Date()).timeIntervalSince1970 * 1000,
            "lastActiveAt": Date().timeIntervalSince1970 * 1000,
        ]
        db.collection(users).document(uid).setData(data, merge: true)

    }

    static func profile(_ config: MonitorConfig?, monitoring: Bool) {
        guard let db, let uid else { return }
        var data: [String: Any] = [
            "lastActiveAt": Date().timeIntervalSince1970 * 1000,
            "monitoringEnabled": monitoring,
        ]
        if let config {
            let centers = Array(Set(config.organizationIds))
            data["watchedCenters"] = centers
            data["watchedCount"] = centers.count
            data["category"] = config.category
            data["examTypes"] = config.examTypes.map(\.rawValue)
        }
        db.collection(users).document(uid).setData(data, merge: true)
    }

    static func caught(_ slots: [Slot], current: LocalDay?) {
        guard let db, let uid, !slots.isEmpty else { return }
        db.collection(users).document(uid).setData([
            "caughtTotal": FieldValue.increment(Int64(slots.count)),
            "lastCaughtAt": Date().timeIntervalSince1970 * 1000,
        ], merge: true)
        slots.forEach { event("caught", slot: $0, gain: $0.gain(current)) }
    }

    static func poolHit(_ count: Int) {
        guard let db, let uid, count > 0 else { return }
        db.collection(users).document(uid).setData([
            "poolHitsTotal": FieldValue.increment(Int64(count)),
        ], merge: true)
    }

    static func status(_ code: String) {
        guard let db, let uid else { return }
        db.collection(users).document(uid).setData(["checkStatus": code, "checkedAt": Date().timeIntervalSince1970 * 1000], merge: true)
        if ["networkError", "unexpected"].contains(code) { event(code) }
    }

    static func event(_ type: String, slot: Slot? = nil, gain: Int? = nil, waitSeconds: Int? = nil) {
        guard let db, let uid else { return }
        var data: [String: Any] = [
            "uid": uid,
            "type": type,
            "ts": Date().timeIntervalSince1970 * 1000,
        ]
        if let slot {
            if let waitSeconds { data["waitSeconds"] = waitSeconds }
            if let gain { data["gain"] = gain }
            data["wordId"] = slot.wordId
            data["examType"] = slot.examType.rawValue
            data["slotDateTime"] = slot.dateTime.iso
        }
        db.collection(events).addDocument(data: data)
    }
}
