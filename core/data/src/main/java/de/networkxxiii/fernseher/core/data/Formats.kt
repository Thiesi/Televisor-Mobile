package de.networkxxiii.fernseher.core.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

/**
 * Times and days as the website writes them (its `hm` and `day` filters): Berlin time, 24 hours,
 * "Mi 09.12." in German and "Wed 9 Dec" in English, with the year when the day is more than half a
 * year away.
 */
object Formats {
    private val WEEKDAYS = mapOf(
        "de" to listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"),
        "en" to listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"),
    )
    private val MONTHS_EN = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    fun hm(t: Instant): String {
        val local = LocalDateTime.ofInstant(t, BroadcastDay.BERLIN)
        return String.format(Locale.ROOT, "%02d:%02d", local.hour, local.minute)
    }

    fun day(d: LocalDate, lang: String, today: LocalDate, weekday: Boolean = true): String {
        val names = WEEKDAYS[lang] ?: WEEKDAYS.getValue("de")
        val wd = if (weekday) names[d.dayOfWeek.value - 1] + " " else ""
        val far = abs(ChronoUnit.DAYS.between(today, d)) > 182
        return if (lang == "en") {
            "$wd${d.dayOfMonth} ${MONTHS_EN[d.monthValue - 1]}" + if (far) " ${d.year}" else ""
        } else {
            wd + String.format(Locale.ROOT, "%02d.%02d.", d.dayOfMonth, d.monthValue) + if (far) d.year.toString() else ""
        }
    }

    /** The calendar day (not the broadcast day) of an instant, in Berlin. */
    fun calendarDay(t: Instant): LocalDate = LocalDateTime.ofInstant(t, BroadcastDay.BERLIN).toLocalDate()

    /** "Mi 09.12. 14:05": a moment such as the last update. */
    fun moment(t: Instant, lang: String, now: Instant): String =
        day(calendarDay(t), lang, calendarDay(now)) + " " + hm(t)
}
