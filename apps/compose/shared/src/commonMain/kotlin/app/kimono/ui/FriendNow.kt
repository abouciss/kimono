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
import app.kimono.theme.Kata
import coil3.compose.AsyncImage

/** Whether a friend's activity is on right now, so their portrait shows it. */
fun FriendActivity.isLiveNow() = live && (kind == "listening" || kind == "watching")

/**
 * 今 A friend, on something right now, the size of their portrait: the thing
 * itself sits on its corner (listening, the record turning with the album for
 * its label; watching, a small screen with the still and how far), and under
 * their name what it is. It opens the title; the web draws the same
 * (apps/portal components/friend-now.tsx).
 */
@Composable
fun FriendNow(a: FriendActivity, server: String?, onOpen: () -> Unit, modifier: Modifier = Modifier, size: Dp = 60.dp) {
    val pic = { url: String? -> url?.takeIf { it.isNotBlank() }?.let { if (it.startsWith("/") && server != null) server.trimEnd('/') + it else it } }
    val music = a.kind == "listening"
    val who = a.from.name.substringBefore(' ').ifBlank { a.from.username }
    val surface = MaterialTheme.colorScheme.surface
    Column(
        modifier.width(80.dp).clip(MaterialTheme.shapes.large).clickable(onClick = onOpen).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(size)) {
            Box(Modifier.fillMaxSize().border(2.dp, Kata.moss, CircleShape).padding(3.5.dp)) {
                Portrait(pic(a.from.picture), a.from.name, a.from.username, size - 7.dp)
            }
            if (music) Box(Modifier.align(Alignment.BottomEnd).offset(x = 8.dp, y = 6.dp).size(32.dp).clip(CircleShape).background(surface), contentAlignment = Alignment.Center) {
                Record(pic(a.cover), live = true, size = 28.dp, label = Kata.suo)
            } else Box(
                Modifier.align(Alignment.BottomEnd).offset(x = 12.dp, y = 4.dp).width(42.dp).height(27.dp).clip(RoundedCornerShape(5.dp)).background(surface).padding(2.dp)
                    .clip(RoundedCornerShape(4.dp)).background(Color(0xFF0D0B0A)),
            ) {
                pic(a.wide ?: a.cover)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                Box(Modifier.align(Alignment.BottomCenter).padding(start = 3.dp, end = 3.dp, bottom = 2.dp).fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp)).background(Color.White.copy(alpha = .3f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(((a.progress ?: 0.0).toFloat()).coerceIn(0f, 1f)).background(Color.White))
                }
            }
        }
        Text(who, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Box(Modifier.graphicsLayer { scaleX = .7f; scaleY = .7f }) { Bars(Kata.moss) }
            Text(a.title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
