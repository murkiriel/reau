package com.reau.app.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** The two kinds of panel the rider can have on the motorcycle: the round Tripper Dash (with the map and Android Auto's picture) or the small Tripper Pod (only the turn arrows). */
enum class PanelType { DASH, POD }

/**
 * The choice of the panel's type (the owner's decision of 11/12/2026), every decision of it in one place with no Android in it, so the JVM tests cover each one:
 * whether the build has the choice at all, which type is in force, whether the question of the first Ligar is asked, whether the selector of the settings may be touched.
 *
 * The type is kept in the setting [REauSettings.tripperPod] (`false` is the Tripper Dash, `true` the Tripper Pod): it was the experimental switch "Tripper Pod instead of the dash" until this
 * choice replaced it, so a Dev build that had the switch on is already a Pod one, with nothing to migrate. Only the type is kept there. What is kept of each panel stays where it always was and
 * is never touched by a change of type: the dash's name, password and Wi-Fi join in [com.reau.app.dash.DashPairing], the Pod's address and PIN in its own store (the `pod` package); the rider
 * has two motorcycles and alternates, so neither forgets the other.
 *
 * Every build has the choice (the owner's decision of 18/12/2026: the Tripper Pod is in the published 0.5.0 together with the choice of the panel, a normal feature): [enabled]. What stays in
 * the Dev build alone is what is for testing the Pod (its lab screen, its arrow test, its simulated failures), not the Pod itself. Whoever updates from a version before the choice is not asked:
 * [firstLook] finds the files of a used install and the question is never asked of it; its panel stays the Tripper Dash until it chooses the other in the settings.
 */
object PanelChoice {
    /**
     * Whether this build has the choice (the question, the selector, the Pod mode): every build, the published app and the Dev (`com.reau.app.dev`) alike (the owner's decision of 18/12/2026). The
     * parameter only names the build for the callers that always passed it; it changes nothing.
     */
    @Suppress("UNUSED_PARAMETER", "FunctionOnlyReturningConstant")
    fun enabled(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = true

    /** The type [s] holds, whatever the build: what the selector shows. */
    fun typeOf(s: REauSettings): PanelType = if (s.tripperPod) PanelType.POD else PanelType.DASH

    /** The type in force: the rider's choice (the Tripper Dash until the rider chooses the other). */
    fun inUse(s: REauSettings, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): PanelType = if (enabled(debugBuild)) typeOf(s) else PanelType.DASH

    /** [s] with [type] as its panel; nothing else of the settings changes. */
    fun withType(s: REauSettings, type: PanelType): REauSettings = s.copy(tripperPod = type == PanelType.POD)

    /**
     * Whether the selector of the settings may be touched: not while the projection is on. A running session keeps the mode it was started in (the Wi-Fi link or the Bluetooth one, the
     * sides it built), so a change of type would only promise something that the next Ligar does; with it stopped the change counts at once, with nothing half done.
     */
    fun selectorEnabled(projectionOn: Boolean): Boolean = !projectionOn

    /** Whether the button of the Pod's lab screen is drawn, beside the selector: with the Pod chosen, in the debug build only (the lab itself is an activity of the debug build, a bench for the Pod's Bluetooth). */
    fun labShown(s: REauSettings, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && typeOf(s) == PanelType.POD

    /** Whether the Pod's own rows (the full screen's orientation and the size of Android Auto) are drawn under the selector: with the Pod chosen, in every build. */
    fun podRowsShown(s: REauSettings): Boolean = typeOf(s) == PanelType.POD

    /** Where the question of the first Ligar stands. */
    enum class Question {
        /** The app has not yet looked at what the install holds (the first start of a build with the choice). */
        UNSEEN,

        /** A clean install of a build before the question came right after the terms, not asked yet: only the first Ligar asks (an install that was in this state keeps it, nothing is migrated). */
        PENDING,

        /** A clean install that has not been asked yet (the owner's decision of 17/12/2026): the question comes right after the terms are accepted, and the Ligar asks too while it is still missing. */
        OPENING,

        /** Asked and answered, or never to be asked (the rider already used REau, or chose in the settings): it never comes back. */
        DONE,
    }

    /**
     * What an install already holds when the app first looks, the signs that it has been used. Each one is the plain fact that a file of the app has something in it: [settingsKept] (the
     * settings were saved), [termsAccepted] (the terms were accepted, which a clean install does only after the first start), [homeCardsKept] (the home screen's cards wrote their state).
     */
    data class Install(val settingsKept: Boolean, val termsAccepted: Boolean, val homeCardsKept: Boolean) {
        /** Whether REau was already in use: any of the signs. An update of the app keeps them all; a clean install (or the data cleared) has none. */
        val used: Boolean get() = settingsKept || termsAccepted || homeCardsKept
    }

    /**
     * What the first look decides, once: a build without the choice leaves it [Question.UNSEEN] (nothing is written); an install already in use never asks ([Question.DONE]: the default,
     * the Tripper Dash, stays, or the Pod for whoever had the switch on); a clean one asks right after the terms ([Question.OPENING]).
     */
    fun firstLook(install: Install, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Question = when {
        !enabled(debugBuild) -> Question.UNSEEN
        install.used -> Question.DONE
        else -> Question.OPENING
    }

    /**
     * Whether a Ligar asks the question first: only a build with the choice, only while it is [Question.PENDING] or [Question.OPENING] (not answered yet), never in the card mode (a picture sent to the dash: the Pod has no picture,
     * so the card is the dash's whatever the type).
     */
    fun mustAsk(question: Question, card: Boolean, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean =
        enabled(debugBuild) && !card && (question == Question.PENDING || question == Question.OPENING)

    /**
     * What a Ligar reads first, as (whether the dash's name counts as known, whether the question is asked now). The location is asked only for the dash's Wi-Fi list, so the name counts as
     * known in the Tripper Pod mode, which has no dash: [SidesChoice.podMode] with the real [card] (the card mode is the dash's, whatever the type, so it keeps asking). Every read is a lambda
     * and asked only when it can matter: a build without the choice reads no settings for the mode and never opens the question's file ([question]).
     */
    fun beforeStart(
        card: Boolean, pairingKnown: () -> Boolean, settings: () -> REauSettings, question: () -> Question,
        debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG,
    ): Pair<Boolean, Boolean> {
        val podMode = com.reau.app.service.SidesChoice.podMode(card, debugBuild, settings)
        val nameKnown = podMode || pairingKnown()
        return nameKnown to (enabled(debugBuild) && mustAsk(question(), card, debugBuild))
    }
}

/**
 * The question of the panel's type on the app's opening, right after the terms (the owner's decision of 17/12/2026), the two decisions of it with no Android in them: whether it is asked ([mustAsk]) and
 * whether the dash's Wi-Fi search waits for it ([searchWaits]). A Ligar's own asking stays in [PanelChoice.mustAsk].
 */
object PanelOpening {
    /**
     * Whether the app asks the question on being opened, right after the terms (the owner's decision of 17/12/2026): only a build with the choice, only for a clean install that is still
     * [PanelChoice.Question.OPENING], and only with the [termsAccepted] (never before them). Asked and answered, it is [PanelChoice.Question.DONE] and never comes back, not on the next opening, not at a Ligar, not after an update;
     * closed without an answer, it stays [PanelChoice.Question.OPENING] and comes back at the next opening. An install in [PanelChoice.Question.PENDING] (it saw the question only at the Ligar) is not asked here.
     */
    fun mustAsk(question: PanelChoice.Question, termsAccepted: Boolean, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean =
        PanelChoice.enabled(debugBuild) && termsAccepted && question == PanelChoice.Question.OPENING

    /**
     * What the read made while the terms are on the screen ([question] is the question's file) finds: whether the question of the opening will be due when they are accepted. A build without the choice (the
     * published app) answers `false` before it opens any file, so the file is never read for nothing; a read that fails leaves it unknown (`null`): the question is then looked for after the accept, as at any other opening.
     */
    fun dueAtAccept(question: () -> PanelChoice.Question, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean? {
        if (!PanelChoice.enabled(debugBuild)) return false
        return runCatching { mustAsk(question(), termsAccepted = true, debugBuild = debugBuild) }.getOrNull()
    }

    /**
     * What the accepting of the terms does with what was read while they were on the screen ([due]: [mustAsk] for the terms accepted, `null` when that read has not come in, or failed): the question goes
     * up in the very frame in which the terms go only when it is known to be due. Unknown, it is looked for after the accept ([PanelAsk.atOpening]), as at any other opening.
     */
    fun raisedAtAccept(due: Boolean?): Boolean = due == true

    /**
     * Whether the question of the opening is the screen's own content, in the place of the main screen ([asking] is up, it was raised by the accepting of the terms, [atAccept], and the terms are accepted):
     * nothing of the main screen is on the screen, nor behind, between the terms and the question. The question of a later opening, or of a Ligar, stays a window over the screen it found.
     */
    fun coversScreen(asking: Boolean, atAccept: Boolean, termsAccepted: Boolean): Boolean = asking && atAccept && termsAccepted

    /**
     * Whether the search for the dash's Wi-Fi (which asks Android for the location, a system window) waits: while the question of the opening is still to be answered, since the answer (the Pod has no dash)
     * decides whether that window is needed at all. A question closed without an answer ([dismissedNow], this run only) no longer holds it back.
     */
    fun searchWaits(
        question: PanelChoice.Question, termsAccepted: Boolean, dismissedNow: Boolean, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG,
    ): Boolean =
        !dismissedNow && mustAsk(question, termsAccepted, debugBuild)

    /**
     * [searchWaits] with its two reads as lambdas, for the activity's decision of the Wi-Fi search (it runs at every decision of [com.reau.app.dash.DashSearch], on a thread that is not the main one): a build
     * without the choice, or a question already closed in this run ([dismissedNow]), answers `false` before it opens any file ([question] is the question's file, [termsAccepted] the terms'); a read that fails
     * counts as "does not wait", as the screens' reads of the Pod mode do, so a broken file can never hold the search back.
     */
    fun searchWaitsRead(
        question: () -> PanelChoice.Question, termsAccepted: () -> Boolean, dismissedNow: Boolean, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG,
    ): Boolean {
        if (!PanelChoice.enabled(debugBuild) || dismissedNow) return false
        return runCatching { searchWaits(question(), termsAccepted(), dismissedNow, debugBuild) }.getOrDefault(false)
    }
}

/**
 * Where the question of the first Ligar stands, kept on the phone ([PanelChoice.Question]). A file of its own, apart from the settings' and the cards': the settings file is written whole by every save and
 * its once-only steps read an empty file as a new install, so a key put there by this would change what they see.
 */
class PanelQuestionStore(private val prefs: SharedPreferences) {
    /** Where the question stands; [PanelChoice.Question.UNSEEN] until the first look. */
    fun question(): PanelChoice.Question = PanelChoice.Question.entries.firstOrNull { it.name == prefs.getString(KEY, null) } ?: PanelChoice.Question.UNSEEN

    /**
     * The first look, once: [PanelChoice.firstLook] of what the install holds. Later calls do nothing (the answer of the first is kept), and a build without the choice writes nothing.
     * Returns where the question stands after it.
     */
    fun look(install: PanelChoice.Install, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): PanelChoice.Question {
        val now = question()
        if (now != PanelChoice.Question.UNSEEN) return now
        val decided = PanelChoice.firstLook(install, debugBuild)
        if (decided != PanelChoice.Question.UNSEEN) prefs.edit { putString(KEY, decided.name) }
        return decided
    }

    /** The rider chose a type (in the question or in the settings): the question never comes back. */
    fun answered() {
        if (question() != PanelChoice.Question.DONE) prefs.edit { putString(KEY, PanelChoice.Question.DONE.name) }
    }

    companion object {
        const val FILE = "reau_panel"
        private const val KEY = "question"

        fun open(context: Context) = PanelQuestionStore((context.applicationContext ?: context).getSharedPreferences(FILE, Context.MODE_PRIVATE))

        /** What the install holds, read from the files of the settings, of the terms and of the home cards, before the app writes anything of its own in this process. */
        fun installOf(context: Context): PanelChoice.Install {
            val app = context.applicationContext ?: context
            fun kept(file: String) = app.getSharedPreferences(file, Context.MODE_PRIVATE).all.isNotEmpty()
            return PanelChoice.Install(kept(SettingsStore.FILE), kept(TermsStore.NAME), kept(HomeCardsStore.FILE))
        }

        /** The first look of the app, at its start ([com.reau.app.REauApp]): what the install holds decides, once, whether the first Ligar asks. */
        fun lookAtStart(context: Context) = lookAt(open = { open(context) }, install = { installOf(context) })

        /** The first look with its reads as lambdas: a build without the choice returns before it opens the question's file or any other ([debugBuild]); a look already taken is not taken again. */
        internal fun lookAt(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG, open: () -> PanelQuestionStore, install: () -> PanelChoice.Install) {
            if (!PanelChoice.enabled(debugBuild)) return
            val store = open()
            if (store.question() != PanelChoice.Question.UNSEEN) return
            store.look(install(), debugBuild)
        }
    }
}
