import AuthenticationServices
import CryptoKit
import FirebaseAuth
import FirebaseCore
import GoogleSignIn
import SwiftUI
import UIKit

/// PrawkoRadar account (Firebase Authentication): e-mail and password, Google
/// and Apple. Unrelated to the info-kierowca.pl login.
@MainActor
final class Account: ObservableObject {
    static let shared = Account()

    @Published private(set) var user: FirebaseAuth.User?
    private var listener: AuthStateDidChangeListenerHandle?

    /// Accounts are on when GoogleService-Info.plist is in the app.
    static var configured: Bool { FirebaseApp.app() != nil }

    static func configure() {
        guard FirebaseApp.app() == nil,
              Bundle.main.path(forResource: "GoogleService-Info", ofType: "plist") != nil else { return }
        FirebaseApp.configure()
    }

    private init() {
        guard Self.configured else { return }
        user = Auth.auth().currentUser
        AppModel.shared.bindAccount(user?.uid, restoring: true)
        listener = Auth.auth().addStateDidChangeListener { [weak self] auth, _ in
            Task { @MainActor in
                let current = auth.currentUser
                AppModel.shared.bindAccount(current?.uid)
                self?.user = current
            }
        }
    }

    var googleAvailable: Bool { Self.configured && FirebaseApp.app()?.options.clientID != nil }

    var displayName: String {
        guard let user else { return "" }
        if let email = user.email, !email.isEmpty { return email }
        if let name = user.displayName, !name.isEmpty { return name }
        return "Konto PrawkoRadar"
    }

    var providerLabel: String {
        let ids = user?.providerData.map(\.providerID) ?? []
        if ids.contains("google.com") { return "Google" }
        if ids.contains("apple.com") { return "Apple" }
        return "e-mail i hasło"
    }

    // MARK: E-mail

    func signIn(email: String, password: String) async throws {
        let result = try await Auth.auth().signIn(withEmail: email.trimmed, password: password)
        await Billing.shared.signedIn(uid: result.user.uid)
    }

    func register(email: String, password: String) async throws {
        let result = try await Auth.auth().createUser(withEmail: email.trimmed, password: password)
        try? await result.user.sendEmailVerification()
        await Billing.shared.signedIn(uid: result.user.uid)
    }

    func resetPassword(email: String) async throws {
        try await Auth.auth().sendPasswordReset(withEmail: email.trimmed)
    }

    // MARK: Google

    func signInWithGoogle() async throws {
        guard let clientID = FirebaseApp.app()?.options.clientID else { throw AccountError.notConfigured }
        guard let root = Self.rootViewController() else { throw AccountError.noWindow }
        GIDSignIn.sharedInstance.configuration = GIDConfiguration(clientID: clientID)
        let result = try await GIDSignIn.sharedInstance.signIn(withPresenting: root)
        guard let idToken = result.user.idToken?.tokenString else { throw AccountError.noToken }
        let credential = GoogleAuthProvider.credential(withIDToken: idToken, accessToken: result.user.accessToken.tokenString)
        let auth = try await Auth.auth().signIn(with: credential)
        await Billing.shared.signedIn(uid: auth.user.uid)
    }

    // MARK: Apple

    private var nonce = ""

    /// For SignInWithAppleButton's onRequest.
    func prepare(_ request: ASAuthorizationAppleIDRequest) {
        nonce = Self.randomNonce()
        request.requestedScopes = [.email, .fullName]
        request.nonce = Self.sha256(nonce)
    }

    /// For SignInWithAppleButton's onCompletion.
    func complete(_ result: Result<ASAuthorization, Error>) async throws {
        let authorization = try result.get()
        guard let apple = authorization.credential as? ASAuthorizationAppleIDCredential,
              let tokenData = apple.identityToken, let token = String(data: tokenData, encoding: .utf8) else {
            throw AccountError.noToken
        }
        let credential = OAuthProvider.appleCredential(withIDToken: token, rawNonce: nonce, fullName: apple.fullName)
        let auth = try await Auth.auth().signIn(with: credential)
        await Billing.shared.signedIn(uid: auth.user.uid)
    }

    // MARK: Sign out, delete

    func signOut() async throws {
        guard Self.configured else { return }
        if AppModel.shared.state.monitoring { AppModel.shared.stopMonitoring() }
        try Auth.auth().signOut()
        AppModel.shared.bindAccount(nil)
        user = nil
        GIDSignIn.sharedInstance.signOut()
        await Billing.shared.signedOut()
    }

    /// Deletes the account. With Apple, signs in with Apple again first and
    /// revokes the Apple token, as Apple requires.
    func delete() async throws {
        guard let user else { return }
        if providerLabel == "Apple" {
            let code = try await AppleReauth().run(nonce: Self.sha256(nonce))
            try await Auth.auth().revokeToken(withAuthorizationCode: code)
        }
        try await user.delete()
        AppModel.shared.bindAccount(nil)
        self.user = nil
        GIDSignIn.sharedInstance.signOut()
        await Billing.shared.signedOut()
    }

    // MARK: Helpers

    static func rootViewController() -> UIViewController? {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        var top = scene?.windows.first { $0.isKeyWindow }?.rootViewController
        while let presented = top?.presentedViewController { top = presented }
        return top
    }

    private static func randomNonce(length: Int = 32) -> String {
        let charset = Array("0123456789ABCDEFGHIJKLMNOPQRSTUVXYZabcdefghijklmnopqrstuvwxyz-._")
        var bytes = [UInt8](repeating: 0, count: length)
        _ = SecRandomCopyBytes(kSecRandomDefault, length, &bytes)
        return String(bytes.map { charset[Int($0) % charset.count] })
    }

    private static func sha256(_ input: String) -> String {
        SHA256.hash(data: Data(input.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    /// Firebase and Google errors in plain Polish; nil when the user cancelled.
    static func message(_ error: Error) -> String? {
        let ns = error as NSError
        if ns.domain == ASAuthorizationError.errorDomain, ns.code == ASAuthorizationError.canceled.rawValue { return nil }
        if ns.domain == GIDSignInError.errorDomain, ns.code == GIDSignInError.Code.canceled.rawValue { return nil }
        if let e = error as? AccountError { return e.text }
        switch AuthErrorCode(rawValue: ns.code) {
        case .invalidEmail: return "Nieprawidłowy adres e-mail."
        case .wrongPassword, .invalidCredential: return "Nieprawidłowy e-mail lub hasło."
        case .userNotFound: return "Nie ma takiego konta."
        case .userDisabled: return "To konto zostało wyłączone."
        case .emailAlreadyInUse, .accountExistsWithDifferentCredential:
            return "To konto już istnieje. Zaloguj się albo użyj innej metody (np. Google)."
        case .weakPassword: return "Hasło jest za słabe — użyj co najmniej 6 znaków."
        case .requiresRecentLogin: return "Ze względów bezpieczeństwa zaloguj się ponownie i spróbuj jeszcze raz."
        case .networkError: return "Brak połączenia z internetem."
        case .tooManyRequests: return "Za dużo prób. Spróbuj ponownie za kilka minut."
        default: return "Nie udało się: \(error.localizedDescription)"
        }
    }
}

enum AccountError: Error {
    case notConfigured, noWindow, noToken

    var text: String {
        switch self {
        case .notConfigured: return "Konta nie są jeszcze skonfigurowane w tej wersji aplikacji."
        case .noWindow: return "Nie udało się otworzyć logowania."
        case .noToken: return "Nie udało się odczytać danych logowania."
        }
    }
}

/// One-off Sign in with Apple, for the authorization code needed to revoke the token.
private final class AppleReauth: NSObject, ASAuthorizationControllerDelegate, ASAuthorizationControllerPresentationContextProviding {
    private var continuation: CheckedContinuation<String, Error>?
    private var anchor = ASPresentationAnchor()
    private var controller: ASAuthorizationController?

    @MainActor
    func run(nonce: String) async throws -> String {
        anchor = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first?
            .windows.first { $0.isKeyWindow } ?? ASPresentationAnchor()
        let request = ASAuthorizationAppleIDProvider().createRequest()
        request.requestedScopes = []
        request.nonce = nonce
        let controller = ASAuthorizationController(authorizationRequests: [request])
        controller.delegate = self
        controller.presentationContextProvider = self
        self.controller = controller
        return try await withCheckedThrowingContinuation { c in
            continuation = c
            controller.performRequests()
        }
    }

    func presentationAnchor(for controller: ASAuthorizationController) -> ASPresentationAnchor { anchor }

    func authorizationController(controller: ASAuthorizationController, didCompleteWithAuthorization authorization: ASAuthorization) {
        let code = (authorization.credential as? ASAuthorizationAppleIDCredential)?.authorizationCode.flatMap { String(data: $0, encoding: .utf8) }
        if let code { continuation?.resume(returning: code) } else { continuation?.resume(throwing: AccountError.noToken) }
        continuation = nil
    }

    func authorizationController(controller: ASAuthorizationController, didCompleteWithError error: Error) {
        continuation?.resume(throwing: error)
        continuation = nil
    }
}

private extension String {
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }
}
