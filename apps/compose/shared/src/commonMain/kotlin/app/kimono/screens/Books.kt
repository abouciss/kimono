@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.kimono.screens

import app.kimono.ui.keyboardAwayOnDrag
import androidx.compose.foundation.layout.imePadding
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.collectAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kimono.data.Book
import app.kimono.data.BookFile
import app.kimono.data.BookPage
import app.kimono.data.Books
import app.kimono.data.BooksHome
import app.kimono.data.FriendOnBook
import app.kimono.data.ShelfItem
import app.kimono.ui.InkLoader
import app.kimono.ui.InkSheet
import app.kimono.ui.Portrait
import app.kimono.ui.bottomChrome
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/*
 * 本 Kimono Books on the phone. Thumb-first: Home is what you're reading,
 * what friends are reading, then shelves to swipe through; a book opens as a
 * sheet risen from the bottom with everything in reach. Books stand turned a
 * little on their shelves, spine showing, and turn to face you when pressed.
 */

/* Cloth colours for spines and bindings with no cover: tonal, from Kimono's family. */
private val cloths = listOf(
    Color(0xFF3F4A2C) to Color(0xFFE6ECD6), Color(0xFF5B3242) to Color(0xFFF6DDE3), Color(0xFF2F3A52) to Color(0xFFDDE4F3),
    Color(0xFF6B4A22) to Color(0xFFF5E6CF), Color(0xFF3C2F4F) to Color(0xFFE7DEF3), Color(0xFF26443F) to Color(0xFFD7ECE7),
)
private fun clothOf(key: String): Pair<Color, Color> { var h = 7; for (c in key) h = h * 31 + c.code; return cloths[(h and 0x7fffffff) % cloths.size] }

/**
 * A book you can almost pick up. On a shelf it stands turned, spine showing,
 * and turns with where it sits on the screen, so a row swivels as you swipe
 * it. Pressed, it lifts, turns to you and its cover swings open on the first
 * page. On its own page ([spin]) it floats, and turns under your finger.
 */
@Composable
fun Book3D(book: Book, width: Dp, modifier: Modifier = Modifier, progress: Double? = null, still: Boolean = false, spin: Boolean = false, badge: (@Composable () -> Unit)? = null, onOpen: (() -> Unit)? = null) {
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val screen = LocalWindowInfo.current.containerSize.width.toFloat().coerceAtLeast(1f)
    /* Where it sits across the screen, -1 (left) to 1 (right): books to the right show more spine. */
    var across by remember { mutableStateOf(0f) }
    val float = if (still) rememberInfiniteTransition(label = "float").animateFloat(-6f, 6f, infiniteRepeatable(tween(3400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "sway") else null
    val bob = if (still) rememberInfiniteTransition(label = "bob").animateFloat(0f, -4f, infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bob") else null
    val drag = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val resting = if (still) 14f else (16f + across * 14f).coerceIn(2f, 34f)
    val turn by animateFloatAsState(if (pressed) 0f else resting, spring(dampingRatio = .5f, stiffness = 260f), label = "turn")
    val open by animateFloatAsState(if (pressed) 1f else 0f, spring(dampingRatio = .62f, stiffness = 320f), label = "open")
    val lift by animateDpAsState(if (pressed) (-10).dp else 0.dp, spring(dampingRatio = .5f, stiffness = 380f), label = "lift")
    val (cloth, ink) = clothOf(book.key)
    val spine = (width.value * .09f).coerceIn(9f, 20f).dp
    val angle = turn + (float?.value ?: 0f) + drag.value
    Box(
        modifier.width(width + spine).offset(y = lift + (bob?.value ?: 0f).dp)
            .onGloballyPositioned { c -> if (!still) across = ((c.positionInWindow().x + c.size.width / 2f) / screen - .5f) * 2f }
            .then(if (spin) Modifier.pointerInput(Unit) {
                detectHorizontalDragGestures(onDragEnd = { scope.launch { drag.animateTo(0f, spring(dampingRatio = .35f, stiffness = 120f)) } }) { _, dx ->
                    scope.launch { drag.snapTo((drag.value + dx * .45f).coerceIn(-70f, 70f)) }
                }
            } else Modifier),
    ) {
        Box(
            Modifier.width(width + spine).height(width * 1.5f)
                /* Turned toward its spine it hinges on the far edge; turned the other way, on the spine, so its pages' edge shows instead. */
                .graphicsLayer { rotationY = angle; cameraDistance = 10f * density; transformOrigin = TransformOrigin(if (angle >= 0f) 1f else 0f, .5f) }
                .then(if (onOpen != null) Modifier.clickable(interactionSource = press, indication = null, role = Role.Button, onClick = onOpen).semantics { contentDescription = "${book.title}${if (book.author.isNotBlank()) ", ${book.author}" else ""}" } else Modifier),
        ) {
            /* Its shadow on the shelf, wider as it lifts. */
            Box(Modifier.align(Alignment.BottomCenter).offset(y = 8.dp).width(width * (.75f + open * .15f)).height(12.dp)
                .blur(10.dp, BlurredEdgeTreatment.Unbounded).graphicsLayer { alpha = .55f - open * .25f }.clip(CircleShape).background(Color.Black.copy(alpha = .6f)))
            /* Its thickness shows on whichever side faces you, growing from nothing as it turns, so it never looks like a card from either side. */
            val depth = spine * (kotlin.math.abs(angle) / 16f).coerceIn(0f, 1f)
            Row(Modifier.fillMaxHeight().align(Alignment.Center)) {
                /* The spine: darker cloth, the title down it, a lighter edge where it turns the corner. */
                if (angle >= 0f) Box(Modifier.width(depth).fillMaxHeight().clip(RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp)).background(lerpColor(cloth, Color.Black, .28f)), contentAlignment = Alignment.Center) {
                    Text(book.title, color = ink.copy(alpha = .85f), fontSize = 8.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer { rotationZ = 90f }.widthIn(max = width * 1.3f))
                    Box(Modifier.align(Alignment.CenterEnd).width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = .14f)))
                }
                Box(Modifier.width(width).fillMaxHeight()) {
                    /* The pages: a cream block peeking out from under the cover. */
                    Box(Modifier.fillMaxSize().padding(top = 3.dp, bottom = 3.dp).offset(x = 2.dp).clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                        .background(Color(0xFFF3EBDC)).drawBehind {
                            val step = 2.4f * density
                            var x = size.width - 1f
                            while (x > size.width - 7f * density) { drawLine(Color(0x22000000), androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), 1f); x -= step }
                        })
                    /* The first page, found when the cover opens. */
                    Column(Modifier.fillMaxSize().padding(top = 3.dp, bottom = 3.dp).background(Color(0xFFFBF6EA)).padding(width * .12f), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(book.title, color = Color(0xFF3A3A30), fontWeight = FontWeight.Bold, fontSize = (width.value * .09f).sp, lineHeight = (width.value * .105f).sp, maxLines = 4, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        if (book.author.isNotBlank()) Text(book.author, color = Color(0xFF3A3A30).copy(alpha = .7f), fontSize = (width.value * .065f).sp, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                    }
                    /* The cover, hinged at the spine. */
                    Box(Modifier.fillMaxSize()
                        .graphicsLayer { rotationY = -38f * open; transformOrigin = TransformOrigin(0f, .5f); cameraDistance = 8f * density }
                        .shadow((4 + 10 * open).dp, RoundedCornerShape(topEnd = 5.dp, bottomEnd = 5.dp))
                        .clip(RoundedCornerShape(topEnd = 5.dp, bottomEnd = 5.dp)).background(cloth)) {
                        ClothCover(book, ink, width)
                        if (book.cover != null) AsyncImage(model = book.cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        /* The hinge's pressed line, and a sheen that slides across as it turns. */
                        Box(Modifier.padding(start = 5.dp).width(1.5.dp).fillMaxHeight().background(Color.Black.copy(alpha = .18f)))
                        val glint = ((angle + 10f) / 60f).coerceIn(0f, 1f)
                        Box(Modifier.fillMaxSize().background(Brush.linearGradient(
                            0f to Color.Transparent, (glint * .8f) to Color.Transparent, (glint * .8f + .1f) to Color.White.copy(alpha = .16f), (glint * .8f + .22f).coerceAtMost(1f) to Color.Transparent,
                        )))
                    }
                }
                /* The fore-edge: the pages' cut edges, when it turns the other way. */
                if (angle < 0f) Box(Modifier.width(depth).fillMaxHeight().padding(vertical = 3.dp).clip(RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp))
                    .background(Color(0xFFE9DFCB)).drawBehind {
                        val step = 1.8f * density
                        var y = step
                        while (y < size.height) { drawLine(Color(0x14000000), androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), 1f); y += step }
                        drawLine(Color(0x33000000), androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(0f, size.height), 1.5f * density)
                    })
            }
            if (progress != null && progress > 0) Box(
                Modifier.align(Alignment.TopEnd).padding(end = width * .07f).width(7.dp).height((width.value * 1.5f * progress.toFloat() * .5f + 12f).dp)
                    .clip(RoundedCornerShape(bottomStart = 2.dp, bottomEnd = 2.dp)).background(Color(0xFFA8475F)),
            )
        }
        if (badge != null) Box(Modifier.offset((-6).dp, (-6).dp)) { badge() }
    }
}

/* ── Your shelf as three icons: the chosen one fills and opens out to say what it is ── */
private val shelfPaths = mapOf(
    "want" to "M7 4.5h10v15.5l-5-3.6-5 3.6V4.5Z",
    "reading" to "M12 6.5C10 5 7.5 4.5 4 5v13c3.5-.5 6 0 8 1.5 2-1.5 4.5-2 8-1.5V5c-3.5-.5-6 0-8 1.5Zm0 0V19.5",
    "read" to "m5 12.5 4.5 4.5L19 7.5",
)

@Composable
private fun ShelfIcons(current: String?, onChoose: (String) -> Unit) {
    /* One control, not three buttons: a track holding the three places, the chosen one a tonal chip inside it, so it never reads as a second Read. */
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.height(48.dp)) {
        Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("want", "reading", "read").forEach { s ->
                val on = current == s
                val path = remember(s) { androidx.compose.ui.graphics.vector.PathParser().parsePathString(shelfPaths.getValue(s)).toPath() }
                val color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                Surface(onClick = { onChoose(s) }, shape = RoundedCornerShape(20.dp),
                    color = if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    modifier = Modifier.fillMaxHeight().semantics { contentDescription = Books.stateLabel(s) }) {
                    Row(Modifier.animateContentSize(spring(dampingRatio = .7f, stiffness = 500f)).padding(horizontal = if (on) 14.dp else 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.foundation.Canvas(Modifier.size(20.dp)) {
                            val k = size.width / 24f
                            scale(k, k, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                                if (on && s == "want") drawPath(path, color)
                                drawPath(path, color, style = Stroke(width = 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                        }
                        if (on) Text(Books.stateLabel(s), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
        }
    }
}

/* ── Rating icons: outlined until chosen, then filled ── */
private val ratingPaths = mapOf(
    "love" to "M12 20.5c-.4 0-7.5-4.6-7.5-10.4A4.3 4.3 0 0 1 12 7.4a4.3 4.3 0 0 1 7.5 2.7c0 5.8-7.1 10.4-7.5 10.4Z",
    "up" to "M7.5 10.5v9.5H4.5v-9.5h3Zm0 0 3.8-6.6c1.8 0 2.8 1.3 2.4 3L13 10h5a2 2 0 0 1 2 2.4l-1.2 6A2.2 2.2 0 0 1 16.6 20H7.5",
)

@Composable
private fun RatingGlyph(rating: String, filled: Boolean, color: Color, size: Dp) {
    val pop by animateFloatAsState(if (filled) 1f else 0f, spring(dampingRatio = .4f, stiffness = 500f), label = "pop")
    val path = remember(rating) { androidx.compose.ui.graphics.vector.PathParser().parsePathString(ratingPaths[if (rating == "love") "love" else "up"]!!).toPath() }
    androidx.compose.foundation.Canvas(Modifier.size(size).graphicsLayer {
        scaleX = 1f + pop * .12f * (1f - pop) * 4f; scaleY = scaleX
        if (rating == "down") rotationZ = 180f
    }) {
        val k = this.size.width / 24f
        scale(k, k, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            if (filled) drawPath(path, color)
            drawPath(path, color, style = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
private fun ClothCover(book: Book, ink: Color, width: Dp) {
    Column(Modifier.fillMaxSize().padding(start = width * .14f, end = width * .1f, top = width * .16f, bottom = width * .12f), verticalArrangement = Arrangement.SpaceBetween) {
        Text(book.title, color = ink, fontWeight = FontWeight.Bold, fontSize = (width.value * .11f).sp, lineHeight = (width.value * .125f).sp, maxLines = 5, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
        if (book.author.isNotBlank()) Text(book.author, color = ink.copy(alpha = .8f), fontSize = (width.value * .075f).sp, maxLines = 2)
    }
}

private fun lerpColor(a: Color, b: Color, t: Float) = Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f)

/* ── Your shelf, wherever a book shows up ─────────────────────────────── */

/** The same book may come from another source than the one you shelved: matched by key, or by title and first author. */
private fun sameBook(title: String, author: String) = "${title.lowercase().filter { it.isLetterOrDigit() }.take(40)}|${author.lowercase().substringAfterLast(' ')}"

private class MyShelf(items: List<ShelfItem>) {
    private val byKey = items.associateBy { it.key }
    private val byBook = items.associateBy { sameBook(it.title, it.authors.firstOrNull().orEmpty()) }
    fun of(book: Book): ShelfItem? = byKey[book.key] ?: byBook[sameBook(book.title, book.author)]
}

private val LocalMyShelf = androidx.compose.runtime.staticCompositionLocalOf { MyShelf(emptyList()) }

/* ── Home ───────────────────────────────────────────────────────────────── */

@Composable
fun BooksHomeScreen(books: Books, platform: app.kimono.data.Platform, firstName: String?, openSearch: () -> Unit, openShelf: () -> Unit, openDownloads: () -> Unit = {}) {
    var home by remember { mutableStateOf<BooksHome?>(books.knownHome()) }
    var problem by remember { mutableStateOf<String?>(null) }
    var offline by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<String?>(null) }
    /* A book's link opened in the app: its sheet. */
    LaunchedEffect(Unit) { app.kimono.BookAsk.key.collect { key -> if (key != null) { open = key; app.kimono.BookAsk.key.value = null } } }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    suspend fun load() {
        runCatching { books.home() }
            .onSuccess { home = it; problem = null; if (offline) books.keep?.connected(); offline = false }
            .onFailure { offline = it.message == app.kimono.data.OFFLINE; if (home == null && !offline) problem = it.message ?: "Books couldn't load." }
    }
    /* Offline: look again now and then. */
    if (offline) WhileShown(Unit) { while (offline) { kotlinx.coroutines.delay(15_000); load() } }
    LaunchedEffect(Unit) { load() }
    WhileShown(Unit) { load() }

    val shelfLookup = remember(home?.shelf) { MyShelf(home?.shelf.orEmpty()) }
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
        androidx.compose.runtime.CompositionLocalProvider(LocalMyShelf provides shelfLookup, LocalKeptBooks provides books.keep) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = 120.dp)) {
            item {
                Column {
                    app.kimono.ui.AppHead("Books", mark = { app.kimono.AppMark(Books.APP_ID) }, Modifier.padding(bottom = 4.dp)) {
                        /* What's on this phone: the mark says when something's on its way. */
                        val keep = books.keep
                        if (keep != null) {
                            val busy = keep.waiting.collectAsState().value.isNotEmpty()
                            val lost = keep.failed.collectAsState().value.isNotEmpty()
                            app.kimono.ui.IconButton(onClick = openDownloads) {
                                Box(contentAlignment = Alignment.Center) {
                                    MusicGlyph("downloaded", MaterialTheme.colorScheme.onSurface, 24.dp)
                                    if (busy || lost) Box(Modifier.align(Alignment.TopEnd).size(9.dp).clip(CircleShape).background(if (lost && !busy) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary))
                                }
                            }
                        }
                    }
                    Box(Modifier.padding(horizontal = 20.dp)) { SearchPill("Title, author or ISBN", onClick = openSearch) }
                }
            }
            if (offline) item(key = "offline") { OfflineBooks(books, platform, retry = { scope.launch { load() } }, openDownloads = openDownloads) }
            val reading = home?.shelf?.filter { it.state == "reading" }.orEmpty()
            reading.firstOrNull()?.let { lead -> item { ReadingNow(lead, more = reading.size - 1, open = { open = lead.key }, openShelf = openShelf) } }
            if (home != null && reading.isEmpty()) item {
                Text("What are you reading${firstName?.let { ", $it" } ?: ""}?", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 28.dp))
                Text("Find a book, put it on your shelf, and keep your place.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            }
            if (!offline) item(key = "kept") { KeptShelf(books, platform, openDownloads) }
            home?.friends?.takeIf { it.isNotEmpty() }?.let { friends -> item {
                ShelfRow("Friends are reading") {
                    items(friends, key = { "${it.username}:${it.book?.key}" }) { f ->
                        val b = f.book ?: return@items
                        BookTile(b, progress = if (f.state == "reading") f.fraction else null, caption = "${f.name.substringBefore(' ')} · ${f.verdict.lowercase()}",
                            badge = { Portrait(f.picture, f.name, f.username, 26.dp) }) { open = b.key }
                    }
                }
            } }
            if (home == null && problem == null) item { Box(Modifier.fillMaxWidth().padding(64.dp), contentAlignment = Alignment.Center) { InkLoader(size = 48.dp) } }
            problem?.let { p -> item { Text(p, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp)) } }
            home?.rows?.let { rows -> items(rows, key = { it.id }) { row ->
                ShelfRow(row.title) {
                    items(row.books, key = { it.key }) { b ->
                        val rank = if (row.id == "trending") row.books.indexOf(b).takeIf { it < 10 } else null
                        BookTile(b, caption = b.author, badge = rank?.let { { RankMark(it + 1) } }) { open = b.key }
                    }
                }
            } }
        }
        }
    }
    open?.let { key -> BookSheet(books, platform, key, onDismiss = { open = null }, onOpen = { open = it }, say = { msg -> scope.launch { snackbar.showSnackbar(msg) } }, changed = { scope.launch { load() } }) }
}

@Composable
private fun SearchPill(hint: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Icon(app.kimono.ui.inkIcon("search"), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun ReadingNow(item: ShelfItem, more: Int, open: () -> Unit, openShelf: () -> Unit) {
    Surface(onClick = open, shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp)) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Book3D(item.asBook(), 96.dp, progress = item.fraction)
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f)) {
                Text("READING NOW", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Text(item.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                item.authors.firstOrNull()?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(item.fraction.toFloat().coerceIn(.02f, 1f)).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                    }
                    Text("${(item.fraction * 100).toInt()}%", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 10.dp))
                }
                Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton("Continue reading", filled = true, modifier = Modifier.height(44.dp), onClick = open)
                    if (more > 0) Text("+$more", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = openShelf).padding(8.dp))
                }
            }
        }
    }
}

@Composable
private fun ShelfRow(title: String, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(Modifier.padding(top = 28.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
        LazyRow(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}

@Composable
private fun BookTile(book: Book, caption: String, progress: Double? = null, badge: (@Composable () -> Unit)? = null, onOpen: () -> Unit) {
    /* A book you're reading says so wherever it shows up: how far in, and to carry on. */
    val mine = LocalMyShelf.current.of(book)?.takeIf { it.state == "reading" }
    Column(Modifier.width(112.dp)) {
        Book3D(book, 104.dp, progress = progress ?: mine?.fraction, badge = badge, onOpen = onOpen)
        if (mine != null) Row(Modifier.padding(top = 12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(mine.fraction.toFloat().coerceIn(.03f, 1f)).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            }
            Text("${(mine.fraction * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 6.dp))
        }
        Text(book.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = if (mine != null) 8.dp else 12.dp))
        if (mine != null) Text("Continue reading", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            /* Downloaded, or on its way: the same small mark as a song's. */
            LocalKeptBooks.current?.let { keep -> BookKeepMark(rememberBookState(keep, book.key), 12.dp) }
            Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RankMark(n: Int) {
    Box(Modifier.size(28.dp).clip(RoundedCornerShape(14.dp, 14.dp, 14.dp, 6.dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
        Text("$n", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
    }
}

/* ── Search ─────────────────────────────────────────────────────────────── */

@Composable
fun BooksSearchScreen(books: Books, platform: app.kimono.data.Platform, back: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Book>?>(null) }
    var looking by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) { found = null; return@LaunchedEffect }
        kotlinx.coroutines.delay(320)
        looking = true
        found = runCatching { books.search(q) }.getOrElse { found }
        looking = false
    }
    val shelfLookup = remember { MyShelf(books.knownHome()?.shelf.orEmpty()) }
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { pad ->
        androidx.compose.runtime.CompositionLocalProvider(LocalMyShelf provides shelfLookup, LocalKeptBooks provides books.keep) {
        Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding())) {
            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(16.dp).height(56.dp)) {
                Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(onClick = back, shape = CircleShape, color = Color.Transparent, modifier = Modifier.size(44.dp)) {
                        Box(contentAlignment = Alignment.Center) { androidx.compose.material3.Icon(app.kimono.ui.inkIcon("back"), "Back", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurface) }
                    }
                    BasicTextField(query, { query = it }, singleLine = true, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 17.sp),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search), keyboardActions = app.kimono.ui.putAwayActions(),
                        modifier = Modifier.weight(1f).padding(horizontal = 6.dp).focusRequester(focus),
                        decorationBox = { inner -> Box { if (query.isEmpty()) Text("Title, author or ISBN", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 17.sp); inner() } })
                    if (looking) InkLoader(size = 28.dp, modifier = Modifier.padding(end = 10.dp))
                }
            }
            val list = found
            when {
                list == null -> Text("Books, authors, or the ISBN on the back.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
                list.isEmpty() && !looking -> Text("Nothing for “${query.trim()}” yet. Books keeps looking.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
                else -> LazyVerticalGrid(GridCells.Adaptive(108.dp), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(28.dp), modifier = Modifier.bottomChrome().imePadding().keyboardAwayOnDrag()) {
                    items(list, key = { it.key }) { b -> BookTile(b, caption = b.author) { open = b.key } }
                }
            }
        }
        }
    }
    open?.let { key -> BookSheet(books, platform, key, onDismiss = { open = null }, onOpen = { open = it }, say = { msg -> scope.launch { snackbar.showSnackbar(msg) } }, changed = {}) }
}

/* ── My shelf ───────────────────────────────────────────────────────────── */

@Composable
fun BooksShelfScreen(books: Books, platform: app.kimono.data.Platform, openSearch: () -> Unit) {
    var shelf by remember { mutableStateOf<List<ShelfItem>?>(books.knownHome()?.shelf) }
    var only by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    /* A book's link opened in the app: its sheet. */
    LaunchedEffect(Unit) { app.kimono.BookAsk.key.collect { key -> if (key != null) { open = key; app.kimono.BookAsk.key.value = null } } }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    suspend fun load() { runCatching { books.shelf() }.onSuccess { shelf = it } }
    WhileShown(Unit) { load() }
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { pad ->
        val list = shelf
        Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding())) {
            app.kimono.ui.AppHead("My shelf", mark = { app.kimono.AppMark(Books.APP_ID) }, Modifier.padding(top = 8.dp, bottom = 4.dp))
            if (list == null) { Box(Modifier.fillMaxWidth().padding(64.dp), contentAlignment = Alignment.Center) { InkLoader(size = 48.dp) }; return@Column }
            if (list.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Your shelf is empty", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Books you want to read, are reading and have read live here, and on your profile.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 10.dp))
                    PillButton("Find a book", filled = true, onClick = openSearch)
                }
                return@Column
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Chip("All ${list.size}", only == null) { only = null } }
                listOf("reading", "want", "read").forEach { s ->
                    val n = list.count { it.state == s }
                    if (n > 0) item { Chip("${Books.stateLabel(s)} $n", only == s) { only = s } }
                }
            }
            LazyVerticalGrid(GridCells.Adaptive(108.dp), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 120.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
                items(list.filter { only == null || it.state == only }, key = { it.key }) { s ->
                    BookTile(s.asBook(), caption = when { s.state == "reading" -> "${(s.fraction * 100).toInt()}% in"; s.rating != null -> Books.ratingLabel(s.rating); else -> Books.stateLabel(s.state) },
                        progress = if (s.state == "reading") s.fraction else null) { open = s.key }
                }
            }
        }
    }
    open?.let { key -> BookSheet(books, platform, key, onDismiss = { open = null }, onOpen = { open = it }, say = { msg -> scope.launch { snackbar.showSnackbar(msg) } }, changed = { scope.launch { load() } }) }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val corner by animateDpAsState(if (selected) 20.dp else 10.dp, spring(dampingRatio = .6f))
    Surface(onClick = onClick, shape = RoundedCornerShape(corner), color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.height(40.dp)) {
        Box(Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) { Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }
    }
}

/* ── A book's sheet ─────────────────────────────────────────────────────── */

@Composable
fun BookSheet(books: Books, platform: app.kimono.data.Platform, key: String, onDismiss: () -> Unit, onOpen: (String) -> Unit, say: (String) -> Unit, changed: () -> Unit) {
    var page by remember(key) { mutableStateOf<BookPage?>(books.knownBook(key)) }
    var files by remember(key) { mutableStateOf<List<BookFile>?>(null) }
    var missing by remember(key) { mutableStateOf(false) }
    var fetching by remember(key) { mutableStateOf<Float?>(null) }
    var expanded by remember(key) { mutableStateOf(false) }
    var readingFile by remember(key) { mutableStateOf<BookFile?>(null) }
    var prefers by remember(key) { mutableStateOf<String?>(null) }
    var asking by remember(key) { mutableStateOf(false) }
    var gettingNote by remember(key) { mutableStateOf<String?>(null) }
    /* Making an EPUB from the PDF (minutes, once): you can read the PDF meanwhile. */
    var making by remember(key) { mutableStateOf(false) }
    var gettingJob by remember(key) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val scope = rememberCoroutineScope()
    val keep = books.keep
    val keptHere = keep?.kept?.collectAsState()?.value?.get(key)
    LaunchedEffect(key) {
        runCatching { books.book(key) }.onSuccess { page = it }.onFailure {
            /* No connection, but the book's on this phone: its sheet from what was kept. */
            val k = keep?.kept?.value?.get(key)
            if (page == null && k != null) page = BookPage(k.book) else if (page == null) say(it.message ?: "This book didn't open.")
        }
        runCatching { books.filesAndPreference(key) }.onSuccess { files = it.files; prefers = it.prefers }.onFailure { files = emptyList() }
    }
    readingFile?.let { f ->
        val current = page
        BookReader(books, platform, key, current?.book?.title ?: "", f, startAt = keep?.placeOf(key) ?: current?.shelf?.takeIf { it.state == "reading" }?.fraction ?: 0.0,
            onClose = { readingFile = null }) { fraction ->
            page = page?.let { pg -> pg.copy(shelf = (pg.shelf ?: app.kimono.data.Mine("reading")).copy(state = if (fraction >= .98) "read" else "reading", fraction = fraction)) }
            changed()
        }
    }
    /* Opens half-way, with the book and its buttons in reach; drag up for the rest. Never under the status bar. */
    InkSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = false), seed = key, wash = false) {
        val p = page
        if (p == null) { Box(Modifier.fillMaxWidth().height(320.dp), contentAlignment = Alignment.Center) { InkLoader(size = 48.dp) }; return@InkSheet }
        val b = p.book
        val copies = Copies.of(files, prefers)
        /* The first time anyone opens a file the server fetches its copy: a bar while it does. Then an EPUB opens in Kimono's own reader, a part at a time; a PDF in the phone's viewer. */
        fun readFile(f: BookFile) {
            if (fetching != null) return
            gettingJob = scope.launch {
                fetching = 0f
                val kept = runCatching {
                    while (true) {
                        val s = books.fetchStatus(f)
                        if (s.ready) break
                        val size = s.size
                        making = s.preparing
                        gettingNote = when {
                            s.preparing -> when (s.stage) {
                                "waiting" -> "Waiting its turn to become an EPUB"
                                "fetching" -> "Getting the PDF to make the EPUB from"
                                "reading" -> "Reading the PDF's pages"
                                "structuring" -> "Laying it out as a book"
                                "packing" -> "Putting the EPUB together"
                                else -> "Making the EPUB from the PDF"
                            }
                            size != null && size > 0 -> "Getting the book · ${megabytes(s.got)} of ${megabytes(size)}"
                            else -> "Getting the book"
                        }
                        fetching = when { s.preparing -> (s.progress ?: 0.0).toFloat(); size != null && size > 0 -> (s.got.toFloat() / size).coerceIn(0f, 1f); else -> 0.02f }
                        kotlinx.coroutines.delay(600)
                    }
                }.onFailure { say(it.message ?: "That book couldn't be fetched.") }.isSuccess
                gettingNote = null
                making = false
                if (!kept) { fetching = null; return@launch }
                if (f.format == "epub") { fetching = null; readingFile = f; return@launch }
                fetching = 0f
                runCatching {
                    val path = books.download(f, platform.cacheDir()) { got -> fetching = f.size?.let { (got.toFloat() / it).coerceIn(0f, 1f) } ?: 0f }
                    platform.openFile(path, if (f.format == "pdf") "application/pdf" else "application/epub+zip")
                    if (p.shelf?.state != "reading" && p.shelf?.state != "read") { books.place(key, "reading"); page = p.copy(shelf = (p.shelf ?: app.kimono.data.Mine("reading")).copy(state = "reading")); changed() }
                }.onFailure { say(it.message ?: "That book didn't open.") }
                fetching = null
            }
        }
        if (asking && copies.epub != null && copies.pdf != null) FormatDialog(copies.epub, onDismiss = { asking = false }) { format, remember ->
            asking = false
            if (remember) { prefers = format; scope.launch { runCatching { books.setFormat(format) } } }
            readFile(if (format == "epub") copies.epub else copies.pdf)
        }
        Column(Modifier.fillMaxHeight(.86f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Row(Modifier.padding(start = 24.dp, end = 20.dp, top = 12.dp), verticalAlignment = Alignment.Top) {
                Book3D(b, 112.dp, still = true, spin = true, progress = p.shelf?.takeIf { it.state == "reading" }?.fraction)
                Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(1f)) {
                    if (b.genres.isNotEmpty()) Text(b.genres.take(2).joinToString(" · ").uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Text(b.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    if (b.authors.isNotEmpty()) Text(b.authors.joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        b.rating?.let { Fact("★ ${(it * 10).toInt() / 10.0}", if (b.ratings > 0) Books.count(b.ratings) else "rating") }
                        if (b.readers > 0) Fact(Books.count(b.readers), "readers")
                        b.year?.let { Fact("$it", "first out") }
                        b.pages?.let { Fact("$it", "pages") }
                    }
                }
            }
            /* Read it here: the ink loader while Books looks for a copy, a plain word when there isn't one. */
            /* Read, then your shelf as three small icons beside it: the chosen one opens out to say what it is. */
            Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton(if (copies.best?.sample == true && keptHere == null) "Preview" else "Read", filled = true, modifier = Modifier.weight(1f).height(48.dp), busy = (files == null && keptHere == null) || fetching != null, loaderColor = Color.Black) {
                    /* On this phone: straight in, connection or not. */
                    if (keptHere != null) {
                        val pdf = keptHere.pdf
                        if (pdf != null) platform.openFile(pdf, "application/pdf") else readingFile = keptHere.file
                        return@PillButton
                    }
                    val best = copies.best
                    if (best == null) { missing = true; return@PillButton }
                    /* Both ways and never asked: ask first. */
                    if (copies.both && prefers == null) { asking = true; return@PillButton }
                    readFile(best)
                }
                ShelfIcons(p.shelf?.state) { s ->
                    val on = p.shelf?.state == s
                    val before = p.shelf
                    page = p.copy(shelf = if (on) null else (before ?: app.kimono.data.Mine(s)).copy(state = s, fraction = if (s == "read") 1.0 else before?.fraction ?: 0.0))
                    scope.launch {
                        runCatching { books.place(key, if (on) null else s) }
                            .onSuccess { shelf ->
                                /* The shelf as the server keeps it: back on Reading, that's the place you'd reached. */
                                shelf.firstOrNull { it.key == key }?.let { kept -> page = page?.let { pg -> pg.copy(shelf = pg.shelf?.copy(state = kept.state, fraction = kept.fraction)) } }
                                changed(); say(if (on) "Taken off your shelf" else "${Books.stateLabel(s)} · ${b.title}")
                            }
                            .onFailure { page = page?.copy(shelf = before); say("That didn't save.") }
                    }
                }
            }
            fetching?.let { f -> if (f > 0f || gettingNote != null) Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
                app.kimono.ui.InkProgress(progress = { f }, modifier = Modifier.fillMaxWidth())
                gettingNote?.let { note ->
                    Text("$note · ${(f * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    Text(if (making) "Kimono is turning the PDF into an EPUB that fits your screen. It takes a few minutes, once; after that it opens at once, for everyone here."
                        else "Only the first time: after this it opens at once, for everyone here.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f))
                    val pdf = copies.pdf
                    if (making && pdf != null) Text("Read the PDF meanwhile", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).clickable {
                            gettingJob?.cancel(); gettingNote = null; making = false; fetching = null
                            readFile(pdf)
                        }.padding(vertical = 8.dp))
                }
            } }
            /* Which copy Read opens, and the other a tap away. */
            copies.best?.takeIf { !asking && (prefers != null || !copies.both) }?.let { best ->
                Row(Modifier.padding(start = 24.dp, end = 20.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(Copies.describe(best), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f, fill = false))
                    copies.other?.let { other ->
                        Text("Read the ${other.format.uppercase()}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(8.dp)).clickable { readFile(other) }.padding(horizontal = 6.dp, vertical = 6.dp))
                    }
                }
            }
            /* Download it: the whole book, to read with no connection (or the PDF). */
            val formats = files.orEmpty().filter { (it.readable || it.preparing) && !it.sample }.map { it.format }.toSet()
            if (keep != null && (formats.isNotEmpty() || keptHere != null)) BookKeepRibbon(keep, b, formats, Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp))
            AnimatedVisibility(missing) {
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp).fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Not here to read yet", fontWeight = FontWeight.Bold)
                        Text("Kimono has no copy of this book. Put it on your shelf and it'll be ready to open when one turns up.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            /* Your place: shown, and changed only on purpose (Update), never by brushing it while scrolling. */
            if (p.shelf?.state == "reading") {
                var updating by remember(key) { mutableStateOf(false) }
                val f = p.shelf.fraction
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(placeLabel(f, b.pages), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Box(Modifier.padding(top = 8.dp, end = 16.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(f.toFloat().coerceIn(.02f, 1f)).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                        }
                    }
                    Text("Update", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { updating = true }.padding(horizontal = 12.dp, vertical = 10.dp))
                }
                if (updating) PlaceDialog(b.title, f, b.pages, onDismiss = { updating = false }) { next ->
                    runCatching { books.progress(key, next) }.onSuccess { r ->
                        page = p.copy(shelf = p.shelf.copy(state = r.state, fraction = r.fraction)); changed()
                        if (r.state == "read") say("Finished · ${b.title}")
                    }.isSuccess
                }
            }
            /* How was it? The same three as Watch. */
            Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(p.shelf?.rating?.let { Books.ratingLabel(it) } ?: "How was it?", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                listOf("down", "up", "love").forEach { r ->
                    val on = p.shelf?.rating == r
                    val corner by animateDpAsState(if (on) 16.dp else 26.dp, spring(dampingRatio = .55f))
                    Surface(onClick = {
                        /* Fills at once; goes back only if it didn't save. */
                        val before = p.shelf
                        page = p.copy(shelf = (before ?: app.kimono.data.Mine("read", 1.0)).copy(rating = if (on) null else r))
                        scope.launch { runCatching { books.rate(key, if (on) null else r) }.onSuccess { mine -> page = page?.copy(shelf = mine); changed() }.onFailure { page = page?.copy(shelf = before); say("That didn't save.") } }
                    }, shape = RoundedCornerShape(corner), color = when { !on -> MaterialTheme.colorScheme.surfaceContainerHighest; r == "love" -> Color(0xFFA8475F); else -> MaterialTheme.colorScheme.primary },
                        contentColor = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(52.dp).semantics { contentDescription = Books.ratingLabel(r) }) {
                        Box(contentAlignment = Alignment.Center) { RatingGlyph(r, on, if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, 24.dp) }
                    }
                }
            }
            /* In your own words: a quiet invitation until there's a review, then yours as friends see it. */
            var reviewing by remember(key) { mutableStateOf(false) }
            val mine = p.shelf?.review
            if (mine == null) {
                Surface(onClick = { reviewing = true }, shape = RoundedCornerShape(24.dp), color = Color.Transparent,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, top = 14.dp).height(44.dp)) {
                    Row(Modifier.padding(start = 14.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PenGlyph(MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Write a review", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                Surface(onClick = { reviewing = true }, shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Your review", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text("Edit", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        }
                        Text(mine, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
            if (reviewing) ReviewDialog(b.title, mine, onDismiss = { reviewing = false }) { text ->
                runCatching { books.review(key, text) }.onSuccess { shelf ->
                    page = page?.copy(shelf = shelf); changed()
                    say(if (text == null) "Review taken down" else "Review saved")
                }.isSuccess
            }
            if (p.friends.isNotEmpty()) FriendsOn(p.friends)
            if (b.description.isNotBlank()) {
                Text(blurb(b.description), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (expanded) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp).clickable { expanded = !expanded })
            }
            if (p.byAuthor.isNotEmpty()) ShelfStrip("More by ${b.author}", p.byAuthor, onOpen)
            if (p.similar.isNotEmpty()) ShelfStrip("If you like this", p.similar, onOpen)
        }
    }
}

/**
 * A description's Markdown as styled text: paragraphs, **bold**, *italics*,
 * list lines as bullets, headings as bold lines. Nothing else is read.
 */
private fun blurb(md: String): androidx.compose.ui.text.AnnotatedString = androidx.compose.ui.text.buildAnnotatedString {
    val lines = md.lines()
    lines.forEachIndexed { i, raw ->
        var line = raw.trim()
        val heading = line.startsWith("#")
        if (heading) line = line.trimStart('#').trim()
        val bullet = Regex("^[-*+]\\s+").find(line)
        if (bullet != null) { append("•  "); line = line.substring(bullet.range.last + 1) }
        if (line.startsWith("> ")) line = line.removePrefix("> ")
        val start = length
        /* **bold** and *italic* / _italic_, read left to right. */
        var at = 0
        val mark = Regex("\\*\\*(.+?)\\*\\*|(?<![\\w*])[*_](?!\\s)(.+?)(?<!\\s)[*_](?![\\w*])")
        for (m in mark.findAll(line)) {
            append(line.substring(at, m.range.first))
            val bold = m.groupValues[1].isNotEmpty()
            pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = if (bold) FontWeight.SemiBold else null, fontStyle = if (bold) null else androidx.compose.ui.text.font.FontStyle.Italic))
            append(if (bold) m.groupValues[1] else m.groupValues[2])
            pop()
            at = m.range.last + 1
        }
        append(line.substring(at))
        if (heading) addStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.SemiBold), start, length)
        if (i < lines.lastIndex) append("\n")
    }
}

private fun megabytes(n: Long): String = when {
    n >= 10_485_760 -> "${n / 1_048_576} MB"
    n >= 1_048_576 -> "${(n * 10 / 1_048_576) / 10.0} MB"
    else -> "${maxOf(1, n / 1024)} KB"
}

/** The readable copies of a book: its EPUB and PDF, which Read opens, and the other. */
private class Copies(val epub: BookFile?, val pdf: BookFile?, val best: BookFile?, val other: BookFile?) {
    val both get() = epub != null && pdf != null
    companion object {
        fun of(files: List<BookFile>?, prefers: String?): Copies {
            val usable = files.orEmpty().filter { it.readable && !it.preparing }
            val epub = usable.firstOrNull { it.format == "epub" }
            val pdf = usable.firstOrNull { it.format == "pdf" }
            val best = if (epub != null && pdf != null) (if (prefers == "pdf") pdf else epub) else epub ?: pdf ?: usable.firstOrNull()
            val other = if (epub != null && pdf != null) (if (best === epub) pdf else epub) else null
            return Copies(epub, pdf, best, other)
        }
        fun describe(f: BookFile) = when {
            f.format == "pdf" -> "PDF, the original pages"
            f.madeFromPdf -> "EPUB, made from the PDF: tables and pictures may sit differently"
            else -> "EPUB"
        }
    }
}

/** The first time a book comes both ways: which would you rather? */
@Composable
private fun FormatDialog(epub: BookFile, onDismiss: () -> Unit, choose: (String, Boolean) -> Unit) {
    var remember by remember { mutableStateOf(true) }
    app.kimono.ui.InkDialog(
        title = "How would you like to read it?",
        icon = "book",
        tint = MaterialTheme.colorScheme.primary,
        onDismiss = onDismiss,
        actions = { app.kimono.ui.Seal("Not now", compact = true, tone = app.kimono.ui.SealTone.Quiet, onClick = onDismiss) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("This book comes two ways.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FormatOption("EPUB", "Text that fits your screen and your size, your place kept on every device and a Kimono Reader." +
                if (epub.madeFromPdf) " Made from the PDF by Kimono, so tables and pictures may sit differently." else "") { choose("epub", remember) }
            FormatOption("PDF", "The original pages, exactly as printed. Opens in your phone's viewer.") { choose("pdf", remember) }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { remember = !remember }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Checkbox(remember, { remember = it })
                Text("Remember for every book", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun FormatOption(name: String, about: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** "On page 219 of 288", or "76% in" when the book's length isn't known. */
private fun placeLabel(fraction: Double, pages: Int?): String =
    if (pages != null && pages > 0) "On page ${(fraction * pages).toInt().coerceIn(1, pages)} of $pages" else "${(fraction * 100).toInt()}% in"

/** Where you are, typed: a page when the book's length is known, else a percent. */
@Composable
private fun PlaceDialog(title: String, fraction: Double, pages: Int?, onDismiss: () -> Unit, save: suspend (Double) -> Boolean) {
    val byPage = pages != null && pages > 0
    var typed by remember { mutableStateOf(if (byPage) "${(fraction * pages!!).toInt().coerceIn(1, pages)}" else "${(fraction * 100).toInt()}") }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val value = typed.toIntOrNull()
    val next = when {
        value == null -> null
        byPage -> if (value in 0..pages!!) value.toDouble() / pages else null
        else -> if (value in 0..100) value / 100.0 else null
    }
    app.kimono.ui.InkDialog(
        title = "Where are you?",
        icon = "book",
        tint = MaterialTheme.colorScheme.primary,
        onDismiss = onDismiss,
        actions = {
            app.kimono.ui.Seal("Cancel", compact = true, tone = app.kimono.ui.SealTone.Quiet, onClick = onDismiss)
            app.kimono.ui.Seal("Save", compact = true, busy = saving, onClick = {
                val f = next ?: return@Seal
                saving = true; problem = null
                scope.launch { if (save(f)) onDismiss() else problem = "That didn't save."; saving = false }
            })
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            androidx.compose.material3.OutlinedTextField(
                typed, { typed = it.filter(Char::isDigit).take(5) },
                label = { Text(if (byPage) "Page" else "Percent") },
                suffix = { Text(if (byPage) "of $pages" else "%") },
                singleLine = true, isError = typed.isNotEmpty() && next == null,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number, imeAction = androidx.compose.ui.text.input.ImeAction.Done), keyboardActions = app.kimono.ui.putAwayActions(),
                modifier = Modifier.fillMaxWidth(),
            )
            if (byPage && pages != null && value != null && value >= pages) Text("That's the end: it'll move to Read.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/** Writing a review, or changing or taking down yours. */
@Composable
private fun ReviewDialog(title: String, review: String?, onDismiss: () -> Unit, save: suspend (String?) -> Boolean) {
    var draft by remember { mutableStateOf(review.orEmpty()) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val text = draft.trim()
    fun send(value: String?) {
        saving = true; problem = null
        scope.launch { if (save(value)) onDismiss() else problem = "That didn't save."; saving = false }
    }
    app.kimono.ui.InkDialog(
        title = if (review == null) "Your review" else "Edit your review",
        icon = "book",
        tint = MaterialTheme.colorScheme.primary,
        onDismiss = onDismiss,
        actions = {
            if (review != null) app.kimono.ui.Seal("Take down", compact = true, tone = app.kimono.ui.SealTone.Quiet, onClick = { if (!saving) send(null) })
            else app.kimono.ui.Seal("Cancel", compact = true, tone = app.kimono.ui.SealTone.Quiet, onClick = onDismiss)
            app.kimono.ui.Seal(if (review == null) "Post" else "Save", compact = true, busy = saving, onClick = {
                if (text.isNotEmpty() && text != review && !saving) send(text)
            })
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            androidx.compose.material3.OutlinedTextField(
                draft, { draft = it.take(Books.REVIEW_MAX) },
                placeholder = { Text("What did you think?") },
                minLines = 5, maxLines = 10, shape = RoundedCornerShape(18.dp),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            if (draft.length > Books.REVIEW_MAX - 400) Text("${Books.REVIEW_MAX - draft.length} left", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun PenGlyph(color: Color) {
    val path = remember { androidx.compose.ui.graphics.vector.PathParser().parsePathString("M4 20h4L19 9a2.1 2.1 0 0 0-3-3L5 17v3Zm10-12 3 3").toPath() }
    androidx.compose.foundation.Canvas(Modifier.size(18.dp)) {
        val k = size.width / 24f
        scale(k, k, pivot = androidx.compose.ui.geometry.Offset.Zero) { drawPath(path, color, style = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    }
}

@Composable
private fun Fact(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FriendsOn(friends: List<FriendOnBook>) {
    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp).fillMaxWidth()) {
        Column(Modifier.padding(vertical = 8.dp)) {
            val loved = friends.count { it.rating == "love" }
            Text(if (friends.size == 1) "A friend has this" else "${friends.size} friends${if (loved > 0) " · $loved loved it" else ""}",
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            friends.sortedByDescending { it.review != null }.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Portrait(f.picture, f.name, f.username, 40.dp)
                    Text(f.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
                    Text(f.verdict, style = MaterialTheme.typography.labelLarge, color = if (f.rating == "love") Color(0xFFA8475F) else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                f.review?.let { text ->
                    var open by remember(f.username) { mutableStateOf(false) }
                    Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = if (open) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 68.dp, end = 16.dp, bottom = 8.dp).clip(RoundedCornerShape(8.dp)).clickable { open = !open })
                }
            }
        }
    }
}

@Composable
private fun ShelfStrip(title: String, list: List<Book>, onOpen: (String) -> Unit) {
    ShelfRow(title) { items(list, key = { it.key }) { b -> BookTile(b, caption = b.author) { onOpen(b.key) } } }
}

@Composable
private fun PillButton(label: String, filled: Boolean, modifier: Modifier = Modifier, busy: Boolean = false, loaderColor: Color? = null, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val corner by animateDpAsState(if (pressed) 14.dp else 26.dp, spring(dampingRatio = .55f))
    Surface(onClick = onClick, interactionSource = press, shape = RoundedCornerShape(corner),
        color = if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (filled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer, modifier = modifier.height(52.dp)) {
        Row(Modifier.padding(horizontal = 22.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (busy) { InkLoader(size = 24.dp, color = loaderColor); Spacer(Modifier.width(10.dp)) }
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
}
