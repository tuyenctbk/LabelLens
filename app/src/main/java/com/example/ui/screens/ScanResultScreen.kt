package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.TextSnippet
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Factory
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.AiExecutionTier
import com.example.ai.LabelQaMessage
import com.example.ai.UsageQuotaSnapshot
import com.example.data.DecodedIngredient
import com.example.data.ProductCategory
import com.example.data.RiskTier
import com.example.data.ScanRecord
import com.example.engine.LabelHighlightOverlay
import com.example.ui.LabelLensViewModel
import com.example.ui.WebVerifyUiState
import com.example.ui.components.AskAboutLabelCard
import com.example.ui.components.ExecutionTierBadge
import com.example.ui.components.HighlightedLabelPhoto
import com.example.ui.components.VerdictCardShareHelper
import com.example.ui.components.WebFactCheckCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalVerdictColors
import kotlinx.coroutines.delay

@Composable
fun ScanResultScreen(
    scan: ScanRecord,
    previewBitmap: Bitmap?,
    highlights: List<LabelHighlightOverlay>,
    isOfflineScan: Boolean,
    fromBarcode: String?,
    executionTier: AiExecutionTier,
    quota: UsageQuotaSnapshot,
    webVerifyState: WebVerifyUiState,
    qaMessages: List<LabelQaMessage>,
    qaLoading: Boolean,
    historyScans: List<ScanRecord>,
    shareText: String,
    onClose: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRename: (String) -> Unit,
    onAddToShelf: () -> Unit,
    onUpgradeWithDeepAi: () -> Unit,
    onVerifyOnline: () -> Unit,
    onUnlockLiveSearch: () -> Unit,
    onAskQuestion: (String, Boolean) -> Unit,
    onCompareWithScan: (ScanRecord) -> Unit,
    onArmCompareNextScan: () -> Unit,
    onOpenSafeSwap: (ScanRecord) -> Unit,
    onVerdictShared: () -> Unit = {}
) {
    BackHandler { onClose() }

    val context = LocalContext.current
    val verdictColors = LocalVerdictColors.current
    val ingredients = remember(scan) { scan.decodedIngredients() }
    var selectedFilter by remember { mutableStateOf<RiskTier?>(null) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showShareMenu by remember { mutableStateOf(false) }
    var showCompareDialog by remember { mutableStateOf(false) }
    var addedToShelf by remember(scan.id) { mutableStateOf(false) }

    // Verdict icon spring entrance
    val verdictScale = remember(scan.id) { Animatable(0.75f) }
    LaunchedEffect(scan.id) {
        verdictScale.animateTo(
            1f,
            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)
        )
    }

    val bookmarkScale by animateFloatAsState(
        targetValue = if (scan.favorite) 1.18f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "bookmarkScale"
    )

    val filteredIngredients = remember(ingredients, selectedFilter) {
        if (selectedFilter == null) ingredients else ingredients.filter { it.tierEnum() == selectedFilter }
    }

    val safeSwaps = remember(scan, historyScans) {
        if (scan.tierEnum() == RiskTier.CLEAR) emptyList()
        else LabelLensViewModel.findProvenSafeSwaps(scan, historyScans)
    }

    val avoidTipTerms = remember(ingredients) {
        ingredients
            .filter { it.tierEnum() == RiskTier.TRIGGER }
            .map { it.canonicalEn }
            .distinct()
            .take(5)
    }

    val comparableHistory = remember(scan, historyScans) {
        historyScans.filter { it.id != scan.id && it.id.isNotBlank() }.take(15)
    }

    // Compute per-profile verdict summary for multi-profile Family Shield clarity
    val profileVerdicts = remember(scan, ingredients) {
        scan.checkedProfileNames.map { pName ->
            val triggers = ingredients.count { it.tierEnum() == RiskTier.TRIGGER && pName in it.matchedProfiles }
            val cautions = ingredients.count { it.tierEnum() == RiskTier.CAUTION && pName in it.matchedProfiles }
            val pTier = when {
                triggers > 0 -> RiskTier.TRIGGER
                cautions > 0 -> RiskTier.CAUTION
                else -> RiskTier.CLEAR
            }
            ProfileVerdictSummary(pName, pTier, triggers, cautions)
        }
    }

    val tier = scan.tierEnum()
    val (tierBg, tierText, tierBorder, tierIcon, tierHeading) = when (tier) {
        RiskTier.TRIGGER -> Tuple5(
            verdictColors.triggerBg,
            verdictColors.triggerText,
            verdictColors.triggerBorder,
            Icons.Rounded.Error,
            stringResource(R.string.verdict_trigger)
        )
        RiskTier.CAUTION -> Tuple5(
            verdictColors.cautionBg,
            verdictColors.cautionText,
            verdictColors.cautionBorder,
            Icons.Rounded.Warning,
            stringResource(R.string.verdict_caution)
        )
        RiskTier.CLEAR -> Tuple5(
            verdictColors.clearBg,
            verdictColors.clearText,
            verdictColors.clearBorder,
            Icons.Rounded.CheckCircle,
            stringResource(R.string.verdict_clear)
        )
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar with inline Rename, Compare, Bookmark, and Visual/Text Share
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("result_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back_scanner)
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = scan.id.isNotBlank()) { showRenameDialog = true }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = scan.productName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (scan.id.isNotBlank()) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = stringResource(R.string.cd_rename_scan),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Text(
                        text = "${scan.detectedLanguage} • ${stringResource(scan.categoryEnum().labelRes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = { showCompareDialog = true },
                    modifier = Modifier.testTag("result_compare_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Balance,
                        contentDescription = stringResource(R.string.result_compare),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (scan.id.isNotBlank()) {
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier.testTag("result_favorite_button")
                    ) {
                        Icon(
                            imageVector = if (scan.favorite) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = stringResource(R.string.cd_bookmark_scan),
                            tint = if (scan.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.scale(bookmarkScale)
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { showShareMenu = true },
                        modifier = Modifier.testTag("result_share_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = stringResource(R.string.result_share_card)
                        )
                    }
                    DropdownMenu(
                        expanded = showShareMenu,
                        onDismissRequest = { showShareMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.result_share_image_card)) },
                            leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null) },
                            onClick = {
                                showShareMenu = false
                                VerdictCardShareHelper.shareVisualCard(context, scan, shareText)
                                onVerdictShared()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.result_share_text_summary)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.TextSnippet, contentDescription = null) },
                            onClick = {
                                showShareMenu = false
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                    type = "text/plain"
                                }
                                context.startActivity(Intent.createChooser(sendIntent, context.getString(R.string.result_share_card)))
                                onVerdictShared()
                            }
                        )
                    }
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f)
            ) {
                // 1. Traffic-Light Verdict Hero Card + Per-Profile Matrix
                item {
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = tierBg),
                        border = BorderStroke(1.5.dp, tierBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("verdict_banner")
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = tierIcon,
                                    contentDescription = null,
                                    tint = tierText,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .scale(verdictScale.value)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tierHeading,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = tierText
                                    )
                                    Text(
                                        text = stringResource(R.string.result_counts, scan.flaggedCount, scan.cautionCount),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = tierText.copy(alpha = 0.85f)
                                    )
                                }
                                ExecutionTierBadge(tier = executionTier)
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = scan.plainEnglishSummary,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (profileVerdicts.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(14.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(profileVerdicts) { pv ->
                                        val (dotCol, statusTxt) = when (pv.tier) {
                                            RiskTier.TRIGGER -> verdictColors.triggerText to stringResource(R.string.result_profile_triggers, pv.triggers)
                                            RiskTier.CAUTION -> verdictColors.cautionText to stringResource(R.string.result_profile_verify, pv.cautions)
                                            RiskTier.CLEAR -> verdictColors.clearText to stringResource(R.string.verdict_clear)
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(dotCol)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "${pv.name}: $statusTxt",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 1b. Barcode Reformulation Check OR Offline Travel Deep AI Upgrade Banner
                if (fromBarcode != null || isOfflineScan) {
                    item {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (fromBarcode != null) Icons.Rounded.QrCodeScanner else Icons.Rounded.FlightTakeoff,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (fromBarcode != null) {
                                            stringResource(R.string.result_barcode_title, fromBarcode)
                                        } else {
                                            stringResource(R.string.result_offline_title)
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (fromBarcode != null) {
                                        stringResource(R.string.result_barcode_note)
                                    } else {
                                        stringResource(R.string.result_offline_note)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = onUpgradeWithDeepAi,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("deep_ai_explain_button")
                                    ) {
                                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.result_deep_ai_explain), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (fromBarcode != null) {
                                        OutlinedButton(
                                            onClick = onClose,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("reformulation_verify_button")
                                        ) {
                                            Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(R.string.result_reformulation_check), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Proven Safe Swaps & "Look for labels without…" guidance on flagged items
                if (tier != RiskTier.CLEAR && (safeSwaps.isNotEmpty() || avoidTipTerms.isNotEmpty())) {
                    item {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = verdictColors.clearBg.copy(alpha = 0.72f)),
                            border = BorderStroke(1.dp, verdictColors.clearBorder.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("safe_swaps_card")
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.SwapHoriz,
                                        contentDescription = null,
                                        tint = verdictColors.clearText,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.result_safe_swaps_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = verdictColors.clearText
                                    )
                                }
                                if (avoidTipTerms.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = stringResource(R.string.result_avoid_tip, avoidTipTerms.joinToString(", ")),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                if (safeSwaps.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        items(safeSwaps, key = { it.id.ifBlank { it.productName } }) { swap ->
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = MaterialTheme.colorScheme.surface,
                                                border = BorderStroke(1.dp, verdictColors.clearBorder),
                                                modifier = Modifier
                                                    .width(196.dp)
                                                    .clickable { onOpenSafeSwap(swap) }
                                            ) {
                                                Column(modifier = Modifier.padding(11.dp)) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.CheckCircle,
                                                            contentDescription = null,
                                                            tint = verdictColors.clearText,
                                                            modifier = Modifier.size(15.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(5.dp))
                                                        Text(
                                                            text = stringResource(R.string.result_proven_clear),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = verdictColors.clearText
                                                        )
                                                    }
                                                    Spacer(modifier = Modifier.height(4.dp))
                                                    Text(
                                                        text = swap.productName,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Spacer(modifier = Modifier.height(6.dp))
                                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        Text(
                                                            text = stringResource(R.string.action_compare),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.clickable { onCompareWithScan(swap) }
                                                        )
                                                        Text(
                                                            text = "•",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                        Text(
                                                            text = stringResource(R.string.action_view),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Skincare Routine Shelf Conflict Alert
                if (scan.conflictWarnings.isNotEmpty()) {
                    item {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.Science,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.result_shelf_conflicts),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                scan.conflictWarnings.forEach { clash ->
                                    Text(
                                        text = "• $clash",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. Isolated "May Contain" / Shared Facility Radar
                if (scan.crossContaminationWarning.isNotBlank()) {
                    item {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = verdictColors.cautionBg),
                            border = BorderStroke(1.dp, verdictColors.cautionBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.Factory,
                                        contentDescription = null,
                                        tint = verdictColors.cautionText,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.result_facility_radar),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = verdictColors.cautionText
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = scan.crossContaminationWarning,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // 5. "Show Your Work" Visual Bounding-Box Photo + Highlighted Raw Text + Copy
                if (previewBitmap != null || scan.rawExtractedText.isNotBlank()) {
                    item {
                        ShowYourWorkCard(
                            previewBitmap = previewBitmap,
                            highlights = highlights,
                            rawText = scan.rawExtractedText,
                            ingredients = ingredients
                        )
                    }
                }

                // 5b. Live Web Fact-Check via Google Search Grounding
                item {
                    WebFactCheckCard(
                        scan = scan,
                        quota = quota,
                        verifyState = webVerifyState,
                        onRunVerify = onVerifyOnline,
                        onUnlockLiveSearch = onUnlockLiveSearch
                    )
                }

                // 5c. Scoped "Ask About This Label" Q&A (with Zero-Permission Voice Input & 0-Credit Local Reflex)
                item {
                    AskAboutLabelCard(
                        scan = scan,
                        quota = quota,
                        messages = qaMessages,
                        isLoading = qaLoading,
                        onSendQuestion = onAskQuestion
                    )
                }

                // 6. Filter Chips for Ingredients
                item {
                    Text(
                        text = stringResource(R.string.result_ingredients_title, ingredients.size),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = selectedFilter == null,
                                onClick = { selectedFilter = null },
                                label = { Text(stringResource(R.string.result_filter_all, ingredients.size)) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = selectedFilter == RiskTier.TRIGGER,
                                onClick = { selectedFilter = RiskTier.TRIGGER },
                                label = { Text(stringResource(R.string.result_filter_triggers, scan.flaggedCount)) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = selectedFilter == RiskTier.CAUTION,
                                onClick = { selectedFilter = RiskTier.CAUTION },
                                label = { Text(stringResource(R.string.result_filter_caution, scan.cautionCount)) }
                            )
                        }
                        item {
                            val clearCount = (ingredients.size - scan.flaggedCount - scan.cautionCount).coerceAtLeast(0L)
                            FilterChip(
                                selected = selectedFilter == RiskTier.CLEAR,
                                onClick = { selectedFilter = RiskTier.CLEAR },
                                label = { Text(stringResource(R.string.result_filter_clear, clearCount)) }
                            )
                        }
                    }
                }

                // 7. Ingredient Cards
                items(filteredIngredients) { ing ->
                    IngredientDetailCard(ingredient = ing)
                }

                // 8. Disclaimer + Actions
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.result_medical_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (scan.categoryEnum() == ProductCategory.SKINCARE || scan.categoryEnum() == ProductCategory.COSMETIC) {
                            FilledTonalButton(
                                onClick = {
                                    if (!addedToShelf) {
                                        addedToShelf = true
                                        onAddToShelf()
                                    }
                                },
                                enabled = !addedToShelf,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("add_scan_to_shelf_button")
                            ) {
                                Icon(
                                    imageVector = if (addedToShelf) Icons.Rounded.Check else Icons.Rounded.Spa,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (addedToShelf) stringResource(R.string.result_saved_to_shelf) else stringResource(R.string.result_add_to_shelf))
                            }
                        } else {
                            FilledTonalButton(
                                onClick = { showCompareDialog = true },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("result_bottom_compare_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Balance,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.result_compare))
                            }
                        }
                        Button(
                            onClick = onClose,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("scan_another_button")
                        ) {
                            Text(stringResource(R.string.result_scan_another))
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    if (showRenameDialog) {
        var draftName by remember(scan.productName) { mutableStateOf(scan.productName) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text(stringResource(R.string.result_rename_title)) },
            text = {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it.take(120) },
                    label = { Text(stringResource(R.string.result_product_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRename(draftName)
                        showRenameDialog = false
                    },
                    enabled = draftName.isNotBlank()
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showCompareDialog) {
        AlertDialog(
            onDismissRequest = { showCompareDialog = false },
            title = { Text(stringResource(R.string.result_compare_dialog_title, scan.productName.take(28))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            showCompareDialog = false
                            onArmCompareNextScan()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.result_compare_scan_second))
                    }
                    if (comparableHistory.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.result_compare_pick_history),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.heightIn(max = 220.dp)
                        ) {
                            items(comparableHistory, key = { it.id }) { other ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            showCompareDialog = false
                                            onCompareWithScan(other)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = other.productName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(other.tierEnum().labelRes),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showCompareDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

@Composable
private fun ShowYourWorkCard(
    previewBitmap: Bitmap?,
    highlights: List<LabelHighlightOverlay>,
    rawText: String,
    ingredients: List<DecodedIngredient>
) {
    val context = LocalContext.current
    val verdictColors = LocalVerdictColors.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }

    val highlightedText = remember(rawText, ingredients, verdictColors) {
        buildAnnotatedString {
            append(rawText)
            val lower = rawText.lowercase()
            val ordered = ingredients
                .filter { it.tierEnum() != RiskTier.CLEAR }
                .sortedBy { if (it.tierEnum() == RiskTier.CAUTION) 0 else 1 }

            ordered.forEach { ing ->
                val terms = listOf(ing.raw, ing.canonicalEn).filter { it.length >= 2 }
                val bgColor = if (ing.tierEnum() == RiskTier.TRIGGER) verdictColors.triggerBg else verdictColors.cautionBg
                val fgColor = if (ing.tierEnum() == RiskTier.TRIGGER) verdictColors.triggerText else verdictColors.cautionText
                terms.forEach { term ->
                    val needle = term.lowercase()
                    var idx = lower.indexOf(needle)
                    while (idx >= 0) {
                        addStyle(
                            style = SpanStyle(
                                background = bgColor,
                                color = fgColor,
                                fontWeight = FontWeight.Bold
                            ),
                            start = idx,
                            end = (idx + needle.length).coerceAtMost(rawText.length)
                        )
                        idx = lower.indexOf(needle, idx + needle.length)
                    }
                }
            }
        }
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.result_show_your_work),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.result_show_your_work_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (rawText.isNotBlank()) {
                    IconButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.result_show_your_work), rawText))
                            copied = true
                        }
                    ) {
                        Icon(
                            imageVector = if (copied) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.cd_copy_raw_text),
                            tint = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
            if (previewBitmap != null) {
                Spacer(modifier = Modifier.height(10.dp))
                HighlightedLabelPhoto(
                    bitmap = previewBitmap,
                    highlights = highlights
                )
            }
            if (rawText.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .padding(12.dp)
                ) {
                    Text(
                        text = highlightedText,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IngredientDetailCard(ingredient: DecodedIngredient) {
    val verdictColors = LocalVerdictColors.current
    val tier = ingredient.tierEnum()
    val (badgeBg, badgeFg, borderCol) = when (tier) {
        RiskTier.TRIGGER -> Triple(verdictColors.triggerBg, verdictColors.triggerText, verdictColors.triggerBorder)
        RiskTier.CAUTION -> Triple(verdictColors.cautionBg, verdictColors.cautionText, verdictColors.cautionBorder)
        RiskTier.CLEAR -> Triple(verdictColors.clearBg, verdictColors.clearText, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, borderCol),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = ingredient.canonicalEn,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!ingredient.raw.equals(ingredient.canonicalEn, ignoreCase = true)) {
                        Text(
                            text = stringResource(R.string.result_printed_raw, ingredient.raw),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeBg
                ) {
                    Text(
                        text = stringResource(tier.labelRes),
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (ingredient.reason.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = ingredient.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (ingredient.matchedProfiles.isNotEmpty() || ingredient.sourceEngine.contains("SAFETY")) {
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ingredient.matchedProfiles.forEach { profileName ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = badgeBg
                        ) {
                            Text(
                                text = profileName,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeFg,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (ingredient.sourceEngine.contains("SAFETY")) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = if (ingredient.sourceEngine.contains("OFFLINE")) stringResource(R.string.result_offline_rules) else stringResource(R.string.result_safety_rules),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class ProfileVerdictSummary(
    val name: String,
    val tier: RiskTier,
    val triggers: Int,
    val cautions: Int
)

private data class Tuple5<A, B, C, D, E>(
    val a: A,
    val b: B,
    val c: C,
    val d: D,
    val e: E
)
