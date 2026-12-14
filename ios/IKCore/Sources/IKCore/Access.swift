import Foundation

/// Paid access: one purchase = `days` days of monitoring, without auto-renewal.
/// Buying again while access is still active adds the days on top.
public enum Access {
    /// Same product id in App Store and Google Play (and in RevenueCat).
    public static let productId = "prawkoradar_30_dni"
    public static let days = 30
    public static let priceLabel = "20 zł"

    /// End of paid access from purchase dates of `productId`, or nil if none.
    public static func until(purchases: [Date], days: Int = Access.days) -> Date? {
        var end: Date?
        for t in purchases.sorted() {
            let start = max(end ?? t, t)
            end = start.addingTimeInterval(TimeInterval(days) * 86400)
        }
        return end
    }

    public static func isActive(_ until: Date?, now: Date = Date()) -> Bool {
        guard let until else { return false }
        return until > now
    }

    /// Whole days left, rounded up.
    public static func daysLeft(_ until: Date?, now: Date = Date()) -> Int {
        guard let until, until > now else { return 0 }
        return Int((until.timeIntervalSince(now) / 86400).rounded(.up))
    }

    /// Polish plural for days: 1 dzień, 2 dni.
    public static func daysLabel(_ n: Int) -> String { n == 1 ? "1 dzień" : "\(n) dni" }
}
