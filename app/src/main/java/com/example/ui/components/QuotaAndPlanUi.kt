package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.OfflineBolt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.AiFeature
import com.example.ai.AiModelConfig
import com.example.ai.UsageQuotaManager
import com.example.ai.UsageQuotaSnapshot
import com.example.analytics.AppTelemetrySummary
import com.example.ui.theme.LocalVerdictColors

data class QuotaRecoveryRequest(
    val feature: AiFeature,
    val reasonMessage: String,
    val isRateLimit429: Boolean = false,
    val localAlternativeLabel: String,
    val onRetryCloud: () -> Unit,
    val onRunLocalAlternative: () -> Unit
)

/**
 * Compact header pill showing live remaining AI Vision credits, Eco Lite status, or BYOK badge.
 * Tapping opens the AI Plan & BYOK Settings Sheet.
 */
@Composable
fun QuotaStatusPill(
    quota: UsageQuotaSnapshot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val verdictColors = LocalVerdictColors.current
    val visionRemaining = quota.remainingFor(AiFeature.VISION)
    val visionLimit = quota.effectiveLimit(AiFeature.VISION)

    val (container, content, icon, label) = when {
        quota.hasByokKey -> Quad(
            verdictColors.clearBg,
            verdictColors.clearText,
            Icons.Rounded.Key,
            stringResource(R.string.quota_byok)
        )
        quota.isExhausted(AiFeature.VISION) -> Quad(
            verdictColors.triggerBg,
            verdictColors.triggerText,
            Icons.Rounded.Schedule,
            "0/$visionLimit"
        )
        quota.isSoftNudgeActive(AiFeature.VISION) -> Quad(
            verdictColors.cautionBg,
            verdictColors.cautionText,
            if (quota.ecoLiteMode) Icons.Rounded.Eco else Icons.Rounded.Bolt,
            "$visionRemaining/$visionLimit"
        )
        quota.ecoLiteMode -> Quad(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            Icons.Rounded.Eco,
            stringResource(R.string.quota_eco_badge, visionRemaining)
        )
        else -> Quad(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.Rounded.AutoAwesome,
            "$visionRemaining/$visionLimit"
        )
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = container,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("quota_status_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = stringResource(R.string.cd_quota_pill),
                tint = content,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = content,
                maxLines = 1
            )
        }
    }
}

/**
 * Stage 1 Proactive Soft Nudge Banner (shown at >= 80% daily usage, before exhaustion).
 * Non-blocking amber strip with remaining count, reset countdown, and 1-tap Eco Lite switch.
 */
@Composable
fun SoftNudgeBanner(
    quota: UsageQuotaSnapshot,
    onEnableEcoLite: () -> Unit,
    onOpenPlanSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val nudgeFeature = quota.anySoftNudgeFeature
    val verdictColors = LocalVerdictColors.current

    AnimatedVisibility(visible = nudgeFeature != null, modifier = modifier) {
        if (nudgeFeature != null) {
            val remaining = quota.remainingFor(nudgeFeature)
            val countdown = remember(quota.dateIso, quota.totalInteractionsToday) {
                UsageQuotaManager.formatTimeUntilMidnight()
            }
            Surface(
                color = verdictColors.cautionBg,
                border = BorderStroke(1.dp, verdictColors.cautionBorder),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clickable { onOpenPlanSheet() }
                    .testTag("soft_nudge_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Eco,
                        contentDescription = null,
                        tint = verdictColors.cautionText,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.quota_nudge_title, remaining, stringResource(nudgeFeature.labelRes), countdown),
                            style = MaterialTheme.typography.labelMedium,
                            color = verdictColors.cautionText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (quota.ecoLiteMode) {
                                stringResource(R.string.quota_nudge_eco_on)
                            } else {
                                stringResource(R.string.quota_nudge_eco_off)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!quota.ecoLiteMode) {
                        Spacer(modifier = Modifier.width(6.dp))
                        FilledTonalButton(
                            onClick = onEnableEcoLite,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(32.dp)
                                .testTag("soft_nudge_eco_button")
                        ) {
                            Text(stringResource(R.string.quota_eco_mode), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Stage 2 Smart Quota Recovery Sheet — replaces dead-end error alerts when 100% quota
 * or a 429 rate-limit spike occurs. Shows Today's AI Value Receipt, reset countdown,
 * and 4 ordered self-serve recovery actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartQuotaRecoverySheet(
    request: QuotaRecoveryRequest,
    quota: UsageQuotaSnapshot,
    activeProfileCount: Int,
    onDismiss: () -> Unit,
    onClaimGraceAndRetry: () -> Unit,
    onEnableEcoAndRetry: () -> Unit,
    onRunLocalAlternative: () -> Unit,
    onOpenByokSettings: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val verdictColors = LocalVerdictColors.current
    val countdown = remember(quota.dateIso, quota.totalInteractionsToday) {
        UsageQuotaManager.formatTimeUntilMidnight()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Surface(
                        shape = CircleShape,
                        color = verdictColors.cautionBg,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (request.isRateLimit429) Icons.Rounded.Bolt else Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = verdictColors.cautionText,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = if (request.isRateLimit429) {
                                stringResource(R.string.recovery_title_429)
                            } else {
                                stringResource(R.string.recovery_title_limit, stringResource(request.feature.labelRes))
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.recovery_reset_in, countdown),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Text(
                text = request.reasonMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Today's AI Value Receipt
            TodayValueReceiptCard(
                quota = quota,
                activeProfileCount = activeProfileCount
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text(
                text = stringResource(R.string.recovery_continue_now),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Option 1: Claim +3 Grace Credits (Primary CTA if unclaimed)
            if (!quota.graceClaimed) {
                Button(
                    onClick = onClaimGraceAndRetry,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("recovery_claim_grace_button")
                ) {
                    Icon(Icons.Rounded.CardGiftcard, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.recovery_claim_grace, AiModelConfig.GRACE_CREDITS_BONUS))
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.recovery_grace_claimed, AiModelConfig.GRACE_CREDITS_BONUS, countdown),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Option 2: Retry with Eco Lite (when 429 or Eco Lite isn't yet on and credits remain)
            if (!quota.ecoLiteMode && (request.isRateLimit429 || quota.remainingFor(request.feature) > 0)) {
                FilledTonalButton(
                    onClick = onEnableEcoAndRetry,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("recovery_eco_retry_button")
                ) {
                    Icon(Icons.Rounded.Eco, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.recovery_eco_retry))
                }
            }

            // Option 3: Zero-Quota Local Alternative (always available, 0 tokens)
            FilledTonalButton(
                onClick = onRunLocalAlternative,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = verdictColors.clearBg,
                    contentColor = verdictColors.clearText
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("recovery_local_fallback_button")
            ) {
                Icon(Icons.Rounded.OfflineBolt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.recovery_local_action, request.localAlternativeLabel))
            }

            // Option 4: Bring Your Own Gemini API Key (Unlimited Pass-Through)
            OutlinedButton(
                onClick = onOpenByokSettings,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("recovery_byok_button")
            ) {
                Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.recovery_byok_btn))
            }

            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(stringResource(R.string.action_dismiss))
            }
        }
    }
}

/**
 * Full AI Usage Plan, Eco Lite Toggle, Daily Grace Credits, & Optional BYOK Key Sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiPlanAndByokSheet(
    quota: UsageQuotaSnapshot,
    activeProfileCount: Int,
    currentByokKey: String,
    telemetrySummary: AppTelemetrySummary = AppTelemetrySummary(),
    onDismiss: () -> Unit,
    onToggleEcoLite: (Boolean) -> Unit,
    onClaimGraceCredits: () -> Unit,
    onSaveByokKey: (String) -> Unit,
    onClearByokKey: () -> Unit,
    onShareApp: () -> Unit = {},
    onRateApp: () -> Unit = {},
    onCheckUpdates: () -> Unit = {},
    onReplayOnboarding: () -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val verdictColors = LocalVerdictColors.current
    val countdown = remember(quota.dateIso, quota.totalInteractionsToday) {
        UsageQuotaManager.formatTimeUntilMidnight()
    }
    var draftKey by remember(currentByokKey) { mutableStateOf(currentByokKey) }
    var showKeyPlain by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.plan_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (quota.hasByokKey) {
                            stringResource(R.string.plan_sub_byok)
                        } else {
                            stringResource(R.string.plan_sub_free, countdown)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (quota.hasByokKey) verdictColors.clearText else MaterialTheme.colorScheme.primary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = if (quota.hasByokKey) stringResource(R.string.quota_byok) else if (quota.ecoLiteMode) stringResource(R.string.quota_eco_mode) else stringResource(R.string.quota_standard),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            // Live Daily Quota Bars
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AiFeature.entries.forEach { feature ->
                        val used = quota.usedFor(feature)
                        val limit = quota.effectiveLimit(feature)
                        val ratio = quota.usageRatio(feature).coerceIn(0f, 1f)
                        val barColor = when {
                            quota.hasByokKey -> verdictColors.clearText
                            ratio >= 1f -> verdictColors.triggerText
                            ratio >= AiModelConfig.SOFT_NUDGE_RATIO -> verdictColors.cautionText
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(feature.labelRes),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (quota.hasByokKey) stringResource(R.string.plan_used_unlimited, used) else stringResource(R.string.plan_used_ratio, used, limit),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = barColor
                                )
                            }
                            LinearProgressIndicator(
                                progress = { if (quota.hasByokKey) 0.15f else ratio },
                                color = barColor,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                strokeCap = StrokeCap.Round,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        }
                    }
                }
            }

            // Eco Lite Mode Switch
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Eco,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.plan_eco_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.plan_eco_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = quota.ecoLiteMode,
                        onCheckedChange = onToggleEcoLite,
                        modifier = Modifier.testTag("plan_eco_lite_switch")
                    )
                }
            }

            // Value Receipt + One-Tap Grace Claim
            TodayValueReceiptCard(
                quota = quota,
                activeProfileCount = activeProfileCount
            )

            if (!quota.hasByokKey && !quota.graceClaimed) {
                FilledTonalButton(
                    onClick = onClaimGraceCredits,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("plan_claim_grace_button")
                ) {
                    Icon(Icons.Rounded.CardGiftcard, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.plan_claim_grace, AiModelConfig.GRACE_CREDITS_BONUS))
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Optional End-User BYOK Section (Device-Only, Never Uploaded)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.plan_byok_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = stringResource(R.string.plan_byok_sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = draftKey,
                    onValueChange = { draftKey = it.trim().take(120) },
                    label = { Text(stringResource(R.string.plan_byok_input)) },
                    singleLine = true,
                    visualTransformation = if (showKeyPlain) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKeyPlain = !showKeyPlain }) {
                            Icon(
                                imageVector = if (showKeyPlain) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showKeyPlain) stringResource(R.string.cd_hide_key) else stringResource(R.string.cd_show_key)
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("byok_api_key_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (quota.hasByokKey) {
                        OutlinedButton(
                            onClick = {
                                draftKey = ""
                                onClearByokKey()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("byok_clear_button")
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.plan_byok_remove))
                        }
                    }
                    Button(
                        onClick = { onSaveByokKey(draftKey) },
                        enabled = draftKey.length >= 16,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .testTag("byok_save_button")
                    ) {
                        Text(if (quota.hasByokKey) stringResource(R.string.plan_byok_update) else stringResource(R.string.plan_byok_activate))
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // App & Community Section (manual Share / Rate / Update / Replay Tour + local telemetry)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.plan_community_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(
                            R.string.plan_telemetry_line,
                            telemetrySummary.sessionCount,
                            telemetrySummary.successfulScanCount,
                            telemetrySummary.totalEventsLogged
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onShareApp,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("plan_share_app_button")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_share), style = MaterialTheme.typography.labelLarge)
                    }
                    FilledTonalButton(
                        onClick = onRateApp,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("plan_rate_app_button")
                    ) {
                        Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_rate), style = MaterialTheme.typography.labelLarge)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onCheckUpdates,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("plan_check_update_button")
                    ) {
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_updates), style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onReplayOnboarding,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("plan_replay_tour_button")
                    ) {
                        Icon(Icons.Rounded.Explore, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_tour), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun TodayValueReceiptCard(
    quota: UsageQuotaSnapshot,
    activeProfileCount: Int
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = stringResource(R.string.plan_receipt_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ReceiptStat("${quota.visionUsed}", stringResource(R.string.plan_stat_scans))
                ReceiptStat("${quota.searchUsed}", stringResource(R.string.plan_stat_web))
                ReceiptStat("${quota.chatUsed}", stringResource(R.string.plan_stat_qa))
                ReceiptStat("${activeProfileCount.coerceAtLeast(1)}", stringResource(R.string.plan_stat_shields))
            }
            if (quota.fallbackCascadeCount > 0) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.plan_cascade_note, quota.fallbackCascadeCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun ReceiptStat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
