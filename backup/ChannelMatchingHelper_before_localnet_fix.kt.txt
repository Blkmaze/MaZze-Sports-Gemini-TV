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

data class ChannelMatchReport(
    val broadcasterRaw: String,
    val channelsChecked: Int,
    val matches: List<ScoredChannelMatch>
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
        val isNewsOrNonSports: Boolean,
        val isHighQuality: Boolean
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

    private val allAffiliateCallSigns: Set<String> =
        abcAffiliates + cbsAffiliates + foxAffiliates + nbcAffiliates

    private val affiliatesByNetwork: Map<String, Set<String>> = mapOf(
        "abc" to abcAffiliates,
        "cbs" to cbsAffiliates,
        "fox" to foxAffiliates,
        "nbc" to nbcAffiliates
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
        "cbs" to (listOf("cbs", "cbs affiliate", "local cbs", "cbs east", "cbs west") + cbsAffiliates),
        "cbs sports" to listOf("cbs sports", "cbssn", "cbs sports network"),
        "cbssn" to listOf("cbs sports", "cbssn", "cbs sports network"),
        "cbs sports network" to listOf("cbs sports", "cbssn", "cbs sports network"),
        "fox" to (listOf("fox", "fox affiliate", "local fox", "fox east", "fox west") + foxAffiliates),
        "fs1" to listOf("fs 1", "fs1", "fox sports 1", "fox sport 1"),
        "fs 1" to listOf("fs 1", "fs1", "fox sports 1", "fox sport 1"),
        "fs2" to listOf("fs 2", "fs2", "fox sports 2", "fox sport 2"),
        "fs 2" to listOf("fs 2", "fs2", "fox sports 2", "fox sport 2"),
        "nbc" to (listOf("nbc", "nbc affiliate", "local nbc", "nbc east", "nbc west") + nbcAffiliates),
        "nbc sports" to listOf("nbc sports", "nbcsn"),
        "nbcsn" to listOf("nbc sports", "nbcsn"),
        "peacock" to listOf("peacock"),
        "paramount" to listOf("paramount plus", "paramount+", "paramount"),
        "paramount+" to listOf("paramount plus", "paramount+", "paramount"),
        "paramount plus" to listOf("paramount plus", "paramount+", "paramount"),
        "tnt" to listOf("tnt"),
        "tbs" to listOf("tbs"),
        "trutv" to listOf("trutv", "tru tv"),
        "tru tv" to listOf("trutv", "tru tv"),
        "cw" to listOf("the cw", "cw"),
        "the cw" to listOf("the cw", "cw"),
        "usa" to listOf("usa network"),
        "usa network" to listOf("usa network"),
        "nfl network" to listOf("nfl network", "nfl net"),
        "nfl" to listOf("nfl network", "nfl net"),
        "nba tv" to listOf("nba tv", "nbatv"),
        "golf" to listOf("golf channel"),
        "golf channel" to listOf("golf channel"),
        "mlb network" to listOf("mlb network", "mlbn"),
        "nhl network" to listOf("nhl network", "nhln"),
        "prime video" to listOf("prime video", "amazon prime"),
        "apple tv" to listOf("apple tv", "apple tv plus"),
        "apple tv+" to listOf("apple tv", "apple tv plus"),
        "longhorn network" to listOf("longhorn network", "lhn")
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
        "fox news", "fox business", "fox weather",
        "abc family", "abc spark", "abc kids", "abc me",
        "cbs reality", "cbs drama", "cbs justice", "cbs action",
        "fox life", "fox crime", "fox movies", "fox soul"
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

    private val foxCompoundSuffixes = setOf(
        "hd", "fhd", "uhd", "sd", "tv", "news", "sports", "sport", "business",
        "weather", "deportes", "soccer", "east", "west", "local", "atl", "nyc",
        "ny", "la", "chi", "dc", "bos", "mia", "dal", "hou", "phi", "det", "sea",
        "sf", "phx", "tpa", "orl", "clt", "ral", "nas", "bhm", "jax", "sav"
    )

    private val affiliateCompoundSuffixes = setOf(
        "tv", "dt", "cd", "hd", "fhd", "uhd", "sd", "abc", "cbs", "nbc", "fox",
        "atl", "ny", "nyc", "la", "chi", "dc", "east", "west", "local"
    )

    private val compactNetworkTokens = setOf(
        "espnu", "espnews", "espnw", "secn", "accn", "accnx", "cbssn", "nbcsn",
        "mlbn", "nhln", "nbatv", "trutv", "msnbc", "cnbc"
    )

    private val majorBroadcastNetworks = listOf("abc", "cbs", "nbc", "fox", "espn", "tnt", "tbs", "fs 1", "fs 2")
    private val majorGluedNetworks = listOf("abc", "cbs", "nbc")

    // Precompiled regexes (zero Regex construction inside hot loops)
    private val leadingCountryPrefixRegex = Regex(
        "^(?:[\\[(\\{]?\\s*(?:us|usa|uk|ca|can|en|eng|na|vip|ppv|uhd|fhd|hd|sd|raw|4k|hevc)\\s*[\\])\\}]?\\s*[:|\\-/•·>]+\\s*)+"
    )
    private val plusSuffixRegex = Regex("([a-z0-9])\\+(?![a-z0-9])")
    private val separatorsRegex = Regex("[\\[\\](){}|:/\\\\_\\-•·,;.!?*~—–]+")
    private val letterDigitRegex = Regex("([a-z])(\\d)")
    private val digitLetterRegex = Regex("(\\d)([a-z])")
    private val multiSpaceRegex = Regex("\\s+")
    private val tokenSplitRegex = Regex("[^a-z0-9&]+")
    private val highQualityRawRegex = Regex("(?i)(?<![a-z0-9])(4k|uhd|fhd|1080p|hd)(?![a-z0-9])")
    private val rankPrefixRegex = Regex("^#\\d+\\s+")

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
        val isNews = nonSportsChannelPhrases.any { phrase ->
            containsWordFast(normName, nameTokens, phrase) || containsWordFast(normGroup, groupTokens, phrase)
        }
        val isHq = highQualityRawRegex.containsMatchIn(channel.name)
        val meta = CachedChannelMeta(
            rawName = channel.name,
            rawGroup = channel.groupTitle,
            normName = normName,
            normGroup = normGroup,
            nameTokens = nameTokens,
            groupTokens = groupTokens,
            combinedTokens = combinedTokens,
            isNewsOrNonSports = isNews,
            isHighQuality = isHq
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
        }

        // Glued major network + market/direction/callsign/tag (e.g. abcatl -> abc atl, abcnews -> abc news, cbsatl -> cbs atl)
        for (net in majorGluedNetworks) {
            if (token.startsWith(net) && token.length >= net.length + 2) {
                val rest = token.substring(net.length)
                // Handle e.g. abcwsbtv -> abc wsb tv
                return listOf(net) + splitGluedToken(rest)
            }
        }

        // Glued FOX + known suffix or FOX affiliate call sign (avoids splitting words like "foxes")
        if (token.startsWith("fox") && token.length >= 5) {
            val rest = token.substring(3)
            if (rest in foxCompoundSuffixes || rest in foxAffiliates) {
                return listOf("fox", rest)
            }
            if (rest.endsWith("tv") && rest.dropLast(2) in foxAffiliates) {
                return listOf("fox", rest.dropLast(2), "tv")
            }
        }

        // Glued local affiliate call sign + TV/DT/HD/market/network (e.g. wsbtv -> wsb tv, wabctv -> wabc tv, wxiatv -> wxia tv)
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

        val isKnownBroadcaster = networkSynonyms.containsKey(qLower) || networkSynonyms.containsKey(qNorm)
        if (isKnownBroadcaster) {
            if (!qLower.contains("news") && meta.isNewsOrNonSports) {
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
            val aliases = getSchoolAliasesForName(part)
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

    private fun isExcludedForKeyword(kw: String, text: String, tokens: Set<String>): Boolean {
        // Guard specific sub-channels so "ESPN" does not falsely match "ESPN2", "ESPNU", "ESPNews", "ESPN+", "ESPNW"
        if (kw == "espn") {
            val isSubEspn = "espn2" in tokens || containsWordFast(text, tokens, "espn 2") ||
                    "espnu" in tokens || containsWordFast(text, tokens, "espn u") ||
                    "espnews" in tokens || containsWordFast(text, tokens, "espn news") ||
                    containsWordFast(text, tokens, "espn+") || containsWordFast(text, tokens, "espn plus") ||
                    "espnw" in tokens || containsWordFast(text, tokens, "espn w") ||
                    "espn3" in tokens || containsWordFast(text, tokens, "espn 3") ||
                    containsWordFast(text, tokens, "espn deportes")
            if (isSubEspn) return true
        }

        // Guard "ACC" from matching "ACC Digital Network" (highlight FAST loop)
        if (kw == "acc" && text.contains("acc digital")) {
            return true
        }

        // Guard broadcast CBS/NBC/FOX from matching CBS Sports / NBC Sports / FS1 / FS2 / Deportes
        if (kw == "cbs" && ("cbssn" in tokens || containsWordFast(text, tokens, "cbs sports"))) {
            return true
        }
        if (kw == "nbc" && ("nbcsn" in tokens || containsWordFast(text, tokens, "nbc sports"))) {
            return true
        }
        if (kw == "fox" && (
                    "fs1" in tokens || "fs2" in tokens ||
                            containsWordFast(text, tokens, "fs 1") || containsWordFast(text, tokens, "fs 2") ||
                            containsWordFast(text, tokens, "fox sports") || containsWordFast(text, tokens, "fox sport") ||
                            containsWordFast(text, tokens, "fox deportes") || containsWordFast(text, tokens, "fox soccer")
                    )
        ) {
            return true
        }

        return false
    }

    /**
     * Scores how well a pre-normalized channel matches the game's broadcaster:
     * - 540: exact network + matching local affiliate call sign in channel name (e.g. "ABC (WSB) ATLANTA")
     * - 500: exact network in channel name (e.g. "ABC 7", "ABC ATL", "US| ABC HD", "ESPN 2")
     * - 480: local affiliate call sign in channel name (e.g. "WSB TV", "WABC", "WXIA")
     * - 360: broadcaster matched in group title only (when channel name has no conflicting network)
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
            val netKey = when {
                networkSynonyms.containsKey(rawNet) -> rawNet
                networkSynonyms.containsKey(netNorm) -> netNorm
                else -> rawNet
            }

            val affiliateSet = affiliatesByNetwork[netKey] ?: emptySet()
            val allKeywords = LinkedHashSet<String>()
            allKeywords.add(rawNet)
            if (netNorm.isNotBlank()) allKeywords.add(netNorm)
            networkSynonyms[netKey]?.let { allKeywords.addAll(it) }

            val nameNetworkHit = allKeywords.any { kw ->
                kw !in affiliateSet &&
                        containsWordFast(normName, nameTokens, kw) &&
                        !isExcludedForKeyword(kw, normName, nameTokens)
            }
            val nameAffiliateHit = affiliateSet.isNotEmpty() && nameTokens.any { it in affiliateSet }

            if (nameNetworkHit && nameAffiliateHit) {
                bestScore = maxOf(bestScore, 540)
                continue
            }
            if (nameNetworkHit) {
                bestScore = maxOf(bestScore, 500)
                continue
            }
            if (nameAffiliateHit) {
                bestScore = maxOf(bestScore, 480)
                continue
            }

            // Fallback: check group title ONLY if channel name does not explicitly belong to another broadcast network
            if (!hasConflictingBroadcastNetwork(meta, netKey)) {
                val groupHit = allKeywords.any { kw ->
                    containsWordFast(normGroup, groupTokens, kw) &&
                            !isExcludedForKeyword(kw, normName, nameTokens) &&
                            !isExcludedForKeyword(kw, normGroup, groupTokens)
                }
                if (groupHit) {
                    bestScore = maxOf(bestScore, 360)
                }
            }
        }

        return bestScore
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
        broadcasterRaw: String
    ): Set<String> {
        val triggers = HashSet<String>(64)

        fun addFirstWordOfPhrase(phrase: String) {
            val trimmed = phrase.trim()
            if (trimmed.isEmpty()) return
            val norm = if (trimmed.any { it == '-' || it == '+' || it == '.' }) normalizeChannelName(trimmed) else trimmed
            val first = norm.split(tokenSplitRegex).firstOrNull { it.length >= 2 }
            if (first != null) triggers.add(first)
        }

        for (alias in hAliases) {
            if (alias.length >= 3) addFirstWordOfPhrase(alias)
        }
        for (alias in aAliases) {
            if (alias.length >= 3) addFirstWordOfPhrase(alias)
        }
        if (hAbbr.length >= 3 && hAbbr !in blockedAbbrTokens) triggers.add(hAbbr)
        if (aAbbr.length >= 3 && aAbbr !in blockedAbbrTokens) triggers.add(aAbbr)

        if (broadcasterRaw.isNotBlank()) {
            val parts = broadcasterRaw.lowercase(Locale.ROOT)
                .split("/", ",", ";", "|")
                .map { it.trim() }
                .filter { it.isNotBlank() }

            for (rawNet in parts) {
                val netNorm = normalizeChannelName(rawNet)
                val netKey = when {
                    networkSynonyms.containsKey(rawNet) -> rawNet
                    networkSynonyms.containsKey(netNorm) -> netNorm
                    else -> rawNet
                }
                addFirstWordOfPhrase(rawNet)
                if (netNorm.isNotBlank()) addFirstWordOfPhrase(netNorm)
                networkSynonyms[netKey]?.forEach { kw -> addFirstWordOfPhrase(kw) }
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

            val hAliases = getSchoolAliasesForName(hClean)
            val aAliases = getSchoolAliasesForName(aClean)
            val isWbb = league.contains("ncaaw") || league.contains("women") || league.contains("wbb")

            // Step 1: Cheap pre-filter via inverted token index (only score channels containing a team/network/affiliate token)
            val triggerTokens = collectPrefilterTriggerTokens(hAliases, aAliases, hAbbr, aAbbr, net)
            val candidateIndices = LinkedHashSet<Int>()
            for (tok in triggerTokens) {
                val arr = index.tokenToIndices[tok] ?: continue
                for (idx in arr) {
                    candidateIndices.add(idx)
                }
            }

            if (candidateIndices.isEmpty()) {
                return ChannelMatchReport(
                    broadcasterRaw = net,
                    channelsChecked = availableCount,
                    matches = emptyList()
                )
            }

            val scored = ArrayList<ScoredChannelMatch>(minOf(candidateIndices.size, 64))

            for (idx in candidateIndices) {
                val entry = index.entries[idx]
                val channel = entry.channel
                if (excludeChannelIds.isNotEmpty() && channel.id in excludeChannelIds) continue

                val meta = entry.meta

                // Reject non-sports news/business/weather/entertainment feeds (precomputed)
                if (meta.isNewsOrNonSports) continue

                // Reject explicitly wrong sports (e.g. volleyball, Red Bull extreme sports, golf) when game isn't that sport
                val wrongSport = otherSportKeywords.any { sp ->
                    !league.contains(sp) && (
                            containsWordFast(meta.normName, meta.nameTokens, sp) ||
                                    containsWordFast(meta.normGroup, meta.groupTokens, sp)
                            )
                }
                if (wrongSport) continue

                val homeMatchLevel = teamMatchesChannel(meta, hAliases, hAbbr)
                val awayMatchLevel = teamMatchesChannel(meta, aAliases, aAbbr)
                val hasHome = homeMatchLevel > 0
                val hasAway = awayMatchLevel > 0
                val hasBothTeams = hasHome && hasAway
                val hasOneTeam = hasHome || hasAway

                val netScore = if (net.isNotBlank()) broadcasterMatchScore(meta, net) else 0
                val hasNetwork = netScore > 0

                // STRICT RULE: Must match EITHER both teams, the game's broadcaster, OR one of the two teams.
                // NEVER fall back to random sports channels or Red Bull TV.
                if (!hasBothTeams && !hasNetwork && !hasOneTeam) continue

                var score: Int
                val reason: String

                when {
                    // Tier 1: Event-style channel listing BOTH teams (always ranks above network-only)
                    hasBothTeams -> {
                        score = 1000
                        if (hasNetwork) score += 150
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
                    // Tier 3: One-team channel
                    else -> {
                        score = if (maxOf(homeMatchLevel, awayMatchLevel) >= 2) 220 else 120
                        reason = "Single team"
                    }
                }

                // League / Women's basketball bonus (only when already qualified)
                if (league.isNotBlank() && (
                            containsWordFast(meta.normName, meta.nameTokens, league) ||
                                    containsWordFast(meta.normGroup, meta.groupTokens, league)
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

                // Small tie-breakers for HD/4K and sports-tagged channels (never override tier ordering)
                if (meta.isHighQuality) score += 5
                if (channel.isSports) score += 2

                scored.add(ScoredChannelMatch(channel = channel, score = score, reason = reason))
            }

            scored.sortByDescending { it.score }

            ChannelMatchReport(
                broadcasterRaw = net,
                channelsChecked = availableCount,
                matches = if (scored.size > limit) scored.subList(0, limit).toList() else scored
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
        return try {
            val ncaaConverted = if (isWomens) {
                emptyList()
            } else {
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
            }

            val pool = (allGames + ncaaConverted).distinctBy {
                it.id.ifBlank { "${it.league}-${it.homeTeam.displayName}-${it.awayTeam.displayName}-${it.startTime}" }
            }

            // Strict sport/league gate:
            // - Women's Top 20 -> ONLY NCAAW women's basketball
            // - Men's/Football Top 20 -> ONLY CFB college football
            val filteredGames = pool.filter { g ->
                val leagueLower = g.league.lowercase(Locale.ROOT)
                val sportLower = g.sport.lowercase(Locale.ROOT)
                if (isWomens) {
                    leagueLower == "ncaaw" || leagueLower == "womens-college-basketball" ||
                            (sportLower == "basketball" && (leagueLower.contains("women") || leagueLower.contains("wbb")))
                } else {
                    leagueLower == "cfb" || leagueLower == "college-football" || leagueLower == "ncaa football"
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

            val schoolNames = mutableSetOf<String>()
            if (tDisplay.isNotBlank()) schoolNames.add(tDisplay)
            schoolAliases[tDisplay]?.let { aliases ->
                aliases.forEach { alias ->
                    // Only keep school-level aliases (avoid ambiguous mascots like "tigers" or "bulldogs")
                    if (alias !in setOf("bulldogs", "tigers", "wildcats", "bears", "eagles", "cardinals", "cougars", "aggies", "panthers", "owls", "huskies")) {
                        schoolNames.add(alias)
                    }
                }
            }
            val uniqueMascot = uniqueMascotAliases[tDisplay]

            fun scoreSide(sideId: String, sideDisplayRaw: String, sideAbbr: String): Int {
                val sId = sideId.trim().lowercase(Locale.ROOT)
                val sClean = cleanTeamText(sideDisplayRaw)
                val sAbbr = sideAbbr.trim().lowercase(Locale.ROOT)

                // 1. Exact ESPN Team ID match (highest confidence)
                if (tId.isNotBlank() && sId == tId) {
                    return 1000
                }

                // 2. Exact full team name (e.g. "south carolina gamecocks" == "south carolina gamecocks")
                if (tFull.isNotBlank() && sClean == tFull) {
                    return 800
                }

                // 3. Exact display/school name or alias (disambiguated: "georgia" will NOT match "georgia tech")
                if (tDisplay.isNotBlank() && matchesSchoolPhrase(sClean, tDisplay)) {
                    return 600
                }
                for (alias in schoolNames) {
                    if (matchesSchoolPhrase(sClean, alias)) {
                        return 550
                    }
                }

                // 4. Unique mascot alias (e.g. "gamecocks", "tar heels", "crimson tide")
                if (!uniqueMascot.isNullOrBlank() && containsWord(sClean, uniqueMascot)) {
                    return 450
                }

                // 5. Exact 3+ letter team abbreviation match
                if (tAbbr.length >= 3 && sAbbr == tAbbr) {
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
