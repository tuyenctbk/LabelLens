package com.example.engine

import com.example.data.DecodedIngredient
import com.example.data.FamilyProfile
import com.example.data.ProductCategory
import com.example.data.RiskTier
import com.example.data.RoutineTime
import com.example.data.ShelfProduct

data class DeterministicMatch(
    val matchedTerm: String,
    val canonicalEn: String,
    val riskTier: RiskTier,
    val matchedProfiles: List<String>,
    val reason: String
)

private data class AliasRule(
    val ruleKey: String,
    val canonicalEn: String,
    val riskTier: RiskTier,
    val reason: String,
    val aliases: List<String>
)

object DeterministicRuleEngine {

    private val facilityMarkers = listOf(
        "may contain", "processed in a facility", "shared equipment", "shared line",
        "manufactured in a facility", "manufactured on equipment", "traces of",
        "本品製造工場では", "同じラインで", "同一工場", "같은 제조시설", "혼입 가능"
    )

    private val allergenRules = listOf(
        AliasRule(
            ruleKey = "DAIRY",
            canonicalEn = "Milk / Dairy Derivative",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains milk protein or dairy derivative (hidden dairy alias).",
            aliases = listOf(
                "sodium caseinate", "calcium caseinate", "whey powder", "whey protein",
                "milk", "dairy", "casein", "caseinate", "whey", "lactalbumin", "lactoglobulin",
                "lactose", "ghee", "butter", "buttermilk", "butterfat", "cream", "yogurt", "cheese", "curd",
                "milkfat", "ホエイパウダー", "ホエイ", "カゼイン", "乳成分", "脱脂粉乳",
                "牛乳", "バター", "クリーム", "우유", "유청", "카제인", "lait", "lactosérum", "beurre"
            )
        ),
        AliasRule(
            ruleKey = "PEANUT",
            canonicalEn = "Peanut",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains peanut or peanut-derived oil/protein.",
            aliases = listOf(
                "peanut", "peanuts", "arachis", "groundnut", "monkey nut", "goober",
                "落花生", "ピーナッツ", "땅콩", "arachide", "cacahuète"
            )
        ),
        AliasRule(
            ruleKey = "CASHEW",
            canonicalEn = "Cashew Nut",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains cashew nut (Japan April 2026 mandatory allergen — may not appear in legacy summary boxes).",
            aliases = listOf(
                "cashew", "cashews", "anacardium", "カシューナッツ", "カシュー", "캐슈넛", "noix de cajou"
            )
        ),
        AliasRule(
            ruleKey = "PISTACHIO",
            canonicalEn = "Pistachio",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains pistachio (added to Japan 2026 recommended allergen list).",
            aliases = listOf(
                "pistachio", "pistachios", "pistacia", "ピスタチオ", "피스타치오", "pistache"
            )
        ),
        AliasRule(
            ruleKey = "TREE_NUTS",
            canonicalEn = "Tree Nut",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains tree nut ingredient or nut oil.",
            aliases = listOf(
                "almond", "walnut", "hazelnut", "pecan", "macadamia", "brazil nut", "pine nut",
                "cashew", "pistachio", "chestnut", "praline", "marzipan", "prunus amygdalus",
                "カシューナッツ", "くるみ", "クルミ", "胡桃", "アーモンド", "ヘーゼルナッツ",
                "マカダミア", "ピスタチオ", "호두", "아몬드", "헤이즐넛", "캐슈넛", "amande", "noix", "noisette"
            )
        ),
        AliasRule(
            ruleKey = "BUCKWHEAT",
            canonicalEn = "Buckwheat (Soba)",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains buckwheat (major anaphylaxis trigger in Japan/East Asia).",
            aliases = listOf("buckwheat", "soba", "fagopyrum", "そば", "蕎麦", "ソバ", "메밀", "sarrasin")
        ),
        AliasRule(
            ruleKey = "WHEAT",
            canonicalEn = "Wheat / Gluten",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains wheat or gluten-bearing grain.",
            aliases = listOf(
                "wheat flour", "wheat", "gluten", "spelt", "kamut", "semolina", "durum", "farro",
                "couscous", "barley", "rye", "triticum", "seitan", "小麦粉", "小麦", "グルテン", "밀가루", "밀", "blé"
            )
        ),
        AliasRule(
            ruleKey = "EGG",
            canonicalEn = "Egg",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains egg or egg-derived protein.",
            aliases = listOf(
                "egg", "eggs", "albumin", "albumen", "ovalbumin", "lysozyme", "mayonnaise",
                "meringue", "鶏卵", "卵白", "卵黄", "卵", "계란", "달걀", "oeuf", "œuf"
            )
        ),
        AliasRule(
            ruleKey = "SOY",
            canonicalEn = "Soy",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains soy or soy derivative (note: voluntary allergen in Japan).",
            aliases = listOf(
                "soy lecithin", "soybean", "soy", "soya", "edamame", "tofu", "miso", "tempeh",
                "shoyu", "tamari", "glycine max", "大豆", "しょうゆ", "醤油", "味噌", "대두", "콩", "soja"
            )
        ),
        AliasRule(
            ruleKey = "SESAME",
            canonicalEn = "Sesame",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains sesame seed or sesame oil (voluntary allergen in Japan).",
            aliases = listOf("sesame", "tahini", "sesamum", "ごま", "ゴマ", "胡麻", "참깨", "sésame")
        ),
        AliasRule(
            ruleKey = "SHELLFISH",
            canonicalEn = "Shellfish / Crustacean",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains crustacean/shellfish or marine chitin derivative.",
            aliases = listOf(
                "shrimp", "prawn", "crab", "lobster", "crayfish", "krill", "chitin", "chitosan",
                "glucosamine", "oyster", "mussel", "clam", "scallop", "えび", "エビ", "海老",
                "かに", "カニ", "蟹", "새우", "게", "crevette", "crabe"
            )
        ),
        AliasRule(
            ruleKey = "FISH",
            canonicalEn = "Fish",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains fish, fish stock (dashi/bonito), or fish-derived ingredient.",
            aliases = listOf(
                "fish", "anchovy", "bonito", "katsuobushi", "dashi", "salmon", "tuna", "cod",
                "sardine", "mackerel", "worcestershire", "かつお", "鰹", "魚介", "魚", "생선", "멸치", "poisson"
            )
        )
    )

    private val dietaryRules = listOf(
        AliasRule(
            ruleKey = "HALAL",
            canonicalEn = "Confirmed Non-Halal Ingredient",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains confirmed non-Halal ingredient (pork, alcohol/mirin, carmine E120, shellac E904, or uncertified gelatin).",
            aliases = listOf(
                "pork", "lard", "bacon", "ham", "gelatin", "gelatine", "ゼラチン", "豚", "ラード", "돼지",
                "carmine", "cochineal", "e120", "ci 75470", "shellac", "e904", "l-cysteine", "e920",
                "alcohol", "ethanol", "wine", "rum", "brandy", "mirin", "sake", "みりん", "酒精", "酒", "알코올"
            )
        ),
        AliasRule(
            ruleKey = "HALAL",
            canonicalEn = "Ambiguous Animal/Plant Source",
            riskTier = RiskTier.CAUTION,
            reason = "Source not specified on label — E471, glycerin, emulsifiers, shortening, or natural flavors can be plant- or animal-derived unless certified Halal.",
            aliases = listOf(
                "mono- and diglycerides", "mono and diglycerides", "e471", "e472", "e476",
                "glycerin", "glycerine", "glycerol", "グリセリン", "글리세린",
                "stearic acid", "magnesium stearate", "shortening", "ショートニング",
                "乳化剤", "emulsifier", "natural flavors", "natural flavor", "rennet"
            )
        ),
        AliasRule(
            ruleKey = "VEGAN",
            canonicalEn = "Animal-Derived Ingredient",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains animal-derived ingredient (not vegan).",
            aliases = listOf(
                "sodium caseinate", "whey powder", "milk", "whey", "casein", "caseinate", "lactose",
                "butter", "ghee", "egg", "albumin", "honey", "beeswax", "cera alba", "lanolin",
                "gelatin", "ゼラチン", "carmine", "cochineal", "e120", "shellac", "e904",
                "collagen", "keratin", "snail secretion", "pork", "lard", "fish", "anchovy",
                "bonito", "ホエイパウダー", "ホエイ", "乳成分", "卵"
            )
        ),
        AliasRule(
            ruleKey = "VEGAN",
            canonicalEn = "Ambiguous Origin (Plant vs Animal)",
            riskTier = RiskTier.CAUTION,
            reason = "Origin not specified — may be plant- or animal-derived unless product carries a Vegan mark.",
            aliases = listOf(
                "mono- and diglycerides", "mono and diglycerides", "e471", "glycerin", "glycerol",
                "글리세린", "グリセリン", "stearic acid", "squalane", "natural flavors", "natural flavor",
                "乳化剤", "ショートニング"
            )
        ),
        AliasRule(
            ruleKey = "VEGETARIAN",
            canonicalEn = "Meat / Gelatin / Insect Derivative",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains slaughterhouse or insect-derived ingredient (not vegetarian).",
            aliases = listOf(
                "gelatin", "gelatine", "ゼラチン", "lard", "tallow", "pork", "beef", "chicken",
                "carmine", "cochineal", "e120", "fish", "anchovy", "bonito", "dashi", "かつお", "rennet"
            )
        ),
        AliasRule(
            ruleKey = "NO_ARTIFICIAL_DYES",
            canonicalEn = "Synthetic Color / Artificial Dye",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains synthetic food or cosmetic dye.",
            aliases = listOf(
                "red 40", "allura red", "e129", "yellow 5", "tartrazine", "e102", "yellow 6",
                "sunset yellow", "e110", "blue 1", "brilliant blue", "e133", "red 3", "e127",
                "titanium dioxide", "e171", "赤色", "黄色4号", "青色1号"
            )
        ),
        AliasRule(
            ruleKey = "NO_ULTRA_PROCESSED",
            canonicalEn = "Ultra-Processed Additive",
            riskTier = RiskTier.CAUTION,
            reason = "Ultra-processed industrial additive, preservative, or artificial sweetener.",
            aliases = listOf(
                "high fructose corn syrup", "hfcs", "tbhq", "bha", "bht", "aspartame", "sucralose",
                "acesulfame", "sodium benzoate", "potassium bromate", "carrageenan", "e471",
                "shortening", "ショートニング", "hydrogenated"
            )
        )
    )

    private val skincareRules = listOf(
        AliasRule(
            ruleKey = "FUNGAL_ACNE_SAFE",
            canonicalEn = "Fungal-Acne (Malassezia) Trigger",
            riskTier = RiskTier.TRIGGER,
            reason = "Esters, polysorbates, or long-chain fatty oils can feed Malassezia yeast and trigger fungal acne.",
            aliases = listOf(
                "polysorbate 20", "polysorbate 60", "polysorbate 80", "폴리소르베이트20", "폴리소르베이트",
                "isopropyl myristate", "isopropyl palmitate", "ethylhexyl palmitate",
                "lauric acid", "myristic acid", "palmitic acid", "oleic acid", "stearic acid",
                "olive oil", "olea europaea", "올리브오일", "coconut oil", "cocos nucifera",
                "shea butter", "butyrospermum parkii", "galactomyces", "glyceryl stearate"
            )
        ),
        AliasRule(
            ruleKey = "PREGNANCY_SAFE",
            canonicalEn = "Pregnancy-Avoid Skincare Active",
            riskTier = RiskTier.TRIGGER,
            reason = "Retinoids, hydroquinone, or chemical UV filters commonly avoided during pregnancy.",
            aliases = listOf(
                "retinol", "retinal", "retinaldehyde", "tretinoin", "adapalene", "tazarotene",
                "retinyl palmitate", "hydroxypinacolone retinoate", "hydroquinone",
                "oxybenzone", "benzophenone-3", "arbutin", "레티놀"
            )
        ),
        AliasRule(
            ruleKey = "PREGNANCY_SAFE",
            canonicalEn = "Salicylic Acid (Verify Concentration)",
            riskTier = RiskTier.CAUTION,
            reason = "Low-dose rinse-off BHA is sometimes permitted, but leave-on >=2% salicylic acid is typically avoided in pregnancy.",
            aliases = listOf("salicylic acid", "살리실릭애씨드", "betaine salicylate")
        ),
        AliasRule(
            ruleKey = "FRAGRANCE_FREE",
            canonicalEn = "Fragrance / Essential Oil Allergen",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains added fragrance/parfum or sensitizing fragrance terpenes.",
            aliases = listOf(
                "fragrance", "parfum", "aroma", "香料", "향료", "linalool", "리날룰",
                "limonene", "geraniol", "citronellol", "시트로넬올", "eugenol", "coumarin",
                "lavender oil", "peppermint oil", "citrus peel oil", "eucalyptus oil"
            )
        ),
        AliasRule(
            ruleKey = "ALCOHOL_FREE",
            canonicalEn = "Drying Denatured Alcohol",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains volatile drying alcohol that can irritate sensitive skin barriers.",
            aliases = listOf(
                "alcohol denat", "denatured alcohol", "sd alcohol", "변성알코올", "エタノール", "ethanol"
            )
        ),
        AliasRule(
            ruleKey = "NON_COMEDOGENIC",
            canonicalEn = "Pore-Clogging / Comedogenic Ingredient",
            riskTier = RiskTier.CAUTION,
            reason = "Moderately to highly comedogenic emollient that may trigger breakouts on acne-prone skin.",
            aliases = listOf(
                "coconut oil", "cocos nucifera", "isopropyl myristate", "isopropyl palmitate",
                "cocoa butter", "wheat germ oil", "acetylated lanolin", "algae extract", "carrageenan",
                "olive oil", "올리브오일"
            )
        ),
        AliasRule(
            ruleKey = "SILICONE_FREE",
            canonicalEn = "Silicone Polymer",
            riskTier = RiskTier.TRIGGER,
            reason = "Contains occlusive silicone polymer.",
            aliases = listOf(
                "dimethicone", "cyclopentasiloxane", "cyclohexasiloxane", "amodimethicone",
                "phenyl trimethicone", "trimethicone", "디메치콘"
            )
        )
    )

    private val activeGroupKeywords: Map<String, List<String>> = mapOf(
        "RETINOID" to listOf("retinol", "retinal", "retinaldehyde", "tretinoin", "adapalene", "retinyl", "레티놀"),
        "BHA" to listOf("salicylic acid", "salicylic", "bha", "betaine salicylate", "살리실릭애씨드"),
        "AHA" to listOf("glycolic acid", "lactic acid", "mandelic acid", "aha", "글라이콜릭애씨드", "글리콜산"),
        "VITAMIN_C" to listOf("ascorbic acid", "l-ascorbic", "vitamin c", "아스코빅애씨드"),
        "BENZOYL_PEROXIDE" to listOf("benzoyl peroxide"),
        "PEPTIDES" to listOf("copper tripeptide", "peptide", "matrixyl", "argireline", "펩타이드"),
        "NIACINAMIDE" to listOf("niacinamide", "나이아신아마이드"),
        "AZELAIC_ACID" to listOf("azelaic acid", "아젤라익애씨드")
    )

    fun extractCrossContaminationLine(rawText: String): String {
        if (rawText.isBlank()) return ""
        val lines = rawText.split('\n', '.', '。')
        val matched = lines.map { it.trim() }.filter { line ->
            val lower = line.lowercase()
            line.isNotBlank() && facilityMarkers.any { lower.contains(it) }
        }
        return matched.joinToString(" • ").take(450)
    }

    /**
     * Strips "May contain" / "Manufactured in a facility..." clauses so allergens listed
     * only as cross-contamination notices are NOT falsely flagged as direct recipe ingredients.
     */
    fun stripCrossContaminationLines(rawText: String): String {
        if (rawText.isBlank()) return ""
        return rawText.split('\n', '.', '。')
            .filter { segment ->
                val lower = segment.trim().lowercase()
                lower.isNotBlank() && facilityMarkers.none { lower.contains(it) }
            }
            .joinToString("\n")
    }

    /**
     * Returns names of active household profiles whose allergens appear inside the isolated
     * cross-contamination / shared-facility warning line.
     */
    fun findCrossContaminationProfileHits(
        crossContaminationWarning: String,
        activeProfiles: List<FamilyProfile>
    ): List<String> {
        if (crossContaminationWarning.isBlank() || activeProfiles.isEmpty()) return emptyList()
        val lower = crossContaminationWarning.lowercase()
        val affected = linkedSetOf<String>()
        for (rule in allergenRules) {
            if (rule.aliases.any { containsIngredientAlias(lower, it.lowercase()) }) {
                activeProfiles
                    .filter { p -> p.allergens.any { it.equals(rule.ruleKey, ignoreCase = true) } }
                    .forEach { affected.add(it.name) }
            }
        }
        return affected.toList()
    }

    fun detectSkincareActives(rawText: String, aiActives: List<String> = emptyList()): Set<String> {
        val lower = rawText.lowercase()
        val found = mutableSetOf<String>()
        aiActives.forEach { key ->
            val upper = key.trim().uppercase()
            if (upper in activeGroupKeywords.keys) found.add(upper)
        }
        activeGroupKeywords.forEach { (activeKey, keywords) ->
            if (keywords.any { containsIngredientAlias(lower, it.lowercase()) }) {
                found.add(activeKey)
            }
        }
        return found
    }

    fun evaluateShelfConflicts(
        category: ProductCategory,
        detectedActives: Set<String>,
        shelfProducts: List<ShelfProduct>
    ): List<String> {
        if (category != ProductCategory.SKINCARE && category != ProductCategory.COSMETIC) {
            return emptyList()
        }
        if (detectedActives.isEmpty() || shelfProducts.isEmpty()) return emptyList()

        val warnings = mutableListOf<String>()
        for (product in shelfProducts) {
            val existingActives = product.activeKeys.map { it.uppercase() }.toSet()
            val timeLabel = product.timeEnum().label

            fun addClash(msg: String) {
                if (warnings.none { it == msg }) warnings.add(msg)
            }

            if (("RETINOID" in existingActives && ("BHA" in detectedActives || "AHA" in detectedActives)) ||
                ("RETINOID" in detectedActives && ("BHA" in existingActives || "AHA" in existingActives))
            ) {
                addClash("Barrier Clash ($timeLabel): Your shelf has ${product.productName}. Combining Retinoids with AHA/BHA exfoliants raises irritation & peeling risk — alternate nights.")
            }

            if (("RETINOID" in existingActives && "BENZOYL_PEROXIDE" in detectedActives) ||
                ("RETINOID" in detectedActives && "BENZOYL_PEROXIDE" in existingActives)
            ) {
                addClash("Deactivation Clash ($timeLabel): Benzoyl Peroxide can oxidize Retinoids in ${product.productName} and cause severe dryness — separate into AM and PM.")
            }

            if (("VITAMIN_C" in existingActives && ("AHA" in detectedActives || "BHA" in detectedActives)) ||
                ("VITAMIN_C" in detectedActives && ("AHA" in existingActives || "BHA" in existingActives))
            ) {
                addClash("pH Overload ($timeLabel): Layering strong Vitamin C with AHA/BHA alongside ${product.productName} can trigger stinging and redness.")
            }

            if (("VITAMIN_C" in existingActives && "BENZOYL_PEROXIDE" in detectedActives) ||
                ("VITAMIN_C" in detectedActives && "BENZOYL_PEROXIDE" in existingActives)
            ) {
                addClash("Oxidation Clash ($timeLabel): Benzoyl Peroxide neutralizes Vitamin C in ${product.productName}.")
            }

            if (("PEPTIDES" in existingActives && ("AHA" in detectedActives || "BHA" in detectedActives || "VITAMIN_C" in detectedActives)) ||
                ("PEPTIDES" in detectedActives && ("AHA" in existingActives || "BHA" in existingActives || "VITAMIN_C" in existingActives))
            ) {
                addClash("Stability Notice ($timeLabel): Low-pH acids/Vitamin C may reduce peptide potency when layered directly with ${product.productName}.")
            }

            if ("RETINOID" in existingActives && "RETINOID" in detectedActives) {
                addClash("Duplicate Retinoid ($timeLabel): You already use ${product.productName}. Stacking two retinoids increases barrier damage.")
            }
            if ("BHA" in existingActives && "BHA" in detectedActives) {
                addClash("Double Exfoliation ($timeLabel): You already have a BHA product (${product.productName}) on your shelf — watch for over-exfoliation.")
            }
        }
        return warnings.take(12)
    }

    fun evaluateShelfInternalConflicts(shelfProducts: List<ShelfProduct>): List<String> {
        val warnings = mutableListOf<String>()
        for (i in shelfProducts.indices) {
            for (j in i + 1 until shelfProducts.size) {
                val a = shelfProducts[i]
                val b = shelfProducts[j]
                val overlap = a.timeEnum() == RoutineTime.BOTH ||
                    b.timeEnum() == RoutineTime.BOTH ||
                    a.timeEnum() == b.timeEnum()
                if (!overlap) continue
                val setA = a.activeKeys.map { it.uppercase() }.toSet()
                val setB = b.activeKeys.map { it.uppercase() }.toSet()
                if (("RETINOID" in setA && ("AHA" in setB || "BHA" in setB)) ||
                    ("RETINOID" in setB && ("AHA" in setA || "BHA" in setA))
                ) {
                    warnings.add("${a.productName} + ${b.productName}: Retinoid & AHA/BHA overlap — alternate nights.")
                }
                if (("RETINOID" in setA && "BENZOYL_PEROXIDE" in setB) ||
                    ("RETINOID" in setB && "BENZOYL_PEROXIDE" in setA)
                ) {
                    warnings.add("${a.productName} + ${b.productName}: Retinoid & Benzoyl Peroxide overlap — split AM/PM.")
                }
                if (("VITAMIN_C" in setA && ("AHA" in setB || "BHA" in setB)) ||
                    ("VITAMIN_C" in setB && ("AHA" in setA || "BHA" in setA))
                ) {
                    warnings.add("${a.productName} + ${b.productName}: Vitamin C & AHA/BHA overlap — separate AM/PM to avoid irritation.")
                }
                if (("VITAMIN_C" in setA && "BENZOYL_PEROXIDE" in setB) ||
                    ("VITAMIN_C" in setB && "BENZOYL_PEROXIDE" in setA)
                ) {
                    warnings.add("${a.productName} + ${b.productName}: Benzoyl Peroxide can oxidize Vitamin C — use at different times.")
                }
                if (("PEPTIDES" in setA && ("AHA" in setB || "BHA" in setB || "VITAMIN_C" in setB)) ||
                    ("PEPTIDES" in setB && ("AHA" in setA || "BHA" in setA || "VITAMIN_C" in setA))
                ) {
                    warnings.add("${a.productName} + ${b.productName}: Low-pH acids/Vitamin C may reduce peptide stability.")
                }
                if ("RETINOID" in setA && "RETINOID" in setB) {
                    warnings.add("${a.productName} + ${b.productName}: Duplicate Retinoids in the same routine — pick one to protect skin barrier.")
                }
                if ("BHA" in setA && "BHA" in setB) {
                    warnings.add("${a.productName} + ${b.productName}: Double BHA exfoliation — space out to avoid over-exfoliating.")
                }
            }
        }
        return warnings.distinct().take(8)
    }

    fun scanTextDeterministically(
        rawText: String,
        activeProfiles: List<FamilyProfile>
    ): List<DeterministicMatch> {
        val cleanText = stripCrossContaminationLines(rawText)
        if (cleanText.isBlank() || activeProfiles.isEmpty()) return emptyList()
        val lowerText = cleanText.lowercase()
        val matches = mutableListOf<DeterministicMatch>()

        fun checkRuleList(rules: List<AliasRule>, profileRuleSelector: (FamilyProfile) -> List<String>) {
            for (rule in rules) {
                val matchingProfiles = activeProfiles
                    .filter { profile -> profileRuleSelector(profile).any { it.equals(rule.ruleKey, ignoreCase = true) } }
                    .map { it.name }
                if (matchingProfiles.isEmpty()) continue

                // Collect ALL matched aliases (longest first) and skip shorter substrings already covered
                val hitAliases = rule.aliases
                    .sortedByDescending { it.length }
                    .filter { alias -> containsIngredientAlias(lowerText, alias.lowercase()) }

                val distinctHits = mutableListOf<String>()
                for (hit in hitAliases) {
                    val hitLower = hit.lowercase()
                    if (distinctHits.none { it.lowercase().contains(hitLower) }) {
                        distinctHits.add(hit)
                    }
                }

                for (hitAlias in distinctHits) {
                    matches.add(
                        DeterministicMatch(
                            matchedTerm = hitAlias,
                            canonicalEn = rule.canonicalEn,
                            riskTier = rule.riskTier,
                            matchedProfiles = matchingProfiles,
                            reason = rule.reason
                        )
                    )
                }
            }
        }

        checkRuleList(allergenRules) { it.allergens }
        checkRuleList(dietaryRules) { it.dietaryRules }
        checkRuleList(skincareRules) { it.skincareRules }

        for (profile in activeProfiles) {
            for (kw in profile.customKeywords) {
                val clean = kw.trim()
                if (clean.length >= 2 && containsIngredientAlias(lowerText, clean.lowercase())) {
                    matches.add(
                        DeterministicMatch(
                            matchedTerm = clean,
                            canonicalEn = clean.replaceFirstChar { it.uppercase() },
                            riskTier = RiskTier.TRIGGER,
                            matchedProfiles = listOf(profile.name),
                            reason = "Matched custom avoided ingredient for ${profile.name}."
                        )
                    )
                }
            }
        }

        return matches
    }

    fun mergeWithAiIngredients(
        aiIngredients: List<DecodedIngredient>,
        rawText: String,
        activeProfiles: List<FamilyProfile>
    ): List<DecodedIngredient> {
        val cleanRawText = stripCrossContaminationLines(rawText)
        val combinedSearchCorpus = buildString {
            append(cleanRawText)
            append('\n')
            aiIngredients.forEach {
                append(it.raw).append(' ').append(it.canonicalEn).append('\n')
            }
        }

        val detMatches = scanTextDeterministically(combinedSearchCorpus, activeProfiles)
        val merged = aiIngredients.toMutableList()

        for (det in detMatches) {
            val termLower = det.matchedTerm.lowercase()
            val existingIdx = merged.indexOfFirst { item ->
                val rawLower = item.raw.lowercase()
                val enLower = item.canonicalEn.lowercase()
                containsIngredientAlias(rawLower, termLower) ||
                    containsIngredientAlias(enLower, termLower) ||
                    (rawLower.length >= 3 && containsIngredientAlias(termLower, rawLower))
            }

            if (existingIdx >= 0) {
                val current = merged[existingIdx]
                val promotedTier = maxRiskTier(current.tierEnum(), det.riskTier)
                val combinedProfiles = (current.matchedProfiles + det.matchedProfiles).distinct()
                val combinedReason = when {
                    current.reason.isBlank() -> det.reason
                    current.reason.contains(det.reason, ignoreCase = true) -> current.reason
                    det.riskTier == RiskTier.TRIGGER && current.tierEnum() != RiskTier.TRIGGER ->
                        "${det.reason} ${current.reason}".trim()
                    else -> current.reason
                }
                merged[existingIdx] = current.copy(
                    riskTier = promotedTier.name,
                    matchedProfiles = combinedProfiles,
                    reason = combinedReason,
                    sourceEngine = "SAFETY_RULES+AI"
                )
            } else {
                // Avoid duplicate unmatched deterministic entries for the same matched term
                val dupDetIdx = merged.indexOfFirst {
                    it.sourceEngine == "SAFETY_RULES" && it.raw.equals(det.matchedTerm, ignoreCase = true)
                }
                if (dupDetIdx >= 0) {
                    val existingDet = merged[dupDetIdx]
                    merged[dupDetIdx] = existingDet.copy(
                        riskTier = maxRiskTier(existingDet.tierEnum(), det.riskTier).name,
                        matchedProfiles = (existingDet.matchedProfiles + det.matchedProfiles).distinct()
                    )
                } else {
                    merged.add(
                        0,
                        DecodedIngredient(
                            raw = det.matchedTerm,
                            canonicalEn = det.canonicalEn,
                            riskTier = det.riskTier.name,
                            matchedProfiles = det.matchedProfiles,
                            reason = det.reason,
                            sourceEngine = "SAFETY_RULES"
                        )
                    )
                }
            }
        }

        return merged.sortedBy { item ->
            when (item.tierEnum()) {
                RiskTier.TRIGGER -> 0
                RiskTier.CAUTION -> 1
                RiskTier.CLEAR -> 2
            }
        }
    }

    private fun maxRiskTier(a: RiskTier, b: RiskTier): RiskTier {
        if (a == RiskTier.TRIGGER || b == RiskTier.TRIGGER) return RiskTier.TRIGGER
        if (a == RiskTier.CAUTION || b == RiskTier.CAUTION) return RiskTier.CAUTION
        return RiskTier.CLEAR
    }

    private val plantDairyExclusions = mapOf(
        "butter" to listOf(
            "cocoa butter", "shea butter", "mango butter", "peanut butter",
            "almond butter", "cashew butter", "sunflower butter", "apple butter",
            "seed butter", "nut butter", "kokum butter", "cupuacu butter"
        ),
        "milk" to listOf(
            "coconut milk", "almond milk", "oat milk", "soy milk", "soya milk",
            "rice milk", "hemp milk", "cashew milk", "pea milk", "macadamia milk",
            "hazelnut milk", "flax milk"
        ),
        "cream" to listOf(
            "coconut cream", "cream of tartar", "ice cream flavor"
        ),
        "alcohol" to listOf(
            "cetyl alcohol", "cetearyl alcohol", "stearyl alcohol", "behenyl alcohol",
            "arachidyl alcohol", "myristyl alcohol", "lauryl alcohol", "benzyl alcohol",
            "oleyl alcohol", "batyl alcohol", "caprylyl alcohol"
        )
    )

    private fun sanitizeForAlias(textLower: String, aliasLower: String): String {
        val exclusions = plantDairyExclusions[aliasLower] ?: return textLower
        var sanitized = textLower
        for (phrase in exclusions) {
            if (sanitized.contains(phrase)) {
                sanitized = sanitized.replace(phrase, " ")
            }
        }
        return sanitized
    }

    private fun containsIngredientAlias(textLower: String, aliasLower: String): Boolean {
        if (aliasLower.isBlank() || textLower.isBlank()) return false
        val targetText = sanitizeForAlias(textLower, aliasLower)
        val isAsciiWord = aliasLower.all { it.code < 128 && (it.isLetterOrDigit() || it == ' ' || it == '-') }
        return if (!isAsciiWord) {
            targetText.contains(aliasLower)
        } else {
            val escaped = Regex.escape(aliasLower)
            Regex("(?<![a-z0-9])$escaped(?![a-z0-9])").containsMatchIn(targetText)
        }
    }
}
