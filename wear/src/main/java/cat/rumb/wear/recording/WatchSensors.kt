package cat.rumb.wear.recording

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import cat.rumb.app.data.recording.GpsSource
import cat.rumb.app.data.recording.PressureSource
import kotlin.math.roundToInt

object Access {
    val pulsePermission: String
        get() = if (Build.VERSION.SDK_INT >= 36) "android.permission.health.READ_HEART_RATE"
        else Manifest.permission.BODY_SENSORS

    fun granted(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun gps(context: Context) = granted(context, Manifest.permission.ACCESS_FINE_LOCATION)
    fun locationEnabled(context: Context) =
        context.getSystemService(LocationManager::class.java)?.isLocationEnabled == true

    fun pulse(context: Context) = granted(context, pulsePermission)
}

/** Sensor callbacks run on main. The owner serializes samples with commands and checkpoints. */
class WatchSensors(
    private val context: Context,
    private val position: (Position) -> Unit,
    private val pressure: (Float) -> Unit,
    private val pulse: (Int?) -> Unit,
) : SensorEventListener {
    private val gps = GpsSource(context)
    private val barometer = PressureSource(context)
    private val sensors = context.getSystemService(SensorManager::class.java)
    private var lastPressureAt = 0L
    var hasPulse = false
        private set

    fun start(heartRate: Boolean): Boolean {
        stop()
        if (!Access.gps(context) || !Access.locationEnabled(context)) return false
        val started = gps.start(1000L) { loc ->
            if (loc.hasAccuracy()) {
                position(
                    Position(
                        loc.latitude, loc.longitude, loc.altitude.takeIf { loc.hasAltitude() },
                        loc.speed.toDouble().takeIf { loc.hasSpeed() },
                        loc.bearing.toDouble().takeIf { loc.hasBearing() }, loc.accuracy, loc.time,
                    ),
                )
            }
        }
        if (!started) return false
        runCatching {
            barometer.start { hPa ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastPressureAt >= 500) {
                    lastPressureAt = now
                    pressure(hPa)
                }
            }
        }
        if (heartRate && Access.pulse(context)) {
            hasPulse = runCatching {
                val sensor = sensors?.getDefaultSensor(Sensor.TYPE_HEART_RATE) ?: return@runCatching false
                sensors.registerListener(this, sensor, 1_000_000)
            }.getOrDefault(false)
        }
        return true
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!hasPulse) return
        val value = event.values.firstOrNull()
        pulse(value?.takeIf { event.accuracy > SensorManager.SENSOR_STATUS_UNRELIABLE && it in 1f..300f }?.roundToInt())
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (hasPulse && accuracy <= SensorManager.SENSOR_STATUS_UNRELIABLE) pulse(null)
    }

    fun stop() {
        hasPulse = false
        runCatching { gps.stop() }
        runCatching { barometer.stop() }
        sensors?.unregisterListener(this)
    }
}
