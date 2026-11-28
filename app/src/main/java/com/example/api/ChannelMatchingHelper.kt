package com.example.api

import com.example.model.ApTeamRank
import com.example.model.Channel
import com.example.model.Game
import com.example.model.NcaaGame
import java.util.Locale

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

    private val leadingCountryPrefixRegex = Regex(
        "^(?:[\\[(\\{]?\\s*(?:us|usa|uk|ca|can|en|eng|na|vip|ppv|uhd|fhd|hd|sd|raw|4k|hevc)\\s*[\\])\\}]?\\s*[:|\\-/•·>]+\\s*)+"
    )
    private val plusSuffixRegex = Regex("([a-z0-9])\\+(?![a-z0-9])")
    private val separatorsRegex = Regex("[\\[\\](){}|:/\\\\_\\-•·,;.!?*~—–]+")
    private val letterDigitRegex = Regex("([a-z])(\\d)")
    private val digitLetterRegex = Regex("(\\d)([a-z])")
    private val multiSpaceRegex = Regex("\\s+")
    private val highQualityRawRegex = Regex("(?i)(?<![a-z0-9])(4k|uhd|fhd|1080p|hd)(?![a-z0-9])")
    private val rankPrefixRegex = Regex("^#\\d+\\s+")
    private val wordRegexCache = mutableMapOf<String, Regex>()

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

        val outTokens = mutableListOf<String>()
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
        if (token in setOf("espnu", "espnews", "espnw", "secn", "accn", "accnx", "cbssn", "nbcsn", "mlbn", "nhln", "nbatv", "trutv", "msnbc", "cnbc")) {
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
        for (net in listOf("abc", "cbs", "nbc")) {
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
        for (len in listOf(4, 3)) {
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
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun wordRegexFor(token: String): Regex {
        return wordRegexCache.getOrPut(token) {
            Regex("(?<![a-z0-9])${Regex.escape(token)}(?![a-z0-9])")
        }
    }

    private fun containsWord(text: String, token: String): Boolean {
        if (token.isBlank() || text.isBlank()) return false
        return wordRegexFor(token).containsMatchIn(text)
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
     * and team/matchup queries against normalized playlist channel names and groups.
     */
    fun matchesSearchQuery(channel: Channel, queryRaw: String): Boolean {
        val qTrim = queryRaw.trim()
        if (qTrim.isBlank()) return true

        val rawName = channel.name.lowercase(Locale.ROOT)
        val rawGroup = channel.groupTitle.lowercase(Locale.ROOT)
        val normName = normalizeChannelName(channel.name)
        val normGroup = normalizeChannelName(channel.groupTitle)

        val qLower = qTrim.lowercase(Locale.ROOT)
        val qNorm = normalizeChannelName(qTrim)

        // If the query is a known broadcaster (e.g. "ABC", "ESPN", "SEC Network", "FS1"),
        // use normalized broadcaster matching (including affiliates and news/ESPN-sub exclusions).
        val isKnownBroadcaster = networkSynonyms.containsKey(qLower) || networkSynonyms.containsKey(qNorm)
        if (isKnownBroadcaster) {
            if (!qLower.contains("news") && isNewsOrNonSports(normName, normGroup)) {
                return false
            }
            if (broadcasterMatchScore(normName, normGroup, qTrim) > 0) {
                return true
            }
            return false
        }

        if (rawName.contains(qLower) || rawGroup.contains(qLower)) return true
        if (qNorm.isNotBlank() && (containsWord(normName, qNorm) || containsWord(normGroup, qNorm))) return true

        // Handle matchup queries like "Georgia @ Georgia Tech" or "Georgia vs Georgia Tech"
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
                    containsWord(normName, alias) || containsWord(normGroup, alias) ||
                            rawName.contains(alias) || rawGroup.contains(alias)
                    )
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

    private fun isNewsOrNonSports(normName: String, normGroup: String): Boolean {
        return nonSportsChannelPhrases.any { containsWord(normName, it) || containsWord(normGroup, it) }
    }

    private fun hasConflictingBroadcastNetwork(normName: String, targetNet: String): Boolean {
        val majorBroadcasts = listOf("abc", "cbs", "nbc", "fox", "espn", "tnt", "tbs", "fs 1", "fs 2")
        for (other in majorBroadcasts) {
            if (other == targetNet) continue
            if (targetNet.startsWith("espn") && other == "espn") continue
            if (targetNet == "cbs sports" && other == "cbs") continue
            if (targetNet == "nbc sports" && other == "nbc") continue
            if ((targetNet == "fs1" || targetNet == "fs 1" || targetNet == "fs2" || targetNet == "fs 2") && other == "fox") continue
            if (containsWord(normName, other)) return true
        }
        for ((netKey, callSigns) in affiliatesByNetwork) {
            if (netKey == targetNet) continue
            if (callSigns.any { containsWord(normName, it) }) return true
        }
        return false
    }

    /**
     * Scores how well a normalized channel matches the game's broadcaster:
     * - 540: exact network + matching local affiliate call sign in channel name (e.g. "ABC (WSB) ATLANTA")
     * - 500: exact network in channel name (e.g. "ABC 7", "ABC ATL", "US| ABC HD", "ESPN 2")
     * - 480: local affiliate call sign in channel name (e.g. "WSB TV", "WABC", "WXIA")
     * - 360: broadcaster matched in group title only (when channel name has no conflicting network)
     * - 0: no broadcaster match
     */
    private fun broadcasterMatchScore(normName: String, normGroup: String, broadcasterRaw: String): Int {
        val parts = broadcasterRaw.lowercase(Locale.ROOT)
            .split("/", ",", ";", "|")
            .map { it.trim() }
            .filter { it.isNotBlank() }

        if (parts.isEmpty()) return 0

        var bestScore = 0

        for (rawNet in parts) {
            val netNorm = normalizeChannelName(rawNet)
            val netKey = when {
                networkSynonyms.containsKey(rawNet) -> rawNet
                networkSynonyms.containsKey(netNorm) -> netNorm
                else -> rawNet
            }

            val affiliateSet = affiliatesByNetwork[netKey] ?: emptySet()
            val allKeywords = mutableSetOf<String>()
            allKeywords.add(rawNet)
            if (netNorm.isNotBlank()) allKeywords.add(netNorm)
            networkSynonyms[netKey]?.let { allKeywords.addAll(it) }

            val networkOnlyKeywords = allKeywords.filter { it !in affiliateSet }

            fun isExcludedForKeyword(kw: String, text: String): Boolean {
                // Guard specific sub-channels so "ESPN" does not falsely match "ESPN2", "ESPNU", "ESPNews", "ESPN+", "ESPNW"
                if (kw == "espn") {
                    val isSubEspn = containsWord(text, "espn2") || containsWord(text, "espn 2") ||
                            containsWord(text, "espnu") || containsWord(text, "espn u") ||
                            containsWord(text, "espnews") || containsWord(text, "espn news") ||
                            containsWord(text, "espn+") || containsWord(text, "espn plus") ||
                            containsWord(text, "espnw") || containsWord(text, "espn w") ||
                            containsWord(text, "espn3") || containsWord(text, "espn 3") ||
                            containsWord(text, "espn deportes")
                    if (isSubEspn) return true
                }

                // Guard "ACC" from matching "ACC Digital Network" (highlight FAST loop)
                if (kw == "acc" && text.contains("acc digital")) {
                    return true
                }

                // Guard broadcast CBS/NBC/FOX from matching CBS Sports / NBC Sports / FS1 / FS2 / Deportes
                if (kw == "cbs" && (containsWord(text, "cbs sports") || containsWord(text, "cbssn"))) {
                    return true
                }
                if (kw == "nbc" && (containsWord(text, "nbc sports") || containsWord(text, "nbcsn"))) {
                    return true
                }
                if (kw == "fox" && (
                            containsWord(text, "fs 1") || containsWord(text, "fs 2") ||
                                    containsWord(text, "fs1") || containsWord(text, "fs2") ||
                                    containsWord(text, "fox sports") || containsWord(text, "fox sport") ||
                                    containsWord(text, "fox deportes") || containsWord(text, "fox soccer")
                            )
                ) {
                    return true
                }

                return false
            }

            val nameNetworkHit = networkOnlyKeywords.any { kw ->
                containsWord(normName, kw) && !isExcludedForKeyword(kw, normName)
            }
            val nameAffiliateHit = affiliateSet.any { callSign ->
                containsWord(normName, callSign)
            }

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
            if (!hasConflictingBroadcastNetwork(normName, netKey)) {
                val groupHit = allKeywords.any { kw ->
                    containsWord(normGroup, kw) &&
                            !isExcludedForKeyword(kw, normName) &&
                            !isExcludedForKeyword(kw, normGroup)
                }
                if (groupHit) {
                    bestScore = maxOf(bestScore, 360)
                }
            }
        }

        return bestScore
    }

    private fun teamMatchesChannel(
        normName: String,
        normGroup: String,
        aliases: List<String>,
        abbr: String
    ): Int {
        // 2 = name/alias/mascot match, 1 = unambiguous 3+ letter abbreviation match, 0 = no match
        for (alias in aliases) {
            if (alias.length >= 3 && (matchesSchoolPhrase(normName, alias) || matchesSchoolPhrase(normGroup, alias))) {
                return 2
            }
        }
        if (abbr.length >= 3 && abbr !in blockedAbbrTokens && containsWord(normName, abbr)) {
            return 1
        }
        return 0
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
        val available = channels.filter { it.id !in excludeChannelIds }
        if (available.isEmpty()) {
            return ChannelMatchReport(
                broadcasterRaw = network.trim(),
                channelsChecked = 0,
                matches = emptyList()
            )
        }

        val hClean = cleanTeamText(homeDisplayName)
        val aClean = cleanTeamText(awayDisplayName)
        val hAbbr = homeAbbr.trim().lowercase(Locale.ROOT)
        val aAbbr = awayAbbr.trim().lowercase(Locale.ROOT)
        val net = network.trim()
        val league = leagueOrSport.trim().lowercase(Locale.ROOT)

        val hAliases = getSchoolAliasesForName(hClean)
        val aAliases = getSchoolAliasesForName(aClean)
        val isWbb = league.contains("ncaaw") || league.contains("women") || league.contains("wbb")

        val scored = available.mapNotNull { channel ->
            val normName = normalizeChannelName(channel.name)
            val normGroup = normalizeChannelName(channel.groupTitle)

            // Reject non-sports news/business/weather/entertainment feeds
            if (isNewsOrNonSports(normName, normGroup)) return@mapNotNull null

            // Reject explicitly wrong sports (e.g. volleyball, Red Bull extreme sports, golf) when game isn't that sport
            val wrongSport = otherSportKeywords.any { sp ->
                (containsWord(normName, sp) || containsWord(normGroup, sp)) && !league.contains(sp)
            }
            if (wrongSport) return@mapNotNull null

            val homeMatchLevel = teamMatchesChannel(normName, normGroup, hAliases, hAbbr)
            val awayMatchLevel = teamMatchesChannel(normName, normGroup, aAliases, aAbbr)
            val hasHome = homeMatchLevel > 0
            val hasAway = awayMatchLevel > 0
            val hasBothTeams = hasHome && hasAway
            val hasOneTeam = hasHome || hasAway

            val netScore = if (net.isNotBlank()) broadcasterMatchScore(normName, normGroup, net) else 0
            val hasNetwork = netScore > 0

            // STRICT RULE: Must match EITHER both teams, the game's broadcaster, OR one of the two teams.
            // NEVER fall back to random sports channels or Red Bull TV.
            if (!hasBothTeams && !hasNetwork && !hasOneTeam) {
                return@mapNotNull null
            }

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
            if (league.isNotBlank() && (containsWord(normName, league) || containsWord(normGroup, league))) {
                score += 20
            }
            if (isWbb) {
                val matchesWbb = containsWord(normName, "ncaaw") || containsWord(normName, "wbb") ||
                        containsWord(normName, "women") || containsWord(normName, "espn w") ||
                        containsWord(normName, "espnw") || containsWord(normGroup, "ncaaw") ||
                        containsWord(normGroup, "women")
                if (matchesWbb) {
                    score += 40
                }
            }

            // Small tie-breakers for HD/4K and sports-tagged channels (never override tier ordering)
            if (highQualityRawRegex.containsMatchIn(channel.name)) score += 5
            if (channel.isSports) score += 2

            ScoredChannelMatch(channel = channel, score = score, reason = reason)
        }
            .sortedByDescending { it.score }
            .take(limit)

        return ChannelMatchReport(
            broadcasterRaw = net,
            channelsChecked = available.size,
            matches = scored
        )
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
        return matchedGames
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
    }
}
