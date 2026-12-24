package com.reau.app.settings

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.settings.PanelChoice.Question
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The first look of the app at the install (the choice of the panel's type), on the real preferences files: a clean install (the four files empty) is asked right after the terms (OPENING), and an install that was used
 * (any of the settings, the terms or the home cards holding something) is done; a look already taken is kept. The runner puts the rider's own files back at the end of the run (KeepAppStateRunner).
 */
@RunWith(AndroidJUnit4::class)
class PanelLookAtStartTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun file(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    @Before
    fun cleanInstall() {
        for (name in listOf(PanelQuestionStore.FILE, SettingsStore.FILE, TermsStore.NAME, HomeCardsStore.FILE)) file(name).edit().clear().commit()
    }

    private fun look(): Question {
        PanelQuestionStore.lookAtStart(context)
        return PanelQuestionStore.open(context).question()
    }

    @Test
    fun aCleanInstallIsAskedAfterTheTermsAndTheLookIsKept() {
        assertEquals(Question.OPENING, look())
        // Something written afterwards (the terms accepted, a setting saved) does not change what the first look decided.
        file(TermsStore.NAME).edit().putInt("accepted_version", 4).commit()
        file(SettingsStore.FILE).edit().putInt("density", 200).commit()
        assertEquals(Question.OPENING, look())
    }

    @Test
    fun anInstallWithSettingsKeptIsDone() {
        file(SettingsStore.FILE).edit().putInt("density", 200).commit()
        assertEquals(Question.DONE, look())
    }

    @Test
    fun anInstallWithTheTermsAcceptedIsDone() {
        file(TermsStore.NAME).edit().putInt("accepted_version", 4).commit()
        assertEquals(Question.DONE, look())
    }

    @Test
    fun anInstallWithHomeCardsKeptIsDone() {
        file(HomeCardsStore.FILE).edit().putString("first_steps", "DONE").commit()
        assertEquals(Question.DONE, look())
    }

    @Test
    fun installOfReadsTheThreeFilesAsTheyAre() {
        assertFalse(PanelQuestionStore.installOf(context).used)
        file(HomeCardsStore.FILE).edit().putString("last_seen_version", "0.5.0").commit()
        assertEquals(PanelChoice.Install(settingsKept = false, termsAccepted = false, homeCardsKept = true), PanelQuestionStore.installOf(context))
    }

    @Test
    fun theLookOfAnOldPodSwitchIsDoneAndTheTypeIsThePod() {
        SettingsStore.open(context).save(REauSettings(tripperPod = true))
        assertEquals(Question.DONE, look())
        assertEquals(PanelType.POD, PanelChoice.typeOf(SettingsStore.open(context).load()))
    }
}
