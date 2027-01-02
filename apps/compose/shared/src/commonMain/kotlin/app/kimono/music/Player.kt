package app.kimono.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.kimono.data.Music
import app.kimono.data.Platform
import app.kimono.data.QueueSource
import app.kimono.data.SongStatus
import app.kimono.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.pow

/**
 * 音 The player: one queue for all of Music, kept while you move between
 * screens and playing on with the phone locked. It plays the queue through,
 * and when it runs out carries on with songs like the last one. Your place is
 * saved, so the web (or another phone) picks up where you left off, and the
 * other way round.
 *
 * What's heard is told to the server when a song ends or you move on: only
 * the seconds actually played count, so seeking to the end isn't a listen.
 * In a listen party ([party]) the party holds the queue and its clock says
 * what plays; the controls act on it instead.
 */
class MusicPlayer(val music: Music, private val platform: Platform, val downloads: MusicDownloads, private val scope: CoroutineScope) : MusicAudioEvents {
    val audio: MusicAudio? = platform.musicAudio

    var tracks by mutableStateOf(emptyList<Track>()); private set
    var index by mutableIntStateOf(0); private set
    var source by mutableStateOf<QueueSource?>(null); private set
    /**
     * Beside [tracks], song for song: whether you queued it yourself (Play next, Add to queue). Those
     * are Playing Next, as Apple Music has it: they play before the rest of where you're playing from,
     * however many songs that has left. Kept on this device only; a party's queue has no folders.
     */
    private var mine by mutableStateOf(emptyList<Boolean>())
    /** Whether the song at [i] in the queue is one you queued (Playing Next). */
    fun queued(i: Int) = party == null && mine.getOrElse(i) { false }
    var playing by mutableStateOf(false); private set
    /** Waiting for audio: the first play of a song while the server fetches it, or buffering. */
    var waiting by mutableStateOf(false); private set
    /** A song being got for the first time: how far along. Null once it plays. */
    var arriving by mutableStateOf<SongStatus?>(null); private set
    var shuffle by mutableStateOf(false); private set
    var repeat by mutableStateOf("off"); private set
    /** Seconds into the song, as of the last tick (twice a second). */
    var position by mutableDoubleStateOf(0.0); private set
    var length by mutableDoubleStateOf(0.0); private set
    /** "kind:key" → down, up or love. */
    val ratings = mutableStateMapOf<String, String>()
    var toast by mutableStateOf<String?>(null)
    /** The song in full (the record, its lyrics, the queue). */
    var nowPlayingOpen by mutableStateOf(false)
    var party by mutableStateOf<MusicParty?>(null); internal set
    /** Who's listening (a username), to know whose party is whose. */
    var me: String? = null
    /** No connection: only what's downloaded plays, and the rest is passed over. */
    var offline by mutableStateOf(false)

    /** Whether [track] can play now: always online, and offline only once it's downloaded. */
    fun playable(track: Track) = !offline || downloads.here(track.key)

    /** Says the connection's back (or isn't): what failed to download for want of one is tried again. Offline, it looks for it again itself. */
    fun connected(on: Boolean) {
        val was = offline
        offline = !on
        if (on && was) downloads.retry(downloads.failed.value.filterValues { it.why == "No connection" }.keys)
        if (!on) watchConnection()
    }

    private var looking: Job? = null

    /**
     * Offline, the player looks for the connection itself, wherever you are in the app: soon at first,
     * then less often (3 s doubling to 30 s). Once it's back, "No connection" goes and held songs carry on.
     */
    private fun watchConnection() {
        if (looking?.isActive == true) return
        looking = scope.launch {
            var wait = 3_000L
            while (offline) {
                delay(wait)
                if (recheck()) break
                wait = (wait * 2).coerceAtMost(30_000L)
            }
        }
    }

    /** Asks Kimono now whether it answers (the cheapest question it has: its clock); says so and answers whether it does. */
    suspend fun recheck(): Boolean {
        val on = app.kimono.data.attempt { music.clock() }.isSuccess
        if (on) connected(true)
        return on
    }

    /**
     * Joins listen party [id] (one just started too) for as long as you're signed in. Not on the
     * screen that started it: that one's going would have stopped the party's timekeeping and events.
     */
    fun joinParty(id: String) { MusicParty(id, this, scope).start() }

    val queue: List<Track> get() = party?.view?.tracks ?: tracks
    val at: Int get() = party?.view?.index ?: index
    val current: Track? get() = queue.getOrNull(at)

    private var unshuffled: List<Track>? = null
    /** Where a song you queue goes: after the last of yours still to come, else straight after this one. */
    private fun afterYours(): Int = ((index + 1 until tracks.size).lastOrNull { mine.getOrElse(it) { false } } ?: index) + 1
    /** [list] in at [at], marked yours or not. */
    private fun insert(at: Int, list: List<Track>, yours: Boolean) {
        val flags = aligned()
        mine = flags.take(at) + List(list.size) { yours } + flags.drop(at)
        tracks = tracks.take(at) + list + tracks.drop(at)
    }
    /** [mine], made the length of [tracks] (songs added from elsewhere aren't yours). */
    private fun aligned() = if (mine.size == tracks.size) mine else (mine + List((tracks.size - mine.size).coerceAtLeast(0)) { false }).take(tracks.size)
    private var heardKey = ""
    private var heard = 0.0
    private var last = 0.0
    private var failures = 0
    private var loadSeq = 0
    private var restored = false
    private var loadedKey: String? = null
    /* A seek the engine may not have caught up with yet: where to, and when (ms). */
    private var seekedTo = -1.0
    private var seekedMark = kotlin.time.TimeSource.Monotonic.markNow()
    private var ticker: Job? = null
    private var asking: Job? = null
    private var toastJob: Job? = null

    init {
        audio?.events = this
        scope.launch {
            if (platform.readKept(AUTOPLAY) == "off") autoplay = false
            platform.readKept(PLACES)?.let { kept -> app.kimono.data.attempt { placesJson.decodeFromString<List<app.kimono.data.RecentPlace>>(kept) }.onSuccess { if (places.isEmpty()) places = it } }
            platform.readKept(SEARCHES)?.let { kept -> app.kimono.data.attempt { placesJson.decodeFromString<List<app.kimono.data.SearchFind>>(kept) }.onSuccess { if (searches.isEmpty()) searches = it } }
            platform.readKept(LOUDNESS)?.let { kept -> app.kimono.data.attempt { placesJson.decodeFromString<Map<String, Double>>(kept) }.onSuccess { kept -> kept.forEach { (k, v) -> if (k !in loudness) loudness[k] = v } } }
        }
    }

    /* ── Even volume ────────────────────────────────────────────────────── */

    /*
     * Every song comes out about as loud as the last: YouTube measures each one (dB over its
     * reference), and a loud master is turned down by as much. Kept on the phone, so a downloaded
     * song keeps its level offline. Until a song's is known, the last song's level stands.
     */
    private val loudness = LinkedHashMap<String, Double>()
    private var gain = 1f
    private fun gainOf(key: String): Float? = loudness[key]?.let { evenGain(it) }

    /** Asks the server how loud [key] is (it may only know a moment later); for the song playing, while it still is ([seq]). */
    private fun learnLoudness(key: String, seq: Int?) {
        if (offline || key in loudness) return
        scope.launch {
            for (wait in listOf(0L, 2_500L, 6_000L)) {
                if (wait > 0) delay(wait)
                if (seq != null && seq != loadSeq) return@launch
                val db = runCatching { music.status(key).loudness }.getOrNull() ?: continue
                loudness.remove(key); loudness[key] = db
                while (loudness.size > 4000) loudness.remove(loudness.keys.first())
                val keep = placesJson.encodeToString(loudness as Map<String, Double>)
                platform.keep(LOUDNESS, keep)
                if (key == loadedKey) { gain = evenGain(db); audio?.setGain(gain) }
                return@launch
            }
        }
    }

    /**
     * Infinite play (Apple Music's Autoplay): when the queue runs out, songs like the last one carry on.
     * [suggested] are the ones lined up to come next, shown under Up next while it's on.
     */
    var autoplay by mutableStateOf(true); private set
    private var suggested by mutableStateOf<List<Track>>(emptyList())
    private var suggestedFor by mutableStateOf<String?>(null)
    /** What Autoplay has lined up after the queue, while it still follows on from the queue's last song. */
    val lined: List<Track> get() = if (autoplay && suggestedFor != null && suggestedFor == tracks.lastOrNull()?.key) suggested else emptyList()

    fun toggleAutoplay() {
        autoplay = !autoplay
        val on = autoplay
        scope.launch { platform.keep(AUTOPLAY, if (on) null else "off") }
        if (on) suggest() else { suggested = emptyList(); suggestedFor = null }
    }

    /** Lines up songs like the queue's last, once only a couple are left to play. */
    private fun suggest() {
        if (!autoplay || party != null || repeat != "off" || offline) return
        val list = tracks
        if (list.isEmpty() || list.size - index - 1 > 3) { suggested = emptyList(); suggestedFor = null; return }
        val last = list.last()
        if (suggestedFor == last.key) return
        suggestedFor = last.key
        suggested = emptyList()
        scope.launch {
            app.kimono.data.attempt { music.radio(last.key, list.map { it.key }) }
                .onSuccess { more -> if (suggestedFor == last.key) suggested = more.take(25) }
                .onFailure { if (suggestedFor == last.key) suggestedFor = null }
        }
    }

    /** Plays one of the songs Autoplay lined up: they join the queue up to it, and it plays. */
    fun playSuggested(at: Int) {
        val more = lined
        if (at !in more.indices) return
        val last = tracks.lastOrNull()
        val start = tracks.size
        mine = aligned() + List(more.size) { false }
        tracks = tracks + more
        suggested = emptyList(); suggestedFor = null
        last?.let { source = QueueSource("radio", it.key, "Like ${it.title}") }
        jump(start + at)
    }

    /** Playlists and albums you played from lately, newest first: Listen again shows them beside the songs. */
    var places by mutableStateOf<List<app.kimono.data.RecentPlace>>(emptyList()); private set

    private fun visited(from: QueueSource?, list: List<Track>) {
        if (from == null || from.kind !in setOf("playlist", "album") || from.id.isBlank()) return
        val p = app.kimono.data.RecentPlace(from.kind, from.id, from.title, list.mapNotNull { it.cover }.distinct().take(4))
        places = (listOf(p) + places.filterNot { it.kind == p.kind && it.id == p.id }).take(8)
        val keep = placesJson.encodeToString(places)
        scope.launch { platform.keep(PLACES, keep) }
    }

    /** What you opened or played from search lately, newest first: Search shows them while its field is empty, as Apple Music's Recently Searched. */
    var searches by mutableStateOf<List<app.kimono.data.SearchFind>>(emptyList()); private set

    /** Puts [find] at the top of Recently Searched, once, keeping the last twenty. */
    fun searched(find: app.kimono.data.SearchFind) {
        searches = (listOf(find) + searches.filterNot { it.kind == find.kind && it.key == find.key }).take(20)
        keepSearches()
    }

    /** Takes one off Recently Searched, or all of them. */
    fun forgetSearch(find: app.kimono.data.SearchFind?) {
        searches = if (find == null) emptyList() else searches.filterNot { it.kind == find.kind && it.key == find.key }
        keepSearches()
    }

    private fun keepSearches() {
        val keep = searches.takeIf { it.isNotEmpty() }?.let { placesJson.encodeToString(it) }
        scope.launch { platform.keep(SEARCHES, keep) }
    }

    /** The hour where the phone is, for Home's greeting. */
    fun localHour(): Int {
        val now = kotlin.time.Clock.System.now().toEpochMilliseconds()
        return (((now + platform.utcOffsetMillis(now)) / 3_600_000) % 24).toInt()
    }
    val reduceMotion get() = platform.reduceMotion

    /** Sends a Music address through the phone's share sheet. */
    fun share(path: String) = platform.share(music.webUrl(path))

    fun say(text: String) {
        toast = text
        toastJob?.cancel()
        toastJob = scope.launch { delay(3200); if (toast == text) toast = null }
    }

    /* ── Loading and the clock ──────────────────────────────────────────── */

    /** Whether the audio has [key] loaded and ready: a party starting on it needn't load it again. */
    internal fun holds(key: String) = loadedKey == key && !waiting && audio?.isReady == true

    /** Loads [track] and plays it unless told not to. Party loads go through here too. */
    internal fun load(track: Track, autoplay: Boolean, at: Double = 0.0) {
        val engine = audio ?: run { say("This phone can't play music."); return }
        report()
        heardKey = track.key; heard = 0.0; last = at
        loadedKey = track.key
        position = at; length = track.duration
        val seq = ++loadSeq
        val local = downloads.fileOf(track.key)
        waiting = autoplay
        arriving = null
        queuedKey = null; queueSeq++
        gainOf(track.key)?.let { gain = it }
        engine.setGain(gain)
        learnLoudness(track.key, seq)
        scope.launch {
            val headers = if (local != null) emptyMap() else runCatching { mapOf("Authorization" to "Bearer ${music.session.bearer()}") }.getOrElse { emptyMap() }
            if (seq != loadSeq) return@launch
            engine.load(if (local != null) "file://$local" else music.streamUrl(track.key), headers, at, autoplay, infoOf(track))
        }
        if (local == null && autoplay) watchArrival(track.key, seq)
        startTicker()
    }

    private fun infoOf(t: Track) = NowPlayingInfo(t.title, t.byline, t.album?.title.orEmpty(), t.cover, t.duration, canSkip = true)

    /* The first play of a song can take a few seconds while the server fetches it: say how far along. */
    private fun watchArrival(key: String, seq: Int) {
        asking?.cancel()
        asking = scope.launch {
            delay(900)
            while (seq == loadSeq && !playing) {
                val s = runCatching { music.status(key) }.getOrNull()
                if (seq != loadSeq || playing) break
                arriving = s?.takeIf { it.stage != "ready" }
                delay(800)
            }
            arriving = null
        }
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            var saved = 0
            while (true) {
                val engine = audio ?: break
                val now = engine.position
                val step = now - last
                if (engine.isPlaying && step > 0 && step < 1.5) heard += step
                last = now
                position = now
                /* Deezer's length is the song's; a stream still arriving can be misjudged by the player. */
                length = current?.duration?.takeIf { it > 0 } ?: engine.duration.takeIf { it > 0 } ?: length
                if (engine.isPlaying && ++saved >= 30) { saved = 0; save() }
                planNext()
                delay(500)
            }
        }
    }

    /** Tells the server what was heard of the song now ending, if it was really listened to. */
    private fun report() {
        val key = heardKey
        val seconds = heard
        heardKey = ""; heard = 0.0
        if (key.isNotEmpty() && seconds >= 1 && party == null) scope.launch { music.played(key, seconds.toInt()) }
    }

    /* ── No gap between songs ───────────────────────────────────────────── */

    /*
     * In a song's last half minute the next one is readied in a second player, which takes over the
     * instant this one ends: an album plays through as it was made. The queue changing (a song
     * added, shuffle, repeat, a party) lets the readied one go and readies the right one instead.
     */
    private var queuedKey: String? = null
    private var queueSeq = 0

    /** The song that plays when this one ends by itself, as [advance] picks it, and the queue it's in (Autoplay's joins it). */
    private fun upNext(): Pair<Int, List<Track>>? {
        val list = tracks
        val i = index
        if (repeat == "one" || list.isEmpty()) return null
        if (offline) {
            val ahead = (i + 1 until list.size).firstOrNull { playable(list[it]) }
                ?: if (repeat == "all") (0 until i).firstOrNull { playable(list[it]) } else null
            return ahead?.let { it to list }
        }
        if (i + 1 < list.size) return (i + 1) to list
        if (repeat == "all") return 0 to list
        val more = lined.takeIf { it.isNotEmpty() } ?: return null
        return (i + 1) to (list + more)
    }

    private fun planNext() {
        val engine = audio ?: return
        val next = if (party == null) upNext()?.let { (n, list) -> list[n] } else null
        if (queuedKey != null && next?.key != queuedKey) { engine.clearNext(); queuedKey = null; queueSeq++ }
        if (next == null || queuedKey != null || !playing || !engine.isReady) return
        if (length <= 0 || length - position > 30) return
        queuedKey = next.key
        val seq = ++queueSeq
        val local = downloads.fileOf(next.key)
        learnLoudness(next.key, null)
        scope.launch {
            val headers = if (local != null) emptyMap() else runCatching { mapOf("Authorization" to "Bearer ${music.session.bearer()}") }.getOrElse { emptyMap() }
            if (seq != queueSeq) return@launch
            engine.queueNext(next.key, if (local != null) "file://$local" else music.streamUrl(next.key), headers, infoOf(next), gainOf(next.key) ?: gain)
        }
    }

    override fun movedOn(id: String) {
        val step = if (party == null) upNext() else null
        queuedKey = null
        if (step == null || step.second.getOrNull(step.first)?.key != id) { scope.launch { advance(false) }; return }
        val (n, list) = step
        report()
        if (list.size != tracks.size) {
            tracks.lastOrNull()?.let { source = QueueSource("radio", it.key, "Like ${it.title}") }
            mine = aligned() + List(list.size - tracks.size) { false }
            tracks = list
            suggested = emptyList(); suggestedFor = null
        }
        index = n
        val track = list[n]
        val seq = ++loadSeq
        heardKey = track.key; heard = 0.0; last = 0.0
        loadedKey = track.key
        position = 0.0; length = track.duration
        waiting = false; arriving = null; failures = 0
        gainOf(track.key)?.let { gain = it }
        audio?.setGain(gain)
        learnLoudness(track.key, seq)
        upcoming(); save()
    }

    /* ── What the audio says ────────────────────────────────────────────── */

    override fun changed(playing: Boolean, buffering: Boolean) {
        val was = this.playing
        this.playing = playing
        waiting = buffering
        if (playing && !buffering) { failures = 0; arriving = null }
        if (was != playing && party == null) save()
    }

    override fun ready() { party?.loaded() }

    override fun ended() {
        if (party != null) return
        scope.launch { advance(false) }
    }

    override fun failed() {
        waiting = false
        arriving = null
        if (party != null) { say("That song won't play here; the party carries on."); return }
        failures++
        val song = current
        scope.launch {
            /* Not here and no answer: the phone's offline. Downloaded songs play on, the rest are passed over. */
            if (song != null && !downloads.here(song.key) && app.kimono.data.attempt { music.status(song.key) }.exceptionOrNull()?.message == app.kimono.data.OFFLINE) {
                connected(false)
                if (tracks.drop(index + 1).any { downloads.here(it.key) }) { say("Offline · playing your downloads"); failures = 0; advance(true) }
                else { audio?.pause(); say("Offline · only downloaded songs play") }
                return@launch
            }
            say(song?.let { "“${it.title}” won't play right now." } ?: "That won't play right now.")
            /* One song failing moves on; several in a row is the server, and waits for you. */
            if (failures < 3) { delay(1200); advance(true) }
        }
    }

    override fun remote(command: String, value: Double) {
        when (command) {
            "play" -> if (current == null) playWhereLeft() else if (!playing) toggle()
            "pause" -> if (playing) toggle()
            "toggle" -> toggle()
            "next" -> next()
            "prev" -> prev()
            "seek" -> seek(value)
        }
    }

    /* ── Controls ───────────────────────────────────────────────────────── */

    fun play(list: List<Track>, start: Int = 0, from: QueueSource? = null, shuffled: Boolean? = null) {
        if (list.isEmpty()) return
        party?.let { p -> p.replace(list.drop(start.coerceIn(0, list.lastIndex))); return }
        failures = 0
        unshuffled = null
        if (shuffled != null) shuffle = shuffled
        var order = list
        var i = start.coerceIn(0, list.lastIndex)
        if (!playable(list[i])) {
            val kept = (list.indices.drop(i) + list.indices.take(i)).firstOrNull { playable(list[it]) }
            if (kept == null) { say("Offline · download songs to play them with no connection"); return }
            i = kept
        }
        if (shuffle) {
            unshuffled = list
            order = listOf(list[i]) + list.filterIndexed { n, _ -> n != i }.shuffled()
            i = 0
        }
        tracks = order; mine = List(order.size) { false }; index = i; source = from
        visited(from, list)
        load(order[i], true)
        upcoming()
        save()
    }

    /**
     * A song picked from a list: on your own it plays the list from there; listening
     * together it joins the party's queue, so no one's song is cut off.
     */
    fun pick(list: List<Track>, start: Int, from: QueueSource? = null) {
        party?.let { p -> list.getOrNull(start)?.let { p.add(listOf(it), "end") }; return }
        play(list, start, from)
    }

    /** One song and then songs like it (a song picked from search): the rest come in as soon as the server has them. */
    fun playWithRadio(track: Track) {
        if (party != null) { pick(listOf(track), 0); return }
        if (offline) { play(listOf(track)); return }
        play(listOf(track), 0, QueueSource("radio", track.key, "Like ${track.title}"))
        scope.launch {
            val more = runCatching { music.radio(track.key, listOf(track.key)) }.getOrNull().orEmpty()
            /* Only if it's still this queue: you may have picked something else meanwhile. */
            if (more.isEmpty() || tracks.firstOrNull()?.key != track.key || source?.kind != "radio") return@launch
            val fresh = more.filter { m -> tracks.none { it.key == m.key } }
            mine = aligned() + List(fresh.size) { false }
            tracks = tracks + fresh
            upcoming(); save()
        }
    }

    /** The next two get ready on the server now, so they start the moment this one ends. */
    private fun upcoming() {
        val next = tracks.drop(index + 1).take(2).map { it.key }.filter { !downloads.here(it) }
        if (next.isNotEmpty()) scope.launch { music.ready(next) }
        suggest()
    }

    /**
     * Play with nothing here yet (the car, headphones, the Assistant): picks up the queue as you
     * left it on any device and plays it.
     */
    fun playWhereLeft() {
        if (current != null || party != null) { if (!playing) toggle(); return }
        scope.launch {
            restored = true
            val q = runCatching { music.queue() }.getOrNull()
            if (q == null || q.tracks.isEmpty()) { say("Nothing to pick up · choose something to play"); return@launch }
            if (tracks.isEmpty()) {
                tracks = q.tracks; mine = List(q.tracks.size) { false }; index = q.index.coerceIn(0, q.tracks.lastIndex); source = q.source; shuffle = q.shuffle; repeat = q.repeat
                position = q.position; length = q.tracks[index].duration
            }
            if (!playing) toggle()
        }
    }

    fun toggle() {
        party?.let { it.toggle(); return }
        val engine = audio ?: return
        val t = current ?: return
        if (engine.isPlaying) engine.pause()
        else if (loadedKey != t.key) load(t, true, position)
        else { waiting = !engine.isReady; engine.play() }
    }

    fun next() { party?.let { it.next(); return }; scope.launch { advance(true) } }

    fun prev() {
        party?.let { it.prev(); return }
        if (position > 3 || index == 0) { seek(0.0); return }
        index -= 1
        load(tracks[index], true)
        save()
    }

    fun seek(seconds: Double) {
        party?.let { it.seek(seconds); return }
        val t = current ?: return
        if (loadedKey != t.key) { position = seconds; return }
        audio?.seek(seconds)
        position = seconds; last = seconds
        seekedTo = seconds; seekedMark = kotlin.time.TimeSource.Monotonic.markNow()
    }

    /**
     * Seconds into the song right now, read from the engine rather than the
     * twice-a-second tick: for what follows the music closely (the lyrics).
     * Just after a seek, an engine still reporting the old place is ignored.
     */
    fun livePosition(): Double {
        val engine = audio ?: return position
        if (loadedKey != current?.key) return position
        val now = engine.position
        if (seekedTo >= 0) {
            val since = seekedMark.elapsedNow().inWholeMilliseconds / 1000.0
            if (since < 2.0 && kotlin.math.abs(now - seekedTo) > since + .75) return seekedTo + if (engine.isPlaying) since else 0.0
            if (since >= 2.0) seekedTo = -1.0
        }
        return now
    }

    fun jump(to: Int) {
        party?.let { it.jump(to); return }
        if (to !in tracks.indices) return
        /* Past songs you queued: they stay Playing Next, after the one you chose, as on Apple Music. */
        val flags = aligned()
        val passed = (index + 1 until to).filter { flags[it] }
        if (passed.isNotEmpty()) {
            val kept = tracks.filterIndexed { i, _ -> i !in passed }
            val keptFlags = flags.filterIndexed { i, _ -> i !in passed }
            val at = to - passed.size
            tracks = kept.take(at + 1) + passed.map { tracks[it] } + kept.drop(at + 1)
            mine = keptFlags.take(at + 1) + List(passed.size) { true } + keptFlags.drop(at + 1)
            index = at
            load(tracks[at], true)
            upcoming(); save(); return
        }
        index = to
        load(tracks[to], true)
        upcoming(); save()
    }

    fun playNext(list: List<Track>) {
        party?.let { it.add(list, "next"); return }
        if (tracks.isEmpty()) { play(list); return }
        insert(index + 1, list, yours = true)
        say(if (list.size == 1) "Playing next" else "${list.size} songs play next")
        save(); suggest()
    }

    /** Plays these at once, keeping what was coming after them: a listen party's "Play now". */
    fun playNow(list: List<Track>) {
        party?.let { it.add(list, "now"); return }
        if (tracks.isEmpty()) { play(list); return }
        insert(index + 1, list, yours = true)
        index += 1
        load(tracks[index], true)
        upcoming(); save()
    }

    fun addToQueue(list: List<Track>) {
        party?.let { it.add(list, "end"); return }
        if (tracks.isEmpty()) { play(list); return }
        /* Ahead of the rest of where you're playing from, behind the others you queued. */
        insert(afterYours(), list, yours = true)
        say(if (list.size == 1) "Added to the queue" else "${list.size} songs added to the queue")
        save(); suggest()
    }

    fun remove(at: Int) {
        party?.let { it.remove(at); return }
        if (at !in tracks.indices || at == index) return
        mine = aligned().filterIndexed { i, _ -> i != at }
        tracks = tracks.filterIndexed { i, _ -> i != at }
        if (at < index) index -= 1
        save(); suggest()
    }

    /**
     * Empties what's up next, keeping the song playing: [yours] true takes out only the songs you
     * queued (Playing Next), false only the rest of where you're playing from, null both. A listen
     * party's queue is everyone's, so it's left alone.
     */
    fun clearQueue(yours: Boolean? = null) {
        if (party != null || tracks.size <= index + 1) return
        val flags = aligned()
        val gone = (index + 1 until tracks.size).filter { yours == null || flags[it] == yours }.toSet()
        if (gone.isEmpty()) return
        tracks = tracks.filterIndexed { i, _ -> i !in gone }
        mine = flags.filterIndexed { i, _ -> i !in gone }
        /* Shuffle off later shouldn't bring the cleared songs back. */
        if (yours != true) unshuffled = null
        say(if (yours == true) "Playing Next cleared" else "Queue cleared")
        save(); suggest()
    }

    fun move(from: Int, to: Int) {
        party?.let { it.move(from, to); return }
        if (from !in tracks.indices || to !in tracks.indices || from == to) return
        val list = tracks.toMutableList()
        val t = list.removeAt(from)
        list.add(to, t)
        val flags = aligned().toMutableList()
        flags.removeAt(from)
        flags.add(to, false)
        index = when {
            from == index -> to
            from < index && to >= index -> index - 1
            from > index && to <= index -> index + 1
            else -> index
        }
        /* Dropped among songs you queued it's yours; among the rest it's theirs: the folder above it says, else the one below. */
        flags[to] = if (to - 1 > index) flags[to - 1] else flags.getOrElse(to + 1) { false }
        tracks = list; mine = flags
        save(); suggest()
    }

    fun toggleShuffle() {
        val on = !shuffle
        shuffle = on
        val now = current
        val flags = aligned()
        val yours = (index + 1 until tracks.size).filter { flags[it] }.map { tracks[it] }
        if (on) {
            /* Songs you queued keep their turn: only the rest is shuffled. */
            unshuffled = tracks.filterIndexed { i, _ -> i <= index || !flags[i] }
            val rest = tracks.filterIndexed { i, _ -> i > index && !flags[i] }.shuffled()
            tracks = tracks.take(index + 1) + yours + rest
            mine = flags.take(index + 1) + List(yours.size) { true } + List(rest.size) { false }
        } else unshuffled?.let { original ->
            val at = now?.let { c -> original.indexOfFirst { it.key == c.key }.takeIf { it >= 0 } } ?: 0
            tracks = original.take(at + 1) + yours + original.drop(at + 1)
            mine = List(at + 1) { false } + List(yours.size) { true } + List(original.size - at - 1) { false }
            index = at
            unshuffled = null
        }
        save()
    }

    fun cycleRepeat() { repeat = when (repeat) { "off" -> "all"; "all" -> "one"; else -> "off" }; save() }

    private suspend fun advance(byUser: Boolean) {
        val list = tracks
        val i = index
        if (repeat == "one" && !byUser) { list.getOrNull(i)?.let { load(it, true) }; return }
        if (offline) {
            /* Offline: on to the next song that's here, round again on repeat. */
            val ahead = (i + 1 until list.size).firstOrNull { playable(list[it]) }
                ?: if (repeat == "all") (0..i).firstOrNull { playable(list[it]) } else null
            if (ahead == null) { audio?.pause(); say("That's all your downloads in this queue"); return }
            index = ahead; load(list[ahead], true); save(); return
        }
        if (i + 1 < list.size) { index = i + 1; load(list[i + 1], true); upcoming(); save(); return }
        if (repeat == "all" && list.isNotEmpty()) { index = 0; load(list[0], true); save(); return }
        /* The end of the queue: with infinite play on, carry on with songs like the last one. */
        val lastSong = list.getOrNull(i) ?: return
        if (!autoplay) { audio?.pause(); say("That's the end of the queue."); return }
        val ready = suggested.takeIf { suggestedFor == lastSong.key && it.isNotEmpty() }
        suggested = emptyList(); suggestedFor = null
        val more = ready ?: runCatching { music.radio(lastSong.key, list.map { it.key }) }.getOrNull()
        if (more.isNullOrEmpty()) { audio?.pause(); if (more == null) say("Nothing more to play right now."); return }
        mine = aligned() + List(more.size) { false }
        tracks = list + more
        source = QueueSource("radio", lastSong.key, "Like ${lastSong.title}")
        index = i + 1
        load(tracks[index], true)
        upcoming(); save()
    }

    /** Takes over a queue without stopping what's playing: what leaving a party leaves you with. */
    internal fun adopt(list: List<Track>, at: Int, from: QueueSource?) {
        tracks = list; mine = List(list.size) { false }; index = at.coerceIn(0, (list.size - 1).coerceAtLeast(0)); source = from
        save()
    }

    /* ── Ratings: the marks are the save (liked keeps up and love) ─────── */

    fun ratingOf(kind: String, key: String): String? = ratings["$kind:$key"]

    fun rate(kind: String, key: String, rating: String?) {
        val was = ratings["$kind:$key"]
        if (rating == null) ratings.remove("$kind:$key") else ratings["$kind:$key"] = rating
        scope.launch {
            runCatching { music.rate(kind, key, rating) }.onFailure {
                if (was == null) ratings.remove("$kind:$key") else ratings["$kind:$key"] = was
                say("That rating didn't save.")
            }
        }
        if (kind == "track" && rating != null && rating != "down" && was == null) say("Saved to your liked songs")
    }

    /* ── Your place, on every device ────────────────────────────────────── */

    /** Picks up the queue as you left it anywhere, ready but not playing. */
    fun restore() {
        if (restored) return
        restored = true
        scope.launch {
            runCatching { music.ratings() }.getOrNull()?.let { all -> ratings.clear(); all.forEach { ratings["${it.kind}:${it.key}"] = it.rating } }
        }
        scope.launch {
            val q = runCatching { music.queue() }.getOrNull() ?: return@launch
            if (q.tracks.isEmpty() || tracks.isNotEmpty()) return@launch
            tracks = q.tracks; mine = List(q.tracks.size) { false }; index = q.index.coerceIn(0, q.tracks.lastIndex); source = q.source; shuffle = q.shuffle; repeat = q.repeat
            position = q.position; length = q.tracks[index].duration
        }
    }

    fun save() {
        if (!restored || party != null) return
        val list = tracks
        if (list.isEmpty()) return
        val from = (index - 50).coerceAtLeast(0)
        val keys = list.drop(from).take(500).map { it.key }
        val at = kotlin.time.Clock.System.now().toEpochMilliseconds()
        val pos = audio?.position ?: position
        val on = audio?.isPlaying == true
        scope.launch { music.saveQueue(keys, index - from, pos, shuffle, repeat, source, on, at) }
    }

    /** Puts the player away: the music stops and the queue is emptied, here and on every device, so nothing waits at the foot of the screen. */
    fun close() {
        report()
        party?.leave(keepPlaying = false)
        audio?.stop()
        ticker?.cancel(); ticker = null
        loadedKey = null
        playing = false; waiting = false; arriving = null; nowPlayingOpen = false
        tracks = emptyList(); mine = emptyList(); index = 0; position = 0.0; length = 0.0; source = null; unshuffled = null
        if (restored) scope.launch { music.saveQueue(emptyList(), 0, 0.0, shuffle, repeat, null, false, kotlin.time.Clock.System.now().toEpochMilliseconds()) }
    }

    /** Signing out or leaving: stops and lets the system's controls go. */
    fun stop() {
        report(); save()
        party?.leave(keepPlaying = false)
        audio?.stop()
        ticker?.cancel(); ticker = null
        loadedKey = null
        playing = false
    }
}

private const val PLACES = "kimono.music.places"
private const val AUTOPLAY = "kimono.music.autoplay"
private const val SEARCHES = "kimono.music.searched"
private const val LOUDNESS = "kimono.music.loudness"

/** How far to turn a song down for even volume, from its loudness (dB over YouTube's reference): only down, never up, as the web does. */
internal fun evenGain(loudness: Double): Float = 10.0.pow(-loudness.coerceIn(0.0, 20.0) / 20).toFloat()
private val placesJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
