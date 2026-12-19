package com.opensource.desocial.util

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.net.toUri
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.opensource.desocial.data.AppPrefs
import java.util.concurrent.CopyOnWriteArraySet

object PremiumBilling {

    const val PRODUCT_ID_PREMIUM = "desocial_premium"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var billingClient: BillingClient? = null

    @Volatile
    private var isConnecting = false

    @Volatile
    private var productDetails: ProductDetails? = null

    @Volatile
    var formattedMonthlyPrice: String? = null
        private set

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        val ctx = appContext ?: return@PurchasesUpdatedListener
        if (billingResult.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
            handlePurchases(ctx, purchases, null)
        } else if (billingResult.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
            queryActiveSubscriptions(ctx, null)
        }
    }

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (billingClient == null) {
            billingClient = BillingClient.newBuilder(ctx)
                .setListener(purchasesUpdatedListener)
                .enablePendingPurchases(
                    PendingPurchasesParams.newBuilder()
                        .enableOneTimeProducts()
                        .build(),
                )
                .build()
        }
        ensureConnected {
            queryProductDetails()
            queryActiveSubscriptions(ctx, null)
        }
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun refresh(context: Context, onResult: ((hasSubscription: Boolean) -> Unit)? = null) {
        val ctx = context.applicationContext
        if (billingClient == null) {
            init(ctx)
        }
        ensureConnected { ready ->
            if (!ready) {
                mainHandler.post { onResult?.invoke(AppPrefs(ctx).hasActiveSubscription) }
                return@ensureConnected
            }
            queryProductDetails()
            queryActiveSubscriptions(ctx, onResult)
        }
    }

    fun launchPurchase(activity: Activity, onUnavailable: () -> Unit) {
        val ctx = activity.applicationContext
        if (billingClient == null) {
            init(ctx)
        }
        ensureConnected { ready ->
            if (!ready) {
                mainHandler.post(onUnavailable)
                return@ensureConnected
            }
            val cached = productDetails
            if (cached != null) {
                mainHandler.post { startBillingFlow(activity, cached, onUnavailable) }
                return@ensureConnected
            }
            queryProductDetails { fetched ->
                mainHandler.post {
                    if (fetched != null && !activity.isFinishing && !activity.isDestroyed) {
                        startBillingFlow(activity, fetched, onUnavailable)
                    } else {
                        onUnavailable()
                    }
                }
            }
        }
    }

    fun openManageSubscription(activity: Activity) {
        val uri = "https://play.google.com/store/account/subscriptions?sku=$PRODUCT_ID_PREMIUM&package=${activity.packageName}".toUri()
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
        }
    }

    private fun ensureConnected(onReady: (Boolean) -> Unit) {
        val client = billingClient ?: run {
            onReady(false)
            return
        }
        if (client.isReady) {
            onReady(true)
            return
        }
        if (isConnecting) {
            mainHandler.postDelayed({ onReady(client.isReady) }, 500L)
            return
        }
        isConnecting = true
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                isConnecting = false
                onReady(billingResult.responseCode == BillingClient.BillingResponseCode.OK)
            }

            override fun onBillingServiceDisconnected() {
                isConnecting = false
            }
        })
    }

    private fun queryProductDetails(onDone: ((ProductDetails?) -> Unit)? = null) {
        val client = billingClient ?: run {
            onDone?.invoke(null)
            return
        }
        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(PRODUCT_ID_PREMIUM)
            .setProductType(BillingClient.ProductType.SUBS)
            .build()
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(listOf(product))
            .build()

        client.queryProductDetailsAsync(params) { result, queryResult ->
            val details = if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                queryResult.productDetailsList.firstOrNull { it.productId == PRODUCT_ID_PREMIUM }
            } else {
                null
            }
            if (details != null) {
                productDetails = details
                formattedMonthlyPrice = extractFormattedPrice(details)
                notifyListeners()
            }
            onDone?.invoke(details)
        }
    }

    private fun extractFormattedPrice(details: ProductDetails): String? {
        val offer = details.subscriptionOfferDetails?.firstOrNull() ?: return null
        return offer.pricingPhases.pricingPhaseList.lastOrNull()?.formattedPrice
    }

    private fun startBillingFlow(
        activity: Activity,
        details: ProductDetails,
        onUnavailable: () -> Unit,
    ) {
        val client = billingClient ?: run {
            onUnavailable()
            return
        }
        val offerToken = details.subscriptionOfferDetails?.firstOrNull()?.offerToken ?: run {
            onUnavailable()
            return
        }
        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .setOfferToken(offerToken)
            .build()
        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()
        val result = client.launchBillingFlow(activity, flowParams)
        if (result.responseCode != BillingClient.BillingResponseCode.OK &&
            result.responseCode != BillingClient.BillingResponseCode.USER_CANCELED
        ) {
            onUnavailable()
        }
    }

    private fun queryActiveSubscriptions(
        context: Context,
        onResult: ((Boolean) -> Unit)?,
    ) {
        val client = billingClient ?: run {
            mainHandler.post { onResult?.invoke(AppPrefs(context).hasActiveSubscription) }
            return
        }
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()
        client.queryPurchasesAsync(params) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                handlePurchases(context, purchases, onResult)
            } else {
                mainHandler.post { onResult?.invoke(AppPrefs(context).hasActiveSubscription) }
            }
        }
    }

    private fun handlePurchases(
        context: Context,
        purchases: List<Purchase>,
        onResult: ((Boolean) -> Unit)?,
    ) {
        val activePurchase = purchases.firstOrNull { purchase ->
            purchase.purchaseState == Purchase.PurchaseState.PURCHASED &&
                purchase.productsList.any { it.productId == PRODUCT_ID_PREMIUM }
        }
        val isActive = activePurchase != null
        AppPrefs(context).hasActiveSubscription = isActive
        notifyListeners()

        if (activePurchase != null && !activePurchase.isAcknowledged) {
            val ackParams = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(activePurchase.purchaseToken)
                .build()
            billingClient?.acknowledgePurchase(ackParams) { }
        }

        mainHandler.post { onResult?.invoke(isActive) }
    }

    private fun notifyListeners() {
        mainHandler.post {
            listeners.forEach { it.invoke() }
        }
    }
}
