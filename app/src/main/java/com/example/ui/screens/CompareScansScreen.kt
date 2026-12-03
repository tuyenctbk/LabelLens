package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DecodedIngredient
import com.example.data.RiskTier
import com.example.data.ScanRecord
import com.example.ui.theme.LocalVerdictColors

@Composable
fun CompareScansScreen(
    left: ScanRecord,
    right: ScanRecord,
    onClose: () -> Unit,
    onOpenDetail: (ScanRecord) -> Unit
) {
    BackHandler { onClose() }

    val verdictColors = LocalVerdictColors.current
    val leftIngredients = remember(left) { left.decodedIngredients() }
    val rightIngredients = remember(right) { right.decodedIngredients() }

    // Lower penalty score = safer product for active profiles & shelf
    val leftScore = remember(left) { computeRiskScore(left) }
    val rightScore = remember(right) { computeRiskScore(right) }

    val recommendation = when {
        leftScore < rightScore -> stringResource(
            R.string.compare_safer_choice,
            left.productName,
            left.flaggedCount,
            left.cautionCount,
            right.flaggedCount,
            right.cautionCount
        )
        rightScore < leftScore -> stringResource(
            R.string.compare_safer_choice,
            right.productName,
            right.flaggedCount,
            right.cautionCount,
            left.flaggedCount,
            left.cautionCount
        )
        left.tierEnum() == RiskTier.CLEAR && right.tierEnum() == RiskTier.CLEAR -> stringResource(R.string.compare_tie_clear)
        else -> stringResource(R.string.compare_similar_risk)
    }

    val allProfiles = remember(left, right) {
        (left.checkedProfileNames + right.checkedProfileNames).distinct()
    }

    val leftFlagMap = remember(leftIngredients) {
        leftIngredients.filter { it.tierEnum() != RiskTier.CLEAR }.associateBy { it.canonicalEn.lowercase() }
    }
    val rightFlagMap = remember(rightIngredients) {
        rightIngredients.filter { it.tierEnum() != RiskTier.CLEAR }.associateBy { it.canonicalEn.lowercase() }
    }
    val onlyLeftFlags = remember(leftFlagMap, rightFlagMap) {
        leftFlagMap.filterKeys { it !in rightFlagMap }.values.toList()
    }
    val onlyRightFlags = remember(leftFlagMap, rightFlagMap) {
        rightFlagMap.filterKeys { it !in leftFlagMap }.values.toList()
    }
    val sharedFlags = remember(leftFlagMap, rightFlagMap) {
        leftFlagMap.filterKeys { it in rightFlagMap }.values.toList()
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("compare_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_close_compare)
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.Balance,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.compare_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f)
            ) {
                // 1. Winner / Recommendation Banner
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("compare_recommendation_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EmojiEvents,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.compare_verdict_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = recommendation,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }

                // 2. Side-by-Side Product Summary Cards
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CompareProductCard(
                            slotLabel = stringResource(R.string.compare_slot_a),
                            scan = left,
                            isWinner = leftScore < rightScore,
                            onClick = { onOpenDetail(left) },
                            modifier = Modifier.weight(1f)
                        )
                        CompareProductCard(
                            slotLabel = stringResource(R.string.compare_slot_b),
                            scan = right,
                            isWinner = rightScore < leftScore,
                            onClick = { onOpenDetail(right) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // 3. Per-Profile Family Shield Matrix
                if (allProfiles.isNotEmpty()) {
                    item {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = stringResource(R.string.compare_matrix_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                allProfiles.forEachIndexed { idx, profileName ->
                                    val leftTier = profileTierFor(profileName, leftIngredients)
                                    val rightTier = profileTierFor(profileName, rightIngredients)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = profileName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.weight(1.2f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        MiniTierBadge(tier = leftTier, modifier = Modifier.weight(0.9f))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        MiniTierBadge(tier = rightTier, modifier = Modifier.weight(0.9f))
                                    }
                                    if (idx < allProfiles.lastIndex) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Ingredient Delta Breakdown
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = stringResource(R.string.compare_delta_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            DeltaGroup(
                                heading = stringResource(R.string.compare_only_a, left.productName.take(24)),
                                items = onlyLeftFlags
                            )
                            DeltaGroup(
                                heading = stringResource(R.string.compare_only_b, right.productName.take(24)),
                                items = onlyRightFlags
                            )
                            if (sharedFlags.isNotEmpty()) {
                                DeltaGroup(
                                    heading = stringResource(R.string.compare_both),
                                    items = sharedFlags
                                )
                            }
                        }
                    }
                }

                // 5. Shelf Clashes & Facility Warnings Summary
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricMiniCard(
                            title = stringResource(R.string.compare_clashes_a),
                            value = "${left.conflictWarnings.size}",
                            subtitle = if (left.crossContaminationWarning.isNotBlank()) stringResource(R.string.compare_has_facility) else stringResource(R.string.compare_no_facility),
                            modifier = Modifier.weight(1f)
                        )
                        MetricMiniCard(
                            title = stringResource(R.string.compare_clashes_b),
                            value = "${right.conflictWarnings.size}",
                            subtitle = if (right.crossContaminationWarning.isNotBlank()) stringResource(R.string.compare_has_facility) else stringResource(R.string.compare_no_facility),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

private data class CompareTierStyle(
    val bg: androidx.compose.ui.graphics.Color,
    val fg: androidx.compose.ui.graphics.Color,
    val border: androidx.compose.ui.graphics.Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

@Composable
private fun CompareProductCard(
    slotLabel: String,
    scan: ScanRecord,
    isWinner: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val verdictColors = LocalVerdictColors.current
    val tier = scan.tierEnum()
    val style = when (tier) {
        RiskTier.TRIGGER -> CompareTierStyle(verdictColors.triggerBg, verdictColors.triggerText, verdictColors.triggerBorder, Icons.Rounded.Error)
        RiskTier.CAUTION -> CompareTierStyle(verdictColors.cautionBg, verdictColors.cautionText, verdictColors.cautionBorder, Icons.Rounded.Warning)
        RiskTier.CLEAR -> CompareTierStyle(verdictColors.clearBg, verdictColors.clearText, verdictColors.clearBorder, Icons.Rounded.CheckCircle)
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = style.bg),
        border = BorderStroke(
            width = if (isWinner) 2.dp else 1.dp,
            color = style.border
        ),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = slotLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = style.fg.copy(alpha = 0.85f)
                )
                if (isWinner) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primary
                    ) {
                        Text(
                            text = stringResource(R.string.compare_safer_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = scan.productName,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = style.icon,
                    contentDescription = null,
                    tint = style.fg,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(tier.labelRes),
                    style = MaterialTheme.typography.labelMedium,
                    color = style.fg
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.result_counts, scan.flaggedCount, scan.cautionCount),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.compare_tap_details),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun MiniTierBadge(tier: RiskTier, modifier: Modifier = Modifier) {
    val verdictColors = LocalVerdictColors.current
    val (bg, fg, label) = when (tier) {
        RiskTier.TRIGGER -> Triple(verdictColors.triggerBg, verdictColors.triggerText, stringResource(R.string.verdict_avoid))
        RiskTier.CAUTION -> Triple(verdictColors.cautionBg, verdictColors.cautionText, stringResource(R.string.verdict_verify))
        RiskTier.CLEAR -> Triple(verdictColors.clearBg, verdictColors.clearText, stringResource(R.string.verdict_clear))
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bg,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg
            )
        }
    }
}

@Composable
private fun DeltaGroup(heading: String, items: List<DecodedIngredient>) {
    val verdictColors = LocalVerdictColors.current
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = heading,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (items.isEmpty()) {
            Text(
                text = stringResource(R.string.compare_no_flags),
                style = MaterialTheme.typography.bodySmall,
                color = verdictColors.clearText
            )
        } else {
            items.take(8).forEach { ing ->
                val isTrig = ing.tierEnum() == RiskTier.TRIGGER
                val fg = if (isTrig) verdictColors.triggerText else verdictColors.cautionText
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(fg)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${ing.canonicalEn} (${ing.raw})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricMiniCard(
    title: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun profileTierFor(profileName: String, ingredients: List<DecodedIngredient>): RiskTier {
    val triggers = ingredients.count { it.tierEnum() == RiskTier.TRIGGER && profileName in it.matchedProfiles }
    if (triggers > 0) return RiskTier.TRIGGER
    val cautions = ingredients.count { it.tierEnum() == RiskTier.CAUTION && profileName in it.matchedProfiles }
    if (cautions > 0) return RiskTier.CAUTION
    return RiskTier.CLEAR
}

private fun computeRiskScore(scan: ScanRecord): Int {
    val tierWeight = when (scan.tierEnum()) {
        RiskTier.TRIGGER -> 100
        RiskTier.CAUTION -> 25
        RiskTier.CLEAR -> 0
    }
    return tierWeight + (scan.flaggedCount.toInt() * 15) + (scan.cautionCount.toInt() * 4) + (scan.conflictWarnings.size * 8)
}
