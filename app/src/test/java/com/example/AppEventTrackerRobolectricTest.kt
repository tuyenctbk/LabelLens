package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.analytics.AppEventName
import com.example.analytics.AppEventTracker
import com.example.analytics.EngagementPromptEngine
import com.example.analytics.EngagementPromptType
import com.example.analytics.PromptTriggerMoment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppEventTrackerRobolectricTest {

    @Test
    fun onboardingCompletionPersistsAndLogsEvent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var now = 1_000_000L
        val tracker = AppEventTracker(context) { now }

        assertFalse(tracker.hasCompletedOnboarding())
        tracker.markOnboardingCompleted(skipped = false)
        assertTrue(tracker.hasCompletedOnboarding())

        val summary = tracker.telemetrySummary.value
        assertTrue(summary.recentEvents.any { it.name == AppEventName.ONBOARDING_COMPLETED.wireName })
    }

    @Test
    fun distinctSessionsDeduplicateWithin20MinutesAndTriggerRateOnlyWhenMature() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dayMs = EngagementPromptEngine.DAY_MS
        var now = 10L * dayMs
        val tracker = AppEventTracker(context) { now }

        // Session 1 at Day 0
        tracker.recordSessionStart()
        assertEquals(1, tracker.telemetrySummary.value.sessionCount)

        // Calling recordSessionStart 5 minutes later does NOT inflate sessionCount
        now += 5L * 60L * 1000L
        tracker.recordSessionStart()
        assertEquals(1, tracker.telemetrySummary.value.sessionCount)

        // Advance to Day 2 -> Session 2
        now += 2L * dayMs
        tracker.recordSessionStart()
        assertEquals(2, tracker.telemetrySummary.value.sessionCount)

        // Advance to Day 4 -> Session 3
        now += 2L * dayMs
        tracker.recordSessionStart()
        assertEquals(3, tracker.telemetrySummary.value.sessionCount)

        // At startup (0s dwell), auto-popup must NEVER show
        assertNull(tracker.maybeTriggerPrompt(PromptTriggerMoment.APP_STARTUP, isBlockingUiActive = false))

        // Log 4 helpful scans and wait 40 seconds dwell
        repeat(4) { tracker.logEvent(AppEventName.SCAN_SUCCESS) }
        now += 40_000L

        // Now after closing a helpful scan, Rate prompt is selected
        val chosen = tracker.maybeTriggerPrompt(PromptTriggerMoment.POST_HELPFUL_SCAN, isBlockingUiActive = false)
        assertEquals(EngagementPromptType.RATE, chosen)
        assertNotNull(tracker.activePrompt.value)

        // Second prompt attempt in the same session is strictly suppressed
        tracker.onPromptDismissed(EngagementPromptType.RATE)
        assertNull(tracker.activePrompt.value)
        assertNull(tracker.maybeTriggerPrompt(PromptTriggerMoment.POST_COMPARE_COMPLETED, isBlockingUiActive = false))
    }

    @Test
    fun errorInSessionSuppressesAutoPrompts() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dayMs = EngagementPromptEngine.DAY_MS
        var now = 50L * dayMs
        val tracker = AppEventTracker(context) { now }

        // Reach mature state over 4 days
        tracker.recordSessionStart()
        now += 2L * dayMs
        tracker.recordSessionStart()
        now += 2L * dayMs
        tracker.recordSessionStart()
        repeat(5) { tracker.logEvent(AppEventName.SCAN_SUCCESS) }
        now += 45_000L

        // A scan error occurs in this session -> must suppress popups for rest of session
        tracker.logEvent(AppEventName.SCAN_FAILED)
        assertNull(tracker.maybeTriggerPrompt(PromptTriggerMoment.POST_HELPFUL_SCAN, isBlockingUiActive = false))
    }
}
