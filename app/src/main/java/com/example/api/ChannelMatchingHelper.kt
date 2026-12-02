package com.example.api

import com.example.model.ApTeamRank
import com.example.model.Channel
import com.example.model.Game
import com.example.model.NcaaGame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class ScoredChannelMatch(
    val channel: Channel,
    val score: Int,
    val reason: String
)

data class RejectedBroadcasterCandidate(
    val rawName: String,
    val rawGroup: String,
    val reason: String
)

data class ChannelMatchReport(
    val broadcasterRaw: String,
    val channelsChecked: Int,
    val matches: List<ScoredChannelMatch>,
    val rejectedSamples: List<RejectedBroadcasterCandidate> = emptyList()
) {
    val candidates: List<Channel> get() = matches.map { it.channel }

    fun toSummaryLine(): String {
        val bcast = broadcasterRaw.ifBlank { "(none)" }
        val top3 = if (matches.isEmpty()) {
            "None"
        } else {
            matches.take(3).joinToString(" | ") { "${it.channel.name} (${it.score})" }
        }
        return "Match Report · ESPN: $bcast · Checked: $channelsChecked · Top 3: $top3"
    }

    fun toDetailText(): String {
        val header = toSummaryLine()
        if (matches.isNotEmpty()) return header
        val bcast = broadcasterRaw.trim()
        if (bcast.isBlank()) return header
        return if (rejectedSamples.isEmpty()) {
            "$header\nNo playlist channels contain '$bcast' in raw name or group (checked $channelsChecked channels)."
        } else {
            val lines = rejectedSamples.joinToString("\n") { sample ->
                val grp = sample.rawGroup.ifBlank { "(no group)" }
                "• ${sample.rawName} | $grp | ${sample.reason}"
            }
            "$header\nRejected '$bcast' channels (${rejectedSamples.size}):\n$lines"
        }
    }
}

object ChannelMatchingHelper {

    private data class CachedChannelMeta(
        val rawName: String,
        val rawGroup: String,
        val normName: String,
        val normGroup: String,
        val nameTokens: Set<String>,
        val groupTokens: Set<String>,
        val combinedTokens: Set<String>,
        val matchedNonSportsPhraseName: String?,
        val matchedNonSportsPhraseGroup: String?,
        val isNewsOrNonSports: Boolean,
        val isHighQuality: Boolean,
        val isUsFeed: Boolean,
        val isOtherCountryFeed: Boolean,
        val countryLabel: String
    )

    private data class IndexedChannel(
        val channel: Channel,
        val meta: CachedChannelMeta
    )

    private class PlaylistIndex(
        val sourceList: List<Channel>,
        val size: Int,
        val firstId: String,
        val lastId: String,
        val entries: List<IndexedChannel>,
        val tokenToIndices: Map<String, IntArray>
    )

    private val abcAffiliates: Set<String> = setOf(
        "wsb", "wabc", "kabc", "wls", "wpvi", "wcvb", "wfaa", "ktrk", "wjla",
        "wxyz", "kgo", "komo", "knxv", "wfts", "wplg", "wftv", "wsoc", "wtvd",
        "wmar", "kstp", "kmgh", "wtae", "katu", "kxtv", "kdnl", "wrtv", "wkrn",
        "wsyx", "wcpo", "wews", "kmbc", "wisn", "ksat", "kvue", "wgno", "wbma",
        "wolo", "wjbf", "wtvc", "wate", "wbrz", "wtxl", "wcjb", "ktul", "koco",
        "wset", "wric", "wvec", "khbs", "waay", "wear", "whtm"
    )

    private val cbsAffiliates: Set<String> = setOf(
        "wcbs", "kcbs", "wbbm", "kyw", "wbz", "ktvt", "khou", "wusa", "wwj",
        "wanf", "wgcl", "kpix", "kiro", "kpho", "wtsp", "wfor", "wkmg", "wbtv",
        "wncn", "wjz", "wcco", "kcnc", "kdka", "koin", "kovr", "kmov", "wttv",
        "wtvf", "wbns", "wkrc", "woio", "kctv", "wdjt", "kens", "keye", "wwl",
        "wiat", "wltx", "wrdw", "wvlt", "wdef", "wafb", "kthv", "kfsm", "kwtv",
        "kotv", "wdbj", "wtvr", "wtkr", "wctv", "wgfl", "wkrg", "whnt", "wcbi",
        "wjtv", "krcg", "wkyt"
    )

    private val foxAffiliates: Set<String> = setOf(
        "wnyw", "kttv", "wfld", "wtxf", "wfxt", "kdfw", "kriv", "wttg", "wjbk",
        "waga", "ktvu", "kcpq", "ksaz", "wtvt", "wsvn", "wofl", "wjzy", "wraz",
        "wbff", "kmsp", "kdvr", "wpgh", "kptv", "ktxl", "ktvi", "wxin", "wztv",
        "wtte", "wxix", "wjw", "wdaf", "witi", "kabb", "ktbc", "wvue", "wbrc",
        "wach", "wfxg", "wtnz", "wgxa", "wgmb", "klrt", "kfta", "kokh", "koki",
        "wfxr", "wrlh", "wvbt", "wtlh", "wogx", "wala", "wzdx", "wdbd", "wdky"
    )

    private val nbcAffiliates: Set<String> = setOf(
        "wnbc", "knbc", "wmaq", "wcau", "wbts", "kxas", "kprc", "wrc", "wdiv",
        "wxia", "kntv", "king", "kpnx", "wfla", "wtvj", "wesh", "wcnc", "wral",
        "wbal", "kare", "kusa", "wpxi", "kgw", "kcra", "ksdk", "wthr", "wsmv",
        "wcmh", "wlwt", "wkyc", "kshb", "wtmj", "woai", "kxan", "wdsu", "wvtm",
        "wis", "wbir", "wrcb", "wvla", "kark", "knwa", "kfor", "kjrh", "wsls",
        "wwbt", "wavy", "wtwc", "wnbw", "waff", "wlbt", "komu", "wlex"
    )

    private val cwAffiliates: Set<String> = setOf(
        "wupa", "wpix", "ktla", "wgn", "wphl", "wlvi", "kdaf", "kiah", "wdcw",
        "wkbd", "kbcw", "kstw", "kasw", "wtta", "wsfl", "wkcf", "wccb", "wlfl",
        "wnuv", "wucw", "kwgn", "wpcw", "krcw", "kmax", "kplr", "wnab", "wwho",
        "wstr", "wuab", "kcwe", "wvtv", "kmys", "knva", "wnol", "wtto"
    )

    private val localBroadcastNetworks: Set<String> = setOf("abc", "cbs", "nbc", "fox", "cw")

    private val atlantaAffiliatesByNetwork: Map<String, Set<String>> = mapOf(
        "abc" to setOf("wsb"),
        "cbs" to setOf("wanf", "wgcl"),
        "fox" to setOf("waga"),
        "nbc" to setOf("wxia"),
        "cw" to setOf("wupa")
    )

    private val allAffiliateCallSigns: Set<String> =
        abcAffiliates + cbsAffiliates + foxAffiliates + nbcAffiliates + cwAffiliates

    private val affiliatesByNetwork: Map<String, Set<String>> = mapOf(
        "abc" to abcAffiliates,
        "cbs" to cbsAffiliates,
        "fox" to foxAffiliates,
        "nbc" to nbcAffiliates,
        "cw" to cwAffiliates
    )

    val networkSynonyms: Map<String, List<String>> = mapOf(
        "espn" to listOf("espn"),
        "espn2" to listOf("espn 2", "espn2", "espn ii"),
        "espn 2" to listOf("espn 2", "espn2", "espn ii"),
        "espnu" to listOf("espnu", "espn u"),
        "espn u" to listOf("espnu", "espn u"),
        "espnews" to listOf("espnews", "espn news"),
        "espn news" to listOf("espnews", "espn news"),
        "espn+" to listOf("espn plus", "espn+", "espn +"),
        "espn plus" to listOf("espn plus", "espn+", "espn +"),
        "espn w" to listOf("espn w", "espnw"),
        "espnw" to listOf("espn w", "espnw"),
        "espn3" to listOf("espn 3", "espn3"),
        "espn 3" to listOf("espn 3", "espn3"),
        "sec" to listOf("sec network", "secn", "sec net", "sec plus", "sec network plus", "secn plus", "sec"),
        "sec network" to listOf("sec network", "secn", "sec net", "sec plus", "sec network plus", "secn plus", "sec"),
        "secn" to listOf("sec network", "secn", "sec net", "sec plus", "sec network plus", "secn plus", "sec"),
        "sec+" to listOf("sec plus", "sec network plus", "secn plus", "sec network", "secn"),
        "sec plus" to listOf("sec plus", "sec network plus", "secn plus", "sec network", "secn"),
        "sec network+" to listOf("sec plus", "sec network plus", "secn plus", "sec network", "secn"),
        "sec network plus" to listOf("sec plus", "sec network plus", "secn plus", "sec network", "secn"),
        "acc" to listOf("acc network", "accn", "accnx", "acc plus", "acc network plus", "acc"),
        "acc network" to listOf("acc network", "accn", "accnx", "acc plus", "acc network plus", "acc"),
        "accn" to listOf("acc network", "accn", "accnx", "acc plus", "acc network plus", "acc"),
        "accnx" to listOf("accnx", "acc network", "accn", "acc plus", "acc network plus"),
        "acc+" to listOf("acc plus", "acc network plus", "accnx", "acc network", "accn"),
        "acc plus" to listOf("acc plus", "acc network plus", "accnx", "acc network", "accn"),
        "btn" to listOf("btn", "big ten network", "big ten", "b1g", "b1g plus"),
        "big ten network" to listOf("btn", "big ten network", "big ten", "b1g", "b1g plus"),
        "big ten" to listOf("btn", "big ten network", "big ten", "b1g", "b1g plus"),
        "b1g" to listOf("btn", "big ten network", "big ten", "b1g", "b1g plus"),
        "abc" to (listOf("abc", "abc affiliate", "local abc", "abc east", "abc west") + abcAffiliates),
        "abc tv" to (listOf("abc", "abc affiliate", "local abc", "abc east", "abc west") + abcAffiliates),
        "abc network" to (listOf("abc", "abc affiliate", "local abc", "abc east", "abc west") + abcAffiliates),
        "cbs" to (listOf("cbs", "cbs affiliate", "local cbs", "cbs east", "cbs west") + cbsAffiliates),
        "cbs tv" to (listOf("cbs", "cbs affiliate", "local cbs", "cbs east", "cbs west") + cbsAffiliates),
        "cbs network" to (listOf("cbs", "cbs affiliate", "local cbs", "cbs east", "cbs west") + cbsAffiliates),
        "cbs sports" to listOf("cbs sports", "cbssn", "cbs sports network"),
        "cbssn" to listOf("cbs sports", "cbssn", "cbs sports network"),
        "cbs sports network" to listOf("cbs sports", "cbssn", "cbs sports network"),
        "fox" to (listOf("fox", "fox affiliate", "local fox", "fox east", "fox west") + foxAffiliates),
        "fox tv" to (listOf("fox", "fox affiliate", "local fox", "fox east", "fox west") + foxAffiliates),
        "fox network" to (listOf("fox", "fox affiliate", "local fox", "fox east", "fox west") + foxAffiliates),
        "fs1" to listOf("fs 1", "fs1", "fox sports 1", "fox sport 1"),
        "fs 1" to listOf("fs 1", "fs1", "fox sports 1", "fox sport 1"),
        "fs2" to listOf("fs 2", "fs2", "fox sports 2", "fox sport 2"),
        "fs 2" to listOf("fs 2", "fs2", "fox sports 2", "fox sport 2"),
        "nbc" to (listOf("nbc", "nbc affiliate", "local nbc", "nbc east", "nbc west") + nbcAffiliates),
        "nbc tv" to (listOf("nbc", "nbc affiliate", "local nbc", "nbc east", "nbc west") + nbcAffiliates),
        "nbc network" to (listOf("nbc", "nbc affiliate", "local nbc", "nbc east", "nbc west") + nbcAffiliates),
        "nbc sports" to listOf("nbc sports", "nbcsn", "nbcs bay area", "nbcs boston", "nbcs california", "nbcs chicago", "nbcs philadelphia", "nbcsba", "nbcsb", "nbcsca", "nbcsch", "nbcsp"),
        "nbcsn" to listOf("nbc sports", "nbcsn"),
        "nbc sports boston" to listOf("nbc sports boston", "nbcs boston", "nbcsb", "nbc sports"),
        "nbcs boston" to listOf("nbc sports boston", "nbcs boston", "nbcsb", "nbc sports"),
        "nbcsb" to listOf("nbc sports boston", "nbcs boston", "nbcsb", "nbc sports"),
        "nbc sports bay area" to listOf("nbc sports bay area", "nbcs bay area", "nbcsba", "nbc sports"),
        "nbcs bay area" to listOf("nbc sports bay area", "nbcs bay area", "nbcsba", "nbc sports"),
        "nbcsba" to listOf("nbc sports bay area", "nbcs bay area", "nbcsba", "nbc sports"),
        "nbc sports california" to listOf("nbc sports california", "nbcs california", "nbcsca", "nbc sports"),
        "nbcs california" to listOf("nbc sports california", "nbcs california", "nbcsca", "nbc sports"),
        "nbcsca" to listOf("nbc sports california", "nbcs california", "nbcsca", "nbc sports"),
        "nbc sports philadelphia" to listOf("nbc sports philadelphia", "nbcs philadelphia", "nbcsp", "nbc sports"),
        "nbcs philadelphia" to listOf("nbc sports philadelphia", "nbcs philadelphia", "nbcsp", "nbc sports"),
        "nbcsp" to listOf("nbc sports philadelphia", "nbcs philadelphia", "nbcsp", "nbc sports"),
        "nbc sports chicago" to listOf("nbc sports chicago", "nbcs chicago", "nbcsch", "chsn", "chicago sports network", "nbc sports"),
        "nbcs chicago" to listOf("nbc sports chicago", "nbcs chicago", "nbcsch", "chsn", "chicago sports network", "nbc sports"),
        "nbcsch" to listOf("nbc sports chicago", "nbcs chicago", "nbcsch", "chsn", "chicago sports network", "nbc sports"),
        "peacock" to listOf("peacock"),
        "paramount" to listOf("paramount plus", "paramount+", "paramount"),
        "paramount+" to listOf("paramount plus", "paramount+", "paramount"),
        "paramount plus" to listOf("paramount plus", "paramount+", "paramount"),
        "tnt" to listOf("tnt"),
        "tbs" to listOf("tbs"),
        "trutv" to listOf("trutv", "tru tv"),
        "tru tv" to listOf("trutv", "tru tv"),
        "cw" to (listOf("the cw", "cw", "cw east", "cw west", "local cw") + cwAffiliates),
        "the cw" to (listOf("the cw", "cw", "cw east", "cw west", "local cw") + cwAffiliates),
        "cw tv" to (listOf("the cw", "cw", "cw east", "cw west", "local cw") + cwAffiliates),
        "cw network" to (listOf("the cw", "cw", "cw east", "cw west", "local cw") + cwAffiliates),
        "usa" to listOf("usa network"),
        "usa network" to listOf("usa network"),
        "nfl network" to listOf("nfl network", "nfl net", "nfln"),
        "nfln" to listOf("nfl network", "nfl net", "nfln"),
        "nfl net" to listOf("nfl network", "nfl net", "nfln"),
        "nfl" to listOf("nfl network", "nfl net", "nfln"),
        "nba tv" to listOf("nba tv", "nbatv", "nba network"),
        "nbatv" to listOf("nba tv", "nbatv", "nba network"),
        "golf" to listOf("golf channel"),
        "golf channel" to listOf("golf channel"),
        "mlb network" to listOf("mlb network", "mlbn"),
        "nhl network" to listOf("nhl network", "nhln"),
        "prime video" to listOf("prime video", "amazon prime video", "amazon prime", "amazon"),
        "amazon" to listOf("prime video", "amazon prime video", "amazon prime", "amazon"),
        "amazon prime" to listOf("prime video", "amazon prime video", "amazon prime", "amazon"),
        "amazon prime video" to listOf("prime video", "amazon prime video", "amazon prime", "amazon"),
        "netflix" to listOf("netflix"),
        "apple tv" to listOf("apple tv", "apple tv plus"),
        "apple tv+" to listOf("apple tv", "apple tv plus"),
        "longhorn network" to listOf("longhorn network", "lhn"),
        "fanduel sports network" to listOf("fanduel sports network", "fanduel sports", "fanduel sn", "fdsn", "fanduel", "bally sports", "bally"),
        "fanduel sn" to listOf("fanduel sports network", "fanduel sports", "fanduel sn", "fdsn", "fanduel", "bally sports", "bally"),
        "fanduel sports" to listOf("fanduel sports network", "fanduel sports", "fanduel sn", "fdsn", "fanduel", "bally sports", "bally"),
        "fdsn" to listOf("fanduel sports network", "fanduel sports", "fanduel sn", "fdsn", "fanduel", "bally sports", "bally"),
        "fanduel" to listOf("fanduel sports network", "fanduel sports", "fanduel sn", "fdsn", "fanduel", "bally sports", "bally"),
        "bally sports" to listOf("bally sports", "bally", "fanduel sports network", "fanduel sports", "fanduel sn", "fdsn"),
        "bally" to listOf("bally sports", "bally", "fanduel sports network", "fanduel sports", "fanduel sn", "fdsn"),
        "msg" to listOf("msg", "msg network", "msg 2", "msg2", "msg sportsnet", "msgsn"),
        "msg network" to listOf("msg", "msg network", "msg 2", "msg2", "msg sportsnet", "msgsn"),
        "msg sportsnet" to listOf("msg sportsnet", "msgsn", "msg", "msg network"),
        "msgsn" to listOf("msg sportsnet", "msgsn", "msg", "msg network"),
        "yes" to listOf("yes network", "yes tv", "yes"),
        "yes network" to listOf("yes network", "yes tv", "yes"),
        "spectrum sportsnet" to listOf("spectrum sportsnet", "spectrum sports", "specsn", "sportsnet la", "sportsnet"),
        "specsn" to listOf("spectrum sportsnet", "spectrum sports", "specsn", "sportsnet la"),
        "sportsnet la" to listOf("sportsnet la", "spectrum sportsnet", "specsn"),
        "sportsnet" to listOf("sportsnet", "spectrum sportsnet", "sn 1", "sn one"),
        "monumental" to listOf("monumental sports network", "monumental sports", "monumental", "mnmt", "nbc sports washington"),
        "monumental sports" to listOf("monumental sports network", "monumental sports", "monumental", "mnmt", "nbc sports washington"),
        "monumental sports network" to listOf("monumental sports network", "monumental sports", "monumental", "mnmt", "nbc sports washington"),
        "mnmt" to listOf("monumental sports network", "monumental sports", "monumental", "mnmt", "nbc sports washington"),
        "altitude" to listOf("altitude sports", "altitude tv", "altitude"),
        "altitude sports" to listOf("altitude sports", "altitude tv", "altitude"),
        "altitude tv" to listOf("altitude sports", "altitude tv", "altitude"),
        "space city" to listOf("space city home network", "space city", "schn"),
        "space city home network" to listOf("space city home network", "space city", "schn"),
        "schn" to listOf("space city home network", "space city", "schn"),
        "chsn" to listOf("chsn", "chicago sports network", "nbc sports chicago"),
        "chicago sports network" to listOf("chsn", "chicago sports network", "nbc sports chicago"),
        "nesn" to listOf("nesn", "nesn plus"),
        "nesn+" to listOf("nesn plus", "nesn"),
        "nesn plus" to listOf("nesn plus", "nesn"),
        "masn" to listOf("masn", "masn 2", "masn2"),
        "masn2" to listOf("masn 2", "masn2", "masn"),
        "masn 2" to listOf("masn 2", "masn2", "masn"),
        "tsn" to listOf("tsn", "tsn 1", "tsn 2", "tsn 3", "tsn 4", "tsn 5"),
        "kjzz" to listOf("kjzz"),
        "azfamily" to listOf("azfamily", "3tv", "kpho", "ktvk"),
        "3tv" to listOf("3tv", "azfamily", "ktvk"),
        "gcsen" to listOf("gcsen", "gulf coast sports"),
        "mavstv" to listOf("mavstv", "kfaa"),
        "rip city" to listOf("rip city", "rip city tv", "katu 2"),
        "rip city tv" to listOf("rip city", "rip city tv", "katu 2"),
        "root sports" to listOf("root sports", "root")
    )

    // League-scoped NFL team aliases (used only for NFL games so mascots never collide with college)
    private val nflTeamAliases: Map<String, List<String>> = mapOf(
        "arizona cardinals" to listOf("arizona cardinals", "cardinals", "arizona"),
        "atlanta falcons" to listOf("atlanta falcons", "falcons", "atlanta"),
        "baltimore ravens" to listOf("baltimore ravens", "ravens", "baltimore"),
        "buffalo bills" to listOf("buffalo bills", "bills", "buffalo"),
        "carolina panthers" to listOf("carolina panthers", "panthers", "carolina"),
        "chicago bears" to listOf("chicago bears", "bears", "chicago"),
        "cincinnati bengals" to listOf("cincinnati bengals", "bengals", "cincinnati"),
        "cleveland browns" to listOf("cleveland browns", "browns", "cleveland"),
        "dallas cowboys" to listOf("dallas cowboys", "cowboys", "dallas"),
        "denver broncos" to listOf("denver broncos", "broncos", "denver"),
        "detroit lions" to listOf("detroit lions", "lions", "detroit"),
        "green bay packers" to listOf("green bay packers", "packers", "green bay"),
        "houston texans" to listOf("houston texans", "texans", "houston"),
        "indianapolis colts" to listOf("indianapolis colts", "colts", "indianapolis"),
        "jacksonville jaguars" to listOf("jacksonville jaguars", "jaguars", "jags", "jacksonville"),
        "kansas city chiefs" to listOf("kansas city chiefs", "chiefs", "kansas city", "kc chiefs"),
        "las vegas raiders" to listOf("las vegas raiders", "raiders", "las vegas"),
        "los angeles chargers" to listOf("los angeles chargers", "la chargers", "chargers"),
        "los angeles rams" to listOf("los angeles rams", "la rams", "rams"),
        "miami dolphins" to listOf("miami dolphins", "dolphins", "miami"),
        "minnesota vikings" to listOf("minnesota vikings", "vikings", "minnesota"),
        "new england patriots" to listOf("new england patriots", "patriots", "pats", "new england"),
        "new orleans saints" to listOf("new orleans saints", "saints", "new orleans"),
        "new york giants" to listOf("new york giants", "ny giants", "giants"),
        "new york jets" to listOf("new york jets", "ny jets", "jets"),
        "philadelphia eagles" to listOf("philadelphia eagles", "eagles", "philadelphia", "philly"),
        "pittsburgh steelers" to listOf("pittsburgh steelers", "steelers", "pittsburgh"),
        "san francisco 49ers" to listOf("san francisco 49ers", "49ers", "niners", "san francisco", "sf 49ers"),
        "seattle seahawks" to listOf("seattle seahawks", "seahawks", "seattle"),
        "tampa bay buccaneers" to listOf("tampa bay buccaneers", "buccaneers", "bucs", "tampa bay"),
        "tennessee titans" to listOf("tennessee titans", "titans", "tennessee"),
        "washington commanders" to listOf("washington commanders", "commanders", "washington")
    )

    // League-scoped NBA team aliases (used only for NBA games so mascots never collide with college)
    private val nbaTeamAliases: Map<String, List<String>> = mapOf(
        "atlanta hawks" to listOf("atlanta hawks", "hawks", "atlanta"),
        "boston celtics" to listOf("boston celtics", "celtics", "boston"),
        "brooklyn nets" to listOf("brooklyn nets", "nets", "brooklyn"),
        "charlotte hornets" to listOf("charlotte hornets", "hornets", "charlotte"),
        "chicago bulls" to listOf("chicago bulls", "bulls", "chicago"),
        "cleveland cavaliers" to listOf("cleveland cavaliers", "cavaliers", "cavs", "cleveland"),
        "dallas mavericks" to listOf("dallas mavericks", "mavericks", "mavs", "dallas"),
        "denver nuggets" to listOf("denver nuggets", "nuggets", "denver"),
        "detroit pistons" to listOf("detroit pistons", "pistons", "detroit"),
        "golden state warriors" to listOf("golden state warriors", "warriors", "golden state", "gsw"),
        "houston rockets" to listOf("houston rockets", "rockets", "houston"),
        "indiana pacers" to listOf("indiana pacers", "pacers", "indiana"),
        "la clippers" to listOf("la clippers", "los angeles clippers", "clippers"),
        "los angeles clippers" to listOf("los angeles clippers", "la clippers", "clippers"),
        "los angeles lakers" to listOf("los angeles lakers", "la lakers", "lakers"),
        "memphis grizzlies" to listOf("memphis grizzlies", "grizzlies", "memphis"),
        "miami heat" to listOf("miami heat", "heat", "miami"),
        "milwaukee bucks" to listOf("milwaukee bucks", "bucks", "milwaukee"),
        "minnesota timberwolves" to listOf("minnesota timberwolves", "timberwolves", "wolves", "minnesota"),
        "new orleans pelicans" to listOf("new orleans pelicans", "pelicans", "pels", "new orleans"),
        "new york knicks" to listOf("new york knicks", "ny knicks", "knicks"),
        "oklahoma city thunder" to listOf("oklahoma city thunder", "thunder", "oklahoma city", "okc"),
        "orlando magic" to listOf("orlando magic", "magic", "orlando"),
        "philadelphia 76ers" to listOf("philadelphia 76ers", "76ers", "sixers", "philadelphia"),
        "phoenix suns" to listOf("phoenix suns", "suns", "phoenix"),
        "portland trail blazers" to listOf("portland trail blazers", "trail blazers", "blazers", "portland"),
        "sacramento kings" to listOf("sacramento kings", "kings", "sacramento"),
        "san antonio spurs" to listOf("san antonio spurs", "spurs", "san antonio"),
        "toronto raptors" to listOf("toronto raptors", "raptors", "toronto"),
        "utah jazz" to listOf("utah jazz", "jazz", "utah"),
        "washington wizards" to listOf("washington wizards", "wizards", "washington")
    )

    // School-to-school aliases and specific team nicknames (NO TV network names, NO ambiguous 2-letter codes)
    val schoolAliases: Map<String, List<String>> = mapOf(
        "south carolina" to listOf("south carolina", "gamecocks", "south carolina gamecocks"),
        "uconn" to listOf("uconn", "connecticut", "uconn huskies", "connecticut huskies"),
        "connecticut" to listOf("uconn", "connecticut", "uconn huskies", "connecticut huskies"),
        "texas" to listOf("texas", "longhorns", "texas longhorns"),
        "lsu" to listOf("lsu", "louisiana state", "lsu tigers"),
        "usc" to listOf("usc", "southern california", "usc trojans", "southern california trojans"),
        "southern california" to listOf("usc", "southern california", "usc trojans", "southern california trojans"),
        "notre dame" to listOf("notre dame", "fighting irish", "notre dame fighting irish"),
        "ucla" to listOf("ucla", "ucla bruins"),
        "stanford" to listOf("stanford", "stanford cardinal"),
        "iowa" to listOf("iowa", "hawkeyes", "iowa hawkeyes"),
        "ohio state" to listOf("ohio state", "buckeyes", "ohio state buckeyes"),
        "maryland" to listOf("maryland", "terrapins", "terps", "maryland terrapins"),
        "nc state" to listOf("nc state", "north carolina state", "wolfpack", "nc state wolfpack"),
        "north carolina state" to listOf("nc state", "north carolina state", "wolfpack"),
        "oklahoma" to listOf("oklahoma", "sooners", "oklahoma sooners"),
        "duke" to listOf("duke", "blue devils", "duke blue devils"),
        "kansas state" to listOf("kansas state", "k state", "k-state", "kansas state wildcats"),
        "north carolina" to listOf("north carolina", "tar heels", "unc", "north carolina tar heels"),
        "tcu" to listOf("tcu", "horned frogs", "tcu horned frogs"),
        "louisville" to listOf("louisville", "louisville cardinals"),
        "baylor" to listOf("baylor", "baylor bears"),
        "tennessee" to listOf("tennessee", "lady vols", "volunteers", "tennessee volunteers"),
        "kentucky" to listOf("kentucky", "kentucky wildcats"),
        "alabama" to listOf("alabama", "crimson tide", "alabama crimson tide"),
        "georgia" to listOf("georgia", "lady bulldogs", "georgia bulldogs", "uga"),
        "florida" to listOf("florida", "florida gators"),
        "michigan" to listOf("michigan", "wolverines", "michigan wolverines"),
        "indiana" to listOf("indiana", "hoosiers", "indiana hoosiers"),
        "west virginia" to listOf("west virginia", "mountaineers", "wvu"),
        "ole miss" to listOf("ole miss", "mississippi", "ole miss rebels"),
        "mississippi" to listOf("ole miss", "mississippi", "ole miss rebels"),
        "iowa state" to listOf("iowa state", "cyclones", "iowa state cyclones"),
        "colorado" to listOf("colorado", "colorado buffaloes"),
        "oregon" to listOf("oregon", "oregon ducks"),
        "miami" to listOf("miami", "miami hurricanes"),
        "penn state" to listOf("penn state", "nittany lions", "penn state nittany lions"),
        "clemson" to listOf("clemson", "clemson tigers"),
        "illinois" to listOf("illinois", "fighting illini", "illini"),
        "kansas" to listOf("kansas", "jayhawks", "kansas jayhawks"),
        "texas a&m" to listOf("texas a&m", "texas a&m aggies", "tamu"),
        "texas tech" to listOf("texas tech", "red raiders", "texas tech red raiders"),
        "michigan state" to listOf("michigan state", "spartans", "michigan state spartans"),
        "florida state" to listOf("florida state", "seminoles", "fsu", "florida state seminoles"),
        "oklahoma state" to listOf("oklahoma state", "oklahoma state cowboys"),
        "georgia tech" to listOf("georgia tech", "yellow jackets", "georgia tech yellow jackets"),
        "georgia state" to listOf("georgia state", "georgia state panthers"),
        "georgia southern" to listOf("georgia southern", "georgia southern eagles"),
        "virginia tech" to listOf("virginia tech", "hokies", "virginia tech hokies"),
        "vanderbilt" to listOf("vanderbilt", "commodores"),
        "arkansas" to listOf("arkansas", "razorbacks"),
        "auburn" to listOf("auburn", "auburn tigers"),
        "missouri" to listOf("missouri", "mizzou", "missouri tigers"),
        "mississippi state" to listOf("mississippi state", "mississippi state bulldogs"),
        "pittsburgh" to listOf("pittsburgh", "pitt", "pitt panthers"),
        "pitt" to listOf("pittsburgh", "pitt", "pitt panthers"),
        "smu" to listOf("smu", "southern methodist", "smu mustangs"),
        "ucf" to listOf("ucf", "central florida", "ucf knights"),
        "byu" to listOf("byu", "brigham young", "byu cougars"),
        "utah" to listOf("utah", "utah utes"),
        "wisconsin" to listOf("wisconsin", "badgers"),
        "nebraska" to listOf("nebraska", "cornhuskers", "huskers"),
        "purdue" to listOf("purdue", "boilermakers"),
        "minnesota" to listOf("minnesota", "golden gophers"),
        "washington" to listOf("washington", "washington huskies"),
        "arizona" to listOf("arizona", "arizona wildcats"),
        "arizona state" to listOf("arizona state", "sun devils"),
        "syracuse" to listOf("syracuse", "syracuse orange"),
        "wake forest" to listOf("wake forest", "demon deacons"),
        "virginia" to listOf("virginia", "cavaliers", "uva"),
        "boise state" to listOf("boise state", "boise state broncos"),
        "notre dame fighting irish" to listOf("notre dame", "fighting irish")
    )

    // Unambiguous single-school mascots safe for exact team matching
    private val uniqueMascotAliases: Map<String, String> = mapOf(
        "south carolina" to "gamecocks",
        "alabama" to "crimson tide",
        "notre dame" to "fighting irish",
        "north carolina" to "tar heels",
        "iowa" to "hawkeyes",
        "ohio state" to "buckeyes",
        "michigan" to "wolverines",
        "oklahoma" to "sooners",
        "tcu" to "horned frogs",
        "texas" to "longhorns",
        "penn state" to "nittany lions",
        "indiana" to "hoosiers",
        "duke" to "blue devils",
        "kansas" to "jayhawks",
        "maryland" to "terrapins",
        "tennessee" to "lady vols",
        "georgia" to "lady bulldogs",
        "nebraska" to "cornhuskers",
        "purdue" to "boilermakers",
        "florida state" to "seminoles",
        "georgia tech" to "yellow jackets",
        "illinois" to "fighting illini",
        "wake forest" to "demon deacons",
        "arizona state" to "sun devils",
        "vanderbilt" to "commodores",
        "arkansas" to "razorbacks",
        "west virginia" to "mountaineers",
        "virginia tech" to "hokies",
        "nc state" to "wolfpack",
        "texas tech" to "red raiders"
    )

    // Common trailing mascots stripped when deriving a school name from an unlisted ESPN displayName
    private val commonTrailingMascots = setOf(
        "bulldogs", "tigers", "wildcats", "eagles", "beavers", "bears", "cardinals",
        "cougars", "panthers", "owls", "huskies", "knights", "pirates", "falcons",
        "hawks", "lions", "wolves", "rams", "broncos", "mustangs", "rebels",
        "trojans", "spartans", "gators", "aggies", "raiders", "cowboys", "ducks",
        "bruins", "buffaloes", "cyclones", "hurricanes", "longhorns", "sooners",
        "buckeyes", "wolverines", "gamecocks", "volunteers", "commodores",
        "razorbacks", "mountaineers", "seminoles", "hokies", "wolfpack",
        "badgers", "boilermakers", "cornhuskers", "hawkeyes", "hoosiers",
        "jayhawks", "terrapins", "cavaliers", "cardinal", "orange", "utes"
    )

    // Modifiers that distinguish a different school sharing a prefix (e.g. "Georgia" vs "Georgia Tech")
    private val schoolModifiers = setOf(
        "state", "st", "st.", "tech", "southern", "northern", "eastern", "western",
        "central", "a&m", "christian", "atlantic", "coast", "coastal", "poly",
        "international", "college", "university", "methodist", "baptist", "lutheran",
        "wesleyan", "pacific", "valley", "bay", "beach", "up", "park", "corpus",
        "missouri", "carolina", "virginia", "dakota", "mexico", "illinois"
    )

    private val precedingModifiers = setOf(
        "north", "south", "east", "west", "central", "northern", "southern",
        "eastern", "western", "middle", "new", "old"
    )

    private val nonSportsChannelPhrases = listOf(
        "abc news", "cbs news", "nbc news", "msnbc", "cnbc",
        "fox news", "fox business", "fox weather", "fox soul", "fox nation",
        "fox movies", "fox movie", "fox life", "fox crime",
        "abc family", "abc spark", "abc kids", "abc me",
        "cbs reality", "cbs drama", "cbs justice", "cbs action"
    )

    private val newsOnlyPhrases = setOf(
        "abc news", "cbs news", "nbc news", "msnbc", "cnbc", "fox news", "fox business", "fox weather"
    )

    private val otherSportKeywords = listOf(
        "volleyball", "softball", "soccer", "lacrosse", "wrestling",
        "baseball", "hockey", "golf", "tennis", "motorsport", "racing",
        "mma", "ufc", "boxing", "red bull"
    )

    private val blockedAbbrTokens = setOf(
        "usa", "acc", "sec", "big", "abc", "cbs", "nbc", "fox", "tnt", "tbs",
        "tbd", "all", "raw", "fhd", "uhd", "pro", "men", "top", "cup", "nfl",
        "nba", "mlb", "nhl", "mls", "ufc", "wwe", "ppv", "vip", "liv", "day"
    )

    private val qualityTagTokens = setOf(
        "hd", "fhd", "uhd", "sd", "4k", "8k", "1080p", "1080i", "720p", "480p",
        "2160p", "raw", "hevc", "h265", "h264", "60fps", "50fps", "30fps", "hq", "lq"
    )

    private val foxEnglishWords = setOf(
        "foxes", "foxed", "foxy", "foxhound", "foxhole", "foxtrot",
        "foxglove", "foxboro", "foxborough", "foxton", "foxworth", "foxwood", "foxwoods"
    )

    private val cwCompoundSuffixes = setOf(
        "tv", "hd", "fhd", "uhd", "sd", "east", "west", "local", "us", "usa",
        "atl", "atlanta", "ny", "nyc", "la", "chi", "dc", "wupa", "wpix", "ktla"
    )

    private val affiliateCompoundSuffixes = setOf(
        "tv", "dt", "cd", "hd", "fhd", "uhd", "sd", "abc", "cbs", "nbc", "fox", "cw",
        "atl", "atlanta", "ny", "nyc", "la", "chi", "dc", "east", "west", "local", "us", "usa"
    )

    private val compactNetworkTokens = setOf(
        "espnu", "espnews", "espnw", "secn", "accn", "accnx", "cbssn", "nbcsn",
        "mlbn", "nhln", "nbatv", "nfln", "trutv", "msnbc", "cnbc",
        "fdsn", "msgsn", "mnmt", "schn", "chsn", "nesn", "masn", "specsn",
        "nbcsba", "nbcsb", "nbcsca", "nbcsch", "nbcsp", "redzone"
    )

    private val majorBroadcastNetworks = listOf("abc", "cbs", "nbc", "fox", "cw", "espn", "tnt", "tbs", "fs 1", "fs 2")
    private val majorGluedNetworks = listOf("abc", "cbs", "nbc")

    private val genericTriggerStopwords = setOf(
        "the", "local", "affiliate", "east", "west", "network", "tv", "plus", "live", "channel", "digital"
    )

    private val usCityTokens = setOf(
        "atlanta", "atl", "nyc", "chicago", "dallas", "houston", "miami", "boston",
        "detroit", "seattle", "phoenix", "tampa", "orlando", "charlotte", "raleigh",
        "denver", "philly", "philadelphia", "baltimore", "pittsburgh", "minneapolis",
        "cleveland", "nashville", "memphis", "birmingham", "jacksonville", "austin",
        "sacramento", "portland", "vegas", "indianapolis", "columbus", "cincinnati",
        "milwaukee", "kansas", "oklahoma", "charleston", "savannah", "augusta", "macon",
        "knoxville", "chattanooga", "louisville", "richmond", "norfolk", "hartford"
    )

    private val foreignCountryWordMap = mapOf(
        "uk" to "UK",
        "britain" to "UK",
        "british" to "UK",
        "canada" to "CA",
        "canadian" to "CA",
        "australia" to "AU",
        "australian" to "AU",
        "mexico" to "MX",
        "mexican" to "MX",
        "spain" to "ES",
        "spanish" to "ES",
        "espanol" to "ES",
        "latino" to "LATAM",
        "latam" to "LATAM",
        "germany" to "DE",
        "german" to "DE",
        "deutsch" to "DE",
        "france" to "FR",
        "french" to "FR",
        "italy" to "IT",
        "italian" to "IT",
        "brazil" to "BR",
        "brasil" to "BR",
        "argentina" to "AR",
        "netherlands" to "NL",
        "dutch" to "NL",
        "poland" to "PL",
        "polish" to "PL",
        "portugal" to "PT",
        "portuguese" to "PT",
        "turkey" to "TR",
        "turkish" to "TR",
        "india" to "IN",
        "indian" to "IN",
        "japan" to "JP",
        "japanese" to "JP",
        "korea" to "KR",
        "korean" to "KR",
        "ireland" to "IE",
        "irish" to "IE",
        "arabic" to "ARAB",
        "greece" to "GR",
        "sweden" to "SE",
        "norway" to "NO",
        "denmark" to "DK",
        "finland" to "FI",
        "belgium" to "BE",
        "russia" to "RU",
        "romania" to "RO",
        "philippines" to "PH",
        "europe" to "EU"
    )

    // Precompiled regexes (zero Regex construction inside hot loops)
    private val leadingCountryPrefixRegex = Regex(
        "^(?:[\\[(\\{]?\\s*(?:us|usa|uk|ca|can|au|aus|mx|mex|es|esp|de|ger|fr|fra|it|ita|br|bra|nl|nld|pl|pol|pt|por|tr|tur|en|eng|na|eu|vip|ppv|uhd|fhd|hd|sd|raw|4k|hevc)\\s*[\\])\\}]?\\s*[:|\\-/•·>│┃║»►]+\\s*)+"
    )
    private val leadingUsPrefixRegex = Regex(
        "(?i)^(?:\\s*[\\[(\\{]?\\s*(?:us|usa|u\\.s\\.|u\\.s\\.a\\.|united\\s+states)\\s*[\\])\\}]?\\s*(?:[:|\\-/•·>│┃║»►]+|\\s+))"
    )
    private val leadingForeignPrefixRegex = Regex(
        "(?i)^(?:\\s*[\\[(\\{]?\\s*(uk|gb|ca|can|au|aus|nz|ie|irl|mx|mex|es|esp|de|ger|fr|fra|it|ita|br|bra|ar|arg|nl|nld|pl|pol|pt|por|tr|tur|in|ind|jp|jpn|kr|kor|za|rsa|latam|eu|ru|ro|gr|se|no|dk|fi|be|ch|at|ph|sg|my|th|vn|cn|hk|tw|ae|sa|il|cl|co|pe|ve)\\s*[\\])\\}]?\\s*[:|\\-/•·>│┃║»►]+)"
    )
    private val usStandaloneTokenRegex = Regex("(?i)(?<![a-z0-9])(us|usa|united\\s+states)(?![a-z0-9])")
    private val plusSuffixRegex = Regex("([a-z0-9])\\+(?![a-z0-9])")
    private val separatorsRegex = Regex("[^a-z0-9&\\s]+")
    private val letterDigitRegex = Regex("([a-z])(\\d)")
    private val digitLetterRegex = Regex("(\\d)([a-z])")
    private val multiSpaceRegex = Regex("\\s+")
    private val tokenSplitRegex = Regex("[^a-z0-9&]+")
    private val highQualityRawRegex = Regex("(?i)(?<![a-z0-9])(4k|uhd|fhd|1080p|hd)(?![a-z0-9])")
    private val rankPrefixRegex = Regex("^#\\d+\\s+")
    private val majorBroadcastQuickRegex = Regex(
        "(?i)(?<![a-z])(abc|cbs|nbc|fox|cw|espn|sec|acc|btn|fs1|fs2|tbs|tnt|trutv|peacock|paramount|big\\s*ten|nfl|nba|redzone|red\\s*zone|sunday\\s*ticket|league\\s*pass|game\\s*pass|prime\\s*video|amazon\\s*prime|netflix|fanduel|bally|msg|yes\\s*network|nesn|masn|altitude|monumental|spectrum\\s*sports|space\\s*city|chsn|nbcsn|nbc\\s*sports|waga|wsb|wxia|wanf|wgcl|wupa|wabc|kabc|wcbs|kcbs|wnbc|knbc|wnyw|kttv|wfld|wls|wbbm|wmaq)(?![a-z])"
    )

    // Thread-safe caches
    private val wordRegexCache = ConcurrentHashMap<String, Regex>()
    private val normalizedMetaCache = ConcurrentHashMap<String, CachedChannelMeta>()
    private val indexBuildLock = Any()

    @Volatile
    private var cachedPlaylistIndex: PlaylistIndex? = null

    private fun wordRegexFor(token: String): Regex {
        return wordRegexCache.computeIfAbsent(token) {
            Regex("(?<![a-z0-9])${Regex.escape(it)}(?![a-z0-9])")
        }
    }

    private fun tokenizeNormalized(normText: String): Set<String> {
        if (normText.isBlank()) return emptySet()
        val set = HashSet<String>(8)
        for (tok in normText.split(tokenSplitRegex)) {
            if (tok.isNotEmpty()) set.add(tok)
        }
        return set
    }

    private fun containsWord(text: String, token: String): Boolean {
        if (token.isBlank() || text.isBlank()) return false
        if (!text.contains(token)) return false
        return wordRegexFor(token).containsMatchIn(text)
    }

    private fun containsWordFast(text: String, tokens: Set<String>, token: String): Boolean {
        if (token.isBlank() || text.isBlank()) return false
        if (' ' !in token && '&' !in token && '+' !in token && '-' !in token) {
            return token in tokens
        }
        if (!text.contains(token)) return false
        return wordRegexFor(token).containsMatchIn(text)
    }

    /**
     * Fast check used by PlaylistRepository.filterSportsChannels so local broadcast networks
     * (ABC, CBS, NBC, FOX, CW, local affiliates) and sports-carrying networks are never stripped
     * from the playlist candidate pool by sports-only default filtering.
     */
    fun isMajorBroadcastNetworkChannel(name: String, groupTitle: String): Boolean {
        if (majorBroadcastQuickRegex.containsMatchIn(name) || majorBroadcastQuickRegex.containsMatchIn(groupTitle)) {
            return true
        }
        val lowerName = name.lowercase(Locale.ROOT)
        for (tok in lowerName.split(tokenSplitRegex)) {
            if (tok.length in 3..4 && tok in allAffiliateCallSigns) {
                return true
            }
        }
        return false
    }

    private fun detectCountryInfo(
        rawName: String,
        rawGroup: String,
        nameTokens: Set<String>,
        groupTokens: Set<String>
    ): Triple<Boolean, Boolean, String> {
        val hasUsAffiliate = nameTokens.any { it in allAffiliateCallSigns }
        val nameStartsUs = leadingUsPrefixRegex.containsMatchIn(rawName)
        val groupStartsUs = leadingUsPrefixRegex.containsMatchIn(rawGroup)
        val nameHasUsCity = nameTokens.any { it in usCityTokens }
        val nameStartsForeign = leadingForeignPrefixRegex.find(rawName)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT)
        val groupStartsForeign = leadingForeignPrefixRegex.find(rawGroup)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT)

        // Explicit US signal in channel name (US prefix or US affiliate call sign) always wins
        if (nameStartsUs || hasUsAffiliate) {
            return Triple(true, false, "US")
        }

        // Explicit foreign leading prefix in channel name
        if (nameStartsForeign != null) {
            return Triple(false, true, nameStartsForeign)
        }

        // Explicit foreign country word in channel name tokens
        for (tok in nameTokens) {
            val label = foreignCountryWordMap[tok]
            if (label != null) {
                return Triple(false, true, label)
            }
        }

        // Explicit US signal in group or US city in name
        if (groupStartsUs || nameHasUsCity || usStandaloneTokenRegex.containsMatchIn(rawName)) {
            return Triple(true, false, "US")
        }

        // Explicit foreign leading prefix or country word in group title
        if (groupStartsForeign != null) {
            return Triple(false, true, groupStartsForeign)
        }
        for (tok in groupTokens) {
            val label = foreignCountryWordMap[tok]
            if (label != null) {
                return Triple(false, true, label)
            }
        }

        if (usStandaloneTokenRegex.containsMatchIn(rawGroup)) {
            return Triple(true, false, "US")
        }

        return Triple(false, false, "")
    }

    private fun getOrBuildChannelMeta(channel: Channel): CachedChannelMeta {
        val existing = normalizedMetaCache[channel.id]
        if (existing != null && existing.rawName == channel.name && existing.rawGroup == channel.groupTitle) {
            return existing
        }
        val normName = normalizeChannelName(channel.name)
        val normGroup = normalizeChannelName(channel.groupTitle)
        val nameTokens = tokenizeNormalized(normName)
        val groupTokens = tokenizeNormalized(normGroup)
        val combinedTokens = if (groupTokens.isEmpty()) {
            nameTokens
        } else if (nameTokens.isEmpty()) {
            groupTokens
        } else {
            HashSet<String>(nameTokens.size + groupTokens.size).apply {
                addAll(nameTokens)
                addAll(groupTokens)
            }
        }
        val matchedNamePhrase = nonSportsChannelPhrases.firstOrNull { phrase ->
            containsWordFast(normName, nameTokens, phrase)
        }
        val matchedGroupPhrase = nonSportsChannelPhrases.firstOrNull { phrase ->
            containsWordFast(normGroup, groupTokens, phrase)
        }
        val isNews = matchedNamePhrase != null || matchedGroupPhrase != null
        val isHq = highQualityRawRegex.containsMatchIn(channel.name)
        val (isUs, isForeign, countryLabel) = detectCountryInfo(channel.name, channel.groupTitle, nameTokens, groupTokens)
        val meta = CachedChannelMeta(
            rawName = channel.name,
            rawGroup = channel.groupTitle,
            normName = normName,
            normGroup = normGroup,
            nameTokens = nameTokens,
            groupTokens = groupTokens,
            combinedTokens = combinedTokens,
            matchedNonSportsPhraseName = matchedNamePhrase,
            matchedNonSportsPhraseGroup = matchedGroupPhrase,
            isNewsOrNonSports = isNews,
            isHighQuality = isHq,
            isUsFeed = isUs,
            isOtherCountryFeed = isForeign,
            countryLabel = countryLabel
        )
        normalizedMetaCache[channel.id] = meta
        return meta
    }

    private fun getOrBuildPlaylistIndex(channels: List<Channel>): PlaylistIndex {
        val firstId = channels.firstOrNull()?.id ?: ""
        val lastId = channels.lastOrNull()?.id ?: ""
        val existing = cachedPlaylistIndex
        if (existing != null &&
            (existing.sourceList === channels ||
                    (existing.size == channels.size && existing.firstId == firstId && existing.lastId == lastId))
        ) {
            return existing
        }

        synchronized(indexBuildLock) {
            val recheck = cachedPlaylistIndex
            if (recheck != null &&
                (recheck.sourceList === channels ||
                        (recheck.size == channels.size && recheck.firstId == firstId && recheck.lastId == lastId))
            ) {
                return recheck
            }

            if (channels.isNotEmpty() && normalizedMetaCache.size > maxOf(channels.size * 2, 50_000)) {
                normalizedMetaCache.clear()
            }

            val entries = ArrayList<IndexedChannel>(channels.size)
            val postings = HashMap<String, MutableList<Int>>(maxOf(256, channels.size / 4))

            for (i in channels.indices) {
                val ch = channels[i]
                val meta = getOrBuildChannelMeta(ch)
                entries.add(IndexedChannel(ch, meta))
                for (tok in meta.combinedTokens) {
                    if (tok.length >= 2) {
                        var list = postings[tok]
                        if (list == null) {
                            list = ArrayList(4)
                            postings[tok] = list
                        }
                        list.add(i)
                    }
                }
            }

            val compactPostings = HashMap<String, IntArray>(postings.size)
            for ((tok, list) in postings) {
                compactPostings[tok] = list.toIntArray()
            }

            val built = PlaylistIndex(
                sourceList = channels,
                size = channels.size,
                firstId = firstId,
                lastId = lastId,
                entries = entries,
                tokenToIndices = compactPostings
            )
            cachedPlaylistIndex = built
            return built
        }
    }

    /**
     * Precomputes normalized channel names, group titles, and inverted token index ONCE per playlist
     * on Dispatchers.Default so per-game clicks never normalize or scan the full playlist on the main thread.
     */
    suspend fun warmPlaylistCache(channels: List<Channel>) {
        if (channels.isEmpty()) return
        withContext(Dispatchers.Default) {
            try {
                getOrBuildPlaylistIndex(channels)
            } catch (_: Throwable) {
                // Safe fallback
            }
        }
    }

    /**
     * Normalizes playlist channel names and group titles for resilient matching:
     * - lowercases
     * - strips leading country/provider prefixes with separators (US:, US|, USA -, etc.)
     * - keeps text inside [..] and (..) as extra words
     * - strips quality tags (HD, FHD, UHD, 4K, 1080p, 720p, RAW, etc.)
     * - splits letter-digit joins (ABC7 -> abc 7, ABC2 -> abc 2, ESPN2 -> espn 2, FS1 -> fs 1)
     * - splits glued callsign/network suffixes (WSBTV -> wsb tv, ABCATL -> abc atl, ABCNEWS -> abc news)
     */
    fun normalizeChannelName(raw: String): String {
        if (raw.isBlank()) return ""
        var s = raw.trim().lowercase(Locale.ROOT)
        // Strip leading country/provider prefixes with separators (does not strip "usa network")
        s = s.replace(leadingCountryPrefixRegex, "")
        // Convert trailing '+' on network names (e.g. ESPN+, SEC+, Paramount+, B1G+) to " plus"
        s = s.replace(plusSuffixRegex, "$1 plus")
        // Keep text inside brackets/parentheses as extra words and replace separators with spaces
        s = s.replace(separatorsRegex, " ")
        s = s.replace(multiSpaceRegex, " ").trim()
        if (s.isEmpty()) return ""

        val outTokens = ArrayList<String>(8)
        for (rawTok in s.split(' ')) {
            if (rawTok.isBlank()) continue
            if (rawTok in qualityTagTokens) continue

            // Protect B1G and A&M from letter-digit splitting
            if (rawTok == "b1g" || rawTok == "a&m") {
                outTokens.add(rawTok)
                continue
            }

            // Split letter-digit and digit-letter joins (e.g. abc7 -> abc 7, abc2 -> abc 2, espn2 -> espn 2, fs1 -> fs 1)
            val digitSplit = rawTok
                .replace(letterDigitRegex, "$1 $2")
                .replace(digitLetterRegex, "$1 $2")
                .split(' ')

            for (part in digitSplit) {
                if (part.isBlank() || part in qualityTagTokens) continue
                val expanded = splitGluedToken(part)
                for (sub in expanded) {
                    if (sub.isNotBlank() && sub !in qualityTagTokens) {
                        outTokens.add(sub)
                    }
                }
            }
        }
        return outTokens.joinToString(" ")
    }

    private fun splitGluedToken(token: String): List<String> {
        if (token.length <= 3) return listOf(token)

        // Preserve known compact network tokens intact
        if (token in compactNetworkTokens) {
            return listOf(token)
        }

        // Known glued sports/network compounds
        when (token) {
            "secnetwork" -> return listOf("sec", "network")
            "accnetwork" -> return listOf("acc", "network")
            "bigten" -> return listOf("big", "ten")
            "bigtennetwork" -> return listOf("big", "ten", "network")
            "cbssports" -> return listOf("cbs", "sports")
            "cbssportsnetwork" -> return listOf("cbs", "sports", "network")
            "nbcsports" -> return listOf("nbc", "sports")
            "foxsports" -> return listOf("fox", "sports")
            "foxsport" -> return listOf("fox", "sport")
            "espntv" -> return listOf("espn", "tv")
            "nflnetwork" -> return listOf("nfl", "network")
            "nflredzone" -> return listOf("nfl", "redzone")
            "sundayticket" -> return listOf("sunday", "ticket")
            "leaguepass" -> return listOf("league", "pass")
            "gamepass" -> return listOf("game", "pass")
            "primevideo" -> return listOf("prime", "video")
            "amazonprime" -> return listOf("amazon", "prime")
            "fanduelsports" -> return listOf("fanduel", "sports")
            "ballysports" -> return listOf("bally", "sports")
        }

        // Glued major network + market/direction/callsign/tag (e.g. abcatl -> abc atl, abcnews -> abc news, cbsatl -> cbs atl)
        for (net in majorGluedNetworks) {
            if (token.startsWith(net) && token.length >= net.length + 2) {
                val rest = token.substring(net.length)
                // Handle e.g. abcwsbtv -> abc wsb tv
                return listOf(net) + splitGluedToken(rest)
            }
        }

        // Glued FOX + market/callsign/tag (e.g. foxatlanta -> fox atlanta, foxwagatv -> fox waga tv, foxnews -> fox news)
        if (token.startsWith("fox") && token.length >= 5 && token !in foxEnglishWords) {
            val rest = token.substring(3)
            return listOf("fox") + splitGluedToken(rest)
        }

        // Glued CW + known suffix/market/affiliate (e.g. cwtv -> cw tv, cwatlanta -> cw atlanta, cwwupa -> cw wupa)
        if (token.startsWith("cw") && token.length >= 4) {
            val rest = token.substring(2)
            if (rest in cwCompoundSuffixes || rest in cwAffiliates) {
                return listOf("cw", rest)
            }
            if (rest.endsWith("tv") && rest.dropLast(2) in cwAffiliates) {
                return listOf("cw", rest.dropLast(2), "tv")
            }
        }

        // Glued local affiliate call sign + TV/DT/HD/market/network (e.g. wsbtv -> wsb tv, wagatv -> waga tv, wagafox -> waga fox)
        for (len in 4 downTo 3) {
            if (token.length > len) {
                val prefix = token.substring(0, len)
                if (prefix in allAffiliateCallSigns) {
                    val rest = token.substring(len)
                    if (rest in affiliateCompoundSuffixes) {
                        return listOf(prefix, rest)
                    }
                }
            }
        }

        return listOf(token)
    }

    private fun cleanTeamText(raw: String): String {
        return raw.trim()
            .replace(rankPrefixRegex, "")
            .lowercase(Locale.ROOT)
            .replace(multiSpaceRegex, " ")
            .trim()
    }

    /**
     * Used by ChannelsScreen when expanding search queries (includes both school aliases and network aliases).
     */
    fun getAliasesForName(name: String): List<String> {
        val cleaned = cleanTeamText(name)
        val normalized = normalizeChannelName(name)
        val result = mutableSetOf<String>()
        if (cleaned.isNotBlank()) result.add(cleaned)
        if (normalized.isNotBlank()) result.add(normalized)
        getSchoolAliasesForName(cleaned).forEach { result.add(it) }
        networkSynonyms[cleaned]?.let { result.addAll(it) }
        networkSynonyms[normalized]?.let { result.addAll(it) }
        return result.toList()
    }

    /**
     * Resilient search helper used by ChannelsScreen for both network searches (e.g. "ABC", "ESPN")
     * and team/matchup queries against precomputed normalized playlist channel names and groups.
     */
    fun matchesSearchQuery(channel: Channel, queryRaw: String): Boolean {
        val qTrim = queryRaw.trim()
        if (qTrim.isBlank()) return true

        val meta = getOrBuildChannelMeta(channel)
        return matchesSearchQueryWithMeta(channel, meta, qTrim)
    }

    private fun matchesSearchQueryWithMeta(channel: Channel, meta: CachedChannelMeta, qTrim: String): Boolean {
        val rawName = channel.name.lowercase(Locale.ROOT)
        val rawGroup = channel.groupTitle.lowercase(Locale.ROOT)
        val normName = meta.normName
        val normGroup = meta.normGroup

        val qLower = qTrim.lowercase(Locale.ROOT)
        val qNorm = normalizeChannelName(qTrim)

        val qNetParts = qLower.split("/", ",", ";", "|").map { it.trim() }.filter { it.isNotBlank() }
        val isKnownBroadcaster = networkSynonyms.containsKey(qLower) ||
                networkSynonyms.containsKey(qNorm) ||
                (qNetParts.isNotEmpty() && qNetParts.all { p ->
                    val pNorm = normalizeChannelName(p)
                    val pKey = canonicalNetworkKey(p)
                    networkSynonyms.containsKey(p) || networkSynonyms.containsKey(pNorm) || networkSynonyms.containsKey(pKey)
                })
        if (isKnownBroadcaster) {
            if (!qLower.contains("news") && meta.matchedNonSportsPhraseName != null) {
                return false
            }
            return broadcasterMatchScore(meta, qTrim) > 0
        }

        if (rawName.contains(qLower) || rawGroup.contains(qLower)) return true
        if (qNorm.isNotBlank() && (containsWordFast(normName, meta.nameTokens, qNorm) || containsWordFast(normGroup, meta.groupTokens, qNorm))) {
            return true
        }

        val parts = qLower.split(" @ ", " vs ", " vs. ", " / ", " - ")
            .map { cleanTeamText(it) }
            .filter { it.length >= 3 }

        for (part in parts) {
            val aliases = LinkedHashSet<String>()
            aliases.addAll(getSchoolAliasesForName(part))
            nflTeamAliases[part]?.let { aliases.addAll(it) }
            nbaTeamAliases[part]?.let { aliases.addAll(it) }
            if (aliases.any { alias ->
                    alias.length >= 3 && (matchesSchoolPhrase(normName, alias) || matchesSchoolPhrase(normGroup, alias))
                }
            ) {
                return true
            }
        }

        val queryAliases = getAliasesForName(qTrim)
        return queryAliases.any { alias ->
            alias.length >= 3 && (
                    containsWordFast(normName, meta.nameTokens, alias) ||
                            containsWordFast(normGroup, meta.groupTokens, alias) ||
                            rawName.contains(alias) || rawGroup.contains(alias)
                    )
        }
    }

    /**
     * Runs ChannelsScreen filtering completely off the main thread on Dispatchers.Default,
     * using precomputed normalized channel names and group titles.
     */
    suspend fun filterChannelsAsync(
        channels: List<Channel>,
        selectedFilterChip: String,
        searchQuery: String
    ): Pair<List<Channel>, Boolean> = withContext(Dispatchers.Default) {
        try {
            val isFilterActive = searchQuery.isNotBlank() || selectedFilterChip != "All"
            if (!isFilterActive) {
                return@withContext Pair(channels, false)
            }

            // Ensure normalized metadata is cached once per playlist
            getOrBuildPlaylistIndex(channels)

            var list: List<Channel> = when (selectedFilterChip) {
                "All" -> channels
                "Favorites" -> channels.filter { it.isFavorite }
                "NFL" -> channels.filter { ch ->
                    val meta = getOrBuildChannelMeta(ch)
                    val name = meta.normName
                    val grp = meta.normGroup
                    "nfl" in meta.nameTokens || "nfl" in meta.groupTokens ||
                            "nfln" in meta.nameTokens || "nfln" in meta.groupTokens ||
                            "redzone" in meta.nameTokens || "redzone" in meta.groupTokens ||
                            containsWordFast(name, meta.nameTokens, "red zone") ||
                            containsWordFast(grp, meta.groupTokens, "red zone") ||
                            containsWordFast(name, meta.nameTokens, "sunday ticket") ||
                            containsWordFast(grp, meta.groupTokens, "sunday ticket") ||
                            containsWordFast(name, meta.nameTokens, "game pass") ||
                            containsWordFast(grp, meta.groupTokens, "game pass") ||
                            containsWordFast(name, meta.nameTokens, "nfl network") ||
                            containsWordFast(grp, meta.groupTokens, "nfl network")
                }
                "NBA" -> channels.filter { ch ->
                    val meta = getOrBuildChannelMeta(ch)
                    val name = meta.normName
                    val grp = meta.normGroup
                    val isWnba = "wnba" in meta.nameTokens || "wnba" in meta.groupTokens
                    !isWnba && (
                            "nba" in meta.nameTokens || "nba" in meta.groupTokens ||
                                    "nbatv" in meta.nameTokens || "nbatv" in meta.groupTokens ||
                                    containsWordFast(name, meta.nameTokens, "nba tv") ||
                                    containsWordFast(grp, meta.groupTokens, "nba tv") ||
                                    containsWordFast(name, meta.nameTokens, "league pass") ||
                                    containsWordFast(grp, meta.groupTokens, "league pass")
                            )
                }
                "NCAAW" -> channels.filter { ch ->
                    val meta = getOrBuildChannelMeta(ch)
                    val name = meta.normName
                    val grp = meta.normGroup
                    name.contains("ncaaw") || name.contains("wbb") || name.contains("women") ||
                            name.contains("espn w") || name.contains("espnw") ||
                            grp.contains("ncaaw") || grp.contains("women") ||
                            name.contains("sec network") || name.contains("acc network") ||
                            name.contains("big ten") || name.contains("btn") ||
                            name.contains("espnu") || name.contains("espn 2") ||
                            name.contains("cbs sports") || name.contains("fs 1") || name.contains("fs 2")
                }
                "NCAA" -> channels.filter { ch ->
                    val meta = getOrBuildChannelMeta(ch)
                    val name = meta.normName
                    val grp = meta.normGroup
                    name.contains("ncaa") || name.contains("college") ||
                            grp.contains("ncaa") || grp.contains("college") ||
                            name.contains("sec network") || name.contains("acc network") ||
                            name.contains("big ten") || name.contains("btn") ||
                            name.contains("espnu") || name.contains("cbs sports")
                }
                "ESPN" -> channels.filter { ch ->
                    val meta = getOrBuildChannelMeta(ch)
                    val name = meta.normName
                    val grp = meta.normGroup
                    name.contains("espn") || grp.contains("espn") ||
                            name.contains("sec") || name.contains("acc")
                }
                else -> channels.filter {
                    it.name.contains(selectedFilterChip, ignoreCase = true) ||
                            it.groupTitle.contains(selectedFilterChip, ignoreCase = true)
                }
            }

            val qTrim = searchQuery.trim()
            if (qTrim.isNotBlank()) {
                list = list.filter { ch ->
                    matchesSearchQueryWithMeta(ch, getOrBuildChannelMeta(ch), qTrim)
                }
            }

            if (list.isEmpty() && channels.isNotEmpty()) {
                val sportsChannels = channels.filter { it.isSports }
                val widenedList = if (sportsChannels.isNotEmpty()) sportsChannels else channels
                Pair(widenedList, true)
            } else {
                Pair(list, false)
            }
        } catch (_: Throwable) {
            Pair(channels, false)
        }
    }

    /**
     * Pure school/team aliases (never matches sub-school prefix like "Michigan State" -> "Michigan").
     */
    private fun getSchoolAliasesForName(name: String): List<String> {
        val cleaned = cleanTeamText(name)
        if (cleaned.isBlank()) return emptyList()
        val result = mutableSetOf<String>()
        result.add(cleaned)
        val normalized = normalizeChannelName(cleaned)
        if (normalized.isNotBlank()) result.add(normalized)

        schoolAliases[cleaned]?.let { result.addAll(it) }
        for ((key, list) in schoolAliases) {
            if (cleaned == key || matchesSchoolPhrase(cleaned, key)) {
                result.addAll(list)
            }
        }

        // For schools not listed in schoolAliases (e.g. "Oregon State Beavers"), derive the base school name
        val words = cleaned.split(' ').filter { it.isNotBlank() }
        if (words.size >= 2 && words.last() in commonTrailingMascots) {
            val base = words.dropLast(1).joinToString(" ")
            if (base.length >= 4) {
                result.add(base)
                schoolAliases[base]?.let { result.addAll(it) }
            }
        }

        return result.toList()
    }

    private fun getTeamAliasesForLeague(name: String, league: String): List<String> {
        val cleaned = cleanTeamText(name)
        if (cleaned.isBlank()) return emptyList()
        val isNfl = league == "nfl" || league.startsWith("nfl ")
        val isNba = league == "nba" || league.startsWith("nba ")
        if (!isNfl && !isNba) {
            return getSchoolAliasesForName(cleaned)
        }
        val map = if (isNfl) nflTeamAliases else nbaTeamAliases
        val result = LinkedHashSet<String>()
        result.add(cleaned)
        val normalized = normalizeChannelName(cleaned)
        if (normalized.isNotBlank()) result.add(normalized)
        map[cleaned]?.let { result.addAll(it) }
        if (result.size <= 2) {
            for ((key, list) in map) {
                if (cleaned == key || list.any { it == cleaned }) {
                    result.addAll(list)
                }
            }
        }
        val words = cleaned.split(' ').filter { it.isNotBlank() }
        if (words.size >= 2) {
            val nickname = words.last()
            if (nickname.length >= 4) result.add(nickname)
        }
        return result.toList()
    }

    /**
     * Returns true when [text] refers to [school] without being a different school
     * (e.g., "georgia bulldogs" matches "georgia", and "georgia tech vs georgia" matches "georgia",
     * while "georgia tech", "georgia state", or "georgia southern" alone do NOT match "georgia").
     */
    private fun matchesSchoolPhrase(text: String, school: String): Boolean {
        if (text.isBlank() || school.isBlank()) return false
        if (text == school) return true
        // Fast substring reject before running regex
        if (!text.contains(school)) return false

        val regex = wordRegexFor(school)
        for (match in regex.findAll(text)) {
            var valid = true

            // Check word immediately before match
            val prefix = text.substring(0, match.range.first).trim()
            if (prefix.isNotEmpty()) {
                val prevWord = prefix.substringAfterLast(' ')
                if (prevWord in precedingModifiers && !school.startsWith("$prevWord ")) {
                    valid = false
                }
            }

            // Check word immediately after match
            if (valid) {
                val suffix = text.substring(match.range.last + 1).trim()
                if (suffix.isNotEmpty()) {
                    val nextWord = suffix.substringBefore(' ').trimEnd(',', '.', ':', ';', ')')
                    if (nextWord in schoolModifiers && !school.endsWith(" $nextWord")) {
                        valid = false
                    }
                    if (school == "miami" && (nextWord == "(oh)" || nextWord == "ohio" || nextWord == "redhawks")) {
                        valid = false
                    }
                }
            }

            if (valid) return true
        }

        return false
    }

    private fun hasConflictingBroadcastNetwork(meta: CachedChannelMeta, targetNet: String): Boolean {
        val normName = meta.normName
        val nameTokens = meta.nameTokens
        for (other in majorBroadcastNetworks) {
            if (other == targetNet) continue
            if (targetNet.startsWith("espn") && other == "espn") continue
            if (targetNet == "cbs sports" && other == "cbs") continue
            if (targetNet == "nbc sports" && other == "nbc") continue
            if ((targetNet == "fs1" || targetNet == "fs 1" || targetNet == "fs2" || targetNet == "fs 2") && other == "fox") continue
            if (containsWordFast(normName, nameTokens, other)) return true
        }
        for ((netKey, callSigns) in affiliatesByNetwork) {
            if (netKey == targetNet) continue
            if (nameTokens.any { it in callSigns }) return true
        }
        return false
    }

    private fun canonicalNetworkKey(rawNet: String): String {
        val trimmed = rawNet.trim().lowercase(Locale.ROOT)
        val norm = normalizeChannelName(trimmed)
        return when (trimmed) {
            "abc tv", "abc network" -> "abc"
            "cbs tv", "cbs network" -> "cbs"
            "fox tv", "fox network" -> "fox"
            "nbc tv", "nbc network" -> "nbc"
            "the cw", "cw tv", "cw network" -> "cw"
            else -> when (norm) {
                "abc tv", "abc network" -> "abc"
                "cbs tv", "cbs network" -> "cbs"
                "fox tv", "fox network" -> "fox"
                "nbc tv", "nbc network" -> "nbc"
                "the cw", "cw tv", "cw network" -> "cw"
                else -> when {
                    networkSynonyms.containsKey(trimmed) -> trimmed
                    networkSynonyms.containsKey(norm) -> norm
                    trimmed.startsWith("fanduel") || norm.startsWith("fanduel") || trimmed.startsWith("fdsn") || norm.startsWith("fdsn") -> "fanduel sports network"
                    trimmed.startsWith("bally") || norm.startsWith("bally") -> "bally sports"
                    trimmed.startsWith("nbcs ") || norm.startsWith("nbcs ") || trimmed.startsWith("nbc sports ") || norm.startsWith("nbc sports ") -> {
                        when {
                            norm.contains("boston") -> "nbc sports boston"
                            norm.contains("bay area") -> "nbc sports bay area"
                            norm.contains("california") -> "nbc sports california"
                            norm.contains("philadelphia") -> "nbc sports philadelphia"
                            norm.contains("chicago") -> "nbc sports chicago"
                            else -> "nbc sports"
                        }
                    }
                    trimmed.contains("prime video") || trimmed.contains("amazon") -> "prime video"
                    trimmed.startsWith("msg") || norm.startsWith("msg") -> "msg"
                    trimmed.startsWith("monumental") || norm.startsWith("monumental") -> "monumental sports network"
                    trimmed.startsWith("altitude") || norm.startsWith("altitude") -> "altitude sports"
                    trimmed.startsWith("space city") || norm.startsWith("space city") -> "space city home network"
                    trimmed.startsWith("spectrum sports") || norm.startsWith("spectrum sports") -> "spectrum sportsnet"
                    else -> trimmed
                }
            }
        }
    }

    private fun hasLocalBroadcastInBroadcaster(broadcasterRaw: String): Boolean {
        if (broadcasterRaw.isBlank()) return false
        return broadcasterRaw.lowercase(Locale.ROOT)
            .split("/", ",", ";", "|")
            .any { part -> canonicalNetworkKey(part) in localBroadcastNetworks }
    }

    private fun exclusionReasonForKeyword(kw: String, text: String, tokens: Set<String>): String? {
        // Guard specific sub-channels so "ESPN" does not falsely match "ESPN2", "ESPNU", "ESPNews", "ESPN+", "ESPNW"
        if (kw == "espn") {
            return when {
                "espn2" in tokens || containsWordFast(text, tokens, "espn 2") -> "excluded sub-channel (ESPN2)"
                "espnu" in tokens || containsWordFast(text, tokens, "espn u") -> "excluded sub-channel (ESPNU)"
                "espnews" in tokens || containsWordFast(text, tokens, "espn news") -> "excluded news phrase (ESPNews)"
                containsWordFast(text, tokens, "espn+") || containsWordFast(text, tokens, "espn plus") -> "excluded sub-channel (ESPN+)"
                "espnw" in tokens || containsWordFast(text, tokens, "espn w") -> "excluded sub-channel (ESPNW)"
                "espn3" in tokens || containsWordFast(text, tokens, "espn 3") -> "excluded sub-channel (ESPN3)"
                containsWordFast(text, tokens, "espn deportes") -> "excluded non-match (ESPN Deportes)"
                else -> null
            }
        }

        // Guard "ACC" from matching "ACC Digital Network" (highlight FAST loop)
        if (kw == "acc" && text.contains("acc digital")) {
            return "excluded highlight loop (ACC Digital)"
        }

        // Guard broadcast CBS/NBC/FOX from matching sports spin-offs, regional Bally/RSN, or Deportes
        if (kw == "cbs" && ("cbssn" in tokens || containsWordFast(text, tokens, "cbs sports"))) {
            return "excluded sports sub-channel (CBS Sports)"
        }
        if (kw == "nbc" && ("nbcsn" in tokens || containsWordFast(text, tokens, "nbc sports"))) {
            return "excluded sports sub-channel (NBC Sports)"
        }
        if (kw == "fox") {
            return when {
                "fs1" in tokens || containsWordFast(text, tokens, "fs 1") || containsWordFast(text, tokens, "fox sports 1") || containsWordFast(text, tokens, "fox sport 1") ->
                    "excluded sports sub-channel (FS1)"
                "fs2" in tokens || containsWordFast(text, tokens, "fs 2") || containsWordFast(text, tokens, "fox sports 2") || containsWordFast(text, tokens, "fox sport 2") ->
                    "excluded sports sub-channel (FS2)"
                "bally" in tokens || containsWordFast(text, tokens, "bally sports") ->
                    "excluded regional RSN (Bally)"
                containsWordFast(text, tokens, "fox deportes") ->
                    "excluded non-match (FOX Deportes)"
                containsWordFast(text, tokens, "fox soccer") ->
                    "excluded sports sub-channel (FOX Soccer)"
                containsWordFast(text, tokens, "fox sports") || containsWordFast(text, tokens, "fox sport") ->
                    "excluded regional/sports sub-channel (FOX Sports)"
                else -> null
            }
        }

        return null
    }

    private fun isExcludedForKeyword(kw: String, text: String, tokens: Set<String>): Boolean {
        return exclusionReasonForKeyword(kw, text, tokens) != null
    }

    private fun localBroadcastPreferenceBonus(meta: CachedChannelMeta, netKey: String): Int {
        if (netKey !in localBroadcastNetworks) return 0
        var bonus = 0
        val atlAffiliates = atlantaAffiliatesByNetwork[netKey] ?: emptySet()
        val hasAtlAffiliate = atlAffiliates.isNotEmpty() && meta.nameTokens.any { it in atlAffiliates }
        val hasAtlName = "atlanta" in meta.nameTokens || "atl" in meta.nameTokens
        val hasEast = ("east" in meta.nameTokens || "est" in meta.nameTokens || "et" in meta.nameTokens) &&
                "west" !in meta.nameTokens
        val hasWest = "west" in meta.nameTokens && "east" !in meta.nameTokens

        // Prefer local Atlanta affiliate (e.g. WAGA for FOX, WSB for ABC) and US East feed when several match
        if (hasAtlAffiliate) bonus += 60
        if (hasAtlName) bonus += if (hasAtlAffiliate) 20 else 55
        if (hasEast) bonus += 50
        else if (hasWest) bonus += 10

        if (meta.isUsFeed) bonus += 20
        if (meta.isOtherCountryFeed) bonus -= 150
        return bonus
    }

    /**
     * Scores how well a pre-normalized channel matches the game's broadcaster:
     * - 540+: exact network + matching local affiliate call sign in channel name (e.g. "FOX 5 (WAGA) ATLANTA")
     * - 500+: exact network in channel name (e.g. "FOX 5", "US| FOX HD", "FOX EAST", "ABC 7", "ESPN 2")
     * - 490+: local affiliate call sign in channel name (e.g. "WAGA TV", "WSB TV", "WXIA")
     * - 360+: broadcaster matched in group title only (when channel name has no conflicting network)
     * - 0: no broadcaster match
     */
    private fun broadcasterMatchScore(meta: CachedChannelMeta, broadcasterRaw: String): Int {
        val parts = broadcasterRaw.lowercase(Locale.ROOT)
            .split("/", ",", ";", "|")
            .map { it.trim() }
            .filter { it.isNotBlank() }

        if (parts.isEmpty()) return 0

        val normName = meta.normName
        val normGroup = meta.normGroup
        val nameTokens = meta.nameTokens
        val groupTokens = meta.groupTokens

        var bestScore = 0

        for (rawNet in parts) {
            val netNorm = normalizeChannelName(rawNet)
            val netKey = canonicalNetworkKey(rawNet)

            val affiliateSet = affiliatesByNetwork[netKey] ?: emptySet()
            val allKeywords = LinkedHashSet<String>()
            allKeywords.add(rawNet)
            if (netNorm.isNotBlank()) allKeywords.add(netNorm)
            if (netKey.isNotBlank()) allKeywords.add(netKey)
            networkSynonyms[netKey]?.let { allKeywords.addAll(it) }
            networkSynonyms[rawNet]?.let { allKeywords.addAll(it) }

            val nameNetworkHit = allKeywords.any { kw ->
                kw !in affiliateSet &&
                        containsWordFast(normName, nameTokens, kw) &&
                        !isExcludedForKeyword(kw, normName, nameTokens)
            }
            val nameAffiliateHit = affiliateSet.isNotEmpty() &&
                    nameTokens.any { it in affiliateSet } &&
                    !isExcludedForKeyword(netKey, normName, nameTokens)

            val prefBonus = localBroadcastPreferenceBonus(meta, netKey)

            if (nameNetworkHit && nameAffiliateHit) {
                bestScore = maxOf(bestScore, maxOf(1, 540 + prefBonus))
                continue
            }
            if (nameNetworkHit) {
                bestScore = maxOf(bestScore, maxOf(1, 500 + prefBonus))
                continue
            }
            if (nameAffiliateHit) {
                bestScore = maxOf(bestScore, maxOf(1, 490 + prefBonus))
                continue
            }

            // Fallback: check group title ONLY if group is not a news/non-sports group and channel name has no conflicting network
            if (meta.matchedNonSportsPhraseGroup == null && !hasConflictingBroadcastNetwork(meta, netKey)) {
                val groupHit = allKeywords.any { kw ->
                    containsWordFast(normGroup, groupTokens, kw) &&
                            !isExcludedForKeyword(kw, normName, nameTokens) &&
                            !isExcludedForKeyword(kw, normGroup, groupTokens)
                }
                if (groupHit) {
                    bestScore = maxOf(bestScore, maxOf(1, 360 + prefBonus))
                }
            }
        }

        return bestScore
    }

    private fun diagnoseBroadcasterRejection(
        channel: Channel,
        meta: CachedChannelMeta,
        broadcasterRaw: String,
        league: String,
        excludeChannelIds: Set<String>
    ): String {
        if (excludeChannelIds.isNotEmpty() && channel.id in excludeChannelIds) {
            return "already used in another slot"
        }

        meta.matchedNonSportsPhraseName?.let { phrase ->
            val kind = if (phrase in newsOnlyPhrases) "excluded news phrase" else "excluded non-match"
            return "$kind ($phrase)"
        }

        val parts = broadcasterRaw.lowercase(Locale.ROOT)
            .split("/", ",", ";", "|")
            .map { it.trim() }
            .filter { it.isNotBlank() }

        for (rawNet in parts) {
            val netKey = canonicalNetworkKey(rawNet)
            exclusionReasonForKeyword(netKey, meta.normName, meta.nameTokens)?.let { return it }
            if (netKey in localBroadcastNetworks && "bally" in meta.nameTokens) {
                return "excluded regional RSN (Bally)"
            }
        }

        meta.matchedNonSportsPhraseGroup?.let { phrase ->
            val kind = if (phrase in newsOnlyPhrases) "excluded news group" else "excluded non-match group"
            return "$kind ($phrase)"
        }

        for (rawNet in parts) {
            val netKey = canonicalNetworkKey(rawNet)
            exclusionReasonForKeyword(netKey, meta.normGroup, meta.groupTokens)?.let { return "$it in group" }
        }

        val wrongSportName = otherSportKeywords.firstOrNull { sp ->
            !league.contains(sp) && containsWordFast(meta.normName, meta.nameTokens, sp)
        }
        if (wrongSportName != null) {
            return "wrong sport in name ($wrongSportName)"
        }

        val isLocalBcast = hasLocalBroadcastInBroadcaster(broadcasterRaw)
        if (!isLocalBcast) {
            val wrongSportGroup = otherSportKeywords.firstOrNull { sp ->
                !league.contains(sp) && containsWordFast(meta.normGroup, meta.groupTokens, sp)
            }
            if (wrongSportGroup != null) {
                return "wrong group filter ($wrongSportGroup)"
            }
        }

        if (meta.isOtherCountryFeed) {
            val cLabel = meta.countryLabel.ifBlank { "non-US" }
            return "other country ($cLabel)"
        }

        for (rawNet in parts) {
            val netKey = canonicalNetworkKey(rawNet)
            if (hasConflictingBroadcastNetwork(meta, netKey)) {
                return "conflicting network in channel name"
            }
        }

        return "failed word match (norm: '${meta.normName}')"
    }

    private fun collectRejectedBroadcasterSamples(
        index: PlaylistIndex,
        broadcasterRaw: String,
        league: String,
        excludeChannelIds: Set<String>,
        maxSamples: Int = 5
    ): List<RejectedBroadcasterCandidate> {
        if (broadcasterRaw.isBlank()) return emptyList()
        val searchWords = broadcasterRaw.lowercase(Locale.ROOT)
            .split("/", ",", ";", "|")
            .flatMap { part ->
                val trimmed = part.trim()
                val key = canonicalNetworkKey(trimmed)
                listOf(trimmed, key)
            }
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinct()

        if (searchWords.isEmpty()) return emptyList()

        val samples = ArrayList<RejectedBroadcasterCandidate>(maxSamples)
        for (entry in index.entries) {
            val ch = entry.channel
            val rawNameLower = ch.name.lowercase(Locale.ROOT)
            val rawGroupLower = ch.groupTitle.lowercase(Locale.ROOT)
            val hitsRaw = searchWords.any { w -> rawNameLower.contains(w) || rawGroupLower.contains(w) }
            if (!hitsRaw) continue

            val reason = diagnoseBroadcasterRejection(
                channel = ch,
                meta = entry.meta,
                broadcasterRaw = broadcasterRaw,
                league = league,
                excludeChannelIds = excludeChannelIds
            )
            samples.add(
                RejectedBroadcasterCandidate(
                    rawName = ch.name,
                    rawGroup = ch.groupTitle,
                    reason = reason
                )
            )
            if (samples.size >= maxSamples) break
        }
        return samples
    }

    private fun teamMatchesChannel(
        meta: CachedChannelMeta,
        aliases: List<String>,
        abbr: String
    ): Int {
        // 2 = name/alias/mascot match, 1 = unambiguous 3+ letter abbreviation match, 0 = no match
        for (alias in aliases) {
            if (alias.length >= 3 && (matchesSchoolPhrase(meta.normName, alias) || matchesSchoolPhrase(meta.normGroup, alias))) {
                return 2
            }
        }
        if (abbr.length >= 3 && abbr !in blockedAbbrTokens && abbr in meta.nameTokens) {
            return 1
        }
        return 0
    }

    /**
     * Builds the set of cheap trigger tokens (team tokens, network tokens, local affiliate call signs)
     * so we can pre-filter tens of thousands of playlist channels down to only plausible candidates
     * before running any detailed scoring.
     */
    private fun collectPrefilterTriggerTokens(
        hAliases: List<String>,
        aAliases: List<String>,
        hAbbr: String,
        aAbbr: String,
        broadcasterRaw: String,
        league: String = ""
    ): Set<String> {
        val triggers = HashSet<String>(64)

        fun addSignificantWordOfPhrase(phrase: String) {
            val trimmed = phrase.trim()
            if (trimmed.isEmpty()) return
            val norm = if (trimmed.any { it == '-' || it == '+' || it == '.' }) normalizeChannelName(trimmed) else trimmed
            val parts = norm.split(tokenSplitRegex).filter { it.length >= 2 }
            val chosen = parts.firstOrNull { it !in genericTriggerStopwords } ?: parts.firstOrNull()
            if (chosen != null) triggers.add(chosen)
        }

        for (alias in hAliases) {
            if (alias.length >= 3) addSignificantWordOfPhrase(alias)
        }
        for (alias in aAliases) {
            if (alias.length >= 3) addSignificantWordOfPhrase(alias)
        }
        if (hAbbr.length >= 3 && hAbbr !in blockedAbbrTokens) triggers.add(hAbbr)
        if (aAbbr.length >= 3 && aAbbr !in blockedAbbrTokens) triggers.add(aAbbr)

        if (league == "nfl" || league.startsWith("nfl ")) {
            triggers.add("redzone")
            triggers.add("sunday")
            triggers.add("ticket")
        }

        if (broadcasterRaw.isNotBlank()) {
            val parts = broadcasterRaw.lowercase(Locale.ROOT)
                .split("/", ",", ";", "|")
                .map { it.trim() }
                .filter { it.isNotBlank() }

            for (rawNet in parts) {
                val netNorm = normalizeChannelName(rawNet)
                val netKey = canonicalNetworkKey(rawNet)
                addSignificantWordOfPhrase(rawNet)
                if (netNorm.isNotBlank()) addSignificantWordOfPhrase(netNorm)
                if (netKey.isNotBlank()) addSignificantWordOfPhrase(netKey)
                networkSynonyms[netKey]?.forEach { kw -> addSignificantWordOfPhrase(kw) }
                affiliatesByNetwork[netKey]?.let { triggers.addAll(it) }
            }
        }

        return triggers
    }

    fun findMatchReport(
        channels: List<Channel>,
        homeDisplayName: String,
        homeAbbr: String,
        awayDisplayName: String,
        awayAbbr: String,
        network: String,
        leagueOrSport: String = "",
        excludeChannelIds: Set<String> = emptySet(),
        limit: Int = 8
    ): ChannelMatchReport {
        return try {
            val net = network.trim()
            if (channels.isEmpty()) {
                return ChannelMatchReport(
                    broadcasterRaw = net,
                    channelsChecked = 0,
                    matches = emptyList()
                )
            }

            val index = getOrBuildPlaylistIndex(channels)
            val availableCount = if (excludeChannelIds.isEmpty()) {
                index.entries.size
            } else {
                index.entries.count { it.channel.id !in excludeChannelIds }
            }
            if (availableCount == 0) {
                return ChannelMatchReport(
                    broadcasterRaw = net,
                    channelsChecked = 0,
                    matches = emptyList()
                )
            }

            val hClean = cleanTeamText(homeDisplayName)
            val aClean = cleanTeamText(awayDisplayName)
            val hAbbr = homeAbbr.trim().lowercase(Locale.ROOT)
            val aAbbr = awayAbbr.trim().lowercase(Locale.ROOT)
            val league = leagueOrSport.trim().lowercase(Locale.ROOT)

            val isNfl = league == "nfl" || league.startsWith("nfl ")
            val isNba = league == "nba" || league.startsWith("nba ")
            val hAliases = getTeamAliasesForLeague(hClean, league)
            val aAliases = getTeamAliasesForLeague(aClean, league)
            val isWbb = league.contains("ncaaw") || league.contains("women") || league.contains("wbb")
            val isLocalBcastGame = hasLocalBroadcastInBroadcaster(net)

            // Step 1: Cheap pre-filter via inverted token index (only score channels containing a team/network/affiliate token)
            val triggerTokens = collectPrefilterTriggerTokens(hAliases, aAliases, hAbbr, aAbbr, net, league)
            val candidateIndices = LinkedHashSet<Int>()
            for (tok in triggerTokens) {
                val arr = index.tokenToIndices[tok] ?: continue
                for (idx in arr) {
                    candidateIndices.add(idx)
                }
            }

            if (candidateIndices.isEmpty()) {
                val rejected = if (net.isNotBlank()) {
                    collectRejectedBroadcasterSamples(index, net, league, excludeChannelIds)
                } else {
                    emptyList()
                }
                return ChannelMatchReport(
                    broadcasterRaw = net,
                    channelsChecked = availableCount,
                    matches = emptyList(),
                    rejectedSamples = rejected
                )
            }

            val scoredWithCountry = ArrayList<Pair<ScoredChannelMatch, Boolean>>(minOf(candidateIndices.size, 64))

            for (idx in candidateIndices) {
                val entry = index.entries[idx]
                val channel = entry.channel
                if (excludeChannelIds.isNotEmpty() && channel.id in excludeChannelIds) continue

                val meta = entry.meta

                // Always reject explicit news/business/weather/movies/soul/nation channel NAMES
                if (meta.matchedNonSportsPhraseName != null) continue

                // Reject explicitly wrong sports in channel NAME (e.g. Red Bull TV, Golf Channel, FOX Soccer)
                val wrongSportInName = otherSportKeywords.any { sp ->
                    !league.contains(sp) && containsWordFast(meta.normName, meta.nameTokens, sp)
                }
                if (wrongSportInName) continue

                val netScore = if (net.isNotBlank()) broadcasterMatchScore(meta, net) else 0
                val hasNetwork = netScore > 0
                val hasLocalBroadcastNameMatch = isLocalBcastGame && netScore >= 400

                // Prevent cross-league bleed for NBA/NFL (e.g. WNBA/NCAAW channels for NBA, CFB/NCAA for NFL)
                if (!hasLocalBroadcastNameMatch) {
                    if (isNba && ("wnba" in meta.combinedTokens || "ncaaw" in meta.combinedTokens || "ncaam" in meta.combinedTokens)) {
                        continue
                    }
                    if (isNfl && ("cfb" in meta.combinedTokens || "ncaa" in meta.combinedTokens || "cfl" in meta.combinedTokens)) {
                        continue
                    }
                }

                // For non-local-broadcast matches, also reject news/non-sports groups and wrong-sport groups.
                // Local broadcast channels (ABC/CBS/NBC/FOX/CW) live in general/entertainment groups and
                // must NEVER be dropped because of group-level sports filters.
                if (!hasLocalBroadcastNameMatch) {
                    if (meta.matchedNonSportsPhraseGroup != null) continue
                    val wrongSportInGroup = otherSportKeywords.any { sp ->
                        !league.contains(sp) && containsWordFast(meta.normGroup, meta.groupTokens, sp)
                    }
                    if (wrongSportInGroup) continue
                }

                val homeMatchLevel = teamMatchesChannel(meta, hAliases, hAbbr)
                val awayMatchLevel = teamMatchesChannel(meta, aAliases, aAbbr)
                val hasHome = homeMatchLevel > 0
                val hasAway = awayMatchLevel > 0
                val hasBothTeams = hasHome && hasAway
                val hasOneTeam = hasHome || hasAway

                // Extra NFL package candidates: NFL RedZone and NFL Sunday Ticket
                val isNflSundayTicket = isNfl && (
                        containsWordFast(meta.normName, meta.nameTokens, "sunday ticket") ||
                                containsWordFast(meta.normGroup, meta.groupTokens, "sunday ticket")
                        )
                val isNflRedZone = isNfl && (
                        "redzone" in meta.nameTokens ||
                                containsWordFast(meta.normName, meta.nameTokens, "red zone")
                        )
                val isNflPackageCandidate = isNflSundayTicket || isNflRedZone

                // STRICT RULE: Must match EITHER both teams, the game's broadcaster, NFL RedZone/Sunday Ticket (for NFL), OR one of the two teams.
                // NEVER fall back to random sports channels or Red Bull TV.
                if (!hasBothTeams && !hasNetwork && !hasOneTeam && !isNflPackageCandidate) continue

                var score: Int
                val reason: String

                when {
                    // Tier 1: Event-style channel listing BOTH teams (e.g. NBA 01 / NBA League Pass / NFL Game Pass / Sunday Ticket with both teams)
                    hasBothTeams -> {
                        score = 1000
                        if (hasNetwork) score += 150
                        val isProPassFeed = (isNba && ("nba" in meta.combinedTokens || containsWordFast(meta.normName, meta.nameTokens, "league pass") || containsWordFast(meta.normGroup, meta.groupTokens, "league pass"))) ||
                                (isNfl && ("nfl" in meta.combinedTokens || isNflSundayTicket || containsWordFast(meta.normName, meta.nameTokens, "game pass") || containsWordFast(meta.normGroup, meta.groupTokens, "game pass")))
                        if (isProPassFeed) score += 30
                        reason = if (hasNetwork) "Both teams + network" else "Both teams event"
                    }
                    // Tier 2: Exact network or local affiliate for the game's broadcaster
                    hasNetwork -> {
                        score = netScore
                        if (hasOneTeam) score += 120
                        reason = when {
                            netScore >= 540 -> "Network + affiliate"
                            netScore >= 500 -> "Network"
                            netScore >= 480 -> "Local affiliate"
                            else -> "Network group"
                        }
                    }
                    // Tier 2b: Extra NFL package candidates (NFL Sunday Ticket & NFL RedZone)
                    isNflSundayTicket -> {
                        score = if (hasOneTeam) 380 else 320
                        reason = if (hasOneTeam) "NFL Sunday Ticket + team" else "NFL Sunday Ticket"
                    }
                    isNflRedZone -> {
                        score = 300
                        reason = "NFL RedZone"
                    }
                    // Tier 3: One-team channel
                    else -> {
                        score = if (maxOf(homeMatchLevel, awayMatchLevel) >= 2) 220 else 120
                        reason = "Single team"
                    }
                }

                // League / Women's basketball bonus (only when already qualified)
                val primaryLeagueToken = league.substringBefore(' ')
                if (primaryLeagueToken.isNotBlank() && (
                            containsWordFast(meta.normName, meta.nameTokens, primaryLeagueToken) ||
                                    containsWordFast(meta.normGroup, meta.groupTokens, primaryLeagueToken)
                            )
                ) {
                    score += 20
                }
                if (isWbb) {
                    val matchesWbb = "ncaaw" in meta.combinedTokens || "wbb" in meta.nameTokens ||
                            "women" in meta.combinedTokens || "espnw" in meta.nameTokens ||
                            containsWordFast(meta.normName, meta.nameTokens, "espn w")
                    if (matchesWbb) {
                        score += 40
                    }
                }

                // Small tie-breaker for HD/4K (and sports-tag only for non-local-broadcast games)
                if (meta.isHighQuality) score += 5
                if (channel.isSports && !isLocalBcastGame) score += 2

                scoredWithCountry.add(ScoredChannelMatch(channel = channel, score = score, reason = reason) to meta.isOtherCountryFeed)
            }

            // Reject other-country feeds when any US / neutral feed exists
            val hasUsOrNeutralMatch = scoredWithCountry.any { !it.second }
            val filteredMatches = if (hasUsOrNeutralMatch) {
                scoredWithCountry.filter { !it.second }.map { it.first }
            } else {
                scoredWithCountry.map { it.first }
            }

            val sortedMatches = filteredMatches.sortedByDescending { it.score }

            val rejectedSamples = if (sortedMatches.isEmpty() && net.isNotBlank()) {
                collectRejectedBroadcasterSamples(index, net, league, excludeChannelIds)
            } else {
                emptyList()
            }

            ChannelMatchReport(
                broadcasterRaw = net,
                channelsChecked = availableCount,
                matches = if (sortedMatches.size > limit) sortedMatches.subList(0, limit).toList() else sortedMatches,
                rejectedSamples = rejectedSamples
            )
        } catch (_: Throwable) {
            ChannelMatchReport(
                broadcasterRaw = network.trim(),
                channelsChecked = channels.size,
                matches = emptyList()
            )
        }
    }

    suspend fun findMatchReportForGameAsync(
        game: Game,
        channels: List<Channel>,
        excludeChannelIds: Set<String> = emptySet(),
        limit: Int = 8
    ): ChannelMatchReport = withContext(Dispatchers.Default) {
        try {
            findMatchReportForGame(game, channels, excludeChannelIds, limit)
        } catch (_: Throwable) {
            ChannelMatchReport(
                broadcasterRaw = game.network.trim(),
                channelsChecked = channels.size,
                matches = emptyList()
            )
        }
    }

    suspend fun findMatchReportForNcaaGameAsync(
        game: NcaaGame,
        channels: List<Channel>,
        excludeChannelIds: Set<String> = emptySet(),
        limit: Int = 8
    ): ChannelMatchReport = withContext(Dispatchers.Default) {
        try {
            findMatchReportForNcaaGame(game, channels, excludeChannelIds, limit)
        } catch (_: Throwable) {
            ChannelMatchReport(
                broadcasterRaw = game.network.trim(),
                channelsChecked = channels.size,
                matches = emptyList()
            )
        }
    }

    fun findMatchReportForGame(
        game: Game,
        channels: List<Channel>,
        excludeChannelIds: Set<String> = emptySet(),
        limit: Int = 8
    ): ChannelMatchReport {
        return findMatchReport(
            channels = channels,
            homeDisplayName = game.homeTeam.displayName,
            homeAbbr = game.homeTeam.abbreviation,
            awayDisplayName = game.awayTeam.displayName,
            awayAbbr = game.awayTeam.abbreviation,
            network = game.network,
            leagueOrSport = "${game.league} ${game.sport}".trim(),
            excludeChannelIds = excludeChannelIds,
            limit = limit
        )
    }

    fun findMatchReportForNcaaGame(
        game: NcaaGame,
        channels: List<Channel>,
        excludeChannelIds: Set<String> = emptySet(),
        limit: Int = 8
    ): ChannelMatchReport {
        return findMatchReport(
            channels = channels,
            homeDisplayName = game.homeTeam.displayName,
            homeAbbr = game.homeTeam.abbreviation,
            awayDisplayName = game.awayTeam.displayName,
            awayAbbr = game.awayTeam.abbreviation,
            network = game.network,
            leagueOrSport = "CFB",
            excludeChannelIds = excludeChannelIds,
            limit = limit
        )
    }

    fun findCandidates(
        channels: List<Channel>,
        homeDisplayName: String,
        homeAbbr: String,
        awayDisplayName: String,
        awayAbbr: String,
        network: String,
        leagueOrSport: String = "",
        excludeChannelIds: Set<String> = emptySet(),
        limit: Int = 8
    ): List<Channel> {
        return findMatchReport(
            channels = channels,
            homeDisplayName = homeDisplayName,
            homeAbbr = homeAbbr,
            awayDisplayName = awayDisplayName,
            awayAbbr = awayAbbr,
            network = network,
            leagueOrSport = leagueOrSport,
            excludeChannelIds = excludeChannelIds,
            limit = limit
        ).candidates
    }

    fun findCandidatesForGame(
        game: Game,
        channels: List<Channel>,
        excludeChannelIds: Set<String> = emptySet(),
        limit: Int = 8
    ): List<Channel> {
        return findMatchReportForGame(
            game = game,
            channels = channels,
            excludeChannelIds = excludeChannelIds,
            limit = limit
        ).candidates
    }

    fun findCandidatesForNcaaGame(
        game: NcaaGame,
        channels: List<Channel>,
        excludeChannelIds: Set<String> = emptySet(),
        limit: Int = 8
    ): List<Channel> {
        return findMatchReportForNcaaGame(
            game = game,
            channels = channels,
            excludeChannelIds = excludeChannelIds,
            limit = limit
        ).candidates
    }

    fun findGameForTeam(
        team: ApTeamRank,
        isWomens: Boolean,
        allGames: List<Game>,
        ncaaGames: List<NcaaGame> = emptyList()
    ): Game? {
        return findGameForTeam(
            team = team,
            targetLeague = if (isWomens) "NCAAW" else "CFB",
            allGames = allGames,
            ncaaGames = ncaaGames
        )
    }

    fun findGameForTeam(
        team: ApTeamRank,
        targetLeague: String,
        allGames: List<Game>,
        ncaaGames: List<NcaaGame> = emptyList()
    ): Game? {
        return try {
            val targetUpper = targetLeague.trim().uppercase(Locale.ROOT)
            val isProLeague = targetUpper == "NFL" || targetUpper == "NBA"

            val ncaaConverted = if (targetUpper == "CFB") {
                ncaaGames.map { n ->
                    Game(
                        id = n.id,
                        name = n.name,
                        shortName = "${n.awayTeam.abbreviation} @ ${n.homeTeam.abbreviation}",
                        sport = "football",
                        league = "CFB",
                        homeTeam = n.homeTeam,
                        awayTeam = n.awayTeam,
                        homeScore = n.homeScore,
                        awayScore = n.awayScore,
                        statusDetail = n.statusDetail.ifBlank { n.kickoffDisplay },
                        state = n.state,
                        startTime = n.startTime,
                        network = n.network
                    )
                }
            } else {
                emptyList()
            }

            val pool = (allGames + ncaaConverted).distinctBy {
                it.id.ifBlank { "${it.league}-${it.homeTeam.displayName}-${it.awayTeam.displayName}-${it.startTime}" }
            }

            // Strict sport/league gate:
            // - NFL -> ONLY NFL (never CFB)
            // - NBA -> ONLY NBA (never NCAAM, NCAAW, or WNBA)
            // - NCAAW -> ONLY NCAAW women's basketball
            // - CFB -> ONLY CFB college football
            val filteredGames = pool.filter { g ->
                val leagueLower = g.league.lowercase(Locale.ROOT)
                val sportLower = g.sport.lowercase(Locale.ROOT)
                when (targetUpper) {
                    "NFL" -> leagueLower == "nfl"
                    "NBA" -> leagueLower == "nba"
                    "NCAAW" -> leagueLower == "ncaaw" || leagueLower == "womens-college-basketball" ||
                            (sportLower == "basketball" && (leagueLower.contains("women") || leagueLower.contains("wbb")))
                    else -> leagueLower == "cfb" || leagueLower == "college-football" || leagueLower == "ncaa football"
                }
            }

            val tId = team.teamId.trim().lowercase(Locale.ROOT)
            val tDisplay = cleanTeamText(team.displayName)
            val tName = cleanTeamText(team.name)
            val tFull = if (tDisplay.isNotBlank() && tName.isNotBlank() && !tDisplay.contains(tName)) {
                "$tDisplay $tName"
            } else {
                tDisplay
            }
            val tAbbr = team.abbreviation.trim().lowercase(Locale.ROOT)

            val candidateNames = mutableSetOf<String>()
            if (tDisplay.isNotBlank()) candidateNames.add(tDisplay)
            if (isProLeague) {
                if (tName.isNotBlank() && tName.length >= 4) candidateNames.add(tName)
                val proMap = if (targetUpper == "NFL") nflTeamAliases else nbaTeamAliases
                proMap[tDisplay]?.let { candidateNames.addAll(it) }
                proMap[tFull]?.let { candidateNames.addAll(it) }
            } else {
                schoolAliases[tDisplay]?.let { aliases ->
                    aliases.forEach { alias ->
                        // Only keep school-level aliases (avoid ambiguous mascots like "tigers" or "bulldogs")
                        if (alias !in setOf("bulldogs", "tigers", "wildcats", "bears", "eagles", "cardinals", "cougars", "aggies", "panthers", "owls", "huskies")) {
                            candidateNames.add(alias)
                        }
                    }
                }
            }
            val uniqueMascot = if (isProLeague) null else uniqueMascotAliases[tDisplay]

            fun scoreSide(sideId: String, sideDisplayRaw: String, sideAbbr: String): Int {
                val sId = sideId.trim().lowercase(Locale.ROOT)
                val sClean = cleanTeamText(sideDisplayRaw)
                val sAbbr = sideAbbr.trim().lowercase(Locale.ROOT)

                // 1. Exact ESPN Team ID match (highest confidence)
                if (tId.isNotBlank() && sId == tId) {
                    return 1000
                }

                // 2. Exact full team name (e.g. "kansas city chiefs" == "kansas city chiefs")
                if (tFull.isNotBlank() && sClean == tFull) {
                    return 800
                }
                if (tDisplay.isNotBlank() && sClean == tDisplay) {
                    return 800
                }

                // 3. Exact display/school/pro name or alias
                if (tDisplay.isNotBlank() && matchesSchoolPhrase(sClean, tDisplay)) {
                    return 600
                }
                for (alias in candidateNames) {
                    if (matchesSchoolPhrase(sClean, alias)) {
                        return 550
                    }
                }

                // 4. Unique mascot alias (e.g. "gamecocks", "tar heels", "crimson tide")
                if (!uniqueMascot.isNullOrBlank() && containsWord(sClean, uniqueMascot)) {
                    return 450
                }

                // 5. Exact abbreviation match (allow 2-letter ESPN codes like KC/SF/GB/GS/NO/SA inside strict pro league)
                val minAbbrLen = if (isProLeague) 2 else 3
                if (tAbbr.length >= minAbbrLen && sAbbr == tAbbr) {
                    return 300
                }

                return 0
            }

            val matchedGames = filteredGames.mapNotNull { g ->
                val homeScore = scoreSide(g.homeTeam.id, g.homeTeam.displayName, g.homeTeam.abbreviation)
                val awayScore = scoreSide(g.awayTeam.id, g.awayTeam.displayName, g.awayTeam.abbreviation)
                val bestScore = maxOf(homeScore, awayScore)
                if (bestScore > 0) g to bestScore else null
            }

            if (matchedGames.isEmpty()) return null

            // Sort by match score FIRST, and only then by live/upcoming/completed status and start time
            matchedGames
                .sortedWith(
                    compareByDescending<Pair<Game, Int>> { it.second }
                        .thenBy {
                            when (it.first.state) {
                                "in" -> 0
                                "pre" -> 1
                                else -> 2
                            }
                        }
                        .thenBy { it.first.startTime }
                )
                .map { it.first }
                .firstOrNull()
        } catch (_: Throwable) {
            null
        }
    }
}
