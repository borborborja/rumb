package cat.rumb.wear.data

import android.content.Context
import androidx.core.content.edit
import cat.rumb.app.data.tracks.ActivityTypes
import cat.rumb.app.viewer.audio.AnnounceFields
import cat.rumb.app.viewer.audio.AnnounceLang
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Stable ids in preferences. Labels and icons belong to the presentation layer. */
@Serializable
enum class Metric {
    DISTANCE, TIME, PACE, PULSE, SPEED, ASCENT, ALTITUDE, AVG_PACE, AVG_SPEED, AVG_PULSE,
    MAX_PULSE, MAX_SPEED, MOVING_TIME, DESCENT, LAP_TIME, LAP_DISTANCE, LAST_LAP, LAP_COUNT,
    REMAINING, DEVIATION, CLOCK,
}

@Serializable
data class Profile(
    val sport: String,
    val pages: List<List<Metric>>,
    val heartRate: Boolean = true,
    val autoPause: Boolean = false,
    val lapMeters: Int = 0,
    val everyMeters: Int = 1000,
    val everyMinutes: Int = 0,
    val voice: Boolean = true,
    val voiceLanguage: AnnounceLang? = null,
    val voiceFields: AnnounceFields = AnnounceFields(elevation = true, heartRate = true, splitPace = true),
    val turnWarnings: Boolean = true,
    val haptics: Boolean = true,
    val deviationMeters: Int = 40,
    val autoSend: Boolean = false,
    val mapLayer: String = "auto",
    val mapZoom: Int = 15,
) {
    val usesPace get() = sport in listOf(ActivityTypes.RUN, ActivityTypes.TRAIL_RUN, ActivityTypes.WALK, ActivityTypes.HIKE)

    /** Choosing a field already on this page swaps the slots, avoiding accidental duplicates. */
    fun setField(page: Int, slot: Int, metric: Metric): Profile {
        val fields = pages[page].toMutableList()
        val previous = fields.indexOf(metric)
        if (previous >= 0) fields[previous] = fields[slot]
        fields[slot] = metric
        return replacePage(page, fields)
    }

    fun resize(page: Int, size: Int): Profile {
        require(size in 1..4)
        return replacePage(page, (pages[page] + Metric.entries).distinct().take(size))
    }

    private fun replacePage(page: Int, fields: List<Metric>): Profile =
        copy(pages = pages.mapIndexed { i, current -> if (i == page) fields else current })

    fun addPage(): Profile = if (pages.size == 3) this else copy(
        pages = pages + listOf(listOf(Metric.LAP_TIME, Metric.LAP_DISTANCE, Metric.LAST_LAP)),
    )

    fun removePage(index: Int): Profile = if (pages.size <= 1) this else copy(pages = pages.filterIndexed { i, _ -> i != index })

    fun encode(): String = json.encodeToString(this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val lapOptions = listOf(0, 500, 1000, 2000, 5000, 10_000)
        val distanceOptions = listOf(0, 250, 500, 1000, 2000, 5000, 10_000)
        val timeOptions = listOf(0, 1, 5, 10, 15, 30, 60)
        val deviationOptions = listOf(20, 40, 60, 100, 150)

        fun defaults(sport: String): Profile {
            val id = sport.takeIf { it in ActivityTypes.PREDEFINED } ?: ActivityTypes.RUN
            val bike = id == ActivityTypes.MTB || id == ActivityTypes.ROAD_BIKE
            val climb = id in listOf(ActivityTypes.HIKE, ActivityTypes.TRAIL_RUN, ActivityTypes.MTB, ActivityTypes.SKI)
            val pace = id in listOf(ActivityTypes.RUN, ActivityTypes.TRAIL_RUN, ActivityTypes.WALK, ActivityTypes.HIKE)
            val first = listOf(Metric.DISTANCE, if (pace) Metric.PACE else Metric.SPEED, Metric.PULSE)
            val second = if (climb) listOf(Metric.TIME, Metric.ASCENT, Metric.ALTITUDE)
                else listOf(Metric.TIME, if (pace) Metric.AVG_PACE else Metric.AVG_SPEED, Metric.ASCENT)
            return Profile(
                id, listOf(first, second),
                everyMeters = if (bike || id == ActivityTypes.SKI) 5000 else 1000,
            )
        }

        /** Never let one damaged or future profile prevent starting a different sport. */
        fun decode(sport: String, raw: String?): Profile {
            if (raw.isNullOrBlank()) return defaults(sport)
            val value = runCatching { json.decodeFromString<Profile>(raw) }.getOrNull()
            return value?.takeIf {
                it.sport == sport && sport in ActivityTypes.PREDEFINED && it.pages.size in 1..3 &&
                    it.pages.all { page -> page.size in 1..4 && page.distinct().size == page.size } &&
                    it.lapMeters in lapOptions && it.everyMeters in distanceOptions &&
                    it.everyMinutes in timeOptions && it.deviationMeters in deviationOptions &&
                    it.mapZoom in 1..22
            } ?: defaults(sport)
        }
    }
}

class Profiles(context: Context) {
    private val prefs = context.getSharedPreferences("sports", Context.MODE_PRIVATE)
    val selected get() = prefs.getString("selected", null)?.takeIf { it in ActivityTypes.PREDEFINED } ?: ActivityTypes.RUN
    fun load(sport: String) = Profile.decode(sport, prefs.getString("profile_$sport", null))
    fun save(profile: Profile) {
        prefs.edit {
            putString("selected", profile.sport)
            putString("profile_${profile.sport}", profile.encode())
        }
    }
}
