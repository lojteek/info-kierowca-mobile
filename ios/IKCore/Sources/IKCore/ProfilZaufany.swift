import Foundation

/// A page the login can drive. Implemented in the app by a WKWebView.
@MainActor
public protocol AuthBrowser: AnyObject {
    func currentURL() async -> String?
    func navigate(_ url: URL) async
    /// Runs `(function)(args...)` in the page and returns its string result, or nil.
    func call(_ function: String, _ args: [String]) async -> String?
    /// The info-kierowca.pl cookies the browser currently holds.
    func sessionCookies() async -> [String: String]
    var isClosed: Bool { get }
}

public enum PzState: String {
    case start, openLogin, selectIdentityProvider, selectProfilZaufany, waitForCredentialForm,
         submitCredentials, waitForSmsChallenge, waitForUserCode, waitForInfoKierowcaSession, success, failed
}

public struct AuthFailure: Error, CustomStringConvertible {
    public let reason: String
    public let state: PzState
    public var description: String { "\(reason) in \(state.rawValue)" }
}

public enum AuthUrls {
    private static func parts(_ url: String?) -> (scheme: String, host: String, path: String, query: String)? {
        guard let url, let c = URLComponents(string: url), let host = c.host else { return nil }
        return ((c.scheme ?? "").lowercased(), host.lowercased(), c.path, c.query ?? "")
    }

    private static func matches(_ host: String, _ suffix: String) -> Bool { host == suffix || host.hasSuffix("." + suffix) }

    private static func httpsHost(_ url: String?, in suffixes: [String]) -> Bool {
        guard let p = parts(url), p.scheme == "https" else { return false }
        return suffixes.contains { matches(p.host, $0) }
    }

    /// Pages where Profil Zaufany credentials may be typed.
    public static func isPzOrigin(_ url: String?) -> Bool { httpsHost(url, in: ["login.gov.pl", "pz.gov.pl"]) }
    /// Pages the login chain may pass through.
    public static func isAllowedAuthPage(_ url: String?) -> Bool { httpsHost(url, in: ["gov.pl", "pwpw.pl", "info-kierowca.pl"]) }
    public static func isInfoKierowca(_ url: String?) -> Bool { httpsHost(url, in: ["info-kierowca.pl"]) }
    public static func isTransient(_ url: String?) -> Bool { url == nil || url == "" || url == "about:blank" }

    public static func isNoProfileAlert(_ url: String?) -> Bool {
        guard let p = parts(url) else { return false }
        return matches(p.host, "pz.gov.pl") && p.path == "/ui/au/alert" && p.query.contains("case=pzip-wk-login-no-profile")
    }
}

/// Page scripts. Each is a JS function expression that returns a string or null.
public enum PzScripts {
    static let username = #"#username,input[formcontrolname="login"],input[name="login"],#login,input[data-testid="username-input"] input"#
    static let password = #"#password,input[formcontrolname="password"],input[name="password"],input[data-testid="password-input"] input"#
    static let otp = #"input[data-testid="sms-code-input"],#smsInput"#

    static let visible = #"var visible=function(e){var r=e.getBoundingClientRect();var s=getComputedStyle(e);return r.width>0&&r.height>0&&s.visibility!=='hidden'&&s.display!=='none';};"#
    static let body = #"var body=(document.body&&document.body.innerText||'').toLowerCase();"#
    static let noProfile = #"if(body.indexOf('nie masz ważnego profilu zaufanego')>=0||body.indexOf('nie masz waznego profilu zaufanego')>=0)return 'no_valid_profile';"#
    static let setValue = #"var setv=function(f,v){f.focus();var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');d.set.call(f,v);f.dispatchEvent(new Event('input',{bubbles:true}));f.dispatchEvent(new Event('change',{bubbles:true}));};"#

    /// info-kierowca.pl → "Zaloguj się" → PWPW chooser → login.gov.pl tile.
    public static let selectIdentityProvider = """
    function(){\(visible)
      var cards=Array.from(document.querySelectorAll('mat-card.auth-card'));
      var gov=cards.find(function(e){var t=(e.innerText||e.textContent||'').trim().toLowerCase();return visible(e)&&t.indexOf('login.gov.pl')>=0;});
      if(gov){gov.click();return 'clicked';}
      var controls=Array.from(document.querySelectorAll('button,a,[role="button"]'));
      var login=controls.find(function(e){var t=(e.innerText||e.textContent||'').trim().toLowerCase();return visible(e)&&t.indexOf('zaloguj się')>=0;});
      if(login){login.click();}
      return null;
    }
    """

    /// Clicks exactly one visible control whose label matches: 'clicked', 'ambiguous' or 'not_found'.
    public static let clickLabel = """
    function(label){\(visible)
      var norm=function(t){return (t||'').replace(/\\s+/g,' ').trim().toLowerCase();};
      var controls=[];
      Array.from(document.querySelectorAll('button,a,[role="button"]')).forEach(function(n){
        var c=n;while(c.parentElement&&c.parentElement.matches('button,a,[role="button"]'))c=c.parentElement;
        if(visible(c)&&controls.indexOf(c)<0)controls.push(c);});
      var l=norm(label);
      var exact=controls.filter(function(e){return norm(e.innerText||e.textContent)===l;});
      var m=exact.length?exact:controls.filter(function(e){return norm(e.innerText||e.textContent).indexOf(l)>=0;});
      if(m.length===1){m[0].click();return 'clicked';}
      return m.length>1?'ambiguous':'not_found';
    }
    """

    public static let formStatus = """
    function(){\(body)\(noProfile)
      if(document.querySelector('.alertPage,[class*="alertPage"],.wkProcessUsed')||body.indexOf('został już użyty')>=0)return 'expired';
      var u=document.querySelector('\(username)');var p=document.querySelector('\(password)');
      return u&&p?'ready':null;
    }
    """

    /// Types one credential ('username' or 'password'): 'ready' or 'fields_missing'.
    public static let setCredential = """
    function(kind,value){\(setValue)
      var u=document.querySelector('\(username)');var p=document.querySelector('\(password)');
      if(!u||!p||u.disabled||p.disabled)return 'fields_missing';
      setv(kind==='username'?u:p,value);return 'ready';
    }
    """

    public static let submitCredentials = """
    function(username,password){
      var u=document.querySelector('\(username)');var p=document.querySelector('\(password)');
      if(!u||!p||u.disabled||p.disabled)return 'fields_missing';
      if(u.value!==username||p.value!==password)return 'value_mismatch';
      var form=u.form||p.form;if(u.form&&p.form&&u.form!==p.form)return 'form_mismatch';
      var root=form||document;
      var b=root.querySelector('button[data-testid="login-confirm-btn"],button[aria-label="Zaloguj się"],button[type="submit"].gds-button--primary');
      if(b&&!b.disabled)b.click();else if(form&&form.requestSubmit)form.requestSubmit();else return 'submit_missing';
      return 'submitted';
    }
    """

    public static let challengeStatus = """
    function(){\(body)\(noProfile)
      if(document.querySelector('\(otp)'))return 'sms';
      if(document.querySelector('.alertPage,[class*="alertPage"],.wkProcessUsed')||body.indexOf('został już użyty')>=0)return 'expired';
      if((body.indexOf('nieprawidł')>=0||body.indexOf('błędn')>=0)&&document.querySelector('#password,input[type="password"]'))return 'invalid_credentials';
      return null;
    }
    """

    /// Puts the cursor in the SMS code field so iOS offers the code from Messages.
    public static let focusOtp = """
    function(){var i=document.querySelector('\(otp)');if(!i)return null;i.setAttribute('autocomplete','one-time-code');i.focus();i.scrollIntoView({block:'center'});return 'focused';}
    """

    public static let userCodeStatus = """
    function(){\(body)\(noProfile)
      if(document.querySelector('\(otp)'))return null;
      if(document.querySelector('.alertPage,[class*="alertPage"],.wkProcessUsed'))return 'expired';
      return null;
    }
    """
}

/// Quotes a string as a JavaScript string literal.
public func jsString(_ value: String) -> String {
    var out = "\""
    for scalar in value.unicodeScalars {
        switch scalar {
        case "\\": out += "\\\\"
        case "\"": out += "\\\""
        case "\n": out += "\\n"
        case "\r": out += "\\r"
        case "\t": out += "\\t"
        case "<": out += "\\u003c"
        case "\u{2028}": out += "\\u2028"
        case "\u{2029}": out += "\\u2029"
        default:
            if scalar.value < 0x20 { out += String(format: "\\u%04x", scalar.value) } else { out.unicodeScalars.append(scalar) }
        }
    }
    return out + "\""
}

/// Logs in to info-kierowca.pl with Profil Zaufany: clicks through the identity
/// provider choosers and types the stored credentials. iOS does not let apps
/// read SMS, so for the code it focuses the field — the keyboard then offers the
/// code from Messages — and waits for the person to confirm it.
@MainActor
public final class ProfilZaufanyLogin {
    private let browser: AuthBrowser
    private let username: String
    private let password: String
    private let onCodeNeeded: () -> Void
    private let now: () -> TimeInterval
    private let sleep: (TimeInterval) async -> Void
    private let log: (String) -> Void
    private let isCancelled: () -> Bool
    private let overallTimeout: TimeInterval

    public private(set) var state: PzState = .start
    private var deadline: TimeInterval = 0
    private var oldToken: String?

    public init(browser: AuthBrowser, username: String, password: String,
                onCodeNeeded: @escaping () -> Void = {},
                now: @escaping () -> TimeInterval = { Date().timeIntervalSince1970 },
                sleep: @escaping (TimeInterval) async -> Void = { try? await Task.sleep(nanoseconds: UInt64($0 * 1_000_000_000)) },
                log: @escaping (String) -> Void = { _ in },
                isCancelled: @escaping () -> Bool = { false },
                overallTimeout: TimeInterval = 360) {
        self.browser = browser
        self.username = username
        self.password = password
        self.onCodeNeeded = onCodeNeeded
        self.now = now
        self.sleep = sleep
        self.log = log
        self.isCancelled = isCancelled
        self.overallTimeout = overallTimeout
    }

    private func transition(_ to: PzState) {
        log("PZ: \(state.rawValue) -> \(to.rawValue)")
        state = to
    }

    private func fail(_ reason: String) -> AuthFailure {
        let at = state
        transition(.failed)
        return AuthFailure(reason: reason, state: at)
    }

    private func checkAlive() throws {
        if isCancelled() { throw fail("cancelled") }
        if browser.isClosed { throw fail("browser_closed") }
    }

    private func waitFor<T>(_ to: PzState, timeout: TimeInterval, reason: String,
                            _ probe: () async throws -> T?) async throws -> T {
        transition(to)
        let until = min(deadline, now() + timeout)
        while now() < until {
            try checkAlive()
            if let value = try await probe() { return value }
            await sleep(min(0.5, max(0, until - now())))
        }
        if now() >= deadline { throw fail("global_deadline") }
        throw fail(reason)
    }

    private func requirePzOrigin() async throws {
        if !AuthUrls.isPzOrigin(await browser.currentURL()) { throw fail("unexpected_auth_page") }
    }

    private func freshSession() async -> [String: String]? {
        let c = await browser.sessionCookies()
        let complete = Api.sessionCookies.allSatisfy { !(c[$0] ?? "").isEmpty }
        return complete && c[Api.accessTokenCookie] != oldToken ? c : nil
    }

    /// Runs the whole login and returns the new session cookies; throws `AuthFailure`.
    public func authenticate() async throws -> [String: String] {
        deadline = now() + overallTimeout
        oldToken = await browser.sessionCookies()[Api.accessTokenCookie]

        transition(.openLogin)
        try checkAlive()
        await browser.navigate(Api.loginURL)

        _ = try await waitFor(.selectIdentityProvider, timeout: 25, reason: "identity_provider_timeout") { () async throws -> String? in
            let url = await browser.currentURL()
            if AuthUrls.isPzOrigin(url) { return "ready" }
            if AuthUrls.isTransient(url) { return nil }
            if !AuthUrls.isAllowedAuthPage(url) { throw fail("unexpected_auth_page") }
            return await browser.call(PzScripts.selectIdentityProvider, [])
        }

        // login.gov.pl may still remember us and send us straight back, skipping the form.
        let form = try await waitFor(.selectProfilZaufany, timeout: 50, reason: "credential_form_timeout") { () async throws -> String? in
            let url = await browser.currentURL()
            if AuthUrls.isInfoKierowca(url), await freshSession() != nil { return "already_logged_in" }
            if !AuthUrls.isPzOrigin(url) {
                if AuthUrls.isAllowedAuthPage(url) || AuthUrls.isTransient(url) { return nil }
                throw fail("unexpected_auth_page")
            }
            if let status = await browser.call(PzScripts.formStatus, []) { return status }
            _ = await browser.call(PzScripts.clickLabel, [jsString("profil zaufany")])
            return nil
        }
        switch form {
        case "ready": break
        case "already_logged_in":
            transition(.success)
            return await freshSession() ?? [:]
        case "expired": throw fail("auth_transaction_expired")
        case "no_valid_profile": throw fail("profil_zaufany_inactive")
        default: throw fail("unexpected_auth_page")
        }

        transition(.submitCredentials)
        for (kind, value) in [("username", username), ("password", password)] {
            try await requirePzOrigin()
            if await browser.call(PzScripts.setCredential, [jsString(kind), jsString(value)]) != "ready" {
                throw fail("credential_form_timeout")
            }
        }
        try await requirePzOrigin()
        if await browser.call(PzScripts.submitCredentials, [jsString(username), jsString(password)]) != "submitted" {
            throw fail("credential_form_timeout")
        }

        let challenge = try await waitFor(.waitForSmsChallenge, timeout: 25, reason: "sms_challenge_timeout") { () async throws -> String? in
            AuthUrls.isPzOrigin(await browser.currentURL()) ? await browser.call(PzScripts.challengeStatus, []) : nil
        }
        switch challenge {
        case "sms": break
        case "invalid_credentials": throw fail("invalid_credentials")
        case "expired": throw fail("auth_transaction_expired")
        case "no_valid_profile": throw fail("profil_zaufany_inactive")
        default: throw fail("unexpected_auth_page")
        }

        _ = await browser.call(PzScripts.focusOtp, [])
        transition(.waitForUserCode)
        onCodeNeeded()
        let outcome = try await waitFor(.waitForUserCode, timeout: 240, reason: "sms_timeout") { () async throws -> String? in
            let url = await browser.currentURL()
            if AuthUrls.isInfoKierowca(url) { return "redirected" }
            if AuthUrls.isNoProfileAlert(url) { return "no_valid_profile" }
            if AuthUrls.isTransient(url) || !AuthUrls.isPzOrigin(url) {
                if AuthUrls.isTransient(url) || AuthUrls.isAllowedAuthPage(url) { return nil }
                throw fail("unexpected_auth_page")
            }
            return await browser.call(PzScripts.userCodeStatus, [])
        }
        switch outcome {
        case "redirected": break
        case "expired": throw fail("auth_transaction_expired")
        case "no_valid_profile": throw fail("profil_zaufany_inactive")
        default: throw fail("unexpected_auth_page")
        }

        let cookies = try await waitFor(.waitForInfoKierowcaSession, timeout: 20, reason: "session_capture_timeout") {
            await freshSession()
        }
        transition(.success)
        return cookies
    }

    /// Polish message for a failure reason.
    public nonisolated static func describe(_ reason: String) -> String {
        switch reason {
        case "invalid_credentials": return "Profil Zaufany odrzucił login lub hasło"
        case "profil_zaufany_inactive": return "Profil Zaufany jest nieaktywny"
        case "sms_timeout": return "Nie wpisano kodu SMS na czas"
        case "auth_transaction_expired": return "Sesja logowania wygasła"
        case "unexpected_auth_page": return "Nieoczekiwana strona podczas logowania"
        case "cancelled": return "Logowanie przerwane"
        case "browser_closed": return "Okno logowania zostało zamknięte"
        default: return "Logowanie nie powiodło się (\(reason))"
        }
    }
}
