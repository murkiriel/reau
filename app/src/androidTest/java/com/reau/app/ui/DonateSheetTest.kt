package com.reau.app.ui

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.R
import com.reau.app.aa.AaLinkState
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The donation sheet: the coral heart at the start of the main screen's bar (in the dash's mode and in the Tripper Pod's), which opens the sheet; Bitcoin before Ko-fi, no word "preferred";
 * Bitcoin opens the QR code, the address in groups of four, "Copiar", "Carteira" and the way back; the copy puts the owner's address on the clipboard; no wallet is said; Ko-fi hands its page to the browser.
 */
@RunWith(AndroidJUnit4::class)
class DonateSheetTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun main(projection: Projection = Projection()) {
        compose.setContent { MainScreen(MainUiState(projection), {}, {}, {}) }
    }

    @Test
    fun theHeartIsAtTheStartOfTheBarBeforeTheNameAndTheHelp() {
        main()
        val heart = compose.onNodeWithTag("open_donate").assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).getUnclippedBoundsInRoot()
        val name = compose.onNodeWithTag("title").getUnclippedBoundsInRoot()
        val help = compose.onNodeWithTag("open_help").getUnclippedBoundsInRoot()
        assertTrue("the heart ($heart) is left of the name ($name)", heart.right <= name.left)
        assertTrue("the help ($help) is right of the name", help.left >= name.right)
        compose.onNodeWithContentDescription(context.getString(R.string.donate_title)).assertIsDisplayed()
    }

    @Test
    fun theHeartsBeatNeverKeepsTheScreenBusyAndTheTouchAreaStaysAt48Dp() {
        main()
        // The beat asks for frames as an infinite animation: the test rule cancels it, so the screen goes idle (a beat that is never cancelled would hang this call).
        compose.waitForIdle()
        compose.onNodeWithTag("open_donate").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        compose.mainClock.advanceTimeBy(5_000)
        compose.onNodeWithTag("open_donate").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun theHeartIsInTheTripperPodModeToo() {
        main(Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.ACTIVE, podMode = true, pod = PodLink.READY))
        compose.onNodeWithTag("open_donate").assertIsDisplayed()
    }

    @Test
    fun theHeartOpensTheSheetWithBitcoinBeforeKofiAndNoPreferredWay() {
        main()
        compose.onNodeWithTag("donate_sheet").assertDoesNotExist()
        compose.onNodeWithTag("open_donate").performClick()
        compose.onNodeWithTag("donate_sheet").assertIsDisplayed()
        compose.onNodeWithTag("donate_title").assertTextEquals(context.getString(R.string.donate_title))
        compose.onNodeWithTag("donate_intro").assertTextEquals(context.getString(R.string.donate_intro))
        val bitcoin = compose.onNodeWithTag("donate_bitcoin").assertIsDisplayed().getUnclippedBoundsInRoot()
        val kofi = compose.onNodeWithTag("donate_kofi").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Bitcoin ($bitcoin) is above Ko-fi ($kofi)", bitcoin.top < kofi.top)
        compose.onNodeWithText(context.getString(R.string.donate_bitcoin_sub)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.donate_kofi_sub)).assertIsDisplayed()
        for (word in listOf("Preferido", "Preferred", "Preferito", "Bevorzugt", "Préféré", "Diutamakan")) {
            compose.onNodeWithText(word, substring = true, ignoreCase = true).assertDoesNotExist()
        }
    }

    @Test
    fun bitcoinShowsTheQrTheAddressInGroupsAndTheTwoButtons_andTheWayBackComes() {
        compose.setContent { AppTheme { DonateSheet(onDismiss = {}) } }
        compose.onNodeWithTag("donate_qr").assertDoesNotExist()
        compose.onNodeWithTag("donate_bitcoin").performClick()
        compose.onNodeWithTag("donate_qr").assertIsDisplayed()
        compose.onNodeWithTag("donate_address").assertIsDisplayed().assertTextEquals("bc1q y9hk l6gd r279 hhfs ymqf yfqy 7qwl 59az ld28 52")
        compose.onNodeWithTag("donate_copy").assertIsDisplayed().assertTextEquals(context.getString(R.string.donate_copy))
        compose.onNodeWithTag("donate_wallet").assertIsDisplayed().assertTextEquals(context.getString(R.string.donate_wallet))
        compose.onNodeWithTag("donate_hint").assertTextEquals(context.getString(R.string.donate_hint))
        compose.onNodeWithTag("donate_back").performClick()
        compose.onNodeWithTag("donate_qr").assertDoesNotExist()
        compose.onNodeWithTag("donate_kofi").assertIsDisplayed()
    }

    @Test
    fun theSystemBackLeavesBitcoinForTheTwoWaysAndThenClosesTheSheet() {
        var closed = false
        compose.setContent { AppTheme { DonateSheet(onDismiss = { closed = true }) } }
        compose.onNodeWithTag("donate_bitcoin").performClick()
        compose.onNodeWithTag("donate_qr").assertIsDisplayed()
        Espresso.pressBack()
        compose.waitForIdle()
        compose.onNodeWithTag("donate_qr").assertDoesNotExist()
        compose.onNodeWithTag("donate_sheet").assertIsDisplayed()
        compose.onNodeWithTag("donate_bitcoin").assertIsDisplayed()
        compose.onNodeWithTag("donate_kofi").assertIsDisplayed()
        assertFalse("the first Back only went back to the two ways", closed)
        Espresso.pressBack()
        compose.waitUntil(timeoutMillis = 5_000) { closed }
        assertTrue("on the two ways, Back closes the sheet", closed)
    }

    @Test
    fun copyPutsTheOwnersAddressInLowerCaseOnTheClipboardAndSaysSoOnlyBeforeAndroid13() {
        val said = ArrayList<Int>()
        compose.setContent { AppTheme { DonateSheet(onDismiss = {}, notify = { _, text -> said += text }) } }
        compose.onNodeWithTag("donate_bitcoin").performClick()
        compose.onNodeWithTag("donate_copy").performClick()
        compose.waitForIdle()
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
        assertEquals("bc1qy9hkl6gdr279hhfsymqfyfqy7qwl59azld2852", clip?.getItemAt(0)?.text?.toString())
        val expected = if (android.os.Build.VERSION.SDK_INT < 33) listOf(R.string.donate_copied) else emptyList()
        assertEquals(expected, said)
    }

    @Test
    fun noWalletIsSaidAndAWalletThatOpensIsNot() {
        val said = ArrayList<Int>()
        var asked = 0
        var found = false
        compose.setContent { AppTheme { DonateSheet(onDismiss = {}, wallet = { asked++; found }, notify = { _, text -> said += text }) } }
        compose.onNodeWithTag("donate_bitcoin").performClick()
        compose.onNodeWithTag("donate_wallet").performClick()
        assertEquals(1, asked)
        assertEquals(listOf(R.string.donate_no_wallet), said)
        found = true
        compose.onNodeWithTag("donate_wallet").performClick()
        assertEquals(2, asked)
        assertEquals("a wallet that opens says nothing", listOf(R.string.donate_no_wallet), said)
    }

    @Test
    fun tellAFriendIsUnderTheTwoWaysAndOnlyAsksToShare() {
        var shared = 0
        compose.setContent { AppTheme { DonateSheet(onDismiss = {}, share = { _, _, tap -> shared++; tap.end() }) } }
        val kofi = compose.onNodeWithTag("donate_kofi").getUnclippedBoundsInRoot()
        val friend = compose.onNodeWithTag("donate_share").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Tell a friend ($friend) is under Ko-fi ($kofi)", friend.top > kofi.top)
        compose.onNodeWithText(context.getString(R.string.donate_share_sub)).assertIsDisplayed()
        assertEquals("nothing is shared by itself", 0, shared)
        compose.onNodeWithTag("donate_share").performClick()
        assertEquals(1, shared)
    }

    @Test
    fun tellAFriendWaitsDisabledUntilAnsweredAndIsDroppedWithTheSheet() {
        val taps = ArrayList<FriendTap>()
        var open by mutableStateOf(true)
        compose.setContent { AppTheme { if (open) DonateSheet(onDismiss = {}, share = { _, _, tap -> taps += tap }) } }
        compose.onNodeWithTag("donate_share").performClick()
        compose.onNodeWithTag("donate_share").assertIsNotEnabled()
        compose.onNodeWithTag("donate_share_wait", useUnmergedTree = true).assertExists()
        compose.runOnUiThread { taps[0].end() }
        compose.onNodeWithTag("donate_share").assertIsEnabled().performClick()
        assertTrue(taps[1].wanted)
        compose.runOnUiThread { open = false }
        compose.waitForIdle()
        assertFalse("the sheet closed: nothing is to be opened", taps[1].wanted)
    }

    @Test
    fun kofiHandsItsPageToTheBrowserAndNothingElse() {
        val opened = ArrayList<String>()
        val handler = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        compose.setContent { AppTheme { CompositionLocalProvider(LocalUriHandler provides handler) { DonateSheet(onDismiss = {}) } } }
        assertTrue("nothing opens by itself", opened.isEmpty())
        compose.onNodeWithTag("donate_kofi").performClick()
        assertEquals(listOf("https://ko-fi.com/reau"), opened)
    }
}
