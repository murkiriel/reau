package com.reau.app.dash.video

/**
 * Which AVC encoder makes the video for the dash (the rider's experimental choice, 26/11/2026): [PHONE], the one the phone's own list puts first
 * ([EncoderOrder.names]: the hardware encoder, which is what the app has always used), or [SOFTWARE], the software encoder Android ships with.
 *
 * Why it exists: the two pilots whose dash restarts a minute into the transmission both have the MediaTek hardware encoder, which does not take
 * constant bitrate and makes keyframes 4 to 10 times bigger than the Qualcomm one; the dash decodes H.264 in software, so a bigger frame is more
 * work for it. Asking the same phone for Android's software encoder tells whether the encoder matters at all. The hypothesis was that it keeps a constant bitrate and makes smaller
 * keyframes (review of 26/11/2026, S7); the test on a MediaTek phone (03/12/2026) refuted it (keyframes of 22 to 25 kB against 26.7 kB, the processor at 29 % against 28 %) and
 * showed something else: the dash's picture stopped freezing with the software encoder, which is why it is the default there ([com.reau.app.settings.MediaTekPhone]); on a phone with another processor (03/12/2026) it made keyframes 2 to 3 times larger, with a similar processor use.
 * Read when the video opens, so a change counts from the next stream.
 */
enum class VideoEncoder { PHONE, SOFTWARE }
