package com.reau.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import com.reau.app.MainActivity
import com.reau.app.R

/**
 * The projection's ongoing notification: what it says for each headline ([contentFor]), and the notification
 * itself, which opens the app and has a button that switches the projection off and one that marks the log;
 * [subText] says the last mark was taken.
 */
@Suppress("TooManyFunctions") // one small function per notice; splitting them would only scatter the same thing
object ProjectionNotification {
    const val ID = 5301
    private const val ID_NO_DASH = 5302
    private const val ID_DASH_STUCK = 5303
    private const val ID_PHONE_HOT = 5304
    private const val ID_BIND_REFUSED = 5305
    private const val ID_WIFI_OFF = 5306
    private const val ID_DASH_TAKEN = 5307
    private const val ID_DASH_SILENT = 5308
    private const val ID_BATTERY_LOW = 5309
    private const val ID_AA_REPAIR = 5310
    private const val ID_PICTURE_QUESTION = 5311

    /** The extra of the intent that opens [MainActivity] and, from there, Android Auto's settings: the tap on the notice of the guided repair. */
    const val EXTRA_OPEN_AA_SETTINGS = "com.reau.app.OPEN_AA_SETTINGS"
    private const val CHANNEL_ID = "reau_projection"

    /** The channel of the notices that must be heard with the phone's screen off in a pocket: high importance, sound and vibration. */
    internal const val ALERT_CHANNEL_ID = "reau_alert"
    private val ALERT_VIBRATION = longArrayOf(0, 400, 200, 400, 200, 400)

    /**
     * [card]: the wallpaper mode, which waits for the dash alone (there is no Android Auto in it). [pod]: the Tripper Pod mode ([Projection.podMode] of the run), which has no dash to wait for:
     * the wait says Android Auto alone. The dash mode's words are what they were.
     */
    fun contentFor(headline: Headline, card: Boolean = false, pod: Boolean = false): Pair<Int, Int> = when (headline) {
        Headline.PREPARING -> R.string.notif_title_preparing to R.string.notif_text_preparing
        Headline.CONNECTING -> R.string.notif_title_connecting to
            (if (card) R.string.notif_text_connecting_wallpaper else if (pod) R.string.notif_text_connecting_pod else R.string.notif_text_connecting)
        Headline.ANDROID_AUTO_SERVER_OFF -> R.string.notif_title_server_off to R.string.notif_text_server_off
        Headline.ANDROID_AUTO_UNRESPONSIVE -> R.string.notif_title_unresponsive to R.string.notif_text_unresponsive
        Headline.ANDROID_AUTO_REPAIR -> R.string.notif_title_aa_repair to R.string.notif_text_aa_repair
        Headline.ANDROID_AUTO_CLOSING_PREVIOUS -> R.string.notif_title_closing_previous to R.string.notif_text_closing_previous
        Headline.ANDROID_AUTO_NOT_CALLING -> R.string.notif_title_not_calling to R.string.notif_text_not_calling
        Headline.ANDROID_AUTO_NO_VIDEO -> R.string.notif_title_no_video to R.string.notif_text_no_video
        Headline.ANDROID_AUTO_IMAGE_STALE -> R.string.notif_title_image_stale to R.string.notif_text_image_stale
        Headline.DASH_LOST -> R.string.notif_title_dash_lost to R.string.notif_text_dash_lost
        Headline.DASH_SEARCHING -> R.string.notif_title_dash_searching to R.string.notif_text_dash_searching
        Headline.DASH_JOIN_ASK -> R.string.notif_title_dash_searching to R.string.notif_text_dash_join_ask
        Headline.DASH_ASK_SPENT -> R.string.headline_dash_gave_up to R.string.notif_text_dash_gave_up
        Headline.DASH_UNSEEN -> R.string.notif_title_dash_name_needed to R.string.notif_text_dash_name_needed
        Headline.STREAMING -> R.string.notif_title_streaming to R.string.notif_text_streaming
        // The screen's own words.
        Headline.DASH_ANALOG -> R.string.headline_dash_analog to R.string.sub_dash_analog
        Headline.NETWORK_SERVER -> R.string.notif_title_network_server to R.string.notif_text_network_server
        // The notification only lives while the service does: stopped is the moment it goes.
        Headline.CARD -> R.string.notif_title_card to R.string.notif_text_card
        Headline.DASH_TAKEN -> R.string.notif_title_dash_taken to R.string.notif_text_dash_taken
        Headline.DASH_NAME_NEEDED -> R.string.notif_title_dash_name_needed to R.string.notif_text_dash_name_needed
        Headline.STOPPING -> R.string.notif_title_stopping to R.string.notif_text_stopping_now
        Headline.WIFI_OFF -> R.string.notif_title_wifi_off to R.string.notif_text_wifi_off
        Headline.POD_SEARCHING -> R.string.notif_title_pod_searching to R.string.notif_text_pod_searching
        Headline.POD_BLUETOOTH_OFF -> R.string.notif_title_pod_bluetooth_off to R.string.notif_text_pod_bluetooth_off
        Headline.POD_PIN_NEEDED -> R.string.notif_title_pod_pin_needed to R.string.notif_text_pod_pin_needed
        Headline.POD_READY -> R.string.notif_title_pod_ready to R.string.notif_text_pod_ready
        Headline.POD_LOST -> R.string.notif_title_pod_lost to R.string.notif_text_pod_lost
        Headline.POD_GAVE_UP -> R.string.notif_title_pod_gave_up to R.string.notif_text_pod_gave_up
        Headline.STOPPED, Headline.PROBLEM -> R.string.status_stopped to R.string.notif_text_stopping
    }

    /**
     * Two redesign proposals, each behind a switch that is easy to turn off: the
     * notification's colour by state, and the time since the start counted by the notification itself.
     */
    const val COLOR_BY_STATE = true
    const val CHRONOMETER = true

    private const val GOLD = 0xFFE1AD01.toInt()
    private const val WARNING = 0xFFC26A22.toInt()
    private const val ERROR = 0xFFD64A4A.toInt()

    /** Ouro on the happy path; Atenção while the dash is tried again; Erro while something waits for the rider. */
    fun colorFor(headline: Headline): Int = when (headline) {
        Headline.DASH_LOST, Headline.ANDROID_AUTO_IMAGE_STALE, Headline.ANDROID_AUTO_CLOSING_PREVIOUS, Headline.POD_LOST -> WARNING
        Headline.ANDROID_AUTO_SERVER_OFF, Headline.ANDROID_AUTO_UNRESPONSIVE, Headline.ANDROID_AUTO_REPAIR, Headline.ANDROID_AUTO_NOT_CALLING,
        Headline.ANDROID_AUTO_NO_VIDEO, Headline.DASH_TAKEN, Headline.DASH_NAME_NEEDED,
        Headline.DASH_ASK_SPENT, Headline.DASH_UNSEEN, Headline.WIFI_OFF, Headline.POD_PIN_NEEDED, Headline.POD_GAVE_UP -> ERROR
        Headline.POD_BLUETOOTH_OFF -> ERROR
        else -> GOLD
    }

    /** The wall-clock time the projection started, from its [startedElapsed] start and the clocks of now. */
    fun startedWall(startedElapsed: Long, nowElapsed: Long, nowWall: Long): Long = nowWall - (nowElapsed - startedElapsed)

    /**
     * Whether a channel that already exists must be created again to carry today's [name] and [description]. Android keeps a channel's
     * importance, sound and vibration from its creation (the rider's own settings win), but takes a new name and description from a second
     * `createNotificationChannel` with the same id; it was not called while the channel existed, so a text changed in an update (or a language chosen later)
     * never reached the channel's page in the system's settings. Nothing is asked when both are already today's.
     */
    internal fun channelTextStale(existingName: CharSequence?, existingDescription: String?, name: String, description: String): Boolean =
        existingName?.toString() != name || existingDescription != description

    /** One channel, low importance (no sound, no pop-up). Its name and description follow the texts of today. */
    fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val name = context.getString(R.string.notif_channel_name)
        val description = context.getString(R.string.notif_channel_desc)
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null && !channelTextStale(existing.name, existing.description, name, description)) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, name, NotificationManager.IMPORTANCE_LOW).apply { this.description = description },
        )
    }

    @Suppress("LongParameterList") // the run's mode (the wallpaper's, the pod's) rides along with the headline and the marks
    fun build(
        context: Context, headline: Headline, subText: String? = null, startedElapsed: Long? = null, card: Boolean = false, pod: Boolean = false,
    ): Notification {
        val (title, text) = contentFor(headline, card, pod)
        // The notice of the guided repair opens Android Auto's settings by the app (the rider's way back is then noted, to dial at once); the others open the app.
        val open = if (headline == Headline.ANDROID_AUTO_REPAIR) openAaSettings(context) else PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            context, 1, Intent(context, ProjectionService::class.java).setAction(ProjectionService.ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val mark = PendingIntent.getService(
            context, 2, Intent(context, ProjectionService::class.java).setAction(ProjectionService.ACTION_MARK), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(context, CHANNEL_ID)
            .setContentTitle(context.getString(title))
            .setContentText(context.getString(text))
            // The longer texts (the dash lost: what to do after a minute) are shown whole when the notification is opened.
            .setStyle(Notification.BigTextStyle().bigText(context.getString(text)))
            .setSmallIcon(R.drawable.ic_stat_reau)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, context.getString(R.string.notif_action_stop), stop).build())
            .addAction(Notification.Action.Builder(null, context.getString(R.string.notif_action_mark), mark).build())
            .setSubText(subText)
            .apply {
                // A debug build's tool, while the dash receives the picture: "Recover the dash's picture". A release never has this action.
                if (PanelRecoveryUi.actionShown(headline, card)) {
                    val recover = serviceIntent(context, 3, ProjectionService.ACTION_RECOVER)
                    addAction(Notification.Action.Builder(null, context.getString(R.string.notif_action_recover), recover).build())
                }
            }
            .apply {
                // Android 12 and later may hold a foreground service's notification back for a moment after the service starts: this one is
                // the rider's only sign that the projection is on, so it is asked to be shown at once.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                if (COLOR_BY_STATE) setColor(colorFor(headline))
                if (CHRONOMETER && startedElapsed != null) {
                    setUsesChronometer(true)
                    setShowWhen(true)
                    setWhen(startedWall(startedElapsed, SystemClock.elapsedRealtime(), System.currentTimeMillis()))
                }
            }
            .build()
    }

    private fun serviceIntent(context: Context, code: Int, action: String): PendingIntent =
        PendingIntent.getService(context, code, Intent(context, ProjectionService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)

    /**
     * The question after a press of "Recover the dash's picture" (a debug build's tool): "Did the picture come back?", with Yes and No, answered when the rider can.
     * Quiet (the projection's low channel), not ongoing, and the rider can leave it: that is "no answer". The pilot's words are the best effort of the tool.
     */
    fun showPictureQuestion(context: Context) {
        if (!com.reau.app.BuildConfig.DEBUG) return
        createChannel(context)
        val text = context.getString(R.string.recover_question_text)
        val yes = Notification.Action.Builder(null, context.getString(R.string.recover_yes), answer(context, 4, ProjectionService.ACTION_RECOVER_YES)).build()
        val no = Notification.Action.Builder(null, context.getString(R.string.recover_no), answer(context, 5, ProjectionService.ACTION_RECOVER_NO)).build()
        context.getSystemService(NotificationManager::class.java).notify(
            ID_PICTURE_QUESTION,
            Notification.Builder(context, CHANNEL_ID)
                .setContentTitle(context.getString(R.string.recover_question_title))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setSmallIcon(R.drawable.ic_stat_reau)
                .addAction(yes)
                .addAction(no)
                .build(),
        )
    }

    private fun answer(context: Context, code: Int, action: String) = serviceIntent(context, code, action)

    /** Takes the question away (answered, asked again, or the projection ended). */
    fun cancelPictureQuestion(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID_PICTURE_QUESTION)
    }

    /** Told once, apart from the ongoing one (which goes with the service): the projection stopped because the dash (with [pod], the Tripper Pod) stayed gone. */
    fun showStoppedNoDash(context: Context, minutes: Int, pod: Boolean = false) {
        createChannel(context)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val words = if (pod) R.plurals.notif_text_no_pod_stopped else R.plurals.notif_text_no_dash_stopped
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notif_title_no_dash_stopped))
            .setContentText(context.resources.getQuantityString(words, minutes, minutes))
            .setSmallIcon(R.drawable.ic_stat_reau)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_NO_DASH, notification)
    }

    /** The channel of the notices to be heard (the dash hung): the projection's own is low importance, with no sound. */
    fun createAlertChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val name = context.getString(R.string.notif_alert_channel_name)
        val description = context.getString(R.string.notif_alert_channel_desc)
        val existing = manager.getNotificationChannel(ALERT_CHANNEL_ID)
        // An existing channel keeps its sound and vibration (the rider's, if changed); only its name and description are renewed ([channelTextStale]).
        if (existing != null && !channelTextStale(existing.name, existing.description, name, description)) return
        manager.createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL_ID, name, NotificationManager.IMPORTANCE_HIGH).apply {
                this.description = description
                enableVibration(true)
                vibrationPattern = ALERT_VIBRATION
            },
        )
    }

    /**
     * The alert channel's name and description renewed when it already exists (it is not created here: a rider who never had an alert has no such
     * channel in the system's settings, and one is not added just because a projection started).
     */
    fun refreshAlertChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(ALERT_CHANNEL_ID) != null) createAlertChannel(context)
    }

    /**
     * Whether an intent of the activity that carries [EXTRA_OPEN_AA_SETTINGS] ([asked]) is a tap to act on. Not one given back by the system: a [recreated]
     * activity (saved state) and one opened from the recent apps ([fromHistory]) get the intent that first launched them, with the extra still in it after the
     * process died. A new tap comes by a first creation or by onNewIntent, neither of the two (a dead process too: recreated first, then given the new intent).
     */
    fun opensAaSettings(asked: Boolean, recreated: Boolean = false, fromHistory: Boolean = false): Boolean = asked && !recreated && !fromHistory

    /** Whether [intent] is a tap to act on ([opensAaSettings]). The extra is taken off it, which changes only this process's copy of the intent. */
    fun takesAaSettingsTap(intent: Intent?, recreated: Boolean, fromHistory: Boolean): Boolean {
        if (intent == null) return false
        val asked = intent.getBooleanExtra(EXTRA_OPEN_AA_SETTINGS, false)
        intent.removeExtra(EXTRA_OPEN_AA_SETTINGS)
        return opensAaSettings(asked, recreated, fromHistory)
    }

    /** The tap that opens the app, which then opens Android Auto's settings ([EXTRA_OPEN_AA_SETTINGS]); the same intent for the ongoing notice and the alert. */
    private fun openAaSettings(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 4,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_OPEN_AA_SETTINGS, true),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * Told once, in the alert channel so it is heard with the screen off in a pocket, when Android Auto's server stays mute after a change of the USB (two
     * negotiations in a row: [com.reau.app.aa.GuidedRepair]): what to tap, in Android Auto's own menu. The tap opens Android Auto's settings. [clearAaRepair] takes it
     * away when Android Auto answers or the projection ends.
     */
    fun showAaRepair(context: Context) {
        createAlertChannel(context)
        val text = context.getString(R.string.notif_text_aa_repair)
        val notification = Notification.Builder(context, ALERT_CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notif_title_aa_repair))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSmallIcon(R.drawable.ic_stat_reau)
            .setCategory(Notification.CATEGORY_ERROR)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(ERROR)
            .setContentIntent(openAaSettings(context))
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_AA_REPAIR, notification)
    }

    /** Android Auto answered (or the projection is off): the notice of [showAaRepair] goes. */
    fun clearAaRepair(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID_AA_REPAIR)
    }

    /**
     * Told once for an absence of the dash, apart from the ongoing notification: the dash's Wi-Fi is in the air and refuses every join, which
     * only turning the bike's ignition off and on clears (01/11/2026: 3 min 54 s with the picture gone and the rest of the dash working).
     * Sound and vibration, because the phone's screen is off. [clearDashStuck] takes it away when the dash is back.
     * The words say to turn the ignition off, WAIT ABOUT 20 SECONDS and turn it on (owner's field test of 26/11/2026): a quick off and on leaves the dash on the same
     * channel, still refusing; the slow one makes it start from zero on another channel, and REau joins it in 1.4 s.
     */
    fun showDashStuck(context: Context) {
        createAlertChannel(context)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val text = context.getString(R.string.notif_text_dash_stuck)
        val notification = Notification.Builder(context, ALERT_CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notif_title_dash_stuck))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSmallIcon(R.drawable.ic_stat_reau)
            .setCategory(Notification.CATEGORY_ERROR)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(ERROR)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_DASH_STUCK, notification)
    }

    /**
     * Told once per run of refusals ([BindRefusals.TELL_AT] in a row), in the alert channel: Android keeps refusing the dash's network (a VPN, a
     * "smart" switch to mobile data, a network set aside), and REau alone cannot clear that. [clearBindRefused] takes it away when a bind works.
     */
    fun showBindRefused(context: Context) {
        createAlertChannel(context)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val text = context.getString(R.string.notif_text_bind_refused)
        val notification = Notification.Builder(context, ALERT_CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notif_title_bind_refused))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSmallIcon(R.drawable.ic_stat_reau)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(WARNING)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_BIND_REFUSED, notification)
    }

    /** A socket was bound to the dash's network (or the projection is off): the notice of [showBindRefused] goes. */
    fun clearBindRefused(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID_BIND_REFUSED)
    }

    /**
     * Told once per heating of the phone ([BatteryHeatWatch]), in the alert channel so it is heard with the screen off in a pocket: the battery is at
     * [tempC] degrees and the rider can do something about it (out of the sun, out of the closed pocket, charger off). [clearPhoneHot] takes it away.
     */
    fun showPhoneHot(context: Context, tempC: Int) {
        createAlertChannel(context)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val text = context.getString(R.string.notif_text_phone_hot, tempC)
        val notification = Notification.Builder(context, ALERT_CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notif_title_phone_hot))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSmallIcon(R.drawable.ic_stat_reau)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(WARNING)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_PHONE_HOT, notification)
    }

    /**
     * Told while the phone's Wi-Fi radio is off (the dash's network cannot be joined; Android does not let an app switch the radio on), in the alert channel so
     * it is heard with the screen off in a pocket. Its button opens Android's Wi-Fi panel ([WifiPanel]) and, being a button of an Activity, goes by a
     * `PendingIntent.getActivity`. [clearWifiOff] takes it away when the radio is on again or the projection is off.
     */
    fun showWifiOff(context: Context) {
        createAlertChannel(context)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val panel = PendingIntent.getActivity(context, 3, WifiPanel.intent(), PendingIntent.FLAG_IMMUTABLE)
        val text = context.getString(R.string.notif_text_wifi_off)
        val notification = Notification.Builder(context, ALERT_CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notif_title_wifi_off))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSmallIcon(R.drawable.ic_stat_reau)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(ERROR)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, context.getString(R.string.action_wifi_on), panel).build())
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_WIFI_OFF, notification)
    }

    /** The radio is on again (or the projection is off): the notice of [showWifiOff] goes. */
    fun clearWifiOff(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID_WIFI_OFF)
    }

    /**
     * Told once for an episode in which another app holds the dash's port (UDP 2002; the tries 2 to 30 s apart say nothing more): in the alert channel,
     * since the rider cannot see the screen while riding. [clearDashTaken] takes it away when REau connects or the projection ends.
     */
    fun showDashTaken(context: Context) = showAlert(context, ID_DASH_TAKEN, R.string.notif_title_dash_taken, R.string.notif_text_dash_taken_alert)

    /** REau connected (or the projection is off): the notice of [showDashTaken] goes. */
    fun clearDashTaken(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID_DASH_TAKEN)
    }

    /**
     * Told once for a run of sessions in which the dash, with its Wi-Fi up, stops answering ([com.reau.app.dash.SilentDash]): switching the
     * bike's ignition off and on is what clears it. [clearDashSilent] takes it away when the dash talks again or the projection ends.
     */
    fun showDashSilent(context: Context) = showAlert(context, ID_DASH_SILENT, R.string.notif_title_dash_silent, R.string.notif_text_dash_silent)

    /** The projection is over: the notice of [showBatteryLow] goes. */
    fun clearBatteryLow(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID_BATTERY_LOW)
    }

    /** The dash talks again (or the projection is off): the notice of [showDashSilent] goes. */
    fun clearDashSilent(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID_DASH_SILENT)
    }

    /**
     * Told once per fall, and once more for a cable that does not keep up (armed again after a rise to 20 %) when the phone's battery is at [pct] percent with no charger, or falling with one that does not keep up ([plugged]; [BatteryLowWatch]), in the alert channel so it is heard with the
     * screen off in a pocket (the ride of 25/11/2026 went from 12 % to 4 % in 2 minutes and the phone shut REau down). Nothing is posted when the rider has
     * the app's notifications off (Android 13 and later: no POST_NOTIFICATIONS); the answer says whether it was posted, for the ride log. It stays while the
     * projection runs (a resume after a death by the system keeps it, and does not post it again); [clearBatteryLow] takes it away when the projection ends, so a
     * notice about a ride that is over (and a phone that may be charging by now) is not left in the bar (26/11/2026).
     */
    fun showBatteryLow(context: Context, pct: Int, plugged: Boolean): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return false
        createAlertChannel(context)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val text = context.getString(if (plugged) R.string.notif_text_battery_low_plugged else R.string.notif_text_battery_low, pct)
        val notification = Notification.Builder(context, ALERT_CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notif_title_battery_low))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSmallIcon(R.drawable.ic_stat_reau)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(ERROR)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(ID_BATTERY_LOW, notification)
        return true
    }

    /** One notice in the alert channel (sound and vibration), in the colour of a warning; its tap opens the app. */
    internal fun showAlert(context: Context, id: Int, title: Int, text: Int) {
        createAlertChannel(context)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val words = context.getString(text)
        val notification = Notification.Builder(context, ALERT_CHANNEL_ID)
            .setContentTitle(context.getString(title))
            .setContentText(words)
            .setStyle(Notification.BigTextStyle().bigText(words))
            .setSmallIcon(R.drawable.ic_stat_reau)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(WARNING)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(id, notification)
    }

    /** The phone cooled down (or the projection is off): the notice of [showPhoneHot] goes. */
    fun clearPhoneHot(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID_PHONE_HOT)
    }

    /** The dash is back (or the projection is off): the notice of [showDashStuck] goes. */
    fun clearDashStuck(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID_DASH_STUCK)
    }

    /** Shows [headline] in place of the last one; nothing for a stopped projection, whose service is going. */
    @Suppress("LongParameterList") // as [build]
    fun show(context: Context, headline: Headline, subText: String? = null, startedElapsed: Long? = null, card: Boolean = false, pod: Boolean = false) {
        if (headline == Headline.STOPPED || headline == Headline.PROBLEM) return
        context.getSystemService(NotificationManager::class.java).notify(ID, build(context, headline, subText, startedElapsed, card, pod))
    }
}
