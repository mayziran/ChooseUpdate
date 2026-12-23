package io.github.mayziran.chooseupdate

import android.annotation.SuppressLint
import android.content.Context
import java.util.Locale

/**
 * Play region is determined by the locale country, with the language following the device.
 * This matches Aurora Store's default: the country can be spoofed, the language is the
 * system language, and regions Play cannot resolve are dropped.
 */
data class PlayRegion(val code: String) {
    private companion object {
        val ISO_REGIONS = Locale.getISOCountries().toSet()
    }

    val label: String
        get() = if (code.isEmpty()) {
            "跟随系统 (${Locale.getDefault().toLanguageTag()})"
        } else {
            val name = Locale.Builder().setRegion(code).build()
                .getDisplayCountry(Locale.getDefault())
            if (name.isBlank() || name == code) code else "$name ($code)"
        }

    fun locale(): Locale = (
        if (code.isEmpty()) {
            Locale.getDefault()
        } else {
            Locale.Builder()
                .setLanguage(Locale.getDefault().language.ifBlank { "en" })
                .setRegion(code)
                .build()
        }
    ).withPlayRegion()

    /** Same rule as Aurora Store's `withPlayRegion`: drop UN M.49 codes Play cannot resolve. */
    private fun Locale.withPlayRegion(): Locale = when (country) {
        in ISO_REGIONS, "" -> this
        else -> Locale.Builder().setLocale(this).setRegion("").build()
    }
}

object PlayRegions {
    val system = PlayRegion("")

    val all: List<PlayRegion> by lazy {
        val countries = Locale.getISOCountries()
            .map { PlayRegion(it) }
            .sortedBy { it.label.lowercase(Locale.getDefault()) }
        listOf(system) + countries
    }

    fun byCode(code: String?): PlayRegion =
        all.firstOrNull { it.code == code } ?: system
}

object PlayRegionStore {
    private const val PREFS = "settings"
    private const val KEY = "play_region"

    fun load(context: Context): PlayRegion =
        PlayRegions.byCode(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null),
        )

    @SuppressLint("ApplySharedPref")
    fun save(context: Context, region: PlayRegion) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, region.code)
            .commit()
    }
}
