package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLngPoint(
    val lat: Double,
    val lng: Double
) {
    fun encode(): String = "%.5f,%.5f".format(java.util.Locale.US, lat, lng)

    companion object {
        fun decode(raw: String): LatLngPoint? {
            val parts = raw.split(",")
            if (parts.size != 2) return null
            val lat = parts[0].toDoubleOrNull() ?: return null
            val lng = parts[1].toDoubleOrNull() ?: return null
            if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return null
            return LatLngPoint(lat, lng)
        }
    }
}

fun haversineKm(a: LatLngPoint, b: LatLngPoint): Double {
    val r = 6371.0
    val dLat = Math.toRadians(b.lat - a.lat)
    val dLng = Math.toRadians(b.lng - a.lng)
    val sinLat = sin(dLat / 2.0)
    val sinLng = sin(dLng / 2.0)
    val h = sinLat.pow(2.0) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sinLng.pow(2.0)
    return 2.0 * r * atan2(sqrt(h), sqrt((1.0 - h).coerceAtLeast(0.0)))
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Rider",
    val bikeModel: String = "",
    val voiceCommandsEnabled: Boolean = true,
    val activeTripId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class TripHistoryRecord(
    @DocumentId val id: String = "",
    val tripCode: String = "",
    val title: String = "",
    val destinationName: String = "",
    val durationSec: Long = 0L,
    val distanceKm: Double = 0.0,
    val maxSpeedKmh: Double = 0.0,
    val riderCount: Long = 1L,
    val riderNames: List<String> = emptyList(),
    @ServerTimestamp val endedAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RiderFriend(
    @DocumentId val id: String = "",
    val friendUid: String = "",
    val displayName: String = "",
    val bikeModel: String = "",
    val ridesTogether: Long = 1L,
    @ServerTimestamp val lastRodeAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null
)

enum class TripStatus {
    ACTIVE,
    ENDED;

    companion object {
        fun fromRaw(raw: String?): TripStatus =
            entries.firstOrNull { it.name == raw } ?: ACTIVE
    }
}

@Keep
@IgnoreExtraProperties
data class TripRoom(
    @DocumentId val id: String = "",
    val code: String = "",
    val title: String = "",
    val hostUid: String = "",
    val hostName: String = "",
    val status: String = TripStatus.ACTIVE.name,
    val memberUids: List<String> = emptyList(),
    val destinationName: String = "",
    val destLat: Double? = null,
    val destLng: Double? = null,
    val routePoints: List<String> = emptyList(),
    val routeDistanceKm: Double? = null,
    val routeDurationMin: Long? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    @ServerTimestamp val endedAt: Timestamp? = null
) {
    val parsedStatus: TripStatus get() = TripStatus.fromRaw(status)

    fun decodedRoute(): List<LatLngPoint> = routePoints.mapNotNull { LatLngPoint.decode(it) }
}

@Keep
@IgnoreExtraProperties
data class RiderPresence(
    @DocumentId val id: String = "",
    val uid: String = "",
    val displayName: String = "Rider",
    val bikeModel: String = "",
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val speedKmh: Double = 0.0,
    val bearing: Double = 0.0,
    val muted: Boolean = false,
    val speaking: Boolean = false,
    val voiceControlActive: Boolean = true,
    val headsetConnected: Boolean = false,
    val online: Boolean = true,
    val trailPoints: List<String> = emptyList(),
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun hasValidFix(): Boolean = !(lat == 0.0 && lng == 0.0)
    fun decodedTrail(): List<LatLngPoint> = trailPoints.mapNotNull { LatLngPoint.decode(it) }
}

enum class PinType(val label: String) {
    FUEL("Fuel Stop"),
    HAZARD("Road Hazard"),
    REGROUP("Regroup Point"),
    SCENIC("Photo / Break");

    companion object {
        fun fromRaw(raw: String?): PinType =
            entries.firstOrNull { it.name == raw } ?: REGROUP
    }
}

data class RoadPin(
    val id: String,
    val type: PinType,
    val lat: Double,
    val lng: Double,
    val label: String,
    val authorName: String,
    val timestampMs: Long
) {
    fun encode(): String {
        val safeLabel = label.replace("|", " ").take(48)
        val safeAuthor = authorName.replace("|", " ").take(32)
        return listOf(
            id.take(24),
            type.name,
            "%.5f".format(java.util.Locale.US, lat),
            "%.5f".format(java.util.Locale.US, lng),
            safeLabel,
            safeAuthor,
            timestampMs.toString()
        ).joinToString("|")
    }

    companion object {
        fun decode(raw: String): RoadPin? {
            val parts = raw.split("|")
            if (parts.size < 7) return null
            val lat = parts[2].toDoubleOrNull() ?: return null
            val lng = parts[3].toDoubleOrNull() ?: return null
            val ts = parts[6].toLongOrNull() ?: 0L
            return RoadPin(
                id = parts[0],
                type = PinType.fromRaw(parts[1]),
                lat = lat,
                lng = lng,
                label = parts[4],
                authorName = parts[5],
                timestampMs = ts
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class SharedPinsDoc(
    @DocumentId val id: String = "",
    val pins: List<String> = emptyList(),
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun decodedPins(): List<RoadPin> = pins.mapNotNull { RoadPin.decode(it) }
}

@Keep
@IgnoreExtraProperties
data class WebRtcSignal(
    @DocumentId val id: String = "",
    val callerUid: String = "",
    val calleeUid: String = "",
    val offerSdp: String? = null,
    val answerSdp: String? = null,
    val callerCandidates: List<String> = emptyList(),
    val calleeCandidates: List<String> = emptyList(),
    val sessionEpoch: Long = 1L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class RouteSearchResult(
    val displayName: String,
    val shortName: String,
    val lat: Double,
    val lng: Double
)

data class PlannedRoute(
    val destinationName: String,
    val destLat: Double,
    val destLng: Double,
    val points: List<LatLngPoint>,
    val distanceKm: Double,
    val durationMin: Long
)

data class TripSummaryData(
    val tripCode: String,
    val title: String,
    val destinationName: String,
    val durationSec: Long,
    val distanceKm: Double,
    val maxSpeedKmh: Double,
    val riderNames: List<String>
)
