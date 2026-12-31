package com.example.update

import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InAppUpdateCoordinatorTest {

    @Test
    fun decide_promptsCompleteInstallWhenAlreadyDownloaded() {
        val action = InAppUpdatePolicy.decide(
            InAppUpdatePolicyInput(
                updateAvailability = UpdateAvailability.UPDATE_AVAILABLE,
                installStatus = InstallStatus.DOWNLOADED,
                isFlexibleAllowed = true,
                isImmediateAllowed = true,
                updatePriority = 0,
                stalenessDays = 0
            )
        )
        assertEquals(InAppUpdateAction.PROMPT_COMPLETE_INSTALL, action)
    }

    @Test
    fun decide_resumesImmediateWhenDeveloperTriggeredUpdateInProgress() {
        val action = InAppUpdatePolicy.decide(
            InAppUpdatePolicyInput(
                updateAvailability = UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS,
                installStatus = InstallStatus.UNKNOWN,
                isFlexibleAllowed = true,
                isImmediateAllowed = true,
                updatePriority = 0,
                stalenessDays = 0
            )
        )
        assertEquals(InAppUpdateAction.START_IMMEDIATE, action)
    }

    @Test
    fun decide_prefersImmediateForHighPriorityOrStaleUpdates() {
        val highPriority = InAppUpdatePolicy.decide(
            InAppUpdatePolicyInput(
                updateAvailability = UpdateAvailability.UPDATE_AVAILABLE,
                installStatus = InstallStatus.UNKNOWN,
                isFlexibleAllowed = true,
                isImmediateAllowed = true,
                updatePriority = 4,
                stalenessDays = 1
            )
        )
        assertEquals(InAppUpdateAction.START_IMMEDIATE, highPriority)

        val stale = InAppUpdatePolicy.decide(
            InAppUpdatePolicyInput(
                updateAvailability = UpdateAvailability.UPDATE_AVAILABLE,
                installStatus = InstallStatus.UNKNOWN,
                isFlexibleAllowed = true,
                isImmediateAllowed = true,
                updatePriority = 1,
                stalenessDays = 7
            )
        )
        assertEquals(InAppUpdateAction.START_IMMEDIATE, stale)
    }

    @Test
    fun decide_prefersFlexibleForRoutineUpdates() {
        val action = InAppUpdatePolicy.decide(
            InAppUpdatePolicyInput(
                updateAvailability = UpdateAvailability.UPDATE_AVAILABLE,
                installStatus = InstallStatus.UNKNOWN,
                isFlexibleAllowed = true,
                isImmediateAllowed = true,
                updatePriority = 2,
                stalenessDays = 2
            )
        )
        assertEquals(InAppUpdateAction.START_FLEXIBLE, action)
    }

    @Test
    fun decide_fallsBackToImmediateWhenFlexibleDisallowed() {
        val action = InAppUpdatePolicy.decide(
            InAppUpdatePolicyInput(
                updateAvailability = UpdateAvailability.UPDATE_AVAILABLE,
                installStatus = InstallStatus.UNKNOWN,
                isFlexibleAllowed = false,
                isImmediateAllowed = true,
                updatePriority = 1,
                stalenessDays = 1
            )
        )
        assertEquals(InAppUpdateAction.START_IMMEDIATE, action)
    }

    @Test
    fun decide_returnsNoneWhenUnavailableOrNoFlowAllowed() {
        val notAvailable = InAppUpdatePolicy.decide(
            InAppUpdatePolicyInput(
                updateAvailability = UpdateAvailability.UPDATE_NOT_AVAILABLE,
                installStatus = InstallStatus.UNKNOWN,
                isFlexibleAllowed = true,
                isImmediateAllowed = true,
                updatePriority = 5,
                stalenessDays = 30
            )
        )
        assertEquals(InAppUpdateAction.NONE, notAvailable)

        val neitherAllowed = InAppUpdatePolicy.decide(
            InAppUpdatePolicyInput(
                updateAvailability = UpdateAvailability.UPDATE_AVAILABLE,
                installStatus = InstallStatus.UNKNOWN,
                isFlexibleAllowed = false,
                isImmediateAllowed = false,
                updatePriority = 5,
                stalenessDays = 30
            )
        )
        assertEquals(InAppUpdateAction.NONE, neitherAllowed)
    }

    @Test
    fun downloadProgressPercent_computesClampedIntegerOrNull() {
        assertNull(
            InAppUpdateUiState(
                status = InAppUpdateStatus.DOWNLOADING,
                bytesDownloaded = 100L,
                totalBytesToDownload = 0L
            ).downloadProgressPercent
        )
        assertEquals(0, InAppUpdateUiState(bytesDownloaded = -50L, totalBytesToDownload = 1000L).downloadProgressPercent)
        assertEquals(42, InAppUpdateUiState(bytesDownloaded = 420L, totalBytesToDownload = 1000L).downloadProgressPercent)
        assertEquals(100, InAppUpdateUiState(bytesDownloaded = 1500L, totalBytesToDownload = 1000L).downloadProgressPercent)
    }
}
