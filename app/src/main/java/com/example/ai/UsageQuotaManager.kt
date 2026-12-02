package com.example.ai

import android.content.Context
import android.util.Log
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val TAG = "UsageQuotaManager"
private const val PREFS_QUOTA = "labellens_quota_mirror"
private const val PREFS_BYOK = "labellens_byok_local"
private const val KEY_BYOK_API_KEY = "user_gemini_api_key"

data class UsageQuotaSnapshot(
    val dateIso: String,
    val visionUsed: Int = 0,
    val chatUsed: Int = 0,
    val searchUsed: Int = 0,
    val bonusGraceCredits: Int = 0,
    val graceClaimed: Boolean = false,
    val ecoLiteMode: Boolean = false,
    val fallbackCascadeCount: Int = 0,
    val hasByokKey: Boolean = false
) {
    fun usedFor(feature: AiFeature): Int = when (feature) {
        AiFeature.VISION -> visionUsed
        AiFeature.CHAT -> chatUsed
        AiFeature.SEARCH -> searchUsed
    }

    fun effectiveLimit(feature: AiFeature): Int =
        feature.dailyBaseLimit + bonusGraceCredits

    fun remainingFor(feature: AiFeature): Int =
        (effectiveLimit(feature) - usedFor(feature)).coerceAtLeast(0)

    fun usageRatio(feature: AiFeature): Float {
        val lim = effectiveLimit(feature).coerceAtLeast(1)
        return (usedFor(feature).toFloat() / lim.toFloat()).coerceIn(0f, 1.5f)
    }

    fun isExhausted(feature: AiFeature): Boolean =
        !hasByokKey && remainingFor(feature) <= 0

    fun isSoftNudgeActive(feature: AiFeature): Boolean =
        !hasByokKey && !isExhausted(feature) && usageRatio(feature) >= AiModelConfig.SOFT_NUDGE_RATIO

    fun shouldAutoUseEcoLite(feature: AiFeature): Boolean =
        !hasByokKey && (ecoLiteMode || usageRatio(feature) >= AiModelConfig.SOFT_NUDGE_RATIO)

    val anySoftNudgeFeature: AiFeature?
        get() = listOf(AiFeature.VISION, AiFeature.SEARCH, AiFeature.CHAT)
            .firstOrNull { isSoftNudgeActive(it) }

    val totalInteractionsToday: Int
        get() = visionUsed + chatUsed + searchUsed
}

/**
 * Hybrid Quota Ledger:
 * - Firestore source of truth: /users/{userId}/usageQuota/daily
 * - SharedPreferences local mirror for instant zero-latency cold-start badges
 * - Automatic midnight rollover preserving user preferences (ecoLiteMode)
 * - Atomic deduct-with-refund so network timeouts never burn free credits
 * - Strict on-device-only BYOK key storage (never synced to Firestore)
 */
class UsageQuotaManager(
    context: Context,
    private val db: FirebaseFirestore?,
    private val userId: String
) {
    private val mirrorPrefs = context.getSharedPreferences("${PREFS_QUOTA}_$userId", Context.MODE_PRIVATE)
    private val byokPrefs = context.getSharedPreferences(PREFS_BYOK, Context.MODE_PRIVATE)

    private val _snapshot = MutableStateFlow(loadLocalMirror())
    val snapshot: StateFlow<UsageQuotaSnapshot> = _snapshot.asStateFlow()

    private var listener: ListenerRegistration? = null
    private var cloudDocExists = false

    private val quotaDocRef
        get() = db?.collection("users")?.document(userId)?.collection("usageQuota")?.document("daily")

    init {
        startObservingCloudLedger()
    }

    private fun startObservingCloudLedger() {
        val docRef = quotaDocRef ?: return
        listener = docRef.addSnapshotListener { doc, error ->
            if (error != null) {
                Log.w(TAG, "Quota listener fallback to local mirror: ${error.message}")
                return@addSnapshotListener
            }
            val today = todayDateIso()
            val hasByok = !getByokApiKey().isNullOrBlank()
            if (doc != null && doc.exists()) {
                cloudDocExists = true
                val cloudSnap = UsageQuotaSnapshot(
                    dateIso = doc.getString("dateIso") ?: today,
                    visionUsed = (doc.getLong("visionUsed") ?: 0L).toInt().coerceAtLeast(0),
                    chatUsed = (doc.getLong("chatUsed") ?: 0L).toInt().coerceAtLeast(0),
                    searchUsed = (doc.getLong("searchUsed") ?: 0L).toInt().coerceAtLeast(0),
                    bonusGraceCredits = (doc.getLong("bonusGraceCredits") ?: 0L).toInt().coerceIn(0, 10),
                    graceClaimed = doc.getBoolean("graceClaimed") ?: false,
                    ecoLiteMode = doc.getBoolean("ecoLiteMode") ?: false,
                    fallbackCascadeCount = (doc.getLong("fallbackCascadeCount") ?: 0L).toInt().coerceAtLeast(0),
                    hasByokKey = hasByok
                )
                val rolled = rolloverIfNeeded(cloudSnap, today)
                _snapshot.value = rolled
                saveLocalMirror(rolled)
                if (rolled.dateIso != cloudSnap.dateIso) {
                    syncSnapshotToCloud(rolled)
                }
            } else {
                cloudDocExists = false
                val localRolled = rolloverIfNeeded(_snapshot.value.copy(hasByokKey = hasByok), today)
                _snapshot.value = localRolled
                saveLocalMirror(localRolled)
            }
        }
    }

    fun stop() {
        listener?.remove()
        listener = null
    }

    fun getByokApiKey(): String? =
        byokPrefs.getString(KEY_BYOK_API_KEY, null)?.trim()?.takeIf { it.isNotBlank() }

    fun saveByokApiKey(apiKey: String) {
        val clean = apiKey.trim()
        byokPrefs.edit().putString(KEY_BYOK_API_KEY, clean).apply()
        val updated = _snapshot.value.copy(hasByokKey = clean.isNotBlank())
        _snapshot.value = updated
        saveLocalMirror(updated)
    }

    fun clearByokApiKey() {
        byokPrefs.edit().remove(KEY_BYOK_API_KEY).apply()
        val updated = _snapshot.value.copy(hasByokKey = false)
        _snapshot.value = updated
        saveLocalMirror(updated)
    }

    /**
     * Checks and optimistically deducts 1 credit for [feature].
     * Always permits when BYOK key is configured (0 dev cost).
     */
    @Synchronized
    fun tryConsumeCredit(feature: AiFeature): Boolean {
        val today = todayDateIso()
        val current = rolloverIfNeeded(_snapshot.value.copy(hasByokKey = !getByokApiKey().isNullOrBlank()), today)
        if (current.hasByokKey) {
            _snapshot.value = current
            return true
        }
        if (current.isExhausted(feature)) {
            _snapshot.value = current
            return false
        }
        val next = applyDelta(current, feature, +1)
        _snapshot.value = next
        saveLocalMirror(next)
        syncSnapshotToCloud(next)
        return true
    }

    /**
     * Atomic refund so network timeouts or AI errors never burn a user's free allowance.
     */
    @Synchronized
    fun refundCredit(feature: AiFeature) {
        val current = _snapshot.value
        if (current.hasByokKey) return
        val next = applyDelta(current, feature, -1)
        _snapshot.value = next
        saveLocalMirror(next)
        syncSnapshotToCloud(next)
    }

    @Synchronized
    fun claimGraceCredits(): Boolean {
        val today = todayDateIso()
        val current = rolloverIfNeeded(_snapshot.value, today)
        if (current.graceClaimed) return false
        val next = current.copy(
            bonusGraceCredits = (current.bonusGraceCredits + AiModelConfig.GRACE_CREDITS_BONUS).coerceAtMost(10),
            graceClaimed = true
        )
        _snapshot.value = next
        saveLocalMirror(next)
        syncSnapshotToCloud(next)
        return true
    }

    @Synchronized
    fun setEcoLiteMode(enabled: Boolean) {
        val today = todayDateIso()
        val current = rolloverIfNeeded(_snapshot.value, today)
        val next = current.copy(ecoLiteMode = enabled)
        _snapshot.value = next
        saveLocalMirror(next)
        syncSnapshotToCloud(next)
    }

    @Synchronized
    fun recordFallbackCascade() {
        val today = todayDateIso()
        val current = rolloverIfNeeded(_snapshot.value, today)
        val next = current.copy(fallbackCascadeCount = (current.fallbackCascadeCount + 1).coerceAtMost(500))
        _snapshot.value = next
        saveLocalMirror(next)
        syncSnapshotToCloud(next)
    }

    private fun syncSnapshotToCloud(snap: UsageQuotaSnapshot) {
        val docRef = quotaDocRef ?: return
        val payload = hashMapOf<String, Any>(
            "userId" to userId,
            "dateIso" to snap.dateIso,
            "visionUsed" to snap.visionUsed,
            "chatUsed" to snap.chatUsed,
            "searchUsed" to snap.searchUsed,
            "bonusGraceCredits" to snap.bonusGraceCredits,
            "graceClaimed" to snap.graceClaimed,
            "ecoLiteMode" to snap.ecoLiteMode,
            "fallbackCascadeCount" to snap.fallbackCascadeCount,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (cloudDocExists) {
            val updateFields = payload.toMutableMap().apply { remove("userId") }
            docRef.update(updateFields).addOnFailureListener { err ->
                // Fallback to create if doc was deleted or hadn't been synced yet
                payload["createdAt"] = FieldValue.serverTimestamp()
                docRef.set(payload).addOnSuccessListener { cloudDocExists = true }
                    .addOnFailureListener { Log.w(TAG, "Quota sync deferred: ${err.message}") }
            }
        } else {
            payload["createdAt"] = FieldValue.serverTimestamp()
            docRef.set(payload)
                .addOnSuccessListener { cloudDocExists = true }
                .addOnFailureListener { Log.w(TAG, "Quota create deferred: ${it.message}") }
        }
    }

    private fun loadLocalMirror(): UsageQuotaSnapshot {
        val today = todayDateIso()
        val stored = UsageQuotaSnapshot(
            dateIso = mirrorPrefs.getString("dateIso", today) ?: today,
            visionUsed = mirrorPrefs.getInt("visionUsed", 0),
            chatUsed = mirrorPrefs.getInt("chatUsed", 0),
            searchUsed = mirrorPrefs.getInt("searchUsed", 0),
            bonusGraceCredits = mirrorPrefs.getInt("bonusGraceCredits", 0),
            graceClaimed = mirrorPrefs.getBoolean("graceClaimed", false),
            ecoLiteMode = mirrorPrefs.getBoolean("ecoLiteMode", false),
            fallbackCascadeCount = mirrorPrefs.getInt("fallbackCascadeCount", 0),
            hasByokKey = !getByokApiKey().isNullOrBlank()
        )
        return rolloverIfNeeded(stored, today)
    }

    private fun saveLocalMirror(snap: UsageQuotaSnapshot) {
        mirrorPrefs.edit()
            .putString("dateIso", snap.dateIso)
            .putInt("visionUsed", snap.visionUsed)
            .putInt("chatUsed", snap.chatUsed)
            .putInt("searchUsed", snap.searchUsed)
            .putInt("bonusGraceCredits", snap.bonusGraceCredits)
            .putBoolean("graceClaimed", snap.graceClaimed)
            .putBoolean("ecoLiteMode", snap.ecoLiteMode)
            .putInt("fallbackCascadeCount", snap.fallbackCascadeCount)
            .apply()
    }

    companion object {
        fun todayDateIso(nowMillis: Long = System.currentTimeMillis()): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            return fmt.format(Date(nowMillis))
        }

        /**
         * Resets daily usage counters and graceClaimed on a new calendar day while
         * strictly preserving user preferences like ecoLiteMode and BYOK status.
         */
        fun rolloverIfNeeded(snapshot: UsageQuotaSnapshot, todayIso: String): UsageQuotaSnapshot {
            if (snapshot.dateIso == todayIso) return snapshot
            return snapshot.copy(
                dateIso = todayIso,
                visionUsed = 0,
                chatUsed = 0,
                searchUsed = 0,
                bonusGraceCredits = 0,
                graceClaimed = false,
                fallbackCascadeCount = 0
            )
        }

        fun applyDelta(snapshot: UsageQuotaSnapshot, feature: AiFeature, delta: Int): UsageQuotaSnapshot {
            return when (feature) {
                AiFeature.VISION -> snapshot.copy(visionUsed = (snapshot.visionUsed + delta).coerceIn(0, 500))
                AiFeature.CHAT -> snapshot.copy(chatUsed = (snapshot.chatUsed + delta).coerceIn(0, 500))
                AiFeature.SEARCH -> snapshot.copy(searchUsed = (snapshot.searchUsed + delta).coerceIn(0, 500))
            }
        }

        fun formatTimeUntilMidnight(nowMillis: Long = System.currentTimeMillis()): String {
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowMillis
                add(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val diffMin = ((cal.timeInMillis - nowMillis) / 60_000L).coerceAtLeast(1L)
            val hours = diffMin / 60L
            val mins = diffMin % 60L
            return if (hours > 0) "${hours}h ${mins}m" else "${mins}m"
        }
    }
}
