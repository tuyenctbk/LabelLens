package com.example.update

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallException
import com.google.android.play.core.install.InstallState
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.ActivityResult
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallErrorCode
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class InAppUpdateStatus {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    UPDATE_AVAILABLE,
    DOWNLOADING,
    DOWNLOADED,
    INSTALLING,
    UNAVAILABLE,
    ERROR
}

enum class InAppUpdateAction {
    NONE,
    START_FLEXIBLE,
    START_IMMEDIATE,
    PROMPT_COMPLETE_INSTALL
}

data class InAppUpdatePolicyInput(
    val updateAvailability: Int,
    val installStatus: Int,
    val isFlexibleAllowed: Boolean,
    val isImmediateAllowed: Boolean,
    val updatePriority: Int,
    val stalenessDays: Int?
)

data class InAppUpdateUiState(
    val status: InAppUpdateStatus = InAppUpdateStatus.IDLE,
    val availableVersionCode: Int? = null,
    val updatePriority: Int = 0,
    val stalenessDays: Int? = null,
    val isImmediateRequired: Boolean = false,
    val bytesDownloaded: Long = 0L,
    val totalBytesToDownload: Long = 0L,
    val installErrorCode: Int? = null,
    val lastCheckWasManual: Boolean = false
) {
    val downloadProgressPercent: Int?
        get() {
            if (totalBytesToDownload <= 0L) return null
            return ((bytesDownloaded.coerceAtLeast(0L) * 100L) / totalBytesToDownload)
                .toInt()
                .coerceIn(0, 100)
        }
}

/**
 * Pure-Kotlin decision policy for Google Play In-App Updates.
 * High-priority (>= 4) or stale (>= 7 days) updates prefer IMMEDIATE flow;
 * routine updates use non-intrusive FLEXIBLE background downloads.
 */
object InAppUpdatePolicy {
    const val IMMEDIATE_PRIORITY_THRESHOLD = 4
    const val IMMEDIATE_STALENESS_DAYS = 7

    fun decide(input: InAppUpdatePolicyInput): InAppUpdateAction {
        if (input.installStatus == InstallStatus.DOWNLOADED) {
            return InAppUpdateAction.PROMPT_COMPLETE_INSTALL
        }
        if (input.updateAvailability == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS &&
            input.isImmediateAllowed
        ) {
            return InAppUpdateAction.START_IMMEDIATE
        }
        if (input.updateAvailability == UpdateAvailability.UPDATE_AVAILABLE) {
            val isHighPriority = input.updatePriority >= IMMEDIATE_PRIORITY_THRESHOLD
            val isStale = (input.stalenessDays ?: -1) >= IMMEDIATE_STALENESS_DAYS
            return when {
                (isHighPriority || isStale) && input.isImmediateAllowed -> InAppUpdateAction.START_IMMEDIATE
                input.isFlexibleAllowed -> InAppUpdateAction.START_FLEXIBLE
                input.isImmediateAllowed -> InAppUpdateAction.START_IMMEDIATE
                else -> InAppUpdateAction.NONE
            }
        }
        return InAppUpdateAction.NONE
    }
}

/**
 * Lifecycle-aware controller wrapping Google Play In-App Updates API (`app-update-ktx`).
 * Uses the modern ActivityResultLauncher<IntentSenderRequest> flow and degrades silently
 * when offline or sideloaded.
 */
class InAppUpdateController(context: Context) {

    companion object {
        private const val TAG = "InAppUpdateController"
    }

    private val appUpdateManager: AppUpdateManager? = try {
        AppUpdateManagerFactory.create(context.applicationContext)
    } catch (e: Exception) {
        Log.w(TAG, "Play In-App Update manager unavailable", e)
        null
    }

    private val _uiState = MutableStateFlow(InAppUpdateUiState())
    val uiState: StateFlow<InAppUpdateUiState> = _uiState.asStateFlow()

    private var activeLauncher: ActivityResultLauncher<IntentSenderRequest>? = null
    private var latestAppUpdateInfo: AppUpdateInfo? = null
    private var isListenerRegistered = false
    private var isCheckInFlight = false
    private var hasAutoPromptedThisSession = false

    private val installStateListener = InstallStateUpdatedListener { state ->
        handleInstallState(state)
    }

    fun attach(launcher: ActivityResultLauncher<IntentSenderRequest>) {
        activeLauncher = launcher
        registerListenerIfNeeded()
    }

    fun onStart() {
        registerListenerIfNeeded()
    }

    fun onStop() {
        unregisterListenerIfNeeded()
    }

    fun onDestroy() {
        unregisterListenerIfNeeded()
        activeLauncher = null
    }

    private fun registerListenerIfNeeded() {
        val manager = appUpdateManager ?: return
        if (!isListenerRegistered) {
            try {
                manager.registerListener(installStateListener)
                isListenerRegistered = true
            } catch (e: Exception) {
                Log.w(TAG, "Unable to register install state listener", e)
            }
        }
    }

    private fun unregisterListenerIfNeeded() {
        val manager = appUpdateManager ?: return
        if (isListenerRegistered) {
            try {
                manager.unregisterListener(installStateListener)
            } catch (_: Exception) {
            } finally {
                isListenerRegistered = false
            }
        }
    }

    private fun handleInstallState(state: InstallState) {
        when (state.installStatus()) {
            InstallStatus.PENDING -> {
                _uiState.update {
                    it.copy(
                        status = InAppUpdateStatus.DOWNLOADING,
                        bytesDownloaded = 0L,
                        totalBytesToDownload = state.totalBytesToDownload(),
                        installErrorCode = null
                    )
                }
            }
            InstallStatus.DOWNLOADING -> {
                _uiState.update {
                    it.copy(
                        status = InAppUpdateStatus.DOWNLOADING,
                        bytesDownloaded = state.bytesDownloaded(),
                        totalBytesToDownload = state.totalBytesToDownload(),
                        installErrorCode = null
                    )
                }
            }
            InstallStatus.DOWNLOADED -> {
                _uiState.update {
                    it.copy(
                        status = InAppUpdateStatus.DOWNLOADED,
                        bytesDownloaded = state.totalBytesToDownload(),
                        totalBytesToDownload = state.totalBytesToDownload(),
                        installErrorCode = null
                    )
                }
            }
            InstallStatus.INSTALLING -> {
                _uiState.update {
                    it.copy(
                        status = InAppUpdateStatus.INSTALLING,
                        installErrorCode = null
                    )
                }
            }
            InstallStatus.INSTALLED -> {
                latestAppUpdateInfo = null
                _uiState.update {
                    InAppUpdateUiState(status = InAppUpdateStatus.UP_TO_DATE)
                }
            }
            InstallStatus.FAILED -> {
                _uiState.update {
                    it.copy(
                        status = InAppUpdateStatus.ERROR,
                        installErrorCode = state.installErrorCode()
                    )
                }
            }
            InstallStatus.CANCELED -> {
                _uiState.update { current ->
                    current.copy(
                        status = if (latestAppUpdateInfo != null) {
                            InAppUpdateStatus.UPDATE_AVAILABLE
                        } else {
                            InAppUpdateStatus.IDLE
                        }
                    )
                }
            }
            else -> Unit
        }
    }

    fun checkForUpdates(manual: Boolean = false, autoLaunchFlow: Boolean = true) {
        val manager = appUpdateManager
        if (manager == null) {
            if (manual) {
                _uiState.update {
                    it.copy(status = InAppUpdateStatus.UNAVAILABLE, lastCheckWasManual = true)
                }
            }
            return
        }
        if (isCheckInFlight) return
        isCheckInFlight = true

        if (manual) {
            _uiState.update {
                it.copy(
                    status = InAppUpdateStatus.CHECKING,
                    installErrorCode = null,
                    lastCheckWasManual = true
                )
            }
        }

        try {
            manager.appUpdateInfo
                .addOnSuccessListener { info ->
                    isCheckInFlight = false
                    handleAppUpdateInfo(info, manual = manual, autoLaunchFlow = autoLaunchFlow)
                }
                .addOnFailureListener { error ->
                    isCheckInFlight = false
                    handleCheckFailure(error, manual = manual)
                }
        } catch (e: Exception) {
            isCheckInFlight = false
            handleCheckFailure(e, manual = manual)
        }
    }

    private fun handleAppUpdateInfo(
        info: AppUpdateInfo,
        manual: Boolean,
        autoLaunchFlow: Boolean
    ) {
        latestAppUpdateInfo = info
        val input = InAppUpdatePolicyInput(
            updateAvailability = info.updateAvailability(),
            installStatus = info.installStatus(),
            isFlexibleAllowed = info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE),
            isImmediateAllowed = info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE),
            updatePriority = info.updatePriority(),
            stalenessDays = info.clientVersionStalenessDays()
        )
        val action = InAppUpdatePolicy.decide(input)
        val versionCode = info.availableVersionCode()
        val priority = info.updatePriority()
        val staleness = info.clientVersionStalenessDays()

        when (action) {
            InAppUpdateAction.PROMPT_COMPLETE_INSTALL -> {
                _uiState.update {
                    it.copy(
                        status = InAppUpdateStatus.DOWNLOADED,
                        availableVersionCode = versionCode,
                        updatePriority = priority,
                        stalenessDays = staleness,
                        installErrorCode = null,
                        lastCheckWasManual = manual
                    )
                }
            }
            InAppUpdateAction.START_IMMEDIATE -> {
                _uiState.update {
                    it.copy(
                        status = InAppUpdateStatus.UPDATE_AVAILABLE,
                        availableVersionCode = versionCode,
                        updatePriority = priority,
                        stalenessDays = staleness,
                        isImmediateRequired = true,
                        installErrorCode = null,
                        lastCheckWasManual = manual
                    )
                }
                if (autoLaunchFlow && (manual || !hasAutoPromptedThisSession ||
                        info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS)
                ) {
                    hasAutoPromptedThisSession = true
                    launchFlow(info, AppUpdateType.IMMEDIATE)
                }
            }
            InAppUpdateAction.START_FLEXIBLE -> {
                _uiState.update {
                    it.copy(
                        status = InAppUpdateStatus.UPDATE_AVAILABLE,
                        availableVersionCode = versionCode,
                        updatePriority = priority,
                        stalenessDays = staleness,
                        isImmediateRequired = false,
                        installErrorCode = null,
                        lastCheckWasManual = manual
                    )
                }
                if (autoLaunchFlow && (manual || !hasAutoPromptedThisSession)) {
                    hasAutoPromptedThisSession = true
                    launchFlow(info, AppUpdateType.FLEXIBLE)
                }
            }
            InAppUpdateAction.NONE -> {
                _uiState.update {
                    it.copy(
                        status = if (manual) InAppUpdateStatus.UP_TO_DATE else InAppUpdateStatus.IDLE,
                        availableVersionCode = null,
                        installErrorCode = null,
                        lastCheckWasManual = manual
                    )
                }
            }
        }
    }

    private fun handleCheckFailure(error: Throwable, manual: Boolean) {
        val code = (error as? InstallException)?.errorCode
        val isUnavailableEnv = code == InstallErrorCode.ERROR_APP_NOT_OWNED ||
            code == InstallErrorCode.ERROR_PLAY_STORE_NOT_FOUND ||
            code == InstallErrorCode.ERROR_API_NOT_AVAILABLE ||
            code == InstallErrorCode.ERROR_INTERNAL_ERROR ||
            error.javaClass.name.contains("InstallException")

        Log.d(TAG, "In-app update check failed (manual=$manual, code=$code): ${error.message}")
        if (manual) {
            _uiState.update {
                it.copy(
                    status = if (isUnavailableEnv) InAppUpdateStatus.UNAVAILABLE else InAppUpdateStatus.ERROR,
                    installErrorCode = code,
                    lastCheckWasManual = true
                )
            }
        } else {
            _uiState.update {
                if (it.status == InAppUpdateStatus.CHECKING) {
                    it.copy(status = InAppUpdateStatus.IDLE)
                } else {
                    it
                }
            }
        }
    }

    fun startAvailableUpdate() {
        val info = latestAppUpdateInfo ?: run {
            checkForUpdates(manual = true, autoLaunchFlow = true)
            return
        }
        val updateType = when {
            _uiState.value.isImmediateRequired && info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) -> AppUpdateType.IMMEDIATE
            info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) -> AppUpdateType.FLEXIBLE
            info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) -> AppUpdateType.IMMEDIATE
            else -> {
                _uiState.update { it.copy(status = InAppUpdateStatus.UNAVAILABLE) }
                return
            }
        }
        launchFlow(info, updateType)
    }

    fun resumeStalledUpdateIfNeeded() {
        val manager = appUpdateManager ?: return
        try {
            manager.appUpdateInfo.addOnSuccessListener { info ->
                latestAppUpdateInfo = info
                when {
                    info.installStatus() == InstallStatus.DOWNLOADED -> {
                        _uiState.update {
                            it.copy(
                                status = InAppUpdateStatus.DOWNLOADED,
                                availableVersionCode = info.availableVersionCode()
                            )
                        }
                    }
                    info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS &&
                        info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) -> {
                        _uiState.update {
                            it.copy(
                                status = InAppUpdateStatus.UPDATE_AVAILABLE,
                                availableVersionCode = info.availableVersionCode(),
                                isImmediateRequired = true
                            )
                        }
                        launchFlow(info, AppUpdateType.IMMEDIATE)
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun launchFlow(info: AppUpdateInfo, @AppUpdateType updateType: Int) {
        val manager = appUpdateManager ?: return
        val launcher = activeLauncher ?: return
        try {
            val options = AppUpdateOptions.newBuilder(updateType).build()
            val started = manager.startUpdateFlowForResult(info, launcher, options)
            if (!started) {
                _uiState.update {
                    it.copy(status = InAppUpdateStatus.UPDATE_AVAILABLE)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to launch Play update flow", e)
            _uiState.update {
                it.copy(status = InAppUpdateStatus.ERROR)
            }
        }
    }

    fun handleActivityResult(resultCode: Int) {
        when (resultCode) {
            Activity.RESULT_OK -> {
                _uiState.update { current ->
                    if (current.status == InAppUpdateStatus.DOWNLOADED ||
                        current.status == InAppUpdateStatus.INSTALLING
                    ) {
                        current
                    } else {
                        current.copy(status = InAppUpdateStatus.DOWNLOADING)
                    }
                }
            }
            Activity.RESULT_CANCELED -> {
                _uiState.update { current ->
                    current.copy(
                        status = if (latestAppUpdateInfo != null && !current.isImmediateRequired) {
                            InAppUpdateStatus.UPDATE_AVAILABLE
                        } else {
                            InAppUpdateStatus.IDLE
                        }
                    )
                }
            }
            ActivityResult.RESULT_IN_APP_UPDATE_FAILED -> {
                _uiState.update {
                    it.copy(status = InAppUpdateStatus.ERROR)
                }
            }
        }
    }

    fun completeUpdate() {
        val manager = appUpdateManager ?: return
        try {
            _uiState.update { it.copy(status = InAppUpdateStatus.INSTALLING) }
            manager.completeUpdate()
        } catch (e: Exception) {
            Log.w(TAG, "Unable to complete downloaded Play update", e)
            _uiState.update { it.copy(status = InAppUpdateStatus.ERROR) }
        }
    }

    fun dismissBanner() {
        _uiState.update { current ->
            if (current.status == InAppUpdateStatus.DOWNLOADED || current.status == InAppUpdateStatus.UPDATE_AVAILABLE) {
                current.copy(status = InAppUpdateStatus.IDLE)
            } else {
                current
            }
        }
    }
}
