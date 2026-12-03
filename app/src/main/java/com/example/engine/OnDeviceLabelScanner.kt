package com.example.engine

import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import androidx.annotation.StringRes
import com.example.R
import com.example.data.DecodedIngredient
import com.example.data.FamilyProfile
import com.example.data.ProductCategory
import com.example.data.RiskTier
import com.example.data.ScanRecord
import com.example.data.ShelfProduct
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "OnDeviceLabelScanner"

enum class OcrScript(val label: String, val badge: String, @StringRes val badgeRes: Int) {
    AUTO("Auto (EN / JA / KO)", "AUTO", R.string.ocr_script_auto),
    JAPANESE("Japanese (日本語)", "JA", R.string.ocr_script_ja),
    KOREAN("Korean (한국어)", "KO", R.string.ocr_script_ko),
    CHINESE("Chinese (中文)", "ZH", R.string.ocr_script_zh)
}

data class OcrWordBox(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class LabelHighlightOverlay(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val matchedText: String,
    val canonicalEn: String,
    val riskTier: RiskTier,
    val matchedProfiles: List<String>
)

data class OcrExtractionResult(
    val rawText: String,
    val detectedLanguage: String,
    val boxes: List<OcrWordBox>
)

class OnDeviceLabelScanner {

    private val latinRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private val japaneseRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }
    private val koreanRecognizer by lazy {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }
    private val chineseRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    suspend fun extractTextAndBoxes(
        bitmap: Bitmap,
        script: OcrScript = OcrScript.AUTO
    ): Result<OcrExtractionResult> = withContext(Dispatchers.Default) {
        try {
            val safeBitmap = ensureSoftwareBitmap(bitmap)
            val width = safeBitmap.width.coerceAtLeast(1).toFloat()
            val height = safeBitmap.height.coerceAtLeast(1).toFloat()
            val inputImage = InputImage.fromBitmap(safeBitmap, 0)

            val (visionText, langLabel) = when (script) {
                OcrScript.JAPANESE -> japaneseRecognizer.processImage(inputImage) to "Japanese (On-Device)"
                OcrScript.KOREAN -> koreanRecognizer.processImage(inputImage) to "Korean (On-Device)"
                OcrScript.CHINESE -> chineseRecognizer.processImage(inputImage) to "Chinese (On-Device)"
                OcrScript.AUTO -> {
                    val latin = latinRecognizer.processImage(inputImage)
                    val latinClean = latin.text.trim()
                    if (latinClean.length >= 24) {
                        latin to "English / Latin (On-Device)"
                    } else {
                        // Try CJK recognizers if Latin OCR returned very little text
                        val jp = runCatching { japaneseRecognizer.processImage(inputImage) }.getOrNull()
                        val ko = runCatching { koreanRecognizer.processImage(inputImage) }.getOrNull()
                        val candidates = listOfNotNull(
                            latin to "English / Latin (On-Device)",
                            jp?.let { it to "Japanese (On-Device)" },
                            ko?.let { it to "Korean (On-Device)" }
                        )
                        candidates.maxByOrNull { it.first.text.trim().length }
                            ?: (latin to "English / Latin (On-Device)")
                    }
                }
            }

            val boxes = mutableListOf<OcrWordBox>()
            for (block in visionText.textBlocks) {
                for (line in block.lines) {
                    val lineBox = line.boundingBox
                    if (lineBox != null && line.text.isNotBlank()) {
                        boxes.add(
                            OcrWordBox(
                                text = line.text.trim(),
                                left = (lineBox.left / width).coerceIn(0f, 1f),
                                top = (lineBox.top / height).coerceIn(0f, 1f),
                                right = (lineBox.right / width).coerceIn(0f, 1f),
                                bottom = (lineBox.bottom / height).coerceIn(0f, 1f)
                            )
                        )
                    }
                    for (element in line.elements) {
                        val elBox = element.boundingBox ?: continue
                        val txt = element.text.trim()
                        if (txt.length >= 2) {
                            boxes.add(
                                OcrWordBox(
                                    text = txt,
                                    left = (elBox.left / width).coerceIn(0f, 1f),
                                    top = (elBox.top / height).coerceIn(0f, 1f),
                                    right = (elBox.right / width).coerceIn(0f, 1f),
                                    bottom = (elBox.bottom / height).coerceIn(0f, 1f)
                                )
                            )
                        }
                    }
                }
            }

            Result.success(
                OcrExtractionResult(
                    rawText = visionText.text.trim(),
                    detectedLanguage = inferLanguageFromText(visionText.text, langLabel),
                    boxes = boxes
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "On-device OCR failed", e)
            Result.failure(e)
        }
    }

    private suspend fun TextRecognizer.processImage(image: InputImage): Text =
        process(image).awaitTask()

    private fun ensureSoftwareBitmap(bitmap: Bitmap): Bitmap {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }
    }

    companion object {
        private val skincareHints = listOf(
            "aqua", "glycerin", "dimethicone", "niacinamide", "salicylic", "retinol",
            "parfum", "fragrance", "butylene glycol", "phenoxyethanol", "polysorbate",
            "tocopherol", "hyaluronate", "ceramide", "전성분", "정제수", "글리세린", "全成分", "ヒアルロン酸"
        )

        fun inferCategory(rawText: String): ProductCategory {
            val lower = rawText.lowercase()
            val hits = skincareHints.count { lower.contains(it) }
            return if (hits >= 2) ProductCategory.SKINCARE else ProductCategory.FOOD
        }

        fun inferLanguageFromText(rawText: String, fallback: String): String {
            var hasHangul = false
            var hasKana = false
            var hasHan = false
            for (ch in rawText) {
                when (ch.code) {
                    in 0xAC00..0xD7AF, in 0x1100..0x11FF -> hasHangul = true
                    in 0x3040..0x30FF -> hasKana = true
                    in 0x4E00..0x9FFF -> hasHan = true
                }
            }
            return when {
                hasHangul -> "Korean"
                hasKana -> "Japanese"
                hasHan -> "Chinese"
                else -> fallback.substringBefore(" (")
            }
        }

        /**
         * Matches decoded TRIGGER and CAUTION ingredients onto normalized OCR bounding boxes
         * so the UI can paint red/amber highlights directly on the captured package photo.
         */
        fun buildHighlightOverlays(
            boxes: List<OcrWordBox>,
            ingredients: List<DecodedIngredient>
        ): List<LabelHighlightOverlay> {
            if (boxes.isEmpty() || ingredients.isEmpty()) return emptyList()
            val flagged = ingredients
                .filter { it.tierEnum() != RiskTier.CLEAR }
                .sortedBy { if (it.tierEnum() == RiskTier.TRIGGER) 0 else 1 }
            if (flagged.isEmpty()) return emptyList()

            val overlays = mutableListOf<LabelHighlightOverlay>()
            val usedRects = mutableSetOf<String>()

            for (ing in flagged) {
                val needles = buildList {
                    val r = ing.raw.trim().lowercase()
                    val c = ing.canonicalEn.trim().lowercase()
                    if (r.length >= 2) add(r)
                    if (c.length >= 3 && c != r) add(c)
                    // Also add individual meaningful tokens (>= 4 chars) for multi-word ingredients
                    r.split(' ', ',', '(', ')', '/', '・', '、')
                        .map { it.trim() }
                        .filter { it.length >= 4 }
                        .forEach { add(it) }
                }.distinct()

                // Prefer tighter element boxes first, fall back to full line boxes
                val sortedBoxes = boxes.sortedBy { (it.right - it.left) * (it.bottom - it.top) }
                var matchedForIngredient = 0

                for (box in sortedBoxes) {
                    if (matchedForIngredient >= 2) break
                    val boxLower = box.text.lowercase()
                    val hit = needles.any { needle ->
                        boxLower.contains(needle) || (boxLower.length >= 4 && needle.contains(boxLower))
                    }
                    if (!hit) continue

                    val rectKey = "${(box.left * 40).toInt()}_${(box.top * 40).toInt()}_${(box.right * 40).toInt()}_${(box.bottom * 40).toInt()}"
                    if (rectKey in usedRects) continue
                    usedRects.add(rectKey)

                    overlays.add(
                        LabelHighlightOverlay(
                            left = box.left,
                            top = box.top,
                            right = box.right,
                            bottom = box.bottom,
                            matchedText = box.text,
                            canonicalEn = ing.canonicalEn,
                            riskTier = ing.tierEnum(),
                            matchedProfiles = ing.matchedProfiles
                        )
                    )
                    matchedForIngredient++
                }
            }
            return overlays.take(18)
        }

        /**
         * Builds a complete ScanRecord purely on-device using deterministic rules — zero network calls.
         */
        fun buildOfflineScanRecord(
            rawText: String,
            detectedLanguage: String,
            activeProfiles: List<FamilyProfile>,
            shelfProducts: List<ShelfProduct>,
            userId: String,
            productNameOverride: String? = null,
            categoryOverride: ProductCategory? = null,
            extraFacilityWarning: String = ""
        ): ScanRecord {
            val trimmedText = rawText.trim().take(6000)
            val category = categoryOverride ?: inferCategory(trimmedText)
            val extractedFacility = DeterministicRuleEngine.extractCrossContaminationLine(trimmedText)
            val crossContamination = listOf(extractedFacility, extraFacilityWarning.trim())
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" • ")
                .take(500)

            val deterministicMatches = DeterministicRuleEngine.scanTextDeterministically(
                rawText = trimmedText,
                activeProfiles = activeProfiles
            )

            // Merge matches on the same matchedTerm (e.g. Milk triggers both Dairy and Vegan)
            val mergedByTerm = linkedMapOf<String, DecodedIngredient>()
            for (m in deterministicMatches) {
                val key = m.matchedTerm.lowercase()
                val existing = mergedByTerm[key]
                if (existing == null) {
                    mergedByTerm[key] = DecodedIngredient(
                        raw = m.matchedTerm,
                        canonicalEn = m.canonicalEn,
                        riskTier = m.riskTier.name,
                        matchedProfiles = m.matchedProfiles.distinct(),
                        reason = m.reason,
                        sourceEngine = "OFFLINE_SAFETY_RULES"
                    )
                } else {
                    val highestTier = if (existing.tierEnum() == RiskTier.TRIGGER || m.riskTier == RiskTier.TRIGGER) {
                        RiskTier.TRIGGER
                    } else {
                        RiskTier.CAUTION
                    }
                    val combinedReason = if (existing.reason.contains(m.reason, ignoreCase = true)) {
                        existing.reason
                    } else {
                        "${existing.reason} ${m.reason}".trim()
                    }
                    mergedByTerm[key] = existing.copy(
                        riskTier = highestTier.name,
                        matchedProfiles = (existing.matchedProfiles + m.matchedProfiles).distinct(),
                        reason = combinedReason
                    )
                }
            }

            // Also include unflagged raw ingredient tokens as CLEAR so user sees the parsed breakdown
            val flaggedIngredients = mergedByTerm.values.sortedBy {
                when (it.tierEnum()) {
                    RiskTier.TRIGGER -> 0
                    RiskTier.CAUTION -> 1
                    RiskTier.CLEAR -> 2
                }
            }

            val cleanBody = DeterministicRuleEngine.stripCrossContaminationLines(trimmedText)
            val parsedTokens = cleanBody
                .replace(Regex("^(ingredients|原材料名|原材料|전성분|全成分|ingrédients)\\s*[:：]?", RegexOption.IGNORE_CASE), "")
                .split(',', '、', ';', '\n')
                .map { it.trim().trimEnd('.') }
                .filter { it.length in 2..65 }
                .distinctBy { it.lowercase() }
                .take(40)

            val clearIngredients = parsedTokens
                .filter { token ->
                    val tokenLower = token.lowercase()
                    flaggedIngredients.none { flag ->
                        tokenLower.contains(flag.raw.lowercase()) || flag.raw.lowercase().contains(tokenLower)
                    }
                }
                .map { token ->
                    DecodedIngredient(
                        raw = token,
                        canonicalEn = token,
                        riskTier = RiskTier.CLEAR.name,
                        matchedProfiles = emptyList(),
                        reason = "No offline rule violations matched for active profiles.",
                        sourceEngine = "OFFLINE_OCR"
                    )
                }

            val allIngredients = (flaggedIngredients + clearIngredients).take(80)

            val detectedActives = DeterministicRuleEngine.detectSkincareActives(trimmedText)
            val conflictWarnings = DeterministicRuleEngine.evaluateShelfConflicts(
                category = category,
                detectedActives = detectedActives,
                shelfProducts = shelfProducts
            )

            val flaggedCount = allIngredients.count { it.tierEnum() == RiskTier.TRIGGER }
            val cautionCount = allIngredients.count { it.tierEnum() == RiskTier.CAUTION }
            val facilityHits = DeterministicRuleEngine.findCrossContaminationProfileHits(
                crossContaminationWarning = crossContamination,
                activeProfiles = activeProfiles
            )

            val overallTier = when {
                flaggedCount > 0 -> RiskTier.TRIGGER
                cautionCount > 0 || conflictWarnings.isNotEmpty() || facilityHits.isNotEmpty() -> RiskTier.CAUTION
                else -> RiskTier.CLEAR
            }

            val summary = buildString {
                when (overallTier) {
                    RiskTier.TRIGGER -> append("Offline Safety Scan caught $flaggedCount confirmed trigger(s) for your Family Shield profiles.")
                    RiskTier.CAUTION -> append("Offline Safety Scan found $cautionCount ambiguous item(s) or facility/shelf notices to verify.")
                    RiskTier.CLEAR -> append("Offline Safety Scan found no known triggers across ${activeProfiles.size.coerceAtLeast(1)} active profile(s).")
                }
                if (conflictWarnings.isNotEmpty()) {
                    append(" Also detected ${conflictWarnings.size} active skincare shelf clash(es).")
                }
                append(" Tap Deep AI Explain when online for full foreign translation and context.")
            }.take(1500)

            val productName = productNameOverride?.trim()?.takeIf { it.isNotBlank() }
                ?: "Offline Scan (${category.label})"

            return ScanRecord(
                userId = userId,
                productName = productName.take(120),
                category = category.name,
                detectedLanguage = detectedLanguage.ifBlank { "Offline" },
                overallTier = overallTier.name,
                plainEnglishSummary = summary,
                rawExtractedText = trimmedText,
                crossContaminationWarning = crossContamination,
                checkedProfileNames = activeProfiles.map { it.name }.take(20),
                flaggedCount = flaggedCount.toLong(),
                cautionCount = cautionCount.toLong(),
                conflictWarnings = conflictWarnings.take(20),
                ingredients = allIngredients.map { it.toFirestoreMap() },
                favorite = false
            )
        }
    }
}

suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { result ->
        if (cont.isActive) cont.resume(result)
    }
    addOnFailureListener { error ->
        if (cont.isActive) cont.resumeWithException(error)
    }
    addOnCanceledListener {
        cont.cancel()
    }
}
