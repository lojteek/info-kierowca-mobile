import Combine
import FirebaseAuth
import Foundation
import IKCore
import RevenueCat

/// Paid access: "9,99 zł za 14 dni", an App Store non-renewing subscription,
/// verified by RevenueCat. Purchases follow the PrawkoRadar account
/// (RevenueCat app user id = Firebase uid), so they also show up on Android.
@MainActor
final class Billing: ObservableObject {
    static let shared = Billing()

    /// Formatted store price, e.g. "9,99 zł", once loaded.
    @Published private(set) var price: String?
    private var package: Package?

    /// RevenueCat public key from Info.plist (set through ios/Config/Secrets.xcconfig).
    static var apiKey: String {
        (Bundle.main.object(forInfoDictionaryKey: "RevenueCatKey") as? String ?? "").trimmingCharacters(in: .whitespaces)
    }

    static var configured: Bool { !apiKey.isEmpty }

    static func configure(uid: String?) {
        guard configured, !Purchases.isConfigured else { return }
        Purchases.configure(withAPIKey: apiKey, appUserID: uid)
    }

    /// End of paid access from the App Store / Google Play purchases.
    static func accessUntil(_ info: CustomerInfo) -> Date? {
        Access.entitlement(created: Account.shared.user?.metadata.creationDate,
                           purchases: info.nonSubscriptions.map { ($0.productIdentifier, $0.purchaseDate) })
    }

    func refresh() async {
        guard Self.configured, Purchases.isConfigured else { return }
        if let info = try? await Purchases.shared.customerInfo() { save(info) }
        if price == nil { _ = try? await loadPackage() }
    }

    func signedIn(uid: String) async {
        guard Self.configured else { return }
        if !Purchases.isConfigured { Self.configure(uid: uid) }
        if let result = try? await Purchases.shared.logIn(uid) { save(result.customerInfo) }
    }

    func signedOut() async {
        AppModel.shared.state.accessUntil = nil
        guard Self.configured, Purchases.isConfigured, !Purchases.shared.isAnonymous else { return }
        _ = try? await Purchases.shared.logOut()
    }

    private func save(_ info: CustomerInfo) {
        guard !AppModel.shared.isDemo,
              !Account.configured || Account.shared.user?.uid == Purchases.shared.appUserID else { return }
        AppModel.shared.state.accessUntil = Self.accessUntil(info)
    }

    private func loadPackage() async throws -> Package {
        if let package { return package }
        let offerings = try await Purchases.shared.offerings()
        let packages = offerings.current?.availablePackages ?? []
        guard let found = packages.first(where: { $0.storeProduct.productIdentifier == Access.productId }) else {
            throw BillingError.unavailable
        }
        package = found
        price = found.storeProduct.localizedPriceString
        return found
    }

    /// Buys 14 days. Returns false when the user cancelled.
    func buy() async throws -> Bool {
        guard Self.configured, Purchases.isConfigured else { throw BillingError.notConfigured }
        let result = try await Purchases.shared.purchase(package: try await loadPackage())
        if result.userCancelled { return false }
        save(result.customerInfo)
        return true
    }

    func restore() async throws {
        guard Self.configured, Purchases.isConfigured else { throw BillingError.notConfigured }
        save(try await Purchases.shared.restorePurchases())
    }
}

enum BillingError: LocalizedError {
    case notConfigured, unavailable

    var errorDescription: String? {
        switch self {
        case .notConfigured: return "Płatności nie są jeszcze skonfigurowane w tej wersji aplikacji."
        case .unavailable: return "Produkt nie jest jeszcze dostępny w App Store."
        }
    }
}
