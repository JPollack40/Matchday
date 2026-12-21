package com.serena.matchday.model

import org.json.JSONArray
import org.json.JSONObject

enum class League(val key: String, val label: String, val isFight: Boolean = false) {
    NFL("nfl", "NFL"),
    NHL("nhl", "NHL"),
    MLB("mlb", "MLB"),
    UFC("ufc", "UFC", isFight = true),
    PFL("pfl", "PFL", isFight = true);

    companion object {
        fun of(key: String): League? = entries.firstOrNull { it.key == key }
    }
}

enum class GameState { SCHEDULED, LIVE, FINAL, POSTPONED }

/** Where a broadcast is shown. NATIONAL for everyone; HOME/AWAY are a team's regional feed. */
enum class Market { NATIONAL, HOME, AWAY }

data class Broadcast(val name: String, val market: Market, val streaming: Boolean = false) {
    fun toJson() = JSONObject().put("n", name).put("m", market.name).put("s", streaming)

    companion object {
        fun fromJson(o: JSONObject) = Broadcast(
            o.getString("n"),
            runCatching { Market.valueOf(o.optString("m")) }.getOrDefault(Market.NATIONAL),
            o.optBoolean("s"),
        )
    }
}

/** One team, or one fighter. Colors are hex without '#', may be null. */
data class Side(
    val id: String,
    val abbrev: String,
    val name: String,
    val shortName: String,
    val logo: String? = null,
    val color: String? = null,
    val altColor: String? = null,
    val record: String? = null,
    val score: String? = null,
    val winner: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("ab", abbrev).put("n", name).put("sn", shortName)
        .putOpt("logo", logo).putOpt("c", color).putOpt("ac", altColor)
        .putOpt("rec", record).putOpt("sc", score).put("w", winner)

    companion object {
        fun fromJson(o: JSONObject) = Side(
            o.getString("id"), o.optString("ab"), o.optString("n"), o.optString("sn"),
            o.optStringOrNull("logo"), o.optStringOrNull("c"), o.optStringOrNull("ac"),
            o.optStringOrNull("rec"), o.optStringOrNull("sc"), o.optBoolean("w"),
        )
    }
}

/** One bout on a fight card. [order] is the feed's order (earliest first). */
data class Bout(
    val order: Int,
    val start: Long,
    val weightClass: String,
    val a: Side,
    val b: Side,
    val state: GameState,
    val result: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().put("o", order).put("t", start).put("wc", weightClass)
        .put("a", a.toJson()).put("b", b.toJson()).put("st", state.name).putOpt("r", result)

    companion object {
        fun fromJson(o: JSONObject) = Bout(
            o.getInt("o"), o.getLong("t"), o.optString("wc"),
            Side.fromJson(o.getJSONObject("a")), Side.fromJson(o.getJSONObject("b")),
            runCatching { GameState.valueOf(o.optString("st")) }.getOrDefault(GameState.SCHEDULED),
            o.optStringOrNull("r"),
        )
    }
}

/**
 * A game, or a whole fight card. For a fight card [home] and [away] are the main event's fighters
 * and [title] is the card's name.
 */
data class Game(
    val id: String,
    val league: League,
    val start: Long,
    val state: GameState,
    val statusText: String,
    val home: Side,
    val away: Side,
    val venue: String?,
    val broadcasts: List<Broadcast>,
    val title: String? = null,
    val bouts: List<Bout> = emptyList(),
    /** Unix millis when this was fetched. */
    val fetchedAt: Long = 0,
    /** Radio broadcasts (MLB), shown as a fallback when the game isn't covered. */
    val radio: List<Broadcast> = emptyList(),
) {
    val sides get() = listOf(away, home)

    fun involves(teamId: String) = home.id == teamId || away.id == teamId

    /** Keys used for pins and hide-scores: "nfl:PIT", or the league key for fight cards. */
    fun teamKeys(): List<String> =
        if (league.isFight) listOf("league:${league.key}") else sides.map { "${league.key}:${it.id}" }

    fun displayTitle(): String = title ?: "${away.shortName} at ${home.shortName}"

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("lg", league.key).put("t", start).put("st", state.name).put("tx", statusText)
        .put("h", home.toJson()).put("a", away.toJson()).putOpt("v", venue)
        .put("bc", JSONArray().apply { broadcasts.forEach { put(it.toJson()) } })
        .putOpt("ti", title)
        .put("bo", JSONArray().apply { bouts.forEach { put(it.toJson()) } })
        .put("f", fetchedAt)
        .apply { if (radio.isNotEmpty()) put("rd", JSONArray().apply { radio.forEach { put(it.toJson()) } }) }

    companion object {
        fun fromJson(o: JSONObject): Game? = runCatching {
            Game(
                o.getString("id"), League.of(o.getString("lg"))!!, o.getLong("t"),
                runCatching { GameState.valueOf(o.optString("st")) }.getOrDefault(GameState.SCHEDULED),
                o.optString("tx"),
                Side.fromJson(o.getJSONObject("h")), Side.fromJson(o.getJSONObject("a")),
                o.optStringOrNull("v"),
                o.optJSONArray("bc").objects().map { Broadcast.fromJson(it) },
                o.optStringOrNull("ti"),
                o.optJSONArray("bo").objects().map { Bout.fromJson(it) },
                o.optLong("f"),
                o.optJSONArray("rd").objects().map { Broadcast.fromJson(it) },
            )
        }.getOrNull()
    }
}

/** A team that can be pinned or picked as local. */
data class Team(val league: League, val id: String, val abbrev: String, val name: String, val logo: String?, val color: String?, val altColor: String?) {
    val key get() = "${league.key}:$id"

    fun toJson(): JSONObject = JSONObject().put("lg", league.key).put("id", id).put("ab", abbrev).put("n", name)
        .putOpt("logo", logo).putOpt("c", color).putOpt("ac", altColor)

    companion object {
        fun fromJson(o: JSONObject): Team? = League.of(o.optString("lg"))?.let {
            Team(it, o.getString("id"), o.optString("ab"), o.optString("n"), o.optStringOrNull("logo"), o.optStringOrNull("c"), o.optStringOrNull("ac"))
        }
    }
}

fun JSONObject.optStringOrNull(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotBlank() } else null

fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotEmpty() } }
