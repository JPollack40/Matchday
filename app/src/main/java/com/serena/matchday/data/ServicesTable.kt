package com.serena.matchday.data

import com.serena.matchday.model.League
import com.serena.matchday.model.objects
import com.serena.matchday.model.optStringOrNull
import com.serena.matchday.model.strings
import org.json.JSONObject

enum class ServiceKind { APP, BUNDLE, ANTENNA }

data class Trial(val text: String, val confirmed: String?)

data class Service(
    val id: String,
    val name: String,
    val kind: ServiceKind,
    val pkg: String?,
    val web: String?,
    val trial: Trial?,
    val note: String? = null,
)

/** [league] set: this carrier only applies to that league's games (a network shared by an NHL and an MLB team). */
data class Carrier(val service: String, val plan: String?, val league: League? = null) {
    fun appliesTo(l: League) = league == null || league == l
}

enum class NetworkKind { BROADCAST, CABLE, STREAMING, RSN }

data class Network(
    val id: String,
    /** Display name. */
    val name: String,
    /** Every spelling the feeds use, lower-case. */
    val aliases: List<String>,
    val kind: NetworkKind,
    val carriers: List<Carrier>,
    /** Regional networks only: the teams it carries, per league (one network can carry an NHL and an MLB team). */
    val rsn: Map<League, List<String>> = emptyMap(),
) {
    fun rsnTeams(league: League): List<String> = rsn[league].orEmpty()
}

/** A free way to hear a radio broadcast. [region] null: the source states no limit. */
data class RadioOption(
    val name: String,
    val url: String,
    val region: String? = null,
    /** False: the source says "local only" without listing the area. */
    val exactAreaPublished: Boolean = true,
    /** "phone" or "computer" when it only works on one. */
    val device: String? = null,
    val note: String? = null,
)

data class TeamRadio(val stations: List<String>, val options: List<RadioOption>)

/** [bothTeams]: options that carry either team of any game. [teams] is keyed like pins: "nfl:PIT". */
data class RadioTable(val bothTeams: Map<League, List<RadioOption>> = emptyMap(), val teams: Map<String, TeamRadio> = emptyMap()) {
    companion object {
        private fun options(a: org.json.JSONArray?) = a.objects().mapNotNull { o ->
            val url = o.optStringOrNull("url")?.takeIf { it.startsWith("https://") } ?: return@mapNotNull null
            RadioOption(
                o.optStringOrNull("name") ?: return@mapNotNull null, url, o.optStringOrNull("region"),
                o.optBoolean("exactAreaPublished", true), o.optStringOrNull("device"), o.optStringOrNull("note"),
            )
        }

        fun parse(j: JSONObject?): RadioTable {
            j ?: return RadioTable()
            val both = League.entries.mapNotNull { l ->
                j.optJSONObject("leagues")?.optJSONObject(l.key)?.let { l to options(it.optJSONArray("both")) }
            }.toMap()
            val teams = buildMap {
                League.entries.forEach { l ->
                    val o = j.optJSONObject("teams")?.optJSONObject(l.key) ?: return@forEach
                    o.keys().forEach { k ->
                        o.optJSONObject(k)?.let { put("${l.key}:$k", TeamRadio(it.optJSONArray("stations").strings(), options(it.optJSONArray("options")))) }
                    }
                }
            }
            return RadioTable(both, teams)
        }
    }
}

/**
 * The hand-kept table of which service carries which network. data/services.json in the repo,
 * downloaded at launch with the bundled copy as fallback.
 */
data class ServicesTable(
    val version: Int,
    val updated: String,
    val services: Map<String, Service>,
    val networks: List<Network>,
    val outOfMarket: Map<League, List<Carrier>>,
    val radio: RadioTable = RadioTable(),
) {
    private val byAlias: Map<String, Network> = buildMap {
        networks.forEach { n -> n.aliases.forEach { put(norm(it), n) }; put(norm(n.name), n) }
    }

    fun network(feedName: String): Network? = byAlias[norm(feedName)]

    fun service(id: String): Service? = services[id]

    val pickable: List<Service> get() = services.values.filter { it.kind != ServiceKind.ANTENNA }.sortedBy { it.name.lowercase() }

    companion object {
        const val SCHEMA = 1
        fun norm(s: String) = s.trim().lowercase().replace(Regex("\\s+"), " ")

        fun parse(text: String): ServicesTable {
            val j = JSONObject(text)
            val schema = j.optInt("schema", 1)
            require(schema <= SCHEMA) { "services table schema $schema is newer than this app" }
            val services = j.getJSONArray("services").objects().associate { s ->
                val id = s.getString("id")
                id to Service(
                    id = id,
                    name = s.getString("name"),
                    kind = when (s.optString("kind")) { "bundle" -> ServiceKind.BUNDLE; "antenna" -> ServiceKind.ANTENNA; else -> ServiceKind.APP },
                    pkg = s.optStringOrNull("package"),
                    web = s.optStringOrNull("web"),
                    trial = s.optJSONObject("trial")?.let { t ->
                        t.optStringOrNull("text")?.let { Trial(it, t.optStringOrNull("confirmed")) }
                    },
                    note = s.optStringOrNull("note"),
                )
            }
            fun carriers(a: org.json.JSONArray?) = a.objects().mapNotNull { c ->
                val sid = c.optStringOrNull("service") ?: return@mapNotNull null
                if (sid !in services) return@mapNotNull null
                Carrier(sid, c.optStringOrNull("plan"), c.optStringOrNull("league")?.let { League.of(it) })
            }
            val networks = j.getJSONArray("networks").objects().map { n ->
                // "rsn" is one {league, teams} object, or a list of them.
                val rsnList = n.optJSONArray("rsn")?.objects() ?: listOfNotNull(n.optJSONObject("rsn"))
                val rsn = rsnList.mapNotNull { r -> League.of(r.optString("league"))?.let { it to r.optJSONArray("teams").strings() } }
                    .groupBy({ it.first }, { it.second }).mapValues { it.value.flatten().distinct() }
                Network(
                    id = n.getString("id"),
                    name = n.getString("name"),
                    aliases = n.optJSONArray("aliases").strings().map { norm(it) },
                    kind = when (n.optString("kind")) {
                        "broadcast" -> NetworkKind.BROADCAST
                        "rsn" -> NetworkKind.RSN
                        "streaming" -> NetworkKind.STREAMING
                        else -> NetworkKind.CABLE
                    },
                    carriers = carriers(n.optJSONArray("carriers")),
                    rsn = rsn,
                )
            }
            val oom = j.optJSONObject("outOfMarket")
            val outOfMarket = League.entries.associateWith { carriers(oom?.optJSONArray(it.key)) }
            return ServicesTable(j.optInt("version"), j.optString("updated"), services, networks, outOfMarket, RadioTable.parse(j.optJSONObject("radio")))
        }
    }
}
