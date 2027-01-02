@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.kimono.screens

import androidx.compose.foundation.layout.imePadding
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.unit.sp
import app.kimono.data.FriendListening
import app.kimono.data.FriendParty
import app.kimono.data.Music
import app.kimono.data.MusicHome
import app.kimono.data.MusicMe
import app.kimono.data.QueueSource
import app.kimono.data.SearchResults
import app.kimono.data.SearchFind
import app.kimono.data.Track
import app.kimono.music.MusicPlayer
import app.kimono.music.megabytes
import app.kimono.ui.IconButton
import app.kimono.ui.KimonoTopBar
import app.kimono.ui.Portrait
import app.kimono.ui.Surface
import app.kimono.ui.clickable
import app.kimono.ui.kimonoIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Music's header: its name, the room you're in beside it, search at the right. */
@Composable
private fun MusicHead(title: String, back: (() -> Unit)? = null, me: app.kimono.data.AccountProfile? = null, openYou: (() -> Unit)? = null) {
    app.kimono.ui.AppHead(title, mark = { app.kimono.AppMark(app.kimono.data.Music.APP_ID) }, Modifier.statusBarsPadding(), onBack = back) {
        /* You (your playlists, likes, downloads and history) is your face at the top of Home, as Apple Music has it; Search is in the bar. */
        if (openYou != null) IconButton(onClick = openYou, modifier = Modifier.size(48.dp)) { app.kimono.ui.Portrait(me?.picture, me?.name, me?.username, 40.dp) }
    }
}

private fun greeting(hour: Int) = when (hour) { in 5..11 -> "Good morning"; in 12..17 -> "Good afternoon"; in 18..22 -> "Good evening"; else -> "Up late" }

/* ── Home ───────────────────────────────────────────────────────────────── */

@Composable
fun MusicHomeScreen(player: MusicPlayer, me: app.kimono.data.AccountProfile?, go: MusicGo, openYou: () -> Unit) {
    val firstName = me?.name?.substringBefore(' ')?.takeIf { it.isNotBlank() }
    val music = player.music
    var home by remember { mutableStateOf(music.known<MusicHome>("home")) }
    var friends by remember { mutableStateOf<List<FriendListening>>(emptyList()) }
    var parties by remember { mutableStateOf<List<FriendParty>>(emptyList()) }
    var sent by remember { mutableStateOf<List<app.kimono.data.Recommendation>>(emptyList()) }
    var problem by remember { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(tries) {
        app.kimono.data.attempt { music.home() }
            .onSuccess { home = it; problem = null; player.connected(true) }
            .onFailure { if (it.message == app.kimono.data.OFFLINE) player.connected(false); if (home == null) problem = it.message ?: "Music couldn't load." }
    }
    /* The player looks for the connection itself while it's gone (MusicPlayer.recheck); once it's back, Home is asked again. */
    var wasOffline by remember { mutableStateOf(player.offline) }
    LaunchedEffect(player.offline) { if (wasOffline && !player.offline) tries++; wasOffline = player.offline }
    WhileShown(Unit) { while (true) { app.kimono.data.attempt { music.friends() }.onSuccess { friends = it }; app.kimono.data.attempt { music.parties() }.onSuccess { parties = it }; delay(30_000) } }
    LaunchedEffect(Unit) { app.kimono.data.attempt { music.sent() }.onSuccess { sent = it } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { MusicHead("Music", me = me, openYou = openYou) }
        item {
            Text("${greeting(player.localHour())}${firstName?.let { ", $it" } ?: ""}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
        }
        /* Yours first, at the top: your playlists as banners, then the songs you play most (or, new here, what you played last). */
        home?.let { h ->
            item(key = "quick") { QuickBanners(player, h, go) }
            val personal = h.listenAgain.size >= 6
            if (personal) item(key = "again") { ListenAgain(player, h.listenAgain.filter { player.ratingOf("track", it.key) != "down" }, me, firstName, go) }
            else if (h.jumpBack.size > 1) item {
                Shelf("Jump back in") { items(h.jumpBack.take(12), key = { "jb" + it.key }) { t -> SleeveTile(t.title, t.byline, t.cover, player.current?.key == t.key && player.playing) { player.pick(h.jumpBack, h.jumpBack.indexOf(t), QueueSource("history", "recent", "Played lately")) } } }
            }
        }
        /* Parties someone asked you to: a line to join each. */
        parties.filter { it.invited && it.id != player.party?.id }.forEach { x -> item(key = "invite" + x.id) { PartyInvite(x) { go(MusicRoutes.party(x.id)) } } }
        if (friends.isNotEmpty()) item {
            Shelf("Friends listening") {
                items(friends, key = { it.username }) { f -> FriendRecord(player, f, go) }
            }
        }
        /* No connection: what's downloaded comes first, ready to play. */
        if (player.offline) item(key = "offline") { OfflineDeck(player, go) { if (player.recheck()) tries++ } }
        val h = home
        if (h == null) item { if (player.offline) Unit else if (problem != null) MusicProblem(problem!!) { tries++ } else MusicLoading() }
        else {
            val personal = h.listenAgain.size >= 6
            if (h.playlists.isNotEmpty()) item {
                Shelf("Your playlists", more = { go("music/you") }) { items(h.playlists, key = { it.id }) { PlaylistTile(player, it, go) } }
            }
            if (h.yourArtists.isNotEmpty()) item { Shelf("Your artists") { items(h.yourArtists, key = { "ya" + it.key }) { ArtistTile(it, go) } } }
            /* Sent by friends, with their notes. */
            if (sent.isNotEmpty()) item { Shelf("Sent to you") { items(sent, key = { "sent" + it.id }) { r -> SentTile(r) { go(MusicRoutes.song(r.itemId)) } } } }
            /* With a history: your mixes, artists like yours, then the chart. Someone new starts from the chart beside a mix or two, then popular artists. */
            val mixes = {
                if (h.mixes.isNotEmpty()) item {
                    Shelf("Made for you") {
                        items(h.mixes, key = { it.id }) { m ->
                            SleeveTile(m.title, "${m.items.size} songs", m.items.firstOrNull()?.cover, player.source?.id == m.id && player.playing, covers = m.items.mapNotNull { it.cover }.distinct().take(4)) {
                                go(MusicRoutes.mix(m.id))
                            }
                        }
                    }
                }
            }
            val artists = {
                if (h.artists.isNotEmpty()) item { Shelf(if (personal || h.greeting == "back") "Artists for you" else "Popular artists") { items(h.artists, key = { it.key }) { ArtistTile(it, go) } } }
            }
            val chart = {
                h.charts?.takeIf { it.items.isNotEmpty() }?.let { chart -> item {
                    Column(Modifier.padding(top = 24.dp)) {
                        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (personal) "Popular right now" else chart.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            TextButtonSmall("See all") { go(MusicRoutes.mix("chart")) }
                        }
                        chart.items.take(5).forEachIndexed { i, t -> SongRow(player, t, { player.pick(chart.items, i, QueueSource("chart", "chart", chart.title)) }, go, number = i + 1) }
                    }
                } }
            }
            if (personal) { mixes(); artists(); chart() } else { mixes(); chart(); artists() }
            if (h.albums.isNotEmpty()) item { Shelf("Popular albums") { items(h.albums, key = { it.key }) { AlbumTile(player, it, go) } } }
            if (h.genres.isNotEmpty()) item { Genres(h.genres) { go(MusicRoutes.genre(it)) } }
        }
    }
}

/** A friend asked you to listen together: who's in, what's on, and Join. */
@Composable
private fun PartyInvite(x: FriendParty, onJoin: () -> Unit) {
    val people = listOf(x.host) + x.members.filter { it.username != x.host.username }
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.primaryContainer).clickable(onClick = onJoin).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width((32 + 18 * (people.take(3).size - 1)).dp)) {
            people.take(3).forEachIndexed { i, m -> Portrait(m.picture, m.name, m.username, 32.dp, Modifier.offset(x = (18 * i).dp)) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text("${x.host.name.substringBefore(' ').ifBlank { x.host.username }} asked you to listen together", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 2, overflow = TextOverflow.Ellipsis)
            x.song?.let { Text("${it.title} · ${it.byline}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .75f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        app.kimono.ui.Seal("Join", onJoin, compact = true, icon = "play")
    }
}

/** A song a friend sent: its cover with their face on the corner, and their note. */
@Composable
private fun SentTile(r: app.kimono.data.Recommendation, onClick: () -> Unit) {
    Column(Modifier.width(148.dp).clickable(onClick = onClick)) {
        Box(Modifier.size(148.dp)) {
            Cover(r.cover, 136.dp, Modifier.align(Alignment.TopStart))
            Portrait(r.from.picture, r.from.name, r.from.username, 34.dp, Modifier.align(Alignment.BottomEnd))
        }
        Text(r.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        Text("from ${r.from.name.substringBefore(' ').ifBlank { r.from.username }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        r.note?.takeIf { it.isNotBlank() }?.let { Text("“$it”", style = MaterialTheme.typography.bodySmall, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)) }
    }
}

/** Genres, two across: each a flat card with its name and its picture tipped into the corner. */
@Composable
private fun Genres(genres: List<app.kimono.data.Genre>, open: (Int) -> Unit) {
    Column(Modifier.padding(top = 24.dp)) {
        Text("Genres", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            genres.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEachIndexed { n, g ->
                        Box(Modifier.weight(1f).height(76.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer).clickable { open(g.id) }) {
                            if (g.picture != null) AsyncImage(model = g.picture, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.align(Alignment.BottomEnd).offset(x = 14.dp, y = 10.dp).size(64.dp).graphicsLayer { rotationZ = if (n == 0) 18f else -14f; shape = RoundedCornerShape(6.dp); clip = true })
                            Text(g.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 2,
                                modifier = Modifier.padding(start = 14.dp, top = 12.dp, end = 56.dp))
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** One banner at the top of Music's Home: a playlist of yours, one made for you, or your liked songs. */
private class Quick(val key: String, val title: String, val caption: String, val covers: List<String>, val icon: String? = null, val now: Boolean, val open: () -> Unit)

/**
 * The banners at the top of Music's Home, where your playlists live: Liked songs, the playlists and albums
 * you played from lately, your own playlists, then the mixes made for you. Each is a cover on the left and
 * its name beside it, filling the width: eight on a phone (two by four) and a landscape iPad (four by two),
 * nine on an upright iPad (three by three). The songs you play most come after, in Listen again.
 */
@Composable
private fun QuickBanners(player: MusicPlayer, h: MusicHome, go: MusicGo) {
    fun playingFrom(kind: String, id: String) = player.source?.kind == kind && player.source?.id == id && player.playing
    val all = buildList {
        add(Quick("liked", "Liked songs", "Playlist", emptyList(), icon = "love", now = playingFrom("liked", "liked")) { go("music/liked") })
        player.places.forEach { p ->
            add(Quick("${p.kind}:${p.id}", p.title, if (p.kind == "album") "Album" else "Playlist", p.covers, now = playingFrom(p.kind, p.id)) {
                go(if (p.kind == "album") MusicRoutes.album(p.id) else MusicRoutes.playlist(p.id))
            })
        }
        h.playlists.forEach { pl -> add(Quick("playlist:${pl.id}", pl.name, "Playlist", pl.covers, now = playingFrom("playlist", pl.id)) { go(MusicRoutes.playlist(pl.id)) }) }
        h.mixes.forEach { m ->
            add(Quick("mix:${m.id}", m.title, "Made for you", m.items.mapNotNull { it.cover }.distinct().take(4), now = playingFrom("mix", m.id)) { go(MusicRoutes.mix(m.id)) })
        }
    }.distinctBy { it.key }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
        val across = when { maxWidth < 560.dp -> 2; maxWidth < 900.dp -> 3; else -> 4 }
        val shown = all.take(if (across == 3) 9 else 8)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            shown.chunked(across).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { q -> QuickBanner(q, Modifier.weight(1f)) }
                    repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun QuickBanner(q: Quick, modifier: Modifier) {
    Row(
        modifier.height(56.dp).clip(RoundedCornerShape(8.dp))
            .background(if (q.now) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = q.open),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp).background(if (q.icon != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            when {
                q.icon != null -> MusicGlyph(q.icon, MaterialTheme.colorScheme.onPrimary, 24.dp, filled = true)
                q.covers.size >= 4 -> Mosaic(q.covers, 56.dp)
                else -> q.covers.firstOrNull()?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            if (q.now) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .35f)), contentAlignment = Alignment.Center) { Bars(Color.White, true) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(q.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (q.now) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(q.caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/**
 * Listen again: the songs you play most, two rows to a page, swiped sideways for the next.
 * Three across on a phone; on an iPad as many as fit the width, so the rows reach the far edge.
 * Your top three carry a seal with their place.
 */
@Composable
private fun ListenAgain(player: MusicPlayer, tracks: List<Track>, me: app.kimono.data.AccountProfile?, firstName: String?, go: MusicGo) {
    /* Played from here, the queue is named for you, as Apple Music names its mixes: Akram's Mix. */
    val source = QueueSource("history", "most", firstName?.let { "$it's Mix" } ?: "Your Mix")
    var held by remember { mutableStateOf<Track?>(null) }
    held?.let { t -> SongMenu(player, t, go) { held = null } }
    Column(Modifier.padding(top = 24.dp)) {
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Portrait(me?.picture, me?.name, me?.username, 36.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                if (firstName != null) Text(firstName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Listen again", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
        }
        /*
         * A phone shows three across, the next page peeking in at the edge. An iPad fits a tile every
         * 150dp or so across the whole width, and a page is the full width, so nothing is left empty beside it.
         */
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.padding(top = 12.dp)) {
        val phone = maxWidth < 600.dp
        val across = if (phone) 3 else ((maxWidth - 32.dp) / 150.dp).toInt().coerceAtLeast(4)
        val pages = remember(tracks, across) { tracks.chunked(across * 2) }
        val pager = rememberPagerState { pages.size }
        val more = pages.size > 1
        val page = if (phone && more) maxWidth - 56.dp else maxWidth - 32.dp
        Column {
        HorizontalPager(pager, contentPadding = PaddingValues(start = 16.dp, end = if (phone && more) 40.dp else 16.dp), pageSize = androidx.compose.foundation.pager.PageSize.Fixed(page), pageSpacing = 12.dp, verticalAlignment = Alignment.Top, userScrollEnabled = more) { n ->
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                pages[n].chunked(across).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { t ->
                            val i = tracks.indexOf(t)
                            AgainTile(t, i, player.current?.key == t.key, player.playing, Modifier.weight(1f), onHold = { held = t }) {
                                if (player.current?.key == t.key) player.toggle() else player.pick(tracks, i, source)
                            }
                        }
                        repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (more) Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.Center) {
            repeat(pages.size) { n ->
                val on = pager.currentPage == n
                val w by animateDpAsState(if (on) 18.dp else 6.dp, label = "dot")
                Box(Modifier.padding(horizontal = 3.dp).size(w, 6.dp).clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
            }
        }
        }
        }
    }
}

@Composable
private fun AgainTile(t: Track, place: Int, now: Boolean, playing: Boolean, modifier: Modifier, onHold: () -> Unit, onClick: () -> Unit) {
    val press by animateFloatAsState(if (now) 1f else 0f, spring(dampingRatio = .6f, stiffness = 300f), label = "now")
    /* A tap plays it; holding it brings up its menu, as a song in a list does. */
    Column(modifier.combinedClickable(onClick = onClick, onLongClick = onHold)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            Box(Modifier.fillMaxSize().graphicsLayer { val s = 1f - press * .04f; scaleX = s; scaleY = s }.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer)) {
                if (t.cover != null) AsyncImage(model = t.cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                if (now) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .35f)), contentAlignment = Alignment.Center) { Bars(Color.White, playing) }
            }
            if (place < 3) Box(
                Modifier.padding(6.dp).size(24.dp).graphicsLayer { rotationZ = listOf(-6f, 4f, -2f)[place] }
                    .clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) { Text("${place + 1}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary) }
        }
        Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (now) MaterialTheme.colorScheme.primary else Color.Unspecified, modifier = Modifier.padding(top = 6.dp))
        Text(t.byline, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A tone arm on its base at the top right: [down] 0 is resting off the record, 1 on it. */
@Composable
fun ToneArm(down: Float, modifier: Modifier = Modifier) {
    val metal = MaterialTheme.colorScheme.outline
    val head = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val pivot = Offset(size.width * .92f, size.height * .1f)
        val angle = 100f + 26f * down
        val len = size.width * .74f
        drawCircle(metal, size.width * .07f, pivot)
        drawCircle(Color.Black.copy(alpha = .25f), size.width * .03f, pivot)
        val end = around(pivot, len, angle)
        drawLine(metal, pivot, end, strokeWidth = size.width * .03f, cap = StrokeCap.Round)
        val tip = around(end, size.width * .08f, angle + 35f)
        drawLine(head, end, tip, strokeWidth = size.width * .06f, cap = StrokeCap.Round)
    }
}

/** A friend's record: their portrait on the label of what they're on. */
@Composable
private fun FriendRecord(player: MusicPlayer, f: FriendListening, go: MusicGo) {
    /* A tap asks what to do with them: their song, listening together, or who they are. */
    var menu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val first = f.name.substringBefore(' ').ifBlank { f.username }
    Box {
    app.kimono.ui.InkMenu(menu, { menu = false }) {
        app.kimono.ui.InkMenuItem("Play “${f.track.title}”", icon = "play", onClick = { menu = false; player.pick(listOf(f.track), 0, QueueSource("friend", f.username, f.name)) })
        app.kimono.ui.InkMenuItem("Listen together with $first", icon = "people", enabled = player.party == null, onClick = {
            menu = false
            scope.launch { startParty(player, listOf(f.username), keys = listOf(f.track.key)) }
        })
        if (player.party != null) app.kimono.ui.InkMenuItem("Ask $first to your party", icon = "people", onClick = { menu = false; player.party?.invite(listOf(f.username)); player.say("Asked $first along") })
        app.kimono.ui.InkMenuItem("See $first's page", icon = "person", onClick = { menu = false; go("people/${f.username}") })
    }
    Column(Modifier.width(112.dp).clickable(onClickLabel = "Options for $first") { menu = true }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(104.dp)) {
            Vinyl(f.track.cover, spinning = f.live, size = 104.dp)
            Portrait(f.picture, f.name, f.username, 34.dp, Modifier.align(Alignment.BottomEnd))
            if (f.live) Box(Modifier.align(Alignment.TopEnd).size(12.dp).clip(CircleShape).background(app.kimono.theme.Kata.moss))
        }
        Text(f.name.substringBefore(' ').ifBlank { f.username }, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp), maxLines = 1)
        Text(f.track.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    }
}

/* ── Search ─────────────────────────────────────────────────────────────── */

@Composable
fun MusicSearchScreen(player: MusicPlayer, go: MusicGo) {
    var text by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<SearchResults?>(null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    /* A YouTube link pasted in: its video, as a song. */
    var linked by remember { mutableStateOf<Track?>(null) }
    val focus = remember { FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    fun putAway() { keyboard?.hide(); focusManager.clearFocus() }
    /* Recently Searched keeps what you opened or played from the results, not what you typed. */
    fun keep(t: Track) = player.searched(SearchFind("song", t.key, t.title, listOf("Song", t.byline).filter { it.isNotBlank() }.joinToString(" · "), t.cover, t))
    fun findOf(route: String): SearchFind? {
        val f = found ?: return null
        (f.artists + f.genre?.artists.orEmpty()).firstOrNull { MusicRoutes.artist(it.key) == route }?.let { return SearchFind("artist", it.key, it.name, "Artist", it.picture) }
        f.albums.firstOrNull { MusicRoutes.album(it.key) == route }?.let { a ->
            val kind = when (a.kind) { "single" -> "Single"; "ep" -> "EP"; "compile" -> "Compilation"; else -> "Album" }
            return SearchFind("album", a.key, a.title, listOfNotNull(kind, a.artist?.name).joinToString(" · "), a.cover)
        }
        (f.tracks + f.genre?.tracks.orEmpty()).firstOrNull { MusicRoutes.song(it.key) == route }?.let { return SearchFind("song", it.key, it.title, "Song · ${it.byline}", it.cover, it) }
        return null
    }
    val open: MusicGo = { route -> findOf(route)?.let { player.searched(it) }; go(route) }
    LaunchedEffect(text) {
        linked = null
        if (text.isBlank()) { found = null; problem = null; return@LaunchedEffect }
        /* A YouTube link plays its video at once, as a song (and songs like it after, as a searched song does). Links aren't kept as searches. */
        Music.videoOf(text)?.let { video ->
            found = null; problem = null; busy = true
            try {
                app.kimono.data.attempt { player.music.track("yt:$video").track }
                    .onSuccess { t -> linked = t; putAway(); keep(t); player.playWithRadio(t) }
                    .onFailure { problem = if (it.message == app.kimono.data.OFFLINE) "No connection, so that video can't be reached." else "That YouTube link didn't open as a song." }
            } finally { busy = false }
            return@LaunchedEffect
        }
        /* Searched before (typed back to it): shown at once. */
        player.music.searchKept(text)?.let { found = it; problem = null; busy = false; return@LaunchedEffect }
        delay(200)
        busy = true
        /*
         * Deezer's answer first, as soon as it comes, then the whole one with YouTube's songs and the
         * genre, which can take seconds: the results show while those are still on their way.
         * Typed on before it answered, this search is cancelled and the newer one carries on: only a real failure says so.
         */
        try {
            val quick = app.kimono.data.attempt { player.music.search(text, quick = true) }
            quick.onSuccess { found = it; problem = null }
            if (quick.getOrNull()?.complete != true) app.kimono.data.attempt { player.music.search(text) }.onSuccess { found = it; problem = null }.onFailure {
                if (quick.isSuccess) return@onFailure
                problem = if (it.message == app.kimono.data.OFFLINE) "No connection, so search can't reach Kimono. Your downloaded songs still play." else "Search didn't work this time. Try again in a moment."
            }
        } finally { busy = false }
    }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    /* The keyboard goes once you're looking through the results, or once a song starts from them. */
    LaunchedEffect(list) { androidx.compose.runtime.snapshotFlow { list.isScrollInProgress }.collect { if (it) putAway() } }
    var playingWhenOpened by remember { mutableStateOf(player.current?.key) }
    LaunchedEffect(player.current?.key) { if (player.current?.key != playingWhenOpened) { putAway(); playingWhenOpened = player.current?.key } }
    /* Once the title has scrolled away, the field holds the top: below the status bar, on the page's own paper. */
    val stuck by remember { androidx.compose.runtime.derivedStateOf { list.firstVisibleItemIndex > 0 } }
    /* Above the keyboard while it's up, so the last results aren't under it. */
    LazyColumn(Modifier.fillMaxSize().imePadding(), state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
        item { MusicHead("Search") }
        @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
        stickyHeader(key = "field") {
            Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).then(if (stuck) Modifier.windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.statusBars) else Modifier)) {
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focus), singleLine = true,
                    placeholder = { Text("Songs, albums, artists, genres") }, leadingIcon = { Icon(kimonoIcon("search"), null) },
                    trailingIcon = { if (busy) app.kimono.ui.InkLoader(size = 22.dp) else if (text.isNotEmpty()) IconButton(onClick = { text = "" }) { Icon(kimonoIcon("close"), "Clear") } },
                    shape = RoundedCornerShape(28.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { putAway() }),
                )
            }
        }
        /*
         * With the field empty, Recently Searched, as Apple Music has it: the songs, albums and artists you
         * opened or played from search, newest first. A song plays again; an album or artist opens.
         */
        if (text.isBlank() && player.searches.isNotEmpty()) {
            item(key = "recent") {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Recently Searched", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButtonSmall("Clear") { player.forgetSearch(null) }
                }
            }
            items(player.searches, key = { "r" + it.kind + it.key }) { find ->
                val t = find.track
                if (find.kind == "song" && t != null) SongRow(player, t, { player.searched(find); player.playWithRadio(t) }, go)
                else Row(
                    Modifier.fillMaxWidth().clickable {
                        player.searched(find)
                        go(if (find.kind == "artist") MusicRoutes.artist(find.key) else MusicRoutes.album(find.key))
                    }.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Cover(find.cover, 48.dp, round = find.kind == "artist", corner = 8.dp)
                    Column(Modifier.weight(1f)) {
                        Text(find.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(find.caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(kimonoIcon("chevron"), null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
        }
        problem?.let { p -> item { Text(p, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(20.dp)) } }
        linked?.let { t ->
            item(key = "linked") { Text("From YouTube", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 4.dp)) }
            item(key = "y" + t.key) { SongRow(player, t, { player.playWithRadio(t) }, go) }
        }
        val f = found
        val g = f?.genre
        if (f != null && g != null) {
            /* A genre typed ("city pop", "90s"): the genre first, its songs and artists, then what's named that. */
            val src = QueueSource("genre", "tag:${g.tag}", g.title)
            item(key = "genre") {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
                    Text("Genre", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(g.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    if (g.artists.isNotEmpty()) Text(g.artists.take(3).joinToString(", ") { it.name }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                PlayAll(player, g.tracks, src, Modifier.padding(vertical = 8.dp), download = false)
            }
            itemsIndexed(g.tracks.take(8), key = { _, t -> "g" + t.key }) { i, t -> SongRow(player, t, { keep(t); player.pick(g.tracks, i, src) }, open) }
            if (g.artists.isNotEmpty()) item(key = "gartists") { Shelf("Artists") { items(g.artists, key = { "ga" + it.key }) { ArtistTile(it, open, 100.dp) } } }
            if (g.tracks.size > 8) {
                item(key = "gmore") { Text("More ${g.title}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 4.dp)) }
                itemsIndexed(g.tracks.drop(8), key = { _, t -> "gm" + t.key }) { i, t -> SongRow(player, t, { keep(t); player.pick(g.tracks, i + 8, src) }, open) }
            }
            if (f.albums.isNotEmpty()) item { Shelf("Albums") { items(f.albums, key = { it.key }) { AlbumTile(player, it, open) } } }
            if (f.tracks.isNotEmpty()) {
                item { Text("Named “$text”", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 4.dp)) }
                itemsIndexed(f.tracks.take(10), key = { _, t -> "s" + t.key }) { _, t -> SongRow(player, t, { keep(t); player.playWithRadio(t) }, open) }
            }
        } else if (f != null) {
            if (f.artists.isNotEmpty()) item { Shelf("Artists") { items(f.artists, key = { it.key }) { ArtistTile(it, open, 100.dp) } } }
            if (f.tracks.isNotEmpty()) {
                item { Text("Songs", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 4.dp)) }
                itemsIndexed(f.tracks, key = { _, t -> "s" + t.key }) { i, t -> SongRow(player, t, { keep(t); player.playWithRadio(t) }, open) }
            }
            if (f.albums.isNotEmpty()) item { Shelf("Albums") { items(f.albums, key = { it.key }) { AlbumTile(player, it, open) } } }
            if (f.tracks.isEmpty() && f.albums.isEmpty() && f.artists.isEmpty()) item(key = "none") { NothingFound(text.trim()) }
        }
    }
}

/** A search that found nothing: what was looked for, and what to try instead. */
@Composable
private fun NothingFound(text: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(kimonoIcon("search"), null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
        Text("No results for “$text”", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text("Check the spelling, or try fewer words: an artist, an album, a song or a genre like “city pop”.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/* ── You ────────────────────────────────────────────────────────────────── */

@Composable
fun MusicYouScreen(player: MusicPlayer, me: app.kimono.data.AccountProfile?, go: MusicGo, back: () -> Unit) {
    var mine by remember { mutableStateOf(player.music.known<MusicMe>("me")) }
    var problem by remember { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    var making by remember { mutableStateOf(false) }
    var bringing by remember { mutableStateOf(false) }
    LaunchedEffect(tries) { app.kimono.data.attempt { player.music.me() }.onSuccess { mine = it; problem = null }.onFailure { if (mine == null) problem = it.message } }
    val kept = player.downloads.kept.collectAsState().value
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { MusicHead("You", back) }
        item {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Portrait(me?.picture, me?.name, me?.username, 72.dp)
                Column {
                    Text(me?.name ?: "", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    mine?.let { m -> Text("This month: ${m.minutes} min across ${m.plays} plays", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
        mine?.tags?.takeIf { it.isNotEmpty() }?.let { tags -> item { TagCloud(tags) } }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Crate("Liked", "${mine?.liked ?: 0} songs", "love", Modifier.weight(1f)) { go("music/liked") }
                Crate("History", "Lately", "restart", Modifier.weight(1f)) { go("music/history") }
                val coming = player.downloads.waiting.collectAsState().value.size
                val lost = player.downloads.failed.collectAsState().value.size
                Crate("Downloads", when {
                    coming > 0 -> "Getting $coming…"
                    lost > 0 -> "$lost didn't download"
                    kept.isEmpty() -> "None yet"
                    else -> "${kept.size} · ${megabytes(kept.values.sumOf { it.size })}"
                }, "downloaded", Modifier.weight(1f)) { go("music/downloads") }
            }
        }
        val m = mine
        if (m == null) item { if (problem != null) MusicProblem(problem!!) { tries++ } else MusicLoading() }
        else {
            item {
                Shelf("Your playlists") {
                    item { NewPlaylistTile { making = true } }
                    items(m.playlists, key = { it.id }) { PlaylistTile(player, it, go) }
                    item { BringInTile { bringing = true } }
                }
            }
            if (m.onRepeat.isNotEmpty()) item { Shelf("On repeat") { items(m.onRepeat, key = { "r" + it.key }) { t -> SleeveTile(t.title, t.byline, t.cover, player.current?.key == t.key && player.playing) { player.pick(m.onRepeat, m.onRepeat.indexOf(t), QueueSource("repeat", "me", "On repeat")) } } } }
            if (m.artists.isNotEmpty()) item { Shelf("Your top artists") { items(m.artists, key = { it.key }) { ArtistTile(it, go, 104.dp) } } }
        }
    }
    if (bringing) BringInDialog(player, onClose = { bringing = false; tries++ }, open = go)
    if (making) NewPlaylistDialog(player, onDone = { made -> making = false; if (made != null) { tries++; go(MusicRoutes.playlist(made)) } })
}

/** Your genres, in sizes by how much they're yours. */
@Composable
private fun TagCloud(tags: List<String>) {
    FlowRow(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tags.forEachIndexed { i, t ->
            Surface(shape = RoundedCornerShape(50), color = if (i == 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
                Text(t.replaceFirstChar { it.uppercase() }, style = if (i < 2) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
    }
}

/** A crate of records: Liked, History, Downloads. */
@Composable
private fun Crate(title: String, caption: String, glyph: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = modifier.height(104.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            if (glyph == "restart") Icon(kimonoIcon("restart"), null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            else MusicGlyph(glyph, MaterialTheme.colorScheme.onSecondaryContainer, 24.dp, filled = glyph == "love")
            Spacer(Modifier.weight(1f))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = .75f), maxLines = 1)
        }
    }
}

@Composable
private fun NewPlaylistTile(onClick: () -> Unit) {
    Column(Modifier.width(148.dp).clickable(onClick = onClick)) {
        Box(Modifier.size(136.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            Icon(kimonoIcon("plus"), null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Text("New playlist", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
fun NewPlaylistDialog(player: MusicPlayer, onDone: (String?) -> Unit) {
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    app.kimono.ui.InkDialog("New playlist", onDismiss = { onDone(null) }, actions = {
        app.kimono.ui.Seal("Cancel", { onDone(null) }, tone = app.kimono.ui.SealTone.Quiet, compact = true)
        app.kimono.ui.Seal("Make", {
            busy = true
            scope.launchCatching({ player.music.createPlaylist(name.trim()) }, { onDone(it.id) }) { busy = false; player.say(it) }
        }, compact = true, busy = busy, enabled = name.isNotBlank())
    }) {
        OutlinedTextField(name, { name = it.take(100) }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Name it") }, shape = RoundedCornerShape(16.dp), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done), keyboardActions = app.kimono.ui.putAwayActions())
    }
}

/** Runs [work]; [ok] with its answer, or [failed] with what to tell the person. */
internal fun <T> kotlinx.coroutines.CoroutineScope.launchCatching(work: suspend () -> T, ok: (T) -> Unit, failed: (String) -> Unit) {
    launch { app.kimono.data.attempt { work() }.onSuccess(ok).onFailure { failed(it.message ?: "That didn't work.") } }
}

/* ── Lists of songs: Liked, History, Downloads ─────────────────────────── */

@Composable
private fun SongList(player: MusicPlayer, title: String, tracks: List<Track>?, problem: String?, source: QueueSource, go: MusicGo, back: () -> Unit, empty: String, retry: () -> Unit) {
    Scaffold(containerColor = MaterialTheme.colorScheme.surface, topBar = { KimonoTopBar(title, onBack = back) }) { pad ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = 24.dp)) {
            when {
                tracks == null -> item { if (problem != null) MusicProblem(problem, retry) else MusicLoading() }
                tracks.isEmpty() -> item { Text(empty, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp)) }
                else -> {
                    item { PlayAll(player, tracks, source, Modifier.padding(vertical = 8.dp)) }
                    itemsIndexed(tracks, key = { i, t -> "$i" + t.key }) { i, t -> SongRow(player, t, { player.pick(tracks, i, source) }, go) }
                }
            }
        }
    }
}

@Composable
fun MusicLikedScreen(player: MusicPlayer, go: MusicGo, back: () -> Unit) {
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(tries) { app.kimono.data.attempt { player.music.liked() }.onSuccess { tracks = it }.onFailure { problem = it.message } }
    SongList(player, "Liked songs", tracks, problem, QueueSource("liked", "liked", "Liked songs"), go, back, "Rate a song up or love it, and it's kept here.") { tries++ }
}

@Composable
fun MusicHistoryScreen(player: MusicPlayer, go: MusicGo, back: () -> Unit) {
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(tries) { app.kimono.data.attempt { player.music.history() }.onSuccess { tracks = it }.onFailure { problem = it.message } }
    SongList(player, "History", tracks, problem, QueueSource("history", "all", "History"), go, back, "What you play shows up here.") { tries++ }
}

