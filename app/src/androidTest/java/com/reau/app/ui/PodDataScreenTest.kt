package com.reau.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.aa.AaLinkState
import com.reau.app.pod.PodBackRow
import com.reau.app.pod.PodFacts
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.settings.PlanSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "Dados da moto" in the Tripper Pod mode (the version and the serial the pod said, "Esquecer o Pod" with its confirmation, the shortcut dimmed until the pod answers), and the dash mode
 * unchanged next to it: with the pod off, the dash's screen and shortcut are the same whatever the pod said.
 */
@RunWith(AndroidJUnit4::class)
class PodDataScreenTest {
    @get:Rule val compose = createComposeRule()

    private var forgot = 0
    private var dashForgot = 0
    private var opened = 0
    private var facts by mutableStateOf<PodFacts?>(null)
    private var back by mutableStateOf(PodBackRow.HIDDEN)
    private var allowed = 0

    private fun showScreen(pod: PodFacts?) {
        facts = pod
        compose.setContent {
            WifiScreen(
                PlanSettings.PLAN, PairingUi(ssid = "RE_TEST_1234", ssidPrefix = "RE_", password = "12345678"),
                SettingsActions({}, {}, { dashForgot++ }, {}, onForgetPod = { forgot++ }, onAllowPodBack = { allowed++ }), pod = facts, podBack = back,
            ) {}
        }
    }

    private fun showMain(state: MainUiState) {
        compose.setContent { MainScreen(state, {}, {}, {}, MainExtras(onOpenWifi = { opened++ })) }
    }

    private val running = Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.ACTIVE)

    @Test
    fun thePodScreenShowsTheVersionAndTheSerialInPlaceOfTheDashsGroups() {
        showScreen(PodFacts(version = "07.05.01", serial = "ZQ7K4XW9P", saved = true))
        compose.onNodeWithTag("pod_version").performScrollTo().assertIsDisplayed().assertTextContains("07.05.01")
        compose.onNodeWithTag("pod_serial").performScrollTo().assertIsDisplayed().assertTextContains("ZQ7K4XW9P")
        compose.onNodeWithTag("ssid_known").assertDoesNotExist()
        compose.onNodeWithTag("group_bike_last").assertDoesNotExist()
        compose.onNodeWithTag("auto_join_wifi").assertDoesNotExist()
    }

    @Test
    fun theRowOfComingBackByItselfIsHiddenOfferedAndDone() {
        showScreen(PodFacts(version = "07.05.01", saved = true))
        compose.onNodeWithTag("pod_back_row").assertDoesNotExist()
        back = PodBackRow.OFFER
        compose.onNodeWithTag("pod_back_row").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("pod_back_allow").performScrollTo().performClick()
        assertEquals("the button asks, once", 1, allowed)
        back = PodBackRow.RETRY
        compose.onNodeWithTag("pod_back_allow").performScrollTo().assertIsDisplayed()
        back = PodBackRow.DONE
        compose.onNodeWithTag("pod_back_row").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("pod_back_allow").assertDoesNotExist()
    }

    @Test
    fun withTheProjectionOnTheRowHasTheNoticeAndADisabledButton() {
        showScreen(PodFacts(version = "07.05.01", saved = true))
        back = PodBackRow.STOP_FIRST
        compose.onNodeWithTag("pod_back_row").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("pod_back_allow").performScrollTo().assertIsNotEnabled()
        assertEquals(0, allowed)
    }

    @Test
    fun theDashModeHasNoRowOfComingBackByItself() {
        back = PodBackRow.OFFER
        showScreen(null)
        compose.onNodeWithTag("pod_back_row").assertDoesNotExist()
        compose.onNodeWithTag("pod_back_allow").assertDoesNotExist()
    }

    @Test
    fun whatThePodDidNotSayIsNotSaid() {
        showScreen(PodFacts(version = "07.05.01", saved = true))
        compose.onNodeWithTag("pod_serial").performScrollTo().assertTextContains("Ainda não disse")
        facts = PodFacts(saved = true)
        compose.onNodeWithTag("pod_version").performScrollTo().assertTextContains("Ainda não disse")
    }

    @Test
    fun forgettingAsksFirstAndOnlyTheConfirmationForgets() {
        showScreen(PodFacts(version = "07.05.01", serial = "ZQ7K4XW9P", saved = true))
        compose.onNodeWithTag("forget_pod").performScrollTo().performClick()
        compose.onNodeWithTag("forget_pod_cancel").assertIsDisplayed().performClick()
        assertEquals("cancelling forgets nothing", 0, forgot)
        compose.onNodeWithTag("forget_pod").performScrollTo().performClick()
        compose.onNodeWithTag("forget_pod_confirm").assertIsDisplayed().performClick()
        assertEquals(1, forgot)
        assertEquals("the dash's pairing is not the pod's to forget", 0, dashForgot)
        compose.onNodeWithTag("forget_pod_confirm").assertDoesNotExist()
    }

    @Test
    fun theDashScreenIsTheSameWithNoPodGiven() {
        showScreen(null)
        compose.onNodeWithTag("ssid_known").performScrollTo().assertTextContains("Painel conhecido")
        compose.onNodeWithTag("auto_join_wifi").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("group_pod").assertDoesNotExist()
        compose.onNodeWithTag("pod_serial").assertDoesNotExist()
        compose.onNodeWithTag("forget_pod").assertDoesNotExist()
    }

    @Test
    fun theShortcutIsDimmedWhileThePodSaidNothingAndNoneIsKept() {
        showMain(MainUiState(Projection(), podInUse = true, dashName = "RE_AB12_345678"))
        compose.onNodeWithTag("tile_wifi_sub", useUnmergedTree = true).performScrollTo().assertTextContains("O Pod ainda não respondeu")
        compose.onNodeWithTag("tile_wifi").performScrollTo().performClick()
        assertEquals("a dimmed shortcut does not open", 0, opened)
    }

    @Test
    fun theShortcutOpensOnceThePodAnsweredAndSaysItsVersion() {
        showMain(MainUiState(Projection(), podInUse = true, podFacts = PodFacts(version = "07.05.01")))
        compose.onNodeWithTag("tile_wifi_sub", useUnmergedTree = true).performScrollTo().assertTextContains("Versão 07.05.01")
        compose.onNodeWithTag("tile_wifi").performScrollTo().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun aKeptPodKeepsTheShortcutOnSoItCanBeForgottenEvenWhenItIsSilent() {
        showMain(MainUiState(Projection(), podInUse = true, podFacts = PodFacts(saved = true)))
        compose.onNodeWithTag("tile_wifi_sub", useUnmergedTree = true).performScrollTo().assertTextContains("Pod guardado")
        compose.onNodeWithTag("tile_wifi").performScrollTo().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun withOnlyTheSerialAnsweredTheShortcutSaysTheAnswerAndNotThatAPodIsKept() {
        showMain(MainUiState(Projection(), podInUse = true, podFacts = PodFacts(serial = "ZQ7K4XW9P")))
        compose.onNodeWithTag("tile_wifi_sub", useUnmergedTree = true).performScrollTo().assertTextContains("O Pod respondeu")
        compose.onNodeWithTag("tile_wifi").performScrollTo().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun inTheDashModeTheShortcutIsTheDashsWhateverThePodSaid() {
        val said = PodFacts(version = "07.05.01", serial = "ZQ7K4XW9P", saved = true)
        showMain(MainUiState(running, podInUse = false, dashName = "RE_AB12_345678", podFacts = said))
        compose.onNodeWithTag("tile_wifi_sub", useUnmergedTree = true).performScrollTo().assertTextContains("RE_••••78")
        compose.onNodeWithTag("tile_wifi").performScrollTo().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun inTheDashModeWithNoDashTheShortcutSaysSoAndOpens() {
        showMain(MainUiState(Projection(), podInUse = false, dashName = "", podFacts = PodFacts()))
        compose.onNodeWithTag("tile_wifi_sub", useUnmergedTree = true).performScrollTo().assertTextContains("Nenhum painel conhecido")
        compose.onNodeWithTag("tile_wifi").performScrollTo().performClick()
        assertEquals(1, opened)
    }
}
