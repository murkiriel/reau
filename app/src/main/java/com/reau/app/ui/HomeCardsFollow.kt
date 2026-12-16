package com.reau.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.reau.app.data.RideDiagnostics
import com.reau.app.dash.DashPairing
import com.reau.app.service.Phase
import com.reau.app.service.Projection

// What the main screen's two cards follow behind its back (06/12/2026): the "First steps" card follows the projection and the "New version" card follows what "Check now" and the
// daily job keep. Apart from MainActivity, which had grown past what detekt allows a class.

/**
 * The "New version" card of the main screen ([com.reau.app.update.UpdateCard.shown]): the last good answer of the check for updates and the version dismissed are read from
 * [homeCards] again whenever a key of [refresh] changes (REau back in front, a screen left) and whenever they are written ([com.reau.app.settings.HomeCardsStore.watch]: the daily job
 * writes them behind this screen), and compared with this
 * app, so the card goes by itself once the app is updated. Gives the card (null while there is none) and the "Dismiss" for the version it is about, which never touches the
 * record of what the notice told ([com.reau.app.update.UpdateNoticeAndroid]).
 */
@androidx.compose.runtime.Composable
internal fun rememberUpdateCard(homeCards: com.reau.app.settings.HomeCardsStore, refresh: List<Any>): Pair<com.reau.app.update.UpdateCardInfo?, () -> Unit> {
    var answer by remember { mutableStateOf(homeCards.updateAnswer()) }
    var dismissed by remember { mutableStateOf(homeCards.dismissedUpdate()) }
    androidx.compose.runtime.LaunchedEffect(refresh) {
        answer = homeCards.updateAnswer()
        dismissed = homeCards.dismissedUpdate()
    }
    // The daily job writes the answer behind the screen, with REau open on the home screen: the card follows it at once.
    androidx.compose.runtime.DisposableEffect(homeCards) {
        val watch = homeCards.watch {
            answer = homeCards.updateAnswer()
            dismissed = homeCards.dismissedUpdate()
        }
        onDispose { watch.close() }
    }
    val installed = com.reau.app.update.ReleaseCheck.Installed(
        com.reau.app.BuildConfig.DEBUG, com.reau.app.BuildConfig.GIT_COMMIT, com.reau.app.BuildConfig.GIT_COMMIT_TIME_MS,
    )
    val card = com.reau.app.update.UpdateCard.shown(answer, com.reau.app.BuildConfig.VERSION_NAME, installed, dismissed)
    return card to {
        card?.let {
            RideDiagnostics.log("ui", "the rider dismissed the new version card (${it.key})")
            homeCards.dismissUpdate(it.key)
            dismissed = it.key
        }
        Unit
    }
}

/**
 * The "First steps" card's state follows the projection ([com.reau.app.settings.FirstSteps.next]): done the first time Android Auto is active and the dash ready (in the pod mode, the pod ready), and decided
 * at the first look (pending for a rider who never joined the dash's Wi-Fi from REau, done for one who did). A change is kept ([homeCards]) and handed to [onChange].
 */
@androidx.compose.runtime.Composable
internal fun FollowFirstSteps(
    projection: Projection,
    pairingStore: DashPairing,
    homeCards: com.reau.app.settings.HomeCardsStore,
    state: com.reau.app.settings.FirstSteps.State,
    onChange: (com.reau.app.settings.FirstSteps.State) -> Unit,
) {
    val aaActive = projection.androidAuto == com.reau.app.aa.AaLinkState.ACTIVE
    val dashReady = projection.phase == Phase.RUNNING && projection.dash == com.reau.app.service.DashLink.READY
    val podReady = projection.phase == Phase.RUNNING && projection.podMode && projection.pod == com.reau.app.service.PodLink.READY
    androidx.compose.runtime.LaunchedEffect(state, aaActive, dashReady, podReady) {
        val joined = pairingStore.joinedSsid.isNotEmpty()
        val next = com.reau.app.settings.FirstSteps.next(state, joined, aaActive, dashReady, dismissed = false, podReady = podReady)
        if (next != state) {
            homeCards.setFirstSteps(next)
            onChange(next)
        }
    }
}
