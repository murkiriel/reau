package com.reau.app.settings

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.core.content.edit
import com.reau.app.R
import java.util.Locale

/**
 * The language of the app's texts: the phone's own, or one of the languages the app has. [nameRes] is how the list of
 * languages writes it: each language in its own (not translatable, the same in every language of the app), the phone's own
 * ([AUTO]) in the app's. A new language is a line here, its name in strings_language.xml and a line in [AppLanguages.fromTag].
 */
enum class AppLanguage(val tag: String, @param:StringRes val nameRes: Int) {
    AUTO("", R.string.language_auto),
    PT("pt-BR", R.string.language_pt),
    EN("en", R.string.language_en),
    ES("es", R.string.language_es),
    IT("it", R.string.language_it),
    DE("de", R.string.language_de),
    FR("fr", R.string.language_fr),
    HI("hi", R.string.language_hi),
    TH("th", R.string.language_th),
    ID("id", R.string.language_id),
    KO("ko", R.string.language_ko),
}

/**
 * Where the rider's choice of language lives. From Android 13 the system keeps it (the app's own language of the system
 * settings and this choice are the same one, and the system recreates the screens); before that REau keeps it in its
 * preferences and puts the language on the context of its screens and its service ([wrap]).
 */
object AppLanguages {
    private const val PREFS = "reau_language"
    private const val KEY = "tag"

    /** The language a tag stands for: anything Portuguese is PT, anything English is EN, anything Spanish is ES, anything Hindi is HI, anything Italian is IT, anything Thai is TH, anything German is DE, anything French is FR, anything Indonesian is ID ("id", and "in", the old code that Android's own `Locale.language` still answers), anything Korean is KO, the rest (and none) AUTO. */
    fun fromTag(tag: String?): AppLanguage = when {
        tag.isNullOrBlank() -> AppLanguage.AUTO
        tag.startsWith("pt", ignoreCase = true) -> AppLanguage.PT
        tag.startsWith("en", ignoreCase = true) -> AppLanguage.EN
        tag.startsWith("es", ignoreCase = true) -> AppLanguage.ES
        tag.startsWith("hi", ignoreCase = true) -> AppLanguage.HI
        tag.startsWith("it", ignoreCase = true) -> AppLanguage.IT
        tag.startsWith("th", ignoreCase = true) -> AppLanguage.TH
        tag.startsWith("de", ignoreCase = true) -> AppLanguage.DE
        tag.startsWith("fr", ignoreCase = true) -> AppLanguage.FR
        isIndonesian(tag) -> AppLanguage.ID
        tag.startsWith("ko", ignoreCase = true) -> AppLanguage.KO
        else -> AppLanguage.AUTO
    }

    /**
     * Indonesian is "id" in a tag but "in" in what Android's `Locale.language` answers (the old ISO code, which the platform keeps, and which is also the name of the resource folder
     * `values-in`). Only the language part counts, so "in" does not catch another language that merely begins with those letters.
     */
    private fun isIndonesian(tag: String): Boolean = tag.substringBefore('-').substringBefore('_').lowercase() in setOf("id", "in")

    fun current(context: Context): AppLanguage = fromTag(savedTag(context))

    /** Applies [language] now: the screens are redrawn in it. */
    fun set(activity: Activity, language: AppLanguage) {
        if (current(activity) == language) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales = localeList(language)
        } else {
            prefs(activity).edit { putString(KEY, language.tag) }
            activity.recreate()
        }
    }

    /**
     * Before Android 13: the context with the chosen language, for the screens and the service ([attachBaseContext]). The
     * app is one APK with all its languages in it, not a bundle that downloads languages, so the Play Core warning does not apply.
     */
    @android.annotation.SuppressLint("AppBundleLocaleChanges")
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val language = fromTag(prefs(base).getString(KEY, null))
        if (language == AppLanguage.AUTO) return base
        val configuration = Configuration(base.resources.configuration)
        configuration.setLocale(Locale.forLanguageTag(language.tag))
        return base.createConfigurationContext(configuration)
    }

    internal fun localeList(language: AppLanguage): LocaleList =
        if (language == AppLanguage.AUTO) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(language.tag)

    private fun savedTag(context: Context): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java).applicationLocales.takeIf { !it.isEmpty }?.get(0)?.toLanguageTag()
        } else {
            prefs(context).getString(KEY, null)
        }

    private fun prefs(context: Context) = (context.applicationContext ?: context).getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
