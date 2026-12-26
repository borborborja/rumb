package cat.rumb.wear

import cat.rumb.app.data.opentracks.model.GeoPoint
import cat.rumb.app.viewer.audio.AnnounceLang
import cat.rumb.app.viewer.follow.FollowRouteEngine
import cat.rumb.wear.data.Outing
import cat.rumb.wear.data.Profile
import cat.rumb.wear.recording.Cue
import cat.rumb.wear.recording.Guidance
import cat.rumb.wear.recording.Readings
import cat.rumb.wear.recording.nextCue
import cat.rumb.wear.recording.spokenProgress
import cat.rumb.wear.ui.Projection
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test

class GuidanceTest {
    private val run = Profile.defaults("run")
    private val route = listOf(GeoPoint(41.0, 2.0), GeoPoint(41.001, 2.0), GeoPoint(41.001, 2.002))

    @Test fun sparseRoutesProjectOntoLegBeforeComputingTurns() {
        val engine = FollowRouteEngine(route)
        val state = engine.update(GeoPoint(41.0005, 2.0))!!
        assertThat(state.offRouteMeters).isCloseTo(0.0, within(0.01))
        assertThat(state.progressMeters).isBetween(55.0, 56.0)
        assertThat(state.distanceToNextTurnM).isBetween(55.0, 56.0)
        assertThat(state.nextTurn!!.left).isFalse()
        val after = engine.update(GeoPoint(41.001, 2.001))!!
        assertThat(after.nextTurn).isNull()
        assertThat(after.remainingKm).isBetween(0.083, 0.085)
    }

    @Test fun routeCrossingTheDateLineUsesTheShortLeg() {
        val a = GeoPoint(0.0, 179.999)
        val b = GeoPoint(0.0, -179.999)
        val state = FollowRouteEngine(listOf(a, b)).update(GeoPoint(0.0, 180.0))!!
        assertThat(state.progressMeters).isBetween(110.0, 112.0)
        assertThat(state.offRouteMeters).isLessThan(0.01)
        assertThat(Projection(a).map(b).x).isBetween(220f, 224f)
    }

    @Test fun returnHeadingPointsToTheClosestPointOnTheLeg() {
        val engine = FollowRouteEngine(route.take(2))
        val westOfRoute = engine.update(GeoPoint(41.0005, 1.999))!!
        assertThat(westOfRoute.returnBearingDeg).isCloseTo(90.0, within(0.01))
        val eastOfRoute = engine.update(GeoPoint(41.0005, 2.001))!!
        assertThat(eastOfRoute.returnBearingDeg).isCloseTo(270.0, within(0.01))
        assertThat(engine.update(route.first())!!.returnBearingDeg).isNull()
    }

    @Test fun outAndBackAnnouncesTheTurnaroundThenFollowsTheReturnLeg() {
        val course = route.take(2) + route.first()
        val guide = Guidance(run, course)
        assertThat(guide.navigate(course.first(), 3.0, 0.0)).isNull()
        val turn = guide.navigate(GeoPoint(41.0006, 2.0), 3.0, 0.0) as Cue.Turn
        assertThat(turn.uTurn).isTrue()
        assertThat(turn.meters).isEqualTo(45)
        guide.navigate(GeoPoint(41.00095, 2.0), 3.0, 0.0)
        guide.navigate(GeoPoint(41.0009, 2.0), 3.0, 180.0)
        assertThat(guide.position!!.progressMeters).isGreaterThan(120.0)
        assertThat(guide.position!!.nextTurn).isNull()
        guide.navigate(GeoPoint(41.00045, 2.0), 3.0, 180.0)
        assertThat(guide.navigate(course.first(), 3.0, 180.0)).isEqualTo(Cue.Finish)
    }

    @Test fun denseLocationNoiseDoesNotCreateAlternatingDirectionsOrRepeatedTurnAlerts() {
        val north = (0..60).map { i -> GeoPoint(41.0 + i * 0.00002, 2.0 + if (i % 2 == 0) 0.0 else 0.000016) }
        val east = (1..60).map { i -> GeoPoint(41.0012, 2.0 + i * 0.000025) }
        val noisyStraight = FollowRouteEngine(north)
        assertThat(noisyStraight.update(north.first())!!.nextTurn).isNull()
        val guide = Guidance(run, north + east)
        val turns = (north + east).mapNotNull { guide.navigate(it, 3.0) }.filterIsInstance<Cue.Turn>()
        assertThat(turns).hasSize(2)
        assertThat(turns.all { !it.left && !it.uTurn }).isTrue()
    }

    @Test fun circuitFinishIsNotConfusedWithStart() {
        val circuit = FollowRouteEngine(route + route.first())
        assertThat(circuit.update(route.first())!!.progressMeters).isZero()
        val finish = circuit.update(route.first(), circuit.totalMeters - 10)!!
        assertThat(finish.progressMeters).isCloseTo(circuit.totalMeters, within(0.1))
        assertThat(finish.remainingKm).isZero()
        val navigation = Guidance(run, route + route.first())
        assertThat(navigation.navigate(GeoPoint(41.00001, 2.00002), 2.0)).isNotEqualTo(Cue.Finish)
        assertThat(navigation.navigate(GeoPoint(41.00001, 2.00002), 2.0)).isNotEqualTo(Cue.Finish)
    }

    @Test fun disjointSectionsDoNotAddDistanceTurnsOrAFictitiousReturnPath() {
        val course = route.take(2) + listOf(GeoPoint(41.001, 2.010), GeoPoint(41.002, 2.010))
        val engine = FollowRouteEngine(course, segmentStarts = setOf(2))
        assertThat(engine.totalMeters).isBetween(220.0, 224.0)
        assertThat(engine.update(course.first())!!.nextTurn).isNull()
        assertThat(engine.update(GeoPoint(41.001, 2.005))!!.offRouteMeters).isGreaterThan(400.0)
        val end = FollowRouteEngine(course, segmentStarts = setOf(3)).update(course.last())!!
        assertThat(end.offRouteMeters).isZero()
        val separate = FollowRouteEngine(course + GeoPoint(41.002, 2.013), segmentStarts = setOf(2))
        assertThat(separate.update(course.first())!!.nextTurn).isNull()
        assertThat(separate.update(course[1])!!.bearingToRouteDeg).isNull()
        assertThat(separate.update(course[2])!!.nextTurn).isNotNull()
    }

    @Test fun turnAnnouncedOnceInAdvanceAndOnceAtJunctionBeforeArrival() {
        val guide = Guidance(run, route)
        assertThat(guide.navigate(route.first(), 3.0)).isNull()
        assertThat(guide.navigate(GeoPoint(41.0006, 2.0), 3.0)).isEqualTo(Cue.Turn(false, 45))
        assertThat(guide.navigate(GeoPoint(41.0007, 2.0), 3.0)).isNull()
        assertThat(guide.navigate(GeoPoint(41.00095, 2.0), 3.0)).isEqualTo(Cue.Turn(false, 0))
        assertThat(guide.navigate(GeoPoint(41.00096, 2.0), 3.0)).isNull()
        assertThat(guide.navigate(route.last(), 3.0)).isEqualTo(Cue.Finish)
        assertThat(guide.navigate(route.last(), 3.0)).isNull()
    }

    @Test fun leftTurnIsAnnouncedEarlierOnABike() {
        val guide = Guidance(Profile.defaults("road_bike"), route.take(2) + GeoPoint(41.001, 1.99))
        assertThat(guide.navigate(route.first(), 12.0)).isEqualTo(Cue.Turn(true, 110))
    }

    @Test fun deviationNeedsHysteresisAndOverridesTurns() {
        val guide = Guidance(run, route)
        assertThat(guide.navigate(GeoPoint(41.0007, 1.999), 4.0)).isEqualTo(Cue.OffRoute)
        assertThat(guide.navigate(GeoPoint(41.0007, 1.9996), 4.0)).isNull()
        assertThat(guide.offRoute).isTrue()
        assertThat(guide.navigate(GeoPoint(41.0007, 1.9999), 4.0)).isEqualTo(Cue.BackOnRoute)
        assertThat(guide.offRoute).isFalse()
    }

    @Test fun independentDistanceAndTimeAnnouncementsDoNotRepeat() {
        val guide = Guidance(run.copy(everyMinutes = 1), emptyList())
        assertThat(guide.progress(300.0, 59_999)).isNull()
        assertThat(guide.progress(300.0, 60_000)).isEqualTo(Cue.Progress(null))
        assertThat(guide.progress(300.0, 60_500)).isNull()
        assertThat(guide.progress(1000.0, 300_000)).isEqualTo(Cue.Progress(5.0))
        assertThat(guide.progress(1001.0, 301_000)).isNull()
        val silent = Guidance(run.copy(everyMeters = 0), emptyList())
        assertThat(silent.progress(2000.0, 700_000)).isNull()
    }

    @Test fun resumingAtPartialKilometreNeverSpeaksAnArtificiallyFastSplit() {
        val guide = Guidance(run, emptyList())
        guide.restore(1800.0, 540_000)
        assertThat(guide.progress(1801.0, 540_500)).isNull()
        assertThat(guide.progress(2000.0, 600_000)).isEqualTo(Cue.Progress(null))
        assertThat(guide.progress(3000.0, 900_000)).isEqualTo(Cue.Progress(5.0))
        guide.restore(300.0, 90_000)
        assertThat(guide.progress(1000.0, 300_000)).isEqualTo(Cue.Progress(5.0))
    }

    @Test fun spokenMetricsUsePaceForFootSpeedForBikeAndFreshPulseOnly() {
        val data = Readings(Outing("test", "Run", "run", 100, "", elapsedMs = 300_000, distanceM = 1000.0), pulse = 145)
        val running = spokenProgress(AnnounceLang.ES, run, data, Cue.Progress(5.0))
        assertThat(running).contains("kilómetro", "5 minutos", "145 pulsaciones")
        val bike = Profile.defaults("mtb").copy(heartRate = false)
        val cycling = spokenProgress(AnnounceLang.CA, bike, data, Cue.Progress(null))
        assertThat(cycling).contains("12 quilòmetres per hora").doesNotContain("145")
    }

    @Test fun priorityProtectsTurnsAndSpeaksTheSplitEvenWithAutomaticLaps() {
        val turn = Cue.Turn(true, 35)
        val split = Cue.Progress(4.5)
        val simultaneous = listOf(Cue.Lap, split)
        assertThat(simultaneous.nextCue(null, voice = true)).isEqualTo(split)
        assertThat(simultaneous.nextCue(null, voice = false)).isEqualTo(Cue.Lap)
        assertThat((simultaneous + turn).nextCue(null, voice = true)).isEqualTo(turn)
        assertThat(simultaneous.nextCue(turn, voice = true)).isNull()
        assertThat(listOf(Cue.OffRoute).nextCue(turn, voice = true)).isEqualTo(Cue.OffRoute)
    }

    @Test fun disablingTurnWarningsPreservesMapProgressAndDeviationAlerts() {
        val guide = Guidance(run.copy(turnWarnings = false), route)
        assertThat(guide.navigate(GeoPoint(41.0009, 2.0), 3.0)).isNull()
        assertThat(guide.position?.nextTurn).isNotNull()
        assertThat(guide.navigate(GeoPoint(41.0009, 1.999), 3.0)).isEqualTo(Cue.OffRoute)
    }

    @Test fun onlyChosenValuesAreSpokenAndShortIntervalsUseMetersAndSeconds() {
        val data = Readings(
            Outing("test", "Run", "run", 100, "", elapsedMs = 57_000, distanceM = 250.0, ascentM = 12.0),
            pulse = 145,
        )
        val limited = run.copy(voiceFields = run.voiceFields.copy(pace = false, heartRate = false))
        val phrase = spokenProgress(AnnounceLang.ES, limited, data, Cue.Progress(3.8))
        assertThat(phrase).contains("250 metros", "57 segundos", "desnivel 12 metros")
            .doesNotContain("145", "ritmo", "kilómetro")
        val pulse = run.copy(voiceFields = run.voiceFields.copy(distanceTime = false, pace = false, elevation = false))
        assertThat(spokenProgress(AnnounceLang.ES, pulse, data, Cue.Progress(null)))
            .isEqualTo("frecuencia cardíaca 145 pulsaciones por minuto")
        assertThat(spokenProgress(AnnounceLang.ES, pulse, data.copy(pulse = null), Cue.Progress(null))).isEmpty()
    }
}
