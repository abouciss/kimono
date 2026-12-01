@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package app.kimono.screens

import app.kimono.ui.aboveKeyboard
import app.kimono.ui.isLiveNow
import app.kimono.ui.onNow
import app.kimono.data.Book

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import app.kimono.ui.AppAccentTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kimono.data.FriendPerson
import app.kimono.data.Friends
import app.kimono.data.FriendsList
import app.kimono.data.KimonoProblem
import app.kimono.data.KimonoProfile
import app.kimono.data.Recommendation
import app.kimono.data.ShareItem
import app.kimono.theme.Kata
import app.kimono.theme.plumInk
import app.kimono.ui.GroupLabel
import app.kimono.ui.HoldMenu
import app.kimono.ui.InkBlot
import app.kimono.ui.InkConfirm
import app.kimono.ui.InkDialog
import app.kimono.ui.InkLoader
import app.kimono.ui.KimonoRefresh
import app.kimono.ui.KimonoTopBar
import app.kimono.ui.MenuChoice
import app.kimono.ui.Portrait
import app.kimono.ui.Problem
import app.kimono.ui.Seal
import app.kimono.ui.SealTone
import app.kimono.ui.clickable
import app.kimono.ui.kimonoIcon
import app.kimono.ui.segmentColors
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * 友 Friends, profiles and recommendations (apps/portal/src/lib/friends has
 * the rules); the website's You › Friends has the same pages.
 */

private fun FriendPerson.first() = (name.ifBlank { username }).substringBefore(' ')

/** Rows of people, as a grouped list: a portrait, a name, a line under it, and what you can do. */
@Composable
private fun PeopleGroup(people: List<FriendPerson>, detail: (FriendPerson) -> String?, onOpen: ((FriendPerson) -> Unit)? = null, now: Map<String, app.kimono.data.FriendActivity> = emptyMap(), server: String? = null, trailing: (@Composable (FriendPerson) -> Unit)? = null) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        people.forEachIndexed { index, p ->
            SegmentedListItem(
                onClick = { onOpen?.invoke(p) },
                shapes = ListItemDefaults.segmentedShapes(index, people.size),
                colors = segmentColors(),
                leadingContent = { app.kimono.ui.FriendFace(p.picture, p.name, p.username, 44.dp, now[p.username]?.onNow(server), behind = MaterialTheme.colorScheme.surfaceContainer) },
                supportingContent = now[p.username]?.let { a -> { app.kimono.ui.NowLine(a.title) } } ?: detail(p)?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                trailingContent = trailing?.let { { it(p) } } ?: if (onOpen != null) ({ Icon(kimonoIcon("go"), null, modifier = Modifier.size(18.dp)) }) else null,
            ) { Text(p.name.ifBlank { p.username }, style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

/** A title's cover, or its first letter in Mincho when it has none. */
@Composable
private fun Cover(item: ShareItem, modifier: Modifier = Modifier, tinted: Boolean = false) {
    val wash = if (tinted) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    Box(modifier.aspectRatio(2f / 3f).clip(RoundedCornerShape(16.dp)).background(wash), contentAlignment = Alignment.Center) {
        if (item.cover != null) AsyncImage(model = item.cover, contentDescription = item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Text(item.title.take(1), style = MaterialTheme.typography.headlineMedium, color = if (tinted) MaterialTheme.colorScheme.onSecondaryContainer else Kata.plum)
    }
}

private fun ShareItem.asBook() = Book(key = itemId, title = title, authors = subtitle?.substringBefore(" · ")?.trim()?.takeIf { it.isNotEmpty() }?.let { listOf(it) } ?: emptyList(), cover = cover)

/** How they rated it, as a mark on the cover's lower corner: loved, liked or didn't like. */
@Composable
private fun RatingMark(rating: String, modifier: Modifier = Modifier) {
    val (icon, said) = when (rating) { "love" -> "heart" to "Loved"; "up" -> "thumb-up" to "Liked"; "down" -> "thumb-down" to "Didn't like"; else -> return }
    val scheme = MaterialTheme.colorScheme
    val (bg, ink) = if (rating == "down") scheme.surfaceContainerHighest to scheme.onSurfaceVariant else scheme.primary to scheme.onPrimary
    Box(
        modifier.size(30.dp).clip(CircleShape).background(scheme.surface).padding(2.dp).clip(CircleShape).background(bg).semantics { contentDescription = said },
        contentAlignment = Alignment.Center,
    ) { Icon(kimonoIcon(icon), null, tint = ink, modifier = Modifier.size(16.dp)) }
}

/** A shelf of covers that scrolls sideways; each can say more under it. */
@Composable
internal fun <T> Shelf(items: List<T>, key: (T) -> String, item: (T) -> ShareItem, menu: (T) -> List<MenuChoice>, drop: ((T) -> Unit)? = null, tinted: Boolean = false, under: @Composable (T) -> Unit = {}) {
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(items, key = key) { entry ->
            val shown = item(entry)
            Column(Modifier.width(120.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box {
                    HoldMenu(menu(entry), onClick = { menu(entry).firstOrNull()?.onClick?.invoke() }) {
                        /* A book stands as Books draws it, in 3D, with a cloth binding when there's no cover. */
                        if (shown.app == "books") Book3D(shown.asBook(), 104.dp, Modifier.padding(top = 4.dp, bottom = 10.dp))
                        else Cover(shown, Modifier.fillMaxWidth(), tinted)
                    }
                    shown.rating?.let { RatingMark(it, Modifier.align(Alignment.BottomEnd).padding(6.dp)) }
                    /* On your own profile: one tap takes it off the row. */
                    if (drop != null) Box(
                        Modifier.align(Alignment.TopEnd).padding(6.dp).size(34.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .92f))
                            .clickable { drop(entry) }.semantics { contentDescription = "Take ${shown.title} off" },
                        contentAlignment = Alignment.Center,
                    ) { Icon(kimonoIcon("close"), null, tint = plumInk, modifier = Modifier.size(18.dp)) }
                }
                Text(shown.title, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                shown.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                under(entry)
            }
        }
    }
}

@Composable
fun FriendsScreen(friends: Friends, open: (String) -> Unit, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf(friends.known()) }
    var received by remember { mutableStateOf<List<Recommendation>>(emptyList()) }
    var problem by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<FriendPerson>>(emptyList()) }
    var recommending by remember { mutableStateOf<ShareItem?>(null) }
    /* Whoever's on something right now, by username: their face shows it (ui/FriendNow). */
    var on by remember { mutableStateOf(friends.knownActivity().orEmpty().filter { it.isLiveNow() }.associateBy { it.from.username }) }
    suspend fun load() {
        try { list = friends.list(); received = friends.recommendations().received; problem = null } catch (p: KimonoProblem) { problem = p.message }
        runCatching { friends.activity() }.getOrNull()?.let { all -> on = all.filter { it.isLiveNow() }.reversed().associateBy { it.from.username } }
    }
    LaunchedEffect(Unit) { load() }
    LaunchedEffect(typed) {
        if (typed.trim().length < 2) { found = emptyList(); return@LaunchedEffect }
        delay(200)
        found = runCatching { friends.find(typed) }.getOrDefault(emptyList())
    }
    fun change(type: String, username: String) = scope.launch {
        try { friends.change(type, username); if (type == "ask") typed = ""; load() } catch (p: KimonoProblem) { problem = p.message }
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.surface, topBar = { KimonoTopBar("Friends", onBack = back) }) { padding ->
        KimonoRefresh(refreshing, onRefresh = { scope.launch { refreshing = true; load(); refreshing = false } }, modifier = Modifier.aboveKeyboard(padding).fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Box(Modifier.padding(horizontal = 16.dp)) { Problem(problem) }
                val now: FriendsList? = list
                /* Finding someone to add is at the top, its results right under it, clear of the keyboard. */
                OutlinedTextField(
                    typed, { typed = it }, placeholder = { Text("Add a friend by name") }, singleLine = true, colors = kataFieldColors(),
                    leadingIcon = { Icon(kimonoIcon("search"), null, modifier = Modifier.size(20.dp)) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false, imeAction = androidx.compose.ui.text.input.ImeAction.Search), keyboardActions = app.kimono.ui.putAwayActions(),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 8.dp),
                )
                val asking = now?.asking ?: emptyList()
                if (typed.trim().length >= 2 && found.isNotEmpty()) PeopleGroup(found, { "@${it.username}" }) { p -> Seal("Ask", compact = true, onClick = { change("ask", p.username) }) }
                if (asking.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    PeopleGroup(asking, { "Asked" }) { p -> Seal("Take back", compact = true, tone = SealTone.Quiet, onClick = { change("remove", p.username) }) }
                }
                if (now == null && problem == null) Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { InkLoader() }
                if (now != null && now.asked.isNotEmpty()) {
                    GroupLabel("Asked to be friends")
                    PeopleGroup(now.asked, { "@${it.username}" }) { p ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Seal("Not now", compact = true, tone = SealTone.Quiet, onClick = { change("no", p.username) })
                            Seal("Accept", compact = true, onClick = { change("yes", p.username) })
                        }
                    }
                }
                if (received.isNotEmpty()) {
                    GroupLabel("For you")
                    Shelf(received, { it.id }, { it.item }, { r ->
                        listOf(
                            MenuChoice("Recommend to others") { recommending = r.item },
                            MenuChoice("Put away") { scope.launch { runCatching { friends.drop(r.id) }; received = received.filter { it.id != r.id } } },
                        )
                    }) { r ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Portrait(r.from.picture, r.from.name, r.from.username, 20.dp)
                            Text(r.from.first(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (!r.seen) Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                        }
                        r.note?.let { Text("“$it”", style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                    }
                }
                GroupLabel("Your friends")
                if (now != null) {
                    if (now.friends.isEmpty()) Text("No friends yet.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 28.dp))
                    else PeopleGroup(now.friends, { it.bio.ifBlank { "@${it.username}" } }, onOpen = { open("people/${it.username}") }, now = on, server = friends.server)
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
    recommending?.let { item -> RecommendDialog(friends, item, onDismiss = { recommending = null }) }
}

/** What you took off your profile, each with the row it came off; Put back returns it there. */
@Composable
internal fun OffDialog(friends: Friends, off: List<app.kimono.data.OffProfile>, onDismiss: () -> Unit, onBack: (List<app.kimono.data.OffProfile>) -> Unit) {
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    InkDialog(title = "Taken off", icon = "eye", onDismiss = onDismiss, actions = { Seal("Done", compact = true, onClick = onDismiss) }) {
        off.forEach { o ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Cover(o.item, Modifier.width(40.dp))
                Column(Modifier.weight(1f)) {
                    Text(o.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${o.appName} · ${o.rowTitle}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                Seal("Put back", compact = true, tone = SealTone.Quiet, onClick = {
                    scope.launch { try { onBack(friends.putBack(o)); problem = null } catch (e: KimonoProblem) { problem = e.message } }
                })
            }
        }
        Problem(problem)
    }
}

/** Recommend a title: to friends (picked by their portraits), or onto your profile, with a note if you like. */
@Composable
fun RecommendDialog(friends: Friends, item: ShareItem, onDismiss: () -> Unit, onSent: (String) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var people by remember { mutableStateOf(friends.known()?.friends) }
    var to by remember { mutableStateOf(setOf<String>()) }
    var onProfile by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { runCatching { people = friends.list().friends } }
    InkDialog(title = "Recommend", icon = "send", onDismiss = onDismiss, actions = {
        Seal("Cancel", compact = true, tone = SealTone.Quiet, onClick = onDismiss)
        Seal("Send", compact = true, busy = busy, enabled = to.isNotEmpty() || onProfile, onClick = {
            busy = true; problem = null
            scope.launch {
                try {
                    if (to.isNotEmpty()) friends.recommend(item, to.toList(), note)
                    if (onProfile) friends.recommend(item, emptyList(), note)
                    val names = people.orEmpty().filter { it.username in to }.map { it.first() }
                    onSent(if (names.isEmpty()) "On your profile" else if (names.size > 2) "Sent to ${names.size} friends" else "Sent to ${names.joinToString(" and ")}")
                    onDismiss()
                } catch (p: KimonoProblem) { problem = p.message }
                busy = false
            }
        })
    }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Cover(item, Modifier.width(52.dp))
            Column {
                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                item.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Spacer(Modifier.height(16.dp))
        val shown = people
        when {
            shown == null -> Box(Modifier.fillMaxWidth().heightIn(min = 84.dp), contentAlignment = Alignment.Center) { InkLoader(size = 32.dp) }
            shown.isEmpty() -> Text("No friends yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                shown.forEach { f ->
                    val picked = f.username in to
                    Column(
                        Modifier.width(72.dp).clip(RoundedCornerShape(if (picked) 22.dp else 18.dp))
                            .background(if (picked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                            .clickable(onClickLabel = f.name) { to = if (picked) to - f.username else to + f.username }.padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box {
                            Portrait(f.picture, f.name, f.username, 52.dp)
                            if (picked) Box(Modifier.align(Alignment.TopEnd).size(20.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                                Icon(kimonoIcon("check"), null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(13.dp))
                            }
                        }
                        Text(f.first(), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("On my profile", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(onProfile, { onProfile = it })
        }
        OutlinedTextField(note, { if (it.length <= 500) note = it }, label = { Text("Note") }, minLines = 2, maxLines = 4, colors = kataFieldColors(), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        Problem(problem)
    }
}
