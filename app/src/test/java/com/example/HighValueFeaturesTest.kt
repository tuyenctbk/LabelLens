package com.example

import com.example.data.DecodedIngredient
import com.example.data.FamilyProfile
import com.example.data.ProductCategory
import com.example.data.RiskTier
import com.example.data.RoutineTime
import com.example.data.ScanRecord
import com.example.data.ShelfProduct
import com.example.engine.OcrWordBox
import com.example.engine.OnDeviceLabelScanner
import com.example.network.OpenProductLookupService
import com.example.ui.LabelLensViewModel
import com.example.ui.components.VerdictCardShareHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HighValueFeaturesTest {

    @Test
    fun buildOfflineScanRecord_detectsTriggersShelfClashesAndFacilityLinesWithoutNetwork() {
        val skincareProfile = FamilyProfile(
            id = "p1",
            name = "Mia",
            skincareRules = listOf("FUNGAL_ACNE_SAFE", "FRAGRANCE_FREE")
        )
        val shelf = listOf(
            ShelfProduct(
                id = "s1",
                productName = "Retinol Night Cream",
                activeKeys = listOf("RETINOID"),
                routineTime = RoutineTime.PM.name
            )
        )
        val rawInci = "Ingredients: Aqua, Glycerin, Salicylic Acid, Polysorbate 20, Parfum, Niacinamide."

        val scan = OnDeviceLabelScanner.buildOfflineScanRecord(
            rawText = rawInci,
            detectedLanguage = "English (Offline)",
            activeProfiles = listOf(skincareProfile),
            shelfProducts = shelf,
            userId = "user1"
        )

        assertEquals(ProductCategory.SKINCARE, scan.categoryEnum())
        assertEquals(RiskTier.TRIGGER, scan.tierEnum())
        assertTrue(scan.flaggedCount >= 2L)
        assertTrue(scan.conflictWarnings.any { it.contains("Barrier Clash") })
    }

    @Test
    fun buildHighlightOverlays_mapsFlaggedIngredientsToBoundingBoxesAndIgnoresClear() {
        val boxes = listOf(
            OcrWordBox("Water,", 0.05f, 0.10f, 0.22f, 0.16f),
            OcrWordBox("Whey", 0.24f, 0.10f, 0.40f, 0.16f),
            OcrWordBox("Powder,", 0.41f, 0.10f, 0.60f, 0.16f),
            OcrWordBox("E471", 0.05f, 0.20f, 0.18f, 0.26f)
        )
        val ingredients = listOf(
            DecodedIngredient(raw = "Water", canonicalEn = "Water", riskTier = RiskTier.CLEAR.name),
            DecodedIngredient(
                raw = "Whey Powder",
                canonicalEn = "Milk / Dairy Derivative",
                riskTier = RiskTier.TRIGGER.name,
                matchedProfiles = listOf("Leo")
            ),
            DecodedIngredient(
                raw = "E471",
                canonicalEn = "Mono- and Diglycerides",
                riskTier = RiskTier.CAUTION.name,
                matchedProfiles = listOf("Amina")
            )
        )

        val overlays = OnDeviceLabelScanner.buildHighlightOverlays(boxes, ingredients)

        assertTrue(overlays.any { it.riskTier == RiskTier.TRIGGER && it.matchedText.contains("Whey", ignoreCase = true) })
        assertTrue(overlays.any { it.riskTier == RiskTier.CAUTION && it.matchedText.contains("E471", ignoreCase = true) })
        assertTrue(overlays.none { it.matchedText.contains("Water", ignoreCase = true) })
    }

    @Test
    fun parseOpenProductJson_extractsProductIngredientsTracesAndCategory() {
        val sampleJson = """
            {
              "status": 1,
              "product": {
                "product_name": "Hazelnut Cocoa Spread",
                "brands": "Nutella",
                "ingredients_text_en": "Sugar, palm oil, hazelnuts (13%), skimmed milk powder, fat-reduced cocoa, soy lecithin, vanillin.",
                "traces": "en:peanuts, en:tree-nuts",
                "lang": "en",
                "categories_tags": ["en:breakfasts", "en:spreads"]
              }
            }
        """.trimIndent()

        val parsed = OpenProductLookupService.parseOpenProductJson(
            barcode = "3017620422003",
            jsonBody = sampleJson,
            defaultCategory = ProductCategory.FOOD,
            sourceDatabase = "Open Food Facts"
        )

        assertNotNull(parsed)
        assertEquals("Nutella — Hazelnut Cocoa Spread", parsed!!.productName)
        assertEquals(ProductCategory.FOOD, parsed.category)
        assertTrue(parsed.ingredientsText.contains("skimmed milk powder"))
        assertTrue(parsed.tracesText.contains("peanuts"))
        assertTrue(parsed.tracesText.contains("tree nuts"))

        val notFound = OpenProductLookupService.parseOpenProductJson(
            barcode = "0000000000000",
            jsonBody = """{"status": 0}""",
            defaultCategory = ProductCategory.FOOD,
            sourceDatabase = "Open Food Facts"
        )
        assertNull(notFound)
    }

    @Test
    fun findProvenSafeSwaps_returnsOnlyClearSameCategoryUniqueProducts() {
        val currentFlagged = ScanRecord(
            id = "scan_1",
            productName = "Tokyo Matcha Biscuit",
            category = ProductCategory.FOOD.name,
            overallTier = RiskTier.TRIGGER.name
        )
        val history = listOf(
            currentFlagged,
            ScanRecord(id = "scan_2", productName = "Plain Rice Crackers", category = ProductCategory.FOOD.name, overallTier = RiskTier.CLEAR.name),
            ScanRecord(id = "scan_3", productName = "Plain Rice Crackers", category = ProductCategory.FOOD.name, overallTier = RiskTier.CLEAR.name),
            ScanRecord(id = "scan_4", productName = "Oat & Maple Cookies", category = ProductCategory.FOOD.name, overallTier = RiskTier.CLEAR.name),
            ScanRecord(id = "scan_5", productName = "Gentle Ceramide Lotion", category = ProductCategory.SKINCARE.name, overallTier = RiskTier.CLEAR.name),
            ScanRecord(id = "scan_6", productName = "Choco Wafer", category = ProductCategory.FOOD.name, overallTier = RiskTier.CAUTION.name)
        )

        val swaps = LabelLensViewModel.findProvenSafeSwaps(currentFlagged, history)

        assertEquals(2, swaps.size)
        assertEquals(listOf("Plain Rice Crackers", "Oat & Maple Cookies"), swaps.map { it.productName })
    }

    @Test
    fun renderVerdictCardBitmap_generatesValid1080pxShareableImage() {
        val sampleScan = ScanRecord(
            id = "card_1",
            productName = "Tokyo Matcha Biscuit",
            category = ProductCategory.FOOD.name,
            detectedLanguage = "Japanese",
            overallTier = RiskTier.TRIGGER.name,
            plainEnglishSummary = "Contains hidden whey powder and cashew nut.",
            checkedProfileNames = listOf("Leo", "Amina"),
            flaggedCount = 2L,
            cautionCount = 1L,
            crossContaminationWarning = "Manufactured in a facility with peanuts.",
            ingredients = listOf(
                DecodedIngredient(
                    raw = "カシューナッツ",
                    canonicalEn = "Cashew Nut",
                    riskTier = RiskTier.TRIGGER.name,
                    matchedProfiles = listOf("Leo"),
                    reason = "Japan 2026 mandatory allergen"
                ).toFirestoreMap()
            )
        )

        val bmp = VerdictCardShareHelper.renderVerdictCardBitmap(sampleScan)
        assertEquals(1080, bmp.width)
        assertTrue(bmp.height >= 780)
        bmp.recycle()
    }
}
