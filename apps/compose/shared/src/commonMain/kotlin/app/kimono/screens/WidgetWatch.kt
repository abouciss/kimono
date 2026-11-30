package app.kimono.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kimono.data.ShareItem
import app.kimono.theme.Kata
import io.ktor.http.encodeURLQueryComponent
import app.kimono.data.Widget
import app.kimono.ui.InkProgress
import app.kimono.ui.clickable
import app.kimono.ui.kimonoIcon
import app.kimono.ui.nowMs
import coil3.compose.AsyncImage
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * 墨 The Watch widgets, as the website draws them (widgets.tsx, widgets.css,
 * 2026-11-23): Watching is the screen it's on, a phone held sideways, a
 * laptop or a TV on its foot, with the show's still stopped where they are;
 * Watched lately is a hand of posters; a favourite is a cinema ticket with a
 * tear-off stub and its bar code.
 */

private val Mincho @Composable get() = MaterialTheme.typography.headlineSmall.fontFamily
private val GlassBlack = Color(0xFF0B0908)
private val TicketPaper = Color(0xFFF3E3C7)
private val Wine = Color(0xFFA84D63)
private val InkBrown = Color(0xFF2B1F16)

private fun watchHref(t: ShareItem) = t.href ?: "/watch?t=${t.itemId.encodeURLQuery()}"
private fun String.encodeURLQuery() = encodeURLQueryComponent()

/** How long ago a moment in milliseconds was, in a few words. */
private fun agoMs(at: Long): String {
    val s = (nowMs() - at) / 1000
    return when {
        s < 3600 -> "${maxOf(1, (s / 60.0).roundToInt())} min ago"
        s < 86400 -> "${(s / 3600.0).roundToInt()} hr ago"
        s < 2 * 86400 -> "yesterday"
        else -> "${(s / 86400.0).roundToInt()} days ago"
    }
}

/* ── Watching: the screen it's on ─────────────────────────────────────── */

@Composable
internal fun Watching(w: Widget, d: BoardData, act: BoardActions) {
    val t = d.item("watch", "watching") ?: return Card { Empty("film", "Nothing on right now") }
    val spot = t.spot
    val live = spot?.live == true
    val screen = spot?.screen
    /* How far into this film or episode; without that, how far through it all. */
    val part = (spot?.part ?: t.progress ?: 0.0).toFloat().coerceIn(0f, 1f)
    val sub = t.subtitle.orEmpty()
    val se = Regex("^S(\\d+)\\s*:\\s*E(\\d+)$").find(sub)
    /* Watch labels a one-season show "E7". */
    val e = Regex("^E(\\d+)$").find(sub)
    val episode = spot?.episode
    val of = spot?.of
    /* A season short enough to count is drawn; a long one is said. */
    val marks = if (episode != null && of != null && of <= 26) of else 0
    val where = when {
        se != null -> "Season ${se.groupValues[1]} · Episode ${se.groupValues[2]}"
        e != null -> "Episode ${e.groupValues[1]}"
        else -> sub.replace(Regex("\\s*:\\s*"), " · ").ifBlank { null }
    }?.let { if (episode != null && of != null && marks == 0) "$it of $of" else it }
    val on = when (screen) { "tv" -> " on the TV"; "computer" -> " on a computer"; "phone" -> " on a phone"; else -> "" }
    val large = w.size == "l" || w.size == "xl"
    val picture = d.pic(t.wide ?: t.cover)
    val tint = LocalBoardColor.current

    val words: @Composable ColumnScope.() -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (live) LiveBars(inkOf(tint))
            Text(if (live) "Watching now$on" else t.at?.let { "Last watched ${agoMs(it)}" } ?: "Last watched",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, fontSize = 11.5.sp),
                color = if (live) inkOf(Kata.moss) else inkOf(tint), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(t.title, style = MaterialTheme.typography.titleLarge.copy(fontFamily = Mincho, fontSize = if (large) 22.sp else 15.sp, lineHeight = if (large) 27.sp else 18.sp),
            color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
        where?.let { Text(it, style = MaterialTheme.typography.bodySmall.copy(fontSize = if (large) 14.sp else 12.5.sp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .8f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (part > 0f) Row(Modifier.padding(top = 2.dp).widthIn(max = 220.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            /* Kimono's own ink line for how far into it: flat until it's on, then it runs. */
            if (live && !LocalStill.current) InkProgress({ part }, Modifier.weight(1f), color = tint)
            else FlatLine(part, tint, Modifier.weight(1f))
            Text("${(part * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (marks > 0) Row(Modifier.padding(top = 3.dp).widthIn(max = if (large) 300.dp else 220.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (i in 1..marks) {
                val track = MaterialTheme.colorScheme.onSurface.copy(alpha = .16f)
                Box(Modifier.weight(1f, fill = false).widthIn(max = if (large) 20.dp else 14.dp).fillMaxWidth().height(if (large) 6.dp else 5.dp).clip(RoundedCornerShape(2.dp))
                    .background(if (i < episode!!) tint else track)
                    .drawBehind { if (i == episode) drawRect(tint, size = Size(size.width * part, size.height)) })
            }
        }
    }

    Card(onClick = { act.openWeb(watchHref(t)) }) {
        if (large) Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                Device(screen, picture, poster = t.wide == null, live = live, modifier = when (screen) {
                    "computer" -> Modifier.padding(start = 40.dp).fillMaxWidth(.72f)
                    "phone" -> Modifier.padding(start = 12.dp).fillMaxWidth(.8f)
                    else -> Modifier.padding(start = 4.dp, top = 4.dp)
                })
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp), content = words)
        } else BoxWithConstraints(Modifier.fillMaxSize()) {
            val tall = maxHeight * (if (screen == "phone") .5f else .66f)
            val wide = maxWidth
            Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.widthIn(max = wide * .42f).padding(start = if (screen == "computer") 8.dp else 2.dp, end = if (screen == "computer") 6.dp else 0.dp), contentAlignment = Alignment.Center) {
                    Device(screen, picture, poster = t.wide == null, live = live, modifier = Modifier.height(tall))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp), content = words)
            }
        }
    }
}

/** The bar before it plays: how far, lying flat. */
@Composable
private fun FlatLine(part: Float, tint: Color, modifier: Modifier) {
    Box(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(tint.copy(alpha = .22f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(part).clip(RoundedCornerShape(2.dp)).background(tint))
    }
}

/** Three bars rising and falling, as a player's levels: on now. */
@Composable
private fun LiveBars(color: Color) {
    val still = LocalStill.current
    val beat = rememberInfiniteTransition(label = "bars")
    val heights = listOf(1000 to 0f, 700 to .4f, 1200 to .7f).map { (ms, from) ->
        if (still) null else beat.animateFloat(.3f + from * .5f, 1f, infiniteRepeatable(tween(ms), RepeatMode.Reverse), label = "bar$ms")
    }
    Row(Modifier.height(11.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        heights.forEach { h ->
            Box(Modifier.width(3.dp).fillMaxHeight(h?.value ?: .7f).clip(RoundedCornerShape(topStart = 1.dp, topEnd = 1.dp)).background(color))
        }
    }
}

/**
 * Drawn as what it was put on: a phone held sideways, a laptop with its
 * keyboard, a TV on its pedestal; a plain screen when that isn't known. It
 * sits turned a little, as the website's faces the pointer.
 */
@Composable
private fun Device(screen: String?, picture: String?, poster: Boolean, live: Boolean, modifier: Modifier) {
    val surface = MaterialTheme.colorScheme.onSurface
    val metal = lerp(GlassBlack, surface, .34f)
    val ratio = when (screen) { "tv" -> 16f / 10.4f; "phone" -> 19.5f / 9f; else -> 16f / 9f }
    Box(
        modifier.aspectRatio(ratio).graphicsLayer {
            cameraDistance = 14f * density
            rotationY = 12f; rotationX = 2f
            if (screen == "phone") rotationZ = -5f
        },
    ) {
        when (screen) {
            "tv" -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Glass(Modifier.weight(1f).fillMaxWidth(), bezel = 2.dp, corner = RoundedCornerShape(3.dp), picture, poster, live) {
                    /* The standby light. */
                    Box(Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 3.dp).size(4.dp).clip(RoundedCornerShape(50)).background(Color(0xFFFF5A4F)))
                }
                /* The neck, then the foot. */
                Box(Modifier.padding(top = 2.dp).fillMaxWidth(.18f).height(11.dp).clip(GenericShape { s, _ ->
                    moveTo(s.width * .22f, 0f); lineTo(s.width * .78f, 0f); lineTo(s.width, s.height); lineTo(0f, s.height); close()
                }).background(metal))
                Box(Modifier.fillMaxWidth(.46f).height(5.dp).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp, bottomStart = 1.dp, bottomEnd = 1.dp)).background(metal))
            }
            "computer" -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Glass(Modifier.weight(1f).fillMaxWidth(.8f), bezel = 4.dp, corner = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 1.dp, bottomEnd = 1.dp), picture, poster, live) {
                    /* The camera's notch. */
                    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth(.13f).height(5.dp).clip(RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp)).background(GlassBlack))
                }
                /* The base, wider than the lid, with the scoop you open it by. */
                Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(8.dp).shadow(6.dp, RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp))
                    .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp, bottomStart = 10.dp, bottomEnd = 10.dp)).background(lerp(GlassBlack, surface, .62f))) {
                    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth(.15f).height(3.dp).clip(RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp)).background(GlassBlack.copy(alpha = .45f)))
                }
            }
            "phone" -> Box(Modifier.fillMaxSize().padding(top = 4.dp)) {
                /* Its buttons along the top edge: volume, a gap, then power. */
                BoxWithConstraints(Modifier.fillMaxWidth().height(3.dp).offset(y = (-3).dp)) {
                    val button = RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)
                    Box(Modifier.offset(x = maxWidth * .2f).width(maxWidth * .09f).fillMaxHeight().clip(button).background(metal))
                    Box(Modifier.offset(x = maxWidth * .32f).width(maxWidth * .14f).fillMaxHeight().clip(button).background(metal))
                }
                Glass(Modifier.fillMaxSize(), bezel = 6.dp, corner = RoundedCornerShape(15.dp), picture, poster, live) {
                    /* The island, on the left as it's held sideways. */
                    Box(Modifier.align(Alignment.CenterStart).padding(start = 6.dp).width(6.dp).fillMaxHeight(.26f).clip(RoundedCornerShape(4.dp)).background(GlassBlack))
                }
            }
            else -> Glass(Modifier.fillMaxSize(), bezel = 3.dp, corner = RoundedCornerShape(8.dp), picture, poster, live) {}
        }
    }
}

/** The screen itself: its bezel, a hairline round it, the still on it, and when it isn't on, dimmed with the pause mark. */
@Composable
private fun Glass(modifier: Modifier, bezel: Dp, corner: RoundedCornerShape, picture: String?, poster: Boolean, live: Boolean, extra: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    val hair = MaterialTheme.colorScheme.onSurface.copy(alpha = .16f)
    Box(modifier.shadow(14.dp, corner).border(1.dp, hair, corner).padding(1.dp).clip(corner).background(GlassBlack).padding(bezel)) {
        Box(Modifier.fillMaxSize().clip(corner).background(GlassBlack), contentAlignment = Alignment.Center) {
            if (picture != null) AsyncImage(picture, null, contentScale = ContentScale.Crop,
                /* No still to show: the poster, from where its faces usually are. */
                alignment = if (poster) BiasAlignment(0f, -.44f) else Alignment.Center,
                modifier = Modifier.fillMaxSize())
            else Icon(kimonoIcon("film"), null, tint = Color.White.copy(alpha = .5f), modifier = Modifier.size(28.dp))
            if (!live) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)))
                /* The pause mark. */
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val mark = maxWidth * .11f
                    Row(Modifier.size(mark), horizontalArrangement = Arrangement.spacedBy(mark * .22f)) {
                        repeat(2) { Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = .92f))) }
                    }
                }
            }
        }
        extra()
    }
}

/* ── Watched lately: posters fanned like a hand of cards ──────────────── */

@Composable
internal fun Watched(w: Widget, d: BoardData, act: BoardActions) {
    val list = d.items("watch", "watched").filter { it.cover != null }
    if (list.isEmpty()) return Card { Empty("film", "What you watch shows here") }
    val n = when (w.size) { "m", "s" -> 4; "l" -> 5; else -> 8 }
    val shown = list.take(n)
    val still = LocalStill.current
    val spread = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { if (!still) spread.animateTo(1f, spring(.6f, 120f)) }
    var held by remember { mutableIntStateOf(-1) }
    val medium = w.size == "m" || w.size == "s"
    val hand: @Composable (Modifier) -> Unit = { modifier ->
        /* The hand sizes itself to its space: as tall as the card lets it, never wider than fits them all. */
        BoxWithConstraints(modifier) {
            val count = shown.size
            val cw = min(maxHeight.value * (if (medium) .56f else .52f), maxWidth.value / (1.2f + .5f * (count - 1))).dp
            val ch = cw * 1.5f
            val bottom = maxHeight * (if (medium) .09f else .12f)
            shown.forEachIndexed { i, t ->
                /* The curve is shared out over however many it holds. */
                val off = i - (count - 1) / 2f
                val press = remember { MutableInteractionSource() }
                val pressed by press.collectIsPressedAsState()
                LaunchedEffect(pressed) { if (pressed) held = i else if (held == i) held = -1 }
                val lift by animateFloatAsState(if (pressed) -.09f else 0f, spring(.55f, 300f), label = "lift")
                val dim by animateFloatAsState(if (held >= 0 && held != i) .55f else 1f, tween(250), label = "dim")
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = bottom).width(cw).height(ch)
                        .graphicsLayer {
                            translationX = off * cw.toPx() * .5f * spread.value
                            translationY = (off * off * .09f / count) * ch.toPx() * spread.value
                            rotationZ = off * 26f / count * spread.value
                        },
                ) {
                    AsyncImage(d.pic(t.cover), t.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                        .graphicsLayer { translationY = lift * size.height }
                        .shadow(8.dp, RoundedCornerShape(7.dp)).clip(RoundedCornerShape(7.dp))
                        .clickable(interactionSource = press, indication = null) { act.openWeb(watchHref(t)) })
                    if (dim < 1f) Box(Modifier.fillMaxSize().graphicsLayer { translationY = lift * size.height }.clip(RoundedCornerShape(7.dp)).background(Color.Black.copy(alpha = 1f - dim)))
                }
            }
        }
    }
    Card {
        if (medium) Row(Modifier.fillMaxSize().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            /* Medium: the label keeps the left of the card and the hand the rest. */
            Box(Modifier.width(68.dp)) {
                Text("Watched lately", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, lineHeight = 15.sp), color = inkOf(LocalBoardColor.current), maxLines = 2)
            }
            hand(Modifier.weight(1f).fillMaxHeight())
        } else Column(Modifier.fillMaxSize().padding(14.dp)) {
            Kicker("Watched lately")
            hand(Modifier.weight(1f).fillMaxWidth())
        }
    }
}

/* ── Their favourite film or show: a cinema ticket ────────────────────── */

/** A ticket's outline: rounded, punched top and bottom at the picture's tear line ([tear], a fraction) and at the stub's ([end] from the right). */
private fun ticketShape(tear: Float, end: Float, hole: Float, corner: Float) = GenericShape { size, _ ->
    val body = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(corner))) }
    val holes = Path().apply {
        for (x in listOf(size.width * tear, size.width - end)) {
            addOval(Rect(Offset(x, 0f), hole))
            addOval(Rect(Offset(x, size.height), hole))
        }
    }
    addPath(Path.combine(PathOperation.Difference, body, holes))
}

@Composable
internal fun FavouriteShow(w: Widget, d: BoardData, act: BoardActions) {
    val c = w.config.orEmpty()
    val large = w.size == "l" || w.size == "xl"
    val endW = if (large) 44.dp else 34.dp
    val hole = if (large) 10.dp else 8.dp
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val tip by animateFloatAsState(if (pressed) 1f else 0f, spring(.6f, 400f), label = "tip")
    Box(Modifier.fillMaxSize().clickable(interactionSource = press, indication = null) { c["key"]?.let { act.openWeb("/watch?t=${it.encodeURLQuery()}") } }.padding(14.dp)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val stub = maxWidth * .32f
            val shape = with(androidx.compose.ui.platform.LocalDensity.current) { ticketShape(.32f, endW.toPx(), hole.toPx(), 10.dp.toPx()) }
            Row(
                Modifier.fillMaxSize().graphicsLayer { rotationZ = -1.5f * tip; translationY = -3.dp.toPx() * tip }
                    .shadow(12.dp, shape).clip(shape).background(TicketPaper),
            ) {
                /* The picture end. */
                Box(Modifier.fillMaxHeight().width(stub).background(Wine)) {
                    d.pic(c["cover"])?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                }
                Tear()
                Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = if (large) 14.dp else 10.dp, vertical = if (large) 12.dp else 8.dp),
                    verticalArrangement = Arrangement.spacedBy(if (large) 5.dp else 3.dp, Alignment.CenterVertically)) {
                    Text("FAVOURITE", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.7.sp, fontSize = if (large) 11.5.sp else 10.5.sp), color = Wine, maxLines = 1)
                    Text(c["title"].orEmpty(), style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Mincho, fontSize = if (large) 22.sp else 18.sp, lineHeight = if (large) 26.sp else 21.sp),
                        color = InkBrown, maxLines = if (large) 3 else 2, overflow = TextOverflow.Ellipsis)
                    c["subtitle"]?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall.copy(fontSize = if (large) 15.sp else 13.sp), color = Color(0xFF6B5442), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                Tear()
                /* The stub that tears off, with its bar code. */
                Box(Modifier.width(endW).fillMaxHeight().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    BarCode(Modifier.width(if (large) 18.dp else 16.dp).fillMaxHeight().heightIn(max = if (large) 160.dp else 96.dp))
                }
            }
        }
    }
}

/** The dashed line to tear along. */
@Composable
private fun Tear() {
    Canvas(Modifier.fillMaxHeight().width(2.dp)) {
        drawLine(Color(0x663A2A1E), Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 2.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
    }
}

/** A ticket's bar code: bars of four widths, repeating down the stub. */
@Composable
private fun BarCode(modifier: Modifier) {
    Canvas(modifier) {
        val unit = 1.dp.toPx()
        val bands = listOf(0f to 2f, 3f to 4f, 7f to 10f, 11f to 12f)
        var y = 0f
        while (y < size.height) {
            for ((a, b) in bands) {
                val top = y + a * unit
                if (top >= size.height) break
                drawRect(InkBrown, Offset(0f, top), Size(size.width, min((b - a) * unit, size.height - top)))
            }
            y += 15f * unit
        }
    }
}
