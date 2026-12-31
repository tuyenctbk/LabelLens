package com.example.tipjar

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.android.billingclient.api.ProductDetails
import com.example.R

data class TipJarConfig(
    val appName: String
)

/**
 * Multi-device, RTL-safe, fully localized Tip Jar screen using Google Play Billing prices.
 * Switches between a vertical list on phones (< 600.dp) and a 3-column row on tablets/TVs.
 */
@Composable
fun TipJarScreen(
    config: TipJarConfig,
    products: List<ProductDetails>,
    isBillingAvailable: Boolean,
    onSelectTip: (ProductDetails) -> Unit,
    onDismiss: (() -> Unit)? = null,
    onDontAskAgain: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    val tiers = listOf(
        Triple(
            TipJarBillingHelper.PRODUCT_TIP_SMALL,
            stringResource(R.string.tip_jar_tier_small_title),
            stringResource(R.string.tip_jar_tier_small_desc)
        ),
        Triple(
            TipJarBillingHelper.PRODUCT_TIP_MEDIUM,
            stringResource(R.string.tip_jar_tier_medium_title),
            stringResource(R.string.tip_jar_tier_medium_desc)
        ),
        Triple(
            TipJarBillingHelper.PRODUCT_TIP_LARGE,
            stringResource(R.string.tip_jar_tier_large_title),
            stringResource(R.string.tip_jar_tier_large_desc)
        )
    )
    val byId = products.associateBy { it.productId }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.tip_jar_header, config.appName),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = stringResource(R.string.tip_jar_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (!isBillingAvailable || products.isEmpty()) {
            Text(
                text = stringResource(R.string.tip_jar_error_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isWide = maxWidth >= 600.dp
            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    tiers.forEach { (id, title, desc) ->
                        val product = byId[id]
                        TipTierCard(
                            title = title,
                            desc = desc,
                            formattedPrice = product?.oneTimePurchaseOfferDetails?.formattedPrice,
                            enabled = product != null,
                            onClick = { if (product != null) onSelectTip(product) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    tiers.forEach { (id, title, desc) ->
                        val product = byId[id]
                        TipTierCard(
                            title = title,
                            desc = desc,
                            formattedPrice = product?.oneTimePurchaseOfferDetails?.formattedPrice,
                            enabled = product != null,
                            onClick = { if (product != null) onSelectTip(product) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        if (onDismiss != null || onDontAskAgain != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
                if (onDontAskAgain != null) {
                    TextButton(
                        onClick = onDontAskAgain,
                        modifier = Modifier.focusable()
                    ) {
                        Text(text = stringResource(R.string.tip_jar_btn_dont_ask))
                    }
                }
                if (onDismiss != null) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.focusable()
                    ) {
                        Text(text = stringResource(R.string.tip_jar_btn_not_now))
                    }
                }
            }
        }
    }
}

@Composable
private fun TipTierCard(
    title: String,
    desc: String,
    formattedPrice: String?,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = modifier.focusable()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onClick,
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusable()
            ) {
                Text(
                    text = if (!formattedPrice.isNullOrBlank()) formattedPrice
                    else stringResource(R.string.tip_jar_btn_tip)
                )
            }
        }
    }
}
