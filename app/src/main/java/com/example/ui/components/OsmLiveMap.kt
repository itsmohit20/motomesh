package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.model.LatLngPoint
import com.example.data.model.PinType
import com.example.data.model.RiderPresence
import com.example.data.model.RoadPin
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File
import kotlin.math.roundToInt

enum class MapCameraMode {
    FOLLOW_SELF,
    FIT_PACK,
    FREE
}

private val CartoDarkMatterTiles: OnlineTileSourceBase = object : XYTileSource(
    "CartoDarkMatter",
    1,
    19,
    256,
    ".png",
    arrayOf(
        "https://a.basemaps.cartocdn.com/dark_all/",
        "https://b.basemaps.cartocdn.com/dark_all/",
        "https://c.basemaps.cartocdn.com/dark_all/",
        "https://d.basemaps.cartocdn.com/dark_all/"
    )
) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val z = MapTileIndex.getZoom(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        return "${baseUrl}$z/$x/$y.png"
    }
}

private val RIDER_TRAIL_COLORS = listOf(
    Color.parseColor("#00E5FF"),
    Color.parseColor("#FF6B9D"),
    Color.parseColor("#A78BFA"),
    Color.parseColor("#38BDF8"),
    Color.parseColor("#FACC15")
)

@Composable
fun OsmLiveMap(
    modifier: Modifier = Modifier,
    myUid: String,
    myPoint: LatLngPoint?,
    myTrail: List<LatLngPoint>,
    riders: List<RiderPresence>,
    plannedRoute: List<LatLngPoint>,
    destinationPoint: LatLngPoint?,
    destinationName: String,
    roadPins: List<RoadPin>,
    cameraMode: MapCameraMode,
    cameraTrigger: Int,
    onMapLongPress: (Double, Double) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val mapView = remember {
        configureOsmdroid(context)
        MapView(context).apply {
            setTileSource(CartoDarkMatterTiles)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 4.0
            maxZoomLevel = 19.0
            controller.setZoom(14.5)
            controller.setCenter(GeoPoint(37.7749, -122.4194))
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDetach()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { mapView },
        update = { view ->
            view.overlays.clear()

            // 1. Long-press overlay for dropping quick destination waypoints
            val eventsOverlay = MapEventsOverlay(object : MapEventsReceiver {
                override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean = false
                override fun longPressHelper(p: GeoPoint?): Boolean {
                    if (p != null) {
                        onMapLongPress(p.latitude, p.longitude)
                        return true
                    }
                    return false
                }
            })
            view.overlays.add(eventsOverlay)

            // 2. Shared planned road route (glowing Signal Amber ribbon)
            if (plannedRoute.size >= 2) {
                val geoPoints = plannedRoute.map { GeoPoint(it.lat, it.lng) }
                val glowLine = Polyline(view).apply {
                    setPoints(geoPoints)
                    outlinePaint.color = Color.argb(95, 255, 159, 28)
                    outlinePaint.strokeWidth = 22f
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                    outlinePaint.strokeJoin = Paint.Join.ROUND
                }
                val coreLine = Polyline(view).apply {
                    setPoints(geoPoints)
                    outlinePaint.color = Color.parseColor("#FF9F1C")
                    outlinePaint.strokeWidth = 9f
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                    outlinePaint.strokeJoin = Paint.Join.ROUND
                }
                view.overlays.add(glowLine)
                view.overlays.add(coreLine)
            }

            // 3. Individual rider live trails
            val otherRiders = riders.filter { it.uid != myUid }
            otherRiders.forEachIndexed { idx, rider ->
                val trail = rider.decodedTrail()
                if (trail.size >= 2) {
                    val color = RIDER_TRAIL_COLORS[idx % RIDER_TRAIL_COLORS.size]
                    val line = Polyline(view).apply {
                        setPoints(trail.map { GeoPoint(it.lat, it.lng) })
                        outlinePaint.color = color
                        outlinePaint.strokeWidth = 7f
                        outlinePaint.strokeCap = Paint.Cap.ROUND
                    }
                    view.overlays.add(line)
                }
            }
            if (myTrail.size >= 2) {
                val selfLine = Polyline(view).apply {
                    setPoints(myTrail.map { GeoPoint(it.lat, it.lng) })
                    outlinePaint.color = Color.parseColor("#B8FF2C")
                    outlinePaint.strokeWidth = 8f
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                }
                view.overlays.add(selfLine)
            }

            // 4. Destination marker
            if (destinationPoint != null) {
                val destMarker = Marker(view).apply {
                    position = GeoPoint(destinationPoint.lat, destinationPoint.lng)
                    title = destinationName.ifBlank { "Destination" }
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    icon = createPinDrawable(
                        context = context,
                        badgeColor = Color.parseColor("#FF9F1C"),
                        symbol = "DEST",
                        label = destinationName.ifBlank { "Finish" }
                    )
                }
                view.overlays.add(destMarker)
            }

            // 5. Shared road alert pins
            roadPins.forEach { pin ->
                val (badgeColor, tag) = when (pin.type) {
                    PinType.FUEL -> Color.parseColor("#00E5FF") to "FUEL"
                    PinType.HAZARD -> Color.parseColor("#FF3B30") to "HAZARD"
                    PinType.REGROUP -> Color.parseColor("#B8FF2C") to "PACK"
                    PinType.SCENIC -> Color.parseColor("#A78BFA") to "BREAK"
                }
                val marker = Marker(view).apply {
                    position = GeoPoint(pin.lat, pin.lng)
                    title = "${pin.type.label}: ${pin.label}"
                    snippet = "Dropped by ${pin.authorName}"
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    icon = createPinDrawable(context, badgeColor, tag, pin.label)
                }
                view.overlays.add(marker)
            }

            // 6. Live rider markers
            val allBoundingPoints = mutableListOf<GeoPoint>()
            destinationPoint?.let { allBoundingPoints.add(GeoPoint(it.lat, it.lng)) }

            otherRiders.forEachIndexed { idx, rider ->
                if (!rider.hasValidFix()) return@forEachIndexed
                val gp = GeoPoint(rider.lat, rider.lng)
                allBoundingPoints.add(gp)
                val accent = RIDER_TRAIL_COLORS[idx % RIDER_TRAIL_COLORS.size]
                val marker = Marker(view).apply {
                    position = gp
                    title = rider.displayName
                    snippet = "${rider.speedKmh.roundToInt()} km/h"
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = createRiderMarkerDrawable(
                        context = context,
                        name = rider.displayName,
                        speedKmh = rider.speedKmh.roundToInt(),
                        accentColor = accent,
                        speaking = rider.speaking,
                        muted = rider.muted,
                        isSelf = false
                    )
                }
                view.overlays.add(marker)
            }

            val selfPresence = riders.firstOrNull { it.uid == myUid }
            val selfCoord = myPoint ?: selfPresence?.takeIf { it.hasValidFix() }?.let {
                LatLngPoint(it.lat, it.lng)
            }
            if (selfCoord != null) {
                val gp = GeoPoint(selfCoord.lat, selfCoord.lng)
                allBoundingPoints.add(gp)
                val selfMarker = Marker(view).apply {
                    position = gp
                    title = selfPresence?.displayName ?: "You"
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = createRiderMarkerDrawable(
                        context = context,
                        name = "YOU",
                        speedKmh = (selfPresence?.speedKmh ?: 0.0).roundToInt(),
                        accentColor = Color.parseColor("#B8FF2C"),
                        speaking = selfPresence?.speaking ?: false,
                        muted = selfPresence?.muted ?: false,
                        isSelf = true
                    )
                }
                view.overlays.add(selfMarker)
            }

            // 7. Camera positioning
            when (cameraMode) {
                MapCameraMode.FOLLOW_SELF -> {
                    val target = selfCoord?.let { GeoPoint(it.lat, it.lng) }
                        ?: destinationPoint?.let { GeoPoint(it.lat, it.lng) }
                    if (target != null) {
                        view.controller.animateTo(target)
                    }
                }

                MapCameraMode.FIT_PACK -> {
                    if (allBoundingPoints.size >= 2) {
                        runCatching {
                            val box = BoundingBox.fromGeoPoints(allBoundingPoints)
                            view.zoomToBoundingBox(box.increaseByScale(1.35f), true, 120)
                        }
                    } else if (allBoundingPoints.size == 1) {
                        view.controller.animateTo(allBoundingPoints.first())
                    }
                }

                MapCameraMode.FREE -> {
                    // Preserve manual user pan/zoom
                }
            }

            // Touch cameraTrigger so recomposition applies explicit recenter clicks
            if (cameraTrigger < 0) Unit
            view.invalidate()
        }
    )
}

private fun configureOsmdroid(context: Context) {
    val cfg = Configuration.getInstance()
    cfg.userAgentValue = context.packageName
    val cacheRoot = File(context.cacheDir, "osmdroid")
    cfg.osmdroidBasePath = cacheRoot
    cfg.osmdroidTileCache = File(cacheRoot, "tiles")
}

private fun createRiderMarkerDrawable(
    context: Context,
    name: String,
    speedKmh: Int,
    accentColor: Int,
    speaking: Boolean,
    muted: Boolean,
    isSelf: Boolean
): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val width = (150 * density).roundToInt()
    val height = (72 * density).roundToInt()
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = width / 2f
    val dotY = height * 0.68f

    // Speaking outer glow ring
    if (speaking) {
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 184, 255, 44)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, dotY, 21f * density, glowPaint)
    }

    // Outer contrast ring
    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0A0C0F")
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, dotY, 13f * density, ringPaint)

    // Core rider puck
    val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, dotY, 9.5f * density, corePaint)

    // Center dot or mute indicator
    val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (muted) Color.parseColor("#FF3B30") else Color.parseColor("#0A0C0F")
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, dotY, (if (isSelf) 3.5f else 3f) * density, innerPaint)

    // Top callsign + speed pill
    val labelText = "${name.take(10).uppercase()} • ${speedKmh}km/h"
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F4F7FB")
        textSize = 10.5f * density
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    val textW = textPaint.measureText(labelText)
    val pillW = (textW + 18f * density).coerceAtMost(width - 4f)
    val pillH = 22f * density
    val pillRect = RectF(
        cx - pillW / 2f,
        4f * density,
        cx + pillW / 2f,
        4f * density + pillH
    )
    val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 16, 20, 26)
        style = Paint.Style.FILL
    }
    val pillStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (speaking) Color.parseColor("#B8FF2C") else accentColor
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
    }
    canvas.drawRoundRect(pillRect, 8f * density, 8f * density, pillBg)
    canvas.drawRoundRect(pillRect, 8f * density, 8f * density, pillStroke)
    canvas.drawText(labelText, cx, pillRect.centerY() + 3.8f * density, textPaint)

    return BitmapDrawable(context.resources, bmp)
}

private fun createPinDrawable(
    context: Context,
    badgeColor: Int,
    symbol: String,
    label: String
): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val width = (140 * density).roundToInt()
    val height = (52 * density).roundToInt()
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = width / 2f

    val text = "$symbol • ${label.take(12)}"
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#080A0D")
        textSize = 10f * density
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    val pillW = (textPaint.measureText(text) + 18f * density).coerceAtMost(width - 4f)
    val pillH = 24f * density
    val rect = RectF(cx - pillW / 2f, 4f * density, cx + pillW / 2f, 4f * density + pillH)

    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = badgeColor
        style = Paint.Style.FILL
    }
    canvas.drawRoundRect(rect, 9f * density, 9f * density, fill)

    // Pointer triangle
    val triangle = Path().apply {
        moveTo(cx - 6f * density, rect.bottom - 1f)
        lineTo(cx + 6f * density, rect.bottom - 1f)
        lineTo(cx, rect.bottom + 10f * density)
        close()
    }
    canvas.drawPath(triangle, fill)
    canvas.drawText(text, cx, rect.centerY() + 3.5f * density, textPaint)

    return BitmapDrawable(context.resources, bmp)
}
