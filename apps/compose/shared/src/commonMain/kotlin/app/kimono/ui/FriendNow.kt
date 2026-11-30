package app.kimono.ui

import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kimono.data.FriendActivity
import app.kimono.screens.Bars
import app.kimono.screens.Sleeve
import app.kimono.theme.Kata
import coil3.compose.AsyncImage

/** Whether a friend's activity is on right now, so it's worth a card of its own. */
fun FriendActivity.isLiveNow() = live && (kind == "listening" || kind == "watching")

/**
 * 今 A friend, on something right now: the thing itself beside their name.
 * Listening, the record slides out of its sleeve and turns over a wash of the
 * cover's colours; watching, a small screen holds the show's still with how
 * far they are. Their portrait opens their profile, the rest the title.
 * The web draws the same card (apps/portal components/friend-now.tsx).
 */
@Composable
fun FriendNow(a: FriendActivity, server: String?, onPerson: () -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val pic = { url: String? -> url?.takeIf { it.isNotBlank() }?.let { if (it.startsWith("/") && server != null) server.trimEnd('/') + it else it } }
    val music = a.kind == "listening"
    val who = a.from.name.substringBefore(' ').ifBlank { a.from.username }
    val art = pic(if (music) a.cover else a.wide ?: a.cover)
    val night = Color(0xFF16110E)
    val ground = if (music) night else androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surfaceContainerHigh, Color(0xFF120F0D), .3f)
    val ink = if (music) Color.White else MaterialTheme.colorScheme.onSurface
    Box(modifier.width(304.dp).height(108.dp).clip(RoundedCornerShape(26.dp)).background(ground).clickable(onClick = onOpen)) {
        if (music && art != null) AsyncImage(art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.8f; scaleY = 1.8f; alpha = .55f }.blur(30.dp))
        Row(Modifier.fillMaxSize().padding(start = 14.dp, end = 16.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (music) Box(Modifier.width(110.dp)) { Sleeve(art, live = true, side = 70.dp) }
            else Screen(art, (a.progress ?: 0.0).toFloat())
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Bars(if (music) Color.White else Kata.moss)
                    Text("$who · ${if (music) "Listening" else "Watching"}", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = ink.copy(alpha = .78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(a.title, style = MaterialTheme.typography.titleMedium.copy(fontFamily = MaterialTheme.typography.headlineSmall.fontFamily, fontSize = 17.sp, lineHeight = 20.sp), color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val under = if (music) a.subtitle else a.label
                if (!under.isNullOrBlank()) Text(under, style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = .72f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        /* Their portrait, set on the corner of the thing. */
        Box(Modifier.align(Alignment.BottomStart).offset(x = 6.dp, y = (-6).dp).size(31.dp).clip(CircleShape).background(ground).clickable(onClick = onPerson), contentAlignment = Alignment.Center) {
            Portrait(pic(a.from.picture), a.from.name, a.from.username, 26.dp)
        }
    }
}

/** A small screen: the show's still, stopped where they are. */
@Composable
private fun Screen(still: String?, progress: Float) {
    Box(Modifier.width(112.dp).height(66.dp).shadow(12.dp, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0D0B0A))) {
        if (still != null) AsyncImage(still, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.align(Alignment.BottomCenter).padding(start = 6.dp, end = 6.dp, bottom = 5.dp).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = .3f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(Color.White))
        }
    }
}
