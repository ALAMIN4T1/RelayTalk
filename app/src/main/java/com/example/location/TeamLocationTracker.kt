package com.example.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.core.EventLogger
import com.example.core.LocationFix
import com.example.core.LogCategory
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Foreground-only location tracker using FusedLocationProviderClient with automatic
 * fallback to standard Android LocationManager. Never crashes if permission or GPS is off.
 */
class TeamLocationTracker(
    private val context: Context,
    private val logger: EventLogger
) {
    private val _currentFix = MutableStateFlow<LocationFix?>(null)
    val currentFix: StateFlow<LocationFix?> = _currentFix.asStateFlow()

    private var fusedClient: FusedLocationProviderClient? = null
    private var locationManager: LocationManager? = null
    private var active = false

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { publishLocation(it) }
        }
    }

    private val legacyListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            publishLocation(location)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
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

    @SuppressLint("MissingPermission")
    fun start() {
        if (active) return
        if (!hasLocationPermission()) {
            return
        }
        active = true

        // Try FusedLocationProviderClient first (best accuracy + battery balance)
        val startedFused = try {
            val client = fusedClient ?: LocationServices.getFusedLocationProviderClient(context)
                .also { fusedClient = it }
            client.lastLocation.addOnSuccessListener { loc ->
                if (loc != null) publishLocation(loc)
            }
            val request = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 12_000L)
                .setMinUpdateIntervalMillis(6_000L)
                .setMinUpdateDistanceMeters(3f)
                .build()
            client.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
            logger.log(LogCategory.SYSTEM, "Live location tracking enabled.")
            true
        } catch (_: Exception) {
            false
        }

        if (!startedFused) {
            try {
                val lm = locationManager ?: (context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager)
                    .also { locationManager = it }
                if (lm != null) {
                    val lastGps = runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
                    val lastNet = runCatching { lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
                    val best = listOfNotNull(lastGps, lastNet).maxByOrNull { it.time }
                    best?.let { publishLocation(it) }

                    if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 12_000L, 3f, legacyListener, Looper.getMainLooper())
                    }
                    if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                        lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 15_000L, 5f, legacyListener, Looper.getMainLooper())
                    }
                }
            } catch (_: Exception) {
                logger.log(LogCategory.SYSTEM, "Waiting for GPS/location service.")
            }
        }
    }

    fun stop() {
        active = false
        try {
            fusedClient?.removeLocationUpdates(fusedCallback)
        } catch (_: Exception) {
        }
        try {
            locationManager?.removeUpdates(legacyListener)
        } catch (_: Exception) {
        }
    }

    private fun publishLocation(loc: Location) {
        _currentFix.value = LocationFix(
            latitude = loc.latitude,
            longitude = loc.longitude,
            accuracyMeters = loc.accuracy,
            timestampMs = System.currentTimeMillis()
        )
    }
}
