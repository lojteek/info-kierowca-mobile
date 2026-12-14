import IKCore
import SwiftUI
import UIKit
import WebKit

/// Owns one WKWebView (sharing the app's cookie store) and lets the Profil
/// Zaufany login drive it.
@MainActor
final class WebController: NSObject, ObservableObject, WKNavigationDelegate, WKUIDelegate, AuthBrowser {
    let webView: WKWebView
    @Published var isLoading = false
    var isClosed = false
    var onNavigation: ((String?) -> Void)?

    override init() {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default()
        webView = WKWebView(frame: .zero, configuration: config)
        super.init()
        webView.navigationDelegate = self
        webView.uiDelegate = self
        webView.allowsBackForwardNavigationGestures = true
    }

    func load(_ url: URL) { webView.load(URLRequest(url: url)) }

    // MARK: AuthBrowser

    func currentURL() async -> String? { webView.url?.absoluteString }

    func navigate(_ url: URL) async { load(url) }

    func call(_ function: String, _ args: [String]) async -> String? {
        let script = "(\(function.trimmingCharacters(in: .whitespacesAndNewlines)))(\(args.joined(separator: ",")))"
        return await withCheckedContinuation { (continuation: CheckedContinuation<String?, Never>) in
            webView.evaluateJavaScript(script) { result, _ in
                continuation.resume(returning: result as? String)
            }
        }
    }

    func sessionCookies() async -> [String: String] { await CookieJar.sessionCookies() }

    // MARK: Navigation

    func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction,
                 decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard let url = navigationAction.request.url, let scheme = url.scheme?.lowercased() else {
            decisionHandler(.allow)
            return
        }
        // mObywatel and other apps are opened through their own links.
        if !["http", "https", "about", "blob", "data"].contains(scheme) {
            UIApplication.shared.open(url)
            decisionHandler(.cancel)
            return
        }
        decisionHandler(.allow)
    }

    func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
        isLoading = true
        onNavigation?(webView.url?.absoluteString)
    }

    func webView(_ webView: WKWebView, didCommit navigation: WKNavigation!) {
        onNavigation?(webView.url?.absoluteString)
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) { isLoading = false }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) { isLoading = false }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        isLoading = false
    }

    /// Links that want a new window open in the same view.
    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration,
                 for navigationAction: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        if navigationAction.targetFrame == nil { webView.load(navigationAction.request) }
        return nil
    }
}

struct WebContainer: UIViewRepresentable {
    let webView: WKWebView

    func makeUIView(context: Context) -> WKWebView { webView }
    func updateUIView(_ uiView: WKWebView, context: Context) {}
}

/// Login to info-kierowca.pl through login.gov.pl. Closes itself once the session works.
struct LoginView: View {
    let autoStart: Bool

    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @StateObject private var web = WebController()
    @State private var status = "Zaloguj się przez login.gov.pl (Profil Zaufany lub mObywatel). Po zalogowaniu okno zamknie się samo."
    @State private var startToken: String?
    @State private var sawAuthPage = false
    @State private var finished = false
    @State private var autoRunning = false

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                VStack(alignment: .leading, spacing: 12) {
                    HStack(alignment: .top, spacing: 12) {
                        IconBadge(systemName: autoRunning ? "person.badge.key.fill" : "lock.shield.fill",
                                  color: autoRunning ? Theme.indigo : Theme.blue, size: 36)
                        Text(status)
                            .font(.subheadline)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    if Keychain.hasCredentials || model.isDemo {
                        Button {
                            startAutoLogin()
                        } label: {
                            Label("Zaloguj automatycznie (Profil Zaufany)", systemImage: "person.badge.key.fill")
                                .font(.subheadline.weight(.semibold))
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .foregroundStyle(.white)
                                .background(
                                    LinearGradient(colors: [Theme.blue, Theme.indigo], startPoint: .leading, endPoint: .trailing),
                                    in: Capsule()
                                )
                        }
                        .buttonStyle(PressableStyle())
                        .disabled(autoRunning || model.isDemo)
                    }
                }
                .card(padding: 14)
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .background(Theme.background)
                if web.isLoading { ProgressView().progressViewStyle(.linear) }
                WebContainer(webView: web.webView)
            }
            .navigationTitle("Logowanie")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Zamknij") { dismiss() } }
                ToolbarItem(placement: .primaryAction) {
                    Button { web.load(Api.loginURL) } label: { Image(systemName: "arrow.clockwise") }
                }
            }
        }
        .task { await run() }
        .onDisappear { web.isClosed = true }
    }

    private func run() async {
        startToken = await CookieJar.sessionCookies()[Api.accessTokenCookie]
        web.onNavigation = { url in
            if AuthUrls.isAllowedAuthPage(url) && !AuthUrls.isInfoKierowca(url) { sawAuthPage = true }
        }
        web.load(Api.loginURL)
        if autoStart && Keychain.hasCredentials { startAutoLogin() }
        while !Task.isCancelled && !finished {
            try? await Task.sleep(nanoseconds: 1_500_000_000)
            await pollLogin()
        }
    }

    /// Cookies look fresh: confirm with the API, then close.
    private func pollLogin() async {
        let cookies = await CookieJar.sessionCookies()
        let complete = Api.sessionCookies.allSatisfy { !(cookies[$0] ?? "").isEmpty }
        let token = cookies[Api.accessTokenCookie]
        // A token refresh alone must not count as a login.
        let fresh = token != startToken && (startToken == nil || sawAuthPage)
        guard complete, fresh, Api.isOwnHost(web.webView.url?.host) else { return }
        status = "Sprawdzam sesję…"
        let refresh = await HTTP.request(Api.refreshURL)
        guard refresh.status == 200 || refresh.status == 204 else {
            startToken = await CookieJar.sessionCookies()[Api.accessTokenCookie]
            status = "Sesja jeszcze nieaktywna, czekam…"
            return
        }
        let profiles = await PkkFetcher.fetchAll()
        guard !Task.isCancelled, !web.isClosed, !model.clearingAccount else { return }
        finished = true
        web.isClosed = true
        model.onLoginSuccess(profiles: profiles)
        dismiss()
    }

    private func startAutoLogin() {
        guard !autoRunning, let credentials = Keychain.load() else { return }
        autoRunning = true
        status = "Loguję automatycznie…"
        Task { @MainActor in
            let login = ProfilZaufanyLogin(
                browser: web, username: credentials.username, password: credentials.password,
                onCodeNeeded: {
                    status = "Dotknij pola kodu na stronie — iOS podpowie kod z SMS-a nad klawiaturą („Z Wiadomości”). Potem zatwierdź."
                },
                isCancelled: { web.isClosed || finished }
            )
            do {
                _ = try await login.authenticate()
            } catch let failure as AuthFailure {
                if !finished && failure.reason != "cancelled" && failure.reason != "browser_closed" {
                    status = "\(ProfilZaufanyLogin.describe(failure.reason)). Możesz dokończyć ręcznie."
                }
            } catch {}
            autoRunning = false
        }
    }
}

/// The reservation page, already logged in.
struct BrowserView: View {
    let url: URL

    @Environment(\.dismiss) private var dismiss
    @StateObject private var web = WebController()

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if web.isLoading { ProgressView().progressViewStyle(.linear) }
                WebContainer(webView: web.webView)
            }
            .navigationTitle("info-kierowca.pl")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Zamknij") { dismiss() } }
                ToolbarItemGroup(placement: .bottomBar) {
                    Button { web.webView.goBack() } label: { Image(systemName: "chevron.backward") }
                    Spacer()
                    Button { web.webView.reload() } label: { Image(systemName: "arrow.clockwise") }
                    Spacer()
                    Button { UIApplication.shared.open(web.webView.url ?? url) } label: { Image(systemName: "safari") }
                }
            }
        }
        .onAppear { if web.webView.url == nil { web.load(url) } }
    }
}

/// Runs a GET from inside a hidden web view on info-kierowca.pl, the way the
/// site itself calls its API: browser cookies, same origin. Used when a direct
/// request is refused.
@MainActor
enum PageFetch {
    static func get(_ url: URL) async -> HTTPResult {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default()
        let web = WKWebView(frame: CGRect(x: 0, y: 0, width: 390, height: 800), configuration: config)
        web.customUserAgent = HTTP.userAgent
        web.load(URLRequest(url: Api.reservationURL))
        let deadline = Date().addingTimeInterval(20)
        try? await Task.sleep(nanoseconds: 500_000_000)
        while web.isLoading && Date() < deadline { try? await Task.sleep(nanoseconds: 250_000_000) }
        do {
            let value = try await web.callAsyncJavaScript(
                """
                const r = await fetch(path, { credentials: 'include', headers: { 'Accept': 'application/json, text/plain, */*' } });
                return [r.status, await r.text()];
                """,
                arguments: ["path": url.path], in: nil, contentWorld: .defaultClient)
            if let pair = value as? [Any], let status = pair.first as? NSNumber, let text = pair.last as? String {
                return HTTPResult(status: status.intValue, data: Data(text.utf8), response: nil)
            }
            return HTTPResult(status: nil, data: Data("pusta odpowiedź strony".utf8), response: nil)
        } catch {
            return HTTPResult(status: nil, data: Data(error.localizedDescription.utf8), response: nil)
        }
    }
}
