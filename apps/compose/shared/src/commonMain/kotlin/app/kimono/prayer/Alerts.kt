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
 * adhan or the iqama, a reminder some minutes before, and with sound or
 * without. The phone schedules them itself from the kept timetable (a rolling
 * window, as iOS holds 64 at most), so they come with the app closed and
 * offline; every new timetable, place or setting schedules them again.
 */

@Serializable
data class PrayerAlertSettings(
    /** The prayers that ring, by name (Fajr, Sunrise, Dhuhr, Asr, Maghrib, Isha); none by default. */
    val prayers: List<String> = emptyList(),
    /** "adhan" or "iqama" (the iqama where the mosque gives one, else the adhan). */
    val at: String = ADHAN,
    /** Minutes before, for a reminder as well; 0 for none. */
    val before: Int = 0,
    /** "default" or "silent". */
    val sound: String = DEFAULT,
) {
    val on: Boolean get() = prayers.isNotEmpty()
    val silent: Boolean get() = sound == SILENT

    companion object {
        const val ADHAN = "adhan"
        const val IQAMA = "iqama"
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
                val iqama = settings.at == PrayerAlertSettings.IQAMA && prayer.iqamaAt != null
                val at = if (iqama) prayer.iqamaAt!! else prayer.start
                val time = Presentation.clock(if (iqama) prayer.iqama!!.padStart(5, '0') else prayer.time, h24)
                val name = if (prayer.name == "Dhuhr" && date.dayOfWeek == kotlinx.datetime.DayOfWeek.FRIDAY && day.jumua.isNotEmpty()) "Jumu'a" else prayer.name
                val kind = if (iqama) "iqama" else "adhan"
                if (at > now) out += PrayerAlert("times-${prayer.name}-${at.epochSeconds}-$kind", at.toEpochMilliseconds(), name,
                    listOfNotNull(if (iqama) "Iqama $time" else time, table.place.name).joinToString(" · "), settings.silent)
                if (settings.before > 0) {
                    val early = at - settings.before.minutes
                    if (early > now) out += PrayerAlert("times-${prayer.name}-${at.epochSeconds}-$kind-${settings.before}", early.toEpochMilliseconds(),
                        "$name in ${settings.before} min", listOfNotNull(if (iqama) "Iqama $time" else time, table.place.name).joinToString(" · "), settings.silent)
                }
            }
        }
        return out.sortedBy { it.at }.take(limit)
    }
}
