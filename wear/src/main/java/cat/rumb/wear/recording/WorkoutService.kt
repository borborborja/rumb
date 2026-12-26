package cat.rumb.wear.recording

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import cat.rumb.app.data.opentracks.model.GeoPoint
import cat.rumb.wear.R
import cat.rumb.wear.data.Delivery
import cat.rumb.wear.data.Outing
import cat.rumb.wear.data.Profile
import cat.rumb.wear.data.Profiles
import cat.rumb.wear.data.WatchDatabase
import cat.rumb.wear.data.clock
import cat.rumb.wear.data.sportLabel
import cat.rumb.wear.sync.SendWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class Command { START, RECOVER, PAUSE, RESUME, LAP, SAVE, DISCARD }

data class LiveWorkout(
    val readings: Readings,
    val profile: Profile,
    val pulseAvailable: Boolean,
    val speechAvailable: Boolean?,
    val alert: Cue?,
)

/** A started service owns sensors. Activities can be dismissed or recreated at any time. */
object Recorder {
    internal val current = MutableStateFlow<LiveWorkout?>(null)
    val live = current.asStateFlow()
    internal val starting = MutableStateFlow(false)
    val opening = starting.asStateFlow()
    val error = MutableStateFlow<Int?>(null)
    val saved = MutableStateFlow<String?>(null)

    fun send(context: Context, command: Command, route: String? = null, profile: Profile? = null) {
        val opening = command == Command.START || command == Command.RECOVER
        if (opening && (current.value != null || !starting.compareAndSet(false, true))) return
        val intent = Intent(context, WorkoutService::class.java).setAction(command.name)
            .putExtra("route", route).putExtra("health", profile?.heartRate == true)
        try {
            if (opening) context.startForegroundService(intent) else context.startService(intent)
        } catch (_: RuntimeException) {
            starting.value = false
            error.value = R.string.record_failed
        }
    }
}

/**
 * All commands, sensor samples and ticks pass through one consumer. A checkpoint and the discard
 * or save that follows it cannot race. A cold launch offers recovery without starting GPS silently.
 */
class WorkoutService : Service() {
    private sealed interface Event {
        data class Action(val command: Command, val route: String?) : Event
        data class Location(val position: Position) : Event
        data class Pulse(val value: Int?, val time: Long) : Event
        data class Pressure(val hPa: Float) : Event
        data object Tick : Event
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val events = Channel<Event>(Channel.UNLIMITED)
    private val dao by lazy { WatchDatabase.get(this).workouts() }
    private val notification by lazy { WorkoutNotification(this) }
    private val sensors by lazy {
        WatchSensors(
            this, { events.trySend(Event.Location(it)) }, { events.trySend(Event.Pressure(it)) },
            { events.trySend(Event.Pulse(it, System.currentTimeMillis())) },
        )
    }
    private var engine: WorkoutEngine? = null
    private var output: GuidanceOutput? = null
    private lateinit var profile: Profile
    private var foreground = false
    private var ending = false
    private var lastCommit = 0L
    private var lastNotification = 0L
    private var alert: Cue? = null
    private var alertUntil = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            try {
                for (event in events) {
                    if (ending) break
                    when (event) {
                        is Event.Action -> command(event)
                        is Event.Location -> engine?.let { active ->
                            val paused = active.isPaused
                            withContext(Dispatchers.Default) { active.position(event.position) }
                            if (paused != active.isPaused) publish(force = true)
                        }
                        is Event.Pulse -> engine?.pulse(event.value, event.time)
                        is Event.Pressure -> engine?.pressure(event.hPa)
                        Event.Tick -> if (engine != null) publish()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                finishService(R.string.record_failed)
            }
        }
        scope.launch {
            while (isActive) {
                delay(1000)
                events.trySend(Event.Tick)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val command = Command.entries.firstOrNull { it.name == intent?.action }
            ?: return START_NOT_STICKY.also { if (!foreground) stopSelf() }
        if (!foreground) {
            if (command != Command.START && command != Command.RECOVER) {
                stopSelf()
                return START_NOT_STICKY
            }
            if (!Access.gps(this) || !Access.locationEnabled(this)) {
                finishService(R.string.gps_required)
                return START_NOT_STICKY
            }
            var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            if (Build.VERSION.SDK_INT >= 34 && intent?.getBooleanExtra("health", false) == true && Access.pulse(this)) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
            }
            try {
                ServiceCompat.startForeground(this, WorkoutNotification.ID, notification.build(), types)
                foreground = true
            } catch (_: RuntimeException) {
                finishService(R.string.record_failed)
                return START_NOT_STICKY
            }
        }
        events.trySend(Event.Action(command, intent?.getStringExtra("route")))
        return START_NOT_STICKY
    }

    private suspend fun command(action: Event.Action) {
        if (action.command == Command.START || action.command == Command.RECOVER) {
            if (engine == null) open(action)
            return
        }
        val active = engine ?: return
        val now = System.currentTimeMillis()
        when (action.command) {
            Command.PAUSE -> {
                active.pause(now)
                sensors.stop()
            }
            Command.RESUME -> if (active.isPaused) {
                if (!active.isAutoPaused && !sensors.start(profile.heartRate)) {
                    finishService(R.string.gps_required)
                    return
                }
                active.resume(now)
            }
            Command.LAP -> active.lap(now)
            Command.SAVE -> {
                if (!active.isPaused) return
                val entry = active.readings(now).outing
                if (entry.count < 2) {
                    Recorder.error.value = R.string.need_points
                    return
                }
                val saved = entry.saved()
                dao.checkpoint(saved, active.pendingPoints())
                Recorder.saved.value = saved.id
                if (saved.delivery == Delivery.SENDING) SendWorker.queue(this, saved.id)
                finishService()
                return
            }
            Command.DISCARD -> {
                if (!active.isPaused) return
                dao.delete(active.initial.id)
                finishService()
                return
            }
            else -> return
        }
        publish(force = true)
    }

    private suspend fun open(action: Event.Action) {
        val recovering = action.command == Command.RECOVER
        val unfinished = dao.active()
        if (recovering != (unfinished != null)) {
            finishService(R.string.record_failed)
            return
        }
        val routeId = unfinished?.route ?: action.route
        val template = routeId?.let { dao.get(it) }
        if (routeId != null && template == null && !recovering) {
            finishService(R.string.route_missing)
            return
        }
        val (course, breaks) = withContext(Dispatchers.Default) {
            val markers = mutableSetOf<Int>()
            val points = template?.let { dao.points(it.id) }.orEmpty().mapIndexed { i, point ->
                if (point.newSegment) markers.add(i)
                GeoPoint(point.lat, point.lon)
            }
            points to markers
        }
        val existing = unfinished?.let { dao.points(it.id) }.orEmpty()
        val now = System.currentTimeMillis()
        profile = unfinished?.let { Profile.decode(it.sport, it.profile) } ?: Profiles(this).run { load(selected) }
        val outing = unfinished ?: Outing(
            UUID.randomUUID().toString(), getString(sportLabel(profile.sport)) + " · " + clock(now, "dd/MM/yyyy HH:mm"),
            profile.sport, now, profile.encode(), route = routeId, phoneRouteId = template?.phoneRouteId,
        )
        engine = withContext(Dispatchers.Default) { WorkoutEngine(outing, profile, course, existing, now, recovering, breaks) }
        if (!sensors.start(profile.heartRate)) {
            finishService(R.string.gps_required)
            return
        }
        if (!recovering) dao.start(outing)
        output = GuidanceOutput(this, profile)
        publish(force = true)
        Recorder.starting.value = false
    }

    private suspend fun publish(force: Boolean = false) {
        val active = engine ?: return
        val readings = active.readings(System.currentTimeMillis())
        val elapsed = SystemClock.elapsedRealtime()
        if (elapsed >= alertUntil) alert = null
        val next = active.takeCues().nextCue(alert, profile.voice && output?.voiceReady != false)
        if (next != null) {
            alert = next
            alertUntil = elapsed + 4500
            output?.announce(next, readings)
        }
        Recorder.current.value = LiveWorkout(readings, profile, sensors.hasPulse, output?.voiceReady, alert)
        if (force || (!active.isPaused && elapsed - lastCommit >= 3000)) {
            dao.checkpoint(readings.outing, active.pendingPoints())
            active.committed()
            lastCommit = elapsed
            if (!active.isPaused && (!Access.gps(this) || !Access.locationEnabled(this))) {
                finishService(R.string.gps_required)
                return
            }
        }
        if (force || (!active.isPaused && elapsed - lastNotification >= 15_000)) {
            notification.update(readings)
            lastNotification = elapsed
        }
    }

    private fun finishService(error: Int? = null) {
        ending = true
        if (error != null) Recorder.error.value = error
        sensors.stop()
        Recorder.current.value = null
        Recorder.starting.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        events.close()
        scope.cancel()
        sensors.stop()
        output?.stop()
        Recorder.current.value = null
        Recorder.starting.value = false
        super.onDestroy()
    }
}
