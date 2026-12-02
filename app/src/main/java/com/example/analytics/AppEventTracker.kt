package com.example.analytics

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "LabelLensEvents"
private const val PREFS_NAME = "labellens_events_and_growth"
private const val MAX_EVENT_LOG_BUFFER = 100

enum class AppEventName(val wireName: String) {
    APP_SESSION_START("app_session_start"),
    ONBOARDING_COMPLETED("onboarding_completed"),
    ONBOARDING_SKIPPED("onboarding_skipped"),
    SCAN_STARTED("scan_started"),
    SCAN_SUCCESS("scan_success"),
    SCAN_FAILED("scan_failed"),
    BARCODE_LOOKUP_SUCCESS("barcode_lookup_success"),
    WEB_VERIFY_SUCCESS("web_verify_success"),
    LABEL_QA_ASKED("label_qa_asked"),
    FAVORITE_SAVED("favorite_saved"),
    COMPARE_COMPLETED("compare_completed"),
    VERDICT_CARD_SHARED("verdict_card_shared"),
    PROFILE_SAVED("profile_saved"),
    SHELF_PRODUCT_SAVED("shelf_product_saved"),
    PROMPT_EVALUATED("prompt_evaluated"),
    PROMPT_SHOWN("prompt_shown"),
    PROMPT_ACCEPTED("prompt_accepted"),
    PROMPT_DISMISSED("prompt_dismissed"),
    PROMPT_OPTED_OUT("prompt_opted_out"),
    FEEDBACK_SUBMITTED("feedback_submitted")
}

data class LoggedAppEvent(
    val name: String,
    val timestampMs: Long,
    val metadata: Map<String, String> = emptyMap()
)

data class AppTelemetrySummary(
    val sessionCount: Int = 1,
    val successfulScanCount: Int = 0,
    val positiveActionCount: Int = 0,
    val totalEventsLogged: Int = 0,
    val recentEvents: List<LoggedAppEvent> = emptyList()
)

data class ActiveEngagementPrompt(
    val type: EngagementPromptType,
    val updateInfo: UpdateAvailability? = null,
    val successfulScansCount: Int = 0
)

/**
 * Local-first App Event Logger, Behavioral Tracker, Onboarding Preference Store,
 * and Smart Engagement Popup Coordinator.
 */
class AppEventTracker(
    context: Context,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private var sessionStartAtMs: Long = clock()
    private var recentErrorCountInSession: Int = 0
    private var promptShownThisSession: Boolean = false
    private var availableUpdate: UpdateAvailability? = null

    private val _activePrompt = MutableStateFlow<ActiveEngagementPrompt?>(null)
    val activePrompt: StateFlow<ActiveEngagementPrompt?> = _activePrompt.asStateFlow()

    private val _telemetrySummary = MutableStateFlow(buildSummary())
    val telemetrySummary: StateFlow<AppTelemetrySummary> = _telemetrySummary.asStateFlow()

    init {
        ensureFirstInstallTimestamp()
    }

    private fun ensureFirstInstallTimestamp() {
        if (!prefs.contains("first_install_ms")) {
            prefs.edit().putLong("first_install_ms", clock()).apply()
        }
    }

    // ---- Onboarding Persistence ----

    fun hasCompletedOnboarding(): Boolean = prefs.getBoolean("onboarding_completed_v1", false)

    fun markOnboardingCompleted(skipped: Boolean) {
        prefs.edit().putBoolean("onboarding_completed_v1", true).apply()
        logEvent(
            if (skipped) AppEventName.ONBOARDING_SKIPPED else AppEventName.ONBOARDING_COMPLETED
        )
    }

    fun resetOnboarding() {
        prefs.edit().putBoolean("onboarding_completed_v1", false).apply()
    }

    // ---- Session & Event Tracking ----

    @Synchronized
    fun recordSessionStart() {
        val now = clock()
        val lastSessionMs = prefs.getLong("last_session_ms", 0L)
        sessionStartAtMs = now
        recentErrorCountInSession = 0
        promptShownThisSession = false

        // Count a distinct session only if at least 20 minutes passed since last session start
        val isNewDistinctSession = lastSessionMs <= 0L || (now - lastSessionMs) >= 20L * 60L * 1000L
        val currentSessions = prefs.getInt("session_count", 0)
        val nextSessions = if (isNewDistinctSession) currentSessions + 1 else currentSessions.coerceAtLeast(1)
        prefs.edit()
            .putInt("session_count", nextSessions)
            .putLong("last_session_ms", now)
            .apply()

        logEvent(AppEventName.APP_SESSION_START, mapOf("session_number" to "$nextSessions"))
    }

    fun setAvailableUpdate(update: UpdateAvailability?) {
        availableUpdate = update
    }

    @Synchronized
    fun logEvent(event: AppEventName, params: Map<String, String> = emptyMap()) {
        val now = clock()
        Log.i(TAG, "event=${event.wireName} params=$params")

        val editor = prefs.edit()
        when (event) {
            AppEventName.SCAN_SUCCESS, AppEventName.BARCODE_LOOKUP_SUCCESS -> {
                editor.putInt("successful_scan_count", prefs.getInt("successful_scan_count", 0) + 1)
                editor.putInt("positive_action_count", prefs.getInt("positive_action_count", 0) + 1)
            }
            AppEventName.SCAN_FAILED -> {
                recentErrorCountInSession++
            }
            AppEventName.FAVORITE_SAVED,
            AppEventName.COMPARE_COMPLETED,
            AppEventName.PROFILE_SAVED,
            AppEventName.SHELF_PRODUCT_SAVED,
            AppEventName.WEB_VERIFY_SUCCESS,
            AppEventName.LABEL_QA_ASKED -> {
                editor.putInt("positive_action_count", prefs.getInt("positive_action_count", 0) + 1)
            }
            AppEventName.VERDICT_CARD_SHARED -> {
                editor.putInt("verdict_cards_shared", prefs.getInt("verdict_cards_shared", 0) + 1)
                editor.putInt("positive_action_count", prefs.getInt("positive_action_count", 0) + 1)
            }
            else -> Unit
        }

        // Persist rolling JSON ring-buffer of last 100 events
        val arr = runCatching {
            JSONArray(prefs.getString("event_ring_buffer", "[]") ?: "[]")
        }.getOrElse { JSONArray() }

        val obj = JSONObject()
            .put("name", event.wireName)
            .put("ts", now)
        if (params.isNotEmpty()) {
            val meta = JSONObject()
            params.forEach { (k, v) -> meta.put(k, v.take(80)) }
            obj.put("meta", meta)
        }
        arr.put(obj)

        val trimmed = JSONArray()
        val start = (arr.length() - MAX_EVENT_LOG_BUFFER).coerceAtLeast(0)
        for (i in start until arr.length()) {
            trimmed.put(arr.get(i))
        }

        editor
            .putString("event_ring_buffer", trimmed.toString())
            .putInt("total_events_logged", prefs.getInt("total_events_logged", 0) + 1)
            .apply()

        _telemetrySummary.value = buildSummary()
    }

    /**
     * Evaluates whether THIS exact moment is appropriate for an auto-popup.
     * Strictly honors all anti-annoyance guardrails (never on startup, max 1/session,
     * 7d global cooldown, exponential backoff, positive-delight triggers only).
     */
    @Synchronized
    fun maybeTriggerPrompt(
        moment: PromptTriggerMoment,
        isBlockingUiActive: Boolean
    ): EngagementPromptType? {
        val signals = currentSignals(isBlockingUiActive = isBlockingUiActive)
        val decision = EngagementPromptEngine.evaluate(moment, signals)
        Log.d(TAG, "Prompt evaluation at $moment -> ${decision.prompt} (${decision.reason})")

        val winner = decision.prompt ?: return null
        promptShownThisSession = true
        recordPromptShown(winner, signals.nowMs)
        _activePrompt.value = ActiveEngagementPrompt(
            type = winner,
            updateInfo = if (winner == EngagementPromptType.UPDATE) availableUpdate else null,
            successfulScansCount = signals.successfulScanCount
        )
        logEvent(
            AppEventName.PROMPT_SHOWN,
            mapOf("type" to winner.key, "moment" to moment.name.lowercase())
        )
        return winner
    }

    /**
     * Manual trigger from Settings / Plan Sheet (bypasses auto cooldowns because user asked for it).
     */
    fun triggerManualPrompt(type: EngagementPromptType) {
        _activePrompt.value = ActiveEngagementPrompt(
            type = type,
            updateInfo = if (type == EngagementPromptType.UPDATE) availableUpdate else null,
            successfulScansCount = prefs.getInt("successful_scan_count", 0)
        )
    }

    @Synchronized
    fun onPromptAccepted(type: EngagementPromptType, detail: String = "") {
        val prefix = "prompt_${type.key}"
        val editor = prefs.edit()
        if (type == EngagementPromptType.RATE) {
            editor.putBoolean("${prefix}_completed", true)
        }
        editor.apply()
        _activePrompt.value = null
        logEvent(AppEventName.PROMPT_ACCEPTED, mapOf("type" to type.key, "detail" to detail))
    }

    @Synchronized
    fun onPromptDismissed(type: EngagementPromptType) {
        val prefix = "prompt_${type.key}"
        prefs.edit()
            .putInt("${prefix}_dismiss_count", prefs.getInt("${prefix}_dismiss_count", 0) + 1)
            .apply()
        _activePrompt.value = null
        logEvent(AppEventName.PROMPT_DISMISSED, mapOf("type" to type.key))
    }

    @Synchronized
    fun onPromptOptOutForever(type: EngagementPromptType) {
        val prefix = "prompt_${type.key}"
        prefs.edit()
            .putBoolean("${prefix}_opted_out", true)
            .apply()
        _activePrompt.value = null
        logEvent(AppEventName.PROMPT_OPTED_OUT, mapOf("type" to type.key))
    }

    private fun recordPromptShown(type: EngagementPromptType, nowMs: Long) {
        val prefix = "prompt_${type.key}"
        val editor = prefs.edit()
        if (type == EngagementPromptType.UPDATE) {
            val newVersion = availableUpdate?.latestVersionCode ?: BuildConfig.VERSION_CODE
            val prevVersion = prefs.getInt("${prefix}_last_version", 0)
            val nextShown = if (prevVersion != newVersion) 1 else prefs.getInt("${prefix}_shown_count", 0) + 1
            editor.putInt("${prefix}_shown_count", nextShown)
            if (prevVersion != newVersion) {
                editor.putInt("${prefix}_dismiss_count", 0)
            }
            editor.putInt("${prefix}_last_version", newVersion)
        } else {
            editor.putInt("${prefix}_shown_count", prefs.getInt("${prefix}_shown_count", 0) + 1)
        }
        editor
            .putLong("${prefix}_last_shown_ms", nowMs)
            .putLong("global_last_prompt_ms", nowMs)
            .apply()
    }

    private fun loadHistory(type: EngagementPromptType): PromptHistory {
        val prefix = "prompt_${type.key}"
        return PromptHistory(
            shownCount = prefs.getInt("${prefix}_shown_count", 0),
            dismissCount = prefs.getInt("${prefix}_dismiss_count", 0),
            lastShownAtMs = prefs.getLong("${prefix}_last_shown_ms", 0L),
            completed = prefs.getBoolean("${prefix}_completed", false),
            optedOutForever = prefs.getBoolean("${prefix}_opted_out", false),
            lastPromptedVersionCode = prefs.getInt("${prefix}_last_version", 0)
        )
    }

    private fun currentSignals(isBlockingUiActive: Boolean): EngagementSignals {
        val now = clock()
        return EngagementSignals(
            nowMs = now,
            firstInstallAtMs = prefs.getLong("first_install_ms", now),
            sessionStartAtMs = sessionStartAtMs,
            sessionCount = prefs.getInt("session_count", 1),
            successfulScanCount = prefs.getInt("successful_scan_count", 0),
            positiveActionCount = prefs.getInt("positive_action_count", 0),
            verdictCardsShared = prefs.getInt("verdict_cards_shared", 0),
            recentErrorCountInSession = recentErrorCountInSession,
            promptShownThisSession = promptShownThisSession,
            globalLastPromptAtMs = prefs.getLong("global_last_prompt_ms", 0L),
            isBlockingUiActive = isBlockingUiActive,
            currentVersionCode = BuildConfig.VERSION_CODE,
            availableUpdate = availableUpdate,
            updateHistory = loadHistory(EngagementPromptType.UPDATE),
            rateHistory = loadHistory(EngagementPromptType.RATE),
            shareHistory = loadHistory(EngagementPromptType.SHARE)
        )
    }

    private fun buildSummary(): AppTelemetrySummary {
        val recent = mutableListOf<LoggedAppEvent>()
        runCatching {
            val arr = JSONArray(prefs.getString("event_ring_buffer", "[]") ?: "[]")
            val from = (arr.length() - 8).coerceAtLeast(0)
            for (i in arr.length() - 1 downTo from) {
                val obj = arr.optJSONObject(i) ?: continue
                val metaObj = obj.optJSONObject("meta")
                val metaMap = mutableMapOf<String, String>()
                if (metaObj != null) {
                    val keys = metaObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        metaMap[k] = metaObj.optString(k, "")
                    }
                }
                recent.add(
                    LoggedAppEvent(
                        name = obj.optString("name", ""),
                        timestampMs = obj.optLong("ts", 0L),
                        metadata = metaMap
                    )
                )
            }
        }
        return AppTelemetrySummary(
            sessionCount = prefs.getInt("session_count", 1),
            successfulScanCount = prefs.getInt("successful_scan_count", 0),
            positiveActionCount = prefs.getInt("positive_action_count", 0),
            totalEventsLogged = prefs.getInt("total_events_logged", 0),
            recentEvents = recent
        )
    }
}
