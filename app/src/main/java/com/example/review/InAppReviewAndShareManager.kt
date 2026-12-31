package com.example.review

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.google.android.play.core.review.ReviewManagerFactory
import com.example.R

data class InAppReviewState(
    val launchCount: Int = 0,
    val firstInstallMs: Long = 0L,
    val positiveActionsCompleted: Int = 0,
    val hasRequestedReview: Boolean = false,
    val lastReviewRequestMs: Long = 0L
)

/**
 * Pure-Kotlin, local-first policy for Google Play In-App Review prompts.
 * No review gating, no incentives, and never prompts during onboarding,
 * right after an ad, or after an error/crash.
 */
object InAppReviewPolicy {
    const val MIN_LAUNCH_COUNT = 4
    const val MIN_DAYS_SINCE_INSTALL = 3L
    const val MIN_POSITIVE_ACTIONS = 3
    const val COOLDOWN_DAYS = 60L
    const val MS_PER_DAY = 86_400_000L

    fun shouldRequestReview(
        state: InAppReviewState,
        nowMs: Long,
        isOnboarding: Boolean = false,
        recentAdShown: Boolean = false,
        recentError: Boolean = false
    ): Boolean {
        if (isOnboarding || recentAdShown || recentError) return false
        if (state.launchCount < MIN_LAUNCH_COUNT) return false
        if (state.firstInstallMs <= 0L) return false
        if ((nowMs - state.firstInstallMs) < MIN_DAYS_SINCE_INSTALL * MS_PER_DAY) return false
        if (state.positiveActionsCompleted < MIN_POSITIVE_ACTIONS) return false
        if (state.hasRequestedReview &&
            (nowMs - state.lastReviewRequestMs) < COOLDOWN_DAYS * MS_PER_DAY
        ) {
            return false
        }
        return true
    }
}

/**
 * Handles Google Play In-App Review API (`review-ktx`), manual Play Store
 * rating link (`market://details?id=...`), and native Android Sharesheet sharing
 * (`Intent.ACTION_SEND` + `Intent.createChooser`) using localized resources.
 */
class InAppReviewAndShareManager(context: Context) {

    companion object {
        private const val TAG = "InAppReviewShare"
        private const val PREFS_NAME = "in_app_review_share_prefs"
        private const val KEY_LAUNCH_COUNT = "launch_count"
        private const val KEY_FIRST_INSTALL_MS = "first_install_ms"
        private const val KEY_POSITIVE_ACTIONS = "positive_actions"
        private const val KEY_HAS_REQUESTED_REVIEW = "has_requested_review"
        private const val KEY_LAST_REVIEW_REQUEST_MS = "last_review_request_ms"
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun readState(): InAppReviewState = InAppReviewState(
        launchCount = prefs.getInt(KEY_LAUNCH_COUNT, 0),
        firstInstallMs = prefs.getLong(KEY_FIRST_INSTALL_MS, 0L),
        positiveActionsCompleted = prefs.getInt(KEY_POSITIVE_ACTIONS, 0),
        hasRequestedReview = prefs.getBoolean(KEY_HAS_REQUESTED_REVIEW, false),
        lastReviewRequestMs = prefs.getLong(KEY_LAST_REVIEW_REQUEST_MS, 0L)
    )

    fun recordAppLaunch(nowMs: Long = System.currentTimeMillis()): InAppReviewState {
        val current = readState()
        val firstInstall = if (current.firstInstallMs > 0L) current.firstInstallMs else nowMs
        val updated = current.copy(
            launchCount = current.launchCount + 1,
            firstInstallMs = firstInstall
        )
        prefs.edit()
            .putInt(KEY_LAUNCH_COUNT, updated.launchCount)
            .putLong(KEY_FIRST_INSTALL_MS, updated.firstInstallMs)
            .apply()
        return updated
    }

    fun recordPositiveAction(
        activity: Activity,
        isOnboarding: Boolean = false,
        recentAdShown: Boolean = false,
        recentError: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val current = readState()
        val updated = current.copy(positiveActionsCompleted = current.positiveActionsCompleted + 1)
        prefs.edit()
            .putInt(KEY_POSITIVE_ACTIONS, updated.positiveActionsCompleted)
            .apply()

        if (InAppReviewPolicy.shouldRequestReview(
                state = updated,
                nowMs = nowMs,
                isOnboarding = isOnboarding,
                recentAdShown = recentAdShown,
                recentError = recentError
            )
        ) {
            launchInAppReviewFlow(activity, nowMs)
        }
    }

    private fun launchInAppReviewFlow(activity: Activity, nowMs: Long) {
        try {
            val manager = ReviewManagerFactory.create(activity)
            manager.requestReviewFlow().addOnCompleteListener { request ->
                if (request.isSuccessful) {
                    val reviewInfo = request.result
                    manager.launchReviewFlow(activity, reviewInfo).addOnCompleteListener {
                        prefs.edit()
                            .putBoolean(KEY_HAS_REQUESTED_REVIEW, true)
                            .putLong(KEY_LAST_REVIEW_REQUEST_MS, nowMs)
                            .apply()
                    }
                } else {
                    Log.d(TAG, "Play In-App Review flow unavailable: ${request.exception?.message}")
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Unable to launch Play In-App Review flow: ${e.message}")
        }
    }

    /**
     * Manual "Rate this app" action for Settings / About.
     * Opens Google Play directly instead of calling `launchReviewFlow()`.
     */
    fun openPlayStoreForManualRating(context: Context) {
        val pkg = context.packageName
        val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val webIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://play.google.com/store/apps/details?id=$pkg")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(marketIntent)
        } catch (_: Exception) {
            try {
                context.startActivity(webIntent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to open Play Store listing: ${e.message}")
            }
        }
    }

    /**
     * Native Android Sharesheet for sharing the app link.
     */
    fun shareApp(context: Context) {
        val appName = context.applicationInfo.loadLabel(context.packageManager).toString()
        val playUrl = "https://play.google.com/store/apps/details?id=${context.packageName}"
        val message = context.getString(R.string.in_app_share_message, appName, playUrl)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
        }
        val chooser = Intent.createChooser(
            sendIntent,
            context.getString(R.string.in_app_share_chooser_title)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    /**
     * Native Android Sharesheet for sharing a specific user result with Play Store link appended.
     */
    fun shareResult(context: Context, resultText: String) {
        val appName = context.applicationInfo.loadLabel(context.packageManager).toString()
        val playUrl = "https://play.google.com/store/apps/details?id=${context.packageName}"
        val message = context.getString(R.string.in_app_share_result_message, resultText, appName, playUrl)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
        }
        val chooser = Intent.createChooser(
            sendIntent,
            context.getString(R.string.in_app_share_chooser_title)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
