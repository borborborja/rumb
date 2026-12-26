package cat.rumb.app.data.gpx

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * Parses a GPX/TCX `<time>` value into an [Instant], or null if unparseable.
 *
 * [Instant.parse] only accepts a value with a zone/offset (`…Z` or `…+02:00`). Some exporters and
 * hand-edited files emit spec-valid `xsd:dateTime` with **no** offset (e.g. `2024-06-01T08:00:00`);
 * those must not be silently dropped — a whole track would import as untimed, killing every derived
 * metric (duration, speed, PRs, gap charts). Fall back to an offset date-time, then to a naive local
 * date-time interpreted as UTC.
 */
fun parseTrackTime(raw: String): Instant? {
    val s = raw.trim()
    if (s.isEmpty()) return null
    runCatching { return Instant.parse(s) }
    runCatching { return OffsetDateTime.parse(s).toInstant() }
    runCatching { return LocalDateTime.parse(s).toInstant(ZoneOffset.UTC) }
    return null
}

/**
 * GPS logs usually contain dozens of samples in the same UTC minute. Reuse its validated prefix
 * within a single reader or writer. All offsets, unusual precision, leap seconds and out-of-range
 * dates still go through java.time.
 */
internal class TrackClock {
    private var minute = Long.MIN_VALUE
    private var prefix = ""

    fun read(text: String): Instant? {
        val millis = text.length == 24 && text[19] == '.'
        if ((text.length != 20 && !millis) || text.last() != 'Z' || text[16] != ':') return parseTrackTime(text)
        val seconds = text.substring(17, 19).toIntOrNull()
        if (seconds == null || seconds !in 0..59 || text[17] !in '0'..'5') return parseTrackTime(text)
        val ms = if (millis) {
            if ((20..22).any { text[it] !in '0'..'9' }) return parseTrackTime(text)
            text.substring(20, 23).toInt()
        } else 0
        if (prefix.isNotEmpty() && text.startsWith(prefix)) return Instant.ofEpochSecond(minute + seconds, ms * 1_000_000L)
        val parsed = parseTrackTime(text) ?: return null
        prefix = text.substring(0, 17)
        minute = parsed.epochSecond - seconds
        return parsed
    }

    fun append(out: StringBuilder, time: Instant) {
        if (time.nano % 1_000_000 != 0) {
            out.append(time)
            return
        }
        val seconds = Math.floorMod(time.epochSecond, 60L)
        val base = time.epochSecond - seconds
        if (base != minute) {
            val iso = time.toString()
            prefix = iso.substring(0, iso.lastIndexOf(':') + 1)
            minute = base
        }
        out.append(prefix)
        if (seconds < 10) out.append('0')
        out.append(seconds)
        val millis = time.nano / 1_000_000
        if (millis > 0) {
            out.append('.')
            if (millis < 100) out.append('0')
            if (millis < 10) out.append('0')
            out.append(millis)
        }
        out.append('Z')
    }
}
