package com.example.data.routing

import com.example.data.model.LatLngPoint
import com.example.data.model.PlannedRoute
import com.example.data.model.RouteSearchResult
import com.example.data.model.haversineKm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

/**
 * Zero-API-key OpenStreetMap Nominatim geocoding and OSRM road-following routing service.
 */
class RouteApiService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", "MotoMesh-Android/1.0 (motorcycle-intercom-routes)")
                .header("Accept", "application/json")
                .build()
            chain.proceed(request)
        }
        .build()

    suspend fun searchPlaces(query: String): List<RouteSearchResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()
        try {
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            val url = "https://nominatim.openstreetmap.org/search?q=$encoded&format=json&limit=6&addressdetails=1"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val body = resp.body?.string() ?: return@withContext emptyList()
                val array = JSONArray(body)
                buildList {
                    for (i in 0 until array.length()) {
                        val obj = array.getJSONObject(i)
                        val lat = obj.optString("lat").toDoubleOrNull() ?: continue
                        val lng = obj.optString("lon").toDoubleOrNull() ?: continue
                        val display = obj.optString("display_name", "Selected Place")
                        val shortName = obj.optString("name").ifBlank {
                            display.substringBefore(",").trim()
                        }
                        add(
                            RouteSearchResult(
                                displayName = display,
                                shortName = shortName.ifBlank { display.take(40) },
                                lat = lat,
                                lng = lng
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchRoadRoute(
        origin: LatLngPoint?,
        destName: String,
        destLat: Double,
        destLng: Double
    ): PlannedRoute = withContext(Dispatchers.IO) {
        val destPoint = LatLngPoint(destLat, destLng)
        if (origin == null || (origin.lat == 0.0 && origin.lng == 0.0)) {
            return@withContext PlannedRoute(
                destinationName = destName,
                destLat = destLat,
                destLng = destLng,
                points = listOf(destPoint),
                distanceKm = 0.0,
                durationMin = 0L
            )
        }

        try {
            val coords = "${origin.lng},${origin.lat};${destLng},${destLat}"
            val url = "https://router.project-osrm.org/route/v1/driving/$coords?overview=simplified&geometries=geojson"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string()
                    if (!body.isNullOrBlank()) {
                        val json = JSONObject(body)
                        val routes = json.optJSONArray("routes")
                        if (routes != null && routes.length() > 0) {
                            val first = routes.getJSONObject(0)
                            val distanceKm = first.optDouble("distance", 0.0) / 1000.0
                            val durationMin = (first.optDouble("duration", 0.0) / 60.0).roundToLong().coerceAtLeast(1L)
                            val geometry = first.optJSONObject("geometry")
                            val coordArray = geometry?.optJSONArray("coordinates")
                            val rawPoints = buildList {
                                if (coordArray != null) {
                                    for (i in 0 until coordArray.length()) {
                                        val pair = coordArray.optJSONArray(i) ?: continue
                                        val lng = pair.optDouble(0, Double.NaN)
                                        val lat = pair.optDouble(1, Double.NaN)
                                        if (!lat.isNaN() && !lng.isNaN()) {
                                            add(LatLngPoint(lat, lng))
                                        }
                                    }
                                }
                            }
                            val sampled = downsample(rawPoints, maxPoints = 240)
                            if (sampled.size >= 2) {
                                return@withContext PlannedRoute(
                                    destinationName = destName,
                                    destLat = destLat,
                                    destLng = destLng,
                                    points = sampled,
                                    distanceKm = distanceKm,
                                    durationMin = durationMin
                                )
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Fall back to direct great-circle segment if OSRM is temporarily unreachable
        }

        val fallbackKm = haversineKm(origin, destPoint)
        val fallbackMin = ((fallbackKm / 60.0) * 60.0).roundToLong().coerceAtLeast(1L)
        PlannedRoute(
            destinationName = destName,
            destLat = destLat,
            destLng = destLng,
            points = listOf(origin, destPoint),
            distanceKm = fallbackKm,
            durationMin = fallbackMin
        )
    }

    private fun downsample(points: List<LatLngPoint>, maxPoints: Int): List<LatLngPoint> {
        if (points.size <= maxPoints) return points
        val step = (points.size - 1).toDouble() / (maxPoints - 1).toDouble()
        return buildList(maxPoints) {
            for (i in 0 until maxPoints - 1) {
                add(points[(i * step).toInt().coerceIn(0, points.lastIndex)])
            }
            add(points.last())
        }
    }
}
