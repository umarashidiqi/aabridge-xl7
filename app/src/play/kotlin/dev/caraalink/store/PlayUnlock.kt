package dev.caraalink.store

import android.app.Activity
import android.content.Context
import androidx.preference.PreferenceManager
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.queryProductDetails
import dev.caraalink.diagnostics.DiagnosticLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The Play build's unlock: one non-consumable in-app product, [PRODUCT_ID], bought once through Google
 * Play and kept for good. The last known answer is cached, so the app opens offline and the trial gate
 * never waits on Play.
 *
 * Pending purchases matter here: in Indonesia many pay at a minimarket or with phone credit, and Play
 * then reports PENDING until the money arrives. Those are never unlocked early.
 */
object PlayUnlock {

    const val PRODUCT_ID = "unlock_full"
    private const val KEY_UNLOCKED = "play_unlocked"

    enum class State { LOCKED, PENDING, UNLOCKED }

    private val _state = MutableStateFlow(State.LOCKED)
    val state: StateFlow<State> = _state

    private var client: BillingClient? = null
    private lateinit var app: Context

    private fun prefs() = PreferenceManager.getDefaultSharedPreferences(app)
    private fun log(line: String) = DiagnosticLogger(app, "play-billing").log(line)

    fun isUnlocked(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_UNLOCKED, false)

    /** Connects to Play once per process and reads what this account owns. */
    fun init(context: Context) {
        if (client != null) return
        app = context.applicationContext
        if (isUnlocked(app)) _state.value = State.UNLOCKED
        val c = BillingClient.newBuilder(app)
            .setListener { result, purchases ->
                if (result.responseCode == BillingClient.BillingResponseCode.OK) handle(purchases.orEmpty(), complete = false)
                else log("purchase update: ${result.responseCode} ${result.debugMessage}")
            }
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .build()
        client = c
        connect(c)
    }

    private fun connect(c: BillingClient) {
        c.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) refresh()
                else log("setup: ${result.responseCode} ${result.debugMessage}")
            }

            override fun onBillingServiceDisconnected() {}
        })
    }

    /** Asks Play again; called on launch and whenever the unlock screen comes back to the front. */
    fun refresh() {
        val c = client ?: return
        if (!c.isReady) return connect(c)
        c.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(),
        ) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) handle(purchases, complete = true)
            else log("query purchases: ${result.responseCode} ${result.debugMessage}")
        }
    }

    /**
     * [complete] when [purchases] is everything the account owns, so a missing unlock means a refund
     * and locks again. A single purchase update says nothing about the others.
     */
    private fun handle(purchases: List<Purchase>, complete: Boolean) {
        val ours = purchases.filter { PRODUCT_ID in it.products }
        val bought = ours.firstOrNull { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        when {
            bought != null -> {
                if (!bought.isAcknowledged) acknowledge(bought)
                save(true)
                _state.value = State.UNLOCKED
            }
            ours.any { it.purchaseState == Purchase.PurchaseState.PENDING } -> _state.value = State.PENDING
            complete -> {
                save(false)
                _state.value = State.LOCKED
            }
        }
    }

    /** Play refunds a purchase that is not acknowledged within three days. */
    private fun acknowledge(purchase: Purchase) {
        val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
        client?.acknowledgePurchase(params) { result -> log("acknowledge: ${result.responseCode} ${result.debugMessage}") }
    }

    private fun save(unlocked: Boolean) = prefs().edit().putBoolean(KEY_UNLOCKED, unlocked).apply()

    /** The product with its price in the buyer's currency, or null when Play cannot be reached. */
    suspend fun productDetails(): ProductDetails? {
        val c = client?.takeIf { it.isReady } ?: return null
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(PRODUCT_ID)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build(),
                ),
            )
            .build()
        val result = c.queryProductDetails(params)
        if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
            log("product details: ${result.billingResult.responseCode} ${result.billingResult.debugMessage}")
        }
        return result.productDetailsList?.firstOrNull()
    }

    /** Opens Play's purchase sheet; the answer arrives through the listener set in [init]. */
    fun buy(activity: Activity, details: ProductDetails): Boolean {
        val c = client ?: return false
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details).build()),
            )
            .build()
        val result = c.launchBillingFlow(activity, params)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) log("launch: ${result.responseCode} ${result.debugMessage}")
        return result.responseCode == BillingClient.BillingResponseCode.OK
    }
}
