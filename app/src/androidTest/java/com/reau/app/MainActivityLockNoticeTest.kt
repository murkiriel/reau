package com.reau.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.data.LockModeNotice
import com.reau.app.data.LockModeNotice.Kind
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * MainActivity created and destroyed with the lock mode's notice coming and going (28/11/2026): the destruction of the activity threw `ArrayIndexOutOfBoundsException`
 * from the composition's dispose after the 0.4.1's lock mode work, and took the whole run of the instrumented tests down. The notice's host is composed with no notice,
 * with each kind and with none again, the activity is recreated and destroyed in each state, and nothing may throw.
 */
@RunWith(AndroidJUnit4::class)
class MainActivityLockNoticeTest {
    @get:Rule(order = 0) val granted = GrantedBeforeLaunch()

    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @After
    fun tearDown() = LockModeNotice.testOnlyReset()

    private fun show(kind: Kind?) {
        compose.runOnUiThread { LockModeNotice.testOnlyShow(kind) }
        compose.waitForIdle()
    }

    @Test
    fun createdAndDestroyedWithNoNotice() {
        compose.waitForIdle()
        compose.activityRule.scenario.moveToState(Lifecycle.State.DESTROYED)
    }

    @Test
    fun theNoticeComesAndGoesAndTheActivityIsDestroyedWhole() {
        for (kind in Kind.entries) {
            show(kind)
            compose.onNodeWithTag("lock_notice_title").assertIsDisplayed()
            show(null)
            compose.onNodeWithTag("lock_notice_title").assertDoesNotExist()
        }
        compose.activityRule.scenario.moveToState(Lifecycle.State.DESTROYED)
    }

    @Test
    fun destroyedAndRecreatedWithANoticeShowing() {
        show(Kind.AUTO_ON)
        compose.onNodeWithTag("lock_notice_title").assertIsDisplayed()
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
        compose.onNodeWithTag("lock_notice_title").assertIsDisplayed()
        compose.activityRule.scenario.moveToState(Lifecycle.State.DESTROYED)
    }

    @Test
    fun answeredTheNoticeGoesAndTheActivityIsDestroyedWhole() {
        show(Kind.HOW)
        compose.onNodeWithTag("lock_notice_ok").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("lock_notice_title").assertDoesNotExist()
        compose.activityRule.scenario.moveToState(Lifecycle.State.DESTROYED)
    }
}
