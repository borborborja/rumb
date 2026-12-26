package cat.rumb.wear.recording

import android.content.Context
import android.content.res.Configuration
import android.media.AudioAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import cat.rumb.app.viewer.audio.AnnounceLang
import cat.rumb.app.viewer.audio.AnnounceSnapshot
import cat.rumb.app.viewer.audio.AnnouncementText
import cat.rumb.app.viewer.audio.turnAround
import cat.rumb.wear.R
import cat.rumb.wear.data.Profile
import cat.rumb.wear.data.duration
import cat.rumb.wear.data.km

fun Cue.caption(context: Context, data: Readings): String = when (this) {
    is Cue.Turn -> {
        if (uTurn) {
            context.turnAround(meters)
        } else {
            val direction = context.getString(if (left) R.string.left else R.string.right)
            if (meters == 0) direction else "$direction · $meters " + context.getString(R.string.unit_m)
        }
    }
    is Cue.Progress -> km(data.outing.distanceM) + " " + context.getString(R.string.unit_km) + " · " + duration(data.outing.elapsedMs)
    Cue.OffRoute -> context.getString(R.string.off_route)
    Cue.BackOnRoute -> context.getString(R.string.on_route)
    Cue.Finish -> context.getString(R.string.arrived)
    Cue.Lap -> context.getString(R.string.lap_number, (data.lap - 1).coerceAtLeast(1)) +
        (data.lastLapMs?.let { " · " + duration(it) } ?: "")
    Cue.Paused -> context.getString(if (data.automaticPause) R.string.auto_pause else R.string.paused)
    Cue.Resumed -> context.getString(R.string.recording)
}

fun spokenProgress(lang: AnnounceLang, profile: Profile, data: Readings, cue: Cue.Progress): String {
    val outing = data.outing
    val speed = if (outing.elapsedMs > 0) (outing.distanceM * 3600 / outing.elapsedMs).takeIf { it > 1.0 } else null
    val fields = profile.voiceFields
    return AnnouncementText.progress(
        lang, fields.copy(
            heartRate = fields.heartRate && profile.heartRate,
            elevation = fields.elevation && outing.ascentM >= 10,
            splitPace = fields.pace && fields.splitPace && profile.usesPace && profile.everyMeters == 1000,
        ),
        AnnounceSnapshot(
            outing.distanceM / 1000, outing.elapsedMs / 1000,
            paceMinPerKm = if (profile.usesPace) speed?.let { 60 / it } else null,
            speedKmh = if (profile.usesPace) null else speed,
            elevationGainM = outing.ascentM, heartRateBpm = data.pulse?.toDouble(), splitPaceMinPerKm = cue.splitPace,
        ),
    )
}

/** Keep all announcements on-device. Missing speech packs never block haptics or visual cues. */
class GuidanceOutput(context: Context, private val profile: Profile) {
    private val lang = profile.voiceLanguage ?: AnnounceLang.entries.firstOrNull {
        it.code == context.resources.configuration.locales[0].language
    } ?: AnnounceLang.EN
    private val localized = context.createConfigurationContext(Configuration(context.resources.configuration).apply {
        setLocale(lang.locale)
    })
    private val vibrator = context.getSystemService(Vibrator::class.java)
    private var tts: TextToSpeech? = null
    var voiceReady: Boolean? = null
        private set

    init {
        if (profile.voice) {
            runCatching {
                tts = TextToSpeech(context.applicationContext) { status ->
                    val engine = tts ?: return@TextToSpeech
                    voiceReady = status == TextToSpeech.SUCCESS && runCatching {
                        engine.setAudioAttributes(
                            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                        )
                        val voice = engine.voices.orEmpty().filter {
                            it.locale.language == lang.code && !it.isNetworkConnectionRequired &&
                                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
                        }.maxByOrNull { it.quality + if (it.locale == lang.locale) 1000 else 0 }
                        voice != null && engine.setVoice(voice) == TextToSpeech.SUCCESS
                    }.getOrDefault(false)
                }
            }.onFailure { voiceReady = false }
        }
    }

    fun announce(cue: Cue, data: Readings) {
        if (profile.haptics) runCatching {
            val pattern = when (cue) {
                is Cue.Turn -> when {
                    cue.uTurn -> longArrayOf(0, 280, 100, 280)
                    cue.left -> longArrayOf(0, 100, 100, 280)
                    else -> longArrayOf(0, 280, 100, 100)
                }
                Cue.OffRoute -> longArrayOf(0, 230, 120, 230, 120, 230)
                Cue.Finish -> longArrayOf(0, 100, 90, 100, 90, 450)
                Cue.Lap, is Cue.Progress -> longArrayOf(0, 90, 80, 90)
                else -> longArrayOf(0, 150)
            }
            vibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
        }
        if (voiceReady != true) return
        val phrase = when (cue) {
            is Cue.Turn -> if (cue.uTurn) cue.caption(localized, data) else AnnouncementText.turn(lang, cue.left, cue.meters)
            is Cue.Progress -> spokenProgress(lang, profile, data, cue)
            Cue.OffRoute -> AnnouncementText.offRoute(lang)
            else -> cue.caption(localized, data)
        }
        if (phrase.isNotBlank()) runCatching { tts?.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, "rumb") }
    }

    fun stop() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
