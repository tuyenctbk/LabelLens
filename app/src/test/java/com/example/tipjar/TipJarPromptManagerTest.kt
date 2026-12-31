package com.example.tipjar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TipJarPromptManagerTest {

    private val day = TipJarPromptPolicy.MS_PER_DAY
    private val installMs = 1_000L * day

    private fun eligibleState() = TipJarPromptState(
        firstInstallMs = installMs,
        winEventsCompleted = 10,
        autoPromptsShown = 0,
        lastAutoPromptMs = 0L,
        dontAskAgain = false,
        hasUserTipped = false
    )

    @Test
    fun shouldShowAutoPrompt_returnsTrueWhenAllGatesMet() {
        assertTrue(TipJarPromptPolicy.shouldShowAutoPrompt(eligibleState(), installMs + 14L * day))
    }

    @Test
    fun shouldShowAutoPrompt_blocksBeforeMinDaysOrWins() {
        assertFalse(TipJarPromptPolicy.shouldShowAutoPrompt(eligibleState(), installMs + 13L * day))
        assertFalse(
            TipJarPromptPolicy.shouldShowAutoPrompt(
                eligibleState().copy(winEventsCompleted = 9),
                installMs + 20L * day
            )
        )
    }

    @Test
    fun shouldShowAutoPrompt_enforcesCooldownAndMaxLifetimePrompts() {
        val firstPromptMs = installMs + 15L * day
        val afterOne = eligibleState().copy(autoPromptsShown = 1, lastAutoPromptMs = firstPromptMs)
        assertFalse(TipJarPromptPolicy.shouldShowAutoPrompt(afterOne, firstPromptMs + 59L * day))
        assertTrue(TipJarPromptPolicy.shouldShowAutoPrompt(afterOne, firstPromptMs + 60L * day))

        val afterTwo = afterOne.copy(autoPromptsShown = 2, lastAutoPromptMs = firstPromptMs)
        assertFalse(TipJarPromptPolicy.shouldShowAutoPrompt(afterTwo, firstPromptMs + 365L * day))
    }

    @Test
    fun shouldShowAutoPrompt_permanentlySilencedOnDontAskOrTip() {
        val now = installMs + 100L * day
        assertFalse(TipJarPromptPolicy.shouldShowAutoPrompt(eligibleState().copy(dontAskAgain = true), now))
        assertFalse(TipJarPromptPolicy.shouldShowAutoPrompt(eligibleState().copy(hasUserTipped = true), now))
    }
}
