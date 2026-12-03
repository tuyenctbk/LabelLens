package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.RoutineTime
import com.example.data.RuleCatalogs
import com.example.data.ShelfProduct
import com.example.data.StepCategory
import com.example.engine.DeterministicRuleEngine
import com.example.ui.UiState

@Composable
fun SkincareShelfScreen(
    shelfState: UiState<List<ShelfProduct>>,
    onSaveProduct: (ShelfProduct) -> Unit,
    onDeleteProduct: (String) -> Unit
) {
    var filterTime by remember { mutableStateOf<RoutineTime?>(null) }
    var editingProduct by remember { mutableStateOf<ShelfProduct?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }
    var pendingDeleteProduct by remember { mutableStateOf<ShelfProduct?>(null) }

    val haptics = LocalHapticFeedback.current
    val showFab = (shelfState as? UiState.Success)?.data?.isNotEmpty() == true

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                Text(
                    text = stringResource(R.string.shelf_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.shelf_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                val chipColors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.primary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = filterTime == null,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            filterTime = null
                        },
                        colors = chipColors,
                        label = { Text(stringResource(R.string.shelf_filter_all)) }
                    )
                    FilterChip(
                        selected = filterTime == RoutineTime.AM,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            filterTime = RoutineTime.AM
                        },
                        colors = chipColors,
                        label = { Text(stringResource(R.string.shelf_filter_am)) },
                        leadingIcon = { Icon(Icons.Rounded.WbSunny, null, Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = filterTime == RoutineTime.PM,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            filterTime = RoutineTime.PM
                        },
                        colors = chipColors,
                        label = { Text(stringResource(R.string.shelf_filter_pm)) },
                        leadingIcon = { Icon(Icons.Rounded.NightsStay, null, Modifier.size(16.dp)) }
                    )
                }
            }

            when (shelfState) {
                is UiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                is UiState.Error -> {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(shelfState.message, color = MaterialTheme.colorScheme.error)
                    }
                }
                is UiState.Success -> {
                    val allProducts = shelfState.data
                    val internalConflicts = remember(allProducts) {
                        DeterministicRuleEngine.evaluateShelfInternalConflicts(allProducts)
                    }
                    val visible = remember(allProducts, filterTime) {
                        when (filterTime) {
                            null -> allProducts
                            RoutineTime.AM -> allProducts.filter { it.timeEnum() == RoutineTime.AM || it.timeEnum() == RoutineTime.BOTH }
                            RoutineTime.PM -> allProducts.filter { it.timeEnum() == RoutineTime.PM || it.timeEnum() == RoutineTime.BOTH }
                            RoutineTime.BOTH -> allProducts.filter { it.timeEnum() == RoutineTime.BOTH }
                        }
                    }

                    if (allProducts.isEmpty()) {
                        EmptyShelfState(
                            onAddClick = {
                                isCreatingNew = true
                                editingProduct = ShelfProduct()
                            }
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (internalConflicts.isNotEmpty()) {
                                item {
                                    Card(
                                        shape = RoundedCornerShape(18.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(14.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Science,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.secondary
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = stringResource(R.string.shelf_clash_title),
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(6.dp))
                                            internalConflicts.forEach { msg ->
                                                Text(
                                                    text = "• $msg",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            items(visible, key = { it.id }) { item ->
                                ShelfProductCard(
                                    product = item,
                                    onEdit = {
                                        isCreatingNew = false
                                        editingProduct = item
                                    },
                                    onDelete = { pendingDeleteProduct = item },
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showFab) {
            ExtendedFloatingActionButton(
                onClick = {
                    isCreatingNew = true
                    editingProduct = ShelfProduct()
                },
                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.shelf_add_product)) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .testTag("add_shelf_product_fab")
            )
        }
    }

    val toDelete = pendingDeleteProduct
    if (toDelete != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingDeleteProduct = null },
            title = { Text(stringResource(R.string.shelf_delete_title)) },
            text = { Text(stringResource(R.string.shelf_delete_body, toDelete.productName)) },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        onDeleteProduct(toDelete.id)
                        pendingDeleteProduct = null
                    }
                ) {
                    Text(stringResource(R.string.action_remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { pendingDeleteProduct = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    val target = editingProduct
    if (target != null) {
        BackHandler { editingProduct = null }
        ShelfProductEditorSheet(
            initial = target,
            isNew = isCreatingNew,
            onDismiss = { editingProduct = null },
            onSave = { updated ->
                onSaveProduct(updated)
                editingProduct = null
            }
        )
    }
}

@Composable
private fun EmptyShelfState(onAddClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_empty_shelf_1796170623737),
            contentDescription = stringResource(R.string.cd_empty_shelf_art),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp)
                .clip(RoundedCornerShape(22.dp))
        )
        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = stringResource(R.string.shelf_empty_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.shelf_empty_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(18.dp))
        Button(
            onClick = onAddClick,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("empty_add_shelf_button")
        ) {
            Text(stringResource(R.string.shelf_empty_cta))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShelfProductCard(
    product: ShelfProduct,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = product.productName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val stepLabel = stringResource(product.stepEnum().labelRes)
                    val meta = buildString {
                        if (product.brand.isNotBlank()) append("${product.brand} • ")
                        append(stepLabel)
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = stringResource(product.timeEnum().labelRes),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            if (product.activeKeys.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    product.activeKeys.forEach { key ->
                        val activeLabel = RuleCatalogs.labelResForKey(key)?.let { stringResource(it) } ?: RuleCatalogs.labelForKey(key)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = activeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            if (product.notes.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = product.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.action_edit), tint = MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.action_delete), tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ShelfProductEditorSheet(
    initial: ShelfProduct,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (ShelfProduct) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var productName by remember(initial) { mutableStateOf(initial.productName) }
    var brand by remember(initial) { mutableStateOf(initial.brand) }
    var step by remember(initial) { mutableStateOf(initial.stepEnum()) }
    var time by remember(initial) { mutableStateOf(initial.timeEnum()) }
    var selectedActives by remember(initial) { mutableStateOf(initial.activeKeys.toSet()) }
    var notes by remember(initial) { mutableStateOf(initial.notes) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp)
        ) {
            Text(
                text = if (isNew) stringResource(R.string.shelf_editor_new) else stringResource(R.string.shelf_editor_edit),
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = productName,
                onValueChange = { productName = it.take(100) },
                label = { Text(stringResource(R.string.shelf_name_label)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("shelf_name_input")
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = brand,
                onValueChange = { brand = it.take(80) },
                label = { Text(stringResource(R.string.shelf_brand_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(12.dp))
            Text(stringResource(R.string.shelf_time_title), style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoutineTime.entries.forEach { rt ->
                    FilterChip(
                        selected = time == rt,
                        onClick = { time = rt },
                        label = { Text(stringResource(rt.labelRes)) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(stringResource(R.string.shelf_step_title), style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                StepCategory.entries.forEach { sc ->
                    FilterChip(
                        selected = step == sc,
                        onClick = { step = sc },
                        label = { Text(stringResource(sc.labelRes)) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(stringResource(R.string.shelf_actives_title), style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                RuleCatalogs.activeGroups.forEach { opt ->
                    val chosen = opt.key in selectedActives
                    FilterChip(
                        selected = chosen,
                        onClick = {
                            selectedActives = if (chosen) selectedActives - opt.key else selectedActives + opt.key
                        },
                        label = { Text(stringResource(opt.labelRes)) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it.take(300) },
                label = { Text(stringResource(R.string.shelf_notes_label)) },
                maxLines = 2,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            productName = productName.trim(),
                            brand = brand.trim(),
                            stepCategory = step.name,
                            routineTime = time.name,
                            activeKeys = selectedActives.toList(),
                            notes = notes.trim()
                        )
                    )
                },
                enabled = productName.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("save_shelf_product_button")
            ) {
                Text(if (isNew) stringResource(R.string.shelf_save_btn) else stringResource(R.string.shelf_update_btn))
            }
            Spacer(modifier = Modifier.height(28.dp))
        }
    }
}
