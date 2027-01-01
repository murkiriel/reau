package com.reau.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import android.accessibilityservice.AccessibilityService
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.dash.DashPairing
import com.reau.app.service.Phase
import com.reau.app.service.ProjectionService
import com.reau.app.service.ProjectionSides
import com.reau.app.settings.PanelQuestionStore
import com.reau.app.settings.PlanSettings
import com.reau.app.settings.SettingsStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.FixMethodOrder
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters


/**
 * The Tripper Pod mode and the "nearby devices" permission on the real activity (the owner's phone, 17/12/2026: a clean install of the Dev build with the Pod chosen searched in silence). With the permission
 * not given, the main screen says "Libere Dispositivos por perto" where it said "Ligue o Pod e deixe o Bluetooth ligado", a tap on the card's button leads to Android's window for it, and so does Ligar.
 *
 * The permission is taken away BEFORE the run (`adb shell pm revoke com.reau.app.dev android.permission.BLUETOOTH_SCAN` and the same for BLUETOOTH_CONNECT): revoking it from inside the test would kill the
 * process the test runs in. A run that finds it given says so and fails. Android 12 and later only (before it the permission is the location's).
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class PodNearbyPermissionTest {
    @get:Rule(order = 0) val granted = GrantedBeforeLaunch()

    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val originalPodSides = ProjectionService.podSidesFactory
    private val nearby = listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)

    @Before
    fun setUp() {
        val why = "SKIPPED: the \"nearby devices\" permission is Android 12's; before it the Pod is searched with the location's"
        assumeTrue(why, Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        for (p in nearby) {
            assertEquals("revoke $p before the run: adb shell pm revoke ${context.packageName} $p", PackageManager.PERMISSION_DENIED, context.checkSelfPermission(p))
        }
        // No real Pod nor Android Auto behind Ligar here: the permission is what is looked at.
        ProjectionService.podSidesFactory = { _, _ -> ProjectionSides.None }
        DashPairing.open(context).forget()
        PanelQuestionStore.open(context).answered()
        // The Pod is the panel in use; the screen reads the settings when it comes up, so the activity is recreated after the change.
        SettingsStore.open(context).save(PlanSettings.PLAN.copy(tripperPod = true))
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        closeDialog()
        ProjectionService.stop(context)
        compose.waitUntil(10_000) { ProjectionService.projection.value.phase == Phase.STOPPED }
        ProjectionService.podSidesFactory = originalPodSides
        SettingsStore.open(context).save(PlanSettings.PLAN)
        DashPairing.open(context).forget()
    }

    private fun permissionWindowUp(): Boolean =
        runCatching { instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString().orEmpty().contains("permissioncontroller") }.getOrDefault(false)

    private fun waitForDialog() = compose.waitUntil(15_000) { permissionWindowUp() }

    private fun closeDialog() {
        // A person reads a window before answering it: a quicker answer would be read as Android refusing with no window.
        Thread.sleep(1_000)
        if (permissionWindowUp()) instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        runCatching { compose.waitUntil(5_000) { !permissionWindowUp() } }
    }

    @Test
    fun theMainScreenSaysWhatToAllowAndTheButtonLeadsToAndroidsWindow() {
        val title = context.getString(R.string.warn_pod_permission_title)
        // The card, the card's words and the headline's line, in place of "switch the Pod on and keep Bluetooth on".
        compose.waitUntil(10_000) { runCatching { compose.onNodeWithTag("pod_permission_warning").assertExists() }.isSuccess }
        compose.onNodeWithTag("pod_permission_warning").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(title, substring = true).assertExists()
        compose.onNodeWithTag("allow_pod_permission").performScrollTo().assertIsDisplayed()
        // The tap on the button asks Android for the permission: its window is on the screen.
        compose.onNodeWithTag("allow_pod_permission").performClick()
        waitForDialog()
        assertTrue("Android's permission window is up", permissionWindowUp())
        closeDialog()
        // Refused (the window closed): still missing, the card stays.
        compose.waitForIdle()
        compose.onNodeWithTag("pod_permission_warning").assertExists()
    }

    @Test
    fun ligarAsksForItWithItsOtherQuestionsAndTheProjectionStartsWhateverTheAnswer() {
        compose.onNodeWithTag("toggle").performClick()
        waitForDialog()
        assertTrue("Ligar asked for the nearby devices", permissionWindowUp())
        closeDialog()
        // Refused (the window closed): the projection starts all the same, and the card still says what is missing.
        compose.waitUntil(15_000) { ProjectionService.projection.value.phase != Phase.STOPPED }
        compose.onNodeWithTag("pod_permission_warning").assertExists()
    }

    /**
     * The card goes away once the permission is given outside the app (its page in Android), when the rider comes back: the screen reads it again at each start. LAST in the class (the name sorts it
     * so) because it leaves the permission given: revoke it again before the next run (the setUp says so).
     */
    @Test
    fun zLastTheCardGoesAwayWhenThePermissionIsGivenAndTheRiderComesBack() {
        compose.waitUntil(10_000) { runCatching { compose.onNodeWithTag("pod_permission_warning").assertExists() }.isSuccess }
        // As the rider does it in the app's page in Android: given there, then back to REau (the screen stops and starts again).
        for (p in nearby) instrumentation.uiAutomation.grantRuntimePermission(context.packageName, p)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(10_000) { runCatching { compose.onNodeWithTag("pod_permission_warning").assertDoesNotExist() }.isSuccess }
        for (p in nearby) assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(p))
    }
}
