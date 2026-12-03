package com.example.data

import androidx.annotation.Keep
import androidx.annotation.StringRes
import com.example.R
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class RiskTier(val label: String, @StringRes val labelRes: Int) {
    CLEAR("Clear", R.string.tier_clear),
    CAUTION("Ambiguous", R.string.tier_caution),
    TRIGGER("Confirmed Trigger", R.string.tier_trigger);

    companion object {
        fun fromRaw(raw: String?): RiskTier =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: CLEAR
    }
}

enum class ProductCategory(val label: String, @StringRes val labelRes: Int) {
    FOOD("Food & Snack", R.string.cat_food),
    SKINCARE("Skincare", R.string.cat_skincare),
    COSMETIC("Cosmetic", R.string.cat_cosmetic),
    SUPPLEMENT("Supplement", R.string.cat_supplement),
    OTHER("Other", R.string.cat_other);

    companion object {
        fun fromRaw(raw: String?): ProductCategory =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: OTHER
    }
}

enum class StepCategory(val label: String, @StringRes val labelRes: Int) {
    CLEANSER("Cleanser", R.string.step_cleanser),
    TONER("Toner", R.string.step_toner),
    SERUM("Serum", R.string.step_serum),
    TREATMENT("Treatment", R.string.step_treatment),
    MOISTURIZER("Moisturizer", R.string.step_moisturizer),
    SUNSCREEN("Sunscreen", R.string.step_sunscreen),
    EXFOLIANT("Exfoliant", R.string.step_exfoliant);

    companion object {
        fun fromRaw(raw: String?): StepCategory =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: SERUM
    }
}

enum class RoutineTime(val label: String, @StringRes val labelRes: Int) {
    AM("AM", R.string.time_am),
    PM("PM", R.string.time_pm),
    BOTH("AM & PM", R.string.time_both);

    companion object {
        fun fromRaw(raw: String?): RoutineTime =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: BOTH
    }
}

enum class ProfileRole(val key: String, @StringRes val labelRes: Int) {
    ADULT("Adult", R.string.role_adult),
    CHILD("Child", R.string.role_child),
    SKINCARE("Skincare", R.string.role_skincare),
    TRAVEL("Travel", R.string.role_travel);

    companion object {
        fun labelResFor(raw: String?): Int? =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) }?.labelRes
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
    @StringRes val labelRes: Int
)

object RuleCatalogs {
    val allergens = listOf(
        RuleOption("DAIRY", "Dairy / Milk", R.string.rule_dairy),
        RuleOption("PEANUT", "Peanut", R.string.rule_peanut),
        RuleOption("CASHEW", "Cashew (JP '26)", R.string.rule_cashew),
        RuleOption("PISTACHIO", "Pistachio (JP '26)", R.string.rule_pistachio),
        RuleOption("TREE_NUTS", "Tree Nuts", R.string.rule_tree_nuts),
        RuleOption("BUCKWHEAT", "Buckwheat / Soba", R.string.rule_buckwheat),
        RuleOption("WHEAT", "Wheat / Gluten", R.string.rule_wheat),
        RuleOption("EGG", "Egg", R.string.rule_egg),
        RuleOption("SOY", "Soy", R.string.rule_soy),
        RuleOption("SESAME", "Sesame", R.string.rule_sesame),
        RuleOption("SHELLFISH", "Shellfish", R.string.rule_shellfish),
        RuleOption("FISH", "Fish", R.string.rule_fish)
    )

    val dietaryRules = listOf(
        RuleOption("HALAL", "Halal Check", R.string.rule_halal),
        RuleOption("VEGAN", "Vegan", R.string.rule_vegan),
        RuleOption("VEGETARIAN", "Vegetarian", R.string.rule_vegetarian),
        RuleOption("NO_ARTIFICIAL_DYES", "No Artificial Dyes", R.string.rule_no_artificial_dyes),
        RuleOption("NO_ULTRA_PROCESSED", "Avoid Ultra-Processed", R.string.rule_no_ultra_processed)
    )

    val skincareRules = listOf(
        RuleOption("FUNGAL_ACNE_SAFE", "Fungal-Acne Safe", R.string.rule_fungal_acne_safe),
        RuleOption("PREGNANCY_SAFE", "Pregnancy Safe", R.string.rule_pregnancy_safe),
        RuleOption("FRAGRANCE_FREE", "Fragrance-Free", R.string.rule_fragrance_free),
        RuleOption("ALCOHOL_FREE", "No Drying Alcohol", R.string.rule_alcohol_free),
        RuleOption("NON_COMEDOGENIC", "Acne / Non-Comedogenic", R.string.rule_non_comedogenic),
        RuleOption("SILICONE_FREE", "Silicone-Free", R.string.rule_silicone_free)
    )

    val activeGroups = listOf(
        RuleOption("RETINOID", "Retinoid / Tretinoin", R.string.rule_retinoid),
        RuleOption("BHA", "BHA (Salicylic Acid)", R.string.rule_bha),
        RuleOption("AHA", "AHA (Glycolic / Lactic)", R.string.rule_aha),
        RuleOption("VITAMIN_C", "Vitamin C (L-AA)", R.string.rule_vitamin_c),
        RuleOption("BENZOYL_PEROXIDE", "Benzoyl Peroxide", R.string.rule_benzoyl_peroxide),
        RuleOption("NIACINAMIDE", "Niacinamide", R.string.rule_niacinamide),
        RuleOption("PEPTIDES", "Peptides / Copper", R.string.rule_peptides),
        RuleOption("AZELAIC_ACID", "Azelaic Acid", R.string.rule_azelaic_acid)
    )

    private val allOptions by lazy { allergens + dietaryRules + skincareRules + activeGroups }

    fun labelForKey(key: String): String {
        return allOptions.firstOrNull { it.key.equals(key, ignoreCase = true) }?.label
            ?: key.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
    }

    @StringRes
    fun labelResForKey(key: String): Int? =
        allOptions.firstOrNull { it.key.equals(key, ignoreCase = true) }?.labelRes
}
