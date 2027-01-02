package com.reau.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.bikes.BikeAddition
import com.reau.app.bikes.BikesShown
import com.reau.app.bikes.endLateBikeAdd
import com.reau.app.bikes.heardBikeAddOver
import com.reau.app.dash.DashName
import com.reau.app.dash.DashSighting
import com.reau.app.pod.PodFailure
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import com.reau.app.settings.PanelType
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.PrimaryPowerButton
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.theme.REauSpace
import kotlinx.coroutines.delay

// "Adicionar moto": the page of the motorcycle being added, in the place of "Dados da moto" while one is.

/** The dash's Wi-Fi name as it is kept ([name]; empty until the new one's is seen or typed), and the writing of a typed one ([onName]). */
internal class AddDashName(val name: String, val onName: (String) -> Unit)

/**
 * What "Adicionar moto" has of the app: the dash's Wi-Fi name, the projection, the Pod's PIN that is asked for, its two ways out, and what it draws of what keeps the new one from connecting ([troubles], given the
 * panel's type and whether the dash was found).
 */
internal class BikeAddHost(
    val dash: AddDashName, val projection: Projection, val pinTriesLeft: Int?, val onToggle: () -> Unit, val troubles: @Composable (PanelType, Boolean) -> Unit,
    val onBack: () -> Unit,
)

/** The Pod's PIN in "Adicionar moto": the tries left while it is asked for, and the words under its step. */
internal data class AddPin(val triesLeft: Int? = null, val help: Int? = R.string.moto_add_pin_sub)

/**
 * The words under the PIN's step. A Pod is only to be found for some 30 s after its ignition comes on: after that no PIN ever shows, and nothing else says why. Once the session gave up the ignition
 * does nothing any more, and it is what made it give up that is said; but not with the addition's time [over], when trying again is of no use: the next Ligar is of the motorcycle of before.
 */
internal fun addPin(projection: Projection, triesLeft: Int?, over: Boolean = false) = AddPin(
    triesLeft,
    when {
        projection.pod == PodLink.GAVE_UP && over -> R.string.moto_add_over
        projection.pod == PodLink.GAVE_UP -> when (projection.podFailure) {
            PodFailure.NOT_FOUND -> R.string.sub_pod_not_found
            PodFailure.PIN_REFUSED -> R.string.sub_pod_pin_refused
            PodFailure.PIN_TIMEOUT -> R.string.sub_pod_pin_timeout
            null -> R.string.sub_pod_gave_up
        }
        triesLeft != null -> null
        else -> R.string.moto_add_pin_sub
    },
)

/** What "Adicionar moto" draws: [found] is the new dash's Wi-Fi name known, [typed] that name when the rider typed it (masked), [on] a projection that is not stopped. */
internal data class BikeAddUi(
    val type: PanelType, val minutesLeft: Int, val found: Boolean, val on: Boolean, val stopping: Boolean = false, val pin: AddPin = AddPin(),
    val typed: String? = null,
)

internal class BikeAddActions(
    val onStop: () -> Unit = {}, val onToggle: () -> Unit = {}, val onBack: () -> Unit = {},
    val onPodPin: (String) -> Boolean = com.reau.app.pod.PodPinDesk.shared::submit,
    val onName: (String) -> Unit = {},
)

internal enum class AddStep { DONE, NOW, TODO }

/**
 * The three steps: the ignition, Ligar and the confirmation. The Pod has nothing that says its ignition is on before a Ligar, so its first step is done with the projection on; the last one is never seen done, since the
 * page leaves as the motorcycle connects.
 */
internal fun addSteps(type: PanelType, found: Boolean, on: Boolean): List<AddStep> {
    val done = listOf(if (type == PanelType.DASH) found else on, on, false)
    val now = done.indexOf(false)
    return done.mapIndexed { at, over -> if (over) AddStep.DONE else if (at == now) AddStep.NOW else AddStep.TODO }
}

/** The minutes left of an addition begun at [sinceMs], by the phone's clock, the last one counted whole; 0 when its time ran out. */
internal fun addMinutesLeft(sinceMs: Long, nowMs: Long): Int {
    val left = sinceMs + BikeAddition.MOST_MS - nowMs
    return if (left <= 0 || left > BikeAddition.MOST_MS) 0 else ((left + MINUTE_MS - 1) / MINUTE_MS).toInt()
}

/** [BikeAddScreen] of the motorcycle being added to [bikes]. [onShown] has the page under it be the motorcycle's own, which is what comes when the new one connects. */
@Composable
internal fun BikeAddRoute(bikes: BikesShown, host: BikeAddHost, onStop: () -> Unit, onShown: () -> Unit) {
    val type = bikes.adding ?: return
    val context = LocalContext.current
    LaunchedEffect(Unit) { onShown() }
    val minutes by produceState(addMinutesLeft(bikes.addingSinceMs, System.currentTimeMillis()), bikes.addingSinceMs) {
        while (true) {
            value = addMinutesLeft(bikes.addingSinceMs, System.currentTimeMillis())
            delay(TICK_MS)
        }
    }
    val stopped = host.projection.phase == Phase.STOPPED && !host.projection.stopping
    // The time ran out with this page open and nothing on: what was in use before comes back now.
    LaunchedEffect(minutes == 0, stopped) { if (minutes == 0 && stopped) endLateBikeAdd(context) }
    val found = type == PanelType.DASH && DashName.isDashName(host.dash.name)
    // A name typed by hand says nothing of the ignition. The one typed here is kept; [DashSighting] has it too once this page was left and come back to.
    var byHand by rememberSaveable { mutableStateOf("") }
    val typed = host.dash.name.takeIf { found && (it == byHand || it == DashSighting.enteredName) }
    val now = host.projection
    val pin = addPin(now, host.pinTriesLeft, over = minutes == 0)
    BikeAddScreen(
        BikeAddUi(type, minutes, found, now.phase != Phase.STOPPED, now.stopping, pin, typed?.let(SsidMask::of)),
        BikeAddActions(onStop, host.onToggle, host.onBack, onName = { byHand = it; host.dash.onName(it) }),
    ) { host.troubles(type, found) }
}

@Composable
internal fun BikeAddScreen(ui: BikeAddUi, actions: BikeAddActions, troubles: @Composable () -> Unit = {}) {
    AppTheme {
        var naming by rememberSaveable { mutableStateOf(false) }
        if (naming) DashNameDialog({ naming = false; actions.onName(it) }) { naming = false }
        Column(Modifier.fillMaxSize()) {
            REauTopBar(stringResource(R.string.moto_add_title), actions.onBack, titleTag = "moto_add_title")
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                NewBikeCard(ui, actions.onStop)
                troubles()
                if (ui.pin.triesLeft != null) PodPinWarning(ui.pin.triesLeft, actions.onPodPin)
                AddSteps(ui) { naming = true }
            }
            // Under what scrolls, so that Ligar is always in reach.
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // That the others stay, and that until the new one connects REau goes to none of them.
                val kept = stringResource(R.string.moto_add_kept) + " " + stringResource(R.string.moto_add_others_wait)
                Text(kept, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                PrimaryPowerButton(ui.on, { null }, actions.onToggle, stopping = ui.stopping)
            }
        }
    }
}

/** The gold card: the panel's drawing, how long is left and the way to give it up. */
@Composable
private fun NewBikeCard(ui: BikeAddUi, onStop: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val panel = stringResource(PanelArt.name(ui.type))
    val left = if (ui.minutesLeft > 0) {
        pluralStringResource(R.plurals.moto_add_left, ui.minutesLeft, panel, ui.minutesLeft)
    } else {
        stringResource(R.string.moto_add_late, panel)
    }
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(colors.primary).padding(16.dp).testTag("moto_add_card"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            // All in the text's colour: the drawing's own gold would not show on the card.
            Image(
                painterResource(PanelArt.drawable(ui.type, false)), contentDescription = null, Modifier.size(50.dp),
                colorFilter = ColorFilter.tint(colors.onPrimary),
            )
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                Text(stringResource(R.string.moto_add_new), style = MaterialTheme.typography.headlineSmall, color = colors.onPrimary)
                Text(left, Modifier.testTag("moto_add_left"), style = MaterialTheme.typography.bodyMedium, color = colors.onPrimary)
            }
        }
        Button(
            onStop, Modifier.fillMaxWidth().heightIn(min = REauSpace.touch).testTag("moto_add_stop"), shape = MaterialTheme.shapes.small,
            colors = ButtonDefaults.buttonColors(containerColor = colors.onPrimary, contentColor = colors.primary),
        ) { Text(stringResource(R.string.moto_add_stop)) }
    }
}

@Composable
private fun AddSteps(ui: BikeAddUi, onName: () -> Unit) {
    val steps = addSteps(ui.type, ui.found, ui.on)
    val pod = ui.type == PanelType.POD
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        val (title, sub) = when {
            ui.typed != null -> stringResource(R.string.pairing_known_title) to ui.typed
            ui.found -> stringResource(R.string.moto_add_found) to stringResource(R.string.moto_add_found_sub)
            else -> stringResource(R.string.moto_add_ignition) to stringResource(R.string.moto_add_others_off)
        }
        // Only the Dash has a Wi-Fi name: typed here when the search cannot see it.
        AddStepRow(1, steps[0], title, sub, under = if (pod) null else ({ TypeName(onName) }))
        AddStepRow(2, steps[1], stringResource(R.string.moto_add_ligar), stringResource(R.string.moto_add_ligar_sub))
        AddStepRow(
            3, steps[2], stringResource(if (pod) R.string.moto_add_pin else R.string.moto_add_confirm),
            if (pod) ui.pin.help?.let { stringResource(it) } else stringResource(R.string.moto_add_confirm_sub), last = true,
        )
    }
}

/** One step, read whole with whether it is done, the one now or still to come. */
@Composable
private fun AddStepRow(number: Int, step: AddStep, title: String, sub: String?, last: Boolean = false, under: (@Composable () -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val said = stringResource(
        when (step) {
            AddStep.DONE -> R.string.moto_step_done
            AddStep.NOW -> R.string.moto_step_now
            AddStep.TODO -> R.string.moto_step_todo
        },
    )
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).semantics(mergeDescendants = true) { stateDescription = said }.testTag("moto_step_$number"),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            val mark = if (step == AddStep.TODO) Modifier.border(2.dp, colors.secondary, CircleShape) else Modifier.background(colors.primary, CircleShape)
            Box(Modifier.size(MARK).then(mark), contentAlignment = Alignment.Center) {
                if (step == AddStep.DONE) {
                    MsIcon(R.drawable.ic_ms_check, 20.dp, colors.onPrimary)
                } else {
                    Text("$number", style = MaterialTheme.typography.titleSmall, color = if (step == AddStep.NOW) colors.onPrimary else colors.onSurface)
                }
            }
            if (!last) Box(Modifier.width(2.dp).weight(1f).background(colors.secondary))
        }
        Column(Modifier.weight(1f).padding(bottom = if (last) 0.dp else 26.dp)) {
            Column(Modifier.alpha(if (step == AddStep.DONE) DONE_ALPHA else 1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            under?.invoke()
        }
    }
}

/** Opens [DashNameDialog]. */
@Composable
private fun TypeName(onClick: () -> Unit) {
    TextButton(onClick, Modifier.heightIn(min = REauSpace.touch).testTag("moto_add_name"), contentPadding = PaddingValues(0.dp)) {
        Text(stringResource(R.string.label_ssid_full), color = MaterialTheme.colorScheme.onSurface, textDecoration = TextDecoration.Underline)
    }
}

/** The time of an addition ran out: said once, whenever "Dados da moto" is next on the screen. */
@Composable
internal fun BikeAddOver(bikes: BikesShown?) {
    if (bikes?.addingOver != true) return
    val context = LocalContext.current
    val heard = { heardBikeAddOver(context) }
    val colors = MaterialTheme.colorScheme
    DialogTheme {
        AlertDialog(
            onDismissRequest = heard,
            modifier = Modifier.countsAsTouch(),
            title = { Text(stringResource(R.string.moto_add_over_title)) },
            text = { Text(stringResource(R.string.moto_add_over)) },
            confirmButton = {
                TextButton(heard, Modifier.heightIn(min = REauSpace.touch).testTag("moto_add_over_ok")) {
                    Text(stringResource(android.R.string.ok), color = colors.onSurface)
                }
            },
        )
    }
}

private const val MINUTE_MS = 60_000L
private const val TICK_MS = 1_000L
private const val DONE_ALPHA = 0.7f

/** The circle of a step, which is no touch target. */
private val MARK = 32.dp
