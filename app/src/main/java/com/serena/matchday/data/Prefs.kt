package com.serena.matchday.data

import android.content.Context
import com.serena.matchday.logic.Snapshot
import com.serena.matchday.logic.UserSetup
import com.serena.matchday.model.objects
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class PinKind { TEAM, EVENT }

/**
 * A pinned team ("nfl:PIT") or a single event (a game id such as "ufc:600062191").
 * [start] is the event's start, so a pinned card months away can be refreshed on its own.
 */
data class Pin(val kind: PinKind, val key: String, val label: String, val alerts: Boolean = true, val start: Long = 0) {
    fun toJson(): JSONObject = JSONObject().put("k", kind.name).put("key", key).put("l", label).put("a", alerts).put("t", start)

    companion object {
        fun fromJson(o: JSONObject) = runCatching {
            Pin(PinKind.valueOf(o.getString("k")), o.getString("key"), o.optString("l"), o.optBoolean("a", true), o.optLong("t"))
        }.getOrNull()
    }
}

data class Settings(
    val setupDone: Boolean = false,
    val services: Set<String> = emptySet(),
    val localTeams: Set<String> = emptySet(),
    val pins: List<Pin> = emptyList(),
    val hideAll: Boolean = false,
    /** Team keys ("nhl:PIT") or league keys ("league:ufc") whose scores are hidden. */
    val hideKeys: Set<String> = emptySet(),
    val startingSoon: Boolean = true,
    val scheduleChanged: Boolean = true,
    val leadMinutes: Int = 15,
    val onlyWatchable: Boolean = false,
    val backgroundRefresh: Boolean = true,
    /** Sports shown on Home (league keys). Null until a chip is tapped for the first time. */
    val leagues: Set<String>? = null,
) {
    val user get() = UserSetup(services, localTeams)
    fun pinFor(key: String) = pins.firstOrNull { it.key == key }
    fun isPinned(key: String) = pins.any { it.key == key }
}

/** Small key-value store (SharedPreferences). Everything stays on the phone. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("matchday", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings

    private fun read() = Settings(
        setupDone = sp.getBoolean("setupDone", false),
        services = sp.getStringSet("services", emptySet())!!.toSet(),
        localTeams = sp.getStringSet("localTeams", emptySet())!!.toSet(),
        pins = runCatching { JSONArray(sp.getString("pins", "[]")).objects().mapNotNull { Pin.fromJson(it) } }.getOrDefault(emptyList()),
        hideAll = sp.getBoolean("hideAll", false),
        hideKeys = sp.getStringSet("hideKeys", emptySet())!!.toSet(),
        startingSoon = sp.getBoolean("startingSoon", true),
        scheduleChanged = sp.getBoolean("scheduleChanged", true),
        leadMinutes = sp.getInt("leadMinutes", 15),
        onlyWatchable = sp.getBoolean("onlyWatchable", false),
        backgroundRefresh = sp.getBoolean("backgroundRefresh", true),
        leagues = sp.getStringSet("leagues", null)?.toSet(),
    )

    @Synchronized
    fun update(f: (Settings) -> Settings) {
        val s = f(_settings.value)
        sp.edit()
            .putBoolean("setupDone", s.setupDone)
            .putStringSet("services", s.services)
            .putStringSet("localTeams", s.localTeams)
            .putString("pins", JSONArray().apply { s.pins.forEach { put(it.toJson()) } }.toString())
            .putBoolean("hideAll", s.hideAll)
            .putStringSet("hideKeys", s.hideKeys)
            .putBoolean("startingSoon", s.startingSoon)
            .putBoolean("scheduleChanged", s.scheduleChanged)
            .putInt("leadMinutes", s.leadMinutes)
            .putBoolean("onlyWatchable", s.onlyWatchable)
            .putBoolean("backgroundRefresh", s.backgroundRefresh)
            .apply { s.leagues?.let { putStringSet("leagues", it) } }
            .apply()
        _settings.value = s
    }

    // ---- snapshots of pinned games, for "schedule changed"

    @Synchronized
    fun snapshots(): Map<String, Snapshot> = runCatching {
        val o = JSONObject(sp.getString("snapshots", "{}")!!)
        o.keys().asSequence().associateWith { k ->
            val v = o.getJSONObject(k); Snapshot(v.getLong("t"), v.optString("n"))
        }
    }.getOrDefault(emptyMap())

    @Synchronized
    fun saveSnapshots(m: Map<String, Snapshot>) {
        val o = JSONObject()
        m.forEach { (k, v) -> o.put(k, JSONObject().put("t", v.start).put("n", v.networks)) }
        sp.edit().putString("snapshots", o.toString()).apply()
    }

    /** Game ids with a reminder alarm set, so they can be cancelled. */
    var alarmIds: Set<String>
        get() = sp.getStringSet("alarmIds", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("alarmIds", v).apply()
}
