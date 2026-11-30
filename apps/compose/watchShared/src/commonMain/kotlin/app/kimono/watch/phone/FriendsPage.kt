package app.kimono.watch.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import app.kimono.watch.model.NowWatching
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.kimono.watch.LocalWatch
import app.kimono.watch.model.Friend
import app.kimono.watch.model.FriendsPage as Page
import app.kimono.watch.model.JoinAsk
import app.kimono.watch.model.Person
import app.kimono.watch.nowMs
import app.kimono.watch.player.PersonFace
import app.kimono.watch.theme.Night
import app.kimono.watch.theme.display
import app.kimono.watch.theme.ui
import app.kimono.watch.ui.I
import app.kimono.watch.ui.Ic
import app.kimono.watch.ui.PaperButton
import app.kimono.watch.ui.ProgressLine
import app.kimono.watch.ui.Skeleton
import app.kimono.watch.ui.clickableScaleClipped
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Friends' state, for the phone's page and the TV's: the page (asked again
 * every 15 s while shown), the ask to join waiting on an answer (followed
 * every 2.5 s; a yes opens the player in their party), and the changes.
 */
class FriendsModel internal constructor() {
    var page by mutableStateOf<Page?>(null)
    var problem by mutableStateOf<String?>(null)
    var asking by mutableStateOf<JoinAsk?>(null)
    var removing by mutableStateOf<Friend?>(null)
    /** What's typed to find someone to ask, and who matches (null until two letters are typed). */
    var query by mutableStateOf("")
    var found by mutableStateOf<List<Person>?>(null)
    internal var change: (type: String, username: String) -> Unit = { _, _ -> }
    internal var ask: (Friend) -> Unit = {}
    internal var cancel: (JoinAsk) -> Unit = {}
    fun add(username: String) { found = found?.filterNot { it.username == username }; change("ask", username) }
    fun accept(username: String) = change("yes", username)
    fun decline(username: String) = change("no", username)
    fun remove(username: String) = change("remove", username)
    fun askToJoin(f: Friend) = ask(f)
    fun cancelAsk(a: JoinAsk) = cancel(a)
    fun askingOf(f: Friend) = asking?.takeIf { it.to.equals(f.username, true) }
    internal var prefs: app.kimono.watch.ui.PrefsStore? = null
    /** From the person's settings (kept as they change), else what the page said. */
    val invisible: Boolean get() = prefs?.state?.value?.invisible ?: page?.invisible ?: false
    fun setInvisible(on: Boolean) {
        page = page?.copy(invisible = on)
        prefs?.set("invisible", on) { it.copy(invisible = on) }
    }
}

/** The field someone to ask is found by: a name, two letters at least (phone and TV). */
@Composable
fun FindPeopleField(m: FriendsModel, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).background(Night.surface2)
        .border(1.dp, Night.line, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        I(Ic.search, 18.dp, Night.fg3)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (m.query.isEmpty()) Text("Search by name", style = ui(15, color = Night.fg3))
            BasicTextField(m.query, { m.query = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true, textStyle = ui(15), cursorBrush = SolidColor(Night.suo),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search))
        }
    }
}

@Composable
fun rememberFriends(go: Go): FriendsModel {
    val watch = LocalWatch.current
    val scope = rememberCoroutineScope()
    val m = remember { FriendsModel() }
    m.prefs = watch.prefs
    val prefs by watch.prefs.state.collectAsState()
    LaunchedEffect(Unit) { if (prefs == null) watch.prefs.load() }
    suspend fun load() {
        runCatching { watch.api.friends() }
            .onSuccess { p -> m.page = p; m.problem = null; if (m.asking == null) m.asking = p.outgoing.firstOrNull { it.answer == "waiting" } }
            .onFailure { if (m.page == null) m.problem = it.message ?: "Friends didn't load." }
    }
    m.change = { type, username ->
        scope.launch {
            runCatching { watch.api.friend(type, username) }.onFailure { watch.toasts.show(it.message ?: "That didn't go through. Try again.") }
            load()
        }
    }
    m.ask = { f ->
        scope.launch {
            runCatching { watch.api.askToJoin(f.username) }
                .onSuccess { m.asking = it }
                .onFailure { watch.toasts.show(it.message ?: "That didn't send. Try again.") }
        }
    }
    m.cancel = { a -> m.asking = null; scope.launch { runCatching { watch.api.cancelAsk(a.id) } } }
    LaunchedEffect(Unit) { while (true) { load(); delay(15_000) } }
    /* Someone to ask, found by name as it's typed: no one is listed before two letters. */
    LaunchedEffect(m.query) {
        val q = m.query.trim()
        if (q.length < 2) { m.found = null; return@LaunchedEffect }
        delay(200)
        runCatching { watch.api.findPeople(q) }.onSuccess { m.found = it }
    }

    /* Waiting on an answer: a yes goes straight into their party. */
    LaunchedEffect(m.asking?.id) {
        val ask = m.asking ?: return@LaunchedEffect
        while (true) {
            delay(2500)
            val answers = runCatching { watch.api.asks() }.getOrNull() ?: continue
            val now = answers.outgoing.firstOrNull { it.id == ask.id }
            when {
                now == null -> { watch.toasts.show("${ask.name.ifBlank { ask.to }} didn't answer"); m.asking = null }
                now.answer == "yes" && now.partyId != null -> { m.asking = null; go.join(now.partyId) }
                now.answer == "no" -> { watch.toasts.show("${ask.name.ifBlank { ask.to }} said not now"); m.asking = null }
                else -> continue
            }
            break
        }
    }
    return m
}

/** Friends on a phone: what each is watching now (with "Ask to join") and where they are in things, who asked to be friends, and everyone else to add. */
@Composable
fun FriendsPage(go: Go) {
    val m = rememberFriends(go)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = statusTop + 76.dp, bottom = navBottom + 100.dp, start = 16.dp, end = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Row(Modifier.padding(top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Friends", style = display(28), modifier = Modifier.weight(1f))
                InvisibleChip(m)
            }
        }
        val p = m.page
        when {
            p == null && m.problem != null -> item { Text(m.problem!!, style = ui(15, color = Night.fg3), modifier = Modifier.padding(vertical = 24.dp)) }
            p == null -> items(3) { Skeleton(Modifier.fillMaxWidth().size(Dp.Unspecified, 96.dp), RoundedCornerShape(14.dp)) }
            else -> {
                if (p.asked.isNotEmpty()) {
                    item { Heading("Asked to be friends") }
                    items(p.asked, key = { "asked" + it.username }) { who ->
                        PersonRow(who) {
                            PaperButton("Accept", Ic.check, { m.accept(who.username) }, height = 38.dp)
                            Box(Modifier.size(36.dp).clickableScaleClipped(CircleShape, { m.decline(who.username) }), contentAlignment = Alignment.Center) { I(Ic.close, 18.dp, Night.fg2) }
                        }
                    }
                }
                if (p.friends.isEmpty()) item {
                    Text("Add friends to see what they're watching.", style = ui(15, color = Night.fg3), modifier = Modifier.padding(vertical = 8.dp))
                }
                /* One grouped list, whoever's watching now first: a row a friend. */
                val friends = p.friends.sortedByDescending { it.now != null }
                if (friends.isNotEmpty()) item { Spacer(Modifier.height(4.dp)) }
                items(friends.size, key = { "f" + friends[it].username }) { i ->
                    val f = friends[i]
                    FriendRow(f, go, m.askingOf(f), first = i == 0, last = i == friends.lastIndex, onAsk = { m.askToJoin(f) }, onCancel = m::cancelAsk, onRemove = { m.removing = f })
                }
                item { Heading("Add friends") }
                item { FindPeopleField(m, Modifier.padding(top = 4.dp, bottom = 4.dp)) }
                items(m.found.orEmpty(), key = { "p" + it.username }) { who ->
                    PersonRow(who) { PaperButton("Add", Ic.people, { m.add(who.username) }, tonal = true, height = 38.dp) }
                }
                if (m.found?.isEmpty() == true) item { Text("No one called that", style = ui(14, color = Night.fg3), modifier = Modifier.padding(vertical = 8.dp)) }
                items(p.asking, key = { "asking" + it.username }) { who ->
                    PersonRow(who) { PaperButton("Asked", Ic.check, { m.remove(who.username) }, tonal = true, height = 38.dp) }
                }
            }
        }
    }

    m.removing?.let { f ->
        app.kimono.watch.ui.Dialog(onDismiss = { m.removing = null }) {
            Text("Remove ${f.shown}?", style = ui(18, FontWeight.Bold))
            Text("You'll stop seeing what each other watches.", style = ui(14, color = Night.fg2), modifier = Modifier.padding(top = 4.dp, bottom = 18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PaperButton("Cancel", null, { m.removing = null }, tonal = true)
                PaperButton("Remove", null, { m.removing = null; m.remove(f.username) })
            }
        }
    }
}

/** Invisible: on, friends don't see you watching and what you watch meanwhile stays yours. */
@Composable
fun InvisibleChip(m: FriendsModel) {
    val on = m.invisible
    Row(Modifier.clip(RoundedCornerShape(999.dp)).background(if (on) Night.paper else Night.surface2).border(1.dp, if (on) Night.paper else Night.line, RoundedCornerShape(999.dp))
        .clickableScaleClipped(RoundedCornerShape(999.dp), { m.setInvisible(!on) }).padding(start = 10.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        I(if (on) Ic.check else Ic.people, 16.dp, if (on) Night.ink else Night.fg2)
        Text(if (on) "Invisible" else "Go invisible", style = ui(14, FontWeight.Bold, if (on) Night.ink else Night.fg))
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = ui(15, FontWeight.Bold, Night.fg2), modifier = Modifier.padding(top = 22.dp, bottom = 8.dp))
}

@Composable
private fun PersonRow(who: Person, actions: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PersonFace(who, who.username, 40.dp)
        Text(who.shown, style = ui(15, FontWeight.Bold), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

/**
 * A friend, as a row of one grouped list: their face (ringed while they
 * watch), a line on what they're on or last watched, and its picture; Ask to
 * join under it while they watch. The row opens their list and ratings.
 */
@Composable
private fun FriendRow(f: Friend, go: Go, asking: JoinAsk?, first: Boolean, last: Boolean, onAsk: () -> Unit, onCancel: (JoinAsk) -> Unit, onRemove: () -> Unit) {
    val now = f.now
    val latest = f.recent.firstOrNull()
    val title = if (f.sharing) now?.title ?: latest?.title else null
    val shape = RoundedCornerShape(if (first) 18.dp else 6.dp, if (first) 18.dp else 6.dp, if (last) 18.dp else 6.dp, if (last) 18.dp else 6.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Night.surface2)) {
        Row(Modifier.fillMaxWidth().clickableScaleClipped(shape, { go.friend(f.person) }).padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = if (now != null) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RingFace(f.person, 48.dp, now, Night.surface2)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.shown, style = ui(16, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    val `when` = if (now != null) "now" else latest?.takeIf { f.sharing }?.let { ago(it.at) }
                    if (`when` != null) Text("  $`when`", style = ui(12, if (now != null) FontWeight.Bold else FontWeight.Normal, if (now != null) Night.blush else Night.fg3), maxLines = 1)
                }
                /* The title gives way first: the episode always shows. */
                val (name, rest) = when {
                    !f.sharing -> "Keeps what they watch private" to null
                    now != null -> now.title.name to now.label
                    latest != null -> latest.title.name to (latest.label ?: "Finished".takeIf { latest.finished })
                    else -> "Nothing watched yet" to null
                }
                val style = ui(13, if (now != null) FontWeight.Bold else FontWeight.Normal, if (now != null) Night.blush else Night.fg3)
                Row {
                    Text(name, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (!rest.isNullOrEmpty()) Text(" · $rest", style = style, maxLines = 1)
                }
            }
            if (title != null) Box(Modifier.size(64.dp, 36.dp).clip(RoundedCornerShape(6.dp)).background(Night.bg).clickableScaleClipped(RoundedCornerShape(6.dp), { go.open(title) })) {
                app.kimono.watch.ui.Img(title.backdrop ?: title.poster, Modifier.fillMaxSize())
                val progress = now?.progress ?: latest?.takeIf { !it.finished }?.progress
                if (progress != null) ProgressLine(progress.toFloat(), Modifier.align(Alignment.BottomStart).fillMaxWidth())
            }
            FriendMenu(f, { go.friend(f.person) }, onRemove)
        }
        if (now != null) Row(Modifier.fillMaxWidth().padding(start = 74.dp, end = 14.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (asking != null) PaperButton("Asking…", null, { onCancel(asking) }, tonal = true, height = 36.dp)
            else PaperButton("Ask to join", Ic.people, onAsk, height = 36.dp)
            if (now.partyId != null) Text("together", style = ui(13, color = Night.fg3), modifier = Modifier.align(Alignment.CenterVertically))
        }
    }
}

/** ··· on a friend: their list and ratings, and Remove (asked again in a dialog). */
@Composable
private fun FriendMenu(f: Friend, onTaste: () -> Unit, onRemove: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.size(36.dp).clickableScaleClipped(CircleShape, { open = true }), contentAlignment = Alignment.Center) { I(Ic.dots, 22.dp, Night.fg2) }
        androidx.compose.material3.DropdownMenu(open, { open = false }, containerColor = Night.surface3, shape = RoundedCornerShape(12.dp), modifier = Modifier.widthIn(min = 200.dp)) {
            Text("List and ratings", style = ui(15, FontWeight.Medium), maxLines = 1,
                modifier = Modifier.fillMaxWidth().clickableScaleClipped(RoundedCornerShape(8.dp), { open = false; onTaste() }).padding(horizontal = 14.dp, vertical = 12.dp))
            Text("Remove ${f.shown}", style = ui(15, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clickableScaleClipped(RoundedCornerShape(8.dp), { open = false; onRemove() }).padding(horizontal = 14.dp, vertical = 12.dp))
        }
    }
}

/** "just now", "12 min ago", "3 h ago", "2 days ago". */
fun ago(at: Long): String {
    val min = ((nowMs() - at) / 60_000).coerceAtLeast(0)
    return when {
        min < 2 -> "just now"
        min < 60 -> "$min min ago"
        min < 24 * 60 -> "${min / 60} h ago"
        min < 2 * 24 * 60 -> "yesterday"
        else -> "${min / (24 * 60)} days ago"
    }
}

/** Friends whose place is this episode (or film): their faces, a little stacked, and "Sami is here". */
@Composable
fun FriendsAt(friends: List<app.kimono.watch.model.FriendHere>, modifier: Modifier = Modifier) {
    if (friends.isEmpty()) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val shown = friends.take(3)
        Box(Modifier.width(18.dp + 12.dp * (shown.size - 1)).size(Dp.Unspecified, 18.dp)) {
            shown.forEachIndexed { i, f ->
                PersonFace(f.person, f.username, 18.dp, Modifier.offset(x = 12.dp * i).border(1.5.dp, Night.bg, CircleShape))
            }
        }
        Text(hereText(friends), style = ui(12, FontWeight.Bold, Night.blush), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

internal fun hereText(friends: List<app.kimono.watch.model.FriendHere>): String {
    val first = friends.first().shown
    return when {
        friends.size == 1 && friends[0].now -> "$first is watching it now"
        friends.size == 1 -> "$first is here"
        friends.size == 2 -> "$first and ${friends[1].shown} are here"
        else -> "$first and ${friends.size - 1} others are here"
    }
}

/** A round face; watching now: a ring in Kimono's red around it and a dot. */
@Composable
fun RingFace(person: Person, size: Dp, now: NowWatching?, behind: androidx.compose.ui.graphics.Color = Night.bg) {
    /* Kimono's friend face (apps/compose shared ui/FriendNow.kt, the web's components/friend-now): watching, a moss ring and a small screen on its corner, the still and how far. */
    Box(Modifier.size(size)) {
        Box(Modifier.fillMaxSize().border(if (now != null) 2.dp else 0.dp, if (now != null) Night.moss else androidx.compose.ui.graphics.Color.Transparent, CircleShape).padding(size * 0.06f)) {
            PersonFace(person, person.username, size * 0.88f)
        }
        if (now != null) Box(
            Modifier.align(Alignment.BottomEnd).offset(x = size * .19f, y = size * .06f).size(size * .62f, size * .39f)
                .clip(RoundedCornerShape(5.dp)).background(behind).padding(2.dp).clip(RoundedCornerShape(4.dp)).background(androidx.compose.ui.graphics.Color(0xFF0D0B0A)),
        ) {
            app.kimono.watch.ui.Img(now.title.backdrop ?: now.title.poster, Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.BottomCenter).padding(start = 3.dp, end = 3.dp, bottom = 2.dp).fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp)).background(androidx.compose.ui.graphics.Color.White.copy(alpha = .3f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(now.progress.toFloat().coerceIn(0f, 1f)).background(androidx.compose.ui.graphics.Color.White))
            }
        }
    }
}

/**
 * Friends on Home, the way a game launcher shows them: a + to add friends,
 * then round faces with names, whoever's watching now first with a ring and
 * the title under them. A face opens [FriendCardDialog]. Always there, with
 * no friends yet too (the + and a line on what friends are for).
 */
@Composable
fun FriendsRow(go: Go, onAll: () -> Unit, modifier: Modifier = Modifier, tile: Dp = 76.dp) {
    val m = rememberFriends(go)
    val page = m.page
    val friends = page?.friends.orEmpty().filter { it.sharing }
    val live = friends.count { it.now != null }
    var picked by remember { mutableStateOf<String?>(null) }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Friends", style = ui(18, FontWeight.Bold))
            if (friends.isNotEmpty()) Text(if (live > 0) "  ($live watching)" else "  (${friends.size})", style = ui(16, color = Night.fg3))
            Spacer(Modifier.weight(1f))
            Text("See all", style = ui(14, color = Night.fg2), modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickableScaleClipped(RoundedCornerShape(8.dp), onAll).padding(horizontal = 8.dp, vertical = 4.dp))
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item("add") {
                Column(Modifier.width(tile + 8.dp).clip(RoundedCornerShape(12.dp)).clickableScaleClipped(RoundedCornerShape(12.dp), onAll).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(tile).padding(tile * 0.06f).border(2.dp, Night.line, CircleShape), contentAlignment = Alignment.Center) { I(Ic.add, 30.dp, Night.fg2) }
                    Text(if (friends.isEmpty()) "Add friends" else "Add", style = ui(13, FontWeight.Bold), maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                }
            }
            /* Still loading: where faces will be. None yet: what friends are for. */
            if (page == null) items(3, key = { "wait$it" }) {
                Column(Modifier.width(tile + 8.dp).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Skeleton(Modifier.size(tile).padding(tile * 0.06f), CircleShape)
                    Skeleton(Modifier.padding(top = 8.dp).size(44.dp, 12.dp))
                }
            }
            else if (friends.isEmpty()) item("none") {
                Column(Modifier.height(tile + 8.dp).widthIn(max = 230.dp).padding(start = 6.dp), verticalArrangement = Arrangement.Center) {
                    Text("See what friends are watching", style = ui(15, FontWeight.Bold))
                    Text("and watch together.", style = ui(14, color = Night.fg3), modifier = Modifier.padding(top = 2.dp))
                }
            }
            items(friends, key = { it.username }) { f ->
                Column(Modifier.width(tile + 8.dp).clip(RoundedCornerShape(12.dp)).clickableScaleClipped(RoundedCornerShape(12.dp), { picked = f.username }).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    RingFace(f.person, tile, f.now)
                    Text(f.shown.substringBefore(' '), style = ui(13, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    Text(f.now?.title?.name ?: f.recent.firstOrNull()?.let { ago(it.at) } ?: "", style = ui(11, if (f.now != null) FontWeight.Bold else FontWeight.Normal, if (f.now != null) Night.blush else Night.fg3),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    friends.firstOrNull { it.username == picked }?.let { f -> FriendCardDialog(f, m, go) { picked = null } }
}

/** A friend up close: what they're on (or last watched), Ask to join while they watch, and Open. */
@Composable
fun FriendCardDialog(f: Friend, m: FriendsModel, go: Go, onDismiss: () -> Unit) {
    val now = f.now
    val last = f.recent.firstOrNull()
    val title = now?.title ?: last?.title
    app.kimono.watch.ui.Dialog(onDismiss = onDismiss) {
        /* Their face and name open their list and ratings. */
        Row(Modifier.fillMaxWidth().clickableScaleClipped(RoundedCornerShape(10.dp), { onDismiss(); go.friend(f.person) }), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RingFace(f.person, 56.dp, null, Night.surface2)
            Column(Modifier.weight(1f)) {
                Text(f.shown, style = ui(18, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (now != null) "Watching now" else if (last != null) "Watched ${ago(last.at)}" else "Hasn't watched anything yet", style = ui(14, color = if (now != null) Night.fg else Night.fg3))
            }
        }
        if (title != null) Row(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Night.bg).clickableScaleClipped(RoundedCornerShape(10.dp), { onDismiss(); go.open(title) }),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(112.dp, 63.dp)) {
                app.kimono.watch.ui.Img(title.backdrop ?: title.poster, Modifier.fillMaxSize())
                ProgressLine((now?.progress ?: last?.progress ?: 0.0).toFloat(), Modifier.align(Alignment.BottomStart).fillMaxWidth())
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title.name, style = ui(15, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(now?.label ?: last?.label ?: if (last?.finished == true) "Finished" else "${(((now?.progress ?: last?.progress) ?: 0.0) * 100).toInt()}% in", style = ui(13, color = Night.fg2), maxLines = 1)
            }
        }
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (now != null) {
                val asking = m.askingOf(f)
                if (asking != null) PaperButton("Asking…", null, { m.cancelAsk(asking) }, Modifier.weight(1f), tonal = true)
                else PaperButton("Ask to join", Ic.people, { m.askToJoin(f) }, Modifier.weight(1f))
            }
            if (title != null) PaperButton("Open", Ic.info, { onDismiss(); go.open(title) }, Modifier.weight(1f), tonal = true)
        }
    }
}
