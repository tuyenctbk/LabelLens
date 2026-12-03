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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.RiskTier
import com.example.data.ScanRecord
import com.example.ui.UiState
import com.example.ui.theme.LocalVerdictColors
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Locale

import androidx.annotation.StringRes

private enum class HistoryFilter(@StringRes val labelRes: Int) {
    ALL(R.string.history_filter_all),
    SAVED(R.string.history_filter_saved),
    TRIGGERS(R.string.history_filter_triggers),
    CAUTION(R.string.history_filter_caution),
    CLEAR(R.string.history_filter_clear)
}

@Composable
fun ScanHistoryScreen(
    scansState: UiState<List<ScanRecord>>,
    onOpenScan: (ScanRecord) -> Unit,
    onCompareScans: (ScanRecord, ScanRecord) -> Unit,
    onToggleFavorite: (ScanRecord) -> Unit,
    onDeleteScan: (String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(HistoryFilter.ALL) }
    var pendingDeleteScan by remember { mutableStateOf<ScanRecord?>(null) }
    var compareMode by remember { mutableStateOf(false) }
    var selectedForCompare by remember { mutableStateOf<List<ScanRecord>>(emptyList()) }

    BackHandler(enabled = compareMode) {
        compareMode = false
        selectedForCompare = emptyList()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.history_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                val allScans = (scansState as? UiState.Success)?.data
                if (allScans != null && allScans.size >= 2) {
                    FilledTonalButton(
                        onClick = {
                            compareMode = !compareMode
                            selectedForCompare = emptyList()
                        },
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(34.dp)
                            .testTag("history_compare_mode_button")
                    ) {
                        Icon(
                            imageVector = if (compareMode) Icons.Rounded.Close else Icons.Rounded.Balance,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (compareMode) stringResource(R.string.action_cancel) else stringResource(R.string.action_compare),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                } else if (allScans != null && allScans.isNotEmpty()) {
                    val clearCount = allScans.count { it.tierEnum() == RiskTier.CLEAR }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = stringResource(R.string.history_stats, allScans.size, clearCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            if (compareMode) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = when (selectedForCompare.size) {
                                0 -> stringResource(R.string.history_compare_pick_two)
                                1 -> stringResource(R.string.history_compare_pick_one, selectedForCompare[0].productName.take(18))
                                else -> stringResource(R.string.history_compare_ready)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        if (selectedForCompare.size == 2) {
                            Button(
                                onClick = {
                                    onCompareScans(selectedForCompare[0], selectedForCompare[1])
                                    compareMode = false
                                    selectedForCompare = emptyList()
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Text(stringResource(R.string.action_compare), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.history_search_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cd_clear_search)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("history_search_input")
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(HistoryFilter.entries) { filter ->
                    FilterChip(
                        selected = activeFilter == filter,
                        onClick = { activeFilter = filter },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        label = { Text(stringResource(filter.labelRes)) }
                    )
                }
            }
        }

        when (scansState) {
            is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            is UiState.Error -> {
                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(scansState.message, color = MaterialTheme.colorScheme.error)
                }
            }
            is UiState.Success -> {
                val filtered = remember(scansState.data, searchQuery, activeFilter) {
                    val q = searchQuery.trim().lowercase()
                    scansState.data.filter { item ->
                        val matchesFilter = when (activeFilter) {
                            HistoryFilter.ALL -> true
                            HistoryFilter.SAVED -> item.favorite
                            HistoryFilter.TRIGGERS -> item.tierEnum() == RiskTier.TRIGGER
                            HistoryFilter.CAUTION -> item.tierEnum() == RiskTier.CAUTION
                            HistoryFilter.CLEAR -> item.tierEnum() == RiskTier.CLEAR
                        }
                        val matchesSearch = q.isEmpty() ||
                            item.productName.lowercase().contains(q) ||
                            item.plainEnglishSummary.lowercase().contains(q) ||
                            item.detectedLanguage.lowercase().contains(q) ||
                            item.rawExtractedText.lowercase().contains(q)
                        matchesFilter && matchesSearch
                    }
                }

                if (filtered.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(64.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = if (scansState.data.isEmpty()) {
                                stringResource(R.string.history_empty_title)
                            } else {
                                stringResource(R.string.history_no_matches_title)
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (scansState.data.isEmpty()) {
                                stringResource(R.string.history_empty_subtitle)
                            } else {
                                stringResource(R.string.history_no_matches_sub)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(filtered, key = { it.id }) { scan ->
                            val isSelectedForCompare = selectedForCompare.any { it.id == scan.id }
                            HistoryScanCard(
                                scan = scan,
                                compareMode = compareMode,
                                isSelectedForCompare = isSelectedForCompare,
                                onClick = {
                                    if (compareMode) {
                                        selectedForCompare = if (isSelectedForCompare) {
                                            selectedForCompare.filterNot { it.id == scan.id }
                                        } else if (selectedForCompare.size < 2) {
                                            val updated = selectedForCompare + scan
                                            if (updated.size == 2) {
                                                onCompareScans(updated[0], updated[1])
                                                compareMode = false
                                                emptyList()
                                            } else {
                                                updated
                                            }
                                        } else {
                                            selectedForCompare
                                        }
                                    } else {
                                        onOpenScan(scan)
                                    }
                                },
                                onToggleFavorite = { onToggleFavorite(scan) },
                                onDelete = { pendingDeleteScan = scan },
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                }
            }
        }
    }

    val toDelete = pendingDeleteScan
    if (toDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteScan = null },
            title = { Text(stringResource(R.string.history_delete_title)) },
            text = { Text(stringResource(R.string.history_delete_body, toDelete.productName)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteScan(toDelete.id)
                        pendingDeleteScan = null
                    }
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteScan = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun HistoryScanCard(
    scan: ScanRecord,
    compareMode: Boolean,
    isSelectedForCompare: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val verdictColors = LocalVerdictColors.current
    val tier = scan.tierEnum()
    val (dotColor, chipBg, chipFg) = when (tier) {
        RiskTier.TRIGGER -> Triple(verdictColors.triggerText, verdictColors.triggerBg, verdictColors.triggerText)
        RiskTier.CAUTION -> Triple(verdictColors.cautionText, verdictColors.cautionBg, verdictColors.cautionText)
        RiskTier.CLEAR -> Triple(verdictColors.clearText, verdictColors.clearBg, verdictColors.clearText)
    }

    val formattedDate = remember(scan.createdAt, scan.updatedAt) {
        val ts = scan.createdAt ?: scan.updatedAt ?: Timestamp.now()
        SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(ts.toDate())
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelectedForCompare) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            width = if (isSelectedForCompare) 2.dp else 1.dp,
            color = if (isSelectedForCompare) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("history_card_${scan.id}")
    ) {
        Column(modifier = Modifier.padding(15.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (compareMode) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = if (isSelectedForCompare) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = scan.productName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${scan.detectedLanguage} • ${stringResource(scan.categoryEnum().labelRes)} • $formattedDate",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = chipBg
                ) {
                    Text(
                        text = stringResource(tier.labelRes),
                        style = MaterialTheme.typography.labelSmall,
                        color = chipFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = scan.plainEnglishSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.result_counts, scan.flaggedCount, scan.cautionCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row {
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (scan.favorite) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = stringResource(R.string.cd_bookmark_scan),
                            tint = if (scan.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.action_delete),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}
