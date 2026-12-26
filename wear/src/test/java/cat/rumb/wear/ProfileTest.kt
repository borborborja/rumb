package cat.rumb.wear

import cat.rumb.app.data.tracks.ActivityTypes
import cat.rumb.app.viewer.audio.AnnounceLang
import cat.rumb.wear.data.Metric
import cat.rumb.wear.data.Profile
import cat.rumb.wear.data.UNAVAILABLE
import cat.rumb.wear.data.duration
import cat.rumb.wear.data.km
import cat.rumb.wear.data.pace
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Locale

class ProfileTest {
    private val run = Profile.defaults("run")

    @Test fun everySportHasValidIndependentDefaultsAndOptInDelivery() {
        for (sport in ActivityTypes.PREDEFINED) {
            val p = Profile.defaults(sport)
            assertThat(p.sport).isEqualTo(sport)
            assertThat(p.autoSend).isFalse()
            assertThat(p.pages[0]).containsExactly(
                Metric.DISTANCE, if (p.usesPace) Metric.PACE else Metric.SPEED, Metric.PULSE,
            )
            assertThat(Profile.decode(sport, p.encode())).isEqualTo(p)
        }
        assertThat(Profile.defaults("road_bike").everyMeters).isEqualTo(5000)
        assertThat(Profile.defaults("trail_run").pages[1]).contains(Metric.ALTITUDE, Metric.ASCENT)
    }

    @Test fun resizeSwapAndRemoveModifyOnlyRequestedPage() {
        val alternate = run.resize(0, 4).setField(0, 1, Metric.DISTANCE)
        assertThat(alternate.pages.first()).containsExactly(Metric.PACE, Metric.DISTANCE, Metric.PULSE, Metric.TIME)
        assertThat(alternate.pages[1]).isEqualTo(run.pages[1])
        assertThat(run.pages[0]).containsExactly(Metric.DISTANCE, Metric.PACE, Metric.PULSE)
        val expanded = alternate.addPage().addPage()
        assertThat(expanded.pages).hasSize(3)
        val reduced = expanded.resize(0, 1).removePage(1).removePage(1).removePage(0)
        assertThat(reduced.pages).containsExactly(listOf(Metric.PACE))
    }

    @Test fun configurationSurvivesProcessRestartWithOptionalFutureKeys() {
        val p = run.copy(
            autoPause = true, heartRate = false, autoSend = true, voiceLanguage = AnnounceLang.ES,
            everyMinutes = 15, everyMeters = 250, lapMeters = 5000, haptics = false,
            voiceFields = run.voiceFields.copy(pace = false, heartRate = false), turnWarnings = false,
        ).addPage().setField(2, 0, Metric.MAX_SPEED)
        val raw = p.encode().dropLast(1) + ",\"unknown\":true}"
        assertThat(Profile.decode("run", raw)).isEqualTo(p)
        assertThat(Profile.decode("mtb", raw)).isEqualTo(Profile.defaults("mtb"))
    }

    @Test fun profileCorruptionCannotPreventAStart() {
        for (raw in listOf(
            null, "", "{", run.copy(pages = emptyList()).encode(),
            run.copy(pages = listOf(listOf(Metric.SPEED, Metric.SPEED))).encode(),
            run.copy(lapMeters = -100).encode(), run.copy(everyMinutes = 31).encode(),
        )) {
            assertThat(Profile.decode("run", raw)).isEqualTo(run)
        }
        assertThat(Profile.defaults("unknown")).isEqualTo(run)
    }

    @Test fun earlierProfilesReceiveVoiceDefaultsWithoutLosingTheirLayout() {
        val old = """{"sport":"run","pages":[["SPEED","PULSE"]],"everyMinutes":5}"""
        val profile = Profile.decode("run", old)
        assertThat(profile.voiceFields).isEqualTo(run.voiceFields)
        assertThat(profile.turnWarnings).isTrue()
        assertThat(profile.pages.single()).containsExactly(Metric.SPEED, Metric.PULSE)
        assertThat(profile.everyMinutes).isEqualTo(5)
    }

    @Test fun paceCarriesSecondsAndDurationsNeverWrap() {
        assertThat(pace(null)).isEqualTo(UNAVAILABLE)
        assertThat(pace(0.0)).isEqualTo(UNAVAILABLE)
        assertThat(pace(Double.NaN)).isEqualTo(UNAVAILABLE)
        assertThat(pace(1000 / 299.8)).isEqualTo("5:00")
        assertThat(duration(59_900)).isEqualTo("00:59")
        assertThat(duration(92_034_000)).isEqualTo("25:33:54")
        assertThat(km(1250.0, Locale.forLanguageTag("es"))).isEqualTo("1,25")
        assertThat(km(101230.0, Locale.ENGLISH)).isEqualTo("101.2")
    }
}
