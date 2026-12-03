package com.example.ai

import androidx.annotation.StringRes
import com.example.R
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Centralized, model-agnostic capability tier configuration.
 * Never hardcode model names inside UI screens or ViewModels — update here only.
 */
object AiModelConfig {
    // Tier 1 — Primary Standard (used when quota < 80% and Eco Mode is off)
    const val PRIMARY_VISION_MODEL = "gemini-3.8-flash"
    const val PRIMARY_REASONING_MODEL = "gemini-3.8-flash"
    const val PRIMARY_SEARCH_MODEL = "gemini-3.8-flash"

    // Tier 2 — High-Efficiency Eco Lite (auto-activated at >= 80% quota, on 429, or when Eco Mode is ON)
    const val ECONOMY_LITE_MODEL = "gemini-3.5-flash-lite"

    // Free-tier daily starter allowances
    const val DAILY_VISION_LIMIT = 8
    const val DAILY_CHAT_LIMIT = 15
    const val DAILY_SEARCH_LIMIT = 5
    const val GRACE_CREDITS_BONUS = 3

    // Guardrail thresholds & token hygiene constants
    const val SOFT_NUDGE_RATIO = 0.80f
    const val FINGERPRINT_CACHE_TTL_MS = 45_000L
    const val MAX_CHAT_SLIDING_WINDOW_TURNS = 6
    const val MAX_VISION_BITMAP_PX = 960
    const val AI_TIMEOUT_MS = 60_000L

    fun isRateLimitOrQuotaError(error: Throwable?): Boolean {
        if (error == null) return false
        val msg = generateSequence(error) { it.cause }
            .mapNotNull { it.message?.lowercase() }
            .joinToString(" ")
        return msg.contains("429") ||
            msg.contains("resource_exhausted") ||
            msg.contains("quota") ||
            msg.contains("rate limit") ||
            msg.contains("too many requests")
    }
}

enum class AiFeature(
    val label: String,
    @StringRes val labelRes: Int,
    val dailyBaseLimit: Int
) {
    VISION("AI Label Decode", R.string.ai_feature_vision, AiModelConfig.DAILY_VISION_LIMIT),
    CHAT("Label Q&A", R.string.ai_feature_chat, AiModelConfig.DAILY_CHAT_LIMIT),
    SEARCH("Web Fact-Check", R.string.ai_feature_search, AiModelConfig.DAILY_SEARCH_LIMIT)
}

enum class AiExecutionTier(
    val badgeLabel: String,
    @StringRes val badgeLabelRes: Int
) {
    PRIMARY_CLOUD("Primary AI", R.string.ai_tier_primary),
    ECO_LITE_CLOUD("Eco Lite AI", R.string.ai_tier_eco),
    BYOK_DIRECT("BYOK Pass-Through", R.string.ai_tier_byok),
    LOCAL_ZERO_COST("Local • 0 Credits", R.string.ai_tier_local)
}

/**
 * Short-lived SHA-256 fingerprint deduplication cache (45s TTL) so double-taps
 * or repeated retries return the identical result for 0 extra tokens.
 */
class AiRequestFingerprintCache<T>(
    private val ttlMs: Long = AiModelConfig.FINGERPRINT_CACHE_TTL_MS,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private data class CacheEntry<T>(val value: T, val expiresAtMs: Long)

    private val entries = ConcurrentHashMap<String, CacheEntry<T>>()

    fun get(fingerprint: String): T? {
        val now = clock()
        val hit = entries[fingerprint] ?: return null
        if (now > hit.expiresAtMs) {
            entries.remove(fingerprint)
            return null
        }
        return hit.value
    }

    fun put(fingerprint: String, value: T) {
        val now = clock()
        if (entries.size > 32) {
            entries.entries.removeIf { it.value.expiresAtMs < now }
        }
        entries[fingerprint] = CacheEntry(value, now + ttlMs)
    }

    companion object {
        fun sha256(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
