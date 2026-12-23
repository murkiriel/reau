package com.reau.app.update

import org.json.JSONArray
import org.json.JSONObject

/**
 * Which file of a release is the APK, and which address may be opened to download it (07/12/2026). REau itself downloads nothing: the address is opened in the browser, and Android
 * downloads it. Only the project's own address is ever opened, under the very tag of the release ([apkUrlOf]); [chooseApk] picks the file by its name. Pure but for [assetsOf]
 * (org.json, which the test JVM lacks), so the JVM tests cover the rest.
 */
internal object ReleaseApk {
    /** The addresses of the APKs that may be opened: the release downloads of the project's own, under the tag of the release (`.../releases/download/v0.4.1/REau-0.4.1.apk`, or `.../releases/download/dev-build/REau-Dev.apk` for the test build). */
    const val DOWNLOAD_PREFIX = ReleaseCheck.RELEASES_PREFIX + "releases/download/"

    /** The name of the APK of a published release that never changes (the link `releases/latest/download/REau.apk` always has the newest). */
    const val FIXED_APK = "REau.apk"

    /** The name of the test build's APK that never changes: the link `releases/download/dev-build/REau-Dev.apk` always has the newest REau Dev (its commit is in the file's label, [Asset.label], [DevRelease.commitOf]). */
    const val DEV_FIXED_APK = "REau-Dev.apk"

    /**
     * Whether [url] starts with [prefix], one of the project's own addresses: `https://github.com/` exactly, and the owner and the repository after it in any case (GitHub ignores
     * their case, and since December 2026 it answers `murkiriel/reau`: a page and an APK under it are the project's own as much as under `Murkiriel/reau`). Only ASCII counts there, so a
     * look-alike letter of another alphabet whose lower case is an ASCII one (the Kelvin sign for `k`) never passes for it.
     * What follows the prefix may not lead out of the repository in the browser that opens it: no `..` (written or as `%2e`, with `/` or a backslash, which a browser reads as `/`), and no space,
     * control or non-ASCII character (a browser drops a tab or a line break, which would join two dots).
     */
    fun isOwn(url: String, prefix: String = ReleaseCheck.RELEASES_PREFIX): Boolean {
        if (!prefix.startsWith(GITHUB) || !url.startsWith(GITHUB) || url.length < prefix.length) return false
        val path = url.substring(GITHUB.length, prefix.length)
        return path.all { it.code < ASCII_END } && path.equals(prefix.substring(GITHUB.length), ignoreCase = true) && staysThere(url.substring(prefix.length))
    }

    private fun staysThere(rest: String): Boolean =
        rest.all { it in '!'..'~' } && ".." !in rest && !rest.contains("%2e", ignoreCase = true)

    private const val GITHUB = "https://github.com/"
    private const val ASCII_END = 128

    private val SAFE_TAG = Regex("[A-Za-z0-9][A-Za-z0-9._+-]*")
    private val APK_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]*\\.apk")

    /**
     * A file of a release: its [name], the address it is downloaded from, `browser_download_url`, and its [label] (GitHub's `label`, the free text of the file; null when it has none). The
     * test build's one file carries the commit it was built from in its label ([DevRelease.commitOf]) and, in [updatedAt] (GitHub's `updated_at`, ISO 8601 text; null when the answer has none), the
     * instant it was published at ([DevRelease.instantOf]): each publication replaces the file, so the instant is new each time.
     */
    data class Asset(val name: String, val url: String, val label: String? = null, val updatedAt: String? = null)

    /** The files of a release out of the `assets` of GitHub's answer: what is not an object with a name and an address is left out. */
    fun assetsOf(array: JSONArray?): List<Asset> {
        array ?: return emptyList()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }.map {
            Asset(it.optString("name", ""), it.optString("browser_download_url", ""), labelOf(it), updatedAtOf(it))
        }
    }

    /** The label of a file: null when GitHub gives none (`"label": null`, or no such field; `optString` would make a null into the text "null"). */
    private fun labelOf(asset: JSONObject): String? = if (asset.isNull("label")) null else asset.optString("label", "")

    /** The `updated_at` of a file: null when GitHub gives none or not a text (`optString` would make a null into the text "null"). */
    private fun updatedAtOf(asset: JSONObject): String? = if (asset.isNull("updated_at")) null else asset.optString("updated_at", "").ifEmpty { null }

    /**
     * [url] if it is the address of an APK of the release [tag] in the project's own repository, else null: exactly
     * `https://github.com/Murkiriel/reau/releases/download/<tag>/<name>.apk`, the tag the very one of the release (never another release's, never another repository, never `http`),
     * and a plain file name (no folder, no `..`, no query, no fragment). It is checked again when a kept answer is used, because the answer is stored.
     */
    fun apkUrlOf(tag: String, url: String): String? {
        val whole = url.trim()
        val wanted = tag.trim()
        // The project's own downloads, the owner and repository in any case ([isOwn]); the tag and the file's name exactly.
        // Under the very tag: an address without it (`.../download/REau.apk`) or under another one is not this release's.
        val rest = whole.takeIf { isOwn(it, DOWNLOAD_PREFIX) }?.substring(DOWNLOAD_PREFIX.length)?.takeIf { it.startsWith("$wanted/") } ?: return null
        val name = rest.substring(wanted.length + 1)
        // Two dots in a row, in the tag or in the name, were already refused by [isOwn], which looks at all that follows the prefix.
        val tagOk = SAFE_TAG.matches(wanted)
        return whole.takeIf { tagOk && APK_NAME.matches(name) }
    }

    /**
     * The address of the APK to download out of the [assets] of the release [tag]: for the published app (`dev` false) [FIXED_APK] if the release has it, else
     * `REau-<version>.apk` (the tag without its `v`); for the test build only [DEV_FIXED_APK], its one file (since 08/12/2026 the release has no other: the commit is in its label, not in a
     * second file's name). Only a file whose address passes [apkUrlOf] and ends with its own name counts; none is null, and the page of the release is opened instead.
     */
    fun chooseApk(tag: String, assets: List<Asset>, dev: Boolean): String? {
        fun urlOf(asset: Asset): String? = apkUrlOf(tag, asset.url)?.takeIf { it.endsWith("/" + asset.name) }
        val version = tag.trim().removePrefix("v").removePrefix("V")
        val names = if (dev) listOf(DEV_FIXED_APK) else listOf(FIXED_APK, "REau-$version.apk")
        return names.firstNotNullOfOrNull { wanted -> assets.firstNotNullOfOrNull { if (it.name == wanted) urlOf(it) else null } }
    }
}
