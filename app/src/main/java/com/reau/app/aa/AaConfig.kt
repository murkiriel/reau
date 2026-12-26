package com.reau.app.aa

import com.reau.app.video.AaAnchor
import com.reau.app.video.AaMargins

/**
 * The frame Android Auto renders for REau: 800×480, the smallest it has, and always this one.
 */
object AaVideo {
    const val WIDTH = 800
    const val HEIGHT = 480
}

/**
 * The sizes of coded frame REau asks Android Auto for: the dash's [LANDSCAPE_800X480] always, and the Tripper Pod mode's: the two upright ones and the two landscape ones of the phone on its side
 * (H.264 only: the larger upright sizes of the protocol are H.265). Android Auto picks a frame by this size alone; the margins ([AaMargins]) then shape its usable area.
 */
enum class AaVideoSize(val width: Int, val height: Int) {
    LANDSCAPE_800X480(AaVideo.WIDTH, AaVideo.HEIGHT),
    PORTRAIT_720X1280(720, 1280),
    PORTRAIT_1080X1920(1080, 1920),
    LANDSCAPE_1280X720(1280, 720),
    LANDSCAPE_1920X1080(1920, 1080),
    ;

    /** Taller than wide: the upright sizes of the Tripper Pod's picture. */
    val portrait: Boolean get() = height > width

    /** The dash's own size, the one the Tripper Pod falls back to ([com.reau.app.service.PodVideoFallback]); the other sizes are the pod's. */
    val dash: Boolean get() = this == LANDSCAPE_800X480

    /** `720x1280`, the way the logs and Android Auto's own SPS line write a size. */
    val label: String get() = "${width}x$height"
}

/**
 * The kind of vehicle the head unit says it is in (the rider's choice "Moto" or "Carro" of the settings' group "Avançado"): Android Auto picks the routes by it where it has more than one kind.
 */
enum class AaVehicle { MOTORCYCLE, CAR }

/**
 * What this head unit asks of Android Auto, decided before a session starts (it goes out in the service discovery
 * response and cannot change during a session).
 *
 * [video] is the coded frame asked for ([AaVideoSize]): the landscape one the dash always uses, or an upright one for the Tripper Pod mode, whose [anchor] says where Android Auto is
 * supposed to draw inside it when [margins] are announced (only the pod's picture and touch read it; the dash's rule is the centred one of [AaMargins.contentRect]).
 * [density] is the dots per inch announced: the higher, the larger Android Auto draws buttons and text.
 * [margins] make Android Auto draw its screen in a smaller, centred area of the frame ([AaMargins]).
 * [navigation] announces the navigation status channel: Android Auto then sends turn-by-turn guidance.
 * [media] announces the music status channel: Android Auto then sends what is playing. [phone] announces the
 * phone status channel: Android Auto then sends the calls, with the caller. [protocolMinor] is the protocol
 * version asked in the handshake, 1.[protocolMinor] (1.7 behind a test switch, else 1.2). [versionRequests] is how many times that request
 * may be sent while no answer comes ([VERSION_REQUESTS]; more only in the transport's tests).
 * [googleHeadUnit] is the identity the head unit announces: REau's own, as the 0.4.1 release always announced it (`false`, the default of every build), or Google's emulator "Desktop Head Unit"
 * (`true`, the rider's switch "Apresentar-se como Desktop Head Unit do Google" in the settings' group "Avançado", on by default in the Dev build only). Like the rest of this class it is told once, when a session begins.
 * [vehicle] is the kind of vehicle announced, a motorcycle unless the rider chose "Carro"; each kind has its own vehicle id, under either identity.
 */
data class AaConfig(
    val density: Int = 160,
    val margins: AaMargins = AaMargins.NONE,
    val video: AaVideoSize = AaVideoSize.LANDSCAPE_800X480,
    val anchor: AaAnchor = AaAnchor.CENTER,
    val navigation: Boolean = false,
    /** Announce a touch screen (the phone's "Tela do Android Auto" touches Android Auto). */
    val touch: Boolean = false,
    /** The song on the dash's own music card. */
    val media: Boolean = false,
    /** The caller on the dash's own call card. */
    val phone: Boolean = false,
    /** For the web server: announce the media and guidance sinks, so Android Auto sends those sounds to REau. */
    val audio: Boolean = false,
    val googleHeadUnit: Boolean = false,
    val vehicle: AaVehicle = AaVehicle.MOTORCYCLE,
    /** Ask for the frame in high resolution ([AaHighRes]); the other values stay in the 800×480 of [AaVideo] and are taken to the frame only when they go out. */
    val highRes: Boolean = false,
    val protocolMinor: Int = Messages.MINOR_DEFAULT,
    val versionRequests: Int = VERSION_REQUESTS,
) {
    companion object {
        /**
         * The version request is sent once, and the handshake waits its whole budget for the answer. REau talks to Android Auto's
         * head unit server over a socket: a socket delivers a request or drops the link, so a resend there reaches the server
         * only as a duplicate, and open-headunit measured (commit 68c2bbb5, on Android Auto 18.0) that a duplicate leaves the
         * server answering nobody until it is stopped and started again. It was three (2 s apart) until 30/10/2026; in 659
         * handshakes of the ride logs (Android Auto 17.8 and 17.9) a resend never rescued one, and three slow answers (6 to 9 s)
         * came to all three requests at once.
         */
        const val VERSION_REQUESTS = 1
    }
}
