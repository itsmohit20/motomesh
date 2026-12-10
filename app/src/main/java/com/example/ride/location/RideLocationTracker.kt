package com.example.ride.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Looper
import android.util.Log
import com.example.data.model.LatLngPoint
import com.example.data.model.haversineKm
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class RideTelemetry(
    val hasFix: Boolean = false,
    val currentPoint: LatLngPoint? = null,
    val speedKmh: Double = 0.0,
    val maxSpeedKmh: Double = 0.0,
    val bearing: Double = 0.0,
    val totalDistanceKm: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val trail: List<LatLngPoint> = emptyList()
)

class RideLocationTracker(context: Context) {

    private val client = LocationServices.getFusedLocationProviderClient(context.applicationContext)
    private var tracking = false
    private var lastRecordedPoint: LatLngPoint? = null

    private val _telemetry = MutableStateFlow(RideTelemetry())
    val telemetry: StateFlow<RideTelemetry> = _telemetry.asStateFlow()

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            handleLocation(loc)
        }
    }

    @SuppressLint("MissingPermission")
    fun startTracking() {
        if (tracking) return
        tracking = true
        lastRecordedPoint = null
        _telemetry.value = RideTelemetry()

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2500L)
            .setMinUpdateIntervalMillis(1500L)
            .setMinUpdateDistanceMeters(3f)
            .build()

        runCatching {
            client.lastLocation.addOnSuccessListener { loc ->
                if (loc != null && !_telemetry.value.hasFix) {
                    handleLocation(loc)
                }
            }
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        }.onFailure { err ->
            Log.w(TAG, "Unable to start location updates: ${err.message}")
            tracking = false
        }
    }

    fun stopTracking() {
        if (!tracking) return
        tracking = false
        runCatching {
            client.removeLocationUpdates(callback)
        }
    }

    private fun handleLocation(loc: Location) {
        val point = LatLngPoint(loc.latitude, loc.longitude)
        val rawSpeedKmh = if (loc.hasSpeed()) (loc.speed * 3.6).coerceIn(0.0, 420.0) else 0.0
        val cleanSpeedKmh = if (rawSpeedKmh < 1.8) 0.0 else rawSpeedKmh
        val bearing = if (loc.hasBearing()) loc.bearing.toDouble() else _telemetry.value.bearing

        val current = _telemetry.value
        val prev = lastRecordedPoint
        var nextDistance = current.totalDistanceKm
        val nextTrail = current.trail.toMutableList()

        if (prev == null) {
            lastRecordedPoint = point
            nextTrail.add(point)
        } else {
            val deltaKm = haversineKm(prev, point)
            // Filter obvious GPS jumps (> 0.5 km in one 2.5s tick) and sub-5m stationary noise
            if (deltaKm in 0.005..0.5) {
                nextDistance += deltaKm
                lastRecordedPoint = point
                nextTrail.add(point)
                if (nextTrail.size > MAX_TRAIL_POINTS) {
                    nextTrail.removeAt(0)
                }
            }
        }

        _telemetry.value = current.copy(
            hasFix = true,
            currentPoint = point,
            speedKmh = cleanSpeedKmh,
            maxSpeedKmh = maxOf(current.maxSpeedKmh, cleanSpeedKmh),
            bearing = bearing,
            totalDistanceKm = nextDistance,
            accuracyMeters = loc.accuracy,
            trail = nextTrail
        )
    }

    private companion object {
        const val TAG = "RideLocationTracker"
        const val MAX_TRAIL_POINTS = 150
    }
}
