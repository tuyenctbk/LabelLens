package com.example.review

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InAppReviewAndSharePolicyTest {

    private val day = InAppReviewPolicy.MS_PER_DAY
    private val installMs = 1_000L * day

    private fun eligibleState() = InAppReviewState(
        launchCount = 4,
        firstInstallMs = installMs,
        positiveActionsCompleted = 3,
        hasRequestedReview = false,
        lastReviewRequestMs = 0L
    )

    @Test
    fun shouldRequestReview_returnsTrueWhenAllGatesMet() {
        val now = installMs + 3L * day
        assertTrue(InAppReviewPolicy.shouldRequestReview(eligibleState(), now))
    }

    @Test
    fun shouldRequestReview_blocksBelowLaunchDaysOrActionThresholds() {
        val now = installMs + 3L * day
        assertFalse(InAppReviewPolicy.shouldRequestReview(eligibleState().copy(launchCount = 3), now))
        assertFalse(InAppReviewPolicy.shouldRequestReview(eligibleState().copy(positiveActionsCompleted = 2), now))
        assertFalse(InAppReviewPolicy.shouldRequestReview(eligibleState(), installMs + 2L * day))
    }

    @Test
    fun shouldRequestReview_enforces60DayCooldown() {
        val requestedAt = installMs + 5L * day
        val state = eligibleState().copy(hasRequestedReview = true, lastReviewRequestMs = requestedAt)
        assertFalse(InAppReviewPolicy.shouldRequestReview(state, requestedAt + 59L * day))
        assertTrue(InAppReviewPolicy.shouldRequestReview(state, requestedAt + 60L * day))
    }

    @Test
    fun shouldRequestReview_blocksDuringOnboardingAfterAdOrAfterError() {
        val now = installMs + 5L * day
        assertFalse(InAppReviewPolicy.shouldRequestReview(eligibleState(), now, isOnboarding = true))
        assertFalse(InAppReviewPolicy.shouldRequestReview(eligibleState(), now, recentAdShown = true))
        assertFalse(InAppReviewPolicy.shouldRequestReview(eligibleState(), now, recentError = true))
    }
}
