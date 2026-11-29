package app.kimono.prayer

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AlertsTest {
    private val place = PrayerPlace("mawaqit:test", "mawaqit", "Test mosque")
    private val table = Timetable(place, "America/Toronto", listOf(
        PrayerDay("2026-11-19", listOf("05:51", "07:11", "12:00", "14:19", "16:29", "17:59"), iqama = listOf("06:10", "12:15", "14:30", "16:34", "18:15")),
        PrayerDay("2026-11-20", listOf("05:52", "07:12", "12:00", "14:19", "16:28", "17:58"), jumua = listOf("12:30")),
    ))
    private fun at(text: String) = LocalDateTime.parse(text).toInstant(TimeZone.of(table.timezone))

    @Test fun offByDefault() = assertEquals(0, PrayerAlerts.plan(table, PrayerAlertSettings(), at("2026-11-19T00:00")).size)

    @Test fun adhanWithReminder() {
        val plan = PrayerAlerts.plan(table, PrayerAlertSettings(prayers = listOf("Maghrib"), before = 10), at("2026-11-19T13:00"))
        assertEquals(listOf("2026-11-19T16:19", "2026-11-19T16:29", "2026-11-20T16:18", "2026-11-20T16:28").map { at(it).toEpochMilliseconds() }, plan.map { it.at })
        assertEquals("Maghrib in 10 min", plan[0].title)
        assertEquals("Maghrib", plan[1].title)
        assertEquals("16:29 · Test mosque", plan[1].body)
    }

    @Test fun iqamaAloneWhereThereIsOne() {
        val plan = PrayerAlerts.plan(table, PrayerAlertSettings(prayers = listOf("Dhuhr"), adhan = false, iqama = true, sound = PrayerAlertSettings.SILENT), at("2026-11-19T00:00"))
        assertEquals(at("2026-11-19T12:15").toEpochMilliseconds(), plan[0].at)
        assertEquals("Dhuhr iqama", plan[0].title)
        assertEquals("Iqama 12:15 · Test mosque", plan[0].body)
        /* No iqama on Friday: the adhan stands in, called Jumu'a. */
        assertEquals(at("2026-11-20T12:00").toEpochMilliseconds(), plan[1].at)
        assertEquals("Jumu'a", plan[1].title)
        assertTrue(plan.all { it.silent })
    }

    @Test fun adhanAndIqamaWithReminder() {
        val plan = PrayerAlerts.plan(table, PrayerAlertSettings(prayers = listOf("Maghrib"), iqama = true, before = 10), at("2026-11-19T13:00")).take(3)
        assertEquals(listOf("Maghrib in 10 min", "Maghrib", "Maghrib iqama"), plan.map { it.title })
        assertEquals(listOf("2026-11-19T16:19", "2026-11-19T16:29", "2026-11-19T16:34").map { at(it).toEpochMilliseconds() }, plan.map { it.at })
    }

    @Test fun windowIsCapped() {
        val all = PrayerAlertSettings(prayers = PrayerAlertSettings.names, before = 5)
        assertEquals(3, PrayerAlerts.plan(table, all, at("2026-11-19T00:00"), limit = 3).size)
        assertTrue(PrayerAlerts.plan(table, all, at("2026-11-21T00:00")).isEmpty())
    }
}
