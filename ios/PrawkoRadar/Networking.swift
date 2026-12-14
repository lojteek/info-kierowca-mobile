import Foundation
import IKCore
import Security
import WebKit

/// The cookies of the in-app browser, shared with API calls: a login in the web view
/// is the poller's session, and token refreshes made here keep the browser logged in.
@MainActor
enum CookieJar {
    private(set) static var generation = 0

    static func invalidate() { generation += 1 }

    static func clearAccountData() async {
        await WKWebsiteDataStore.default().removeData(ofTypes: WKWebsiteDataStore.allWebsiteDataTypes(), modifiedSince: .distantPast)
    }

    static var store: WKHTTPCookieStore { WKWebsiteDataStore.default().httpCookieStore }

    private static func domainMatches(_ cookie: HTTPCookie, host: String) -> Bool {
        let domain = cookie.domain.hasPrefix(".") ? String(cookie.domain.dropFirst()) : cookie.domain
        return host == domain.lowercased() || host.hasSuffix("." + domain.lowercased())
    }

    static func cookies(for url: URL) async -> [HTTPCookie] {
        let host = (url.host ?? "").lowercased()
        let path = url.path.isEmpty ? "/" : url.path
        let now = Date()
        let matching = await store.allCookies().filter {
            domainMatches($0, host: host) && path.hasPrefix($0.path) && ($0.expiresDate ?? .distantFuture) > now
        }
        // One value per name, like the browser's most specific match: duplicate names
        // (e.g. an old token next to a refreshed one) make the server reject the request.
        var byName: [String: HTTPCookie] = [:]
        for c in matching {
            if let other = byName[c.name], other.path.count > c.path.count { continue }
            byName[c.name] = c
        }
        return Array(byName.values)
    }

    static func sessionCookies() async -> [String: String] {
        var out: [String: String] = [:]
        for c in await cookies(for: URL(string: Api.base + "/")!) { out[c.name] = c.value }
        return out
    }

    static func hasSession() async -> Bool {
        let c = await sessionCookies()
        return Api.sessionCookies.allSatisfy { !(c[$0] ?? "").isEmpty }
    }

    static func accept(_ response: HTTPURLResponse, for url: URL) async {
        let current = generation
        // Only ever accept cookies from info-kierowca.pl itself.
        guard Api.isOwnHost(response.url?.host ?? url.host),
              let fields = response.allHeaderFields as? [String: String] else { return }
        let now = Date()
        // Resolve against the site root: a Set-Cookie without Path would otherwise be
        // stored for the API path only (e.g. /bknd/auth/api/v1/jwt), and the other
        // calls would keep sending the old, revoked token.
        let root = URL(string: Api.base + "/")!
        let existing = await store.allCookies().filter { domainMatches($0, host: "info-kierowca.pl") }
        for parsed in HTTPCookie.cookies(withResponseHeaderFields: fields, for: root) {
            // Replace every stored cookie of that name, whatever its path or domain spelling.
            let same = existing.filter { $0.name == parsed.name }
            for old in same { await store.deleteCookie(old) }
            if let expires = parsed.expiresDate, expires <= now { continue }
            var props = parsed.properties ?? [:]
            if let browserCookie = same.first(where: { $0.path == "/" }) ?? same.first {
                props[.domain] = browserCookie.domain
                props[.path] = browserCookie.path
            }
            guard current == generation else { return }
            if let cookie = HTTPCookie(properties: props) { await store.setCookie(cookie) }
        }
    }

    /// Repairs sessions saved by older versions, which stored refreshed tokens for the
    /// API path only: keeps one cookie per name (the one expiring last, i.e. the newest),
    /// for the whole site.
    static func repairCookies() async {
        let current = generation
        let all = await store.allCookies().filter { domainMatches($0, host: "info-kierowca.pl") }
        for (_, group) in Dictionary(grouping: all, by: \.name) where group.contains(where: { $0.path.hasPrefix("/bknd") }) {
            let newest = group.max { ($0.expiresDate ?? .distantPast, $0.path.count) < ($1.expiresDate ?? .distantPast, $1.path.count) }!
            let root = group.first { $0.path == "/" } ?? newest
            for c in group { await store.deleteCookie(c) }
            var props = newest.properties ?? [:]
            props[.path] = "/"
            props[.domain] = root.domain
            guard current == generation else { return }
            if let cookie = HTTPCookie(properties: props) { await store.setCookie(cookie) }
        }
    }

    /// Logs out locally: forgets info-kierowca.pl cookies, keeps other sites' cookies.
    static func clearSession() async {
        invalidate()
        for c in await store.allCookies() where domainMatches(c, host: "info-kierowca.pl") {
            await store.deleteCookie(c)
        }
    }
}

struct HTTPResult {
    let status: Int?
    let data: Data
    let response: HTTPURLResponse?

    func header(_ name: String) -> String? { response?.value(forHTTPHeaderField: name) }
    var text: String { String(data: data, encoding: .utf8) ?? "" }
}

private final class NoRedirects: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

@MainActor
enum HTTP {
    private static let session: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        config.httpShouldSetCookies = false
        config.httpCookieAcceptPolicy = .never
        config.timeoutIntervalForRequest = 25
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        return URLSession(configuration: config)
    }()

    static let userAgent =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"

    static func request(_ url: URL, method: String = "GET", body: Data? = nil) async -> HTTPResult {
        let generation = CookieJar.generation
        var req = URLRequest(url: url)
        req.httpMethod = method
        if url == Api.pkkProfilesURL || url == Api.pkkStatusURL { req.timeoutInterval = 10 }
        req.httpShouldHandleCookies = false
        req.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        req.setValue("application/json, text/plain, */*", forHTTPHeaderField: "Accept")
        req.setValue("pl-PL,pl;q=0.9", forHTTPHeaderField: "Accept-Language")
        req.setValue(Api.reservationURL.absoluteString, forHTTPHeaderField: "Referer")
        req.setValue(Api.base, forHTTPHeaderField: "Origin")
        let cookies = await CookieJar.cookies(for: url)
        guard generation == CookieJar.generation else { return HTTPResult(status: nil, data: Data(), response: nil) }
        if let header = HTTPCookie.requestHeaderFields(with: cookies)["Cookie"] {
            req.setValue(header, forHTTPHeaderField: "Cookie")
        }
        if let body {
            req.httpBody = body
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        do {
            let (data, response) = try await session.data(for: req, delegate: NoRedirects())
            guard let http = response as? HTTPURLResponse else { return HTTPResult(status: nil, data: data, response: nil) }
            guard generation == CookieJar.generation else { return HTTPResult(status: nil, data: Data(), response: nil) }
            await CookieJar.accept(http, for: url)
            return HTTPResult(status: http.statusCode, data: data, response: http)
        } catch {
            return HTTPResult(status: nil, data: Data(error.localizedDescription.utf8), response: nil)
        }
    }
}

/// Profil Zaufany login and password, in the Keychain of this device only.
enum Keychain {
    struct Credentials: Codable {
        let username: String
        let password: String
    }

    private static let base: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "io.github.lojteek.prawkoradar.profil-zaufany",
        kSecAttrAccount as String: "credentials",
    ]

    @discardableResult
    static func save(_ credentials: Credentials) -> Bool {
        guard let data = try? JSONEncoder().encode(credentials) else { return false }
        SecItemDelete(base as CFDictionary)
        var item = base
        item[kSecValueData as String] = data
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        return SecItemAdd(item as CFDictionary, nil) == errSecSuccess
    }

    static func load() -> Credentials? {
        var query = base
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: AnyObject?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess, let data = result as? Data else { return nil }
        return try? JSONDecoder().decode(Credentials.self, from: data)
    }

    static func delete() { SecItemDelete(base as CFDictionary) }

    static var hasCredentials: Bool { load() != nil }
}
