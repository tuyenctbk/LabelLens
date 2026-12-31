package com.example.update

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

@Composable
fun InAppUpdateOverlay(
    controller: InAppUpdateController,
    modifier: Modifier = Modifier
) {
    val state by controller.uiState.collectAsState()
    val isReady = state.status == InAppUpdateStatus.DOWNLOADED
    val isAvailable = state.status == InAppUpdateStatus.UPDATE_AVAILABLE && !state.isImmediateRequired
    val isDownloading = state.status == InAppUpdateStatus.DOWNLOADING
    val isInstalling = state.status == InAppUpdateStatus.INSTALLING
    val visible = isReady || isAvailable || isDownloading || isInstalling

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = tween(220)) + slideInVertically { it / 2 },
            exit = fadeOut(animationSpec = tween(180)) + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            val title = when {
                isReady -> stringResource(R.string.in_app_update_ready_title)
                isInstalling -> stringResource(R.string.in_app_update_installing)
                isDownloading -> {
                    val pct = state.downloadProgressPercent
                    if (pct != null) {
                        stringResource(R.string.in_app_update_downloading_progress, pct)
                    } else {
                        stringResource(R.string.in_app_update_downloading)
                    }
                }
                else -> stringResource(R.string.in_app_update_available_title)
            }
            val desc = when {
                isReady -> stringResource(R.string.in_app_update_ready_desc)
                isAvailable -> stringResource(R.string.in_app_update_available_desc)
                else -> null
            }
            val actionLabel = when {
                isReady -> stringResource(R.string.in_app_update_btn_restart)
                isAvailable -> stringResource(R.string.in_app_update_btn_update)
                else -> null
            }
            val dismissLabel = stringResource(R.string.in_app_update_btn_dismiss)

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        if (desc != null) {
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                    if (actionLabel != null) {
                        Button(
                            onClick = {
                                if (isReady) controller.completeUpdate()
                                else controller.startAvailableUpdate()
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(text = actionLabel, fontSize = 12.sp)
                        }
                    }
                    if (isReady || isAvailable) {
                        TextButton(
                            onClick = { controller.dismissBanner() },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.semantics { contentDescription = dismissLabel }
                        ) {
                            Text(
                                text = "×",
                                fontSize = 18.sp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun InAppUpdateHost(
    controller: InAppUpdateController,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(modifier = modifier.fillMaxSize()) {
        content()
        InAppUpdateOverlay(controller = controller)
    }
}
