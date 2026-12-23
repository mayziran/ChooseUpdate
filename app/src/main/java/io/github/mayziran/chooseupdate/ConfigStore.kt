package io.github.mayziran.chooseupdate

import android.annotation.SuppressLint
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class HideList { PLAY, DOMESTIC }

enum class UpdateSource { PLAY, OFFICIAL, BOTH, NONE }

data class UpdateConfig(
    val officialStore: OfficialStore,
    val hiddenFromPlay: Set<String>,
    val hiddenFromDomestic: Set<String>,
    val savedAt: Long,
    val excluded: Set<String> = emptySet(),
) {
    fun isExcluded(packageName: String): Boolean = packageName in excluded
    fun sourceFor(packageName: String): UpdateSource {
        val inPlay = packageName in hiddenFromPlay
        val inDomestic = packageName in hiddenFromDomestic
        return when {
            inPlay && inDomestic -> UpdateSource.BOTH
            inPlay -> UpdateSource.OFFICIAL
            inDomestic -> UpdateSource.PLAY
            else -> UpdateSource.NONE
        }
    }

    fun hiddenIn(list: HideList): Set<String> = when (list) {
        HideList.PLAY -> hiddenFromPlay
        HideList.DOMESTIC -> hiddenFromDomestic
    }

    fun withSource(packageName: String, source: UpdateSource): UpdateConfig {
        val play = hiddenFromPlay.toMutableSet()
        val domestic = hiddenFromDomestic.toMutableSet()
        play.remove(packageName)
        domestic.remove(packageName)
        when (source) {
            UpdateSource.PLAY -> domestic.add(packageName)
            UpdateSource.OFFICIAL -> play.add(packageName)
            UpdateSource.BOTH -> {
                play.add(packageName)
                domestic.add(packageName)
            }

            UpdateSource.NONE -> Unit
        }
        return copy(
            hiddenFromPlay = play,
            hiddenFromDomestic = domestic,
            excluded = excluded - packageName,
        )
    }

    fun withHidden(list: HideList, packageName: String, hidden: Boolean): UpdateConfig {
        val excluded = if (hidden) this.excluded - packageName else this.excluded
        return when (list) {
            HideList.PLAY -> copy(
                hiddenFromPlay = if (hidden) hiddenFromPlay + packageName else hiddenFromPlay - packageName,
                excluded = excluded,
            )

            HideList.DOMESTIC -> copy(
                hiddenFromDomestic =
                    if (hidden) hiddenFromDomestic + packageName else hiddenFromDomestic - packageName,
                excluded = excluded,
            )
        }
    }

    fun withExcluded(packageName: String, exclude: Boolean): UpdateConfig = copy(
        hiddenFromPlay = hiddenFromPlay - packageName,
        hiddenFromDomestic = hiddenFromDomestic - packageName,
        excluded = if (exclude) excluded + packageName else excluded - packageName,
    )

    fun removeUninstalled(installed: Set<String>): UpdateConfig = copy(
        hiddenFromPlay = hiddenFromPlay.filterTo(LinkedHashSet()) { it in installed },
        hiddenFromDomestic = hiddenFromDomestic.filterTo(LinkedHashSet()) { it in installed },
        excluded = excluded.filterTo(LinkedHashSet()) { it in installed },
    )

    fun withOfficialStore(store: OfficialStore): UpdateConfig = copy(officialStore = store)

    fun toJson(): JSONObject = JSONObject()
        .put("version", 1)
        .put("officialStore", officialStore.prefValue)
        .put("domesticPackages", JSONArray(officialStore.storePackages))
        .put("hiddenFromPlay", JSONArray(hiddenFromPlay.sorted()))
        .put("hiddenFromDomestic", JSONArray(hiddenFromDomestic.sorted()))
        .put("excluded", JSONArray(excluded.sorted()))
        .put("savedAt", savedAt)
}

object ConfigStore {
    private const val PREFS = "chooseupdate_config"
    private const val KEY_INITIALIZED = "initialized"
    private const val KEY_STORE = "official_store"
    private const val KEY_HIDDEN_PLAY = "hidden_from_play"
    private const val KEY_HIDDEN_DOMESTIC = "hidden_from_domestic"
    private const val KEY_EXCLUDED = "excluded"
    private const val KEY_SAVED_AT = "saved_at"

    fun load(context: Context): UpdateConfig {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_INITIALIZED, false)) {
            return migrate(context, prefs)
        }
        val store = OfficialStore.fromPref(prefs.getString(KEY_STORE, null))
            ?: OfficialStore.detect(context)
        return UpdateConfig(
            officialStore = store,
            hiddenFromPlay = prefs.getStringSet(KEY_HIDDEN_PLAY, emptySet()).orEmpty().toSet(),
            hiddenFromDomestic = prefs.getStringSet(KEY_HIDDEN_DOMESTIC, emptySet()).orEmpty().toSet(),
            savedAt = prefs.getLong(KEY_SAVED_AT, 0L),
            excluded = prefs.getStringSet(KEY_EXCLUDED, emptySet()).orEmpty().toSet(),
        )
    }

    @SuppressLint("ApplySharedPref") // Commit immediately: losing unsaved rules was a reported bug.
    fun save(context: Context, config: UpdateConfig) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_INITIALIZED, true)
            .putString(KEY_STORE, config.officialStore.prefValue)
            .putStringSet(KEY_HIDDEN_PLAY, HashSet(config.hiddenFromPlay))
            .putStringSet(KEY_HIDDEN_DOMESTIC, HashSet(config.hiddenFromDomestic))
            .putStringSet(KEY_EXCLUDED, HashSet(config.excluded))
            .putLong(KEY_SAVED_AT, config.savedAt)
            .commit()
    }

    fun toJson(context: Context): String = load(context).toJson().toString()

    fun parse(text: String): UpdateConfig {
        val json = JSONObject(text)
        val store = OfficialStore.fromPref(json.optString("officialStore"))
            ?: error("备份文件缺少有效的国内商店")
        return UpdateConfig(
            officialStore = store,
            hiddenFromPlay = json.optJSONArray("hiddenFromPlay").toStringSet(),
            hiddenFromDomestic = json.optJSONArray("hiddenFromDomestic").toStringSet(),
            savedAt = json.optLong("savedAt", 0L),
            excluded = json.optJSONArray("excluded").toStringSet(),
        )
    }

    private fun JSONArray?.toStringSet(): Set<String> {
        if (this == null) return emptySet()
        val result = LinkedHashSet<String>()
        for (index in 0 until length()) {
            optString(index).takeIf { it.isNotBlank() }?.let(result::add)
        }
        return result
    }

    private fun migrate(
        context: Context,
        prefs: android.content.SharedPreferences,
    ): UpdateConfig {
        val legacySettings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val store = OfficialStore.fromPref(legacySettings.getString("official_store", null))
            ?: OfficialStore.detect(context)
        val play = mutableSetOf<String>()
        val domestic = mutableSetOf<String>()
        val legacy = context.getSharedPreferences("sources", Context.MODE_PRIVATE)
        for ((packageName, value) in legacy.all) {
            if (packageName.isBlank()) continue
            when (value as? String) {
                "play" -> domestic.add(packageName)
                "official", "oppo", "xiaomi" -> play.add(packageName)
            }
        }
        val config = UpdateConfig(
            officialStore = store,
            hiddenFromPlay = play,
            hiddenFromDomestic = domestic,
            savedAt = 0L,
        )
        save(context, config)
        return config
    }
}
