package com.sdev.chatassistant.data

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.*
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.MessageDigest
import kotlin.coroutines.resume

/** One option on the paywall, with the price Google shows in the user's currency. */
data class StoreItem(
    val id: String,
    val isSubscription: Boolean,
    val price: String,
    /** "P1W", "P1M", "P3M", "P6M", "P1Y" for subscriptions. */
    val period: String,
    /** e.g. "3-day free trial", when the plan has one. */
    val trialText: String?,
    internal val details: ProductDetails,
    internal val offerToken: String?,
)

/**
 * Google Play Billing. Every purchase goes to our server, which checks it with Google
 * and only then adds credits or turns the plan on. The server also consumes/acknowledges;
 * the app does it too as a fallback.
 */
object Billing {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var client: BillingClient? = null

    private val _items = MutableStateFlow<List<StoreItem>>(emptyList())
    val items: StateFlow<List<StoreItem>> = _items
    /** Short message for the paywall: success, pending payment or error. */
    val message = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)
    /** New credit balance after a purchase the server accepted. */
    val balance = MutableStateFlow<Int?>(null)

    private var packIds: Set<String> = emptySet()

    fun start(context: Context) {
        if (client != null) return
        client = BillingClient.newBuilder(context.applicationContext)
            .setListener { result, purchases ->
                when (result.responseCode) {
                    BillingClient.BillingResponseCode.OK -> purchases?.forEach { handle(it) }
                    BillingClient.BillingResponseCode.USER_CANCELED -> busy.value = false
                    BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> { busy.value = false; restore() }
                    else -> { busy.value = false; message.value = result.debugMessage.ifBlank { loc("Purchase failed") + " (${result.responseCode})" } }
                }
            }
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableAutoServiceReconnection()
            .build()
    }

    private suspend fun ready(): Boolean {
        val c = client ?: return false
        if (c.isReady) return true
        return suspendCancellableCoroutine { cont ->
            c.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(r: BillingResult) { if (cont.isActive) cont.resume(r.responseCode == BillingClient.BillingResponseCode.OK) }
                override fun onBillingServiceDisconnected() { if (cont.isActive) cont.resume(false) }
            })
        }
    }

    /** Loads prices for the plans and packs listed in the server catalog. */
    fun load(subscriptionIds: List<String>, packs: Collection<String>) {
        packIds = packs.toSet()
        scope.launch {
            if (!ready()) { message.value = loc("Google Play is not available on this device"); return@launch }
            val c = client!!
            val subs = query(c, subscriptionIds, BillingClient.ProductType.SUBS).flatMap { d ->
                val offers = d.subscriptionOfferDetails.orEmpty()
                // Prefer the offer with a free trial, else the base plan.
                val offer = offers.firstOrNull { o -> o.pricingPhases.pricingPhaseList.any { it.priceAmountMicros == 0L } }
                    ?: offers.firstOrNull { it.offerId == null } ?: offers.firstOrNull()
                    ?: return@flatMap emptyList()
                val phases = offer.pricingPhases.pricingPhaseList
                val main = phases.last()
                val trial = phases.firstOrNull { it.priceAmountMicros == 0L }?.let { trialText(it.billingPeriod) }
                listOf(StoreItem(d.productId, true, main.formattedPrice, main.billingPeriod, trial, d, offer.offerToken))
            }.sortedBy { subscriptionIds.indexOf(it.id) }
            val inapp = query(c, packs.toList(), BillingClient.ProductType.INAPP).mapNotNull { d ->
                val p = d.oneTimePurchaseOfferDetails ?: return@mapNotNull null
                StoreItem(d.productId, false, p.formattedPrice, "", null, d, null)
            }.sortedBy { packs.toList().indexOf(it.id) }
            _items.value = subs + inapp
            restore()
        }
    }

    private suspend fun query(c: BillingClient, ids: List<String>, type: String): List<ProductDetails> {
        if (ids.isEmpty()) return emptyList()
        val params = QueryProductDetailsParams.newBuilder().setProductList(ids.map {
            QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(type).build()
        }).build()
        return suspendCancellableCoroutine { cont ->
            c.queryProductDetailsAsync(params) { _, result -> if (cont.isActive) cont.resume(result.productDetailsList) }
        }
    }

    fun buy(activity: Activity, item: StoreItem) {
        val c = client ?: return
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: run { message.value = loc("Not signed in yet, try again"); return }
        val pp = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(item.details)
        item.offerToken?.let { pp.setOfferToken(it) }
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(pp.build()))
            .setObfuscatedAccountId(accountId(uid)) // the server refuses this purchase for any other account
            .build()
        message.value = null
        busy.value = true
        val r = c.launchBillingFlow(activity, params)
        if (r.responseCode != BillingClient.BillingResponseCode.OK) {
            busy.value = false
            message.value = r.debugMessage.ifBlank { loc("Could not open Google Play") + " (${r.responseCode})" }
        }
    }

    /** Sends purchases Google still has (unfinished packs, active plans) to the server, e.g. after a reinstall. */
    fun restore(userAsked: Boolean = false) {
        scope.launch {
            if (!ready()) return@launch
            val c = client!!
            var found = 0
            for (type in listOf(BillingClient.ProductType.INAPP, BillingClient.ProductType.SUBS)) {
                purchases(c, type)
                    .filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
                    .filter { type == BillingClient.ProductType.SUBS || !it.isAcknowledged }
                    .forEach { found++; handle(it, quiet = !userAsked) }
            }
            if (userAsked && found == 0) message.value = loc("No purchases to restore")
        }
    }

    private suspend fun purchases(c: BillingClient, type: String): List<Purchase> = suspendCancellableCoroutine { cont ->
        c.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build()) { _, list -> if (cont.isActive) cont.resume(list) }
    }

    private fun handle(p: Purchase, quiet: Boolean = false) {
        if (p.purchaseState == Purchase.PurchaseState.PENDING) {
            busy.value = false
            message.value = loc("Payment is pending. Credits arrive once Google confirms it.")
            return
        }
        if (p.purchaseState != Purchase.PurchaseState.PURCHASED) return
        val productId = p.products.firstOrNull() ?: return
        val isPack = productId in packIds
        scope.launch {
            try {
                val newBalance = if (isPack) Api.googlePurchase(productId, p.purchaseToken) else Api.googleSubscription(p.purchaseToken)
                balance.value = newBalance
                val c = client
                if (c != null) {
                    if (isPack) c.consumeAsync(ConsumeParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { _, _ -> }
                    else if (!p.isAcknowledged) c.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { }
                }
                if (!quiet) message.value = (if (isPack) loc("Credits added. Balance:") else loc("Premium is on. Balance:")) + " ⚡$newBalance"
            } catch (e: ApiError) {
                if (!quiet || e.code == "already_claimed") message.value = e.message
            } catch (e: Exception) {
                if (!quiet) message.value = loc("Purchase saved, but the server could not be reached. It will be added on next start.")
            } finally {
                busy.value = false
            }
        }
    }

    private fun accountId(uid: String): String =
        MessageDigest.getInstance("SHA-256").digest(uid.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun trialText(period: String): String {
        val m = Regex("P(\\d+)([DWM])").find(period) ?: return loc("Free trial")
        val n = m.groupValues[1].toInt() * if (m.groupValues[2] == "W") 7 else 1
        return if (m.groupValues[2] == "M") loc("%d-month free trial").format(n.toInt()) else loc("%d-day free trial").format(n.toInt())
    }
}
