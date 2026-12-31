package com.example.tipjar

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Standardized consumable Google Play Billing Tip Jar helper.
 * Queries tip_small, tip_medium, and tip_large with localized Play Store pricing,
 * and calls consumeAsync() after every successful purchase so supporters can tip again.
 */
class TipJarBillingHelper(
    context: Context,
    private val onTipCompleted: () -> Unit = {},
    private val onError: (String) -> Unit = {}
) : PurchasesUpdatedListener {

    companion object {
        private const val TAG = "TipJarBillingHelper"
        const val PRODUCT_TIP_SMALL = "tip_small"
        const val PRODUCT_TIP_MEDIUM = "tip_medium"
        const val PRODUCT_TIP_LARGE = "tip_large"
        val TIP_PRODUCT_IDS = listOf(PRODUCT_TIP_SMALL, PRODUCT_TIP_MEDIUM, PRODUCT_TIP_LARGE)
    }

    private val _products = MutableStateFlow<List<ProductDetails>>(emptyList())
    val products: StateFlow<List<ProductDetails>> = _products.asStateFlow()

    private val _isAvailable = MutableStateFlow(false)
    val isAvailable: StateFlow<Boolean> = _isAvailable.asStateFlow()

    private val billingClient: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder().enableOneTimeProducts().build()
        )
        .build()

    fun startConnection() {
        try {
            billingClient.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(billingResult: BillingResult) {
                    if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        _isAvailable.value = true
                        queryTipProducts()
                    } else {
                        _isAvailable.value = false
                        Log.d(TAG, "Billing setup unavailable: ${billingResult.debugMessage}")
                    }
                }

                override fun onBillingServiceDisconnected() {
                    _isAvailable.value = false
                }
            })
        } catch (e: Exception) {
            _isAvailable.value = false
            Log.w(TAG, "Billing connection failed: ${e.message}")
        }
    }

    fun queryTipProducts() {
        if (!billingClient.isReady) return
        val productList = TIP_PRODUCT_IDS.map { id ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(id)
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        }
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()
        billingClient.queryProductDetailsAsync(params) { billingResult, queryProductDetailsResult ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                _products.value = queryProductDetailsResult.productDetailsList.sortedBy { TIP_PRODUCT_IDS.indexOf(it.productId) }
            } else {
                onError(billingResult.debugMessage)
            }
        }
    }

    fun launchTipFlow(activity: Activity, productDetails: ProductDetails) {
        if (!billingClient.isReady) {
            onError("Billing client not ready")
            return
        }
        val productDetailsParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(productDetails)
            .build()
        val billingFlowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productDetailsParams))
            .build()
        billingClient.launchBillingFlow(activity, billingFlowParams)
    }

    fun getLocalizedPrice(productDetails: ProductDetails): String {
        return productDetails.oneTimePurchaseOfferDetails?.formattedPrice.orEmpty()
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: MutableList<Purchase>?) {
        if (billingResult.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
            purchases.forEach { purchase ->
                if (purchase.purchaseState == Purchase.PurchaseState.PURCHASED) {
                    consumePurchase(purchase)
                }
            }
        } else if (billingResult.responseCode != BillingClient.BillingResponseCode.USER_CANCELED) {
            onError(billingResult.debugMessage)
        }
    }

    private fun consumePurchase(purchase: Purchase) {
        val consumeParams = ConsumeParams.newBuilder()
            .setPurchaseToken(purchase.purchaseToken)
            .build()
        billingClient.consumeAsync(consumeParams) { billingResult, _ ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                onTipCompleted()
            } else {
                Log.w(TAG, "Failed to consume tip purchase: ${billingResult.debugMessage}")
                onError(billingResult.debugMessage)
            }
        }
    }

    fun endConnection() {
        try {
            if (billingClient.isReady) billingClient.endConnection()
        } catch (_: Exception) {
        }
    }
}
