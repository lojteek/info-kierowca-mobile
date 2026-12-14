import AuthenticationServices
import IKCore
import SwiftUI

/// First screen: sign in or create a PrawkoRadar account (e-mail, Google, Apple).
struct AuthView: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.colorScheme) private var scheme

    @State private var registering = false
    @State private var email = ""
    @State private var password = ""
    @State private var busy = false
    @State private var error: String?
    @State private var info: String?
    @FocusState private var focus: Field?

    private enum Field { case email, password }

    var body: some View {
        ScrollView {
            VStack(spacing: 22) {
                header
                VStack(spacing: 14) {
                    modeSwitch
                    field(icon: "envelope.fill", placeholder: "Adres e-mail") {
                        TextField("Adres e-mail", text: $email)
                            .keyboardType(.emailAddress)
                            .textContentType(.username)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .focused($focus, equals: .email)
                            .submitLabel(.next)
                            .onSubmit { focus = .password }
                    }
                    field(icon: "lock.fill", placeholder: "Hasło") {
                        SecureField(registering ? "Hasło (min. 6 znaków)" : "Hasło", text: $password)
                            .textContentType(registering ? .newPassword : .password)
                            .focused($focus, equals: .password)
                            .submitLabel(.go)
                            .onSubmit { Task { await submit() } }
                    }
                    if let error { message(error, color: Theme.red, icon: "exclamationmark.circle.fill") }
                    if let info { message(info, color: Theme.green, icon: "checkmark.circle.fill") }
                    Button { Task { await submit() } } label: {
                        HStack {
                            if busy { ProgressView().tint(.white) }
                            Text(busy ? "Chwileczkę…" : registering ? "Załóż konto" : "Zaloguj się")
                        }
                        .primaryButton()
                    }
                    .buttonStyle(PressableStyle())
                    .disabled(busy)
                    if !registering {
                        Button("Nie pamiętasz hasła?") { Task { await reset() } }
                            .font(.subheadline.weight(.medium))
                    }
                }
                .card(padding: 18)

                HStack {
                    Rectangle().fill(.quaternary).frame(height: 1)
                    Text("lub").font(.footnote).foregroundStyle(.secondary)
                    Rectangle().fill(.quaternary).frame(height: 1)
                }

                VStack(spacing: 10) {
                    Button { Task { await social { try await Account.shared.signInWithGoogle() } } } label: {
                        HStack(spacing: 10) {
                            Image("GoogleG").resizable().frame(width: 20, height: 20)
                            Text("Kontynuuj z Google").font(.body.weight(.semibold))
                        }
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .foregroundStyle(.primary)
                        .background(Theme.card, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(.quaternary, lineWidth: 1))
                    }
                    .buttonStyle(PressableStyle())
                    .disabled(busy || !Account.shared.googleAvailable)

                    SignInWithAppleButton(registering ? .signUp : .signIn) { request in
                        Account.shared.prepare(request)
                    } onCompletion: { result in
                        Task { await social { try await Account.shared.complete(result) } }
                    }
                    .signInWithAppleButtonStyle(scheme == .dark ? .white : .black)
                    .frame(height: 52)
                    .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                    .disabled(busy || !Account.configured)
                }

                Button("Zobacz przykład bez konta") {
                    model.enableDemo()
                    model.screenOverride = nil
                }
                .font(.subheadline.weight(.semibold))

                Text("Konto PrawkoRadar przechowuje Twój dostęp do monitorowania. Do info-kierowca.pl zalogujesz się osobno, przez login.gov.pl.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 12)
            }
            .padding(.horizontal, 20)
            .padding(.bottom, 32)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(Theme.background.ignoresSafeArea())
    }

    private var header: some View {
        VStack(spacing: 10) {
            Image("Logo").resizable().frame(width: 76, height: 76)
                .shadow(color: Theme.blue.opacity(0.3), radius: 14, y: 6)
            (Text("Prawko").foregroundColor(.primary) + Text("Radar").foregroundColor(Theme.blue))
                .font(.system(size: 32, weight: .heavy))
                .tracking(-0.5)
            Text("Złap wcześniejszy termin egzaminu\nna prawo jazdy.")
                .font(.body)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
        }
        .padding(.top, 36)
    }

    private var modeSwitch: some View {
        HStack(spacing: 4) {
            ForEach([false, true], id: \.self) { reg in
                Button {
                    withAnimation(.easeOut(duration: 0.2)) { registering = reg; error = nil; info = nil }
                } label: {
                    Text(reg ? "Załóż konto" : "Zaloguj się")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 10)
                        .foregroundStyle(registering == reg ? Color.primary : Color.secondary)
                        .background(registering == reg ? Theme.card : .clear, in: RoundedRectangle(cornerRadius: 11, style: .continuous))
                        .shadow(color: .black.opacity(registering == reg ? 0.08 : 0), radius: 4, y: 1)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(4)
        .background(Theme.cardAlt, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private func field<F: View>(icon: String, placeholder: String, @ViewBuilder _ content: () -> F) -> some View {
        HStack(spacing: 12) {
            Image(systemName: icon).foregroundStyle(Theme.blue).frame(width: 22)
            content()
        }
        .padding(.horizontal, 14)
        .frame(minHeight: 52)
        .background(Theme.cardAlt, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private func message(_ text: String, color: Color, icon: String) -> some View {
        HStack(alignment: .top, spacing: 8) {
            Image(systemName: icon)
            Text(text).fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
        }
        .font(.subheadline)
        .foregroundStyle(color)
        .padding(12)
        .background(color.opacity(0.1), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func submit() async {
        let e = email.trimmingCharacters(in: .whitespaces)
        error = nil
        info = nil
        if e.isEmpty || !e.contains("@") { error = "Wpisz adres e-mail."; return }
        if password.isEmpty { error = "Wpisz hasło."; return }
        if registering && password.count < 6 { error = "Hasło musi mieć co najmniej 6 znaków."; return }
        guard Account.configured else { error = AccountError.notConfigured.text; return }
        busy = true
        defer { busy = false }
        do {
            if registering {
                try await Account.shared.register(email: e, password: password)
            } else {
                try await Account.shared.signIn(email: e, password: password)
            }
            model.screenOverride = nil
        } catch {
            self.error = Account.message(error)
        }
    }

    private func reset() async {
        let e = email.trimmingCharacters(in: .whitespaces)
        error = nil
        info = nil
        if e.isEmpty || !e.contains("@") { error = "Wpisz adres e-mail, a wyślemy link do zmiany hasła."; return }
        guard Account.configured else { error = AccountError.notConfigured.text; return }
        do {
            try await Account.shared.resetPassword(email: e)
            info = "Wysłaliśmy link do zmiany hasła na \(e)."
        } catch {
            self.error = Account.message(error)
        }
    }

    private func social(_ action: () async throws -> Void) async {
        error = nil
        info = nil
        busy = true
        defer { busy = false }
        do {
            try await action()
            model.screenOverride = nil
        } catch {
            self.error = Account.message(error)
        }
    }
}

extension View {
    /// Full-width button in the brand gradient.
    func primaryButton(enabled: Bool = true) -> some View {
        self
            .font(.body.weight(.bold))
            .frame(maxWidth: .infinity, minHeight: 52)
            .foregroundStyle(.white)
            .background(
                LinearGradient(colors: enabled ? [Theme.blue, Theme.indigo] : [Theme.slateLight.opacity(0.6), Theme.slateLight.opacity(0.6)],
                               startPoint: .leading, endPoint: .trailing),
                in: RoundedRectangle(cornerRadius: 16, style: .continuous)
            )
    }

    /// Full-width quiet button.
    func secondaryButton() -> some View {
        self
            .font(.body.weight(.semibold))
            .frame(maxWidth: .infinity, minHeight: 48)
            .foregroundStyle(Theme.blue)
            .background(Theme.blue.opacity(0.1), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}
