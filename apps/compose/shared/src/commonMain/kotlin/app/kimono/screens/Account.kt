@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.kimono.screens

import app.kimono.ui.aboveKeyboard
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import app.kimono.ui.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import app.kimono.ui.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import app.kimono.ui.clickable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.kimono.data.AccountProfile
import app.kimono.data.KimonoProblem
import app.kimono.data.Platform
import app.kimono.ui.readable
import app.kimono.data.Session
import app.kimono.data.SessionList
import app.kimono.theme.Kata
import app.kimono.ui.GroupLabel
import app.kimono.ui.GroupItem
import app.kimono.ui.KimonoGroup
import app.kimono.ui.KimonoTopBar
import app.kimono.ui.InkBlot
import app.kimono.ui.segmentColors
import app.kimono.ui.Portrait
import app.kimono.ui.Problem
import app.kimono.ui.Seal
import app.kimono.ui.SealTone
import app.kimono.ui.HoldMenu
import app.kimono.ui.HoldSeal
import app.kimono.ui.KimonoRefresh
import app.kimono.ui.MenuChoice
import app.kimono.ui.SwipeRow
import app.kimono.ui.kimonoIcon
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import app.kimono.ui.InkLoader

/** Uploads a 512×512 PNG as the signed-in person's picture. */
suspend fun Session.usePicture(png: ByteArray) {
    /* Bytes carry their type themselves; a bare ByteArray would go as octet-stream. */
    call("/api/v1/me/picture", HttpMethod.Put) { setBody(ByteArrayContent(png, ContentType.Image.PNG)) }
    refreshMe()
}

/**
 * You: your profile as friends see it (ProfileScreen), changed in place: the portrait's camera,
 * your name and bio where they stand. The gear opens Settings.
 */
@Composable
fun YouScreen(session: Session, platform: Platform, me: AccountProfile?, friends: app.kimono.data.Friends, open: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    if (me == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { InkLoader() }
        return
    }
    /* The photo picked, waiting in Kimono's cropper. */
    var cropping by remember { mutableStateOf<app.kimono.data.PickedPhoto?>(null) }
    val choose: () -> Unit = {
        problem = null
        scope.launch {
            try { cropping = platform.pickPhoto() ?: return@launch } catch (_: Exception) { problem = "That photo couldn't be opened." }
        }
    }
    cropping?.let { photo ->
        app.kimono.ui.PhotoCropDialog(photo, aspect = 1f, round = true, title = "Your picture", busy = busy, onDismiss = { cropping = null }) { x, y, w, h ->
            scope.launch {
                try {
                    busy = true
                    val png = platform.cropPhoto(photo, x, y, w, h, 512, 512, png = true) ?: throw IllegalStateException()
                    session.usePicture(png)
                    cropping = null
                } catch (p: KimonoProblem) { problem = p.message; cropping = null } catch (_: Exception) { problem = "Your picture could not be saved."; cropping = null }
                busy = false
            }
        }
    }
    val remove: () -> Unit = {
        problem = null
        scope.launch {
            try { busy = true; session.call("/api/v1/me/picture", HttpMethod.Delete); session.refreshMe() } catch (p: KimonoProblem) { problem = p.message }
            busy = false
        }
    }
    ProfileScreen(friends, me.username, still = platform.reduceMotion, open = open, own = OwnProfile(
        portrait = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                /* Long-press your picture for everything you can do with it. */
                HoldMenu(listOfNotNull(MenuChoice("Choose a photo", onClick = choose), if (me.picture != null) MenuChoice("Remove picture", danger = true, onClick = remove) else null), onClick = choose) {
                    Portrait(me.picture, me.name, me.username, 128.dp)
                    if (busy) Box(Modifier.size(128.dp), contentAlignment = Alignment.Center) { InkLoader() }
                    FilledIconButton(
                        onClick = choose,
                        shapes = IconButtonDefaults.shapes(),
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                        modifier = Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 2.dp).size(44.dp),
                    ) { Icon(kimonoIcon("camera"), "Change picture", modifier = Modifier.size(18.dp)) }
                }
                Problem(problem)
            }
        },
        rename = { name ->
            val body = buildJsonObject { put("name", name) }
            session.call("/api/v1/me", HttpMethod.Patch) { contentType(ContentType.Application.Json); setBody(Json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), body)) }
            session.refreshMe()
        },
        settings = { open("settings") },
        platform = platform,
    ))
}

/** Settings, off You's gear: signing in, Kimono Reader, the household's apps (for administrators), how it looks, signing out. */
@Composable
fun SettingsScreen(session: Session, platform: Platform, me: AccountProfile?, open: (String) -> Unit, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    val look by app.kimono.theme.Appearance.choice.collectAsState()
    Scaffold(containerColor = MaterialTheme.colorScheme.surface, topBar = { KimonoTopBar("Settings", onBack = back) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            GroupLabel("Sign-in")
            KimonoGroup(listOf(
                GroupItem("Email", detail = me?.email?.ifBlank { null }, icon = "person") { open("details") },
                GroupItem("Password", icon = "lock") { open("password") },
                GroupItem("Signed-in devices", icon = "phone") { open("devices") },
            ))
            GroupLabel("Privacy")
            InvisibleRow(session)
            /* Only Android tells of anything (a new version ready) itself. */
            if (platform.os == "android") {
                GroupLabel("Notifications")
                NotificationsRow(platform)
            }
            /* An iPhone's come from TestFlight instead, and they only repeat what Kimono says. */
            if (platform.os == "ios") {
                GroupLabel("TestFlight notifications")
                TestflightQuiet(session.server, platform)
            }
            GroupLabel("Devices")
            KimonoGroup(listOf(GroupItem("Set up Kimono Reader", icon = "book") { open("kimono-read") }))
            /* Administrators look after the household's apps from here, as under Admin on the website. */
            if (me?.role == "owner" || me?.role == "admin") {
                GroupLabel("Kimono")
                KimonoGroup(listOf(GroupItem("Manage apps", icon = "apps") { open("manage") }))
            }
            GroupLabel("Opening")
            OpenOnHomeRow(platform)
            GroupLabel("Appearance")
            Row(Modifier.readable(app.kimono.ui.Readable.Form).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                lookPages.forEach { (key, page) ->
                    app.kimono.ui.InkPageChoice(page.first, page.second, chosen = look == key, modifier = Modifier.weight(1f), onChoose = {
                        app.kimono.theme.Appearance.choice.value = key
                        scope.launch { platform.keep(app.kimono.theme.Appearance.KEY, key) }
                    })
                }
            }
            Spacer(Modifier.height(32.dp))
            KimonoGroup(listOf(GroupItem("Sign out", icon = "door", danger = true) { scope.launch { session.signOut() } }))
            /* Which Kimono this is, quietly at the foot: what to say when something's wrong. */
            val version = listOfNotNull(platform.version.takeIf { it.isNotBlank() }, platform.build.takeIf { it > 0 }?.let { "build $it" }).joinToString(" · ")
            if (version.isNotEmpty()) Text("Kimono $version", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
fun DetailsScreen(session: Session, me: AccountProfile?, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(me?.name ?: "") }
    var email by remember { mutableStateOf(me?.email ?: "") }
    var current by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val emailChanged = email.trim().lowercase() != (me?.email ?: "").trim().lowercase()
    val changed = name.trim() != (me?.name ?: "") || emailChanged
    Scaffold(containerColor = MaterialTheme.colorScheme.surface, topBar = {
        KimonoTopBar("Name and email", onBack = back) {
            Seal("Save", compact = true, busy = busy, enabled = changed && (!emailChanged || current.isNotEmpty()), onClick = {
                busy = true
                problem = null
                scope.launch {
                    try {
                        val body = buildJsonObject {
                            put("name", name)
                            put("email", email)
                            if (emailChanged) put("currentPassword", current)
                        }
                        session.call("/api/v1/me", HttpMethod.Patch) { contentType(ContentType.Application.Json); setBody(Json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), body)) }
                        session.refreshMe()
                        back()
                    } catch (p: KimonoProblem) { problem = p.message }
                    busy = false
                }
            })
        }
    }) { padding ->
        Column(Modifier.aboveKeyboard(padding).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, colors = kataFieldColors(), modifier = Modifier.fillMaxWidth(), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words, imeAction = androidx.compose.ui.text.input.ImeAction.Next))
            OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true, colors = kataFieldColors(), modifier = Modifier.fillMaxWidth(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Email, autoCorrectEnabled = false, imeAction = if (emailChanged) androidx.compose.ui.text.input.ImeAction.Next else androidx.compose.ui.text.input.ImeAction.Done), keyboardActions = app.kimono.ui.putAwayActions())
            if (emailChanged) OutlinedTextField(current, { current = it }, label = { Text("Current password") }, singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), colors = kataFieldColors(), modifier = Modifier.fillMaxWidth(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, imeAction = androidx.compose.ui.text.input.ImeAction.Done), keyboardActions = app.kimono.ui.putAwayActions())
            OutlinedTextField(me?.username ?: "", {}, label = { Text("Username") }, enabled = false, singleLine = true, colors = kataFieldColors(), modifier = Modifier.fillMaxWidth())
            Problem(problem)
        }
    }
}

private const val SESSIONS = "/api/v1/me/sessions"

@Composable
fun DevicesScreen(session: Session, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf(session.answers.peek(SESSIONS)?.let { runCatching { Json.decodeFromString(SessionList.serializer(), it) }.getOrNull() }) }
    var problem by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    suspend fun load() {
        try { list = session.decode(session.fetch(SESSIONS), SessionList.serializer()); problem = null } catch (p: KimonoProblem) { problem = p.message }
    }
    LaunchedEffect(Unit) { load() }
    Scaffold(containerColor = MaterialTheme.colorScheme.surface, topBar = { KimonoTopBar("Signed-in devices", onBack = back) }) { padding ->
        KimonoRefresh(refreshing, onRefresh = { scope.launch { refreshing = true; load(); refreshing = false } }, modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize()) {
                item { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Problem(problem) } }
                if (list == null && problem == null) item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { InkLoader() } }
                val sessions = list?.sessions ?: emptyList()
                itemsIndexed(sessions, key = { _, it -> it.id }) { index, item ->
                    val on = listOf(item.device, item.os).filter { it.isNotBlank() }.joinToString(", ")
                    val title = if (on.isEmpty()) item.browser else "${item.browser} on $on"
                    val shapes = ListItemDefaults.segmentedShapes(index, sessions.size)
                    val phone = Regex("iphone|ipad|android|mobile", RegexOption.IGNORE_CASE).containsMatchIn("${item.device} ${item.os}")
                    /* Swipe a device away to sign it out. */
                    SwipeRow("Sign out", onAction = {
                        try {
                            session.call("/api/v1/me/sessions/${item.id}", HttpMethod.Delete)
                            list = list?.copy(sessions = list!!.sessions.filter { it.id != item.id })
                            true
                        } catch (p: KimonoProblem) { problem = p.message; false }
                    }, modifier = Modifier.animateItem().padding(horizontal = 16.dp).padding(bottom = ListItemDefaults.SegmentedGap).clip(shapes.shape)) {
                        SegmentedListItem(
                            onClick = {},
                            shapes = shapes,
                            colors = segmentColors(),
                            leadingContent = {
                                InkBlot(item.id) {
                                    Icon(kimonoIcon(if (phone) "phone" else "laptop"), null, tint = Kata.plum, modifier = Modifier.size(20.dp))
                                }
                            },
                            supportingContent = { Text(listOfNotNull(item.place, item.ip).joinToString(" · ")) },
                        ) { Text(title, style = MaterialTheme.typography.bodyLarge) }
                    }
                }
                item {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Swipe a device left to sign it out.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        /* Signing everything out can't be undone, so it is held, not tapped. */
                        HoldSeal("Hold to sign out everywhere", onConfirm = {
                            scope.launch {
                                try { session.call("/api/v1/me/sessions", HttpMethod.Delete); session.signOut() } catch (p: KimonoProblem) { problem = p.message }
                            }
                        })
                    }
                }
            }
        }
    }
}

private val lookPages = linkedMapOf(
    "system" to ("As the phone" to listOf(app.kimono.ui.DayLook, app.kimono.ui.NightLook)),
    "light" to ("Light" to listOf(app.kimono.ui.DayLook)),
    "dark" to ("Dark" to listOf(app.kimono.ui.NightLook)),
)

/** Settings' Invisible: friends see your name and portrait, and no app shows them what you do. */
@Composable
private fun NotificationsRow(platform: Platform) {
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { on = platform.readKept(platform.notificationsKey) != "off" }
    fun set(next: Boolean) {
        on = next
        scope.launch { platform.keep(platform.notificationsKey, if (next) null else "off") }
    }
    SegmentedListItem(
        onClick = { on?.let { set(!it) } },
        shapes = ListItemDefaults.segmentedShapes(0, 1),
        colors = segmentColors(),
        /* As wide as a phone's list, centred on an iPad, like the groups around it (KimonoGroup). */
        modifier = Modifier.readable(app.kimono.ui.Readable.Form).padding(horizontal = 16.dp),
        leadingContent = { InkBlot("notifications") { Icon(kimonoIcon("bolt"), null, tint = Kata.plum, modifier = Modifier.size(20.dp)) } },
        supportingContent = { Text("When an update is ready") },
        trailingContent = { on?.let { now -> androidx.compose.material3.Switch(now, { set(it) }) } },
    ) { Text("Notifications", style = MaterialTheme.typography.bodyLarge) }
}

/** Open on Home: after Kimono has been closed, it starts on Home rather than where you were. Kept on this phone. */
@Composable
private fun OpenOnHomeRow(platform: Platform) {
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { on = platform.readKept(app.kimono.OpenOnHome.KEY) != "off" }
    SegmentedListItem(
        onClick = {},
        shapes = ListItemDefaults.segmentedShapes(0, 1),
        colors = segmentColors(),
        /* As wide as a phone's list, centred on an iPad, like the groups around it (KimonoGroup). */
        modifier = Modifier.readable(app.kimono.ui.Readable.Form).padding(horizontal = 16.dp),
        leadingContent = { InkBlot("open-on-home") { Icon(kimonoIcon("home"), null, tint = Kata.plum, modifier = Modifier.size(20.dp)) } },
        supportingContent = { Text("After Kimono has been closed, start on Home rather than where you were") },
        trailingContent = {
            on?.let { now ->
                androidx.compose.material3.Switch(now, { next ->
                    on = next
                    scope.launch { platform.keep(app.kimono.OpenOnHome.KEY, if (next) "on" else "off") }
                })
            }
        },
    ) { Text("Open on Home", style = MaterialTheme.typography.bodyLarge) }
}

@Composable
private fun InvisibleRow(session: Session) {
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf<Boolean?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        on = runCatching {
            val profile = Json.parseToJsonElement(session.fetch("/api/v1/profile")) as kotlinx.serialization.json.JsonObject
            ((profile["privacy"] as? kotlinx.serialization.json.JsonObject)?.get("invisible") as? kotlinx.serialization.json.JsonPrimitive)?.content == "true"
        }.getOrDefault(false)
    }
    SegmentedListItem(
        onClick = {},
        shapes = ListItemDefaults.segmentedShapes(0, 1),
        colors = segmentColors(),
        /* As wide as a phone's list, centred on an iPad, like the groups around it (KimonoGroup). */
        modifier = Modifier.readable(app.kimono.ui.Readable.Form).padding(horizontal = 16.dp),
        leadingContent = { InkBlot("invisible") { Icon(kimonoIcon("lock"), null, tint = Kata.plum, modifier = Modifier.size(20.dp)) } },
        supportingContent = { Text(problem ?: "Friends see your name and portrait") },
        trailingContent = {
            on?.let { now ->
                androidx.compose.material3.Switch(now, { next ->
                    on = next
                    scope.launch {
                        try {
                            session.call("/api/v1/profile", HttpMethod.Patch) { contentType(ContentType.Application.Json); setBody(buildJsonObject { put("invisible", next) }.toString()) }
                            problem = null
                        } catch (p: KimonoProblem) { on = now; problem = p.message }
                    }
                })
            }
        },
    ) { Text("Invisible", style = MaterialTheme.typography.bodyLarge) }
}
