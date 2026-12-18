package com.reau.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.R
import com.reau.app.aa.AaLinkState
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The main screen in the Tripper Pod mode: the pod in the dash's place, and the card where the rider types the PIN the pod shows. */
@RunWith(AndroidJUnit4::class)
class MainScreenPodTest {
    @get:Rule val compose = createComposeRule()

    private fun pod(link: PodLink) = Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.ACTIVE, podMode = true, pod = link)

    @Test
    fun theSecondSideIsThePodAndNotTheDash() {
        compose.setContent { MainScreen(MainUiState(pod(PodLink.READY)), {}, {}, {}) }
        compose.onNodeWithTag("side_pod").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("side_dash").assertDoesNotExist()
        compose.onNodeWithTag("pod_pin_warning").assertDoesNotExist()
    }

    @Test
    fun theDashIsTheSecondSideWithoutTheMode() {
        compose.setContent { MainScreen(MainUiState(Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.ACTIVE)), {}, {}, {}) }
        compose.onNodeWithTag("side_dash").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("side_pod").assertDoesNotExist()
    }

    @Test
    fun thePodAsksForItsPinAndTheDigitsGoToTheDesk() {
        val sent = ArrayList<String>()
        compose.setContent {
            MainScreen(MainUiState(pod(PodLink.PIN_NEEDED)), {}, {}, {}, MainExtras(onPodPin = { sent += it; true }))
        }
        compose.onNodeWithTag("pod_pin_warning").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("pod_pin_wrong", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("pod_pin_field").performScrollTo().performTextInput("12a3456789")
        compose.onNodeWithTag("pod_pin_field").assertTextEquals("PIN", "123456", includeEditableText = true)
        compose.onNodeWithTag("pod_pin_send").performScrollTo().performClick()
        assertEquals(listOf("123456"), sent)
    }

    @Test
    fun aPinTheDeskDidNotTakeStaysInTheFieldAndARefusedOneIsSaid() {
        compose.setContent {
            MainScreen(MainUiState(pod(PodLink.PIN_NEEDED), podPinTriesLeft = 2), {}, {}, {}, MainExtras(onPodPin = { false }))
        }
        // The warning card merges its texts into one node: the one that says the PIN was refused is found in the unmerged tree.
        compose.onNodeWithTag("pod_pin_wrong", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("pod_pin_field").performScrollTo().performTextInput("12")
        compose.onNodeWithTag("pod_pin_send").performScrollTo().performClick()
        compose.onNodeWithTag("pod_pin_field").assertTextEquals("PIN", "12", includeEditableText = true)
    }

    @Test
    fun theNetworkServerIconIsOnThePodSideAndOpensTheServerScreen() {
        var opened = 0
        compose.setContent { MainScreen(MainUiState(pod(PodLink.READY), podInUse = true), {}, {}, {}, MainExtras(onOpenServer = { opened++ })) }
        compose.onNodeWithTag("server_badge", useUnmergedTree = true).assertIsDisplayed().performClick()
        assertEquals(1, opened)
    }

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun withTheNearbyDevicesPermissionMissingTheLineAndTheCardSayWhatToAllowAndTheButtonAsks() {
        var asked = 0
        compose.setContent {
            MainScreen(MainUiState(pod(PodLink.SCANNING), podInUse = true, podPermissionMissing = true), {}, {}, {}, MainExtras(onAllowPodPermission = { asked++ }))
        }
        compose.onNodeWithTag("status_sub").performScrollTo().assertTextEquals(context.getString(R.string.sub_pod_permission))
        compose.onNodeWithTag("pod_permission_warning").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("allow_pod_permission").performScrollTo().performClick()
        assertEquals(1, asked)
        compose.onNodeWithTag("pod_bluetooth_warning").assertDoesNotExist()
    }

    @Test
    fun withThePermissionGivenTheLineIsTheOldOneAndThereIsNoCard() {
        compose.setContent { MainScreen(MainUiState(pod(PodLink.SCANNING), podInUse = true), {}, {}, {}) }
        compose.onNodeWithTag("status_sub").performScrollTo().assertTextEquals(context.getString(R.string.sub_pod_searching))
        compose.onNodeWithTag("pod_permission_warning").assertDoesNotExist()
    }

    @Test
    fun theBluetoothOffKeepsItsOwnWordsAndItsCardBesideThePermissionsOne() {
        compose.setContent {
            MainScreen(MainUiState(pod(PodLink.BLUETOOTH_OFF), podInUse = true, podBluetoothOff = true, podPermissionMissing = true), {}, {}, {})
        }
        compose.onNodeWithTag("status_sub").performScrollTo().assertTextEquals(context.getString(R.string.sub_pod_bluetooth_off))
        compose.onNodeWithTag("pod_bluetooth_warning").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("pod_permission_warning").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theDashSideNeverShowsThePermissionCard() {
        compose.setContent { MainScreen(MainUiState(Projection(phase = Phase.STOPPED), podInUse = false, podPermissionMissing = true), {}, {}, {}) }
        compose.onNodeWithTag("pod_permission_warning").assertDoesNotExist()
    }
}
