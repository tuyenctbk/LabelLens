package com.example.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiExecutionTier
import com.example.ai.AiFeature
import com.example.ai.AiModelConfig
import com.example.ai.GeminiLabelDecoder
import com.example.ai.LabelQaMessage
import com.example.ai.LocalLabelReflexEngine
import com.example.ai.UsageQuotaManager
import com.example.ai.UsageQuotaSnapshot
import com.example.ai.WebVerificationResult
import com.example.analytics.ActiveEngagementPrompt
import com.example.analytics.AppEventName
import com.example.analytics.AppEventTracker
import com.example.analytics.AppTelemetrySummary
import com.example.analytics.EngagementPromptType
import com.example.analytics.PromptTriggerMoment
import com.example.data.FamilyProfile
import com.example.data.LabelLensRepository
import com.example.data.RiskTier
import com.example.data.RoutineTime
import com.example.data.ScanRecord
import com.example.data.ShelfProduct
import com.example.data.StepCategory
import com.example.engine.DeterministicRuleEngine
import com.example.engine.LabelHighlightOverlay
import com.example.engine.OcrScript
import com.example.engine.OcrWordBox
import com.example.engine.OnDeviceLabelScanner
import com.example.network.OpenProductLookupService
import com.example.ui.components.QuotaRecoveryRequest
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

private const val TAG = "LabelLensVM"
private const val STOP_TIMEOUT_MILLIS = 5000L

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface ScanSessionState {
    data object Idle : ScanSessionState
    data class Decoding(val statusMessage: String, val previewBitmap: Bitmap? = null) : ScanSessionState
    data class Decoded(
        val scan: ScanRecord,
        val previewBitmap: Bitmap? = null,
        val highlights: List<LabelHighlightOverlay> = emptyList(),
        val ocrBoxes: List<OcrWordBox> = emptyList(),
        val isOfflineScan: Boolean = false,
        val fromBarcode: String? = null,
        val executionTier: AiExecutionTier = AiExecutionTier.PRIMARY_CLOUD
    ) : ScanSessionState

    data class Error(val message: String) : ScanSessionState
}

sealed interface WebVerifyUiState {
    data object Idle : WebVerifyUiState
    data object Loading : WebVerifyUiState
    data class Success(val result: WebVerificationResult) : WebVerifyUiState
    data class Error(val message: String) : WebVerifyUiState
}

data class ComparePair(
    val left: ScanRecord,
    val right: ScanRecord
)

class LabelLensViewModel(
    private val repository: LabelLensRepository,
    private val decoder: GeminiLabelDecoder,
    private val quotaManager: UsageQuotaManager,
    private val eventTracker: AppEventTracker,
    private val currentUserId: String,
    private val onDeviceScanner: OnDeviceLabelScanner = OnDeviceLabelScanner(),
    private val barcodeLookupService: OpenProductLookupService = OpenProductLookupService()
) : ViewModel() {

    val profilesState: StateFlow<UiState<List<FamilyProfile>>> = repository.observeProfiles(currentUserId)
        .map<List<FamilyProfile>, UiState<List<FamilyProfile>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing profiles", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load household profiles"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val shelfState: StateFlow<UiState<List<ShelfProduct>>> = repository.observeShelf(currentUserId)
        .map<List<ShelfProduct>, UiState<List<ShelfProduct>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing skincare shelf", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load skincare shelf"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val scansState: StateFlow<UiState<List<ScanRecord>>> = repository.observeScans(currentUserId)
        .map<List<ScanRecord>, UiState<List<ScanRecord>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing scan history", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load scan history"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val quotaState: StateFlow<UsageQuotaSnapshot> = quotaManager.snapshot
    val activeEngagementPrompt: StateFlow<ActiveEngagementPrompt?> = eventTracker.activePrompt
    val telemetrySummary: StateFlow<AppTelemetrySummary> = eventTracker.telemetrySummary

    private val _scanSession = MutableStateFlow<ScanSessionState>(ScanSessionState.Idle)
    val scanSession: StateFlow<ScanSessionState> = _scanSession.asStateFlow()

    private val _offlineTravelMode = MutableStateFlow(false)
    val offlineTravelMode: StateFlow<Boolean> = _offlineTravelMode.asStateFlow()

    private val _ocrScript = MutableStateFlow(OcrScript.AUTO)
    val ocrScript: StateFlow<OcrScript> = _ocrScript.asStateFlow()

    private val _comparePair = MutableStateFlow<ComparePair?>(null)
    val comparePair: StateFlow<ComparePair?> = _comparePair.asStateFlow()

    private val _compareAnchor = MutableStateFlow<ScanRecord?>(null)
    val compareAnchor: StateFlow<ScanRecord?> = _compareAnchor.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _recoveryPrompt = MutableStateFlow<QuotaRecoveryRequest?>(null)
    val recoveryPrompt: StateFlow<QuotaRecoveryRequest?> = _recoveryPrompt.asStateFlow()

    private val _webVerifyState = MutableStateFlow<WebVerifyUiState>(WebVerifyUiState.Idle)
    val webVerifyState: StateFlow<WebVerifyUiState> = _webVerifyState.asStateFlow()

    private val _labelQaMessages = MutableStateFlow<List<LabelQaMessage>>(emptyList())
    val labelQaMessages: StateFlow<List<LabelQaMessage>> = _labelQaMessages.asStateFlow()

    private val _labelQaLoading = MutableStateFlow(false)
    val labelQaLoading: StateFlow<Boolean> = _labelQaLoading.asStateFlow()

    override fun onCleared() {
        quotaManager.stop()
        super.onCleared()
    }

    private fun resetScanAuxState() {
        _webVerifyState.value = WebVerifyUiState.Idle
        _labelQaMessages.value = emptyList()
        _labelQaLoading.value = false
    }

    fun setOfflineTravelMode(enabled: Boolean) {
        _offlineTravelMode.value = enabled
    }

    fun setOcrScript(script: OcrScript) {
        _ocrScript.value = script
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun dismissRecoveryPrompt() {
        _recoveryPrompt.value = null
    }

    private fun isBlockingOverlayActive(): Boolean {
        return _scanSession.value !is ScanSessionState.Idle ||
            _comparePair.value != null ||
            _recoveryPrompt.value != null
    }

    fun triggerManualPrompt(type: EngagementPromptType) {
        eventTracker.triggerManualPrompt(type)
    }

    fun onEngagementPromptAccepted(type: EngagementPromptType, detail: String = "") {
        eventTracker.onPromptAccepted(type, detail)
    }

    fun onEngagementPromptDismissed(type: EngagementPromptType) {
        eventTracker.onPromptDismissed(type)
    }

    fun onEngagementPromptOptOutForever(type: EngagementPromptType) {
        eventTracker.onPromptOptOutForever(type)
        _snackbarMessage.value = "Got it — we won't ask again"
    }

    fun onSubmitPrivateFeedback(rating: Int, comment: String) {
        eventTracker.logEvent(
            AppEventName.FEEDBACK_SUBMITTED,
            mapOf("rating" to "$rating", "has_comment" to "${comment.isNotBlank()}")
        )
        eventTracker.onPromptAccepted(EngagementPromptType.RATE, "private_feedback_$rating")
        _snackbarMessage.value = "Thank you for helping improve LabelLens!"
    }

    fun recordVerdictCardShared() {
        eventTracker.logEvent(AppEventName.VERDICT_CARD_SHARED)
        if (!isBlockingOverlayActive()) {
            eventTracker.maybeTriggerPrompt(
                moment = PromptTriggerMoment.POST_VERDICT_CARD_SHARED,
                isBlockingUiActive = false
            )
        }
    }

    fun dismissScanResult() {
        val wasDecoded = _scanSession.value is ScanSessionState.Decoded
        resetScanAuxState()
        _scanSession.value = ScanSessionState.Idle
        if (wasDecoded) {
            eventTracker.maybeTriggerPrompt(
                moment = PromptTriggerMoment.POST_HELPFUL_SCAN,
                isBlockingUiActive = isBlockingOverlayActive()
            )
        }
    }

    fun openHistoryScan(record: ScanRecord) {
        _comparePair.value = null
        resetScanAuxState()
        _scanSession.value = ScanSessionState.Decoded(
            scan = record,
            previewBitmap = null,
            executionTier = if (record.detectedLanguage.contains("Offline", ignoreCase = true)) {
                AiExecutionTier.LOCAL_ZERO_COST
            } else {
                AiExecutionTier.PRIMARY_CLOUD
            }
        )
    }

    fun openCompare(left: ScanRecord, right: ScanRecord) {
        _compareAnchor.value = null
        resetScanAuxState()
        _scanSession.value = ScanSessionState.Idle
        _comparePair.value = ComparePair(left = left, right = right)
        eventTracker.logEvent(AppEventName.COMPARE_COMPLETED)
    }

    fun closeCompare() {
        val hadCompare = _comparePair.value != null
        _comparePair.value = null
        if (hadCompare) {
            eventTracker.maybeTriggerPrompt(
                moment = PromptTriggerMoment.POST_COMPARE_COMPLETED,
                isBlockingUiActive = isBlockingOverlayActive()
            )
        }
    }

    fun armCompareWithNextScan(anchor: ScanRecord) {
        _compareAnchor.value = anchor
        resetScanAuxState()
        _scanSession.value = ScanSessionState.Idle
        _snackbarMessage.value = "Scan or pick a 2nd product to compare against ${anchor.productName}"
    }

    fun cancelCompareAnchor() {
        _compareAnchor.value = null
    }

    // ---- Quota, Eco Lite, Grace Credits, & Optional BYOK Controls ----

    fun setEcoLiteMode(enabled: Boolean) {
        quotaManager.setEcoLiteMode(enabled)
        _snackbarMessage.value = if (enabled) {
            "Eco Lite AI enabled — stretching your daily free allowance"
        } else {
            "Switched back to Primary AI quality"
        }
    }

    fun claimGraceCredits() {
        if (quotaManager.claimGraceCredits()) {
            _snackbarMessage.value = "Added +${AiModelConfig.GRACE_CREDITS_BONUS} free daily grace credits!"
        } else {
            _snackbarMessage.value = "Today's grace credits were already claimed — resets in ${UsageQuotaManager.formatTimeUntilMidnight()}"
        }
    }

    fun currentByokApiKey(): String = quotaManager.getByokApiKey().orEmpty()

    fun saveByokApiKey(apiKey: String) {
        quotaManager.saveByokApiKey(apiKey)
        _snackbarMessage.value = "Personal Gemini API key saved locally — BYOK pass-through active"
    }

    fun clearByokApiKey() {
        quotaManager.clearByokApiKey()
        _snackbarMessage.value = "Removed local BYOK key — returned to Free Daily Tier"
    }

    private fun activeProfilesSnapshot(): List<FamilyProfile> {
        val state = profilesState.value
        return if (state is UiState.Success) state.data.filter { it.active } else emptyList()
    }

    private fun shelfSnapshot(): List<ShelfProduct> {
        val state = shelfState.value
        return if (state is UiState.Success) state.data else emptyList()
    }

    private fun completeScanPresentation(decoded: ScanSessionState.Decoded) {
        resetScanAuxState()
        eventTracker.logEvent(
            event = if (decoded.fromBarcode != null) AppEventName.BARCODE_LOOKUP_SUCCESS else AppEventName.SCAN_SUCCESS,
            params = mapOf(
                "tier" to decoded.executionTier.name.lowercase(),
                "verdict" to decoded.scan.overallTier.lowercase(),
                "offline" to "${decoded.isOfflineScan}"
            )
        )
        val anchor = _compareAnchor.value
        if (anchor != null) {
            _compareAnchor.value = null
            _scanSession.value = ScanSessionState.Idle
            _comparePair.value = ComparePair(left = anchor, right = decoded.scan)
            eventTracker.logEvent(AppEventName.COMPARE_COMPLETED)
        } else {
            _scanSession.value = decoded
        }
    }

    // ---- Image Label Decode (Tier 1 -> Tier 2 Eco Cascade -> Tier 3 Offline ML Kit OCR) ----

    fun decodeImageLabel(bitmap: Bitmap, forceOfflineLocal: Boolean = false) {
        val activeProfiles = activeProfilesSnapshot()
        val shelf = shelfSnapshot()
        val offline = forceOfflineLocal || _offlineTravelMode.value
        val script = _ocrScript.value

        viewModelScope.launch {
            eventTracker.logEvent(AppEventName.SCAN_STARTED, mapOf("source" to if (offline) "camera_offline" else "camera_ai"))
            if (offline) {
                runLocalOfflineImageDecode(bitmap, activeProfiles, shelf, script)
                return@launch
            }

            // Quota check BEFORE spending cloud tokens
            if (!quotaManager.tryConsumeCredit(AiFeature.VISION)) {
                _recoveryPrompt.value = QuotaRecoveryRequest(
                    feature = AiFeature.VISION,
                    reasonMessage = "You've used all ${quotaState.value.effectiveLimit(AiFeature.VISION)} free cloud Vision decodes today. Claim +${AiModelConfig.GRACE_CREDITS_BONUS} bonus credits, run instant 0-credit Offline OCR, or add your own Gemini key.",
                    isRateLimit429 = false,
                    localAlternativeLabel = "Run Offline OCR Safety Scan",
                    onRetryCloud = { decodeImageLabel(bitmap, forceOfflineLocal = false) },
                    onRunLocalAlternative = { decodeImageLabel(bitmap, forceOfflineLocal = true) }
                )
                return@launch
            }

            val snap = quotaState.value
            val preferEco = snap.shouldAutoUseEcoLite(AiFeature.VISION)
            val byokKey = quotaManager.getByokApiKey()

            _scanSession.value = ScanSessionState.Decoding(
                statusMessage = if (preferEco && byokKey.isNullOrBlank()) {
                    "Eco Lite AI decoding across ${activeProfiles.size.coerceAtLeast(1)} profile(s)…"
                } else {
                    "Reading label & locating flagged words across ${activeProfiles.size.coerceAtLeast(1)} profile(s)…"
                },
                previewBitmap = bitmap
            )

            val ocrDeferred = async { onDeviceScanner.extractTextAndBoxes(bitmap, script).getOrNull() }
            val aiResult = decoder.decodeFromImage(
                bitmap = bitmap,
                activeProfiles = activeProfiles,
                shelfProducts = shelf,
                userId = currentUserId,
                preferEcoLite = preferEco,
                byokApiKey = byokKey
            )
            val ocrExtracted = ocrDeferred.await()

            aiResult.fold(
                onSuccess = { outcome ->
                    if (outcome.fromCache) {
                        quotaManager.refundCredit(AiFeature.VISION)
                    }
                    if (outcome.cascadedToEco) {
                        quotaManager.recordFallbackCascade()
                        _snackbarMessage.value = "Auto-switched to Eco Lite AI for uninterrupted speed"
                    }
                    val scan = outcome.record
                    val highlights = OnDeviceLabelScanner.buildHighlightOverlays(
                        boxes = ocrExtracted?.boxes.orEmpty(),
                        ingredients = scan.decodedIngredients()
                    )
                    val savedId = repository.saveScanRecord(scan).getOrNull().orEmpty()
                    val finalRecord = if (savedId.isNotBlank()) scan.copy(id = savedId) else scan
                    completeScanPresentation(
                        ScanSessionState.Decoded(
                            scan = finalRecord,
                            previewBitmap = bitmap,
                            highlights = highlights,
                            ocrBoxes = ocrExtracted?.boxes.orEmpty(),
                            isOfflineScan = false,
                            executionTier = outcome.executionTier
                        )
                    )
                },
                onFailure = { error ->
                    // Atomic refund — user never loses a free credit on network/AI failure
                    quotaManager.refundCredit(AiFeature.VISION)

                    if (AiModelConfig.isRateLimitOrQuotaError(error)) {
                        _scanSession.value = ScanSessionState.Idle
                        _recoveryPrompt.value = QuotaRecoveryRequest(
                            feature = AiFeature.VISION,
                            reasonMessage = "Cloud AI is momentarily at peak load (429). Switch to Eco Lite, run an instant 0-credit Offline OCR scan, or connect your personal key.",
                            isRateLimit429 = true,
                            localAlternativeLabel = "Run Offline OCR Safety Scan",
                            onRetryCloud = { decodeImageLabel(bitmap, forceOfflineLocal = false) },
                            onRunLocalAlternative = { decodeImageLabel(bitmap, forceOfflineLocal = true) }
                        )
                    } else if (ocrExtracted != null && ocrExtracted.rawText.length >= 10) {
                        val fallbackRecord = OnDeviceLabelScanner.buildOfflineScanRecord(
                            rawText = ocrExtracted.rawText,
                            detectedLanguage = "${ocrExtracted.detectedLanguage} (Offline Fallback)",
                            activeProfiles = activeProfiles,
                            shelfProducts = shelf,
                            userId = currentUserId
                        )
                        val highlights = OnDeviceLabelScanner.buildHighlightOverlays(
                            boxes = ocrExtracted.boxes,
                            ingredients = fallbackRecord.decodedIngredients()
                        )
                        val savedId = runCatching { repository.saveScanRecord(fallbackRecord).getOrNull() }.getOrNull().orEmpty()
                        val finalRecord = if (savedId.isNotBlank()) fallbackRecord.copy(id = savedId) else fallbackRecord
                        _snackbarMessage.value = "Cloud AI unavailable — refunded credit & showing instant offline scan"
                        completeScanPresentation(
                            ScanSessionState.Decoded(
                                scan = finalRecord,
                                previewBitmap = bitmap,
                                highlights = highlights,
                                ocrBoxes = ocrExtracted.boxes,
                                isOfflineScan = true,
                                executionTier = AiExecutionTier.LOCAL_ZERO_COST
                            )
                        )
                    } else {
                        eventTracker.logEvent(AppEventName.SCAN_FAILED, mapOf("source" to "camera_ai"))
                        _scanSession.value = ScanSessionState.Error(
                            error.message ?: "Unable to decode label photo. Your credit was refunded."
                        )
                    }
                }
            )
        }
    }

    private suspend fun runLocalOfflineImageDecode(
        bitmap: Bitmap,
        activeProfiles: List<FamilyProfile>,
        shelf: List<ShelfProduct>,
        script: OcrScript
    ) {
        _scanSession.value = ScanSessionState.Decoding(
            statusMessage = "Running on-device OCR (${script.badge}) & safety rules offline…",
            previewBitmap = bitmap
        )
        val ocrResult = onDeviceScanner.extractTextAndBoxes(bitmap, script)
        ocrResult.fold(
            onSuccess = { extracted ->
                if (extracted.rawText.length < 4) {
                    _scanSession.value = ScanSessionState.Error(
                        "No readable label text found offline. Hold closer, turn on flashlight, or switch OCR script."
                    )
                    return@fold
                }
                val offlineRecord = OnDeviceLabelScanner.buildOfflineScanRecord(
                    rawText = extracted.rawText,
                    detectedLanguage = "${extracted.detectedLanguage} (Offline)",
                    activeProfiles = activeProfiles,
                    shelfProducts = shelf,
                    userId = currentUserId
                )
                val highlights = OnDeviceLabelScanner.buildHighlightOverlays(
                    boxes = extracted.boxes,
                    ingredients = offlineRecord.decodedIngredients()
                )
                val savedId = runCatching { repository.saveScanRecord(offlineRecord).getOrNull() }.getOrNull().orEmpty()
                val finalRecord = if (savedId.isNotBlank()) offlineRecord.copy(id = savedId) else offlineRecord
                completeScanPresentation(
                    ScanSessionState.Decoded(
                        scan = finalRecord,
                        previewBitmap = bitmap,
                        highlights = highlights,
                        ocrBoxes = extracted.boxes,
                        isOfflineScan = true,
                        executionTier = AiExecutionTier.LOCAL_ZERO_COST
                    )
                )
            },
            onFailure = { err ->
                eventTracker.logEvent(AppEventName.SCAN_FAILED, mapOf("source" to "camera_offline"))
                _scanSession.value = ScanSessionState.Error(
                    err.message ?: "On-device offline OCR failed."
                )
            }
        )
    }

    // ---- Text Label Decode ----

    fun decodeTextLabel(rawText: String, hintProductName: String? = null, forceOfflineLocal: Boolean = false) {
        if (rawText.isBlank()) {
            _snackbarMessage.value = "Paste or enter an ingredient list first."
            return
        }
        val activeProfiles = activeProfilesSnapshot()
        val shelf = shelfSnapshot()
        val offline = forceOfflineLocal || _offlineTravelMode.value

        viewModelScope.launch {
            eventTracker.logEvent(AppEventName.SCAN_STARTED, mapOf("source" to if (offline) "text_offline" else "text_ai"))
            if (offline) {
                runLocalOfflineTextDecode(rawText, hintProductName, activeProfiles, shelf)
                return@launch
            }

            if (!quotaManager.tryConsumeCredit(AiFeature.VISION)) {
                _recoveryPrompt.value = QuotaRecoveryRequest(
                    feature = AiFeature.VISION,
                    reasonMessage = "You've reached today's free AI decode cap. Claim +${AiModelConfig.GRACE_CREDITS_BONUS} grace credits, run the instant 0-credit Local Rule Scanner, or connect your own Gemini key.",
                    isRateLimit429 = false,
                    localAlternativeLabel = "Run Local Rule Engine Scan",
                    onRetryCloud = { decodeTextLabel(rawText, hintProductName, forceOfflineLocal = false) },
                    onRunLocalAlternative = { decodeTextLabel(rawText, hintProductName, forceOfflineLocal = true) }
                )
                return@launch
            }

            val snap = quotaState.value
            val preferEco = snap.shouldAutoUseEcoLite(AiFeature.VISION)
            val byokKey = quotaManager.getByokApiKey()

            _scanSession.value = ScanSessionState.Decoding(
                statusMessage = "Translating & running safety rules across ${activeProfiles.size.coerceAtLeast(1)} profile(s)…"
            )
            val result = decoder.decodeFromText(
                rawIngredientText = rawText,
                activeProfiles = activeProfiles,
                shelfProducts = shelf,
                userId = currentUserId,
                hintProductName = hintProductName,
                preferEcoLite = preferEco,
                byokApiKey = byokKey
            )
            result.fold(
                onSuccess = { outcome ->
                    if (outcome.fromCache) {
                        quotaManager.refundCredit(AiFeature.VISION)
                    }
                    val scan = outcome.record
                    val savedId = repository.saveScanRecord(scan).getOrNull().orEmpty()
                    val finalRecord = if (savedId.isNotBlank()) scan.copy(id = savedId) else scan
                    completeScanPresentation(
                        ScanSessionState.Decoded(
                            scan = finalRecord,
                            previewBitmap = null,
                            executionTier = outcome.executionTier
                        )
                    )
                },
                onFailure = { error ->
                    quotaManager.refundCredit(AiFeature.VISION)
                    if (AiModelConfig.isRateLimitOrQuotaError(error)) {
                        _scanSession.value = ScanSessionState.Idle
                        _recoveryPrompt.value = QuotaRecoveryRequest(
                            feature = AiFeature.VISION,
                            reasonMessage = "Cloud AI hit a temporary rate limit (429). Your credit was refunded — retry with Eco Lite or decode immediately offline.",
                            isRateLimit429 = true,
                            localAlternativeLabel = "Run Local Rule Engine Scan",
                            onRetryCloud = { decodeTextLabel(rawText, hintProductName, forceOfflineLocal = false) },
                            onRunLocalAlternative = { decodeTextLabel(rawText, hintProductName, forceOfflineLocal = true) }
                        )
                    } else {
                        _snackbarMessage.value = "Cloud AI unavailable — refunded credit & showing instant local safety scan"
                        runLocalOfflineTextDecode(rawText, hintProductName, activeProfiles, shelf)
                    }
                }
            )
        }
    }

    private suspend fun runLocalOfflineTextDecode(
        rawText: String,
        hintProductName: String?,
        activeProfiles: List<FamilyProfile>,
        shelf: List<ShelfProduct>
    ) {
        val offlineRecord = OnDeviceLabelScanner.buildOfflineScanRecord(
            rawText = rawText,
            detectedLanguage = OnDeviceLabelScanner.inferLanguageFromText(rawText, "Offline"),
            activeProfiles = activeProfiles,
            shelfProducts = shelf,
            userId = currentUserId,
            productNameOverride = hintProductName
        )
        val savedId = runCatching { repository.saveScanRecord(offlineRecord).getOrNull() }.getOrNull().orEmpty()
        val finalRecord = if (savedId.isNotBlank()) offlineRecord.copy(id = savedId) else offlineRecord
        completeScanPresentation(
            ScanSessionState.Decoded(
                scan = finalRecord,
                previewBitmap = null,
                isOfflineScan = true,
                executionTier = AiExecutionTier.LOCAL_ZERO_COST
            )
        )
    }

    // ---- Zero-Cost Barcode Lookup ----

    fun lookupBarcode(barcode: String) {
        val activeProfiles = activeProfilesSnapshot()
        val shelf = shelfSnapshot()
        viewModelScope.launch {
            _scanSession.value = ScanSessionState.Decoding(
                statusMessage = "Looking up barcode $barcode in Open Food & Beauty Facts…"
            )
            val result = barcodeLookupService.lookupBarcode(barcode)
            result.fold(
                onSuccess = { product ->
                    val record = OnDeviceLabelScanner.buildOfflineScanRecord(
                        rawText = product.ingredientsText,
                        detectedLanguage = product.detectedLanguage,
                        activeProfiles = activeProfiles,
                        shelfProducts = shelf,
                        userId = currentUserId,
                        productNameOverride = product.productName,
                        categoryOverride = product.category,
                        extraFacilityWarning = product.tracesText
                    )
                    val savedId = runCatching { repository.saveScanRecord(record).getOrNull() }.getOrNull().orEmpty()
                    val finalRecord = if (savedId.isNotBlank()) record.copy(id = savedId) else record
                    completeScanPresentation(
                        ScanSessionState.Decoded(
                            scan = finalRecord,
                            previewBitmap = null,
                            isOfflineScan = true,
                            fromBarcode = product.barcode,
                            executionTier = AiExecutionTier.LOCAL_ZERO_COST
                        )
                    )
                },
                onFailure = { error ->
                    eventTracker.logEvent(AppEventName.SCAN_FAILED, mapOf("source" to "barcode"))
                    _scanSession.value = ScanSessionState.Error(
                        error.message ?: "Barcode lookup failed. Photograph the ingredient block instead."
                    )
                }
            )
        }
    }

    fun upgradeWithDeepAi(current: ScanSessionState.Decoded) {
        val activeProfiles = activeProfilesSnapshot()
        val shelf = shelfSnapshot()
        viewModelScope.launch {
            if (!quotaManager.tryConsumeCredit(AiFeature.VISION)) {
                _recoveryPrompt.value = QuotaRecoveryRequest(
                    feature = AiFeature.VISION,
                    reasonMessage = "You've reached today's free AI decode cap. Claim +${AiModelConfig.GRACE_CREDITS_BONUS} grace credits or keep using this instant offline safety verdict.",
                    isRateLimit429 = false,
                    localAlternativeLabel = "Keep Offline Safety Verdict",
                    onRetryCloud = { upgradeWithDeepAi(current) },
                    onRunLocalAlternative = { _recoveryPrompt.value = null }
                )
                return@launch
            }

            val snap = quotaState.value
            val preferEco = snap.shouldAutoUseEcoLite(AiFeature.VISION)
            val byokKey = quotaManager.getByokApiKey()

            _scanSession.value = ScanSessionState.Decoding(
                statusMessage = "Running Deep AI translation & context across ${activeProfiles.size.coerceAtLeast(1)} profile(s)…",
                previewBitmap = current.previewBitmap
            )
            val aiResult = if (current.previewBitmap != null && current.fromBarcode == null) {
                decoder.decodeFromImage(
                    bitmap = current.previewBitmap,
                    activeProfiles = activeProfiles,
                    shelfProducts = shelf,
                    userId = currentUserId,
                    preferEcoLite = preferEco,
                    byokApiKey = byokKey
                )
            } else {
                decoder.decodeFromText(
                    rawIngredientText = current.scan.rawExtractedText,
                    activeProfiles = activeProfiles,
                    shelfProducts = shelf,
                    userId = currentUserId,
                    hintProductName = current.scan.productName,
                    preferEcoLite = preferEco,
                    byokApiKey = byokKey
                )
            }

            aiResult.fold(
                onSuccess = { outcome ->
                    if (outcome.fromCache) {
                        quotaManager.refundCredit(AiFeature.VISION)
                    }
                    if (outcome.cascadedToEco) {
                        quotaManager.recordFallbackCascade()
                    }
                    val upgraded = outcome.record
                    val savedId = repository.saveScanRecord(upgraded).getOrNull().orEmpty()
                    val finalRecord = if (savedId.isNotBlank()) upgraded.copy(id = savedId) else upgraded
                    val newHighlights = if (current.ocrBoxes.isNotEmpty()) {
                        OnDeviceLabelScanner.buildHighlightOverlays(
                            boxes = current.ocrBoxes,
                            ingredients = finalRecord.decodedIngredients()
                        )
                    } else {
                        current.highlights
                    }
                    _scanSession.value = ScanSessionState.Decoded(
                        scan = finalRecord,
                        previewBitmap = current.previewBitmap,
                        highlights = newHighlights,
                        ocrBoxes = current.ocrBoxes,
                        isOfflineScan = false,
                        fromBarcode = current.fromBarcode,
                        executionTier = outcome.executionTier
                    )
                },
                onFailure = { err ->
                    quotaManager.refundCredit(AiFeature.VISION)
                    _scanSession.value = current
                    if (AiModelConfig.isRateLimitOrQuotaError(err)) {
                        _recoveryPrompt.value = QuotaRecoveryRequest(
                            feature = AiFeature.VISION,
                            reasonMessage = "Cloud AI is momentarily busy (429). Your credit was refunded — retry with Eco Lite or keep the instant offline verdict.",
                            isRateLimit429 = true,
                            localAlternativeLabel = "Keep Offline Safety Verdict",
                            onRetryCloud = { upgradeWithDeepAi(current) },
                            onRunLocalAlternative = { _recoveryPrompt.value = null }
                        )
                    } else {
                        _snackbarMessage.value = err.message ?: "Deep AI unavailable right now (credit refunded)"
                    }
                }
            )
        }
    }

    // ---- Live Web Fact-Check via Google Search Grounding (with Non-Blocking Fallback) ----

    fun verifyCurrentScanOnline(forceStandardGuidance: Boolean = false) {
        val current = _scanSession.value as? ScanSessionState.Decoded ?: return
        val activeProfiles = activeProfilesSnapshot()

        viewModelScope.launch {
            val consumedSearchCredit = !forceStandardGuidance && quotaManager.tryConsumeCredit(AiFeature.SEARCH)
            val allowGrounding = consumedSearchCredit
            val snap = quotaState.value
            val preferEco = snap.shouldAutoUseEcoLite(AiFeature.SEARCH)
            val byokKey = quotaManager.getByokApiKey()

            _webVerifyState.value = WebVerifyUiState.Loading
            val res = decoder.verifyOnlineWithSearch(
                scan = current.scan,
                activeProfiles = activeProfiles,
                allowSearchGrounding = allowGrounding,
                preferEcoLite = preferEco,
                byokApiKey = byokKey
            )

            res.fold(
                onSuccess = { verified ->
                    eventTracker.logEvent(
                        AppEventName.WEB_VERIFY_SUCCESS,
                        mapOf("grounded" to "${verified.searchGrounded}")
                    )
                    _webVerifyState.value = WebVerifyUiState.Success(verified)
                },
                onFailure = { err ->
                    if (consumedSearchCredit) {
                        quotaManager.refundCredit(AiFeature.SEARCH)
                    }
                    if (AiModelConfig.isRateLimitOrQuotaError(err)) {
                        _webVerifyState.value = WebVerifyUiState.Idle
                        _recoveryPrompt.value = QuotaRecoveryRequest(
                            feature = AiFeature.SEARCH,
                            reasonMessage = "Live Google Search Grounding hit a temporary rate limit (429). Switch to Eco Lite, claim grace credits, or view instant local label guidance.",
                            isRateLimit429 = true,
                            localAlternativeLabel = "Show Local Label Checklist",
                            onRetryCloud = { verifyCurrentScanOnline(forceStandardGuidance = false) },
                            onRunLocalAlternative = {
                                _webVerifyState.value = WebVerifyUiState.Success(
                                    WebVerificationResult(
                                        summary = LocalLabelReflexEngine.answerLocally(
                                            question = "ambiguous summary",
                                            scan = current.scan,
                                            activeProfiles = activeProfiles,
                                            shelfProducts = shelfSnapshot()
                                        ),
                                        citations = emptyList(),
                                        searchQueries = emptyList(),
                                        executionTier = AiExecutionTier.LOCAL_ZERO_COST,
                                        searchGrounded = false,
                                        notice = "Shown from instant local label analysis (0 cloud credits)."
                                    )
                                )
                            }
                        )
                    } else {
                        _webVerifyState.value = WebVerifyUiState.Error(
                            err.message ?: "Unable to verify online right now. Try again in a moment."
                        )
                    }
                }
            )
        }
    }

    fun openSearchRecoveryPrompt() {
        _recoveryPrompt.value = QuotaRecoveryRequest(
            feature = AiFeature.SEARCH,
            reasonMessage = "You've used all ${quotaState.value.effectiveLimit(AiFeature.SEARCH)} daily Google Search grounded fact-checks. Claim +${AiModelConfig.GRACE_CREDITS_BONUS} grace credits or add your own Gemini key for live web citations.",
            isRateLimit429 = false,
            localAlternativeLabel = "Use Standard Eco AI Guidance",
            onRetryCloud = { verifyCurrentScanOnline(forceStandardGuidance = false) },
            onRunLocalAlternative = { verifyCurrentScanOnline(forceStandardGuidance = true) }
        )
    }

    // ---- Scoped "Ask About This Label" Q&A (6-Turn Sliding Window + Local Reflex Fallback) ----

    fun askLabelQuestion(question: String, forceLocalReflex: Boolean = false) {
        val trimmed = question.trim()
        if (trimmed.isEmpty()) return
        val current = _scanSession.value as? ScanSessionState.Decoded ?: return
        val activeProfiles = activeProfilesSnapshot()
        val shelf = shelfSnapshot()

        val userMsg = LabelQaMessage(
            id = UUID.randomUUID().toString(),
            isUser = true,
            text = trimmed
        )
        val historyBefore = _labelQaMessages.value

        fun ensureUserMessageAppended() {
            val latest = _labelQaMessages.value
            val alreadyPresent = latest.lastOrNull()?.let { it.isUser && it.text == trimmed } == true
            if (!alreadyPresent) {
                _labelQaMessages.value = latest + userMsg
            }
        }

        if (forceLocalReflex || _offlineTravelMode.value) {
            ensureUserMessageAppended()
            appendLocalReflexAnswer(trimmed, current.scan, activeProfiles, shelf)
            return
        }

        viewModelScope.launch {
            if (!quotaManager.tryConsumeCredit(AiFeature.CHAT)) {
                _recoveryPrompt.value = QuotaRecoveryRequest(
                    feature = AiFeature.CHAT,
                    reasonMessage = "You've used all ${quotaState.value.effectiveLimit(AiFeature.CHAT)} daily AI Label Q&As. Claim +${AiModelConfig.GRACE_CREDITS_BONUS} grace credits, get an instant 0-credit Local Reflex answer, or connect your own key.",
                    isRateLimit429 = false,
                    localAlternativeLabel = "Instant Local Reflex Answer",
                    onRetryCloud = { askLabelQuestion(trimmed, forceLocalReflex = false) },
                    onRunLocalAlternative = {
                        ensureUserMessageAppended()
                        appendLocalReflexAnswer(trimmed, current.scan, activeProfiles, shelf)
                    }
                )
                return@launch
            }

            ensureUserMessageAppended()

            val snap = quotaState.value
            val preferEco = snap.shouldAutoUseEcoLite(AiFeature.CHAT)
            val byokKey = quotaManager.getByokApiKey()

            _labelQaLoading.value = true
            val result = decoder.askAboutLabel(
                question = trimmed,
                scan = current.scan,
                activeProfiles = activeProfiles,
                shelfProducts = shelf,
                recentHistory = historyBefore,
                preferEcoLite = preferEco,
                byokApiKey = byokKey
            )
            _labelQaLoading.value = false

            result.fold(
                onSuccess = { reply ->
                    if (reply.cascadedToEco) {
                        quotaManager.recordFallbackCascade()
                    }
                    eventTracker.logEvent(
                        AppEventName.LABEL_QA_ASKED,
                        mapOf("tier" to reply.executionTier.name.lowercase())
                    )
                    _labelQaMessages.value = _labelQaMessages.value + LabelQaMessage(
                        id = UUID.randomUUID().toString(),
                        isUser = false,
                        text = reply.answer,
                        executionTier = reply.executionTier
                    )
                },
                onFailure = { err ->
                    quotaManager.refundCredit(AiFeature.CHAT)
                    if (AiModelConfig.isRateLimitOrQuotaError(err)) {
                        _recoveryPrompt.value = QuotaRecoveryRequest(
                            feature = AiFeature.CHAT,
                            reasonMessage = "Cloud AI Q&A hit a brief rate limit (429). Your credit was refunded — retry with Eco Lite or get an instant local answer.",
                            isRateLimit429 = true,
                            localAlternativeLabel = "Instant Local Reflex Answer",
                            onRetryCloud = { askLabelQuestion(trimmed, forceLocalReflex = false) },
                            onRunLocalAlternative = { appendLocalReflexAnswer(trimmed, current.scan, activeProfiles, shelf) }
                        )
                    } else {
                        _snackbarMessage.value = "Cloud AI offline — answered instantly via Local Reflex (credit refunded)"
                        appendLocalReflexAnswer(trimmed, current.scan, activeProfiles, shelf)
                    }
                }
            )
        }
    }

    private fun appendLocalReflexAnswer(
        question: String,
        scan: ScanRecord,
        activeProfiles: List<FamilyProfile>,
        shelf: List<ShelfProduct>
    ) {
        val localAnswer = LocalLabelReflexEngine.answerLocally(
            question = question,
            scan = scan,
            activeProfiles = activeProfiles,
            shelfProducts = shelf
        )
        _labelQaMessages.value = _labelQaMessages.value + LabelQaMessage(
            id = UUID.randomUUID().toString(),
            isUser = false,
            text = localAnswer,
            executionTier = AiExecutionTier.LOCAL_ZERO_COST
        )
    }

    // ---- Household Profiles Actions ----

    fun saveProfile(profile: FamilyProfile) {
        viewModelScope.launch {
            repository.saveProfile(profile).fold(
                onSuccess = {
                    _snackbarMessage.value = "Saved ${profile.name} to Family Shield"
                    eventTracker.logEvent(AppEventName.PROFILE_SAVED)
                    eventTracker.maybeTriggerPrompt(
                        moment = PromptTriggerMoment.POST_PROFILE_OR_SHELF_SAVED,
                        isBlockingUiActive = isBlockingOverlayActive()
                    )
                },
                onFailure = { _snackbarMessage.value = it.message ?: "Failed to save profile" }
            )
        }
    }

    fun toggleProfileActive(profile: FamilyProfile) {
        viewModelScope.launch {
            repository.toggleProfileActive(profile.id, !profile.active).onFailure {
                _snackbarMessage.value = it.message ?: "Failed to update shield toggle"
            }
        }
    }

    fun deleteProfile(profileId: String) {
        viewModelScope.launch {
            repository.deleteProfile(profileId).fold(
                onSuccess = { _snackbarMessage.value = "Profile removed" },
                onFailure = { _snackbarMessage.value = it.message ?: "Failed to remove profile" }
            )
        }
    }

    fun addQuickStarterPack() {
        viewModelScope.launch {
            val starterProfiles = listOf(
                FamilyProfile(
                    name = "Leo (Toddler)",
                    roleTag = "Child",
                    active = true,
                    allergens = listOf("DAIRY", "PEANUT", "CASHEW"),
                    dietaryRules = listOf("NO_ARTIFICIAL_DYES"),
                    skincareRules = listOf("FRAGRANCE_FREE"),
                    severeAllergyAcknowledged = true
                ),
                FamilyProfile(
                    name = "Skincare Guard",
                    roleTag = "Skincare",
                    active = true,
                    skincareRules = listOf("FUNGAL_ACNE_SAFE", "PREGNANCY_SAFE", "ALCOHOL_FREE")
                ),
                FamilyProfile(
                    name = "Halal & Travel",
                    roleTag = "Travel",
                    active = true,
                    allergens = listOf("BUCKWHEAT"),
                    dietaryRules = listOf("HALAL")
                )
            )
            var failures = 0
            starterProfiles.forEach { p ->
                repository.saveProfile(p).onFailure { failures++ }
            }
            _snackbarMessage.value = if (failures == 0) {
                "Added 3 starter Family Shield profiles"
            } else {
                "Some profiles could not be saved"
            }
        }
    }

    // ---- Skincare Shelf Actions ----

    fun saveShelfProduct(product: ShelfProduct) {
        viewModelScope.launch {
            repository.saveShelfProduct(product).fold(
                onSuccess = {
                    _snackbarMessage.value = "Saved ${product.productName} to your shelf"
                    eventTracker.logEvent(AppEventName.SHELF_PRODUCT_SAVED)
                    eventTracker.maybeTriggerPrompt(
                        moment = PromptTriggerMoment.POST_PROFILE_OR_SHELF_SAVED,
                        isBlockingUiActive = isBlockingOverlayActive()
                    )
                },
                onFailure = { _snackbarMessage.value = it.message ?: "Failed to save product" }
            )
        }
    }

    fun deleteShelfProduct(productId: String) {
        viewModelScope.launch {
            repository.deleteShelfProduct(productId).fold(
                onSuccess = { _snackbarMessage.value = "Removed from shelf" },
                onFailure = { _snackbarMessage.value = it.message ?: "Failed to remove product" }
            )
        }
    }

    fun addScannedProductToShelf(scan: ScanRecord) {
        val actives = DeterministicRuleEngine.detectSkincareActives(
            rawText = "${scan.rawExtractedText} ${scan.decodedIngredients().joinToString(" ") { it.canonicalEn }}"
        ).toList()
        saveShelfProduct(
            ShelfProduct(
                productName = scan.productName,
                brand = "",
                stepCategory = StepCategory.SERUM.name,
                routineTime = RoutineTime.PM.name,
                activeKeys = actives,
                notes = "Added from LabelLens scan (${scan.detectedLanguage})"
            )
        )
    }

    // ---- Scan History Actions ----

    fun toggleFavorite(scan: ScanRecord) {
        if (scan.id.isBlank()) return
        val newFav = !scan.favorite
        viewModelScope.launch {
            repository.toggleScanFavorite(scan.id, newFav).fold(
                onSuccess = {
                    val current = _scanSession.value
                    if (current is ScanSessionState.Decoded && current.scan.id == scan.id) {
                        _scanSession.value = current.copy(scan = current.scan.copy(favorite = newFav))
                    }
                    if (newFav) {
                        eventTracker.logEvent(AppEventName.FAVORITE_SAVED)
                        if (!isBlockingOverlayActive()) {
                            eventTracker.maybeTriggerPrompt(
                                moment = PromptTriggerMoment.POST_FAVORITE_SAVED,
                                isBlockingUiActive = false
                            )
                        }
                    }
                },
                onFailure = { _snackbarMessage.value = it.message ?: "Failed to update bookmark" }
            )
        }
    }

    fun renameScan(scan: ScanRecord, newName: String) {
        val trimmed = newName.trim()
        if (scan.id.isBlank() || trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.renameScanRecord(scan.id, trimmed).fold(
                onSuccess = {
                    val current = _scanSession.value
                    if (current is ScanSessionState.Decoded && current.scan.id == scan.id) {
                        _scanSession.value = current.copy(scan = current.scan.copy(productName = trimmed))
                    }
                    _snackbarMessage.value = "Renamed to $trimmed"
                },
                onFailure = { _snackbarMessage.value = it.message ?: "Failed to rename scan" }
            )
        }
    }

    fun deleteScan(scanId: String) {
        viewModelScope.launch {
            repository.deleteScanRecord(scanId).fold(
                onSuccess = { _snackbarMessage.value = "Scan deleted" },
                onFailure = { _snackbarMessage.value = it.message ?: "Failed to delete scan" }
            )
        }
    }

    fun buildShareableCardText(scan: ScanRecord): String {
        val verdictIcon = when (scan.tierEnum()) {
            RiskTier.TRIGGER -> "🔴 CONFIRMED TRIGGER"
            RiskTier.CAUTION -> "🟡 VERIFY / AMBIGUOUS"
            RiskTier.CLEAR -> "🟢 CLEAR"
        }
        val profiles = scan.checkedProfileNames.joinToString(", ").ifBlank { "General Check" }
        val flaggedLines = scan.decodedIngredients()
            .filter { it.tierEnum() != RiskTier.CLEAR }
            .take(6)
            .joinToString("\n") { ing ->
                val icon = if (ing.tierEnum() == RiskTier.TRIGGER) "• 🔴" else "• 🟡"
                "$icon ${ing.canonicalEn} (${ing.raw}): ${ing.reason}"
            }

        return buildString {
            appendLine("LabelLens Check Card")
            appendLine("Product: ${scan.productName}")
            appendLine("Verdict: $verdictIcon")
            appendLine("Checked for: $profiles")
            appendLine("Language: ${scan.detectedLanguage} • ${scan.categoryEnum().label}")
            appendLine()
            appendLine(scan.plainEnglishSummary)
            if (flaggedLines.isNotBlank()) {
                appendLine()
                appendLine("Key Flags:")
                appendLine(flaggedLines)
            }
            if (scan.crossContaminationWarning.isNotBlank()) {
                appendLine()
                appendLine("⚠️ Facility Notice: ${scan.crossContaminationWarning}")
            }
            if (scan.conflictWarnings.isNotEmpty()) {
                appendLine()
                appendLine("🧴 Skincare Shelf Clashes:")
                scan.conflictWarnings.forEach { appendLine("• $it") }
            }
            appendLine()
            append("Informational label guide — always verify physical packaging for severe allergies.")
        }
    }

    companion object {
        fun findProvenSafeSwaps(
            currentScan: ScanRecord,
            history: List<ScanRecord>
        ): List<ScanRecord> {
            val targetCategory = currentScan.categoryEnum()
            return history
                .filter { candidate ->
                    candidate.tierEnum() == RiskTier.CLEAR &&
                        candidate.categoryEnum() == targetCategory &&
                        (currentScan.id.isBlank() || candidate.id != currentScan.id) &&
                        !candidate.productName.equals(currentScan.productName, ignoreCase = true)
                }
                .distinctBy { it.productName.trim().lowercase() }
                .take(5)
        }
    }
}
