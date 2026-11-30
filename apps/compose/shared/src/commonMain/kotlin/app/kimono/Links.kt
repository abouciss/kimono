package app.kimono

import io.ktor.http.Url
import io.ktor.http.decodeURLPart
import io.ktor.http.parseQueryString

/*
 * 縁 A Kimono address opened on the phone (a link in a message, say) opens
 * here when the app is installed: Android's App Links and iOS's Universal
 * Links hand it over, and it becomes the screen the website would show.
 * Only the paths the phones claim arrive (see the manifest and the portal's
 * .well-known files), so each one has a screen here.
 */

/** The app's route for a Kimono web address, or null when it isn't one the app shows. */
fun routeOfLink(link: String): String? {
    val url = runCatching { Url(link) }.getOrNull() ?: return null
    if (url.protocol.name != "https" && url.protocol.name != "http") return null
    val path = url.encodedPath.trimEnd('/')
    val query = url.parameters
    /* Kimono AI's place is its path (/code/<chat>, /code/connections); older links kept it in the hash (/code#w=<chat>). */
    val hash = parseQueryString(url.fragment)
    fun id(value: String?) = value?.takeIf { it.isNotBlank() && it.all { c -> c.isLetterOrDigit() || c == '-' || c == '_' } }
    return when {
        path.startsWith("/ai/c/") -> id(path.removePrefix("/ai/c/"))?.let { "ai/c/$it" }
        path.startsWith("/ai/a/") -> id(path.removePrefix("/ai/a/"))?.let { "ai/a/$it" }
        path == "/code" -> when {
            id(hash["w"]) != null -> "code/${hash["w"]}"
            hash["connections"] != null -> id(hash["app"])?.let { "ai/connections/$it" } ?: "ai/connections"
            hash["memory"] != null -> "ai/memory"
            hash["archived"] != null -> "ai/archived"
            hash["new"] != null -> id(hash["in"])?.let { "ai/new/$it" } ?: "ai/new"
            else -> "code"
        }
        path.startsWith("/code/") -> {
            val parts = path.removePrefix("/code/").split('/')
            val first = parts.getOrNull(0)
            when (first) {
                "new" -> id(query["in"])?.let { "ai/new/$it" } ?: "ai/new"
                "connections" -> id(parts.getOrNull(1))?.let { "ai/connections/$it" } ?: "ai/connections"
                "memory" -> "ai/memory"
                "archived" -> "ai/archived"
                else -> id(first)?.let { chat -> if (parts.getOrNull(1) == "app") "code/$chat/app" else "code/$chat" } ?: "code"
            }
        }
        /* Notes: /notes/<notebook>, /notes/<notebook or all>/<note>; an old /notes?n=<note> too. */
        path == "/notes" -> id(query["n"])?.takeIf { it != "new" }?.let { "note/$it" } ?: "notes"
        path.startsWith("/notes/") -> {
            val parts = path.removePrefix("/notes/").split('/')
            val place = id(parts.getOrNull(0))?.takeIf { it != "all" }
            val note = id(parts.getOrNull(1))?.takeIf { it != "new" }
            when {
                note != null -> "note/$note"
                place != null -> "notes/$place"
                else -> "notes"
            }
        }
        /* Drive's place is its path (/drive/shared, /drive/<space>/<folder>); older links kept it in the query. */
        path == "/drive" -> when {
            query["view"] == "shared" -> "drive/shared"
            id(query["folder"]) != null -> "folder/${query["folder"]}"
            id(query["space"]) != null -> "space/${query["space"]}"
            else -> "drive"
        }
        path.startsWith("/drive/") -> {
            val parts = path.removePrefix("/drive/").split('/')
            val first = parts.getOrNull(0)
            val second = id(parts.getOrNull(1))
            when {
                first == "shared" -> "drive/shared"
                first == "recent" || first == "trash" -> "drive"
                id(first) == null -> "drive"
                second != null && second != "settings" -> "folder/$second"
                else -> "space/$first"
            }
        }
        /* A book's page opens as its sheet over Books. */
        path == "/books" -> {
            BookAsk.key.value = query["b"]?.takeIf { it.isNotBlank() }
            if (query["tab"] == "shelf") "books/shelf" else "books"
        }
        /* Music: Deezer's numbers in the path (/music/song/3135556), a party by its id. */
        path == "/music" -> "music"
        path.startsWith("/music/") -> {
            val parts = path.removePrefix("/music/").split('/')
            val what = parts.getOrNull(0)
            val which = id(parts.getOrNull(1))
            when {
                what == "you" || what == "liked" || what == "history" || what == "search" || what == "downloads" -> "music/$what"
                which != null && what in setOf("song", "artist", "album", "playlist", "party") -> "music/$what/$which"
                else -> "music"
            }
        }
        path == "/times" || path == "/prayer" -> "prayer"
        path == "/account" -> "you"
        path == "/account/details" -> "details"
        path == "/account/devices" -> "devices"
        path == "/account/password" -> "password"
        path == "/account/settings" -> "settings"
        path == "/account/friends" -> "friends"
        path.startsWith("/account/people/") -> path.removePrefix("/account/people/").decodeURLPart().takeIf { Regex("[A-Za-z0-9._@-]{1,150}").matches(it) }?.let { "people/$it" }
        path == "/vpn" -> "vpn"
        path == "/vpn/people" -> "vpn/people"
        path == "/vpn/connect" -> "vpn/connect"
        else -> null
    }
}

/** A book a link asked for: Books opens its sheet, then clears it. */
object BookAsk { val key = kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }

/** Opens a Kimono web address in the app, once signed in. False when the app has no screen for it. */
fun openLink(link: String): Boolean {
    val route = routeOfLink(link) ?: return false
    Opening.route.value = route
    return true
}
