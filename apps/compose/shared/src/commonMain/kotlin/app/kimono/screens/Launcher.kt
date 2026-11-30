@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.kimono.screens

import app.kimono.ui.InkDialog
import app.kimono.ui.InkConfirm
import app.kimono.ui.InkTitle
import app.kimono.ui.InkSheet
import app.kimono.ui.InkMenuItem
import app.kimono.ui.InkMenu
import androidx.compose.foundation.background
import app.kimono.ui.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.kimono.data.Drive
import app.kimono.data.KimonoProblem
import app.kimono.data.LauncherApp
import app.kimono.theme.Kata
import app.kimono.ui.InkBloom
import app.kimono.ui.InkLoader
import app.kimono.ui.KimonoRefresh
import app.kimono.ui.KimonoTopBar
import app.kimono.ui.KimonoBranch
import app.kimono.ui.Problem
import app.kimono.ui.kimonoIcon
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/** [apps] as My apps lists them, in its order; before the server has said (an older Kimono), every app. */
internal fun myAppsOf(apps: List<LauncherApp>, mine: List<String>?): List<LauncherApp> =
    mine?.mapNotNull { id -> apps.firstOrNull { it.id == id } } ?: apps

/**
 * 庫 My apps, as the website's rail lists them: its bloom, its name and what
 * it's for. Hold one and drag it to move it; the order is saved for the
 * website too. Every app is on Home. With [home], Kimono itself comes first,
 * always, to go back to Home from any app.
 */
@Composable
fun LauncherScreen(
    drive: Drive, here: (LauncherApp) -> PhoneAppHere = { PhoneAppHere(null, null, null) },
    /* What sits above the apps, scrolling with them. */
    header: @Composable () -> Unit = { KimonoTopBar("Apps") },
    home: (() -> Unit)? = null,
    open: (LauncherApp) -> Unit,
) {
    val apps by drive.launcher.collectAsState()
    val mine by drive.myApps.collectAsState()
    var problem by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val grid = rememberLazyGridState()
    suspend fun load() { try { drive.otherApps(); problem = null } catch (p: KimonoProblem) { problem = p.message } }
    LaunchedEffect(Unit) { if (drive.launcher.value == null) drive.knownApps(); load() }

    /* While a tile is held: the list as it is being rearranged, which tile, and how far it has moved. */
    var moving by remember { mutableStateOf<List<LauncherApp>?>(null) }
    var held by remember { mutableStateOf<String?>(null) }
    var drift by remember { mutableStateOf(Offset.Zero) }
    val shown = moving ?: apps?.let { myAppsOf(it, mine) }

    KimonoRefresh(refreshing, { scope.launch { refreshing = true; load(); refreshing = false } }, Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            /* Two tiles across on a phone; on an iPad as many tile-sized columns as fit. */
            app.kimono.ui.AdaptiveAtLeast(168.dp),
            state = grid,
            modifier = Modifier.fillMaxSize().pointerInput(shown != null) {
                if (shown == null) return@pointerInput
                fun tileAt(point: Offset, except: String? = null) = grid.layoutInfo.visibleItemsInfo.firstOrNull { item ->
                    val key = item.key as? String ?: return@firstOrNull false
                    key.startsWith("app:") && key != except &&
                        point.x >= item.offset.x && point.x < item.offset.x + item.size.width && point.y >= item.offset.y && point.y < item.offset.y + item.size.height
                }
                /* Watched ahead of the tiles (the first pass), so a held tile is picked up even though tiles take taps. */
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val letGo = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull true
                            if (!change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull true
                        }
                        @Suppress("UNREACHABLE_CODE") true
                    }
                    if (letGo != null) return@awaitEachGesture
                    val hit = tileAt(down.position) ?: return@awaitEachGesture
                    val id = (hit.key as String).removePrefix("app:")
                    moving = myAppsOf(drive.launcher.value.orEmpty(), drive.myApps.value)
                    held = id
                    drift = Offset.Zero
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        val amount = change.positionChange()
                        change.consume()
                        if (!change.pressed) break
                        drift += amount
                        val mine = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "app:$id" } ?: continue
                        val centre = Offset(mine.offset.x + mine.size.width / 2f + drift.x, mine.offset.y + mine.size.height / 2f + drift.y)
                        val over = tileAt(centre, except = "app:$id") ?: continue
                        val list = moving ?: break
                        val from = list.indexOfFirst { it.id == id }
                        val to = list.indexOfFirst { "app:${it.id}" == over.key }
                        if (from < 0 || to < 0) continue
                        moving = list.toMutableList().apply { add(to, removeAt(from)) }
                        /* The tile now sits where the other one was: keep it under the finger. */
                        drift -= Offset((over.offset.x - mine.offset.x).toFloat(), (over.offset.y - mine.offset.y).toFloat())
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    moving?.let { done ->
                        val all = drive.launcher.value.orEmpty().map { it.id }.toSet()
                        /* Apps this phone can't open right now keep their place at the end. */
                        val kept = drive.myApps.value.orEmpty().filter { it !in all }
                        scope.launch { runCatching { drive.setMyApps(done.map { it.id } + kept) } }
                    }
                    moving = null; held = null; drift = Offset.Zero
                }
            },
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "header") { header() }
            when {
                shown == null && problem == null -> item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { InkLoader() } }
                shown == null -> item(span = { GridItemSpan(maxLineSpan) }) { Problem(problem) }
                else -> {
                if (home != null) item(key = "home") { HomeTile(onClick = home) }
                if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("Pin apps on Home to keep them here.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                }
                items(shown, key = { "app:" + it.id }) { app ->
                    val tileShape = MaterialTheme.shapes.extraLarge
                    val lifted = held == app.id
                    AppTile(
                        app, here(app),
                        modifier = if (lifted) Modifier.zIndex(1f).graphicsLayer { translationX = drift.x; translationY = drift.y; scaleX = 1.05f; scaleY = 1.05f; shadowElevation = 12f; shape = tileShape; clip = false }
                        else Modifier.animateItem(),
                    ) { open(app) }
                }
                }
            }
        }
    }
}

/** Kimono itself, first among the apps: its branch, and the way back Home. */
@Composable
private fun HomeTile(onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(58.dp), contentAlignment = Alignment.Center) { KimonoBranch(50.dp) }
        Column {
            Text("Kimono", style = MaterialTheme.typography.titleLarge, maxLines = 1)
            Spacer(Modifier.height(2.dp))
            Text("Home", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** The apps Kimono opens on screens of its own (App.kt openApp); every other one leaves Kimono. */
val opensInside = setOf("kimono-drive", app.kimono.data.Code.APP_ID, "kimono-vpn", app.kimono.data.Notes.APP_ID, app.kimono.data.Books.APP_ID, app.kimono.data.Music.APP_ID, app.kimono.prayer.Prayers.APP_ID)

/**
 * Whether tapping [app] leaves Kimono: its website or another phone app. A
 * phone app that isn't here yet, or has an update waiting, opens its page in
 * Kimono instead, so it doesn't count.
 */
fun opensOutside(app: LauncherApp, here: PhoneAppHere?): Boolean = when {
    app.id in opensInside -> false
    app.phoneApp != null -> here?.installed == true && here.update == null
    else -> true
}

/** The small arrow on an app that opens outside Kimono, at its bloom's corner. */
@Composable
internal fun OutMark(size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(size * .2f),
        contentAlignment = Alignment.Center,
    ) { Icon(kimonoIcon("out"), "Opens outside Kimono", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxSize()) }
}

/** One app: its bloom, its name, one line; and whether it's on this phone, needs updating, or opens in the browser. */
@Composable
internal fun AppTile(app: LauncherApp, here: PhoneAppHere, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(58.dp), contentAlignment = Alignment.Center) {
                InkBloom(app.id, app.accent, app.glyph, 58.dp)
                /* An app without one of Kimono's glyphs wears its own icon in the heart, as on the website. */
                if (app.glyph == null && app.icon != null) AsyncImage(model = app.icon, contentDescription = null, modifier = Modifier.size(58.dp * .3f))
            }
            Spacer(Modifier.weight(1f))
            when {
                here.update != null -> Text("Update", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                here.installed == false -> Text("Not installed", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                here.installed == true -> Text("Installed", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                opensOutside(app, here) -> Icon(kimonoIcon("out"), if (app.phoneApp != null) "Opens its own app" else "Opens in the browser", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            }
        }
        Column {
            Text(app.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(app.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** My apps, risen from the flower in the middle of the bar: pick one to go there. */
@Composable
fun AppsSheet(drive: Drive, here: (LauncherApp) -> PhoneAppHere, onDismiss: () -> Unit, home: () -> Unit, open: (LauncherApp) -> Unit) {
    InkSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), wash = false, containerColor = MaterialTheme.colorScheme.surface) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(.9f)) { LauncherScreen(drive, here, header = { KimonoTopBar("My apps") }, home = home, open = open) }
    }
}

/**
 * Kimono's own suite, in the order the iPad's rail and its Apps card list it. Ids as the server's
 * app definitions name them (Photos is Immich). Only the ones this household has are shown.
 */
internal val suiteIds = listOf(app.kimono.data.Code.APP_ID, "kimono-drive", "immich", app.kimono.data.Music.APP_ID, "kimono-watch", app.kimono.data.Books.APP_ID, app.kimono.data.Notes.APP_ID)

/** The suite's apps among [apps], in [suiteIds]' order. */
internal fun suiteOf(apps: List<LauncherApp>): List<LauncherApp> = suiteIds.mapNotNull { id -> apps.firstOrNull { it.id == id } }

/**
 * 庫 Every app as a card in the middle of the screen, where the bloom brings it up: Home, then
 * Kimono's suite, then whatever else the household has, three across, scrolling. On a narrow
 * window (a phone, Split View, Slide Over) the tiles are a bloom and a name, so three still fit.
 */
@Composable
fun AppsDialog(drive: Drive, here: (LauncherApp) -> PhoneAppHere, onDismiss: () -> Unit, home: () -> Unit, open: (LauncherApp) -> Unit) {
    val apps by drive.launcher.collectAsState()
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { if (drive.launcher.value == null) drive.knownApps(); try { drive.otherApps(); problem = null } catch (p: KimonoProblem) { problem = p.message } }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        /* A tap anywhere around the card closes it, as a tap on the dimmed screen should; the card itself keeps its taps. */
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier.fillMaxSize().clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClickLabel = "Close", onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            val narrow = maxWidth < 600.dp
            app.kimono.ui.Surface(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(32.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.padding(if (narrow) 16.dp else 32.dp).widthIn(max = 760.dp).fillMaxWidth().fillMaxHeight(.8f),
            ) {
                val all = apps
                val suite = all?.let { suiteOf(it) }.orEmpty()
                val others = all.orEmpty().filter { it.id !in suiteIds }
                @Composable fun tile(a: LauncherApp) = if (narrow) AppIconTile(a, opensOutside(a, here(a))) { open(a) } else AppTile(a, here(a)) { open(a) }
                /* Three across, whatever the card's width: tidier than as many as fit; the rest scroll. */
                LazyVerticalGrid(
                    androidx.compose.foundation.lazy.grid.GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = if (narrow) PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 20.dp) else PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (narrow) 6.dp else 10.dp),
                    verticalArrangement = Arrangement.spacedBy(if (narrow) 6.dp else 10.dp),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "title") { KimonoTopBar("Apps") }
                    when {
                        all == null && problem == null -> item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { InkLoader() } }
                        all == null -> item(span = { GridItemSpan(maxLineSpan) }) { Problem(problem) }
                        else -> {
                            item(key = "home") { if (narrow) HomeIconTile(onClick = home) else HomeTile(onClick = home) }
                            items(suite, key = { "app:" + it.id }) { a -> tile(a) }
                            if (others.isNotEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "more") {
                                    Text("More apps", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp))
                                }
                                items(others, key = { "app:" + it.id }) { a -> tile(a) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** An app in a narrow apps card: its bloom, and its name under it. */
@Composable
private fun AppIconTile(app: LauncherApp, outside: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
            InkBloom(app.id, app.accent, app.glyph, 52.dp)
            if (app.glyph == null && app.icon != null) AsyncImage(model = app.icon, contentDescription = null, modifier = Modifier.size(52.dp * .3f))
            if (outside) OutMark(18.dp, Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp))
        }
        Text(app.name, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Kimono itself in a narrow apps card: its branch, and Home. */
@Composable
private fun HomeIconTile(onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) { KimonoBranch(44.dp) }
        Text("Home", style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}
