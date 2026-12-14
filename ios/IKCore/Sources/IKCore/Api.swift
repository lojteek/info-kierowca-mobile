import Foundation

/// Endpoints and limits of info-kierowca.pl, as used by the site's own web app.
/// The API is undocumented and may change at any time.
public enum Api {
    public static let base = "https://info-kierowca.pl"
    /// A PKK number (Profil Kandydata na Kierowcę) always has 20 digits.
    public static let pkkLength = 20

    /// Shared observation pool (Firestore): collection name and how long a pooled slot stays relevant.
    public static let poolCollection = "slot_pool"
    public static let poolFreshnessSeconds: TimeInterval = 1200
    public static let loginURL = URL(string: "\(base)/login")!
    public static let reservationURL = URL(string: "\(base)/reservation")!
    public static let refreshURL = URL(string: "\(base)/bknd/auth/api/v1/jwt/refresh")!
    public static let multiCenterSearchURL = URL(string: "\(base)/bknd/exam/api/v1/Schedules/user/MultipleCentersExams")!
    public static let oneCenterSearchURL = URL(string: "\(base)/bknd/exam/api/v1/Schedules/user/OneCenterExam")!
    // Use the same profiles as the exam booking form. The status service is separate.
    public static let pkkProfilesURL = URL(string: "\(base)/bknd/exam/api/v1/pkk/get_profiles_for_reservation")!
    public static let pkkStatusURL = URL(string: "\(base)/bknd/status/api/v1/pkk/get_profiles")!

    /// Cookies that together make up a logged-in session.
    public static let sessionCookies: Set<String> = ["__Secure-PUDOJT", "__Secure-PUDOJTMD", "__Host-Http-PUDO-DeviceId"]
    public static let accessTokenCookie = "__Secure-PUDOJT"

    /// The multi-center search rejects anything but exactly five center ids.
    public static let searchOrgIdCount = 5
    /// How many WORD centers a user can watch at once (keeps the list clear).
    public static let maxWatchedCenters = 3
    /// How many of the nearest found slots the app surfaces and notifies about.
    public static let shownSlots = 3
    /// The site lets you search from two days ahead at the earliest.
    public static let searchStartMinDaysAhead = 2

    /// Observed absolute lifetime of one login, independent of token refreshes.
    public static let sessionLifetime: TimeInterval = 3600
    public static let sessionWarningLead: TimeInterval = 5 * 60

    /// About 10 searches per hour are allowed; going over can earn a ban of several hours.
    public static let rateLimitMaxSearches = 10
    public static let rateLimitWindow: TimeInterval = 3600
    public static let rateLimitSafety: TimeInterval = 5

    /// 6 minutes = exactly 10 searches per hour, the most the site allows.
    public static let defaultPollInterval = 360
    public static let minPollInterval = 360
    public static let maxPollInterval = 1800

    public static func isOwnHost(_ host: String?) -> Bool {
        let h = (host ?? "").lowercased()
        return h == "info-kierowca.pl" || h.hasSuffix(".info-kierowca.pl")
    }
}
