package com.example.api

import com.example.model.ApTeamRank
import com.example.model.Game
import com.example.model.NcaaFootballData
import com.example.model.NcaaGame
import com.example.model.Team
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

class EspnScoreboardRepository(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()
) {
    data class LeagueTarget(val sport: String, val league: String, val displayName: String)

    val leagues: List<LeagueTarget> = listOf(
        LeagueTarget("football", "nfl", "NFL"),
        LeagueTarget("baseball", "mlb", "MLB"),
        LeagueTarget("basketball", "wnba", "WNBA"),
        LeagueTarget("basketball", "nba", "NBA"),
        LeagueTarget("hockey", "nhl", "NHL"),
        LeagueTarget("football", "college-football", "CFB"),
        LeagueTarget("basketball", "mens-college-basketball", "NCAAM"),
        LeagueTarget("basketball", "womens-college-basketball", "NCAAW"),
        LeagueTarget("soccer", "eng.1", "EPL"),
        LeagueTarget("soccer", "usa.1", "MLS")
    )

    val secTeams = listOf(
        "Alabama", "Arkansas", "Auburn", "Florida", "Georgia", "Kentucky",
        "LSU", "Mississippi State", "Missouri", "Oklahoma", "Ole Miss",
        "South Carolina", "Tennessee", "Texas", "Texas A&M", "Vanderbilt"
    )

    private val secAbbrs = setOf(
        "ala", "ark", "aub", "fla", "uga", "uk", "lsu", "msst",
        "miz", "ou", "miss", "sc", "tenn", "tex", "ta&m", "van", "a&m"
    )

    private val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    suspend fun fetchAllScoreboards(): Result<List<Game>> = withContext(Dispatchers.IO) {
        try {
            val allGames = mutableListOf<Game>()
            for (target in leagues) {
                try {
                    val url = if (target.sport == "basketball" && (target.league == "mens-college-basketball" || target.league == "womens-college-basketball")) {
                        "https://site.api.espn.com/apis/site/v2/sports/${target.sport}/${target.league}/scoreboard?groups=50&limit=100"
                    } else {
                        "https://site.api.espn.com/apis/site/v2/sports/${target.sport}/${target.league}/scoreboard"
                    }
                    val req = Request.Builder().url(url).header("User-Agent", "MaZzeSportsTV/1.0").build()
                    client.newCall(req).execute().use { response ->
                        if (response.isSuccessful) {
                            val body = response.body?.string() ?: ""
                            allGames.addAll(parseEspnScoreboard(body, target))
                        }
                    }
                } catch (e: Throwable) {
                    // Safe swallow per league
                }
            }
            Result.success(sortGames(allGames))
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    val weekLeagues: List<LeagueTarget> = listOf(
        LeagueTarget("football", "nfl", "NFL"),
        LeagueTarget("baseball", "mlb", "MLB"),
        LeagueTarget("basketball", "wnba", "WNBA"),
        LeagueTarget("basketball", "nba", "NBA"),
        LeagueTarget("hockey", "nhl", "NHL"),
        LeagueTarget("basketball", "mens-college-basketball", "NCAAM"),
        LeagueTarget("basketball", "womens-college-basketball", "NCAAW")
    )

    suspend fun fetchWeekScoreboards(): Result<List<Game>> = withContext(Dispatchers.IO) {
        try {
            val allGames = mutableListOf<Game>()
            // ESPN rejects multi-day ranges for some leagues (HTTP 400), so request one day at a time (US Eastern dates)
            val ymd = SimpleDateFormat("yyyyMMdd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("America/New_York")
            }
            val cal = Calendar.getInstance(TimeZone.getTimeZone("America/New_York"))

            for (dayOffset in 0 until 7) {
                val dateParam = ymd.format(cal.time)
                for (target in weekLeagues) {
                    try {
                        val url = if (target.sport == "basketball" && (target.league == "mens-college-basketball" || target.league == "womens-college-basketball")) {
                            "https://site.api.espn.com/apis/site/v2/sports/${target.sport}/${target.league}/scoreboard?dates=$dateParam&groups=50&limit=100"
                        } else {
                            "https://site.api.espn.com/apis/site/v2/sports/${target.sport}/${target.league}/scoreboard?dates=$dateParam"
                        }
                        val req = Request.Builder().url(url).header("User-Agent", "MaZzeSportsTV/1.0").build()
                        client.newCall(req).execute().use { response ->
                            if (response.isSuccessful) {
                                val body = response.body?.string() ?: ""
                                allGames.addAll(parseEspnScoreboard(body, target))
                            }
                        }
                    } catch (e: Throwable) {
                        // Safe swallow per league/day
                    }
                }
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            Result.success(allGames)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    fun parseEspnScoreboard(jsonString: String, target: LeagueTarget): List<Game> {
        val games = mutableListOf<Game>()
        try {
            val root = JSONObject(jsonString)
            val events = root.optJSONArray("events") ?: return games
            val maxEvents = minOf(events.length(), 150)
            for (i in 0 until maxEvents) {
                val event = events.optJSONObject(i) ?: continue
                val id = event.optString("id", "")
                val name = event.optString("name", "")
                val shortName = event.optString("shortName", "")
                val dateStr = event.optString("date", "")

                val competitions = event.optJSONArray("competitions")
                val comp = competitions?.optJSONObject(0) ?: continue
                val competitors = comp.optJSONArray("competitors") ?: continue

                var homeTeam = Team()
                var awayTeam = Team()
                var homeScore = ""
                var awayScore = ""

                for (c in 0 until competitors.length()) {
                    val compObj = competitors.optJSONObject(c) ?: continue
                    val homeAway = compObj.optString("homeAway", "")
                    val score = compObj.optString("score", "0")
                    val teamObj = compObj.optJSONObject("team")
                    val tId = teamObj?.optString("id", "") ?: ""
                    var tName = teamObj?.optString("displayName", "") ?: ""
                    val tAbbr = teamObj?.optString("abbreviation", "") ?: ""
                    val tLogo = teamObj?.optString("logo", "") ?: ""
                    val tColor = teamObj?.optString("color", "") ?: ""

                    val curatedRankObj = compObj.optJSONObject("curatedRank")
                    val currentRank = curatedRankObj?.optInt("current", 99) ?: 99
                    if (currentRank in 1..25 && !tName.startsWith("#")) {
                        tName = "#$currentRank $tName"
                    }

                    val team = Team(tId, tName, tAbbr, tLogo, tColor)

                    if (homeAway == "home") {
                        homeTeam = team
                        homeScore = score
                    } else {
                        awayTeam = team
                        awayScore = score
                    }
                }

                val statusObj = comp.optJSONObject("status")
                val typeObj = statusObj?.optJSONObject("type")
                val state = typeObj?.optString("state", "pre") ?: "pre"
                val statusDetail = typeObj?.optString("shortDetail", "") ?: ""
                val network = extractNetwork(comp)

                games.add(
                    Game(
                        id = id,
                        name = name,
                        shortName = shortName,
                        sport = target.sport,
                        league = target.displayName,
                        homeTeam = homeTeam,
                        awayTeam = awayTeam,
                        homeScore = homeScore,
                        awayScore = awayScore,
                        statusDetail = statusDetail,
                        state = state,
                        startTime = dateStr,
                        network = network
                    )
                )
            }
        } catch (e: Throwable) {
            // Safe ignore
        }
        return games
    }

    private fun extractNetwork(comp: JSONObject): String {
        return try {
            val national = LinkedHashSet<String>()
            val local = LinkedHashSet<String>()

            val broadcasts = comp.optJSONArray("broadcasts")
            if (broadcasts != null) {
                for (i in 0 until broadcasts.length()) {
                    val b = broadcasts.optJSONObject(i) ?: continue
                    val market = b.optString("market", "").lowercase(Locale.ROOT)
                    val names = b.optJSONArray("names") ?: continue
                    for (j in 0 until names.length()) {
                        val n = names.optString(j, "").trim()
                        if (n.isBlank()) continue
                        if (market == "national" || market.isBlank()) {
                            national.add(n)
                        } else {
                            local.add(n)
                        }
                    }
                }
            }

            if (national.isEmpty()) {
                val geoBroadcasts = comp.optJSONArray("geoBroadcasts")
                if (geoBroadcasts != null) {
                    for (i in 0 until geoBroadcasts.length()) {
                        val gb = geoBroadcasts.optJSONObject(i) ?: continue
                        val marketType = gb.optJSONObject("market")?.optString("type", "")?.lowercase(Locale.ROOT) ?: ""
                        val shortName = gb.optJSONObject("media")?.optString("shortName", "")?.trim() ?: ""
                        if (shortName.isBlank()) continue
                        if (marketType == "national" || marketType.isBlank()) {
                            national.add(shortName)
                        } else {
                            local.add(shortName)
                        }
                    }
                }
            }

            when {
                national.isNotEmpty() -> national.take(2).joinToString(" / ")
                local.isNotEmpty() -> local.take(2).joinToString(" / ")
                else -> ""
            }
        } catch (e: Throwable) {
            ""
        }
    }

    fun sortGames(games: List<Game>): List<Game> {
        return games.sortedWith(
            compareBy<Game> { game ->
                when (game.state) {
                    "in" -> 0
                    "pre" -> 1
                    "post" -> 2
                    else -> 3
                }
            }.thenBy { it.startTime }
        )
    }

    fun isSecTeam(teamName: String, location: String = "", abbrev: String = ""): Boolean {
        val n = teamName.lowercase(Locale.ROOT)
        val l = location.lowercase(Locale.ROOT)
        val a = abbrev.lowercase(Locale.ROOT)
        val lowerSec = secTeams.map { it.lowercase(Locale.ROOT) }
        val matchesSec = lowerSec.any { n.contains(it) || l.contains(it) }
        return matchesSec || secAbbrs.contains(a)
    }

    suspend fun fetchNcaaFootballAndRankings(): Result<NcaaFootballData> = withContext(Dispatchers.IO) {
        try {
            val rankings = mutableListOf<ApTeamRank>()
            val rankMap = mutableMapOf<String, Int>()

            // 1. Fetch AP Top 25
            try {
                val rankUrl = "https://site.api.espn.com/apis/site/v2/sports/football/college-football/rankings"
                val req = Request.Builder().url(rankUrl).header("User-Agent", "MaZzeSportsTV/1.0").build()
                client.newCall(req).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string() ?: ""
                        val root = JSONObject(body)
                        val rankingsArr = root.optJSONArray("rankings")
                        if (rankingsArr != null && rankingsArr.length() > 0) {
                            val poll = rankingsArr.optJSONObject(0)
                            val ranks = poll?.optJSONArray("ranks")
                            if (ranks != null) {
                                val maxRanks = minOf(ranks.length(), 25)
                                for (i in 0 until maxRanks) {
                                    val rObj = ranks.optJSONObject(i) ?: continue
                                    val currentRank = rObj.optInt("current", i + 1)
                                    val teamObj = rObj.optJSONObject("team") ?: continue
                                    val tId = teamObj.optString("id", "")
                                    val tName = teamObj.optString("name", "")
                                    val tDisplay = teamObj.optString("nickname", tName)
                                    val tAbbr = teamObj.optString("abbreviation", "")
                                    val tLogo = teamObj.optString("logo", "")
                                    val isSec = isSecTeam(tName, tDisplay, tAbbr)

                                    if (currentRank <= 25) {
                                        rankMap[tId] = currentRank
                                        rankMap[tName.lowercase(Locale.ROOT)] = currentRank
                                        rankMap[tAbbr.lowercase(Locale.ROOT)] = currentRank
                                        if (currentRank <= 20) {
                                            rankings.add(
                                                ApTeamRank(
                                                    rank = currentRank,
                                                    name = tName,
                                                    displayName = tDisplay,
                                                    abbreviation = tAbbr,
                                                    logoUrl = tLogo,
                                                    isSec = isSec,
                                                    teamId = tId
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Throwable) {
                // Ignore failure
            }

            // 2. Fetch College Football scoreboard
            val games = mutableListOf<NcaaGame>()
            try {
                val sbUrl = "https://site.api.espn.com/apis/site/v2/sports/football/college-football/scoreboard"
                val req = Request.Builder().url(sbUrl).header("User-Agent", "MaZzeSportsTV/1.0").build()
                client.newCall(req).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string() ?: ""
                        val root = JSONObject(body)
                        val events = root.optJSONArray("events")
                        if (events != null) {
                            val maxEvents = minOf(events.length(), 150)
                            for (i in 0 until maxEvents) {
                                val event = events.optJSONObject(i) ?: continue
                                val id = event.optString("id", "")
                                val name = event.optString("name", "")
                                val dateStr = event.optString("date", "")

                                val comp = event.optJSONArray("competitions")?.optJSONObject(0) ?: continue
                                val competitors = comp.optJSONArray("competitors") ?: continue

                                var homeTeam = Team()
                                var awayTeam = Team()
                                var homeScore = ""
                                var awayScore = ""

                                for (c in 0 until competitors.length()) {
                                    val compObj = competitors.optJSONObject(c) ?: continue
                                    val homeAway = compObj.optString("homeAway", "")
                                    val score = compObj.optString("score", "0")
                                    val teamObj = compObj.optJSONObject("team")
                                    val tId = teamObj?.optString("id", "") ?: ""
                                    val tName = teamObj?.optString("displayName", "") ?: ""
                                    val tAbbr = teamObj?.optString("abbreviation", "") ?: ""
                                    val tLogo = teamObj?.optString("logo", "") ?: ""
                                    val tColor = teamObj?.optString("color", "") ?: ""
                                    val team = Team(tId, tName, tAbbr, tLogo, tColor)

                                    if (homeAway == "home") {
                                        homeTeam = team
                                        homeScore = score
                                    } else {
                                        awayTeam = team
                                        awayScore = score
                                    }
                                }

                                val statusObj = comp.optJSONObject("status")
                                val typeObj = statusObj?.optJSONObject("type")
                                val state = typeObj?.optString("state", "pre") ?: "pre"
                                val shortDetail = typeObj?.optString("shortDetail", "") ?: ""
                                val network = extractNetwork(comp)

                                val homeRank = rankMap[homeTeam.id] ?: rankMap[homeTeam.displayName.lowercase(Locale.ROOT)]
                                val awayRank = rankMap[awayTeam.id] ?: rankMap[awayTeam.displayName.lowercase(Locale.ROOT)]

                                val bestRank = minOf(homeRank ?: 999, awayRank ?: 999)
                                val isSecMatch = isSecTeam(homeTeam.displayName, abbrev = homeTeam.abbreviation) ||
                                        isSecTeam(awayTeam.displayName, abbrev = awayTeam.abbreviation)

                                val tier = when {
                                    homeRank != null && awayRank != null && homeRank <= 25 && awayRank <= 25 -> 1
                                    homeRank != null && homeRank <= 20 -> 2
                                    awayRank != null && awayRank <= 20 -> 2
                                    isSecMatch -> 3
                                    else -> 4
                                }

                                val kickoffDisplay = formatKickoffDisplay(dateStr, state, shortDetail, awayScore, homeScore)

                                games.add(
                                    NcaaGame(
                                        id = id,
                                        name = name,
                                        homeTeam = homeTeam,
                                        awayTeam = awayTeam,
                                        homeRank = homeRank,
                                        awayRank = awayRank,
                                        homeScore = homeScore,
                                        awayScore = awayScore,
                                        statusDetail = shortDetail,
                                        state = state,
                                        startTime = dateStr,
                                        kickoffDisplay = kickoffDisplay,
                                        network = network,
                                        isSecMatch = isSecMatch,
                                        tier = tier,
                                        bestRank = bestRank
                                    )
                                )
                            }
                        }
                    }
                }
            } catch (e: Throwable) {
                // Ignore failure
            }

            val sortedGames = games.sortedWith(
                compareBy<NcaaGame> { it.tier }
                    .thenBy { it.bestRank }
                    .thenBy {
                        when (it.state) {
                            "in" -> 0
                            "pre" -> 1
                            else -> 2
                        }
                    }
            )

            val nowFormatted = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
            Result.success(NcaaFootballData(rankings, sortedGames, nowFormatted))
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private fun formatKickoffDisplay(dateStr: String, state: String, shortDetail: String, awayScore: String, homeScore: String): String {
        if (state == "in") return "$awayScore - $homeScore • $shortDetail"
        if (state == "post") return "Final • $awayScore - $homeScore"
        return try {
            val date = isoFormat.parse(dateStr)
            if (date != null) {
                val localFormat = SimpleDateFormat("EEE • h:mm a", Locale.getDefault())
                localFormat.format(date)
            } else {
                shortDetail.ifBlank { "Upcoming" }
            }
        } catch (e: Throwable) {
            shortDetail.ifBlank { "Upcoming" }
        }
    }

    suspend fun fetchWomensBasketballRankings(): Result<List<ApTeamRank>> = withContext(Dispatchers.IO) {
        try {
            val rankings = mutableListOf<ApTeamRank>()
            val rankUrl = "https://site.api.espn.com/apis/site/v2/sports/basketball/womens-college-basketball/rankings"
            val req = Request.Builder().url(rankUrl).header("User-Agent", "MaZzeSportsTV/1.0").build()
            client.newCall(req).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string() ?: ""
                    val root = JSONObject(body)
                    val rankingsArr = root.optJSONArray("rankings")
                    if (rankingsArr != null && rankingsArr.length() > 0) {
                        val poll = rankingsArr.optJSONObject(0)
                        val ranks = poll?.optJSONArray("ranks")
                        if (ranks != null) {
                            val maxRanks = minOf(ranks.length(), 25)
                            for (i in 0 until maxRanks) {
                                val rObj = ranks.optJSONObject(i) ?: continue
                                val currentRank = rObj.optInt("current", i + 1)
                                val record = rObj.optString("recordSummary", "").ifBlank {
                                    rObj.optString("record", "")
                                }
                                val teamObj = rObj.optJSONObject("team") ?: continue
                                val tId = teamObj.optString("id", "")
                                val tName = teamObj.optString("name", "")
                                val tLocation = teamObj.optString("location", "")
                                val tDisplay = if (tLocation.isNotBlank()) tLocation else teamObj.optString("nickname", tName)
                                val tAbbr = teamObj.optString("abbreviation", "")
                                val tLogo = teamObj.optString("logo", "")
                                val isSec = isSecTeam(tName, tLocation, tAbbr)

                                if (currentRank <= 25) {
                                    rankings.add(
                                        ApTeamRank(
                                            rank = currentRank,
                                            name = tName,
                                            displayName = tDisplay,
                                            abbreviation = tAbbr,
                                            logoUrl = tLogo,
                                            isSec = isSec,
                                            teamId = tId,
                                            record = record
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Result.success(rankings)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun fetchNflStandings(): Result<List<ApTeamRank>> =
        fetchProLeagueStandings(sport = "football", league = "nfl", maxTeams = 20)

    suspend fun fetchNbaStandings(): Result<List<ApTeamRank>> =
        fetchProLeagueStandings(sport = "basketball", league = "nba", maxTeams = 20)

    private data class ParsedStandingEntry(
        val teamId: String,
        val name: String,
        val displayName: String,
        val abbreviation: String,
        val logoUrl: String,
        val record: String,
        val wins: Double,
        val losses: Double,
        val winPct: Double
    )

    private fun collectStandingsEntries(node: JSONObject, out: MutableList<JSONObject>) {
        val standingsObj = node.optJSONObject("standings")
        val entries = standingsObj?.optJSONArray("entries")
        if (entries != null) {
            for (i in 0 until entries.length()) {
                val entry = entries.optJSONObject(i)
                if (entry != null) out.add(entry)
            }
        }
        val children = node.optJSONArray("children")
        if (children != null) {
            for (i in 0 until children.length()) {
                val child = children.optJSONObject(i) ?: continue
                collectStandingsEntries(child, out)
            }
        }
    }

    private fun parseProStandingsJson(body: String, maxTeams: Int): List<ApTeamRank> {
        val root = JSONObject(body)
        val rawEntries = mutableListOf<JSONObject>()
        collectStandingsEntries(root, rawEntries)
        if (rawEntries.isEmpty()) return emptyList()

        val seenKeys = HashSet<String>()
        val parsed = mutableListOf<ParsedStandingEntry>()

        for (entry in rawEntries) {
            val teamObj = entry.optJSONObject("team") ?: continue
            val teamId = teamObj.optString("id", "").trim()
            val displayName = teamObj.optString("displayName", "").trim().ifBlank {
                teamObj.optString("shortDisplayName", "").trim()
            }
            if (displayName.isBlank()) continue
            val dedupKey = teamId.ifBlank { displayName.lowercase(Locale.ROOT) }
            if (!seenKeys.add(dedupKey)) continue

            val shortName = teamObj.optString("name", "").trim().ifBlank {
                teamObj.optString("shortDisplayName", displayName).trim()
            }
            val abbr = teamObj.optString("abbreviation", "").trim()

            var logoUrl = ""
            val logos = teamObj.optJSONArray("logos")
            if (logos != null && logos.length() > 0) {
                logoUrl = logos.optJSONObject(0)?.optString("href", "")?.trim() ?: ""
            }
            if (logoUrl.isBlank()) {
                logoUrl = teamObj.optString("logo", "").trim()
            }

            var wins = -1.0
            var losses = -1.0
            var ties = 0.0
            var winPct = -1.0
            var summary = ""

            val stats = entry.optJSONArray("stats")
            if (stats != null) {
                for (s in 0 until stats.length()) {
                    val stat = stats.optJSONObject(s) ?: continue
                    val statName = stat.optString("name", "").lowercase(Locale.ROOT)
                    val statType = stat.optString("type", "").lowercase(Locale.ROOT)
                    when {
                        statName == "wins" || statType == "wins" -> {
                            val v = stat.optDouble("value", Double.NaN)
                            if (!v.isNaN()) wins = v
                        }
                        statName == "losses" || statType == "losses" -> {
                            val v = stat.optDouble("value", Double.NaN)
                            if (!v.isNaN()) losses = v
                        }
                        statName == "ties" || statType == "ties" -> {
                            val v = stat.optDouble("value", Double.NaN)
                            if (!v.isNaN()) ties = v
                        }
                        statName == "winpercent" || statType == "winpercent" -> {
                            val v = stat.optDouble("value", Double.NaN)
                            if (!v.isNaN()) winPct = v
                        }
                        statName == "overall" || statType == "total" -> {
                            val dv = stat.optString("displayValue", "").trim()
                            if (dv.isNotBlank() && summary.isBlank()) summary = dv
                        }
                    }
                }
            }

            val effectiveWins = if (wins >= 0.0) wins else 0.0
            val effectiveLosses = if (losses >= 0.0) losses else 0.0
            val totalGames = effectiveWins + effectiveLosses + ties
            val effectiveWinPct = when {
                winPct >= 0.0 -> winPct
                totalGames > 0.0 -> (effectiveWins + 0.5 * ties) / totalGames
                else -> 0.0
            }

            val recordText = when {
                summary.isNotBlank() -> summary
                wins >= 0.0 && losses >= 0.0 && ties > 0.0 -> "${wins.toInt()}-${losses.toInt()}-${ties.toInt()}"
                wins >= 0.0 && losses >= 0.0 -> "${wins.toInt()}-${losses.toInt()}"
                else -> ""
            }

            parsed.add(
                ParsedStandingEntry(
                    teamId = teamId,
                    name = shortName,
                    displayName = displayName,
                    abbreviation = abbr,
                    logoUrl = logoUrl,
                    record = recordText,
                    wins = effectiveWins,
                    losses = effectiveLosses,
                    winPct = effectiveWinPct
                )
            )
        }

        return parsed
            .sortedWith(
                compareByDescending<ParsedStandingEntry> { it.winPct }
                    .thenByDescending { it.wins }
                    .thenBy { it.losses }
                    .thenBy { it.displayName }
            )
            .take(maxTeams)
            .mapIndexed { idx, item ->
                ApTeamRank(
                    rank = idx + 1,
                    name = item.name,
                    displayName = item.displayName,
                    abbreviation = item.abbreviation,
                    logoUrl = item.logoUrl,
                    isSec = false,
                    teamId = item.teamId,
                    record = item.record
                )
            }
    }

    private suspend fun fetchProLeagueStandings(
        sport: String,
        league: String,
        maxTeams: Int
    ): Result<List<ApTeamRank>> = withContext(Dispatchers.IO) {
        try {
            val urls = listOf(
                "https://site.api.espn.com/apis/v2/sports/$sport/$league/standings",
                "https://site.api.espn.com/apis/site/v2/sports/$sport/$league/standings"
            )
            for (url in urls) {
                try {
                    val req = Request.Builder().url(url).header("User-Agent", "MaZzeSportsTV/1.0").build()
                    client.newCall(req).execute().use { response ->
                        if (response.isSuccessful) {
                            val body = response.body?.string() ?: ""
                            if (body.isNotBlank()) {
                                val standings = parseProStandingsJson(body, maxTeams)
                                if (standings.isNotEmpty()) {
                                    return@withContext Result.success(standings)
                                }
                            }
                        }
                    }
                } catch (_: Throwable) {
                    // Try fallback URL
                }
            }
            Result.success(emptyList())
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }
}
