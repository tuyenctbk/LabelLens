package com.example.analytics

import kotlin.math.pow

enum class EngagementPromptType(val key: String) {
    UPDATE("update"),
    RATE("rate"),
    SHARE("share")
}

enum class PromptTriggerMoment {
    APP_STARTUP,
    POST_HELPFUL_SCAN,
    POST_FAVORITE_SAVED,
    POST_COMPARE_COMPLETED,
    POST_VERDICT_CARD_SHARED,
    POST_PROFILE_OR_SHELF_SAVED
}

data class UpdateAvailability(
    val latestVersionCode: Int,
    val latestVersionName: String,
    val releaseNotes: String = "Includes improved label decoding accuracy and stability fixes.",
    val isUrgentSecurityUpdate: Boolean = false
)

data class PromptHistory(
    val shownCount: Int = 0,
    val dismissCount: Int = 0,
    val lastShownAtMs: Long = 0L,
    val completed: Boolean = false,
    val optedOutForever: Boolean = false,
    val lastPromptedVersionCode: Int = 0
)

data class EngagementSignals(
    val nowMs: Long,
    val firstInstallAtMs: Long,
    val sessionStartAtMs: Long,
    val sessionCount: Int,
    val successfulScanCount: Int,
    val positiveActionCount: Int,
    val verdictCardsShared: Int,
    val recentErrorCountInSession: Int,
    val promptShownThisSession: Boolean,
    val globalLastPromptAtMs: Long,
    val isBlockingUiActive: Boolean,
    val currentVersionCode: Int,
    val availableUpdate: UpdateAvailability? = null,
    val updateHistory: PromptHistory = PromptHistory(),
    val rateHistory: PromptHistory = PromptHistory(),
    val shareHistory: PromptHistory = PromptHistory()
)

data class EngagementDecision(
    val prompt: EngagementPromptType?,
    val reason: String
)

/**
 * Minimal-frequency, anti-annoyance auto-popup selection algorithm.
 *
 * Hard Guarantees:
 * - NEVER shows Rate or Share popups at app startup (APP_STARTUP).
 * - NEVER interrupts active flows (splash, onboarding, auth, decoding, error/quota recovery).
 * - NEVER prompts a user who experienced an error/failure in the current session.
 * - Hard session cap: at most 1 auto-popup per app session.
 * - Global cross-popup cooldown: minimum 7 days between ANY two popups (even across types).
 * - Exponential backoff on every dismissal + strict lifetime show caps.
 */
object EngagementPromptEngine {

    const val DAY_MS: Long = 24L * 60L * 60L * 1000L
    const val MIN_SESSION_DWELL_MS: Long = 25_000L
    const val GLOBAL_COOLDOWN_DAYS: Int = 7

    // Rate App guardrails
    const val RATE_MIN_INSTALL_DAYS: Int = 3
    const val RATE_MIN_SESSIONS: Int = 3
    const val RATE_MIN_SCANS: Int = 4
    const val RATE_BASE_COOLDOWN_DAYS: Int = 14
    const val RATE_MAX_LIFETIME_SHOWS: Int = 3

    // Share App guardrails
    const val SHARE_MIN_INSTALL_DAYS: Int = 2
    const val SHARE_MIN_SESSIONS: Int = 2
    const val SHARE_MIN_SCANS: Int = 3
    const val SHARE_BASE_COOLDOWN_DAYS: Int = 21
    const val SHARE_MAX_LIFETIME_SHOWS: Int = 2

    // Update guardrails
    const val UPDATE_BASE_COOLDOWN_DAYS: Int = 10
    const val UPDATE_MAX_SHOWS_PER_VERSION: Int = 2

    fun evaluate(
        moment: PromptTriggerMoment,
        signals: EngagementSignals
    ): EngagementDecision {
        // 1. Never interrupt active critical UI flows
        if (signals.isBlockingUiActive) {
            return EngagementDecision(null, "suppressed_blocking_ui_active")
        }

        // 2. Hard cap: MAX 1 auto-popup per session
        if (signals.promptShownThisSession) {
            return EngagementDecision(null, "suppressed_session_cap_reached")
        }

        val candidates = mutableListOf<Pair<EngagementPromptType, Int>>()

        // 3. Evaluate Update availability
        val update = signals.availableUpdate
        if (update != null && update.latestVersionCode > signals.currentVersionCode) {
            if (isUpdateEligible(moment, signals, update)) {
                val score = if (update.isUrgentSecurityUpdate) 100 else 85
                candidates.add(EngagementPromptType.UPDATE to score)
            }
        }

        // 4. Hard guardrails for non-urgent delight prompts (RATE / SHARE)
        val allowDelightPrompts =
            moment != PromptTriggerMoment.APP_STARTUP &&
                signals.recentErrorCountInSession == 0 &&
                (signals.nowMs - signals.sessionStartAtMs) >= MIN_SESSION_DWELL_MS &&
                isPastGlobalCooldown(signals.nowMs, signals.globalLastPromptAtMs)

        if (allowDelightPrompts) {
            if (isRateEligible(moment, signals)) {
                val score = 70 + signals.successfulScanCount.coerceAtMost(20)
                candidates.add(EngagementPromptType.RATE to score)
            }
            if (isShareEligible(moment, signals)) {
                val bonus = if (moment == PromptTriggerMoment.POST_VERDICT_CARD_SHARED) 25 else 0
                candidates.add(EngagementPromptType.SHARE to (55 + bonus))
            }
        }

        val winner = candidates.maxByOrNull { it.second }?.first
        return if (winner != null) {
            EngagementDecision(winner, "selected_${winner.key}_at_${moment.name.lowercase()}")
        } else {
            val reason = when {
                moment == PromptTriggerMoment.APP_STARTUP -> "suppressed_never_at_startup"
                signals.recentErrorCountInSession > 0 -> "suppressed_recent_session_error"
                (signals.nowMs - signals.sessionStartAtMs) < MIN_SESSION_DWELL_MS -> "suppressed_session_too_fresh"
                !isPastGlobalCooldown(signals.nowMs, signals.globalLastPromptAtMs) -> "suppressed_global_7d_cooldown"
                else -> "no_candidate_met_maturity_thresholds"
            }
            EngagementDecision(null, reason)
        }
    }

    private fun isPastGlobalCooldown(nowMs: Long, globalLastPromptAtMs: Long): Boolean {
        if (globalLastPromptAtMs <= 0L) return true
        return (nowMs - globalLastPromptAtMs) >= GLOBAL_COOLDOWN_DAYS * DAY_MS
    }

    private fun exponentialBackoffMs(baseDays: Int, dismissCount: Int): Long {
        val factor = 2.0.pow(dismissCount.coerceIn(0, 3).toDouble()).toLong()
        return baseDays * factor * DAY_MS
    }

    private fun isUpdateEligible(
        moment: PromptTriggerMoment,
        signals: EngagementSignals,
        update: UpdateAvailability
    ): Boolean {
        val hist = signals.updateHistory
        val sameVersion = hist.lastPromptedVersionCode == update.latestVersionCode

        if (update.isUrgentSecurityUpdate) {
            // Even urgent updates wait at least 24h between reminders
            return hist.lastShownAtMs <= 0L || (signals.nowMs - hist.lastShownAtMs) >= DAY_MS
        }

        // Standard (non-urgent) updates NEVER appear at cold app startup
        if (moment == PromptTriggerMoment.APP_STARTUP) return false
        if (hist.optedOutForever) return false
        if (!isPastGlobalCooldown(signals.nowMs, signals.globalLastPromptAtMs)) return false
        if (sameVersion && hist.shownCount >= UPDATE_MAX_SHOWS_PER_VERSION) return false

        val cooldownMs = exponentialBackoffMs(UPDATE_BASE_COOLDOWN_DAYS, if (sameVersion) hist.dismissCount else 0)
        if (sameVersion && hist.lastShownAtMs > 0L && (signals.nowMs - hist.lastShownAtMs) < cooldownMs) {
            return false
        }
        return moment == PromptTriggerMoment.POST_HELPFUL_SCAN ||
            moment == PromptTriggerMoment.POST_COMPARE_COMPLETED ||
            moment == PromptTriggerMoment.POST_PROFILE_OR_SHELF_SAVED
    }

    private fun isRateEligible(
        moment: PromptTriggerMoment,
        signals: EngagementSignals
    ): Boolean {
        val hist = signals.rateHistory
        if (hist.completed || hist.optedOutForever) return false
        if (hist.shownCount >= RATE_MAX_LIFETIME_SHOWS) return false

        val positiveMoment = moment == PromptTriggerMoment.POST_HELPFUL_SCAN ||
            moment == PromptTriggerMoment.POST_FAVORITE_SAVED ||
            moment == PromptTriggerMoment.POST_COMPARE_COMPLETED
        if (!positiveMoment) return false

        val daysSinceInstall = ((signals.nowMs - signals.firstInstallAtMs) / DAY_MS).coerceAtLeast(0L)
        if (daysSinceInstall < RATE_MIN_INSTALL_DAYS) return false
        if (signals.sessionCount < RATE_MIN_SESSIONS) return false
        if (signals.successfulScanCount < RATE_MIN_SCANS) return false

        if (hist.lastShownAtMs > 0L) {
            val cooldownMs = exponentialBackoffMs(RATE_BASE_COOLDOWN_DAYS, hist.dismissCount)
            if ((signals.nowMs - hist.lastShownAtMs) < cooldownMs) return false
        }
        return true
    }

    private fun isShareEligible(
        moment: PromptTriggerMoment,
        signals: EngagementSignals
    ): Boolean {
        val hist = signals.shareHistory
        if (hist.optedOutForever) return false
        if (hist.shownCount >= SHARE_MAX_LIFETIME_SHOWS) return false

        val goodMoment = moment == PromptTriggerMoment.POST_HELPFUL_SCAN ||
            moment == PromptTriggerMoment.POST_VERDICT_CARD_SHARED ||
            moment == PromptTriggerMoment.POST_COMPARE_COMPLETED ||
            moment == PromptTriggerMoment.POST_PROFILE_OR_SHELF_SAVED
        if (!goodMoment) return false

        val daysSinceInstall = ((signals.nowMs - signals.firstInstallAtMs) / DAY_MS).coerceAtLeast(0L)
        if (daysSinceInstall < SHARE_MIN_INSTALL_DAYS) return false
        if (signals.sessionCount < SHARE_MIN_SESSIONS) return false

        val hasProvenValue = signals.successfulScanCount >= SHARE_MIN_SCANS ||
            signals.verdictCardsShared >= 1 ||
            signals.positiveActionCount >= 3
        if (!hasProvenValue) return false

        if (hist.lastShownAtMs > 0L) {
            val cooldownMs = exponentialBackoffMs(SHARE_BASE_COOLDOWN_DAYS, hist.dismissCount)
            if ((signals.nowMs - hist.lastShownAtMs) < cooldownMs) return false
        }
        return true
    }
}
