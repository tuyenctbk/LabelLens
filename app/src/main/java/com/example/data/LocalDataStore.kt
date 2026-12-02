package com.example.data

import android.content.Context
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.UUID

/**
 * Local-first persistent JSON store backed by SharedPreferences.
 * Powers Offline / Local Guest Mode seamlessly when the user skips Google Sign-In
 * or runs on a device without Firebase configured.
 */
class LocalDataStore(context: Context, userId: String) {

    private val prefs = context.applicationContext.getSharedPreferences(
        "labellens_local_store_$userId",
        Context.MODE_PRIVATE
    )

    private val _profiles = MutableStateFlow(loadProfiles())
    val profiles: Flow<List<FamilyProfile>> = _profiles.asStateFlow()

    private val _shelf = MutableStateFlow(loadShelf())
    val shelf: Flow<List<ShelfProduct>> = _shelf.asStateFlow()

    private val _scans = MutableStateFlow(loadScans())
    val scans: Flow<List<ScanRecord>> = _scans.asStateFlow()

    @Synchronized
    fun saveProfile(userId: String, profile: FamilyProfile) {
        val now = Timestamp.now()
        val list = _profiles.value.toMutableList()
        val clean = profile.copy(
            id = profile.id.ifBlank { "local_p_${UUID.randomUUID().toString().take(8)}" },
            userId = userId,
            name = profile.name.trim().take(40),
            roleTag = profile.roleTag.trim().ifBlank { "Adult" }.take(30),
            allergens = profile.allergens.distinct().take(30),
            dietaryRules = profile.dietaryRules.distinct().take(20),
            skincareRules = profile.skincareRules.distinct().take(20),
            customKeywords = profile.customKeywords.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(30),
            createdAt = profile.createdAt ?: now,
            updatedAt = now
        )
        val idx = list.indexOfFirst { it.id == clean.id }
        if (idx >= 0) list[idx] = clean else list.add(clean)
        persistProfiles(list)
        _profiles.value = list
    }

    @Synchronized
    fun toggleProfileActive(profileId: String, active: Boolean) {
        val list = _profiles.value.map {
            if (it.id == profileId) it.copy(active = active, updatedAt = Timestamp.now()) else it
        }
        persistProfiles(list)
        _profiles.value = list
    }

    @Synchronized
    fun deleteProfile(profileId: String) {
        val list = _profiles.value.filterNot { it.id == profileId }
        persistProfiles(list)
        _profiles.value = list
    }

    @Synchronized
    fun saveShelfProduct(userId: String, product: ShelfProduct) {
        val now = Timestamp.now()
        val list = _shelf.value.toMutableList()
        val clean = product.copy(
            id = product.id.ifBlank { "local_s_${UUID.randomUUID().toString().take(8)}" },
            userId = userId,
            productName = product.productName.trim().take(100),
            brand = product.brand.trim().take(80),
            stepCategory = StepCategory.fromRaw(product.stepCategory).name,
            routineTime = RoutineTime.fromRaw(product.routineTime).name,
            activeKeys = product.activeKeys.map { it.trim().uppercase() }.filter { it.isNotBlank() }.distinct().take(20),
            notes = product.notes.trim().take(300),
            createdAt = product.createdAt ?: now,
            updatedAt = now
        )
        val idx = list.indexOfFirst { it.id == clean.id }
        if (idx >= 0) list[idx] = clean else list.add(0, clean)
        persistShelf(list)
        _shelf.value = list
    }

    @Synchronized
    fun deleteShelfProduct(productId: String) {
        val list = _shelf.value.filterNot { it.id == productId }
        persistShelf(list)
        _shelf.value = list
    }

    @Synchronized
    fun saveScanRecord(userId: String, scan: ScanRecord): String {
        val now = Timestamp.now()
        val id = scan.id.ifBlank { "local_scan_${UUID.randomUUID().toString().take(8)}" }
        val clean = scan.copy(
            id = id,
            userId = userId,
            productName = scan.productName.trim().ifBlank { "Decoded Label" }.take(120),
            category = scan.categoryEnum().name,
            detectedLanguage = scan.detectedLanguage.trim().ifBlank { "English" }.take(40),
            overallTier = scan.tierEnum().name,
            plainEnglishSummary = scan.plainEnglishSummary.trim().ifBlank { "Decoded successfully." }.take(1500),
            rawExtractedText = scan.rawExtractedText.take(6000),
            crossContaminationWarning = scan.crossContaminationWarning.take(500),
            checkedProfileNames = scan.checkedProfileNames.take(20),
            flaggedCount = scan.flaggedCount.coerceIn(0L, 200L),
            cautionCount = scan.cautionCount.coerceIn(0L, 200L),
            conflictWarnings = scan.conflictWarnings.take(20),
            ingredients = scan.ingredients.take(120),
            createdAt = scan.createdAt ?: now,
            updatedAt = now
        )
        val list = listOf(clean) + _scans.value.filterNot { it.id == id }
        val bounded = list.take(80)
        persistScans(bounded)
        _scans.value = bounded
        return id
    }

    @Synchronized
    fun toggleScanFavorite(scanId: String, favorite: Boolean) {
        val list = _scans.value.map {
            if (it.id == scanId) it.copy(favorite = favorite, updatedAt = Timestamp.now()) else it
        }
        persistScans(list)
        _scans.value = list
    }

    @Synchronized
    fun renameScanRecord(scanId: String, newName: String) {
        val trimmed = newName.trim().take(120)
        if (trimmed.isEmpty()) return
        val list = _scans.value.map {
            if (it.id == scanId) it.copy(productName = trimmed, updatedAt = Timestamp.now()) else it
        }
        persistScans(list)
        _scans.value = list
    }

    @Synchronized
    fun deleteScanRecord(scanId: String) {
        val list = _scans.value.filterNot { it.id == scanId }
        persistScans(list)
        _scans.value = list
    }

    // ---- Serialization Helpers ----

    private fun loadProfiles(): List<FamilyProfile> = runCatching {
        val arr = JSONArray(prefs.getString(KEY_PROFILES, "[]") ?: "[]")
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    FamilyProfile(
                        id = o.optString("id"),
                        userId = o.optString("userId"),
                        name = o.optString("name"),
                        roleTag = o.optString("roleTag", "Adult"),
                        active = o.optBoolean("active", true),
                        allergens = o.optJSONArray("allergens").toStringList(),
                        dietaryRules = o.optJSONArray("dietaryRules").toStringList(),
                        skincareRules = o.optJSONArray("skincareRules").toStringList(),
                        customKeywords = o.optJSONArray("customKeywords").toStringList(),
                        severeAllergyAcknowledged = o.optBoolean("severeAllergyAcknowledged", false),
                        createdAt = o.optLong("createdAtMs", 0L).toTimestampOrNull(),
                        updatedAt = o.optLong("updatedAtMs", 0L).toTimestampOrNull()
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun persistProfiles(list: List<FamilyProfile>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("userId", p.userId)
                    .put("name", p.name)
                    .put("roleTag", p.roleTag)
                    .put("active", p.active)
                    .put("allergens", JSONArray(p.allergens))
                    .put("dietaryRules", JSONArray(p.dietaryRules))
                    .put("skincareRules", JSONArray(p.skincareRules))
                    .put("customKeywords", JSONArray(p.customKeywords))
                    .put("severeAllergyAcknowledged", p.severeAllergyAcknowledged)
                    .put("createdAtMs", p.createdAt?.toDate()?.time ?: System.currentTimeMillis())
                    .put("updatedAtMs", p.updatedAt?.toDate()?.time ?: System.currentTimeMillis())
            )
        }
        prefs.edit().putString(KEY_PROFILES, arr.toString()).apply()
    }

    private fun loadShelf(): List<ShelfProduct> = runCatching {
        val arr = JSONArray(prefs.getString(KEY_SHELF, "[]") ?: "[]")
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    ShelfProduct(
                        id = o.optString("id"),
                        userId = o.optString("userId"),
                        productName = o.optString("productName"),
                        brand = o.optString("brand"),
                        stepCategory = o.optString("stepCategory", StepCategory.SERUM.name),
                        routineTime = o.optString("routineTime", RoutineTime.PM.name),
                        activeKeys = o.optJSONArray("activeKeys").toStringList(),
                        notes = o.optString("notes"),
                        createdAt = o.optLong("createdAtMs", 0L).toTimestampOrNull(),
                        updatedAt = o.optLong("updatedAtMs", 0L).toTimestampOrNull()
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun persistShelf(list: List<ShelfProduct>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("userId", s.userId)
                    .put("productName", s.productName)
                    .put("brand", s.brand)
                    .put("stepCategory", s.stepCategory)
                    .put("routineTime", s.routineTime)
                    .put("activeKeys", JSONArray(s.activeKeys))
                    .put("notes", s.notes)
                    .put("createdAtMs", s.createdAt?.toDate()?.time ?: System.currentTimeMillis())
                    .put("updatedAtMs", s.updatedAt?.toDate()?.time ?: System.currentTimeMillis())
            )
        }
        prefs.edit().putString(KEY_SHELF, arr.toString()).apply()
    }

    private fun loadScans(): List<ScanRecord> = runCatching {
        val arr = JSONArray(prefs.getString(KEY_SCANS, "[]") ?: "[]")
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val ingArr = o.optJSONArray("ingredients")
                val ingMaps = buildList {
                    if (ingArr != null) {
                        for (j in 0 until ingArr.length()) {
                            val io = ingArr.optJSONObject(j) ?: continue
                            add(
                                DecodedIngredient(
                                    raw = io.optString("raw"),
                                    canonicalEn = io.optString("canonicalEn"),
                                    riskTier = io.optString("riskTier", RiskTier.CLEAR.name),
                                    matchedProfiles = io.optJSONArray("matchedProfiles").toStringList(),
                                    reason = io.optString("reason"),
                                    sourceEngine = io.optString("sourceEngine", "OFFLINE_SAFETY_RULES")
                                ).toFirestoreMap()
                            )
                        }
                    }
                }
                add(
                    ScanRecord(
                        id = o.optString("id"),
                        userId = o.optString("userId"),
                        productName = o.optString("productName"),
                        category = o.optString("category", ProductCategory.FOOD.name),
                        detectedLanguage = o.optString("detectedLanguage", "English"),
                        overallTier = o.optString("overallTier", RiskTier.CLEAR.name),
                        plainEnglishSummary = o.optString("plainEnglishSummary"),
                        rawExtractedText = o.optString("rawExtractedText"),
                        crossContaminationWarning = o.optString("crossContaminationWarning"),
                        checkedProfileNames = o.optJSONArray("checkedProfileNames").toStringList(),
                        flaggedCount = o.optLong("flaggedCount", 0L),
                        cautionCount = o.optLong("cautionCount", 0L),
                        conflictWarnings = o.optJSONArray("conflictWarnings").toStringList(),
                        ingredients = ingMaps,
                        favorite = o.optBoolean("favorite", false),
                        createdAt = o.optLong("createdAtMs", 0L).toTimestampOrNull(),
                        updatedAt = o.optLong("updatedAtMs", 0L).toTimestampOrNull()
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun persistScans(list: List<ScanRecord>) {
        val arr = JSONArray()
        list.forEach { r ->
            val ingArr = JSONArray()
            r.decodedIngredients().forEach { ing ->
                ingArr.put(
                    JSONObject()
                        .put("raw", ing.raw)
                        .put("canonicalEn", ing.canonicalEn)
                        .put("riskTier", ing.riskTier)
                        .put("matchedProfiles", JSONArray(ing.matchedProfiles))
                        .put("reason", ing.reason)
                        .put("sourceEngine", ing.sourceEngine)
                )
            }
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("userId", r.userId)
                    .put("productName", r.productName)
                    .put("category", r.category)
                    .put("detectedLanguage", r.detectedLanguage)
                    .put("overallTier", r.overallTier)
                    .put("plainEnglishSummary", r.plainEnglishSummary)
                    .put("rawExtractedText", r.rawExtractedText)
                    .put("crossContaminationWarning", r.crossContaminationWarning)
                    .put("checkedProfileNames", JSONArray(r.checkedProfileNames))
                    .put("flaggedCount", r.flaggedCount)
                    .put("cautionCount", r.cautionCount)
                    .put("conflictWarnings", JSONArray(r.conflictWarnings))
                    .put("ingredients", ingArr)
                    .put("favorite", r.favorite)
                    .put("createdAtMs", r.createdAt?.toDate()?.time ?: System.currentTimeMillis())
                    .put("updatedAtMs", r.updatedAt?.toDate()?.time ?: System.currentTimeMillis())
            )
        }
        prefs.edit().putString(KEY_SCANS, arr.toString()).apply()
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (i in 0 until length()) {
                val s = optString(i, "")
                if (s.isNotBlank()) add(s)
            }
        }
    }

    private fun Long.toTimestampOrNull(): Timestamp? =
        if (this > 0L) Timestamp(Date(this)) else null

    companion object {
        const val LOCAL_GUEST_UID = "local_offline_user"
        private const val KEY_PROFILES = "profiles_json"
        private const val KEY_SHELF = "shelf_json"
        private const val KEY_SCANS = "scans_json"
    }
}
