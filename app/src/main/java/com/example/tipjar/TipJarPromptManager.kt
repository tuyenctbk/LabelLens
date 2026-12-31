package com.example.tipjar

import android.content.Context

data class TipJarPromptState(
    val firstInstallMs: Long = 0L,
    val winEventsCompleted: Int = 0,
    val autoPromptsShown: Int = 0,
    val lastAutoPromptMs: Long = 0L,
    val dontAskAgain: Boolean = false,
    val hasUserTipped: Boolean = false
)

/**
 * Anti-annoyance gatekeeper for optional Tip Jar auto-prompts.
 * Primary entry point should always remain quietly in Settings / About.
 */
object TipJarPromptPolicy {
    const val MIN_DAYS_INSTALLED = 14L
    const val MIN_WIN_EVENTS = 10
    const val COOLDOWN_DAYS = 60L
    const val MAX_AUTO_PROMPTS = 2
    const val MS_PER_DAY = 86_400_000L

    fun shouldShowAutoPrompt(state: TipJarPromptState, nowMs: Long): Boolean {
        if (state.dontAskAgain || state.hasUserTipped) return false
        if (state.autoPromptsShown >= MAX_AUTO_PROMPTS) return false
        if (state.firstInstallMs <= 0L) return false
        if ((nowMs - state.firstInstallMs) < MIN_DAYS_INSTALLED * MS_PER_DAY) return false
        if (state.winEventsCompleted < MIN_WIN_EVENTS) return false
        if (state.lastAutoPromptMs > 0L &&
            (nowMs - state.lastAutoPromptMs) < COOLDOWN_DAYS * MS_PER_DAY
        ) {
            return false
        }
        return true
    }
}

class TipJarPromptManager(context: Context) {

    companion object {
        private const val PREFS_NAME = "tip_jar_prompt_prefs"
        private const val KEY_FIRST_INSTALL_MS = "first_install_ms"
        private const val KEY_WIN_EVENTS = "win_events"
        private const val KEY_AUTO_PROMPTS_SHOWN = "auto_prompts_shown"
        private const val KEY_LAST_AUTO_PROMPT_MS = "last_auto_prompt_ms"
        private const val KEY_DONT_ASK_AGAIN = "dont_ask_again"
        private const val KEY_HAS_USER_TIPPED = "has_user_tipped"
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun readState(): TipJarPromptState = TipJarPromptState(
        firstInstallMs = prefs.getLong(KEY_FIRST_INSTALL_MS, 0L),
        winEventsCompleted = prefs.getInt(KEY_WIN_EVENTS, 0),
        autoPromptsShown = prefs.getInt(KEY_AUTO_PROMPTS_SHOWN, 0),
        lastAutoPromptMs = prefs.getLong(KEY_LAST_AUTO_PROMPT_MS, 0L),
        dontAskAgain = prefs.getBoolean(KEY_DONT_ASK_AGAIN, false),
        hasUserTipped = prefs.getBoolean(KEY_HAS_USER_TIPPED, false)
    )

    fun recordInstallIfNeeded(nowMs: Long = System.currentTimeMillis()) {
        if (prefs.getLong(KEY_FIRST_INSTALL_MS, 0L) <= 0L) {
            prefs.edit().putLong(KEY_FIRST_INSTALL_MS, nowMs).apply()
        }
    }

    fun recordWinEvent(nowMs: Long = System.currentTimeMillis()): Boolean {
        recordInstallIfNeeded(nowMs)
        val count = prefs.getInt(KEY_WIN_EVENTS, 0) + 1
        prefs.edit().putInt(KEY_WIN_EVENTS, count).apply()
        return TipJarPromptPolicy.shouldShowAutoPrompt(readState(), nowMs)
    }

    fun recordPromptShown(nowMs: Long = System.currentTimeMillis()) {
        val shown = prefs.getInt(KEY_AUTO_PROMPTS_SHOWN, 0) + 1
        prefs.edit()
            .putInt(KEY_AUTO_PROMPTS_SHOWN, shown)
            .putLong(KEY_LAST_AUTO_PROMPT_MS, nowMs)
            .apply()
    }

    fun markDontAskAgain() {
        prefs.edit().putBoolean(KEY_DONT_ASK_AGAIN, true).apply()
    }

    fun markUserTipped() {
        prefs.edit().putBoolean(KEY_HAS_USER_TIPPED, true).apply()
    }
}
