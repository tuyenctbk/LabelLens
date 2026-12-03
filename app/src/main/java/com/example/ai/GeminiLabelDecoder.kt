package com.example.ai

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.example.data.DecodedIngredient
import com.example.data.FamilyProfile
import com.example.data.ProductCategory
import com.example.data.RiskTier
import com.example.data.RuleCatalogs
import com.example.data.ScanRecord
import com.example.data.ShelfProduct
import com.example.engine.DeterministicRuleEngine
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

private const val TAG = "GeminiLabelDecoder"

data class DecodeAiOutcome(
    val record: ScanRecord,
    val executionTier: AiExecutionTier,
    val cascadedToEco: Boolean = false,
    val fromCache: Boolean = false
)

data class WebCitation(
    val title: String,
    val uri: String
)

data class WebVerificationResult(
    val summary: String,
    val citations: List<WebCitation>,
    val searchQueries: List<String>,
    val executionTier: AiExecutionTier,
    val searchGrounded: Boolean,
    val notice: String? = null
)

data class LabelQaMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val executionTier: AiExecutionTier? = null
)

data class LabelQaReply(
    val answer: String,
    val executionTier: AiExecutionTier,
    val cascadedToEco: Boolean = false
)

class GeminiLabelDecoder {

    private val byokClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(55, TimeUnit.SECONDS)
            .build()
    }

    private fun requireFirebaseReady() {
        val ready = runCatching {
            FirebaseApp.getInstance()
            true
        }.getOrDefault(false)
        if (!ready) {
            throw IllegalStateException("Cloud AI is not configured in this build — using instant on-device safety scan.")
        }
    }

    private val decodeCache = AiRequestFingerprintCache<ScanRecord>()
    private val searchCache = AiRequestFingerprintCache<WebVerificationResult>()

    private val responseSchema = Schema.obj(
        properties = mapOf(
            "productName" to Schema.string(description = "Best concise product name inferred from label or category, max 80 chars"),
            "category" to Schema.enumeration(
                values = listOf("FOOD", "SKINCARE", "COSMETIC", "SUPPLEMENT", "OTHER"),
                description = "Product category"
            ),
            "detectedLanguage" to Schema.string(description = "Detected source language e.g. English, Japanese, Korean, French"),
            "rawExtractedText" to Schema.string(description = "Exact verbatim ingredient text read from the label including any May Contain / facility warnings"),
            "crossContaminationWarning" to Schema.string(description = "Isolated May Contain or shared-facility warning line if present, else empty string"),
            "plainEnglishSummary" to Schema.string(description = "Clear 2-3 sentence plain-English verdict covering all active household profiles, hidden aliases, and ambiguous sources"),
            "detectedSkincareActives" to Schema.array(
                items = Schema.enumeration(
                    values = listOf(
                        "RETINOID", "BHA", "AHA", "VITAMIN_C",
                        "BENZOYL_PEROXIDE", "NIACINAMIDE", "PEPTIDES", "AZELAIC_ACID"
                    )
                ),
                description = "Detected skincare active ingredient classes if skincare/cosmetic, else empty array"
            ),
            "ingredients" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "raw" to Schema.string(description = "Exact ingredient name as printed on label (original language)"),
                        "canonicalEn" to Schema.string(description = "Plain English canonical name or translation"),
                        "riskTier" to Schema.enumeration(
                            values = listOf("CLEAR", "CAUTION", "TRIGGER"),
                            description = "TRIGGER = confirmed match to profile restriction; CAUTION = ambiguous origin (e.g. E471, glycerin, natural flavor, fragrance) or moderate concern; CLEAR = safe for profiles"
                        ),
                        "matchedProfiles" to Schema.array(
                            items = Schema.string(),
                            description = "Exact names of profiles affected by this ingredient"
                        ),
                        "reason" to Schema.string(description = "Concise 1-sentence plain-English explanation")
                    )
                ),
                description = "Parsed list of ingredients in order of appearance (up to 60 key items)"
            )
        )
    )

    private val structuredConfig = generationConfig {
        responseMimeType = "application/json"
        responseSchema = responseSchema
        temperature = 0.1f
    }

    // Lazily initialize Firebase AI models using centralized AiModelConfig
    private val primaryVisionModel by lazy {
        Firebase.ai.generativeModel(
            modelName = AiModelConfig.PRIMARY_VISION_MODEL,
            generationConfig = structuredConfig
        )
    }

    private val ecoStructuredModel by lazy {
        Firebase.ai.generativeModel(
            modelName = AiModelConfig.ECONOMY_LITE_MODEL,
            generationConfig = structuredConfig
        )
    }

    private val primarySearchModel by lazy {
        Firebase.ai.generativeModel(
            modelName = AiModelConfig.PRIMARY_SEARCH_MODEL,
            tools = listOf(Tool.googleSearch())
        )
    }

    private val ecoSearchModel by lazy {
        Firebase.ai.generativeModel(
            modelName = AiModelConfig.ECONOMY_LITE_MODEL,
            tools = listOf(Tool.googleSearch())
        )
    }

    private val primaryChatModel by lazy {
        Firebase.ai.generativeModel(modelName = AiModelConfig.PRIMARY_REASONING_MODEL)
    }

    private val ecoChatModel by lazy {
        Firebase.ai.generativeModel(modelName = AiModelConfig.ECONOMY_LITE_MODEL)
    }

    suspend fun decodeFromImage(
        bitmap: Bitmap,
        activeProfiles: List<FamilyProfile>,
        shelfProducts: List<ShelfProduct>,
        userId: String,
        preferEcoLite: Boolean = false,
        byokApiKey: String? = null
    ): Result<DecodeAiOutcome> {
        return try {
            val scaled = scaleDownBitmap(bitmap, maxDimension = AiModelConfig.MAX_VISION_BITMAP_PX)
            val profileFingerprint = activeProfiles.joinToString("|") { "${it.id}:${it.allergens}:${it.dietaryRules}:${it.skincareRules}" }
            val gridDigest = computeBitmapGridDigest(scaled)
            val imgKey = AiRequestFingerprintCache.sha256(
                "IMG:${scaled.width}x${scaled.height}:$gridDigest:$profileFingerprint:${shelfProducts.size}"
            )
            decodeCache.get(imgKey)?.let { cached ->
                return Result.success(
                    DecodeAiOutcome(
                        record = cached,
                        executionTier = if (!byokApiKey.isNullOrBlank()) AiExecutionTier.BYOK_DIRECT else AiExecutionTier.LOCAL_ZERO_COST,
                        fromCache = true
                    )
                )
            }

            val prompt = buildInstructionPrompt(activeProfiles, rawTextInput = null)

            if (!byokApiKey.isNullOrBlank()) {
                val modelId = if (preferEcoLite) AiModelConfig.ECONOMY_LITE_MODEL else AiModelConfig.PRIMARY_VISION_MODEL
                val jsonText = callByokGeminiJson(byokApiKey, modelId, prompt, scaled)
                val record = parseAndEnrich(jsonText, "", activeProfiles, shelfProducts, userId)
                decodeCache.put(imgKey, record)
                return Result.success(DecodeAiOutcome(record, AiExecutionTier.BYOK_DIRECT))
            }

            requireFirebaseReady()

            val useEcoFirst = preferEcoLite
            var cascaded = false
            val jsonText = try {
                val model = if (useEcoFirst) ecoStructuredModel else primaryVisionModel
                withTimeout(AiModelConfig.AI_TIMEOUT_MS) {
                    model.generateContent(content { image(scaled); text(prompt) }).text
                } ?: throw IllegalStateException("AI model returned an empty response.")
            } catch (primaryErr: Exception) {
                if (primaryErr is CancellationException && primaryErr !is TimeoutCancellationException) throw primaryErr
                if (!useEcoFirst && AiModelConfig.isRateLimitOrQuotaError(primaryErr)) {
                    Log.w(TAG, "Primary vision hit rate limit — auto-cascading to Eco Lite", primaryErr)
                    cascaded = true
                    withTimeout(AiModelConfig.AI_TIMEOUT_MS) {
                        ecoStructuredModel.generateContent(content { image(scaled); text(prompt) }).text
                    } ?: throw IllegalStateException("Eco Lite AI returned an empty response.")
                } else {
                    throw primaryErr
                }
            }

            val record = parseAndEnrich(jsonText, fallbackRawText = "", activeProfiles, shelfProducts, userId)
            decodeCache.put(imgKey, record)
            val tier = if (useEcoFirst || cascaded) AiExecutionTier.ECO_LITE_CLOUD else AiExecutionTier.PRIMARY_CLOUD
            Result.success(DecodeAiOutcome(record, tier, cascadedToEco = cascaded))
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Multimodal label decode timed out", e)
            Result.failure(Exception("Decoding timed out after 60 seconds. Try framing just the ingredient block with good lighting."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Multimodal label decode failed", e)
            Result.failure(e)
        }
    }

    suspend fun decodeFromText(
        rawIngredientText: String,
        activeProfiles: List<FamilyProfile>,
        shelfProducts: List<ShelfProduct>,
        userId: String,
        hintProductName: String? = null,
        preferEcoLite: Boolean = true,
        byokApiKey: String? = null
    ): Result<DecodeAiOutcome> {
        return try {
            val trimmed = rawIngredientText.trim().take(5500)
            val profileFingerprint = activeProfiles.joinToString("|") { "${it.id}:${it.allergens}:${it.dietaryRules}:${it.skincareRules}" }
            val textKey = AiRequestFingerprintCache.sha256("TXT:$trimmed:$hintProductName:$profileFingerprint:${shelfProducts.size}")
            decodeCache.get(textKey)?.let { cached ->
                return Result.success(DecodeAiOutcome(cached, AiExecutionTier.LOCAL_ZERO_COST, fromCache = true))
            }

            val prompt = buildInstructionPrompt(activeProfiles, rawTextInput = trimmed, hintProductName = hintProductName)

            if (!byokApiKey.isNullOrBlank()) {
                val modelId = if (preferEcoLite) AiModelConfig.ECONOMY_LITE_MODEL else AiModelConfig.PRIMARY_REASONING_MODEL
                val jsonText = callByokGeminiJson(byokApiKey, modelId, prompt, bitmap = null)
                val record = parseAndEnrich(jsonText, trimmed, activeProfiles, shelfProducts, userId)
                decodeCache.put(textKey, record)
                return Result.success(DecodeAiOutcome(record, AiExecutionTier.BYOK_DIRECT))
            }

            requireFirebaseReady()

            val useEcoFirst = preferEcoLite
            var cascaded = false
            val jsonText = try {
                val model = if (useEcoFirst) ecoStructuredModel else primaryVisionModel
                withTimeout(AiModelConfig.AI_TIMEOUT_MS) {
                    model.generateContent(prompt).text
                } ?: throw IllegalStateException("AI model returned an empty response.")
            } catch (primaryErr: Exception) {
                if (primaryErr is CancellationException && primaryErr !is TimeoutCancellationException) throw primaryErr
                if (!useEcoFirst && AiModelConfig.isRateLimitOrQuotaError(primaryErr)) {
                    Log.w(TAG, "Primary text decode hit rate limit — auto-cascading to Eco Lite", primaryErr)
                    cascaded = true
                    withTimeout(AiModelConfig.AI_TIMEOUT_MS) {
                        ecoStructuredModel.generateContent(prompt).text
                    } ?: throw IllegalStateException("Eco Lite AI returned an empty response.")
                } else {
                    throw primaryErr
                }
            }

            val record = parseAndEnrich(jsonText, fallbackRawText = trimmed, activeProfiles, shelfProducts, userId)
            decodeCache.put(textKey, record)
            val tier = if (useEcoFirst || cascaded) AiExecutionTier.ECO_LITE_CLOUD else AiExecutionTier.PRIMARY_CLOUD
            Result.success(DecodeAiOutcome(record, tier, cascadedToEco = cascaded))
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Text label decode timed out", e)
            Result.failure(Exception("Decoding timed out after 60 seconds. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Text label decode failed", e)
            Result.failure(e)
        }
    }

    /**
     * Live Web Fact-Check powered by Google Search Grounding (Tool.googleSearch).
     * Verifies ambiguous ingredient sourcing (E471/glycerin/flavors), Halal/Vegan certification,
     * and recent manufacturer allergen recalls.
     */
    suspend fun verifyOnlineWithSearch(
        scan: ScanRecord,
        activeProfiles: List<FamilyProfile>,
        allowSearchGrounding: Boolean,
        preferEcoLite: Boolean,
        byokApiKey: String? = null
    ): Result<WebVerificationResult> {
        return try {
            val cacheKey = AiRequestFingerprintCache.sha256(
                "VERIFY:${scan.productName}:${scan.rawExtractedText.take(200)}:$allowSearchGrounding:${activeProfiles.size}"
            )
            searchCache.get(cacheKey)?.let { return Result.success(it) }

            val ambiguousList = scan.decodedIngredients()
                .filter { it.tierEnum() != RiskTier.CLEAR }
                .take(8)
                .joinToString(", ") { "${it.canonicalEn} (${it.raw})" }
                .ifBlank { "general allergen & certification status" }

            val profileSummary = activeProfiles.joinToString("; ") { p ->
                val rules = (p.allergens + p.dietaryRules + p.skincareRules).joinToString(",")
                "${p.name}: $rules"
            }.ifBlank { "General allergen & dietary safety" }

            val prompt = buildString {
                appendLine("Verify this product for a shopper standing in the store aisle:")
                appendLine("Product: ${scan.productName} (${scan.categoryEnum().label}, ${scan.detectedLanguage})")
                appendLine("Flagged/Ambiguous ingredients: $ambiguousList")
                appendLine("Household rules: $profileSummary")
                appendLine()
                appendLine("Provide a concise 3-bullet plain-English fact-check covering:")
                appendLine("1. Any known recent allergen recalls or reformulations for this brand/product.")
                appendLine("2. Whether ambiguous additives (e.g., E471, glycerin, natural flavor) or Halal/Vegan certifications are clarified publicly by the manufacturer.")
                appendLine("3. Practical next step to confirm on the physical package.")
                appendLine("Be epistemically honest: if no official public manufacturer statement exists, clearly say 'Unconfirmed publicly — verify with manufacturer'.")
            }

            if (!byokApiKey.isNullOrBlank()) {
                val modelId = if (preferEcoLite) AiModelConfig.ECONOMY_LITE_MODEL else AiModelConfig.PRIMARY_SEARCH_MODEL
                val byokRes = callByokGeminiText(byokApiKey, modelId, prompt, enableGoogleSearch = allowSearchGrounding)
                searchCache.put(cacheKey, byokRes)
                return Result.success(byokRes)
            }

            requireFirebaseReady()

            if (!allowSearchGrounding) {
                val text = withTimeout(AiModelConfig.AI_TIMEOUT_MS) {
                    ecoChatModel.generateContent(prompt).text
                }?.trim().orEmpty()
                if (text.isBlank()) return Result.failure(IllegalStateException("Empty AI response."))
                val res = WebVerificationResult(
                    summary = text,
                    citations = emptyList(),
                    searchQueries = emptyList(),
                    executionTier = AiExecutionTier.ECO_LITE_CLOUD,
                    searchGrounded = false,
                    notice = "Live web fact-check limit reached — standard Eco AI guidance shown."
                )
                searchCache.put(cacheKey, res)
                return Result.success(res)
            }

            val useEcoFirst = preferEcoLite
            var cascaded = false
            val response = try {
                val model = if (useEcoFirst) ecoSearchModel else primarySearchModel
                withTimeout(AiModelConfig.AI_TIMEOUT_MS) { model.generateContent(prompt) }
            } catch (err: Exception) {
                if (err is CancellationException && err !is TimeoutCancellationException) throw err
                if (!useEcoFirst && AiModelConfig.isRateLimitOrQuotaError(err)) {
                    cascaded = true
                    withTimeout(AiModelConfig.AI_TIMEOUT_MS) { ecoSearchModel.generateContent(prompt) }
                } else {
                    throw err
                }
            }

            val text = response.text?.trim().orEmpty()
            if (text.isBlank()) return Result.failure(IllegalStateException("Empty verification response."))

            val grounding = response.candidates.firstOrNull()?.groundingMetadata
            val citations = grounding?.groundingChunks
                ?.mapNotNull { chunk ->
                    val web = chunk.web
                    val uri = web?.uri?.trim().orEmpty()
                    val title = web?.title?.trim().orEmpty().ifBlank { uri }
                    if (uri.isNotBlank()) WebCitation(title = title, uri = uri) else null
                }
                ?.distinctBy { it.uri }
                ?.take(6)
                ?: emptyList()
            val queries = grounding?.webSearchQueries?.filter { it.isNotBlank() }?.take(4) ?: emptyList()

            val result = WebVerificationResult(
                summary = text,
                citations = citations,
                searchQueries = queries,
                executionTier = if (useEcoFirst || cascaded) AiExecutionTier.ECO_LITE_CLOUD else AiExecutionTier.PRIMARY_CLOUD,
                searchGrounded = citations.isNotEmpty() || queries.isNotEmpty(),
                notice = if (cascaded) "Auto-switched to Eco Lite for high-speed grounded verification." else null
            )
            searchCache.put(cacheKey, result)
            Result.success(result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Online verification failed", e)
            Result.failure(e)
        }
    }

    /**
     * Scoped "Ask About This Label" Q&A using a 6-turn sliding context window + compact scan state.
     */
    suspend fun askAboutLabel(
        question: String,
        scan: ScanRecord,
        activeProfiles: List<FamilyProfile>,
        shelfProducts: List<ShelfProduct>,
        recentHistory: List<LabelQaMessage>,
        preferEcoLite: Boolean,
        byokApiKey: String? = null
    ): Result<LabelQaReply> {
        return try {
            val slidingTurns = recentHistory.takeLast(AiModelConfig.MAX_CHAT_SLIDING_WINDOW_TURNS)
            val flaggedSummary = scan.decodedIngredients()
                .filter { it.tierEnum() != RiskTier.CLEAR }
                .take(10)
                .joinToString("; ") { "${it.canonicalEn} [${it.riskTier} for ${it.matchedProfiles.joinToString(",")}]" }
                .ifBlank { "No flagged ingredients" }
            val shelfSummary = shelfProducts.take(8).joinToString(", ") {
                "${it.productName} (${it.timeEnum().label}: ${it.activeKeys.joinToString("/")})"
            }.ifBlank { "Empty shelf" }
            val profileSummary = activeProfiles.joinToString("; ") {
                "${it.name}: allergens=${it.allergens}, dietary=${it.dietaryRules}, skincare=${it.skincareRules}"
            }.ifBlank { "General check" }

            val prompt = buildString {
                appendLine("You are LabelLens, a concise, safety-first aisle assistant answering a follow-up question about ONE scanned product.")
                appendLine("PRODUCT: ${scan.productName} (${scan.categoryEnum().label}, ${scan.detectedLanguage}, Verdict=${scan.overallTier})")
                appendLine("SUMMARY: ${scan.plainEnglishSummary}")
                appendLine("FLAGGED: $flaggedSummary")
                if (scan.crossContaminationWarning.isNotBlank()) {
                    appendLine("FACILITY WARNING: ${scan.crossContaminationWarning}")
                }
                if (scan.conflictWarnings.isNotEmpty()) {
                    appendLine("SHELF CLASHES: ${scan.conflictWarnings.joinToString(" | ")}")
                }
                appendLine("ACTIVE PROFILES: $profileSummary")
                appendLine("SAVED SKINCARE SHELF: $shelfSummary")
                if (slidingTurns.isNotEmpty()) {
                    appendLine()
                    appendLine("RECENT CONVERSATION (last ${slidingTurns.size} turns):")
                    slidingTurns.forEach { msg ->
                        appendLine("${if (msg.isUser) "Shopper" else "LabelLens"}: ${msg.text.take(350)}")
                    }
                }
                appendLine()
                appendLine("SHOPPER QUESTION: ${question.trim().take(500)}")
                appendLine("Reply in 2–4 concise, practical sentences. Never give medical diagnosis; encourage verifying physical packaging for severe allergies.")
            }

            if (!byokApiKey.isNullOrBlank()) {
                val modelId = if (preferEcoLite) AiModelConfig.ECONOMY_LITE_MODEL else AiModelConfig.PRIMARY_REASONING_MODEL
                val res = callByokGeminiText(byokApiKey, modelId, prompt, enableGoogleSearch = false)
                return Result.success(LabelQaReply(res.summary, AiExecutionTier.BYOK_DIRECT))
            }

            requireFirebaseReady()

            val useEcoFirst = preferEcoLite
            var cascaded = false
            val replyText = try {
                val model = if (useEcoFirst) ecoChatModel else primaryChatModel
                withTimeout(AiModelConfig.AI_TIMEOUT_MS) { model.generateContent(prompt).text }
                    ?: throw IllegalStateException("Empty Q&A response.")
            } catch (err: Exception) {
                if (err is CancellationException && err !is TimeoutCancellationException) throw err
                if (!useEcoFirst && AiModelConfig.isRateLimitOrQuotaError(err)) {
                    cascaded = true
                    withTimeout(AiModelConfig.AI_TIMEOUT_MS) { ecoChatModel.generateContent(prompt).text }
                        ?: throw IllegalStateException("Empty Eco Lite Q&A response.")
                } else {
                    throw err
                }
            }

            val tier = if (useEcoFirst || cascaded) AiExecutionTier.ECO_LITE_CLOUD else AiExecutionTier.PRIMARY_CLOUD
            Result.success(LabelQaReply(replyText.trim(), tier, cascadedToEco = cascaded))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Label Q&A failed", e)
            Result.failure(e)
        }
    }

    // ---- Optional End-User BYOK Direct Pass-Through (User's Own Key Only) ----

    private suspend fun callByokGeminiJson(
        apiKey: String,
        modelId: String,
        prompt: String,
        bitmap: Bitmap?
    ): String = withContext(Dispatchers.IO) {
        val parts = JSONArray()
        if (bitmap != null) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
            val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            parts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject().put("mimeType", "image/jpeg").put("data", b64)
                )
            )
        }
        parts.put(JSONObject().put("text", "$prompt\nReturn ONLY a raw JSON object with keys: productName, category, detectedLanguage, rawExtractedText, crossContaminationWarning, plainEnglishSummary, detectedSkincareActives, ingredients."))

        val bodyJson = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseMimeType", "application/json")
                    .put("temperature", 0.1)
            )

        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        byokClient.newCall(request).execute().use { resp ->
            val rawBody = resp.body.string()
            if (!resp.isSuccessful) {
                throw IllegalStateException("BYOK Gemini API error (${resp.code}): ${rawBody.take(180)}")
            }
            extractTextFromRestResponse(rawBody)
        }
    }

    private suspend fun callByokGeminiText(
        apiKey: String,
        modelId: String,
        prompt: String,
        enableGoogleSearch: Boolean
    ): WebVerificationResult = withContext(Dispatchers.IO) {
        val bodyJson = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
        if (enableGoogleSearch) {
            bodyJson.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
        }

        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        byokClient.newCall(request).execute().use { resp ->
            val rawBody = resp.body.string()
            if (!resp.isSuccessful) {
                throw IllegalStateException("BYOK Gemini API error (${resp.code}): ${rawBody.take(180)}")
            }
            val root = JSONObject(rawBody)
            val candidate = root.optJSONArray("candidates")?.optJSONObject(0)
            val text = extractTextFromRestResponse(rawBody)
            val gm = candidate?.optJSONObject("groundingMetadata")
            val citations = mutableListOf<WebCitation>()
            val chunks = gm?.optJSONArray("groundingChunks")
            if (chunks != null) {
                for (i in 0 until chunks.length()) {
                    val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: continue
                    val uri = web.optString("uri", "").trim()
                    val title = web.optString("title", "").trim().ifBlank { uri }
                    if (uri.isNotBlank()) citations.add(WebCitation(title, uri))
                }
            }
            val queries = mutableListOf<String>()
            val qArr = gm?.optJSONArray("webSearchQueries")
            if (qArr != null) {
                for (i in 0 until qArr.length()) {
                    val q = qArr.optString(i, "").trim()
                    if (q.isNotBlank()) queries.add(q)
                }
            }
            WebVerificationResult(
                summary = text,
                citations = citations.distinctBy { it.uri }.take(6),
                searchQueries = queries.take(4),
                executionTier = AiExecutionTier.BYOK_DIRECT,
                searchGrounded = enableGoogleSearch && (citations.isNotEmpty() || queries.isNotEmpty())
            )
        }
    }

    private fun extractTextFromRestResponse(rawBody: String): String {
        val root = JSONObject(rawBody)
        val parts = root.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
        val sb = StringBuilder()
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val t = parts.optJSONObject(i)?.optString("text", "").orEmpty()
                if (t.isNotBlank()) sb.append(t)
            }
        }
        return sb.toString().trim().ifBlank {
            throw IllegalStateException("BYOK Gemini response contained no text.")
        }
    }

    private fun buildInstructionPrompt(
        activeProfiles: List<FamilyProfile>,
        rawTextInput: String?,
        hintProductName: String? = null
    ): String {
        val profilesDescription = if (activeProfiles.isEmpty()) {
            "- Default General Check: Flag common major allergens, ultra-processed additives, and skincare irritants."
        } else {
            activeProfiles.joinToString("\n") { p ->
                val a = p.allergens.map { RuleCatalogs.labelForKey(it) }.joinToString(", ").ifEmpty { "None" }
                val d = p.dietaryRules.map { RuleCatalogs.labelForKey(it) }.joinToString(", ").ifEmpty { "None" }
                val s = p.skincareRules.map { RuleCatalogs.labelForKey(it) }.joinToString(", ").ifEmpty { "None" }
                val c = p.customKeywords.joinToString(", ").ifEmpty { "None" }
                "- Profile \"${p.name}\" (${p.roleTag}): Allergens=[$a]; Dietary=[$d]; Skincare=[$s]; CustomAvoid=[$c]"
            }
        }

        return buildString {
            appendLine("You are LabelLens, an expert food, cosmetic, and skincare ingredient & allergen decoder.")
            appendLine("Analyze the provided product label carefully — including foreign scripts (Japanese Kanji/Kana, Korean Hangul, Chinese, French, EU E-numbers, INCI names).")
            appendLine()
            appendLine("ACTIVE HOUSEHOLD PROFILES TO CHECK SIMULTANEOUSLY:")
            appendLine(profilesDescription)
            appendLine()
            appendLine("STRICT RULES:")
            appendLine("1. Epistemic Honesty (3-tier traffic light):")
            appendLine("   - TRIGGER: Confirmed match or hidden alias (e.g., Sodium Caseinate/Whey -> Dairy, E120 Carmine/E904 Shellac -> Halal/Vegan, Polysorbate 20 -> Fungal Acne, カシューナッツ -> Cashew).")
            appendLine("   - CAUTION: Ambiguous origin where label doesn't specify plant vs animal/synthetic (e.g., E471, Glycerin, Stearic Acid, Natural Flavor, Fragrance/Parfum, Shortening) OR moderate concern.")
            appendLine("   - CLEAR: Safe for all active profiles.")
            appendLine("2. Separate 'May Contain' / 'Processed in a facility...' lines into crossContaminationWarning.")
            appendLine("3. Translate every foreign ingredient into plain English in canonicalEn while keeping the original text in raw.")
            appendLine("4. If the label is skincare/cosmetic, identify any active classes in detectedSkincareActives.")
            if (!hintProductName.isNullOrBlank()) {
                appendLine("5. Suggested product name: $hintProductName")
            }
            if (!rawTextInput.isNullOrBlank()) {
                appendLine()
                appendLine("LABEL INGREDIENT TEXT:")
                appendLine(rawTextInput)
            } else {
                appendLine()
                appendLine("Read the ingredient list directly from the image and copy the verbatim text into rawExtractedText.")
            }
        }
    }

    private fun parseAndEnrich(
        jsonString: String,
        fallbackRawText: String,
        activeProfiles: List<FamilyProfile>,
        shelfProducts: List<ShelfProduct>,
        userId: String
    ): ScanRecord {
        val json = JSONObject(jsonString)
        val productName = json.optString("productName", "").trim().ifBlank { "Decoded Product" }.take(120)
        val category = ProductCategory.fromRaw(json.optString("category", "OTHER"))
        val detectedLanguage = json.optString("detectedLanguage", "English").trim().ifBlank { "English" }.take(40)
        val rawExtractedText = json.optString("rawExtractedText", "").trim()
            .ifBlank { fallbackRawText }
            .take(6000)

        val aiFacilityWarning = json.optString("crossContaminationWarning", "").trim()
        val detFacilityWarning = DeterministicRuleEngine.extractCrossContaminationLine(rawExtractedText)
        val crossContaminationWarning = when {
            aiFacilityWarning.isNotBlank() -> aiFacilityWarning
            detFacilityWarning.isNotBlank() -> detFacilityWarning
            else -> ""
        }.take(500)

        val aiActives = mutableListOf<String>()
        val activesArr = json.optJSONArray("detectedSkincareActives")
        if (activesArr != null) {
            for (i in 0 until activesArr.length()) {
                val v = activesArr.optString(i, "").trim()
                if (v.isNotBlank()) aiActives.add(v)
            }
        }

        val aiIngredients = mutableListOf<DecodedIngredient>()
        val ingArr = json.optJSONArray("ingredients")
        if (ingArr != null) {
            for (i in 0 until ingArr.length()) {
                val obj = ingArr.optJSONObject(i) ?: continue
                val profilesList = mutableListOf<String>()
                val mp = obj.optJSONArray("matchedProfiles")
                if (mp != null) {
                    for (j in 0 until mp.length()) {
                        val name = mp.optString(j, "").trim()
                        if (name.isNotBlank()) profilesList.add(name)
                    }
                }
                val raw = obj.optString("raw", "").trim()
                val canonical = obj.optString("canonicalEn", raw).trim().ifBlank { raw }
                if (raw.isBlank() && canonical.isBlank()) continue
                aiIngredients.add(
                    DecodedIngredient(
                        raw = raw.ifBlank { canonical },
                        canonicalEn = canonical,
                        riskTier = RiskTier.fromRaw(obj.optString("riskTier", "CLEAR")).name,
                        matchedProfiles = profilesList,
                        reason = obj.optString("reason", "").trim(),
                        sourceEngine = "AI"
                    )
                )
            }
        }

        val mergedIngredients = DeterministicRuleEngine.mergeWithAiIngredients(
            aiIngredients = aiIngredients,
            rawText = rawExtractedText,
            activeProfiles = activeProfiles
        ).take(120)

        val detectedActives = DeterministicRuleEngine.detectSkincareActives(
            rawText = "$rawExtractedText ${mergedIngredients.joinToString(" ") { it.canonicalEn }}",
            aiActives = aiActives
        )
        val conflictWarnings = DeterministicRuleEngine.evaluateShelfConflicts(
            category = category,
            detectedActives = detectedActives,
            shelfProducts = shelfProducts
        )

        val flaggedCount = mergedIngredients.count { it.tierEnum() == RiskTier.TRIGGER }
        val cautionCount = mergedIngredients.count { it.tierEnum() == RiskTier.CAUTION }
        val facilityProfileHits = DeterministicRuleEngine.findCrossContaminationProfileHits(
            crossContaminationWarning = crossContaminationWarning,
            activeProfiles = activeProfiles
        )

        val overallTier = when {
            flaggedCount > 0 -> RiskTier.TRIGGER
            cautionCount > 0 || conflictWarnings.isNotEmpty() || facilityProfileHits.isNotEmpty() -> RiskTier.CAUTION
            else -> RiskTier.CLEAR
        }

        val baseSummary = json.optString("plainEnglishSummary", "").trim().ifBlank {
            when (overallTier) {
                RiskTier.TRIGGER -> "Found $flaggedCount confirmed trigger(s) for your active Family Shield profiles."
                RiskTier.CAUTION -> "No confirmed triggers, but $cautionCount ambiguous ingredient(s) or notices need verification."
                RiskTier.CLEAR -> "No flagged ingredients matched your active Family Shield profiles."
            }
        }
        val enrichedSummary = if (conflictWarnings.isNotEmpty() && !baseSummary.contains("shelf", ignoreCase = true)) {
            "$baseSummary Also flagged ${conflictWarnings.size} active clash(es) with your saved Skincare Shelf."
        } else {
            baseSummary
        }.take(1500)

        return ScanRecord(
            userId = userId,
            productName = productName,
            category = category.name,
            detectedLanguage = detectedLanguage,
            overallTier = overallTier.name,
            plainEnglishSummary = enrichedSummary,
            rawExtractedText = rawExtractedText,
            crossContaminationWarning = crossContaminationWarning,
            checkedProfileNames = activeProfiles.map { it.name }.take(20),
            flaggedCount = flaggedCount.toLong(),
            cautionCount = cautionCount.toLong(),
            conflictWarnings = conflictWarnings.take(20),
            ingredients = mergedIngredients.map { it.toFirestoreMap() },
            favorite = false
        )
    }

    private fun scaleDownBitmap(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val softwareBitmap = if (
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
            bitmap.config == Bitmap.Config.HARDWARE
        ) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }
        val width = softwareBitmap.width
        val height = softwareBitmap.height
        if (width <= maxDimension && height <= maxDimension) return softwareBitmap
        val ratio = maxDimension.toFloat() / maxOf(width, height).toFloat()
        val newW = (width * ratio).toInt().coerceAtLeast(1)
        val newH = (height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(softwareBitmap, newW, newH, true)
    }

    /**
     * Samples a 9x9 (81-point) spatial grid across the scaled bitmap so different labels
     * with matching center pixels (e.g. white packaging backgrounds) never collide in cache.
     */
    private fun computeBitmapGridDigest(bitmap: Bitmap): String {
        if (bitmap.isRecycled) return "recycled"
        val w = bitmap.width.coerceAtLeast(1)
        val h = bitmap.height.coerceAtLeast(1)
        val sb = StringBuilder(81 * 9)
        for (gy in 1..9) {
            val y = ((h - 1) * gy) / 10
            for (gx in 1..9) {
                val x = ((w - 1) * gx) / 10
                sb.append(Integer.toHexString(bitmap.getPixel(x, y)))
                sb.append(',')
            }
        }
        return sb.toString()
    }
}

/**
 * Tier 3 Instant Local Reflex Engine (0 Cloud Tokens):
 * Answers common in-aisle follow-up questions deterministically from the scan's
 * real flagged ingredients, Family Shield profiles, facility notices, and Skincare Shelf.
 */
object LocalLabelReflexEngine {

    fun answerLocally(
        question: String,
        scan: ScanRecord,
        activeProfiles: List<FamilyProfile>,
        shelfProducts: List<ShelfProduct>
    ): String {
        val q = question.lowercase()
        val ingredients = scan.decodedIngredients()
        val triggers = ingredients.filter { it.tierEnum() == RiskTier.TRIGGER }
        val cautions = ingredients.filter { it.tierEnum() == RiskTier.CAUTION }

        // 1. Shelf / layering / routine question
        if (q.contains("shelf") || q.contains("layer") || q.contains("routine") || q.contains("retinol") || q.contains("morning") || q.contains("night")) {
            return if (scan.conflictWarnings.isNotEmpty()) {
                "Local Shelf Check (${shelfProducts.size} saved items): ${scan.conflictWarnings.joinToString(" ")} Tip: Alternate nights or separate strong acids/Vitamin C (AM) from Retinoids (PM)."
            } else {
                "Local Shelf Check: No active ingredient clashes were found against your ${shelfProducts.size} saved Skincare Shelf item(s) for ${scan.productName}."
            }
        }

        // 2. Facility / cross-contamination / traces question
        if (q.contains("facility") || q.contains("may contain") || q.contains("trace") || q.contains("cross")) {
            return if (scan.crossContaminationWarning.isNotBlank()) {
                "Shared-Facility Notice found on label: \"${scan.crossContaminationWarning}\". For severe anaphylactic allergies, avoid shared-line products unless manufacturer confirms dedicated lines."
            } else {
                "No 'May Contain' or shared-facility warning line was extracted from ${scan.productName}. Always double-check the fine print near the bottom of the physical wrapper."
            }
        }

        // 3. Clerk / travel note request
        if (q.contains("clerk") || q.contains("japanese") || q.contains("korean") || q.contains("ask") || q.contains("phrase")) {
            val allergenList = activeProfiles.flatMap { it.allergens + it.dietaryRules }
                .distinct()
                .map { RuleCatalogs.labelForKey(it) }
                .take(5)
                .joinToString(", ")
                .ifBlank { "allergens" }
            return "Shopper Note (0 credits): \"Excuse me, does this contain $allergenList?\" • JP: 「すみません、これに($allergenList)は入っていますか？」 • KO: 「실례지만 여기에 ($allergenList) 성분이 들어있나요?」"
        }

        // 4. Specific profile question
        val mentionedProfile = activeProfiles.firstOrNull { q.contains(it.name.lowercase()) }
        if (mentionedProfile != null) {
            val pTriggers = triggers.filter { mentionedProfile.name in it.matchedProfiles }
            val pCautions = cautions.filter { mentionedProfile.name in it.matchedProfiles }
            return when {
                pTriggers.isNotEmpty() -> "For ${mentionedProfile.name}: AVOID — confirmed trigger(s) found: ${pTriggers.joinToString(", ") { "${it.canonicalEn} (${it.raw})" }}."
                pCautions.isNotEmpty() -> "For ${mentionedProfile.name}: VERIFY — ambiguous item(s): ${pCautions.joinToString(", ") { "${it.canonicalEn} (${it.raw})" }}."
                else -> "For ${mentionedProfile.name}: CLEAR — no triggers or ambiguous flags matched this profile on ${scan.productName}."
            }
        }

        // 5. General / ambiguous / summary question
        return buildString {
            append("Instant Local Summary for ${scan.productName} (${scan.tierEnum().label}): ")
            if (triggers.isNotEmpty()) {
                append("Triggers: ${triggers.take(4).joinToString(", ") { "${it.canonicalEn} (${it.raw})" }}. ")
            }
            if (cautions.isNotEmpty()) {
                append("Ambiguous/Verify: ${cautions.take(4).joinToString(", ") { "${it.canonicalEn} (${it.raw})" }}. ")
            }
            if (triggers.isEmpty() && cautions.isEmpty()) {
                append("No flagged ingredients matched your ${activeProfiles.size.coerceAtLeast(1)} active profile(s). ")
            }
            append("Claim +3 Grace Credits or enable BYOK to ask open-ended cloud AI questions.")
        }
    }
}
