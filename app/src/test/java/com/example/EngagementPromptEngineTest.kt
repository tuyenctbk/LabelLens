package com.example

import com.example.analytics.EngagementPromptEngine
import com.example.analytics.EngagementPromptType
import com.example.analytics.EngagementSignals
import com.example.analytics.PromptHistory
import com.example.analytics.PromptTriggerMoment
import com.example.analytics.UpdateAvailability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EngagementPromptEngineTest {

    private val dayMs = EngagementPromptEngine.DAY_MS
    private val baseNow = 100L * dayMs

    private fun matureSignals(
        nowMs: Long = baseNow,
        daysInstalled: Long = 10L,
        dwellMs: Long = 60_000L,
        sessionCount: Int = 5,
        successfulScanCount: Int = 6,
        positiveActionCount: Int = 6,
        verdictCardsShared: Int = 0,
        recentErrorCountInSession: Int = 0,
        promptShownThisSession: Boolean = false,
        globalLastPromptAtMs: Long = 0L,
        isBlockingUiActive: Boolean = false,
        currentVersionCode: Int = 1,
        availableUpdate: UpdateAvailability? = null,
        updateHistory: PromptHistory = PromptHistory(),
        rateHistory: PromptHistory = PromptHistory(),
        shareHistory: PromptHistory = PromptHistory()
    ): EngagementSignals = EngagementSignals(
        nowMs = nowMs,
        firstInstallAtMs = nowMs - (daysInstalled * dayMs),
        sessionStartAtMs = nowMs - dwellMs,
        sessionCount = sessionCount,
        successfulScanCount = successfulScanCount,
        positiveActionCount = positiveActionCount,
        verdictCardsShared = verdictCardsShared,
        recentErrorCountInSession = recentErrorCountInSession,
        promptShownThisSession = promptShownThisSession,
        globalLastPromptAtMs = globalLastPromptAtMs,
        isBlockingUiActive = isBlockingUiActive,
        currentVersionCode = currentVersionCode,
        availableUpdate = availableUpdate,
        updateHistory = updateHistory,
        rateHistory = rateHistory,
        shareHistory = shareHistory
    )

    @Test
    fun neverShowsRateShareOrStandardUpdateAtAppStartup() {
        val signals = matureSignals(
            availableUpdate = UpdateAvailability(
                latestVersionCode = 2,
                latestVersionName = "1.1.0",
                isUrgentSecurityUpdate = false
            )
        )
        val decision = EngagementPromptEngine.evaluate(PromptTriggerMoment.APP_STARTUP, signals)
        assertNull(decision.prompt)
        assertEquals("suppressed_never_at_startup", decision.reason)
    }

    @Test
    fun allowsUrgentSecurityUpdateAtAppStartupWith24hCooldown() {
        val urgent = UpdateAvailability(
            latestVersionCode = 2,
            latestVersionName = "1.0.1",
            isUrgentSecurityUpdate = true
        )
        val fresh = matureSignals(availableUpdate = urgent)
        assertEquals(
            EngagementPromptType.UPDATE,
            EngagementPromptEngine.evaluate(PromptTriggerMoment.APP_STARTUP, fresh).prompt
        )

        val shown12HoursAgo = matureSignals(
            availableUpdate = urgent,
            updateHistory = PromptHistory(
                shownCount = 1,
                lastShownAtMs = baseNow - (12L * 60L * 60L * 1000L),
                lastPromptedVersionCode = 2
            )
        )
        assertNull(EngagementPromptEngine.evaluate(PromptTriggerMoment.APP_STARTUP, shown12HoursAgo).prompt)
    }

    @Test
    fun suppressesWhenBlockingUiActiveOrRecentErrorOrSessionTooFresh() {
        assertNull(
            EngagementPromptEngine.evaluate(
                PromptTriggerMoment.POST_HELPFUL_SCAN,
                matureSignals(isBlockingUiActive = true)
            ).prompt
        )
        assertNull(
            EngagementPromptEngine.evaluate(
                PromptTriggerMoment.POST_HELPFUL_SCAN,
                matureSignals(recentErrorCountInSession = 1)
            ).prompt
        )
        assertNull(
            EngagementPromptEngine.evaluate(
                PromptTriggerMoment.POST_HELPFUL_SCAN,
                matureSignals(dwellMs = 10_000L)
            ).prompt
        )
    }

    @Test
    fun enforcesMaxOnePromptPerSessionAnd7DayGlobalCooldown() {
        val sameSession = matureSignals(promptShownThisSession = true)
        assertNull(
            EngagementPromptEngine.evaluate(PromptTriggerMoment.POST_HELPFUL_SCAN, sameSession).prompt
        )

        val within7Days = matureSignals(globalLastPromptAtMs = baseNow - (5L * dayMs))
        assertNull(
            EngagementPromptEngine.evaluate(PromptTriggerMoment.POST_HELPFUL_SCAN, within7Days).prompt
        )

        val past7Days = matureSignals(globalLastPromptAtMs = baseNow - (8L * dayMs))
        assertEquals(
            EngagementPromptType.RATE,
            EngagementPromptEngine.evaluate(PromptTriggerMoment.POST_HELPFUL_SCAN, past7Days).prompt
        )
    }

    @Test
    fun enforcesRateMaturityGatesAndExponentialBackoffAndLifetimeCap() {
        // Brand-new user (<3 days, <3 sessions, <4 scans) gets neither Rate nor Share
        val brandNew = matureSignals(daysInstalled = 1L, sessionCount = 1, successfulScanCount = 2, positiveActionCount = 2)
        assertNull(EngagementPromptEngine.evaluate(PromptTriggerMoment.POST_HELPFUL_SCAN, brandNew).prompt)

        // After 1 dismiss: 14 * 2^1 = 28 days backoff
        val dismissedOnceAt20Days = matureSignals(
            rateHistory = PromptHistory(
                shownCount = 1,
                dismissCount = 1,
                lastShownAtMs = baseNow - (20L * dayMs)
            ),
            shareHistory = PromptHistory(optedOutForever = true)
        )
        assertNull(EngagementPromptEngine.evaluate(PromptTriggerMoment.POST_HELPFUL_SCAN, dismissedOnceAt20Days).prompt)

        val dismissedOnceAt29Days = matureSignals(
            rateHistory = PromptHistory(
                shownCount = 1,
                dismissCount = 1,
                lastShownAtMs = baseNow - (29L * dayMs)
            ),
            shareHistory = PromptHistory(optedOutForever = true)
        )
        assertEquals(
            EngagementPromptType.RATE,
            EngagementPromptEngine.evaluate(PromptTriggerMoment.POST_HELPFUL_SCAN, dismissedOnceAt29Days).prompt
        )

        // Lifetime cap (3 shows) or completed or opted out permanently stops Rate
        val capped = matureSignals(
            rateHistory = PromptHistory(shownCount = 3, lastShownAtMs = baseNow - (90L * dayMs)),
            shareHistory = PromptHistory(optedOutForever = true)
        )
        assertNull(EngagementPromptEngine.evaluate(PromptTriggerMoment.POST_HELPFUL_SCAN, capped).prompt)

        val completed = matureSignals(
            rateHistory = PromptHistory(shownCount = 1, completed = true),
            shareHistory = PromptHistory(optedOutForever = true)
        )
        assertNull(EngagementPromptEngine.evaluate(PromptTriggerMoment.POST_HELPFUL_SCAN, completed).prompt)
    }

    @Test
    fun selectsShareAfterRateCompletedAndRespects21DayBackoffAnd2ShowCap() {
        val eligibleForShare = matureSignals(
            daysInstalled = 2L,
            sessionCount = 2,
            successfulScanCount = 3,
            rateHistory = PromptHistory(completed = true)
        )
        assertEquals(
            EngagementPromptType.SHARE,
            EngagementPromptEngine.evaluate(PromptTriggerMoment.POST_HELPFUL_SCAN, eligibleForShare).prompt
        )

        // After 1 dismissal -> 21 * 2^1 = 42 days cooldown
        val blockedShare = matureSignals(
            rateHistory = PromptHistory(completed = true),
            shareHistory = PromptHistory(shownCount = 1, dismissCount = 1, lastShownAtMs = baseNow - (30L * dayMs))
        )
        assertNull(EngagementPromptEngine.evaluate(PromptTriggerMoment.POST_HELPFUL_SCAN, blockedShare).prompt)

        val cappedShare = matureSignals(
            rateHistory = PromptHistory(completed = true),
            shareHistory = PromptHistory(shownCount = 2, lastShownAtMs = baseNow - (100L * dayMs))
        )
        assertNull(EngagementPromptEngine.evaluate(PromptTriggerMoment.POST_HELPFUL_SCAN, cappedShare).prompt)
    }

    @Test
    fun prioritizesStandardUpdateOverRateAndShareAtPostDelightMoment() {
        val withUpdate = matureSignals(
            currentVersionCode = 1,
            availableUpdate = UpdateAvailability(
                latestVersionCode = 2,
                latestVersionName = "1.2.0",
                isUrgentSecurityUpdate = false
            )
        )
        assertEquals(
            EngagementPromptType.UPDATE,
            EngagementPromptEngine.evaluate(PromptTriggerMoment.POST_HELPFUL_SCAN, withUpdate).prompt
        )
    }

    @Test
    fun prefersShareRightAfterUserSharesAVerdictCard() {
        val signals = matureSignals(verdictCardsShared = 1)
        assertEquals(
            EngagementPromptType.SHARE,
            EngagementPromptEngine.evaluate(PromptTriggerMoment.POST_VERDICT_CARD_SHARED, signals).prompt
        )
    }
}
