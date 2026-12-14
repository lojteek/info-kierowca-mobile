package io.github.lojteek.ikmobile

import android.app.Activity
import android.content.Context
import com.revenuecat.purchases.CustomerInfo
import com.revenuecat.purchases.Package
import com.revenuecat.purchases.PurchaseParams
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration
import com.revenuecat.purchases.PurchasesError
import com.revenuecat.purchases.getCustomerInfoWith
import com.revenuecat.purchases.getOfferingsWith
import com.revenuecat.purchases.interfaces.UpdatedCustomerInfoListener
import com.revenuecat.purchases.logInWith
import com.revenuecat.purchases.logOutWith
import com.revenuecat.purchases.purchaseWith
import com.revenuecat.purchases.restorePurchasesWith
import io.github.lojteek.ikmobile.core.Access

/**
 * Paid access: "9,99 zł za 14 dni", a one-time Google Play product (consumable,
 * so it can be bought again), verified by RevenueCat. Purchases follow the
 * PrawkoRadar account (RevenueCat app user id = Firebase uid), so they also
 * show up on the iPhone.
 *
 * Callbacks run on the main thread and get null on success or a message.
 */
object Billing {
    val configured: Boolean get() = BuildConfig.REVENUECAT_KEY.isNotBlank()

    private var appContext: Context? = null
    private var cachedPackage: Package? = null

    fun init(app: Context) {
        appContext = app.applicationContext
        if (!configured || Purchases.isConfigured) return
        val builder = PurchasesConfiguration.Builder(app, BuildConfig.REVENUECAT_KEY)
        Account.user?.uid?.let { builder.appUserID(it) }
        Purchases.configure(builder.build())
        Purchases.sharedInstance.updatedCustomerInfoListener = UpdatedCustomerInfoListener { save(it) }
    }

    /** End of paid access (epoch millis), from the last known purchases. */
    fun trialEnd() = Access.trialEnd(Account.user?.metadata?.creationTimestamp)
    fun until(context: Context): Long = maxOf(Store(context).accessUntil, if (Demo.active) 0L else trialEnd())

    /** Whether monitoring may run. Without payments configured (test builds) it is free. */
    fun hasAccess(context: Context): Boolean =
        Demo.active || !configured || Access.isActive(until(context))

    private fun save(info: CustomerInfo) {
        val context = appContext ?: return
        if (Demo.active || (Account.configured && Account.user?.uid != Purchases.sharedInstance.appUserID)) return
        val created = Account.user?.metadata?.creationTimestamp
        Store(context).accessUntil = Access.entitlement(created, info.nonSubscriptionTransactions.map {
            it.productIdentifier to it.purchaseDate.time
        })
    }

    /** Fetches the latest purchases (e.g. when the app opens). */
    fun refresh(done: (String?) -> Unit = {}) {
        if (!configured || !Purchases.isConfigured) return done(null)
        Purchases.sharedInstance.getCustomerInfoWith({ done(message(it)) }) { save(it); done(null) }
    }

    fun onSignedIn(context: Context) {
        val uid = Account.user?.uid ?: return
        if (!configured || !Purchases.isConfigured) return
        Purchases.sharedInstance.logInWith(uid, { }) { info, _ -> save(info) }
    }

    fun onSignedOut(context: Context) {
        cachedPackage = null
        if (!configured || !Purchases.isConfigured || Purchases.sharedInstance.isAnonymous) return
        Purchases.sharedInstance.logOutWith({ }) { }
    }

    /** The store price, e.g. "9,99 zł", or null while unknown. */
    fun price(done: (String?) -> Unit) {
        cachedPackage?.let { return done(it.product.price.formatted) }
        loadPackage { pkg, _ -> done(pkg?.product?.price?.formatted) }
    }

    private fun loadPackage(done: (Package?, String?) -> Unit) {
        if (!configured || !Purchases.isConfigured) return done(null, NOT_CONFIGURED)
        Purchases.sharedInstance.getOfferingsWith({ done(null, message(it)) }) { offerings ->
            val packages = offerings.current?.availablePackages.orEmpty()
            val pkg = packages.firstOrNull { it.product.id.substringBefore(':') == Access.PRODUCT_ID }
            cachedPackage = pkg
            done(pkg, if (pkg == null) "Produkt nie jest jeszcze dostępny w sklepie." else null)
        }
    }

    fun buy(activity: Activity, done: (String?) -> Unit) {
        if (Account.configured && Account.user == null) return done("Najpierw zaloguj się do PrawkoRadar.")
        loadPackage { pkg, error ->
            if (pkg == null) return@loadPackage done(error)
            Purchases.sharedInstance.purchaseWith(
                PurchaseParams.Builder(activity, pkg).build(),
                onError = { e, userCancelled -> done(if (userCancelled) Account.CANCELLED else message(e)) },
                onSuccess = { _, info -> save(info); done(null) },
            )
        }
    }

    fun restore(done: (String?) -> Unit) {
        if (!configured || !Purchases.isConfigured) return done(NOT_CONFIGURED)
        Purchases.sharedInstance.restorePurchasesWith({ done(message(it)) }) { save(it); done(null) }
    }

    private const val NOT_CONFIGURED = "Płatności nie są jeszcze skonfigurowane w tej wersji aplikacji."

    private fun message(e: PurchasesError): String = "Sklep: ${e.message}"
}
