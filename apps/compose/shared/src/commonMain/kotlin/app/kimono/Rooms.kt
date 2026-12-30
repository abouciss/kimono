@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.kimono

import app.kimono.ui.bottomChrome
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import androidx.compose.material3.Text
import app.kimono.ui.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import app.kimono.ui.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.kimono.data.AccountProfile
import app.kimono.data.LauncherApp
import app.kimono.screens.OutMark
import app.kimono.screens.PhoneAppHere
import app.kimono.screens.opensOutside
import app.kimono.ui.AppAccentTheme
import app.kimono.ui.InkBloom
import app.kimono.ui.KimonoBranch
import app.kimono.ui.Portrait
import app.kimono.ui.kimonoIcon

/*
 * 間 The bottom bar is the room you're in. Its middle is the app you're in,
 * its bloom (Kimono's branch on Kimono's own pages); either side are that
 * app's rooms; on Kimono's own pages, Home and You. Pressing the bloom
 * brings up every app, to go to another. Inside an app the bar wears its colour.
 */

/** A screen to open from outside the app (an update notification, say), taken up once signed in. */
object Opening { val route = kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }

/** The bar's Chats asks Kimono AI's chat screen to slide its drawer out; the ask waits for one to open. */
/** Kimono AI's chat screens: a new chat, a chat. */
val AiChatRoutes = setOf("code", "ai/new", "ai/new/{in}", "code/{id}")

object AiDrawerAsk { val open = kotlinx.coroutines.flow.MutableStateFlow(false) }

/** One place in the bar: a room to go to, or something to do. */
class Room(val route: String, val label: String, val icon: String, val action: Boolean = false) {
    /** Whether this room is the one you're in: Chats for any chat, Settings for either of its halves. */
    fun lit(here: String?) = here == route || (route == "ai/chats" && here in AiChatRoutes) || (route == "ai/memory" && here == "ai/connections")
}

class RoomApp(val id: String, val name: String, val accent: String?, val glyph: String?, val before: List<Room>, val after: List<Room> = emptyList()) {
    val rooms get() = before + after
}

/* Kimono's own pages: Home (what's happening), the flower (every app), You. */
private val kimono = RoomApp("kimono", "Kimono", null, null, listOf(Room("home", "Home", "home")))
private val drive = RoomApp("kimono-drive", "Drive", "#5f5596", "file", listOf(Room("drive", "Spaces", "folder")), listOf(Room("trash", "Trash", "trash")))
/* Kimono AI's bar: Chats (it slides the drawer out) left of the bloom; Settings (For you and Connections, a switch between them) right. */
private val code = RoomApp(app.kimono.data.Code.APP_ID, "Kimono AI", "#2c7783", "code", listOf(Room("ai/chats", "Chats", "chat", action = true)), listOf(Room("ai/memory", "Settings", "cog")))
private val vpn = RoomApp("kimono-vpn", "VPN", "#2f6b7a", "mesh", listOf(Room("vpn", "Devices", "phone"), Room("vpn/people", "People", "person")), listOf(Room("vpn/connect", "Connect", "link")))

/* Notes: Home (all notes) left of the bloom, what's shared with you right; search is in its header. */
private val notes = RoomApp(app.kimono.data.Notes.APP_ID, "Notes", "#b56d78", "notes", listOf(Room("notes", "Home", "home")), listOf(Room("notes-shared", "Shared with you", "people")))

/* Books: Home left of the bloom, your shelf right. Search is on Home, opened over it. */
private val books = RoomApp(app.kimono.data.Books.APP_ID, "Books", "#5b6b3f", "book", listOf(Room("books", "Home", "home")), listOf(Room("books/shelf", "Shelf", "book")))

/*
 * Music: Home left of the bloom, Search right; gilt, as Music sets it itself. You is in Home's header.
 * Everything opened in Music (an artist, an album, a playlist, You) keeps the bar, with no room lit.
 */
private val music = RoomApp(app.kimono.data.Music.APP_ID, "Music", app.kimono.data.Music.GOLD, "music", listOf(Room("music", "Home", "home")), listOf(Room("music/search", "Search", "search")))

/* Prayer: Today left of the bloom, the coming Days right. */
private val prayer = RoomApp(app.kimono.prayer.Prayers.APP_ID, "Times", app.kimono.prayer.Prayers.ACCENT, "crescent", listOf(Room("prayer", "Today", "moon")), listOf(Room("prayer/days", "Days", "lk-calendar")))

/** Which app's bar a screen shows, or null for a screen opened from a room (it has its own back). */
fun appOfRoom(route: String?): RoomApp? = when (route) {
    "home", "you" -> kimono
    "drive", "trash" -> drive
    "code", "ai/new", "ai/new/{in}", "code/{id}", "ai/connections", "ai/memory" -> code
    "vpn", "vpn/people", "vpn/connect" -> vpn
    "notes", "notes/{notebook}", "notes-shared" -> notes
    "books", "books/shelf" -> books
    "prayer", "prayer/days" -> prayer
    else -> if (route == "music" || route?.startsWith("music/") == true) music else null
}

/** A Music screen opened over Home or Search rather than one of its rooms: it slides in, as any screen opened from another does. */
fun opensOverRoom(route: String?) = route?.startsWith("music/") == true && route != "music/search"

/** An app's mark for its own header: its bloom, in the colour its launcher gives it. */
@Composable
fun AppMark(id: String, size: androidx.compose.ui.unit.Dp = 32.dp) {
    val room = listOf(kimono, drive, code, vpn, notes, books, music, prayer).firstOrNull { it.id == id }
    val accent = app.kimono.ui.LocalAppAccent.current ?: room?.accent
    if (accent == null) KimonoBranch(size) else InkBloom(id, accent, room?.glyph, size)
}

/** One slot of the bar: where it goes (or what it does), whether you're there, and how it looks. */
private class Slot(val label: String, val selected: Boolean, val room: Boolean, val onClick: () -> Unit, val content: @Composable (lit: Boolean) -> Unit)

@Composable
fun RoomBar(app: RoomApp, route: String?, launcherApp: LauncherApp?, me: AccountProfile?, go: (String) -> Unit, startTask: () -> Unit, openApps: () -> Unit) {
    val accent = if (app === music) app.accent else launcherApp?.accent ?: app.accent
    AppAccentTheme(accent) {
        val scheme = MaterialTheme.colorScheme
        val name = if (app.id == "kimono-code") app.name else launcherApp?.name ?: app.name
        fun roomSlot(room: Room) = Slot(room.label, room.lit(route), true, { if (room.action) startTask() else go(room.route) }) { lit ->
            Icon(kimonoIcon(room.icon), null, Modifier.size(24.dp), tint = if (lit) scheme.primary else scheme.onSurfaceVariant)
        }
        /* The bloom sits between the app's rooms as one more slot of the same width; You is Kimono's alone. */
        val slots = buildList {
            app.before.forEach { add(roomSlot(it)) }
            add(Slot("$name, every app", false, false, openApps) { if (accent == null) KimonoBranch(32.dp) else InkBloom(launcherApp?.id ?: app.id, accent, launcherApp?.glyph ?: app.glyph, 38.dp) })
            app.after.forEach { add(roomSlot(it)) }
            if (app === kimono) add(Slot("You", route == "you", true, { go("you") }) { lit ->
                Box(if (lit) Modifier.border(1.5.dp, scheme.primary, CircleShape).padding(2.dp) else Modifier) { Portrait(me?.picture, me?.name, me?.username, 26.dp) }
            })
        }
        val chosen = slots.indexOfFirst { it.selected }
        /*
         * The lit pill is one shape that slides from room to room. Held, it lifts and follows your
         * finger along the bar, each room it passes ticking under it; let go and you're in the room
         * it's over (or, over the bloom, every app). A plain tap goes straight there.
         */
        val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        var widthPx by remember { mutableStateOf(0f) }
        /*
         * The bloom keeps the middle of the bar whatever the app: it takes one unit there, and each
         * side's rooms share that side's half evenly, so two rooms on one side and one on the other
         * still meet the bloom in the centre (the lone one just wider).
         */
        val left = app.before.size
        val right = slots.size - left - 1
        val sideUnits = maxOf(left, right, 1)
        val unit = if (widthPx == 0f) 0f else widthPx / (1 + 2 * sideUnits)
        fun slotWidth(i: Int) = when { i < left -> unit * sideUnits / left; i == left -> unit; else -> unit * sideUnits / right }
        fun slotStart(i: Int) = when { i < left -> i * unit * sideUnits / left; i == left -> unit * sideUnits; else -> unit * (sideUnits + 1) + (i - left - 1) * unit * sideUnits / right }
        fun slotMid(i: Int) = slotStart(i) + slotWidth(i) / 2
        /* Where the pill's middle is, in px along the bar. */
        val centre = remember { androidx.compose.animation.core.Animatable(-1f) }
        var holding by remember { mutableStateOf(false) }
        var over by remember { mutableStateOf(-1) }
        val target = if (chosen >= 0) slotMid(chosen) else -1f
        androidx.compose.runtime.LaunchedEffect(target, unit) {
            if (holding || unit == 0f || target < 0f) return@LaunchedEffect
            if (centre.value < 0f) centre.snapTo(target)
            else centre.animateTo(target, androidx.compose.animation.core.spring(dampingRatio = .72f, stiffness = 420f))
        }
        val lift by androidx.compose.animation.core.animateFloatAsState(if (holding) 1f else 0f, androidx.compose.animation.core.spring(dampingRatio = .6f, stiffness = 500f))
        val shown by androidx.compose.animation.core.animateFloatAsState(if (chosen >= 0 || holding) 1f else 0f)
        /* The slot under x; a side with no rooms is bare paper. */
        fun slotAt(x: Float): Int {
            if (unit == 0f || slots.isEmpty()) return -1
            val i = slots.indices.firstOrNull { x < slotStart(it) + slotWidth(it) } ?: slots.lastIndex
            return if (x < slotStart(i)) -1 else i
        }
        /* The pill takes the width of the room it's on (or over, held). */
        val pillWidth by androidx.compose.animation.core.animateFloatAsState(
            (if (holding) over else chosen).takeIf { it >= 0 }?.let(::slotWidth) ?: unit,
            androidx.compose.animation.core.spring(dampingRatio = .8f, stiffness = 500f),
        )
        val current by androidx.compose.runtime.rememberUpdatedState(slots)
        /* Keyed on the slots and their width: a bar of another app (two rooms, not three) must not hit-test with the last one's sizes. */
        val gestures = Modifier.pointerInput(slots.size, left, unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var held = false
                /* Pressed on the lit pill itself, a slide takes it along at once: no hold needed to pick up what's already under your finger. */
                val onPill = slotAt(down.position.x).let { it >= 0 && it == current.indexOfFirst { s -> s.selected } }
                val up = try {
                    withTimeout(viewConfiguration.longPressTimeoutMillis) {
                        var lifted: androidx.compose.ui.input.pointer.PointerInputChange? = null
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) { lifted = change; break }
                            if (change.isConsumed) break
                            if (onPill && kotlin.math.abs(change.position.x - down.position.x) > viewConfiguration.touchSlop) { held = true; break }
                        }
                        lifted
                    }
                } catch (_: androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException) { held = true; null }
                if (!held) { if (up != null) { up.consume(); current.getOrNull(slotAt(up.position.x))?.onClick?.invoke() }; return@awaitEachGesture }
                /* Held (or slid off the lit pill): the pill comes to the finger and follows it. */
                holding = true
                haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                val lo = slotMid(0)
                val hi = slotMid(current.lastIndex).coerceAtLeast(lo)
                fun clamp(x: Float) = x.coerceIn(lo, hi)
                over = slotAt(down.position.x)
                scope.launch { centre.animateTo(clamp(down.position.x), androidx.compose.animation.core.spring(dampingRatio = .8f, stiffness = 900f)) }
                var lastX = down.position.x
                var lifted = false
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) { lifted = true; lastX = change.position.x; change.consume(); break }
                    change.consume()
                    lastX = change.position.x
                    scope.launch { centre.snapTo(clamp(lastX)) }
                    val now = slotAt(lastX)
                    if (now != over) { over = now; haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
                }
                holding = false
                val landed = if (lifted) current.getOrNull(slotAt(lastX)) else null
                over = -1
                /* Back to the room you're in (or on to the new one, once the route follows). */
                val back = current.indexOfFirst { it.selected }
                if (landed != null && !landed.selected) landed.onClick()
                if (landed == null || !landed.room || landed.selected) scope.launch {
                    if (back >= 0) centre.animateTo(slotMid(back), androidx.compose.animation.core.spring(dampingRatio = .72f, stiffness = 420f))
                }
            }
        }
        /*
         * A rounded bar floating over the hem, after Instagram's: inset from the sides, lifted off
         * the bottom on a soft shadow, icons alone. Paper, not glass: an opaque card with a hairline.
         */
        val shape = RoundedCornerShape(28.dp)
        val density = androidx.compose.ui.platform.LocalDensity.current
        Box(Modifier.fillMaxWidth().bottomChrome().padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.widthIn(max = 480.dp).fillMaxWidth()
                    .shadow(14.dp, shape, ambientColor = scheme.scrim.copy(alpha = .18f), spotColor = scheme.scrim.copy(alpha = .22f))
                    .background(scheme.surfaceContainerLowest, shape)
                    .border(0.5.dp, scheme.outlineVariant.copy(alpha = .6f), shape)
                    .height(60.dp).padding(horizontal = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(Modifier.fillMaxWidth().height(60.dp).onSizeChanged { widthPx = it.width.toFloat() }.then(gestures), contentAlignment = Alignment.CenterStart) {
                    /* The pill, under the icons. */
                    if (unit > 0f && centre.value >= 0f) {
                        val w = with(density) { pillWidth.toDp() }
                        Box(
                            Modifier.offset { androidx.compose.ui.unit.IntOffset((centre.value - pillWidth / 2).toInt(), 0) }
                                .width(w).height(44.dp)
                                .graphicsLayer { scaleX = 1f + .08f * lift; scaleY = 1f + .12f * lift; alpha = shown }
                                .shadow((6 * lift).dp, CircleShape, clip = false)
                                .background(if (lift > 0f) androidx.compose.ui.graphics.lerp(scheme.secondaryContainer, scheme.primaryContainer, lift) else scheme.secondaryContainer, CircleShape),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (left == 0) Spacer(Modifier.weight(sideUnits.toFloat()))
                        slots.forEachIndexed { i, slot ->
                            val lit = if (holding) i == over else slot.selected
                            val share = when { i < left -> sideUnits.toFloat() / left; i == left -> 1f; else -> sideUnits.toFloat() / right }
                            Box(
                                Modifier.weight(share).height(48.dp).semantics(mergeDescendants = true) {
                                    contentDescription = slot.label
                                    if (slot.room) { role = Role.Tab; selected = slot.selected }
                                    onClick { slot.onClick(); true }
                                },
                                contentAlignment = Alignment.Center,
                            ) { slot.content(lit) }
                        }
                        if (right == 0) Spacer(Modifier.weight(sideUnits.toFloat()))
                    }
                }
            }
        }
    }
}

/**
 * The rail down the left edge of a wide window (an iPad, either way up), the same whichever
 * app you're in: the bloom at the top brings up every app, then Home and Kimono's suite
 * ([apps]), and You at the foot. The app you're in is lit, its own rooms (Kimono AI's
 * Chats, Drive's Trash, Music's Search) gathered under it. A bar across the bottom of a
 * tablet puts every room a long reach from where the thumbs rest; a rail keeps them beside
 * the content and gives the screen its height back.
 */
@Composable
fun RoomRail(
    app: RoomApp, route: String?, launcherApp: LauncherApp?, me: AccountProfile?, go: (String) -> Unit, startTask: () -> Unit, openApps: () -> Unit,
    apps: List<LauncherApp> = emptyList(), openApp: (LauncherApp) -> Unit = {},
    here: (LauncherApp) -> PhoneAppHere? = { null },
) {
    val accent = if (app === music) app.accent else launcherApp?.accent ?: app.accent
    AppAccentTheme(accent) {
        val colors = NavigationRailItemDefaults.colors(
            indicatorColor = MaterialTheme.colorScheme.secondaryContainer, selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.onSurface, unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant, unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        /* Inside an app the rail is its icons alone, so the app has the room; a name shows on a hover, a press, or for the app you're in. */
        val iconsOnly = app !== kimono
        @Composable fun item(
            selected: Boolean, onClick: () -> Unit, name: String, modifier: Modifier = Modifier, keepName: Boolean = false, icon: @Composable () -> Unit,
        ) {
            val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val hovered by touch.collectIsHoveredAsState()
            val pressed by touch.collectIsPressedAsState()
            val named = !iconsOnly || selected || keepName
            NavigationRailItem(
                selected = selected, onClick = onClick, colors = colors, interactionSource = touch, alwaysShowLabel = named,
                icon = { Box(contentAlignment = Alignment.Center) { icon(); if (!named && (hovered || pressed)) RailTip(name) } },
                label = { Text(name, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                modifier = modifier.widthIn(max = 96.dp).hoverable(touch),
            )
        }
        NavigationRail(
            containerColor = MaterialTheme.colorScheme.surface,
            modifier = Modifier.widthIn(min = 96.dp),
            header = {
                Column(
                    Modifier.padding(top = 10.dp, bottom = 14.dp).width(92.dp).clip(RoundedCornerShape(26.dp)).clickable(onClickLabel = "Every app", onClick = openApps).padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (accent == null) KimonoBranch(40.dp) else InkBloom(launcherApp?.id ?: app.id, accent, launcherApp?.glyph ?: app.glyph, 48.dp)
                    Text(if (app.id == "kimono-code") app.name else launcherApp?.name ?: app.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                }
            },
        ) {
            /* The app you're in stays on the rail even when it isn't one of the suite (VPN, say). */
            val listed = if (app !== kimono && launcherApp != null && apps.none { it.id == app.id }) apps + launcherApp else apps
            /* Tapping the app you're in again folds its rooms away (and back); another app opens with them showing. */
            var folded by remember(app.id) { mutableStateOf(false) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                item(route == "home", { go("home") }, "Home") { Icon(kimonoIcon("home"), null, Modifier.size(26.dp)) }
                listed.forEach { a ->
                    val inside = app !== kimono && a.id == app.id
                    /* Lit for the app you're in; its rooms below say where in it. The app you're in keeps its name. */
                    item(
                        inside && (folded || app.rooms.none { it.route == route && !it.action }),
                        { if (inside && app.rooms.isNotEmpty()) folded = !folded else openApp(a) },
                        if (a.id == "kimono-code") "Kimono AI" else a.name,
                        keepName = inside,
                    ) {
                        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                            InkBloom(a.id, a.accent, a.glyph, 32.dp)
                            /* An app without one of Kimono's glyphs wears its own icon in the heart, as on its tile. */
                            if (a.glyph == null && a.icon != null) AsyncImage(model = a.icon, contentDescription = null, modifier = Modifier.size(32.dp * .3f))
                            /* It leaves Kimono: its website, or a phone app of its own. */
                            if (opensOutside(a, here(a))) OutMark(14.dp, Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-3).dp))
                        }
                    }
                    if (inside && app.rooms.isNotEmpty() && !folded) Column(
                        Modifier.padding(vertical = 2.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        app.rooms.forEach { room ->
                            NavigationRailItem(
                                selected = room.lit(route), onClick = { if (room.action) startTask() else go(room.route) },
                                icon = { Icon(kimonoIcon(room.icon), null) }, label = { Text(room.label, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }, colors = colors,
                            )
                        }
                    }
                }
            }
            /* You, at the foot whichever app you're in: your profile and settings a tap away. */
            item(route == "you", { go("you") }, "You", Modifier.padding(bottom = 14.dp)) { Portrait(me?.picture, me?.name, me?.username, 28.dp) }
        }
    }
}

/** An app's name in a small tag beside its icon on the rail, while a pointer rests on it or a finger holds it. */
@Composable
private fun RailTip(name: String) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.ui.window.Popup(
        alignment = Alignment.CenterStart,
        offset = androidx.compose.ui.unit.IntOffset(with(density) { 44.dp.roundToPx() }, 0),
    ) {
        androidx.compose.material3.Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.inverseSurface, shadowElevation = 4.dp) {
            Text(name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.inverseOnSurface, maxLines = 1, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
}
