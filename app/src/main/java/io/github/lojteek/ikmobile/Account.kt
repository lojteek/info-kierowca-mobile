package io.github.lojteek.ikmobile

import android.app.Activity
import android.content.Context
import android.os.CancellationSignal
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialManagerCallback
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseOptions
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.AuthResult
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider

/**
 * PrawkoRadar account (Firebase Authentication): e-mail and password,
 * Google and Apple. Unrelated to the info-kierowca.pl login.
 *
 * Callbacks run on the main thread and get null on success or a message
 * for the user.
 */
object Account {
    /** Accounts are on when the build carries a Firebase configuration. */
    val configured: Boolean
        get() = BuildConfig.FIREBASE_API_KEY.isNotBlank() &&
            BuildConfig.FIREBASE_APP_ID.isNotBlank() &&
            BuildConfig.FIREBASE_PROJECT_ID.isNotBlank()

    val googleAvailable: Boolean get() = configured && BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()

    fun init(app: Context) {
        if (!configured || FirebaseApp.getApps(app).isNotEmpty()) return
        FirebaseApp.initializeApp(
            app,
            FirebaseOptions.Builder()
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                .build(),
        )
    }

    private val auth: FirebaseAuth get() = FirebaseAuth.getInstance()

    val user: FirebaseUser? get() = if (configured) auth.currentUser else null

    /** The main screen waits for sign-in only when accounts are set up (and not in demo mode). */
    fun needsSignIn(): Boolean = configured && !Demo.active && user == null

    /** E-mail or name to show for the signed-in user. */
    fun displayName(): String {
        val u = user ?: return ""
        return u.email?.takeIf { it.isNotBlank() } ?: u.displayName?.takeIf { it.isNotBlank() } ?: "Konto PrawkoRadar"
    }

    /** How the user signs in: "Google", "Apple" or "e-mail". */
    fun providerLabel(): String {
        val ids = user?.providerData?.map { it.providerId }.orEmpty()
        return when {
            "google.com" in ids -> "Google"
            "apple.com" in ids -> "Apple"
            else -> "e-mail i hasło"
        }
    }

    fun signIn(context: Context, email: String, password: String, done: (String?) -> Unit) {
        if (!configured) return done(NOT_CONFIGURED)
        auth.signInWithEmailAndPassword(email.trim(), password).finish(context, done)
    }

    fun register(context: Context, email: String, password: String, done: (String?) -> Unit) {
        if (!configured) return done(NOT_CONFIGURED)
        auth.createUserWithEmailAndPassword(email.trim(), password).addOnSuccessListener { result ->
            result.user?.sendEmailVerification()
        }.finish(context, done)
    }

    fun resetPassword(email: String, done: (String?) -> Unit) {
        if (!configured) return done(NOT_CONFIGURED)
        auth.sendPasswordResetEmail(email.trim()).addOnCompleteListener { task ->
            done(if (task.isSuccessful) null else message(task.exception))
        }
    }

    /** Google account picker (Credential Manager), then Firebase. */
    fun google(activity: Activity, done: (String?) -> Unit) {
        if (!googleAvailable) return done(NOT_CONFIGURED)
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).build())
            .build()
        CredentialManager.create(activity).getCredentialAsync(
            activity,
            request,
            CancellationSignal(),
            activity.mainExecutor,
            object : CredentialManagerCallback<GetCredentialResponse, GetCredentialException> {
                override fun onResult(result: GetCredentialResponse) {
                    val credential = result.credential
                    if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                        done("Nieobsługiwany rodzaj logowania Google.")
                        return
                    }
                    val idToken = try {
                        GoogleIdTokenCredential.createFrom(credential.data).idToken
                    } catch (e: Exception) {
                        done("Nie udało się odczytać konta Google.")
                        return
                    }
                    auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).finish(activity, done)
                }

                override fun onError(e: GetCredentialException) {
                    when (e) {
                        is GetCredentialCancellationException -> done(CANCELLED)
                        is NoCredentialException -> done("Na telefonie nie ma konta Google. Dodaj je w ustawieniach systemu.")
                        else -> done("Logowanie Google nie powiodło się: ${e.message ?: e.type}")
                    }
                }
            },
        )
    }

    /** Sign in with Apple in a browser tab (Firebase handles the web flow). */
    fun apple(activity: Activity, done: (String?) -> Unit) {
        if (!configured) return done(NOT_CONFIGURED)
        val pending = auth.pendingAuthResult
        if (pending != null) {
            pending.finish(activity, done)
            return
        }
        val provider = OAuthProvider.newBuilder("apple.com")
            .setScopes(listOf("email", "name"))
            .addCustomParameter("locale", "pl")
            .build()
        auth.startActivityForSignInWithProvider(activity, provider).finish(activity, done)
    }

    fun signOut(context: Context) {
        if (!configured) return
        auth.signOut()
        Billing.onSignedOut(context)
        clearGoogleChoice(context)
    }

    /** Deletes the account for good. Firebase may ask to sign in again first. */
    fun delete(context: Context, done: (String?) -> Unit) {
        val u = user ?: return done("Nie jesteś zalogowany.")
        u.delete().addOnCompleteListener { task ->
            if (task.isSuccessful) {
                Billing.onSignedOut(context)
                clearGoogleChoice(context)
                done(null)
            } else {
                done(message(task.exception))
            }
        }
    }

    private fun clearGoogleChoice(context: Context) {
        try {
            CredentialManager.create(context).clearCredentialStateAsync(
                ClearCredentialStateRequest(),
                null,
                context.mainExecutor,
                object : CredentialManagerCallback<Void?, ClearCredentialException> {
                    override fun onResult(result: Void?) {}
                    override fun onError(e: ClearCredentialException) {}
                },
            )
        } catch (_: Exception) {
        }
    }

    private fun Task<AuthResult>.finish(context: Context, done: (String?) -> Unit) {
        addOnCompleteListener { task ->
            if (task.isSuccessful) {
                Billing.onSignedIn(context.applicationContext)
                done(null)
            } else {
                done(message(task.exception))
            }
        }
    }

    const val CANCELLED = "cancelled"
    private const val NOT_CONFIGURED =
        "Konta nie są jeszcze skonfigurowane w tej wersji aplikacji (brak konfiguracji Firebase)."

    /** Firebase errors in plain Polish. */
    fun message(e: Exception?): String = when (e) {
        null -> "Nieznany błąd."
        is FirebaseAuthWeakPasswordException -> "Hasło jest za słabe — użyj co najmniej 6 znaków."
        is FirebaseAuthUserCollisionException -> "To konto już istnieje. Zaloguj się albo użyj innej metody (np. Google)."
        is FirebaseAuthInvalidUserException -> "Nie ma takiego konta albo zostało wyłączone."
        is FirebaseAuthInvalidCredentialsException ->
            if (e.errorCode == "ERROR_INVALID_EMAIL") "Nieprawidłowy adres e-mail." else "Nieprawidłowy e-mail lub hasło."
        is FirebaseAuthRecentLoginRequiredException -> "Ze względów bezpieczeństwa zaloguj się ponownie i spróbuj jeszcze raz."
        is FirebaseTooManyRequestsException -> "Za dużo prób. Spróbuj ponownie za kilka minut."
        is FirebaseNetworkException -> "Brak połączenia z internetem."
        else -> {
            val m = e.message.orEmpty()
            if ("canceled" in m.lowercase() || "cancelled" in m.lowercase()) CANCELLED else "Nie udało się: $m"
        }
    }
}
