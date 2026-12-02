package com.example.ui.screens

import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.api.ChannelMatchReport
import com.example.api.ChannelMatchingHelper
import com.example.model.ApTeamRank
import com.example.model.Channel
import com.example.model.Game
import com.example.model.NcaaFootballData
import com.example.model.NcaaGame
import com.example.player.TvStreamPlayer
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class GameActionMenuData(
    val cacheKey: String,
    val title: String,
    val network: String,
    val game: Game? = null,
    val ncaaGame: NcaaGame? = null
)

data class TeamNoGameDialogData(
    val team: ApTeamRank,
    val targetLeague: String,
    val matchedGame: Game?
)

@Composable
fun HomeScreen(
    games: List<Game>,
    hotThisWeekGames: List<Game> = emptyList(),
    weekGames: List<Game> = emptyList(),
    channels: List<Channel>,
    ncaaFootballData: NcaaFootballData,
    ncaaWomensRankings: List<ApTeamRank> = emptyList(),
    nflStandings: List<ApTeamRank> = emptyList(),
    nbaStandings: List<ApTeamRank> = emptyList(),
    currentPlayingChannel: Channel?,
    isOffline: Boolean,
    lastUpdatedTime: String,
    spoilerFree: Boolean,
    revealedGameIds: Set<String>,
    isHeroPlayerActive: Boolean = true,
    onSelectGame: (Game) -> Unit = {},
    onSelectNcaaGame: (NcaaGame) -> Unit = {},
    onSelectNcaaTeam: (String) -> Unit = {},
    onToggleSpoiler: (String) -> Unit = {},
    onExpandFullScreen: () -> Unit = {},
    onNextChannel: () -> Unit = {},
    onPreviousChannel: () -> Unit = {},
    onNavigateToSettings: () -> Unit = {},
    onAddToMultiview: (String, List<Channel>) -> Int = { _, _ -> -1 },
    onWatchFullScreenChannel: (Channel) -> Unit = {},
    onFindChannel: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var selectedGameActionMenu by remember { mutableStateOf<GameActionMenuData?>(null) }
    var teamNoGameDialog by remember { mutableStateOf<TeamNoGameDialogData?>(null) }

    // Precompute normalized playlist index once on Dispatchers.Default whenever playlist changes
    LaunchedEffect(channels) {
        if (channels.isNotEmpty()) {
            ChannelMatchingHelper.warmPlaylistCache(channels)
        }
    }

    // Per-playlist cache of computed game match reports so reopening a game reuses its result immediately
    val matchReportCache = remember(channels) { mutableMapOf<String, ChannelMatchReport>() }

    fun openGameMenuForGame(game: Game) {
        val key = "game:${game.id.ifBlank { "${game.league}-${game.awayTeam.displayName}-${game.homeTeam.displayName}-${game.network}" }}"
        selectedGameActionMenu = GameActionMenuData(
            cacheKey = key,
            title = "${game.awayTeam.displayName} @ ${game.homeTeam.displayName}",
            network = game.network,
            game = game
        )
    }

    fun openGameMenuForNcaaGame(ncaaGame: NcaaGame) {
        val key = "ncaa:${ncaaGame.id.ifBlank { "${ncaaGame.awayTeam.displayName}-${ncaaGame.homeTeam.displayName}-${ncaaGame.network}" }}"
        selectedGameActionMenu = GameActionMenuData(
            cacheKey = key,
            title = "${ncaaGame.awayTeam.displayName} @ ${ncaaGame.homeTeam.displayName}",
            network = ncaaGame.network,
            ncaaGame = ncaaGame
        )
    }

    fun handleTeamCardClick(team: ApTeamRank, targetLeague: String) {
        coroutineScope.launch {
            val matchedGame = withContext(Dispatchers.Default) {
                try {
                    val pool = (games + hotThisWeekGames + weekGames).distinctBy {
                        it.id.ifBlank { "${it.league}-${it.homeTeam.displayName}-${it.awayTeam.displayName}-${it.startTime}" }
                    }
                    ChannelMatchingHelper.findGameForTeam(
                        team = team,
                        targetLeague = targetLeague,
                        allGames = pool,
                        ncaaGames = ncaaFootballData.games
                    )
                } catch (_: Throwable) {
                    null
                }
            }

            if (matchedGame != null) {
                openGameMenuForGame(matchedGame)
            } else {
                teamNoGameDialog = TeamNoGameDialogData(
                    team = team,
                    targetLeague = targetLeague,
                    matchedGame = null
                )
            }
        }
    }
    val appVersionLabel = remember {
        try {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            packageInfo.versionName ?: ""
        } catch (_: Throwable) {
            ""
        }
    }

    // First-frame gate: delay ~1500 ms after first frame before hero starts playing so launch does not stall
    var isFirstFramePassed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(1500)
        isFirstFramePassed = true
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(TvDarkBackground)
            .padding(horizontal = 24.dp),
        contentPadding = PaddingValues(bottom = 68.dp) // 32.dp + 36.dp for SCORES ticker bar
    ) {
        // 1. Top Header Bar
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (appVersionLabel.isNotBlank()) "MaZzE Sports TV  ($appVersionLabel)" else "MaZzE Sports TV",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    if (isOffline) {
                        Text(
                            text = "Offline Mode",
                            color = TvLiveRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        Text(
                            text = "Updated: $lastUpdatedTime",
                            color = TvTextMuted,
                            fontSize = 12.sp
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TvClock()
                    Spacer(modifier = Modifier.width(16.dp))
                    TvFocusButton(
                        text = "Settings",
                        icon = Icons.Default.Settings,
                        onClick = onNavigateToSettings
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        // 2. Hero Live Preview Section
        item {
            val heroInteractionSource = remember { MutableInteractionSource() }
            val isHeroFocused by heroInteractionSource.collectIsFocusedAsState()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(205.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(TvDarkSurface)
                        .border(
                            width = if (isHeroFocused) 3.dp else 0.dp,
                            color = if (isHeroFocused) TvOrangeFocus else Color.Transparent,
                            shape = RoundedCornerShape(14.dp)
                        )
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .focusable(interactionSource = heroInteractionSource)
                            .clickable(
                                interactionSource = heroInteractionSource,
                                indication = null
                            ) {
                                onExpandFullScreen()
                            }
                    ) {
                        if (channels.isEmpty()) {
                            // While channels are loading, display loading message
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(TvDarkSurface),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(
                                        color = TvOrangeFocus,
                                        modifier = Modifier.size(36.dp),
                                        strokeWidth = 3.dp
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text(
                                        text = "Loading live sports channels...",
                                        color = TvTextSecondary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        } else if (isFirstFramePassed && isHeroPlayerActive && currentPlayingChannel != null && !currentPlayingChannel.streamUrl.isNullOrBlank()) {
                            TvStreamPlayer(
                                channel = currentPlayingChannel,
                                isSoundActive = true,
                                isFullScreen = false,
                                onNextChannel = onNextChannel,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            // Safe Poster / Placeholder (waiting for 1500ms delay or if no stream)
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(TvDarkSurface),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        imageVector = Icons.Default.LiveTv,
                                        contentDescription = null,
                                        tint = TvOrangeFocus,
                                        modifier = Modifier.size(48.dp)
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = currentPlayingChannel?.name ?: "Select a Game or Channel to Preview",
                                        color = TvTextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                } // end hero Box

                // Controls & Info bar: compact layout fitting cleanly inside 205dp without any clipping
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.35f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Column {
                        Text(
                            text = currentPlayingChannel?.name ?: if (channels.isEmpty()) "Loading channels..." else "No Channel Loaded",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = currentPlayingChannel?.groupTitle ?: "Sports Hub",
                            color = TvOrangeFocus,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    if (currentPlayingChannel != null) {
                        TvFocusButton(
                            modifier = Modifier.fillMaxWidth(),
                            text = "Watch Full Screen",
                            icon = Icons.Default.Fullscreen,
                            isPrimary = true,
                            onClick = { onWatchFullScreenChannel(currentPlayingChannel) }
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TvFocusButton(
                                modifier = Modifier.weight(1f),
                                text = "Back",
                                icon = Icons.Default.SkipPrevious,
                                onClick = onPreviousChannel
                            )
                            TvFocusButton(
                                modifier = Modifier.weight(1f),
                                text = "Next Channel",
                                icon = Icons.Default.SkipNext,
                                onClick = onNextChannel
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        // 3. HOT THIS WEEK Trending Row (Top 10 Live & Marquee Matchups)
        if (hotThisWeekGames.isNotEmpty()) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Whatshot,
                        contentDescription = null,
                        tint = TvOrangeFocus,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "HOT THIS WEEK",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Live & Upcoming Marquee Matchups",
                        color = TvTextMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(
                        items = hotThisWeekGames,
                        key = { it.id.ifBlank { "${it.league}-${it.homeTeam.displayName}-${it.awayTeam.displayName}-${it.startTime}" } }
                    ) { game ->
                        HotGameCard(
                            game = game,
                            onClick = { openGameMenuForGame(game) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }

        // 4. AP Top 20 Football Rankings Row
        if (ncaaFootballData.apTop20.isNotEmpty()) {
            item {
                Text(
                    text = "AP Top 20 Rankings (SEC & Top Tier)",
                    color = TvTextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(
                        items = ncaaFootballData.apTop20,
                        key = { "cfb-${it.rank}-${it.teamId.ifBlank { it.displayName }}" }
                    ) { rankItem ->
                        ApTop20Card(
                            rankItem = rankItem,
                            onClick = { handleTeamCardClick(rankItem, targetLeague = "CFB") }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }

        // 4b. AP Top 20 Women's Basketball Row
        if (ncaaWomensRankings.isNotEmpty()) {
            item {
                Text(
                    text = "AP Top 20 Women's Basketball",
                    color = TvTextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(
                        items = ncaaWomensRankings,
                        key = { "ncaaw-${it.rank}-${it.teamId.ifBlank { it.displayName }}" }
                    ) { rankItem ->
                        ApTop20Card(
                            rankItem = rankItem,
                            onClick = { handleTeamCardClick(rankItem, targetLeague = "NCAAW") }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }

        // 4c. NFL Standings Row
        if (nflStandings.isNotEmpty()) {
            item {
                Text(
                    text = "NFL Standings",
                    color = TvTextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(
                        items = nflStandings,
                        key = { "nfl-${it.rank}-${it.teamId.ifBlank { it.displayName }}" }
                    ) { rankItem ->
                        ProTeamStandingsCard(
                            rankItem = rankItem,
                            onClick = { handleTeamCardClick(rankItem, targetLeague = "NFL") }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }

        // 4d. NBA Standings Row
        if (nbaStandings.isNotEmpty()) {
            item {
                Text(
                    text = "NBA Standings",
                    color = TvTextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(
                        items = nbaStandings,
                        key = { "nba-${it.rank}-${it.teamId.ifBlank { it.displayName }}" }
                    ) { rankItem ->
                        ProTeamStandingsCard(
                            rankItem = rankItem,
                            onClick = { handleTeamCardClick(rankItem, targetLeague = "NBA") }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }

        // 4. Live & Upcoming Scoreboard Row
        item {
            Text(
                text = "Live & Scheduled Sports",
                color = TvTextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))
            if (games.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(80.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(TvDarkSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Loading scoreboard...",
                        color = TvTextSecondary,
                        fontSize = 13.sp
                    )
                }
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(
                        items = games,
                        key = { it.id.ifBlank { "${it.league}-${it.homeTeam.displayName}-${it.awayTeam.displayName}" } }
                    ) { game ->
                        GameScoreCard(
                            game = game,
                            spoilerFree = spoilerFree,
                            isSpoilerRevealed = revealedGameIds.contains(game.id),
                            onClick = { openGameMenuForGame(game) },
                            onToggleSpoiler = { onToggleSpoiler(game.id) }
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        // 5. NCAA Top Matchups List
        if (ncaaFootballData.games.isNotEmpty()) {
            item {
                Text(
                    text = "Featured NCAA Games",
                    color = TvTextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
            }
            items(
                items = ncaaFootballData.games.take(15),
                key = { "ncaa-game-${it.id}" }
            ) { ncaaGame ->
                NcaaGameRow(
                    game = ncaaGame,
                    onClick = { openGameMenuForNcaaGame(ncaaGame) },
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }
        }
    }

    // Game Action Dialog (Fullscreen, Add to Multiview, Search channels)
    selectedGameActionMenu?.let { menuData ->
        val cachedInitialReport = remember(menuData.cacheKey, channels) {
            matchReportCache[menuData.cacheKey]
        }
        val matchState by produceState(
            initialValue = Pair(cachedInitialReport == null, cachedInitialReport),
            key1 = menuData.cacheKey,
            key2 = channels
        ) {
            val cached = matchReportCache[menuData.cacheKey]
            if (cached != null) {
                value = Pair(false, cached)
                return@produceState
            }
            value = Pair(true, null)
            val computed = try {
                when {
                    menuData.game != null ->
                        ChannelMatchingHelper.findMatchReportForGameAsync(menuData.game, channels)
                    menuData.ncaaGame != null ->
                        ChannelMatchingHelper.findMatchReportForNcaaGameAsync(menuData.ncaaGame, channels)
                    else ->
                        ChannelMatchReport(menuData.network, channels.size, emptyList())
                }
            } catch (_: Throwable) {
                ChannelMatchReport(menuData.network, channels.size, emptyList())
            }
            matchReportCache[menuData.cacheKey] = computed
            value = Pair(false, computed)
        }

        val isMatching = matchState.first
        val report = matchState.second
        val candidates = report?.candidates ?: emptyList()
        val topCandidate = candidates.firstOrNull()
        val matchReportLine = if (isMatching) {
            "Match Report · Matching channels..."
        } else {
            report?.toDetailText() ?: ""
        }

        Dialog(onDismissRequest = { selectedGameActionMenu = null }) {
            Box(
                modifier = Modifier
                    .width(540.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(TvDarkSurface)
                    .padding(24.dp)
            ) {
                Column {
                    Text(
                        text = menuData.title,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (menuData.network.isNotBlank()) {
                        Text(
                            text = "Broadcast: ${menuData.network}",
                            color = TvLimeAccent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))

                    if (isMatching) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(TvDarkCard.copy(alpha = 0.65f))
                                .border(1.dp, TvOrangeFocus.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(
                                color = TvOrangeFocus,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Matching...",
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                    } else if (topCandidate != null) {
                        TvFocusButton(
                            text = "Watch Live (${topCandidate.name})",
                            icon = Icons.Default.PlayArrow,
                            isPrimary = true,
                            onClick = {
                                selectedGameActionMenu = null
                                onWatchFullScreenChannel(topCandidate)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        val netLabel = menuData.network.ifBlank { "this game" }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(TvDarkCard.copy(alpha = 0.45f))
                                .border(1.dp, Color(0xFF334155), RoundedCornerShape(8.dp))
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.TvOff,
                                contentDescription = null,
                                tint = TvTextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "No channel found for $netLabel",
                                color = TvTextMuted,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    if (!isMatching && topCandidate != null) {
                        TvFocusButton(
                            text = "Add to Multiview",
                            icon = Icons.Default.GridView,
                            onClick = {
                                selectedGameActionMenu = null
                                val slot = onAddToMultiview(menuData.title, candidates)
                                val msg = if (slot >= 0) "Added to Multiview Tile ${slot + 1}" else "Multiview updated"
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(TvDarkCard.copy(alpha = 0.45f))
                                .border(1.dp, Color(0xFF334155), RoundedCornerShape(8.dp))
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.GridView,
                                contentDescription = null,
                                tint = TvTextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isMatching) "Add to Multiview (Matching...)" else "Add to Multiview (No channel)",
                                color = TvTextMuted,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    if (menuData.network.isNotBlank()) {
                        TvFocusButton(
                            text = "Search ${menuData.network} Channels",
                            icon = Icons.Default.Search,
                            isPrimary = !isMatching && topCandidate == null,
                            onClick = {
                                selectedGameActionMenu = null
                                onFindChannel(menuData.network)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                    } else {
                        TvFocusButton(
                            text = "Search Channels for Matchup",
                            icon = Icons.Default.Search,
                            isPrimary = !isMatching && topCandidate == null,
                            onClick = {
                                selectedGameActionMenu = null
                                onFindChannel(menuData.title)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    if (matchReportLine.isNotBlank()) {
                        val reportScrollState = rememberScrollState()
                        val reportInteractionSource = remember { MutableInteractionSource() }
                        val isReportFocused by reportInteractionSource.collectIsFocusedAsState()

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 155.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(TvDarkBackground.copy(alpha = 0.78f))
                                .border(
                                    width = if (isReportFocused) 2.dp else 1.dp,
                                    color = if (isReportFocused) TvOrangeFocus else Color(0xFF283344),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .onPreviewKeyEvent { keyEvent ->
                                    if (keyEvent.type == KeyEventType.KeyDown) {
                                        when (keyEvent.key) {
                                            Key.DirectionDown -> {
                                                if (reportScrollState.value < reportScrollState.maxValue) {
                                                    coroutineScope.launch {
                                                        reportScrollState.animateScrollBy(90f)
                                                    }
                                                    true
                                                } else {
                                                    false
                                                }
                                            }
                                            Key.DirectionUp -> {
                                                if (reportScrollState.value > 0) {
                                                    coroutineScope.launch {
                                                        reportScrollState.animateScrollBy(-90f)
                                                    }
                                                    true
                                                } else {
                                                    false
                                                }
                                            }
                                            else -> false
                                        }
                                    } else {
                                        false
                                    }
                                }
                                .focusable(interactionSource = reportInteractionSource)
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(reportScrollState)
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = matchReportLine,
                                        color = if (isReportFocused) TvTextPrimary else TvTextSecondary,
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    TvFocusButton(
                        text = "Close",
                        onClick = { selectedGameActionMenu = null },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    // Team No Game / No Channel Dialog (Never a dead end)
    teamNoGameDialog?.let { noGameData ->
        Dialog(onDismissRequest = { teamNoGameDialog = null }) {
            Box(
                modifier = Modifier
                    .width(480.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(TvDarkSurface)
                    .padding(24.dp)
            ) {
                Column {
                    val headerTitle = if (noGameData.matchedGame != null) {
                        "No Broadcast Channel Found for ${noGameData.team.displayName}"
                    } else {
                        "No live game found for ${noGameData.team.displayName} right now"
                    }

                    Text(
                        text = headerTitle,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    if (noGameData.matchedGame != null) {
                        val g = noGameData.matchedGame
                        Text(
                            text = "Game: ${g.awayTeam.displayName} @ ${g.homeTeam.displayName}",
                            color = TvLimeAccent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Broadcast: ${g.network.ifBlank { "TBD / Local" }} • Status: ${g.statusDetail.ifBlank { "Scheduled" }}",
                            color = TvTextSecondary,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "This game's network is not in your playlist. You can browse college sports feeds or view all sports channels below.",
                            color = TvTextMuted,
                            fontSize = 11.sp
                        )
                    } else {
                        Text(
                            text = "There is no live or scheduled broadcast listed on the current ESPN scoreboard for ${noGameData.team.displayName}.",
                            color = TvTextSecondary,
                            fontSize = 13.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    val (browseLabel, browseCategory, browseIcon) = when (noGameData.targetLeague) {
                        "NCAAW" -> Triple("Browse NCAAW channels", "NCAAW", Icons.Default.SportsBasketball)
                        "NFL" -> Triple("Browse NFL channels", "NFL", Icons.Default.SportsFootball)
                        "NBA" -> Triple("Browse NBA channels", "NBA", Icons.Default.SportsBasketball)
                        else -> Triple("Browse College Sports channels", "NCAA", Icons.Default.SportsFootball)
                    }

                    TvFocusButton(
                        text = browseLabel,
                        icon = browseIcon,
                        isPrimary = true,
                        onClick = {
                            teamNoGameDialog = null
                            onFindChannel(browseCategory)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    TvFocusButton(
                        text = "Show all sports channels",
                        icon = Icons.Default.List,
                        onClick = {
                            teamNoGameDialog = null
                            onFindChannel("")
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    TvFocusButton(
                        text = "Close",
                        onClick = { teamNoGameDialog = null },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
