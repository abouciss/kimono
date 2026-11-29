package app.kimono.prayer

import app.kimono.data.Platform
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/*
 * 礼 Times' notifications, kept on the phone: which prayers ring, at the
 * adhan, the iqama or both, a reminder some minutes before, and with sound or
 * without. The phone schedules them itself from the kept timetable (a rolling
 * window, as iOS holds 64 at most), so they come with the app closed and
 * offline; every new timetable, place or setting schedules them again.
 */

@Serializable
data class PrayerAlertSettings(
    /** The prayers that ring, by name (Fajr, Sunrise, Dhuhr, Asr, Maghrib, Isha); none by default. */
    val prayers: List<String> = emptyList(),
    /** Rings at the adhan. */
    val adhan: Boolean = true,
    /** Rings at the iqama too, where the mosque gives one (with the adhan off, the adhan stands in where it gives none). */
    val iqama: Boolean = false,
    /** Minutes before, for a reminder as well; 0 for none. */
    val before: Int = 0,
    /** "default" or "silent". */
    val sound: String = DEFAULT,
) {
    val on: Boolean get() = prayers.isNotEmpty()
    val silent: Boolean get() = sound == SILENT

    companion object {
        const val DEFAULT = "default"
        const val SILENT = "silent"
        val names = listOf("Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha")
        val reminders = listOf(0, 5, 10, 15, 30)
    }
}

/** One notification, ready for the phone to schedule. */
class PrayerAlert(
    /** Stable for the same prayer, time and kind, so scheduling again replaces it. */
    val id: String,
    /** Milliseconds since 1970. */
    val at: Long,
    val title: String,
    val body: String,
    val silent: Boolean,
)

object PrayerAlerts {
    const val KEY = "kimono.times.alerts"
    /** iOS keeps 64 pending at most; a few spare for anything else. */
    const val WINDOW = 60

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val lock = Mutex()

    suspend fun read(platform: Platform): PrayerAlertSettings =
        platform.readKept(KEY)?.let { runCatching { json.decodeFromString<PrayerAlertSettings>(it) }.getOrNull() } ?: PrayerAlertSettings()

    suspend fun save(platform: Platform, settings: PrayerAlertSettings) {
        platform.keep(KEY, if (settings == PrayerAlertSettings()) null else json.encodeToString(PrayerAlertSettings.serializer(), settings))
        reschedule(platform)
    }

    /** Schedules the coming notifications again, from what's kept; [after] drops any at or before it. */
    suspend fun reschedule(platform: Platform, after: Instant = Clock.System.now()) = lock.withLock {
        val settings = read(platform)
        val table = if (settings.on) Prayers.readKept(platform)?.timetable else null
        platform.prayerAlerts(if (table == null) emptyList() else plan(table, settings, after, platform.clock24))
    }

    /** The notifications after [now], soonest first, at most [limit]. */
    fun plan(table: Timetable, settings: PrayerAlertSettings, now: Instant, h24: Boolean = true, limit: Int = WINDOW): List<PrayerAlert> {
        if (!settings.on) return emptyList()
        val zone = runCatching { TimeZone.of(table.timezone) }.getOrNull() ?: return emptyList()
        /* From yesterday, for an iqama past midnight. */
        val from = now.toLocalDateTime(zone).date.minus(DatePeriod(days = 1))
        val out = mutableListOf<PrayerAlert>()
        for (day in table.days.sortedBy { it.date }) {
            val date = runCatching { LocalDate.parse(day.date) }.getOrNull() ?: continue
            if (date < from) continue
            val prayers = ScheduleBuilder.prayers(day, date, zone) ?: continue
            for (prayer in prayers) {
                if (prayer.name !in settings.prayers) continue
                val name = if (prayer.name == "Dhuhr" && date.dayOfWeek == kotlinx.datetime.DayOfWeek.FRIDAY && day.jumua.isNotEmpty()) "Jumu'a" else prayer.name
                val iqamaAt = prayer.iqamaAt.takeIf { settings.iqama }
                val adhan = settings.adhan || iqamaAt == null
                val iqamaTime = prayer.iqama?.let { Presentation.clock(it.padStart(5, '0'), h24) }
                val adhanTime = Presentation.clock(prayer.time, h24)
                fun add(id: String, at: Instant, title: String, said: String) {
                    if (at > now) out += PrayerAlert(id, at.toEpochMilliseconds(), title, listOf(said, table.place.name).joinToString(" · "), settings.silent)
                }
                val key = "times-${prayer.name}-${prayer.start.epochSeconds}"
                if (adhan) add("$key-adhan", prayer.start, name, adhanTime)
                if (iqamaAt != null) add("$key-iqama", iqamaAt, "$name iqama", "Iqama $iqamaTime")
                /* The reminder comes before the first of them. */
                if (settings.before > 0) {
                    val first = if (adhan || iqamaAt == null) prayer.start else iqamaAt
                    add("$key-before-${settings.before}", first - settings.before.minutes, "$name in ${settings.before} min",
                        if (adhan) adhanTime else "Iqama $iqamaTime")
                }
            }
        }
        return out.sortedBy { it.at }.take(limit)
    }
}
