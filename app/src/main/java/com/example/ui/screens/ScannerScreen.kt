package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ai.UsageQuotaSnapshot
import com.example.data.FamilyProfile
import com.example.data.SampleLabelPresets
import com.example.data.ScanRecord
import com.example.engine.OcrScript
import com.example.ui.ScanSessionState
import com.example.ui.components.QuotaStatusPill
import com.example.ui.components.SoftNudgeBanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay

private const val TAG = "ScannerScreen"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerScreen(
    profiles: List<FamilyProfile>,
    scanSession: ScanSessionState,
    quota: UsageQuotaSnapshot,
    offlineTravelMode: Boolean,
    ocrScript: OcrScript,
    compareAnchor: ScanRecord?,
    onToggleOfflineMode: (Boolean) -> Unit,
    onSelectOcrScript: (OcrScript) -> Unit,
    onEnableEcoLite: () -> Unit,
    onOpenPlanSheet: () -> Unit,
    onCancelCompareAnchor: () -> Unit,
    onToggleProfile: (FamilyProfile) -> Unit,
    onManageShieldClick: () -> Unit,
    onDecodeBitmap: (Bitmap) -> Unit,
    onDecodeText: (String, String?) -> Unit,
    onLookupBarcode: (String) -> Unit,
    onDismissError: () -> Unit,
    onSignOutClick: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var cameraBindFailed by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            loadBitmapFromUri(context, uri)?.let { bmp ->
                onDecodeBitmap(bmp)
            }
        }
    }

    var showPasteSheet by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }
    var isCapturingFrame by remember { mutableStateOf(false) }
    var focusTapOffset by remember { mutableStateOf<Offset?>(null) }
    var detectedBarcode by remember { mutableStateOf<String?>(null) }

    val isDecoding = scanSession is ScanSessionState.Decoding
    val activeCount = remember(profiles) { profiles.count { it.active } }

    // Auto-clear tap-to-focus reticle after 900ms
    LaunchedEffect(focusTapOffset) {
        if (focusTapOffset != null) {
            delay(900)
            focusTapOffset = null
        }
    }

    // Auto-clear detected barcode pill if barcode moves out of frame
    LaunchedEffect(detectedBarcode) {
        if (detectedBarcode != null) {
            delay(4500)
            detectedBarcode = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Editorial Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (activeCount > 0) {
                        stringResource(R.string.scanner_profiles_active, activeCount)
                    } else {
                        stringResource(R.string.tagline)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                QuotaStatusPill(
                    quota = quota,
                    onClick = onOpenPlanSheet
                )
                FilterChip(
                    selected = offlineTravelMode,
                    onClick = { onToggleOfflineMode(!offlineTravelMode) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.FlightTakeoff,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    label = {
                        Text(
                            text = if (offlineTravelMode) stringResource(R.string.scanner_offline_short) else stringResource(R.string.scanner_travel_short),
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondary,
                        selectedLabelColor = MaterialTheme.colorScheme.onSecondary,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    modifier = Modifier.testTag("offline_mode_toggle")
                )
                IconButton(
                    onClick = onSignOutClick,
                    modifier = Modifier.testTag("sign_out_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Logout,
                        contentDescription = stringResource(R.string.sign_out),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Stage 1 Proactive Soft Nudge Banner (at >= 80% daily quota, before exhaustion)
        SoftNudgeBanner(
            quota = quota,
            onEnableEcoLite = onEnableEcoLite,
            onOpenPlanSheet = onOpenPlanSheet
        )

        // Compare Mode Anchor Banner when scanning Product B
        AnimatedVisibility(visible = compareAnchor != null) {
            val anchor = compareAnchor
            if (anchor != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Balance,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.scanner_compare_banner, anchor.productName),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onCancelCompareAnchor,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cd_cancel_compare),
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        }

        // Optional Offline OCR Script Selector Strip
        AnimatedVisibility(visible = offlineTravelMode) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            ) {
                item {
                    Text(
                        text = stringResource(R.string.scanner_ocr_script),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(OcrScript.entries) { script ->
                    FilterChip(
                        selected = ocrScript == script,
                        onClick = { onSelectOcrScript(script) },
                        label = { Text(script.badge, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.height(30.dp)
                    )
                }
            }
        }

        // Active Family Shield Strip
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.nav_shield),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
            items(profiles, key = { it.id }) { profile ->
                FilterChip(
                    selected = profile.active,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleProfile(profile)
                    },
                    label = {
                        Text(
                            text = profile.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.testTag("shield_chip_${profile.id}")
                )
            }
            item {
                FilledTonalButton(
                    onClick = onManageShieldClick,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("manage_shield_shortcut")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (profiles.isEmpty()) stringResource(R.string.scanner_add_profile) else stringResource(R.string.action_edit),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Main Macro Viewfinder Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xFF0B1C17))
        ) {
            if (hasCameraPermission && !cameraBindFailed) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(cameraRef, previewViewRef) {
                            detectTapGestures { offset ->
                                focusTapOffset = offset
                                val pv = previewViewRef ?: return@detectTapGestures
                                val cam = cameraRef ?: return@detectTapGestures
                                try {
                                    val point = pv.meteringPointFactory.createPoint(offset.x, offset.y)
                                    val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                                        .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                        .build()
                                    cam.cameraControl.startFocusAndMetering(action)
                                } catch (e: Exception) {
                                    Log.w(TAG, "Tap-to-focus skipped: ${e.message}")
                                }
                            }
                        }
                ) {
                    CameraXMacroPreview(
                        torchEnabled = torchEnabled,
                        zoomRatio = zoomRatio,
                        enableBarcodeAnalysis = !isDecoding,
                        onBarcodeDetected = { code ->
                            if (!isDecoding) {
                                detectedBarcode = code
                            }
                        },
                        onCameraBound = { cam, capture, pv ->
                            cameraRef = cam
                            imageCaptureRef = capture
                            previewViewRef = pv
                            cameraBindFailed = false
                        },
                        onBindError = {
                            cameraBindFailed = true
                        }
                    )

                    // Animated optical viewfinder overlay + sweeping scan beam + tap-to-focus ring
                    AnimatedViewfinderOverlay(
                        isIdle = !isDecoding,
                        focusTapOffset = focusTapOffset
                    )

                    // Top floating hint + Torch toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.62f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = if (offlineTravelMode) {
                                    stringResource(R.string.scanner_offline_hint)
                                } else {
                                    stringResource(R.string.scanner_frame_hint)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (offlineTravelMode) Color(0xFF5CE1A6) else Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }

                        FilledTonalIconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                torchEnabled = !torchEnabled
                            },
                            modifier = Modifier.testTag("torch_toggle_button")
                        ) {
                            Icon(
                                imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                contentDescription = stringResource(R.string.cd_toggle_torch)
                            )
                        }
                    }

                    // Floating Live Barcode Detected Action Pill
                    val liveCode = detectedBarcode
                    androidx.compose.animation.AnimatedVisibility(
                        visible = liveCode != null && !isDecoding,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(180)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 72.dp, start = 20.dp, end = 20.dp)
                    ) {
                        if (liveCode != null) {
                            Button(
                                onClick = {
                                    detectedBarcode = null
                                    onLookupBarcode(liveCode)
                                },
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF0D3B2E),
                                    contentColor = Color(0xFF5CE1A6)
                                ),
                                modifier = Modifier.testTag("live_barcode_lookup_pill")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.QrCodeScanner,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.scanner_barcode_pill, liveCode),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }

                    // Macro Zoom Slider at bottom of viewfinder
                    Surface(
                        color = Color.Black.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ZoomIn,
                                contentDescription = stringResource(R.string.cd_macro_zoom),
                                tint = Color(0xFF5CE1A6),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Slider(
                                value = zoomRatio,
                                onValueChange = { zoomRatio = it },
                                valueRange = 1f..4f,
                                colors = SliderDefaults.colors(
                                    thumbColor = Color(0xFF5CE1A6),
                                    activeTrackColor = Color(0xFF5CE1A6),
                                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${"%.1f".format(zoomRatio)}x",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }
            } else {
                CameraPermissionFallback(
                    cameraUnavailable = cameraBindFailed,
                    onRequestPermission = {
                        cameraBindFailed = false
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    },
                    onPickPhoto = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onOpenPaste = { showPasteSheet = true }
                )
            }

            // Animated Decoding Radar Scrim
            androidx.compose.animation.AnimatedVisibility(
                visible = isDecoding,
                enter = fadeIn(tween(220)),
                exit = fadeOut(tween(220)),
                modifier = Modifier.fillMaxSize()
            ) {
                val msg = (scanSession as? ScanSessionState.Decoding)?.statusMessage
                    ?: stringResource(R.string.scanner_decoding_default)
                DecodingRadarOverlay(statusMessage = msg)
            }
        }

        // Error Banner if decoding failed
        AnimatedVisibility(visible = scanSession is ScanSessionState.Error) {
            val errorMsg = (scanSession as? ScanSessionState.Error)?.message.orEmpty()
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = errorMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismissError) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_dismiss_error),
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }

        // Bottom Capture Controls Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                enabled = !isDecoding,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("pick_photo_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.scanner_pick_photo))
            }

            Button(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    val capture = imageCaptureRef
                    if (hasCameraPermission && !cameraBindFailed && capture != null && !isCapturingFrame) {
                        isCapturingFrame = true
                        captureCroppedFrame(
                            context = context,
                            imageCapture = capture,
                            onCaptured = { bmp ->
                                isCapturingFrame = false
                                onDecodeBitmap(bmp)
                            },
                            onError = { err ->
                                isCapturingFrame = false
                                Log.e(TAG, "Frame capture failed: $err")
                                showPasteSheet = true
                            }
                        )
                    } else {
                        showPasteSheet = true
                    }
                },
                enabled = !isDecoding && !isCapturingFrame,
                shape = CircleShape,
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp),
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 14.dp),
                modifier = Modifier
                    .height(56.dp)
                    .testTag("capture_label_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DocumentScanner,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.scanner_capture),
                    style = MaterialTheme.typography.titleSmall
                )
            }

            FilledTonalButton(
                onClick = { showPasteSheet = true },
                enabled = !isDecoding,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("paste_label_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.TextFields,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.scanner_text_btn))
            }
        }
    }

    if (showPasteSheet) {
        BackHandler { showPasteSheet = false }
        PasteAndSampleLabelSheet(
            onDismiss = { showPasteSheet = false },
            onSubmit = { text, hintName ->
                showPasteSheet = false
                onDecodeText(text, hintName)
            },
            onSubmitBarcode = { code ->
                showPasteSheet = false
                onLookupBarcode(code)
            }
        )
    }
}

@Composable
private fun AnimatedViewfinderOverlay(
    isIdle: Boolean,
    focusTapOffset: Offset?
) {
    val scanTransition = rememberInfiniteTransition(label = "scanBeam")
    val beamYFraction by scanTransition.animateFloat(
        initialValue = 0.05f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "beamY"
    )
    val bracketAlpha by scanTransition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bracketAlpha"
    )

    val focusRingScale = remember { Animatable(1.45f) }
    LaunchedEffect(focusTapOffset) {
        if (focusTapOffset != null) {
            focusRingScale.snapTo(1.45f)
            focusRingScale.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
            )
        }
    }

    val mintAccent = Color(0xFF5CE1A6)

    Canvas(modifier = Modifier.fillMaxSize()) {
        val boxW = size.width * 0.86f
        val boxH = size.height * 0.56f
        val left = (size.width - boxW) / 2f
        val top = (size.height - boxH) / 2f
        val cornerLen = 28.dp.toPx()
        val strokeW = 3.5.dp.toPx()

        // Subtle outer border
        drawRoundRect(
            color = Color.White.copy(alpha = 0.24f),
            topLeft = Offset(left, top),
            size = Size(boxW, boxH),
            cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
            style = Stroke(width = 1.dp.toPx())
        )

        // Live sweeping optical laser beam
        if (isIdle) {
            val y = top + boxH * beamYFraction
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        mintAccent.copy(alpha = 0.65f),
                        Color.White.copy(alpha = 0.8f),
                        mintAccent.copy(alpha = 0.65f),
                        Color.Transparent
                    ),
                    startX = left,
                    endX = left + boxW
                ),
                start = Offset(left + 12.dp.toPx(), y),
                end = Offset(left + boxW - 12.dp.toPx(), y),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        val bracketColor = mintAccent.copy(alpha = bracketAlpha)
        drawLine(bracketColor, Offset(left, top + cornerLen), Offset(left, top), strokeW, StrokeCap.Round)
        drawLine(bracketColor, Offset(left, top), Offset(left + cornerLen, top), strokeW, StrokeCap.Round)
        drawLine(bracketColor, Offset(left + boxW - cornerLen, top), Offset(left + boxW, top), strokeW, StrokeCap.Round)
        drawLine(bracketColor, Offset(left + boxW, top), Offset(left + boxW, top + cornerLen), strokeW, StrokeCap.Round)
        drawLine(bracketColor, Offset(left, top + boxH - cornerLen), Offset(left, top + boxH), strokeW, StrokeCap.Round)
        drawLine(bracketColor, Offset(left, top + boxH), Offset(left + cornerLen, top + boxH), strokeW, StrokeCap.Round)
        drawLine(bracketColor, Offset(left + boxW - cornerLen, top + boxH), Offset(left + boxW, top + boxH), strokeW, StrokeCap.Round)
        drawLine(bracketColor, Offset(left + boxW, top + boxH - cornerLen), Offset(left + boxW, top + boxH), strokeW, StrokeCap.Round)

        // Tap-to-focus reticle ring
        if (focusTapOffset != null) {
            drawCircle(
                color = mintAccent,
                radius = 28.dp.toPx() * focusRingScale.value,
                center = focusTapOffset,
                style = Stroke(width = 2.dp.toPx())
            )
            drawCircle(
                color = mintAccent.copy(alpha = 0.4f),
                radius = 4.dp.toPx(),
                center = focusTapOffset
            )
        }
    }
}

@Composable
private fun DecodingRadarOverlay(statusMessage: String) {
    val radar = rememberInfiniteTransition(label = "decodeRadar")
    val ring1 by radar.animateFloat(
        initialValue = 0.4f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart),
        label = "ring1"
    )
    val ring2 by radar.animateFloat(
        initialValue = 0.4f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(tween(1300, delayMillis = 650, easing = LinearEasing), RepeatMode.Restart),
        label = "ring2"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xCC071A14)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(28.dp)
        ) {
            Box(
                modifier = Modifier.size(96.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val maxR = size.minDimension * 0.45f
                    drawCircle(
                        color = Color(0xFF5CE1A6).copy(alpha = (1.4f - ring1).coerceIn(0f, 0.8f)),
                        radius = maxR * ring1,
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                    drawCircle(
                        color = Color(0xFF5CE1A6).copy(alpha = (1.4f - ring2).coerceIn(0f, 0.8f)),
                        radius = maxR * ring2,
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF14523F),
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.DocumentScanner,
                            contentDescription = null,
                            tint = Color(0xFF5CE1A6),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = statusMessage,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.scanner_decoding_sub),
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFAEEBD0)
            )
        }
    }
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraXMacroPreview(
    torchEnabled: Boolean,
    zoomRatio: Float,
    enableBarcodeAnalysis: Boolean,
    onBarcodeDetected: (String) -> Unit,
    onCameraBound: (Camera, ImageCapture, PreviewView) -> Unit,
    onBindError: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    val currentEnableBarcode by rememberUpdatedState(enableBarcodeAnalysis)
    val currentBarcodeCallback by rememberUpdatedState(onBarcodeDetected)

    DisposableEffect(lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val barcodeScanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(
                    Barcode.FORMAT_EAN_13,
                    Barcode.FORMAT_EAN_8,
                    Barcode.FORMAT_UPC_A,
                    Barcode.FORMAT_UPC_E,
                    Barcode.FORMAT_CODE_128
                )
                .build()
        )
        var lastAnalyzedMs = 0L

        val listener = Runnable {
            try {
                val cameraProvider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { analysis ->
                        analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                            val now = System.currentTimeMillis()
                            val mediaImage = imageProxy.image
                            if (!currentEnableBarcode || mediaImage == null || now - lastAnalyzedMs < 550L) {
                                imageProxy.close()
                                return@setAnalyzer
                            }
                            lastAnalyzedMs = now
                            val inputImage = InputImage.fromMediaImage(
                                mediaImage,
                                imageProxy.imageInfo.rotationDegrees
                            )
                            barcodeScanner.process(inputImage)
                                .addOnSuccessListener { barcodes ->
                                    val code = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue?.trim()
                                    if (!code.isNullOrBlank() && code.length >= 6) {
                                        mainExecutor.execute { currentBarcodeCallback(code) }
                                    }
                                }
                                .addOnCompleteListener {
                                    imageProxy.close()
                                }
                        }
                    }

                cameraProvider.unbindAll()
                val camera = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageCapture,
                    imageAnalysis
                )
                boundCamera = camera
                onCameraBound(camera, imageCapture, previewView)
            } catch (e: Exception) {
                Log.e(TAG, "CameraX binding failed", e)
                onBindError()
            }
        }
        cameraProviderFuture.addListener(listener, mainExecutor)
        onDispose {
            try {
                if (cameraProviderFuture.isDone) {
                    cameraProviderFuture.get().unbindAll()
                }
            } catch (_: Exception) {
            }
            runCatching { barcodeScanner.close() }
            runCatching { analysisExecutor.shutdown() }
        }
    }

    DisposableEffect(boundCamera, torchEnabled) {
        try {
            boundCamera?.cameraControl?.enableTorch(torchEnabled)
        } catch (_: Exception) {
        }
        onDispose {}
    }

    DisposableEffect(boundCamera, zoomRatio) {
        try {
            val maxZoom = boundCamera?.cameraInfo?.zoomState?.value?.maxZoomRatio ?: 4f
            boundCamera?.cameraControl?.setZoomRatio(zoomRatio.coerceIn(1f, maxZoom))
        } catch (_: Exception) {
        }
        onDispose {}
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun CameraPermissionFallback(
    cameraUnavailable: Boolean,
    onRequestPermission: () -> Unit,
    onPickPhoto: () -> Unit,
    onOpenPaste: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF102E24), Color(0xFF0A1D17))
                )
            )
            .verticalScroll(rememberScrollState())
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = Color(0xFF5CE1A6).copy(alpha = 0.16f),
            modifier = Modifier.size(76.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = null,
                    tint = Color(0xFF5CE1A6),
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = if (cameraUnavailable) stringResource(R.string.scanner_camera_unavailable) else stringResource(R.string.scanner_camera_ready_title),
            style = MaterialTheme.typography.titleLarge,
            color = Color.White
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.scanner_camera_denied),
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.78f)
        )
        Spacer(modifier = Modifier.height(20.dp))
        if (!cameraUnavailable) {
            Button(
                onClick = onRequestPermission,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.testTag("enable_camera_button")
            ) {
                Text(stringResource(R.string.scanner_enable_camera))
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton(onClick = onPickPhoto) {
                Text(stringResource(R.string.scanner_pick_photo))
            }
            FilledTonalButton(onClick = onOpenPaste) {
                Text(stringResource(R.string.scanner_paste_text))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PasteAndSampleLabelSheet(
    onDismiss: () -> Unit,
    onSubmit: (String, String?) -> Unit,
    onSubmitBarcode: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var productName by remember { mutableStateOf("") }
    var rawText by remember { mutableStateOf("") }
    var barcodeInput by remember { mutableStateOf("") }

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
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = stringResource(R.string.scanner_sheet_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.scanner_sheet_sub),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Quick Barcode Lookup Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = barcodeInput,
                    onValueChange = { barcodeInput = it.filter { ch -> ch.isDigit() }.take(18) },
                    label = { Text(stringResource(R.string.scanner_barcode_label)) },
                    placeholder = { Text(stringResource(R.string.scanner_barcode_placeholder)) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("barcode_manual_input")
                )
                FilledTonalButton(
                    onClick = { onSubmitBarcode(barcodeInput) },
                    enabled = barcodeInput.length >= 6,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .height(54.dp)
                        .testTag("barcode_manual_lookup_button")
                ) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.scanner_barcode_lookup))
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedTextField(
                value = productName,
                onValueChange = { productName = it },
                label = { Text(stringResource(R.string.scanner_product_name_opt)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("paste_product_name_input")
            )

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = rawText,
                onValueChange = { rawText = it },
                label = { Text(stringResource(R.string.scanner_ingredients_input)) },
                minLines = 4,
                maxLines = 7,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("paste_ingredients_input")
            )

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = { onSubmit(rawText, productName.ifBlank { null }) },
                enabled = rawText.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("decode_pasted_text_button")
            ) {
                Text(stringResource(R.string.scanner_decode_text_btn), style = MaterialTheme.typography.titleSmall)
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = stringResource(R.string.scanner_try_sample),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(8.dp))

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SampleLabelPresets.items.forEach { preset ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSubmit(preset.rawText, preset.title) }
                            .testTag("sample_preset_${preset.id}")
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = preset.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = preset.languageBadge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = preset.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))
        }
    }
}

private fun captureCroppedFrame(
    context: Context,
    imageCapture: ImageCapture,
    onCaptured: (Bitmap) -> Unit,
    onError: (String) -> Unit
) {
    val executor = ContextCompat.getMainExecutor(context)
    imageCapture.takePicture(
        executor,
        object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    val cropped = image.use { proxy ->
                        val rotation = proxy.imageInfo.rotationDegrees
                        val buffer: ByteBuffer = proxy.planes[0].buffer
                        val bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)

                        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            ?: return@use null
                        val rotated = if (rotation != 0) {
                            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                        } else {
                            decoded
                        }
                        val cropW = (rotated.width * 0.88f).toInt().coerceAtLeast(1)
                        val cropH = (rotated.height * 0.62f).toInt().coerceAtLeast(1)
                        val left = ((rotated.width - cropW) / 2).coerceAtLeast(0)
                        val top = ((rotated.height - cropH) / 2).coerceAtLeast(0)
                        Bitmap.createBitmap(rotated, left, top, cropW, cropH)
                    }
                    if (cropped != null) {
                        onCaptured(cropped)
                    } else {
                        onError("Could not decode camera frame")
                    }
                } catch (e: Exception) {
                    onError(e.localizedMessage ?: "Capture processing failed")
                }
            }

            override fun onError(exception: ImageCaptureException) {
                onError(exception.localizedMessage ?: "Camera capture failed")
            }
        }
    )
}

private fun loadBitmapFromUri(context: Context, uri: Uri): Bitmap? {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                // Software allocator ensures safe pixel access for Bitmap scaling & Gemini encoding
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = true
            }
        } else {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to load selected photo", e)
        null
    }
}
