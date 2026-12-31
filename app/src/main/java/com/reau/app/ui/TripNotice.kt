package com.reau.app.ui

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.BuildConfig
import com.reau.app.Live
import com.reau.app.R
import com.reau.app.data.LockModeNotice
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.settings.InstallStore
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import com.reau.app.settings.StartAsks
import com.reau.app.settings.WhatsNew
import com.reau.app.trips.TripOpen
import com.reau.app.trips.TripWatch
import com.reau.app.ui.components.KpiIcon
import com.reau.app.ui.components.REauSheet
import com.reau.app.ui.theme.LocalREauStatus
import com.reau.app.ui.theme.REauSpace
import kotlinx.coroutines.delay

/** When the notice of the trips may go up: never before the rider answered it, over anything else of REau's or of Android's, or with the panel projecting. */
internal object TripNoticeLook {
    /** The last version whose update offers the notice. */
    private const val LAST_VERSION = "0.6.0"

    /** The notice is for whoever updates to a version up to [LAST_VERSION]: not for a new install, nor after it, where whoever was not asked records nothing until turning it on. */
    fun offered(bornNew: Boolean, versionName: String): Boolean = !bornNew && notAfter(versionName, LAST_VERSION)

    /** Whether the version of [versionName] is [last] or one before it, each part compared as a number: 0.10.0 is after 0.6.0. */
    private fun notAfter(versionName: String, last: String): Boolean {
        val of = WhatsNew.baseVersion(versionName).split('.').map { it.toIntOrNull() ?: 0 }
        val most = last.split('.').map { it.toIntOrNull() ?: 0 }
        val differs = (0 until maxOf(of.size, most.size)).firstOrNull { of.getOrElse(it) { 0 } != most.getOrElse(it) { 0 } } ?: return true
        return of.getOrElse(differs) { 0 } < most.getOrElse(differs) { 0 }
    }

    /** What is on the screen and what REau is at. */
    data class Screen(
        val resumed: Boolean,
        /** The phone's lock screen or REau's lock mode has the screen, or a Ligar is on its way. */
        val taken: Boolean,
        /** A dialog or a sheet of REau's is open, the news of the version and the donation too. */
        val overlayOpen: Boolean,
        val panelAsking: Boolean,
        val lockNotice: Boolean,
    )

    fun free(screen: Screen): Boolean =
        screen.resumed && !screen.taken && !screen.overlayOpen && !screen.panelAsking && !screen.lockNotice

    fun idle(projection: Projection): Boolean = projection.phase == Phase.STOPPED && !projection.stopping

    /** The settings with the rider's answer to the notice. */
    fun answered(settings: REauSettings, yes: Boolean): REauSettings = settings.copy(tripHistory = yes, tripHistoryAnswered = true)

    /** Whether a [yes] has Android asked for the precise location. */
    fun asksLocation(yes: Boolean, granted: Boolean): Boolean = yes && !granted

    /** Whether leaving the app lets a notice that was left with no answer come back: a turn of the screen is no leaving. */
    fun leftApp(event: Lifecycle.Event, turning: Boolean): Boolean = event == Lifecycle.Event.ON_STOP && !turning
}

/** Whether the rider left the notice with no answer, and it waits to come back. */
internal class TripNoticeState(private val later: MutableState<Boolean>, val idle: Boolean, val offered: Boolean) {
    val putOff: Boolean get() = later.value

    fun putOff() {
        later.value = true
    }
}

/** The accepting of the terms is what has a new install record its trips: the recorder is told, as of a change of the settings ([InstallStore.answeredByBirth]). */
internal fun tripsFromTerms(context: Context) = TripWatch.follow(context, SettingsStore.open(context).load())

/** A notice that was left with no answer comes back once the rider has left the app, or a projection is over, seen from here whatever screen is on show. */
@Composable
internal fun rememberTripNotice(projection: Projection): TripNoticeState {
    val later = rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val offered = remember { TripNoticeLook.offered(InstallStore.open(context).bornNew(), BuildConfig.VERSION_NAME) }
    val state = TripNoticeState(later, TripNoticeLook.idle(projection), offered)
    val activity = context as? Activity
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val watch = LifecycleEventObserver { _, event -> if (TripNoticeLook.leftApp(event, activity?.isChangingConfigurations == true)) later.value = false }
        lifecycle.addObserver(watch)
        onDispose { lifecycle.removeObserver(watch) }
    }
    SideEffect { if (!state.idle) later.value = false }
    return state
}

/**
 * The notice of the trips, over the main screen: put here while that screen is on show. It goes up once nothing else has the screen, looked at again every [LOOK_MS] until then. A yes turns the trips on and asks
 * Android for the precise location when it is missing, a no turns them off; leaving it with back or a tap outside is neither.
 */
@Composable
internal fun TripNoticeOnMain(state: TripNoticeState, live: Live) {
    val activity = live.activity
    val settings = live.settings
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var up by remember { mutableStateOf(false) }
    // The page of a file that was opened is over the main screen, and the notice would be over it: it waits until that is closed.
    val file by TripOpen.state.collectAsStateWithLifecycle()
    val wanted = state.offered && !settings.tripHistoryAnswered && !state.putOff && state.idle && file == null
    LaunchedEffect(wanted) {
        if (!wanted) up = false
        while (wanted && !up) {
            delay(LOOK_MS)
            val taken = !activity.phoneUnlocked() || activity.lockMode.active || activity.quickStartPending
            up = TripNoticeLook.free(
                TripNoticeLook.Screen(
                    resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED), taken = taken, overlayOpen = OpenWindows.any,
                    panelAsking = PanelAsk.asking.value, lockNotice = LockModeNotice.pending.value != null,
                ),
            )
        }
    }
    if (wanted && up) {
        TripNotice(onDismiss = { state.putOff() }, onAnswer = { yes ->
            live.saveSettings(TripNoticeLook.answered(settings, yes))
            val granted = activity.checkSelfPermission(StartAsks.FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (TripNoticeLook.asksLocation(yes, granted)) activity.askRuntime(StartAsks.LOCATION)
        })
    }
}

/**
 * The sheet itself: what the recording is for, one line each, and the two answers. It scrolls where the screen is low or the letters large. It is put over the main screen and not inside it, so it brings
 * REau's theme, as the lock mode's notice does: Android's own colours and type would be on it.
 */
@Composable
internal fun TripNotice(onAnswer: (Boolean) -> Unit, onDismiss: () -> Unit) = LockModeNoticeTheme {
    REauSheet(onDismiss, "trip_notice") {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp), Arrangement.spacedBy(12.dp)) {
            Way()
            val colors = MaterialTheme.colorScheme
            Text(
                stringResource(R.string.trip_notice_new),
                Modifier.background(colors.primary, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium, color = colors.onPrimary,
            )
            val title = Modifier.semantics { heading() }
            Text(stringResource(R.string.trip_notice_title), title, style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
            Point(R.drawable.ic_ms_map, R.string.trip_notice_way, R.string.trip_notice_way_sub)
            Point(R.drawable.ic_kpi_road, R.string.trip_notice_km, R.string.trip_notice_km_sub)
            Point(R.drawable.ic_ms_share, R.string.trip_notice_share, R.string.trip_notice_share_sub)
            Point(R.drawable.ic_ms_lock, R.string.trip_notice_yours, R.string.trip_notice_yours_sub)
            Text(stringResource(R.string.trip_notice_gps), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            val button = Modifier.fillMaxWidth().heightIn(min = REauSpace.touch)
            Button({ onAnswer(true) }, button.testTag("trip_notice_yes"), shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.trip_notice_yes)) }
            val no = button.testTag("trip_notice_no")
            OutlinedButton({ onAnswer(false) }, no, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.trip_notice_no)) }
        }
    }
}

@Composable
private fun Point(@DrawableRes icon: Int, @StringRes title: Int, @StringRes sub: Int) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        KpiIcon(icon, filled = false)
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(stringResource(sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A made-up way over made-up streets, from a green dot to a red one. It says nothing that the words do not, and a screen reader passes over it. */
@Composable
private fun Way() {
    val colors = MaterialTheme.colorScheme
    val status = LocalREauStatus.current
    Canvas(Modifier.fillMaxWidth().height(96.dp).background(colors.background, RoundedCornerShape(16.dp))) {
        val street = 2.dp.toPx()
        for (at in listOf(0.25f, 0.6f, 0.9f)) {
            drawLine(colors.outlineVariant, Offset(0f, size.height * at), Offset(size.width, size.height * (at - 0.14f)), street)
        }
        for (at in listOf(0.18f, 0.48f, 0.82f)) {
            drawLine(colors.outlineVariant, Offset(size.width * at, 0f), Offset(size.width * (at + 0.06f), size.height), street)
        }
        fun x(part: Float) = size.width * part
        fun y(part: Float) = size.height * part
        val way = Path().apply {
            moveTo(x(0.1f), y(0.82f))
            cubicTo(x(0.2f), y(0.8f), x(0.22f), y(0.52f), x(0.34f), y(0.5f))
            cubicTo(x(0.46f), y(0.48f), x(0.46f), y(0.22f), x(0.6f), y(0.28f))
            cubicTo(x(0.72f), y(0.34f), x(0.68f), y(0.64f), x(0.78f), y(0.6f))
            cubicTo(x(0.88f), y(0.55f), x(0.82f), y(0.28f), x(0.9f), y(0.18f))
        }
        drawPath(way, colors.primary, style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round))
        drawCircle(status.success, 7.dp.toPx(), Offset(x(0.1f), y(0.82f)))
        drawCircle(status.error, 7.dp.toPx(), Offset(x(0.9f), y(0.18f)))
    }
}

private const val LOOK_MS = 700L
