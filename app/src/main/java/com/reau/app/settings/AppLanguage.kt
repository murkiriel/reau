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

    /**
     * The language a tag stands for, by its language code alone (see [languageCode]): Portuguese is PT, English EN, Spanish ES, Hindi HI, Italian IT, Thai TH, German DE, French FR,
     * Indonesian ID ("id", and "in", the old code that Android's own `Locale.language` still answers, which is also the name of the resource folder `values-in`), Korean KO, the rest
     * (and none) AUTO. The whole code is compared, so another language whose code merely begins with the same letters ("kok", "esu", "ind") is not one of the app's.
     */
    fun fromTag(tag: String?): AppLanguage = when (languageCode(tag)) {
        "pt" -> AppLanguage.PT
        "en" -> AppLanguage.EN
        "es" -> AppLanguage.ES
        "hi" -> AppLanguage.HI
        "it" -> AppLanguage.IT
        "th" -> AppLanguage.TH
        "de" -> AppLanguage.DE
        "fr" -> AppLanguage.FR
        "id", "in" -> AppLanguage.ID
        "ko" -> AppLanguage.KO
        else -> AppLanguage.AUTO
    }

    /** The language code of [tag]: what comes before its first "-" or "_" ("pt-BR", "pt_BR"), in small letters ("PT"); empty when there is no tag. */
    private fun languageCode(tag: String?): String = tag.orEmpty().substringBefore('-').substringBefore('_').lowercase()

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

    /** Keeps [language] with no screen at hand (a backup taken in). From Android 13 the screens follow by themselves; before it, true: each is to be made again by whoever shows it. */
    fun keep(context: Context, language: AppLanguage): Boolean {
        if (current(context) == language) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java).applicationLocales = localeList(language)
            return false
        }
        prefs(context).edit { putString(KEY, language.tag) }
        return true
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
