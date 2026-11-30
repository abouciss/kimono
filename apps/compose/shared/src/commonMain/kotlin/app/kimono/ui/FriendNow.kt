package app.kimono.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.kimono.data.FriendActivity
import app.kimono.screens.Bars
import app.kimono.screens.Record
import coil3.compose.AsyncImage
import app.kimono.theme.Kata

/** Whether a friend's activity is on right now, so their portrait shows it. */
fun FriendActivity.isLiveNow() = live && (kind == "listening" || kind == "watching")

/** An activity as what its face shows, its pictures on [server] when they're the Portal's own. */
fun FriendActivity.onNow(server: String?): OnNow? = if (!isLiveNow()) null else OnNow(kind, (if (kind == "listening") cover else wide ?: cover)?.let { u -> if (u.startsWith("/") && server != null) server.trimEnd('/') + u else u }, progress)

/** The little moss bars and the title, under a name. */
@Composable
fun NowLine(title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(Modifier.graphicsLayer { scaleX = .7f; scaleY = .7f }) { Bars(Kata.moss) }
        Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A friend on something right now, as a tile the size of a portrait tile: their face, their name, what it is. It opens the title. */
@Composable
fun FriendNow(a: FriendActivity, server: String?, onOpen: () -> Unit, modifier: Modifier = Modifier, size: Dp = 60.dp) {
    val pic = a.from.picture?.let { u -> if (u.startsWith("/") && server != null) server.trimEnd('/') + u else u }
    Column(
        modifier.width(80.dp).clip(MaterialTheme.shapes.large).clickable(onClick = onOpen).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FriendFace(pic, a.from.name, a.from.username, size, a.onNow(server))
        Text(a.from.name.substringBefore(' ').ifBlank { a.from.username }, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        NowLine(a.title)
    }
}

/** What a face shows on its corner while they're on something: "listening" (the record, [art] its label) or "watching" (a screen, [art] the still). */
data class OnNow(val kind: String, val art: String?, val progress: Double? = null)

/**
 * 今 A friend's face in a friends list: their [Portrait], and while they're on
 * something, a moss ring and the thing itself on its corner (the record
 * turning, or a small screen with the still and how far). Only friends lists
 * show it; everywhere else a face is just a Portrait. The web draws the same
 * (apps/portal components/friend-now.tsx FriendFace).
 */
@Composable
fun FriendFace(picture: String?, name: String?, username: String?, size: Dp, now: OnNow?, modifier: Modifier = Modifier, behind: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surface) {
    if (now == null) { Portrait(picture, name, username, size, modifier); return }
    val dark = androidx.compose.ui.graphics.Color(0xFF0D0B0A)
    val white = androidx.compose.ui.graphics.Color.White
    Box(modifier.size(size)) {
        Box(Modifier.fillMaxSize().border(2.dp, Kata.moss, CircleShape).padding(size * .06f)) { Portrait(picture, name, username, size * .88f, shape = CircleShape) }
        if (now.kind == "listening") Box(Modifier.align(Alignment.BottomEnd).offset(x = size * .13f, y = size * .1f).size(size * .53f).clip(CircleShape).background(behind), contentAlignment = Alignment.Center) {
            Record(now.art, live = true, size = size * .47f, label = Kata.suo)
        } else Box(
            Modifier.align(Alignment.BottomEnd).offset(x = size * .2f, y = size * .07f).width(size * .7f).height(size * .45f).clip(RoundedCornerShape(5.dp)).background(behind).padding(2.dp)
                .clip(RoundedCornerShape(4.dp)).background(dark),
        ) {
            now.art?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            Box(Modifier.align(Alignment.BottomCenter).padding(start = 3.dp, end = 3.dp, bottom = 2.dp).fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp)).background(white.copy(alpha = .3f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth((now.progress ?: 0.0).toFloat().coerceIn(0f, 1f)).background(white))
            }
        }
    }
}
