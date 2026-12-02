package com.example

import com.example.ai.AiFeature
import com.example.ai.AiModelConfig
import com.example.ai.AiRequestFingerprintCache
import com.example.ai.LocalLabelReflexEngine
import com.example.ai.UsageQuotaManager
import com.example.ai.UsageQuotaSnapshot
import com.example.data.DecodedIngredient
import com.example.data.FamilyProfile
import com.example.data.RiskTier
import com.example.data.ScanRecord
import com.example.data.ShelfProduct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuotaAndFallbackTest {

    @Test
    fun midnightRollover_resetsCountersButPreservesEcoLiteAndByok() {
        val yesterday = UsageQuotaSnapshot(
            dateIso = "2026-12-01",
            visionUsed = 8,
            chatUsed = 12,
            searchUsed = 5,
            bonusGraceCredits = 3,
            graceClaimed = true,
            ecoLiteMode = true,
            fallbackCascadeCount = 4,
            hasByokKey = true
        )
        val rolled = UsageQuotaManager.rolloverIfNeeded(yesterday, "2026-12-02")

        assertEquals("2026-12-02", rolled.dateIso)
        assertEquals(0, rolled.visionUsed)
        assertEquals(0, rolled.chatUsed)
        assertEquals(0, rolled.searchUsed)
        assertEquals(0, rolled.bonusGraceCredits)
        assertFalse(rolled.graceClaimed)
        assertEquals(0, rolled.fallbackCascadeCount)
        assertTrue("ecoLiteMode must persist across midnight", rolled.ecoLiteMode)
        assertTrue("hasByokKey must persist across midnight", rolled.hasByokKey)
    }

    @Test
    fun softNudgeAndExhaustionThresholds_workAndRespectByok() {
        // Vision base limit is 8 -> 80% is 6.4 -> 7 used triggers soft nudge
        val atSeven = UsageQuotaSnapshot(dateIso = "2026-12-02", visionUsed = 7)
        assertTrue(atSeven.isSoftNudgeActive(AiFeature.VISION))
        assertFalse(atSeven.isExhausted(AiFeature.VISION))
        assertTrue(atSeven.shouldAutoUseEcoLite(AiFeature.VISION))
        assertEquals(AiFeature.VISION, atSeven.anySoftNudgeFeature)

        val atEight = UsageQuotaSnapshot(dateIso = "2026-12-02", visionUsed = 8)
        assertTrue(atEight.isExhausted(AiFeature.VISION))
        assertFalse(atEight.isSoftNudgeActive(AiFeature.VISION))

        // Claiming +3 grace lifts effective limit to 11
        val withGrace = atEight.copy(bonusGraceCredits = 3, graceClaimed = true)
        assertFalse(withGrace.isExhausted(AiFeature.VISION))
        assertEquals(3, withGrace.remainingFor(AiFeature.VISION))

        // BYOK bypasses both soft nudge and exhaustion
        val withByok = atEight.copy(hasByokKey = true)
        assertFalse(withByok.isExhausted(AiFeature.VISION))
        assertFalse(withByok.isSoftNudgeActive(AiFeature.VISION))
    }

    @Test
    fun applyDelta_supportsAtomicRefundWithoutGoingNegative() {
        val initial = UsageQuotaSnapshot(dateIso = "2026-12-02", visionUsed = 0)
        val afterConsume = UsageQuotaManager.applyDelta(initial, AiFeature.VISION, +1)
        assertEquals(1, afterConsume.visionUsed)
        val afterRefund = UsageQuotaManager.applyDelta(afterConsume, AiFeature.VISION, -1)
        assertEquals(0, afterRefund.visionUsed)
        val clamped = UsageQuotaManager.applyDelta(afterRefund, AiFeature.VISION, -5)
        assertEquals(0, clamped.visionUsed)
    }

    @Test
    fun fingerprintCache_deduplicatesWithinTtlAndExpiresAfterTtl() {
        var now = 1_000L
        val cache = AiRequestFingerprintCache<String>(ttlMs = 45_000L, clock = { now })
        val key = AiRequestFingerprintCache.sha256("sample-label-fingerprint")
        cache.put(key, "decoded-result")

        assertEquals("decoded-result", cache.get(key))
        now += 44_999L
        assertEquals("decoded-result", cache.get(key))
        now += 2L
        assertNull(cache.get(key))
    }

    @Test
    fun rateLimitDetector_catches429AndResourceExhaustedInNestedCauses() {
        val nested = RuntimeException("outer", IllegalStateException("HTTP 429 RESOURCE_EXHAUSTED"))
        assertTrue(AiModelConfig.isRateLimitOrQuotaError(nested))
        assertFalse(AiModelConfig.isRateLimitOrQuotaError(IllegalArgumentException("bad input")))
    }

    @Test
    fun localLabelReflexEngine_answersShelfFacilityClerkAndProfileQuestionsLocally() {
        val leo = FamilyProfile(
            id = "p1",
            name = "Leo",
            allergens = listOf("DAIRY"),
            active = true
        )
        val triggerIng = DecodedIngredient(
            raw = "Sodium Caseinate",
            canonicalEn = "Milk Protein",
            riskTier = RiskTier.TRIGGER.name,
            matchedProfiles = listOf("Leo"),
            reason = "Hidden dairy derivative"
        )
        val scan = ScanRecord(
            productName = "Test Serum Snack",
            overallTier = RiskTier.TRIGGER.name,
            crossContaminationWarning = "May contain peanuts and tree nuts.",
            conflictWarnings = listOf("Retinoid clashes with AHA toner."),
            ingredients = listOf(triggerIng.toFirestoreMap())
        )
        val shelf = listOf(ShelfProduct(productName = "Glycolic Toner", activeKeys = listOf("AHA")))

        val shelfAns = LocalLabelReflexEngine.answerLocally("Can I layer this with my shelf?", scan, listOf(leo), shelf)
        assertTrue(shelfAns.contains("Retinoid clashes"))

        val facilityAns = LocalLabelReflexEngine.answerLocally("Any may contain facility risk?", scan, listOf(leo), shelf)
        assertTrue(facilityAns.contains("May contain peanuts"))

        val clerkAns = LocalLabelReflexEngine.answerLocally("Give me a clerk phrase in Japanese", scan, listOf(leo), shelf)
        assertTrue(clerkAns.contains("すみません"))

        val profileAns = LocalLabelReflexEngine.answerLocally("Is this safe for Leo?", scan, listOf(leo), shelf)
        assertTrue(profileAns.contains("AVOID"))
        assertTrue(profileAns.contains("Milk Protein"))
        assertNotNull(UsageQuotaManager.formatTimeUntilMidnight())
    }
}
