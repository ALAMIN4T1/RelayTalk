package com.example.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Surface
import androidx.core.content.ContextCompat
import com.example.core.EventLogger
import com.example.core.GeoUtils
import com.example.core.GpsMode
import com.example.core.LocationFix
import com.example.core.LogCategory
import com.example.core.PowerMode
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class GnssTelemetry(
    val satellitesUsed: Int = 0,
    val satellitesInView: Int = 0
)

/**
 * Upgraded foreground location tracker combining:
 * - High-accuracy or Balanced FusedLocationProviderClient
 * - Direct hardware GPS_PROVIDER fallback & enrichment (works fully offline!)
 * - Real GNSS satellite counts via GnssStatus.Callback (API 24+)
 * - Real compass heading via Rotation Vector / Accel+Mag with DisplayManager rotation remapping
 * - Live breadcrumb trail history (up to 120 points)
 */
class TeamLocationTracker(
    private val context: Context,
    private val logger: EventLogger
) {
    private val _currentFix = MutableStateFlow<LocationFix?>(null)
    val currentFix: StateFlow<LocationFix?> = _currentFix.asStateFlow()

    private val _gnssTelemetry = MutableStateFlow(GnssTelemetry())
    val gnssTelemetry: StateFlow<GnssTelemetry> = _gnssTelemetry.asStateFlow()

    private val _locationTrail = MutableStateFlow<List<LocationFix>>(emptyList())
    val locationTrail: StateFlow<List<LocationFix>> = _locationTrail.asStateFlow()

    private val _headingDeg = MutableStateFlow(0f)
    val headingDeg: StateFlow<Float> = _headingDeg.asStateFlow()

    private var gpsMode: GpsMode = GpsMode.BALANCED
    private var powerMode: PowerMode = PowerMode.BALANCED_ECO
    private var mapScreenVisible: Boolean = false
    private var fusedClient: FusedLocationProviderClient? = null
    private var locationManager: LocationManager? = null
    private var sensorManager: SensorManager? = null
    private var active = false
    private var gnssCallback: GnssStatus.Callback? = null
    private var compassActive = false
    private var activeCancelToken: CancellationTokenSource? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    // Compass sensor scratch arrays
    private val rotMatrix = FloatArray(9)
    private val remappedMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private var lastAccel: FloatArray? = null
    private var lastMag: FloatArray? = null
    private var smoothedHeading: Float? = null

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { publishLocation(it, "FUSED") }
        }
    }

    private val legacyListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val prov = when (location.provider) {
                LocationManager.GPS_PROVIDER -> "GPS"
                LocationManager.NETWORK_PROVIDER -> "NET"
                else -> "LOC"
            }
            publishLocation(location, prov)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val rawDeg = when (event.sensor.type) {
                Sensor.TYPE_ROTATION_VECTOR -> {
                    SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                    computeRemappedAzimuth(rotMatrix)
                }
                Sensor.TYPE_ACCELEROMETER -> {
                    lastAccel = event.values.clone()
                    val m = lastMag ?: return
                    if (!SensorManager.getRotationMatrix(rotMatrix, null, lastAccel, m)) return
                    computeRemappedAzimuth(rotMatrix)
                }
                Sensor.TYPE_MAGNETIC_FIELD -> {
                    lastMag = event.values.clone()
                    val a = lastAccel ?: return
                    if (!SensorManager.getRotationMatrix(rotMatrix, null, a, lastMag)) return
                    computeRemappedAzimuth(rotMatrix)
                }
                else -> return
            }
            val prev = smoothedHeading
            val next = if (prev == null) {
                rawDeg
            } else {
                var diff = rawDeg - prev
                if (diff > 180f) diff -= 360f
                if (diff < -180f) diff += 360f
                ((prev + diff * 0.18f) + 360f) % 360f
            }
            smoothedHeading = next
            if (prev == null || kotlin.math.abs(next - _headingDeg.value) >= 1.5f) {
                _headingDeg.value = next
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private fun computeRemappedAzimuth(srcMatrix: FloatArray): Float {
        val displayManager = context.getSystemService(DisplayManager::class.java)
        val rotation = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        val (axisX, axisY) = when (rotation) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        SensorManager.remapCoordinateSystem(srcMatrix, axisX, axisY, remappedMatrix)
        SensorManager.getOrientation(remappedMatrix, orientationAngles)
        val deg = Math.toDegrees(orientationAngles[0].toDouble()).toFloat()
        return (deg + 360f) % 360f
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    fun isGpsHardwareEnabled(): Boolean {
        return try {
            val lm = locationManager ?: (context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager)
                .also { locationManager = it } ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lm.isLocationEnabled
            } else {
                @Suppress("DEPRECATION")
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun setPowerMode(mode: PowerMode) {
        if (powerMode == mode) return
        powerMode = mode
        if (active) {
            stopLocationUpdatesOnly()
            startLocationUpdates()
            logger.log(LogCategory.SYSTEM, "GPS interval adjusted for ${mode.label}.")
        }
    }

    fun setMapScreenVisible(visible: Boolean) {
        if (mapScreenVisible == visible) return
        mapScreenVisible = visible
        if (visible && active) {
            startCompass()
            startGnssStatusUpdates()
        } else if (!visible && powerMode != PowerMode.PERFORMANCE) {
            stopCompass()
            stopGnssStatusUpdates()
        }
    }

    fun setMode(mode: GpsMode) {
        if (gpsMode == mode) return
        gpsMode = mode
        if (active) {
            stopLocationUpdatesOnly()
            startLocationUpdates()
            logger.log(LogCategory.SYSTEM, "GPS mode switched to ${mode.label}.")
        }
    }

    fun getMode(): GpsMode = gpsMode

    fun clearTrail() {
        val latest = _currentFix.value
        _locationTrail.value = if (latest != null) listOf(latest) else emptyList()
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (active) return
        if (!hasLocationPermission()) return
        active = true
        startLocationUpdates()
        if (mapScreenVisible || powerMode == PowerMode.PERFORMANCE) {
            startGnssStatusUpdates()
            startCompass()
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        val effectiveInterval = maxOf(
            if (gpsMode == GpsMode.HIGH_ACCURACY) 3_000L else 10_000L,
            powerMode.gpsIntervalMs
        )
        val (priority, intervalMs, minIntervalMs, minDistM) = when {
            powerMode == PowerMode.ULTRA_SAVER ->
                Tuple4(Priority.PRIORITY_BALANCED_POWER_ACCURACY, effectiveInterval, 12_000L, 10f)
            gpsMode == GpsMode.HIGH_ACCURACY ->
                Tuple4(Priority.PRIORITY_HIGH_ACCURACY, effectiveInterval, (effectiveInterval / 2).coerceAtLeast(1_500L), if (powerMode == PowerMode.PERFORMANCE) 1f else 4f)
            else ->
                Tuple4(Priority.PRIORITY_BALANCED_POWER_ACCURACY, effectiveInterval, (effectiveInterval / 2).coerceAtLeast(5_000L), 5f)
        }

        // Seed last-known location immediately from GPS/Network/Fused
        val lm = locationManager ?: (context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager)
            .also { locationManager = it }

        if (lm != null) {
            val lastGps = runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
            val lastNet = runCatching { lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
            val best = listOfNotNull(lastGps, lastNet).maxByOrNull { it.time }
            best?.let {
                val p = if (it.provider == LocationManager.GPS_PROVIDER) "GPS" else "NET"
                publishLocation(it, p)
            }
        }

        // Start FusedLocationProviderClient
        val startedFused = try {
            val client = fusedClient ?: LocationServices.getFusedLocationProviderClient(context)
                .also { fusedClient = it }
            client.lastLocation.addOnSuccessListener { loc ->
                if (loc != null) publishLocation(loc, "FUSED")
            }
            val request = LocationRequest.Builder(priority, intervalMs)
                .setMinUpdateIntervalMillis(minIntervalMs)
                .setMinUpdateDistanceMeters(minDistM)
                .setWaitForAccurateLocation(false)
                .build()
            client.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
            logger.log(LogCategory.SYSTEM, "Live GPS enabled (${gpsMode.label}).")
            true
        } catch (_: Exception) {
            false
        }

        // Always attach direct hardware GPS listener in High Accuracy mode (or when Fused fails)
        if (lm != null && hasFineLocationPermission() && (!startedFused || gpsMode == GpsMode.HIGH_ACCURACY)) {
            runCatching {
                if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    lm.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        intervalMs,
                        minDistM,
                        legacyListener,
                        Looper.getMainLooper()
                    )
                }
            }
            if (!startedFused) {
                runCatching {
                    if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                        lm.requestLocationUpdates(
                            LocationManager.NETWORK_PROVIDER,
                            15_000L,
                            5f,
                            legacyListener,
                            Looper.getMainLooper()
                        )
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun requestImmediateFix(onResult: ((LocationFix?) -> Unit)? = null) {
        if (!hasLocationPermission()) {
            onResult?.invoke(null)
            return
        }
        try {
            activeCancelToken?.cancel()
            val tokenSource = CancellationTokenSource().also { activeCancelToken = it }
            val client = fusedClient ?: LocationServices.getFusedLocationProviderClient(context)
                .also { fusedClient = it }
            client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, tokenSource.token)
                .addOnSuccessListener { loc ->
                    if (loc != null) {
                        val fix = publishLocation(loc, "GPS")
                        onResult?.invoke(fix)
                    } else {
                        onResult?.invoke(_currentFix.value)
                    }
                }
                .addOnFailureListener {
                    onResult?.invoke(_currentFix.value)
                }
        } catch (_: Exception) {
            onResult?.invoke(_currentFix.value)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startGnssStatusUpdates() {
        if (!hasFineLocationPermission() || Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        if (gnssCallback != null) return
        val lm = locationManager ?: (context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager)
            .also { locationManager = it } ?: return
        val cb = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                val total = status.satelliteCount
                var used = 0
                for (i in 0 until total) {
                    if (status.usedInFix(i)) used++
                }
                _gnssTelemetry.value = GnssTelemetry(
                    satellitesUsed = used,
                    satellitesInView = total
                )
            }
        }
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                lm.registerGnssStatusCallback(context.mainExecutor, cb)
            } else {
                @Suppress("DEPRECATION")
                lm.registerGnssStatusCallback(cb, mainHandler)
            }
        }.getOrDefault(false)
        if (ok) gnssCallback = cb
    }

    private fun startCompass() {
        if (compassActive) return
        val sm = sensorManager ?: (context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager)
            .also { sensorManager = it } ?: return
        val rotVector = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (rotVector != null) {
            compassActive = sm.registerListener(sensorListener, rotVector, SensorManager.SENSOR_DELAY_UI)
        } else {
            val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val mag = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
            if (accel != null && mag != null) {
                val aOk = sm.registerListener(sensorListener, accel, SensorManager.SENSOR_DELAY_UI)
                val mOk = sm.registerListener(sensorListener, mag, SensorManager.SENSOR_DELAY_UI)
                compassActive = aOk && mOk
            }
        }
    }

    private fun stopGnssStatusUpdates() {
        gnssCallback?.let { cb ->
            runCatching { locationManager?.unregisterGnssStatusCallback(cb) }
        }
        gnssCallback = null
    }

    private fun stopCompass() {
        if (compassActive) {
            runCatching { sensorManager?.unregisterListener(sensorListener) }
            compassActive = false
        }
    }

    private fun stopLocationUpdatesOnly() {
        runCatching { fusedClient?.removeLocationUpdates(fusedCallback) }
        runCatching { locationManager?.removeUpdates(legacyListener) }
    }

    fun stop() {
        active = false
        activeCancelToken?.cancel()
        activeCancelToken = null
        stopLocationUpdatesOnly()
        stopGnssStatusUpdates()
        stopCompass()
    }

    private fun publishLocation(loc: Location, providerTag: String): LocationFix {
        val current = _currentFix.value
        val now = System.currentTimeMillis()
        // Reject noticeably worse stale readings if we just received a sharp fix
        if (current != null && now - current.timestampMs < 6_000L && loc.accuracy > current.accuracyMeters + 25f) {
            return current
        }

        val sats = _gnssTelemetry.value
        val fix = LocationFix(
            latitude = loc.latitude,
            longitude = loc.longitude,
            accuracyMeters = loc.accuracy,
            timestampMs = now,
            altitudeMeters = if (loc.hasAltitude()) loc.altitude else current?.altitudeMeters,
            speedMps = if (loc.hasSpeed()) loc.speed else null,
            bearingDeg = if (loc.hasBearing()) loc.bearing else null,
            provider = providerTag,
            satellitesUsed = sats.satellitesUsed,
            satellitesInView = sats.satellitesInView
        )
        _currentFix.value = fix

        // Append to offline breadcrumb trail (keep up to 120 points, spaced >= 4 m)
        val trail = _locationTrail.value
        val last = trail.lastOrNull()
        val movedEnough = last == null ||
            GeoUtils.distanceMeters(last.latitude, last.longitude, fix.latitude, fix.longitude) >= 4.0
        if (movedEnough) {
            _locationTrail.value = (trail + fix).takeLast(MAX_TRAIL_POINTS)
        }
        return fix
    }

    private data class Tuple4<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    companion object {
        const val MAX_TRAIL_POINTS = 120
    }
}
