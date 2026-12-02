package com.example

import com.example.data.DecodedIngredient
import com.example.data.FamilyProfile
import com.example.data.ProductCategory
import com.example.data.RiskTier
import com.example.data.RoutineTime
import com.example.data.ShelfProduct
import com.example.engine.DeterministicRuleEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeterministicRuleEngineTest {

    @Test
    fun scanTextDeterministically_detectsAllDistinctAliasesForSameRule() {
        val dairyProfile = FamilyProfile(
            id = "p1",
            name = "Leo",
            allergens = listOf("DAIRY")
        )
        val raw = "Ingredients: Sugar, whey powder, sodium caseinate, cocoa butter."

        val matches = DeterministicRuleEngine.scanTextDeterministically(raw, listOf(dairyProfile))
        val matchedTerms = matches.map { it.matchedTerm.lowercase() }.toSet()

        assertTrue("Expected whey powder to be matched", "whey powder" in matchedTerms)
        assertTrue("Expected sodium caseinate to be matched", "sodium caseinate" in matchedTerms)
        assertEquals(2, matches.size)
        assertTrue(matches.all { it.riskTier == RiskTier.TRIGGER && "Leo" in it.matchedProfiles })
    }

    @Test
    fun scanTextDeterministically_detectsMultipleHalalViolationsOnSameLabel() {
        val halalProfile = FamilyProfile(
            id = "p2",
            name = "Amina",
            dietaryRules = listOf("HALAL")
        )
        val raw = "Ingredients: Sugar, carmine (E120), shellac (E904), E471."

        val matches = DeterministicRuleEngine.scanTextDeterministically(raw, listOf(halalProfile))
        val triggerTerms = matches.filter { it.riskTier == RiskTier.TRIGGER }.map { it.matchedTerm.lowercase() }
        val cautionTerms = matches.filter { it.riskTier == RiskTier.CAUTION }.map { it.matchedTerm.lowercase() }

        assertTrue(triggerTerms.contains("carmine"))
        assertTrue(triggerTerms.contains("shellac"))
        assertTrue(cautionTerms.contains("e471"))
    }

    @Test
    fun crossContamination_isolatedFromDirectIngredients_andMatchedToAffectedProfiles() {
        val peanutProfile = FamilyProfile(
            id = "p3",
            name = "Maya",
            allergens = listOf("PEANUT")
        )
        val buckwheatProfile = FamilyProfile(
            id = "p4",
            name = "Kenji",
            allergens = listOf("BUCKWHEAT")
        )
        val dairyProfile = FamilyProfile(
            id = "p5",
            name = "Sam",
            allergens = listOf("DAIRY")
        )

        val japaneseLabel = """
            原材料名：米、食塩、植物油脂。
            ※本品製造工場では落花生・そばを含む製品を生産しています。
        """.trimIndent()

        // Direct ingredient scan should NOT flag peanut or buckwheat as direct triggers
        val directMatches = DeterministicRuleEngine.scanTextDeterministically(
            japaneseLabel,
            listOf(peanutProfile, buckwheatProfile, dairyProfile)
        )
        assertTrue("Cross-contamination line must not trigger direct ingredient hits", directMatches.isEmpty())

        // Cross-contamination extraction should isolate the facility clause
        val facilityLine = DeterministicRuleEngine.extractCrossContaminationLine(japaneseLabel)
        assertTrue(facilityLine.contains("落花生"))
        assertTrue(facilityLine.contains("そば"))

        // Profile hit detection on the facility clause should catch Maya & Kenji, not Sam
        val facilityHits = DeterministicRuleEngine.findCrossContaminationProfileHits(
            facilityLine,
            listOf(peanutProfile, buckwheatProfile, dairyProfile)
        )
        assertTrue("Maya" in facilityHits)
        assertTrue("Kenji" in facilityHits)
        assertFalse("Sam" in facilityHits)
    }

    @Test
    fun japan2026Allergens_detectsCashewAndPistachio() {
        val profile = FamilyProfile(
            id = "p6",
            name = "Hana",
            allergens = listOf("CASHEW", "PISTACHIO")
        )
        val raw = "原材料名：砂糖、カシューナッツ、ピスタチオ、ココアバター"

        val matches = DeterministicRuleEngine.scanTextDeterministically(raw, listOf(profile))
        val canonicals = matches.map { it.canonicalEn }.toSet()

        assertTrue("Cashew Nut" in canonicals)
        assertTrue("Pistachio" in canonicals)
    }

    @Test
    fun halalAndVegan_flagsKoreanGlycerinAsCaution() {
        val profile = FamilyProfile(
            id = "p7",
            name = "Zara",
            dietaryRules = listOf("HALAL", "VEGAN")
        )
        val raw = "전성분: 정제수, 글리세린, 부틸렌글라이콜"

        val matches = DeterministicRuleEngine.scanTextDeterministically(raw, listOf(profile))
        assertTrue(matches.isNotEmpty())
        assertTrue(matches.all { it.riskTier == RiskTier.CAUTION })
    }

    @Test
    fun mergeWithAiIngredients_promotesMissedTriggerAndAvoidsDuplicateSafetyEntries() {
        val profile = FamilyProfile(
            id = "p8",
            name = "Liam",
            allergens = listOf("DAIRY")
        )
        val aiList = listOf(
            DecodedIngredient(
                raw = "Sodium Caseinate",
                canonicalEn = "Sodium Caseinate",
                riskTier = RiskTier.CLEAR.name,
                matchedProfiles = emptyList(),
                reason = "Emulsifier"
            )
        )

        val merged = DeterministicRuleEngine.mergeWithAiIngredients(
            aiIngredients = aiList,
            rawText = "Ingredients: Water, Sodium Caseinate, Whey Powder.",
            activeProfiles = listOf(profile)
        )

        val caseinate = merged.firstOrNull { it.raw.equals("Sodium Caseinate", ignoreCase = true) }
        assertTrue(caseinate != null)
        assertEquals(RiskTier.TRIGGER, caseinate!!.tierEnum())
        assertEquals("SAFETY_RULES+AI", caseinate.sourceEngine)
        assertTrue("Liam" in caseinate.matchedProfiles)

        val whey = merged.firstOrNull { it.raw.equals("whey powder", ignoreCase = true) }
        assertTrue("Deterministic rule should inject missed whey powder", whey != null)
        assertEquals("SAFETY_RULES", whey!!.sourceEngine)
    }

    @Test
    fun evaluateShelfConflicts_flagsRetinoidPlusBhaAndBenzoylPeroxideAndPeptidePlusAha() {
        val shelf = listOf(
            ShelfProduct(
                id = "s1",
                productName = "Paula's Choice 2% BHA",
                activeKeys = listOf("BHA"),
                routineTime = RoutineTime.PM.name
            ),
            ShelfProduct(
                id = "s2",
                productName = "PanOxyl 4% Wash",
                activeKeys = listOf("BENZOYL_PEROXIDE"),
                routineTime = RoutineTime.PM.name
            ),
            ShelfProduct(
                id = "s3",
                productName = "Copper Peptide Serum",
                activeKeys = listOf("PEPTIDES"),
                routineTime = RoutineTime.BOTH.name
            )
        )

        val retinoidConflicts = DeterministicRuleEngine.evaluateShelfConflicts(
            category = ProductCategory.SKINCARE,
            detectedActives = setOf("RETINOID"),
            shelfProducts = shelf
        )
        assertTrue(retinoidConflicts.any { it.contains("Barrier Clash") && it.contains("Paula's Choice") })
        assertTrue(retinoidConflicts.any { it.contains("Deactivation Clash") && it.contains("PanOxyl") })

        val ahaConflicts = DeterministicRuleEngine.evaluateShelfConflicts(
            category = ProductCategory.SKINCARE,
            detectedActives = setOf("AHA"),
            shelfProducts = shelf
        )
        assertTrue(ahaConflicts.any { it.contains("Stability Notice") && it.contains("Copper Peptide") })

        // Food products should never emit skincare shelf conflicts
        val foodConflicts = DeterministicRuleEngine.evaluateShelfConflicts(
            category = ProductCategory.FOOD,
            detectedActives = setOf("RETINOID"),
            shelfProducts = shelf
        )
        assertTrue(foodConflicts.isEmpty())
    }

    @Test
    fun plantButtersPlantMilksAndFattyAlcohols_doNotTriggerFalsePositives() {
        val profile = FamilyProfile(
            id = "p9",
            name = "Nadia",
            allergens = listOf("DAIRY"),
            dietaryRules = listOf("VEGAN", "HALAL"),
            skincareRules = listOf("ALCOHOL_FREE")
        )
        val raw = "Ingredients: Oat milk, coconut milk, cocoa butter, shea butter, cetearyl alcohol, cetyl alcohol."
        val matches = DeterministicRuleEngine.scanTextDeterministically(raw, listOf(profile))
        assertTrue("Plant milks/butters and fatty alcohols must not false-trigger: $matches", matches.isEmpty())

        // Real dairy butter and dairy milk MUST still trigger
        val realDairy = "Ingredients: Sugar, butter, whole milk, vanilla."
        val dairyMatches = DeterministicRuleEngine.scanTextDeterministically(realDairy, listOf(profile))
        val terms = dairyMatches.map { it.matchedTerm.lowercase() }.toSet()
        assertTrue("Expected real butter to trigger", "butter" in terms)
        assertTrue("Expected real milk to trigger", "milk" in terms)
    }

    @Test
    fun evaluateShelfInternalConflicts_detectsVitaminCAndDuplicateActives() {
        val shelf = listOf(
            ShelfProduct(id = "a", productName = "L-AA Vitamin C 15%", activeKeys = listOf("VITAMIN_C"), routineTime = RoutineTime.AM.name),
            ShelfProduct(id = "b", productName = "Glycolic 7% Toner", activeKeys = listOf("AHA"), routineTime = RoutineTime.BOTH.name),
            ShelfProduct(id = "c", productName = "Copper Peptide Drops", activeKeys = listOf("PEPTIDES"), routineTime = RoutineTime.AM.name)
        )
        val conflicts = DeterministicRuleEngine.evaluateShelfInternalConflicts(shelf)
        assertTrue(conflicts.any { it.contains("Vitamin C & AHA/BHA") })
        assertTrue(conflicts.any { it.contains("peptide stability", ignoreCase = true) })
    }
}
