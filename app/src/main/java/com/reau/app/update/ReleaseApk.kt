package com.reau.app.update

import org.json.JSONArray

/**
 * Which file of a release is the APK, and which address may be opened to download it (07/12/2026). REau itself downloads nothing: the address is opened in the browser, and Android
 * downloads it. Only the project's own address is ever opened, under the very tag of the release ([apkUrlOf]); [chooseApk] picks the file by its name. Pure but for [assetsOf]
 * (org.json, which the test JVM lacks), so the JVM tests cover the rest.
 */
internal object ReleaseApk {
    /** The addresses of the APKs that may be opened: the release downloads of the project's own, under the tag of the release (`.../releases/download/v0.4.1/REau-0.4.1.apk`, or `.../releases/download/dev-latest/REau-Dev.apk` for the test build). */
    const val DOWNLOAD_PREFIX = ReleaseCheck.RELEASES_PREFIX + "releases/download/"

    /** The name of the APK of a published release that never changes (the link `releases/latest/download/REau.apk` always has the newest). */
    const val FIXED_APK = "REau.apk"

    /** The name of the test build's APK that never changes: the link `releases/download/dev-latest/REau-Dev.apk` always has the newest REau Dev. */
    const val DEV_FIXED_APK = "REau-Dev.apk"

    private val SAFE_TAG = Regex("[A-Za-z0-9][A-Za-z0-9._+-]*")
    private val APK_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]*\\.apk")

    /** A file of a release: its [name] and the address it is downloaded from, `browser_download_url`. */
    data class Asset(val name: String, val url: String)

    /** The files of a release out of the `assets` of GitHub's answer: what is not an object with a name and an address is left out. */
    fun assetsOf(array: JSONArray?): List<Asset> {
        array ?: return emptyList()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }.map { Asset(it.optString("name", ""), it.optString("browser_download_url", "")) }
    }

    /**
     * [url] if it is the address of an APK of the release [tag] in the project's own repository, else null: exactly
     * `https://github.com/Murkiriel/reau/releases/download/<tag>/<name>.apk`, the tag the very one of the release (never another release's, never another repository, never `http`),
     * and a plain file name (no folder, no `..`, no query, no fragment). It is checked again when a kept answer is used, because the answer is stored.
     */
    fun apkUrlOf(tag: String, url: String): String? {
        val whole = url.trim()
        val wanted = tag.trim()
        val name = whole.removePrefix("$DOWNLOAD_PREFIX$wanted/")
        val tagOk = SAFE_TAG.matches(wanted) && ".." !in wanted
        // A prefix that is not there leaves the whole address in `name`, which no plain file name matches.
        return whole.takeIf { tagOk && APK_NAME.matches(name) && ".." !in name }
    }

    /**
     * The address of the APK to download out of the [assets] of the release [tag]: for the published app (`dev` false) [FIXED_APK] if the release has it, else
     * `REau-<version>.apk` (the tag without its `v`); for the test build [DEV_FIXED_APK] (the file that is always the newest, even if the answer is a day old and a newer Dev has
     * come since: the versioned file of the answer is deleted by then), else the versioned one, `REau-Dev-<commit>.apk` ([DevRelease.commitOf]). Only a file whose address passes
     * [apkUrlOf] and ends with its own name counts; none is null, and the page of the release is opened instead.
     */
    fun chooseApk(tag: String, assets: List<Asset>, dev: Boolean): String? {
        fun urlOf(asset: Asset): String? = apkUrlOf(tag, asset.url)?.takeIf { it.endsWith("/" + asset.name) }
        if (dev) {
            val names = listOf<(String) -> Boolean>({ it == DEV_FIXED_APK }, { DevRelease.commitOf(it) != null })
            return names.firstNotNullOfOrNull { wanted -> assets.firstNotNullOfOrNull { if (wanted(it.name)) urlOf(it) else null } }
        }
        val version = tag.trim().removePrefix("v").removePrefix("V")
        val names = listOf(FIXED_APK, "REau-$version.apk")
        return names.firstNotNullOfOrNull { wanted -> assets.firstNotNullOfOrNull { if (it.name == wanted) urlOf(it) else null } }
    }
}
