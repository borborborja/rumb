package cat.rumb.wear

import cat.rumb.app.data.tracks.LapKind
import cat.rumb.wear.data.Metric
import cat.rumb.wear.data.Outing
import cat.rumb.wear.data.Profile
import cat.rumb.wear.data.Stage
import cat.rumb.wear.data.UNAVAILABLE
import cat.rumb.wear.data.value
import cat.rumb.wear.recording.Cue
import cat.rumb.wear.recording.Position
import cat.rumb.wear.recording.WorkoutEngine
import cat.rumb.wearlink.Transfer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import java.util.Locale
import java.util.UUID

class WorkoutEngineTest {
    private val start = 1_780_000_000_000L
    private val run = Profile.defaults("run")
    private fun outing(profile: Profile) = Outing(
        UUID.randomUUID().toString(), "Run", profile.sport, start, profile.encode(),
    )
    private fun engine(profile: Profile = run) = WorkoutEngine(outing(profile), profile)
    private fun at(seconds: Int) = start + seconds * 1000L
    private fun fix(seconds: Int, meters: Double, speed: Double? = 5.0, accuracy: Float = 4f) =
        Position(41.0 + meters / 111195, 2.8, 70.0, speed, 0.0, accuracy, at(seconds))

    private fun locked(profile: Profile = run) = engine(profile).apply {
        position(fix(1, 0.0))
        position(fix(2, 0.0))
        position(fix(3, 5.0))
        readings(at(3))
    }

    @Test fun unstableCoordinatesJumpsReorderedAndRepeatedFixesAreFiltered() {
        val session = engine()
        session.position(fix(0, 0.0).copy(lat = Double.NaN))
        session.position(fix(1, 0.0, accuracy = 26f))
        session.position(fix(2, 0.0))
        session.position(fix(2, 0.0))
        assertThat(session.readings(at(2)).gpsReady).isFalse()
        session.position(fix(3, 5.0))
        session.position(fix(3, 10.0))
        session.position(fix(2, 15.0))
        session.position(fix(4, 500.0))
        session.position(fix(5, 5.5))
        assertThat(session.pendingPoints()).hasSize(1)
        assertThat(session.readings(at(6)).outing.distanceM).isZero()
        assertThat(session.readings(at(30)).gpsReady).isFalse()
        assertThat(session.readings(at(30)).speedMs).isNull()
    }

    @Test fun changingElevationDuringAPauseIsNotClimbing() {
        val gps = locked()
        gps.pause(at(5))
        gps.resume(at(50))
        gps.position(fix(51, 500.0).copy(altitude = 620.0))
        assertThat(gps.readings(at(51)).outing.ascentM).isZero()
        val pressure = locked()
        repeat(5) { pressure.pressure(1010f) }
        pressure.pause(at(5))
        pressure.resume(at(50))
        repeat(5) { pressure.pressure(955f) }
        assertThat(pressure.readings(at(51)).outing.ascentM).isZero()
    }

    @Test fun pulseRespectsConsentBoundsAgeAndIdleTime() {
        val disabled = locked(run.copy(heartRate = false))
        disabled.pulse(150, at(3))
        assertThat(disabled.readings(at(3)).pulse).isNull()
        val session = locked()
        session.pulse(0, at(3))
        session.pulse(310, at(3))
        assertThat(session.readings(at(4)).outing.pulseCount).isZero()
        session.pulse(125, at(4))
        session.position(fix(4, 10.0))
        session.pulse(155, at(5))
        assertThat(session.readings(at(6)).pulse).isEqualTo(155)
        assertThat(session.pendingPoints().last().pulse).isEqualTo(125)
        assertThat(session.readings(at(26)).pulse).isNull()
        session.position(fix(27, 40.0))
        assertThat(session.pendingPoints().last().pulse).isNull()
        val summary = session.readings(at(27)).outing
        assertThat(summary.averagePulse).isEqualTo(140)
        assertThat(summary.maxPulse).isEqualTo(155)
    }

    @Test fun pausedMovementAndHeartRateDoNotAffectStatsOrCreateAnArtificialLeg() {
        val session = locked()
        session.pause(at(5))
        session.position(fix(55, 1800.0))
        session.pulse(160, at(55))
        val pause = session.readings(at(65))
        assertThat(pause.outing.elapsedMs).isEqualTo(5000L)
        assertThat(pause.outing.pulseCount).isZero()
        session.resume(at(65))
        session.position(fix(64, 1700.0))
        session.position(fix(66, 1850.0))
        session.position(fix(67, 1855.0))
        val after = session.readings(at(67))
        assertThat(after.outing.elapsedMs).isEqualTo(7000L)
        assertThat(after.outing.distanceM).isCloseTo(10.0, within(0.1))
        assertThat(session.pendingPoints().count { it.newSegment }).isEqualTo(1)
        assertThat(after.trail.count { it.newSegment }).isEqualTo(1)
        assertThat(session.takeCues()).containsExactly(Cue.Paused, Cue.Resumed)
    }

    @Test fun stoppedPaceAndPulseDoNotFreezeAtLastRunningValues() {
        val session = locked()
        session.position(fix(4, 5.2, 0.0))
        session.position(fix(5, 5.1, 0.0))
        val data = session.readings(at(5))
        assertThat(data.speedMs).isZero()
        assertThat(data.value(Metric.PACE).number).isEqualTo(UNAVAILABLE)
        assertThat(data.outing.distanceM).isCloseTo(5.0, within(0.1))
        assertThat(data.outing.count).isEqualTo(3)
    }

    @Test fun manualLapsTransferExactlyOnceAndPreservePauseBoundariesAndCounters() {
        val session = locked()
        session.pulse(145, at(4))
        session.lap(at(4))
        session.lap(at(4))
        val firstLap = session.readings(at(4))
        assertThat(firstLap.lastLapMs).isEqualTo(4000L)
        assertThat(firstLap.lap).isEqualTo(2)
        assertThat(session.takeCues()).containsExactly(Cue.Lap)
        session.position(fix(5, 15.0))
        session.pause(at(6))
        session.resume(at(15))
        session.position(fix(16, 200.0))
        session.position(fix(17, 205.0))
        val saved = session.readings(at(17)).outing.copy(stage = Stage.SAVED)
        val transfer = saved.transfer(session.pendingPoints())
        val received = Transfer.decode(transfer.encode().inputStream())
        assertThat(received).isEqualTo(transfer)
        assertThat(received.activeMs).isEqualTo(8000)
        assertThat(received.laps.map { it.kind }).containsExactly(LapKind.LAP, LapKind.LAP)
        assertThat(received.samples.count { it.segmentStart }).isEqualTo(1)
        assertThat(received.metrics?.averagePulse).isEqualTo(145)
        assertThat(received.metrics?.movingMs).isEqualTo(saved.movingMs)
        assertThat(received.metrics?.maxSpeedMs).isEqualTo(5.0)
    }

    @Test fun autoPauseRestartsOnlyAfterLeavingStopAndCannotOverrideManualPause() {
        val session = locked(run.copy(autoPause = true))
        session.position(fix(4, 5.0, 0.0))
        session.position(fix(14, 5.0, 0.0))
        assertThat(session.isAutoPaused).isTrue()
        session.position(fix(18, 12.0))
        assertThat(session.isPaused).isTrue()
        session.position(fix(20, 19.0))
        assertThat(session.isPaused).isFalse()
        assertThat(session.pendingPoints().last().newSegment).isTrue()
        session.pause(at(21))
        session.position(fix(30, 65.0))
        assertThat(session.isPaused).isTrue()
        assertThat(session.isAutoPaused).isFalse()
    }

    @Test fun restoringRestartsClockWithOriginalCountersLapAndPressureGain() {
        val session = locked()
        session.pressure(1010f)
        repeat(30) { session.pressure(1007f) }
        session.lap(at(4))
        session.pulse(130, at(4))
        session.position(fix(5, 15.0))
        val first = session.readings(at(10)).outing
        assertThat(first.ascentM).isGreaterThan(10.0)
        val points = session.pendingPoints()
        session.committed()
        assertThat(session.pendingPoints()).isEmpty()
        val restored = WorkoutEngine(first, run, persisted = points, resumeAt = at(600), restoring = true)
        restored.position(fix(601, 700.0))
        restored.position(fix(602, 705.0))
        val after = restored.readings(at(602))
        assertThat(after.outing.elapsedMs).isEqualTo(12000L)
        assertThat(after.outing.ascentM).isEqualTo(first.ascentM)
        assertThat(after.outing.distanceM).isCloseTo(20.0, within(0.1))
        assertThat(after.outing.averagePulse).isEqualTo(130)
        assertThat(after.pulse).isNull()
        assertThat(after.lap).isEqualTo(2)
        assertThat(after.lapTimeMs).isEqualTo(8000L)
        assertThat(restored.pendingPoints().first().seq).isEqualTo(points.last().seq + 1)
        assertThat(restored.pendingPoints().first().newSegment).isTrue()
    }

    @Test fun distanceLapsSurviveRecoveryAndDoNotReplayOldAlerts() {
        val profile = run.copy(lapMeters = 500, everyMeters = 500)
        val session = locked(profile)
        for (i in 4..115) session.position(fix(i, (i - 2) * 5.0))
        val first = session.readings(at(115))
        assertThat(first.lap).isEqualTo(2)
        assertThat(session.takeCues()).contains(Cue.Lap)
        val restored = WorkoutEngine(first.outing, profile, persisted = session.pendingPoints(), resumeAt = at(140), restoring = true)
        restored.readings(at(141))
        assertThat(restored.takeCues()).isEmpty()
        for (i in 142..240) restored.position(fix(i, (i - 30) * 5.0))
        val next = restored.readings(at(240))
        assertThat(next.lap).isEqualTo(3)
        val stored = next.outing.copy(stage = Stage.SAVED).transfer(session.pendingPoints() + restored.pendingPoints())
        assertThat(stored.laps.map { it.kind }).containsOnly(LapKind.SPLIT)
    }

    @Test fun manyShortSegmentsDoNotBridgeGapsOrGrowTheHudIndefinitely() {
        val session = locked()
        repeat(650) { i ->
            val seconds = 4 + 3 * i
            session.pause(at(seconds))
            session.resume(at(seconds + 1))
            session.position(fix(seconds + 2, i * 10.0))
        }
        val data = session.readings(at(2000))
        assertThat(data.outing.count).isGreaterThan(640)
        assertThat(data.trail).hasSizeLessThanOrEqualTo(301)
        assertThat(data.trail.drop(2).all { it.newSegment }).isTrue()
        val restored = WorkoutEngine(
            data.outing, run, persisted = session.pendingPoints(), resumeAt = at(2100), restoring = true,
        )
        val restoredTrail = restored.readings(at(2101)).trail
        assertThat(restoredTrail).hasSizeLessThanOrEqualTo(301)
        assertThat(restoredTrail.drop(2).all { it.newSegment }).isTrue()
    }

    @Test fun metricsUseActiveTimeAndNeverShowFabricatedValues() {
        val data = locked().readings(at(3))
        assertThat(data.value(Metric.PACE).number).isEqualTo("3:20")
        assertThat(data.value(Metric.SPEED, Locale.US).number).isEqualTo("18.0")
        for (field in listOf(Metric.PULSE, Metric.AVG_PULSE, Metric.MAX_PULSE, Metric.REMAINING, Metric.DEVIATION)) {
            assertThat(data.value(field).number).isEqualTo(UNAVAILABLE)
        }
        assertThat(Metric.entries.map { data.value(it).number }).doesNotContain("NaN", "Infinity")
    }
}
