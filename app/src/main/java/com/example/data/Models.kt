package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class RiskTier(val label: String) {
    CLEAR("Clear"),
    CAUTION("Ambiguous"),
    TRIGGER("Confirmed Trigger");

    companion object {
        fun fromRaw(raw: String?): RiskTier =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: CLEAR
    }
}

enum class ProductCategory(val label: String) {
    FOOD("Food & Snack"),
    SKINCARE("Skincare"),
    COSMETIC("Cosmetic"),
    SUPPLEMENT("Supplement"),
    OTHER("Other");

    companion object {
        fun fromRaw(raw: String?): ProductCategory =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: OTHER
    }
}

enum class StepCategory(val label: String) {
    CLEANSER("Cleanser"),
    TONER("Toner"),
    SERUM("Serum"),
    TREATMENT("Treatment"),
    MOISTURIZER("Moisturizer"),
    SUNSCREEN("Sunscreen"),
    EXFOLIANT("Exfoliant");

    companion object {
        fun fromRaw(raw: String?): StepCategory =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: SERUM
    }
}

enum class RoutineTime(val label: String) {
    AM("AM"),
    PM("PM"),
    BOTH("AM & PM");

    companion object {
        fun fromRaw(raw: String?): RoutineTime =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: BOTH
    }
}

@Keep
@IgnoreExtraProperties
data class FamilyProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val roleTag: String = "Adult",
    val active: Boolean = true,
    val allergens: List<String> = emptyList(),
    val dietaryRules: List<String> = emptyList(),
    val skincareRules: List<String> = emptyList(),
    val customKeywords: List<String> = emptyList(),
    val severeAllergyAcknowledged: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ShelfProduct(
    @DocumentId val id: String = "",
    val userId: String = "",
    val productName: String = "",
    val brand: String = "",
    val stepCategory: String = StepCategory.SERUM.name,
    val routineTime: String = RoutineTime.PM.name,
    val activeKeys: List<String> = emptyList(),
    val notes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun stepEnum(): StepCategory = StepCategory.fromRaw(stepCategory)
    fun timeEnum(): RoutineTime = RoutineTime.fromRaw(routineTime)
}

@Keep
@IgnoreExtraProperties
data class DecodedIngredient(
    val raw: String = "",
    val canonicalEn: String = "",
    val riskTier: String = RiskTier.CLEAR.name,
    val matchedProfiles: List<String> = emptyList(),
    val reason: String = "",
    val sourceEngine: String = "AI"
) {
    fun tierEnum(): RiskTier = RiskTier.fromRaw(riskTier)

    fun toFirestoreMap(): Map<String, Any> = mapOf(
        "raw" to raw.take(160),
        "canonicalEn" to canonicalEn.take(160),
        "riskTier" to tierEnum().name,
        "matchedProfiles" to matchedProfiles.take(10),
        "reason" to reason.take(400),
        "sourceEngine" to sourceEngine.take(40)
    )

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromMap(map: Map<String, Any?>): DecodedIngredient {
            val profiles = (map["matchedProfiles"] as? List<*>)
                ?.mapNotNull { it as? String }
                ?: emptyList()
            return DecodedIngredient(
                raw = (map["raw"] as? String).orEmpty(),
                canonicalEn = (map["canonicalEn"] as? String).orEmpty(),
                riskTier = RiskTier.fromRaw(map["riskTier"] as? String).name,
                matchedProfiles = profiles,
                reason = (map["reason"] as? String).orEmpty(),
                sourceEngine = (map["sourceEngine"] as? String) ?: "AI"
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class ScanRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val productName: String = "",
    val category: String = ProductCategory.FOOD.name,
    val detectedLanguage: String = "en",
    val overallTier: String = RiskTier.CLEAR.name,
    val plainEnglishSummary: String = "",
    val rawExtractedText: String = "",
    val crossContaminationWarning: String = "",
    val checkedProfileNames: List<String> = emptyList(),
    val flaggedCount: Long = 0L,
    val cautionCount: Long = 0L,
    val conflictWarnings: List<String> = emptyList(),
    val ingredients: List<Map<String, Any>> = emptyList(),
    val favorite: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun tierEnum(): RiskTier = RiskTier.fromRaw(overallTier)
    fun categoryEnum(): ProductCategory = ProductCategory.fromRaw(category)
    fun decodedIngredients(): List<DecodedIngredient> =
        ingredients.map { DecodedIngredient.fromMap(it) }
}

data class RuleOption(
    val key: String,
    val label: String,
    val hint: String
)

object RuleCatalogs {
    val allergens = listOf(
        RuleOption("DAIRY", "Dairy / Milk", "Casein, whey, lactose, ghee, 乳成分"),
        RuleOption("PEANUT", "Peanut", "Arachis, groundnut, 落花生, 땅콩"),
        RuleOption("CASHEW", "Cashew (JP '26)", "Japan April 2026 mandatory allergen, カシューナッツ"),
        RuleOption("PISTACHIO", "Pistachio (JP '26)", "Japan 2026 recommended list, ピスタチオ"),
        RuleOption("TREE_NUTS", "Tree Nuts", "Almond, walnut, hazelnut, pecan, macadamia, くるみ"),
        RuleOption("BUCKWHEAT", "Buckwheat / Soba", "Japan mandatory allergen, そば, 메밀"),
        RuleOption("WHEAT", "Wheat / Gluten", "Barley, rye, spelt, semolina, 小麦"),
        RuleOption("EGG", "Egg", "Albumin, ovalbumin, lysozyme, 卵, 계란"),
        RuleOption("SOY", "Soy", "Soy lecithin, tofu, miso, shoyu, 大豆"),
        RuleOption("SESAME", "Sesame", "Tahini, sesamum, ごま, 참깨"),
        RuleOption("SHELLFISH", "Shellfish", "Shrimp, crab, lobster, glucosamine, えび, かに"),
        RuleOption("FISH", "Fish", "Anchovy, bonito, dashi, fish gelatin, かつお")
    )

    val dietaryRules = listOf(
        RuleOption("HALAL", "Halal Check", "Flags pork, alcohol/mirin, E120, E904, gelatin & ambiguous E471/glycerin"),
        RuleOption("VEGAN", "Vegan", "Flags dairy, egg, honey, beeswax, carmine, collagen, snail mucin"),
        RuleOption("VEGETARIAN", "Vegetarian", "Flags gelatin, lard, carmine, rennet, fish sauce/dashi"),
        RuleOption("NO_ARTIFICIAL_DYES", "No Artificial Dyes", "Red 40, Yellow 5/6, Blue 1, E102, E110, E129, E171"),
        RuleOption("NO_ULTRA_PROCESSED", "Avoid Ultra-Processed", "HFCS, TBHQ, BHA/BHT, artificial sweeteners, bromate")
    )

    val skincareRules = listOf(
        RuleOption("FUNGAL_ACNE_SAFE", "Fungal-Acne Safe", "Flags Malassezia triggers: polysorbates, fatty esters, olive/coconut oil"),
        RuleOption("PREGNANCY_SAFE", "Pregnancy Safe", "Flags retinoids, hydroquinone, oxybenzone, high-strength BHA"),
        RuleOption("FRAGRANCE_FREE", "Fragrance-Free", "Flags parfum, fragrance, linalool, limonene, essential oils"),
        RuleOption("ALCOHOL_FREE", "No Drying Alcohol", "Flags Alcohol Denat., SD Alcohol, Ethanol"),
        RuleOption("NON_COMEDOGENIC", "Acne / Non-Comedogenic", "Flags coconut oil, isopropyl myristate, cocoa butter, algae"),
        RuleOption("SILICONE_FREE", "Silicone-Free", "Flags dimethicone, cyclopentasiloxane, amodimethicone")
    )

    val activeGroups = listOf(
        RuleOption("RETINOID", "Retinoid / Tretinoin", "Retinol, Retinal, Tretinoin, Adapalene"),
        RuleOption("BHA", "BHA (Salicylic Acid)", "Salicylic acid, Betaine salicylate"),
        RuleOption("AHA", "AHA (Glycolic / Lactic)", "Glycolic, Lactic, Mandelic, PHA"),
        RuleOption("VITAMIN_C", "Vitamin C (L-AA)", "Ascorbic acid, L-ascorbic acid"),
        RuleOption("BENZOYL_PEROXIDE", "Benzoyl Peroxide", "Acne antibacterial treatment"),
        RuleOption("NIACINAMIDE", "Niacinamide", "Vitamin B3 barrier booster"),
        RuleOption("PEPTIDES", "Peptides / Copper", "Copper tripeptide, Matrixyl, Argireline"),
        RuleOption("AZELAIC_ACID", "Azelaic Acid", "Redness & blemish calming acid")
    )

    fun labelForKey(key: String): String {
        val all = allergens + dietaryRules + skincareRules + activeGroups
        return all.firstOrNull { it.key.equals(key, ignoreCase = true) }?.label
            ?: key.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
    }
}

data class SampleLabelPreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val languageBadge: String,
    val category: ProductCategory,
    val rawText: String
)

object SampleLabelPresets {
    val items = listOf(
        SampleLabelPreset(
            id = "jp_snack",
            title = "Tokyo Matcha Biscuit (Japanese)",
            subtitle = "Tests Japan 2026 Cashew, hidden Whey & ambiguous E471",
            languageBadge = "JA → EN",
            category = ProductCategory.FOOD,
            rawText = "名称: 抹茶クリームビスケット\n原材料名: 小麦粉、砂糖、ショートニング、ホエイパウダー、カシューナッツ、抹茶、乳化剤（E471）、香料（バニラ）、着色料（E102）\n※本品製造工場では落花生・そばを含む製品を生産しています。"
        ),
        SampleLabelPreset(
            id = "kbeauty_serum",
            title = "Seoul Glow Pore Serum (Korean INCI)",
            subtitle = "Tests K-Beauty translation, fungal-acne triggers & BHA/Retinoid shelf clash",
            languageBadge = "KO → EN",
            category = ProductCategory.SKINCARE,
            rawText = "전성분: 정제수, 글리세린, 부틸렌글라이콜, 살리실릭애씨드 (2%), 글라이콜릭애씨드, 폴리소르베이트20, 올리브오일, 변성알코올, 향료, 리날룰, 시트로넬올"
        ),
        SampleLabelPreset(
            id = "eu_chocolate",
            title = "Artisan Berry Truffle Bar (EU/EN)",
            subtitle = "Tests Halal/Vegan traps (E120 Carmine, E904 Shellac, Sodium Caseinate)",
            languageBadge = "EN / EU",
            category = ProductCategory.FOOD,
            rawText = "Ingredients: Sugar, Cocoa Butter, Sodium Caseinate, Vegetable Fat, Mono- and Diglycerides of Fatty Acids (E471), Glazing Agent (Shellac E904), Natural Strawberry Flavor, Color (Carmine E120), Soy Lecithin.\nMay contain traces of tree nuts and sesame."
        )
    )
}
