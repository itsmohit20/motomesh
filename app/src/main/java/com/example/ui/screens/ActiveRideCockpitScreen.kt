package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.LatLngPoint
import com.example.data.model.PinType
import com.example.data.model.RiderPresence
import com.example.data.model.RoadPin
import com.example.data.model.RouteSearchResult
import com.example.data.model.TripRoom
import com.example.ride.audio.AudioRouteMode
import com.example.ride.audio.PeerAudioState
import com.example.ride.service.ActiveRideSessionState
import com.example.ui.RideUiFeedback
import com.example.ui.components.MapCameraMode
import com.example.ui.components.OsmLiveMap
import com.example.ui.theme.AsphaltObsidian
import com.example.ui.theme.BrakeCrimson
import com.example.ui.theme.BrakeCrimsonDim
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GunmetalGlass
import com.example.ui.theme.GunmetalSurface
import com.example.ui.theme.JetInk
import com.example.ui.theme.RimBorder
import com.example.ui.theme.SafetyLime
import com.example.ui.theme.SafetyLimeDim
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberDim
import com.example.ui.theme.TelemetryGray
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ActiveRideCockpitScreen(
    myUid: String,
    tripRoom: TripRoom?,
    riders: List<RiderPresence>,
    roadPins: List<RoadPin>,
    sessionState: ActiveRideSessionState,
    feedback: RideUiFeedback,
    searchResults: List<RouteSearchResult>,
    searchingPlaces: Boolean,
    calculatingRoute: Boolean,
    onSearchDestination: (String) -> Unit,
    onClearSearch: () -> Unit,
    onSelectDestination: (RouteSearchResult) -> Unit,
    onLongPressDestination: (Double, Double) -> Unit,
    onDropPin: (PinType, String) -> Unit,
    onToggleMute: () -> Unit,
    onToggleVoiceCommands: () -> Unit,
    onToggleAudioRoute: () -> Unit,
    onEndTrip: (endForEveryone: Boolean) -> Unit,
    onMinimizeToHub: () -> Unit,
    onDismissFeedback: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var cameraMode by remember { mutableStateOf(MapCameraMode.FOLLOW_SELF) }
    var cameraTrigger by remember { mutableIntStateOf(0) }
    var showRouteSheet by remember { mutableStateOf(false) }
    var showPinSheet by remember { mutableStateOf(false) }
    var showPackSheet by remember { mutableStateOf(false) }
    var showEndSheet by remember { mutableStateOf(false) }

    BackHandler {
        onMinimizeToHub()
    }

    val tripCode = tripRoom?.code?.ifBlank { sessionState.tripCode } ?: sessionState.tripCode
    val tripTitle = tripRoom?.title?.ifBlank { sessionState.tripTitle } ?: "Active Ride"
    val isHost = tripRoom?.hostUid == myUid
    val plannedRoute = remember(tripRoom?.routePoints) {
        tripRoom?.decodedRoute().orEmpty()
    }
    val destPoint = remember(tripRoom?.destLat, tripRoom?.destLng) {
        val lat = tripRoom?.destLat
        val lng = tripRoom?.destLng
        if (lat != null && lng != null) LatLngPoint(lat, lng) else null
    }

    val infiniteTransition = rememberInfiniteTransition(label = "mic_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    fun shareInviteCode() {
        val destLine = if (!tripRoom?.destinationName.isNullOrBlank()) {
            "\nDestination: ${tripRoom?.destinationName}"
        } else ""
        val shareText = "Join my live MotoMesh motorcycle intercom & route!\nRide: $tripTitle\nCode: $tripCode$destLine"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Join my MotoMesh ride")
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        context.startActivity(Intent.createChooser(intent, "Invite Rider Friends"))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AsphaltObsidian)
    ) {
        // 1. Full-Bleed Dark OpenStreetMap Live Pack Map
        OsmLiveMap(
            modifier = Modifier.fillMaxSize(),
            myUid = myUid,
            myPoint = sessionState.telemetry.currentPoint,
            myTrail = sessionState.telemetry.trail,
            riders = riders,
            plannedRoute = plannedRoute,
            destinationPoint = destPoint,
            destinationName = tripRoom?.destinationName.orEmpty(),
            roadPins = roadPins,
            cameraMode = cameraMode,
            cameraTrigger = cameraTrigger,
            onMapLongPress = { lat, lng ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onLongPressDestination(lat, lng)
            }
        )

        // 2. Top Telemetry Bar (Speed, Call Timer, Code Share, Destination Ribbon)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .widthIn(max = 680.dp)
                .align(Alignment.TopCenter),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                color = GunmetalGlass,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, RimBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = onMinimizeToHub,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("minimize_ride_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to hub while keeping ride active",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // Speedometer + Distance readout
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${sessionState.telemetry.speedKmh.roundToInt()}",
                            style = MaterialTheme.typography.displayMedium,
                            color = ElectricCyan
                        )
                        Column(modifier = Modifier.padding(bottom = 4.dp)) {
                            Text(
                                text = "KM/H",
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricCyan
                            )
                            Text(
                                text = String.format(Locale.US, "%.1f km", sessionState.telemetry.totalDistanceKm),
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryGray
                            )
                        }
                    }

                    // Call Live Timer
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(SafetyLime)
                            )
                            Text(
                                text = "CALL LIVE",
                                style = MaterialTheme.typography.labelSmall,
                                color = SafetyLime
                            )
                        }
                        Text(
                            text = formatDuration(sessionState.elapsedSec),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // Share Ride Code Chip
                    Surface(
                        color = SignalAmberDim,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SignalAmber),
                        modifier = Modifier
                            .clickable { shareInviteCode() }
                            .testTag("share_ride_code_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = tripCode,
                                style = MaterialTheme.typography.labelMedium,
                                color = SignalAmber,
                                fontWeight = FontWeight.Bold
                            )
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Share ride invite code",
                                tint = SignalAmber,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Shared Route Destination Banner (if active)
            if (!tripRoom?.destinationName.isNullOrBlank()) {
                Surface(
                    color = GunmetalGlass,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showRouteSheet = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Rounded.Route,
                                contentDescription = null,
                                tint = SignalAmber,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = tripRoom?.destinationName.orEmpty(),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val km = tripRoom?.routeDistanceKm
                        val mins = tripRoom?.routeDurationMin
                        if (km != null && km > 0.0) {
                            Text(
                                text = String.format(Locale.US, "%.1f km • %d min", km, mins ?: 0L),
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalAmber
                            )
                        }
                    }
                }
            }

            // Feedback Banner / Error Toast
            AnimatedVisibility(visible = feedback.errorMessage != null || feedback.bannerMessage != null) {
                val isErr = feedback.errorMessage != null
                Surface(
                    color = if (isErr) BrakeCrimsonDim else SafetyLimeDim,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (isErr) BrakeCrimson else SafetyLime),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onDismissFeedback() }
                ) {
                    Text(
                        text = feedback.errorMessage ?: feedback.bannerMessage.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }

        // 3. Floating Right-Side Glove-Friendly Map Controls
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 14.dp, bottom = 72.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CockpitMapActionButton(
                icon = if (cameraMode == MapCameraMode.FIT_PACK) {
                    Icons.Rounded.CenterFocusStrong
                } else {
                    Icons.Rounded.MyLocation
                },
                contentDescription = "Toggle follow self or fit pack on map",
                accent = if (cameraMode == MapCameraMode.FIT_PACK) SafetyLime else ElectricCyan,
                testTag = "map_recenter_button",
                onClick = {
                    cameraMode = if (cameraMode == MapCameraMode.FOLLOW_SELF) {
                        MapCameraMode.FIT_PACK
                    } else {
                        MapCameraMode.FOLLOW_SELF
                    }
                    cameraTrigger += 1
                }
            )
            CockpitMapActionButton(
                icon = Icons.Rounded.Route,
                contentDescription = "Set or update shared route",
                accent = SignalAmber,
                testTag = "map_route_button",
                onClick = { showRouteSheet = true }
            )
            CockpitMapActionButton(
                icon = Icons.Rounded.AddLocationAlt,
                contentDescription = "Drop road alert pin",
                accent = SafetyLime,
                testTag = "map_drop_pin_button",
                onClick = { showPinSheet = true }
            )
            CockpitMapActionButton(
                icon = Icons.Rounded.Groups,
                contentDescription = "View pack riders and audio status",
                accent = ElectricCyan,
                badgeCount = riders.size.coerceAtLeast(1),
                testTag = "map_pack_list_button",
                onClick = { showPackSheet = true }
            )
        }

        // 4. Bottom Glove-Friendly Intercom & Voice Mute/Unmute Dock
        Surface(
            color = GunmetalGlass,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            border = BorderStroke(1.dp, RimBorder),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp)
                .align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Live Pack Speaker Strip
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    items(riders, key = { it.uid }) { rider ->
                        val isMe = rider.uid == myUid
                        val speaking = if (isMe) sessionState.intercom.localSpeaking else rider.speaking
                        val muted = if (isMe) sessionState.intercom.muted else rider.muted
                        val connected = isMe || sessionState.intercom.peerStates[rider.uid] == PeerAudioState.CONNECTED
                        PackSpeakerPill(
                            name = if (isMe) "YOU" else rider.displayName,
                            speaking = speaking,
                            muted = muted,
                            connected = connected
                        )
                    }
                }

                // Voice-Enabled Headphone Mute/Unmute Control Strip
                val vc = sessionState.voiceCommand
                Surface(
                    color = if (vc.enabled) SafetyLimeDim else GunmetalSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, if (vc.enabled) SafetyLime else RimBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggleVoiceCommands()
                        }
                        .testTag("voice_command_toggle_bar")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RecordVoiceOver,
                                contentDescription = null,
                                tint = if (vc.enabled) SafetyLime else TelemetryGray,
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = if (vc.enabled) {
                                        "VOICE MUTE: ON • Say \"Mute\" or \"Unmute\""
                                    } else {
                                        "VOICE MUTE: OFF • Tap to enable hands-free"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (vc.enabled) SafetyLime else TelemetryGray,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (vc.lastHeardPhrase.isNotBlank()) {
                                    Text(
                                        text = "Last command: ${vc.lastHeardPhrase}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ElectricCyan,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        Text(
                            text = if (vc.enabled) "ON" else "OFF",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (vc.enabled) SafetyLime else TelemetryGray,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Primary Glove-Friendly Controls: Audio Route | 80dp MIC | End Trip
                val isMuted = sessionState.intercom.muted
                val isSpeaking = sessionState.intercom.localSpeaking
                val headset = sessionState.headset

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    // Headset / Audio Route Toggle
                    val routeIcon = when {
                        headset.routeMode == AudioRouteMode.SPEAKER -> Icons.Rounded.VolumeUp
                        headset.bluetoothConnected -> Icons.Rounded.BluetoothAudio
                        else -> Icons.Rounded.Headphones
                    }
                    val routeColor = if (headset.connected && headset.routeMode == AudioRouteMode.HEADSET) {
                        ElectricCyan
                    } else {
                        SignalAmber
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            color = GunmetalSurface,
                            shape = CircleShape,
                            border = BorderStroke(1.5.dp, routeColor),
                            modifier = Modifier
                                .size(62.dp)
                                .clickable { onToggleAudioRoute() }
                                .testTag("audio_route_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = routeIcon,
                                    contentDescription = "Switch headphone or speaker audio route",
                                    tint = routeColor,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                        Text(
                            text = if (headset.routeMode == AudioRouteMode.SPEAKER) {
                                "SPEAKER"
                            } else if (headset.bluetoothConnected) {
                                "HELMET BT"
                            } else {
                                "HEADSET"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = routeColor
                        )
                    }

                    // Oversized 82dp Glove-Friendly Mic Button
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (!isMuted) {
                                Box(
                                    modifier = Modifier
                                        .size(86.dp)
                                        .scale(if (isSpeaking) pulseScale else 1.04f)
                                        .clip(CircleShape)
                                        .background(SafetyLime.copy(alpha = if (isSpeaking) 0.28f else 0.14f))
                                )
                            }
                            Surface(
                                color = if (isMuted) BrakeCrimson else SafetyLime,
                                shape = CircleShape,
                                shadowElevation = 8.dp,
                                modifier = Modifier
                                    .size(78.dp)
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onToggleMute()
                                    }
                                    .testTag("intercom_mute_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                        contentDescription = if (isMuted) "Unmute microphone" else "Mute microphone",
                                        tint = if (isMuted) Color.White else JetInk,
                                        modifier = Modifier.size(38.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = if (isMuted) "MUTED" else "MIC LIVE",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isMuted) BrakeCrimson else SafetyLime
                        )
                    }

                    // Glove-Safe End Trip Button
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            color = BrakeCrimsonDim,
                            shape = CircleShape,
                            border = BorderStroke(1.5.dp, BrakeCrimson),
                            modifier = Modifier
                                .size(62.dp)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    showEndSheet = true
                                }
                                .testTag("end_trip_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.CallEnd,
                                    contentDescription = "End trip and voice call",
                                    tint = BrakeCrimson,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                        Text(
                            text = "END TRIP",
                            style = MaterialTheme.typography.labelSmall,
                            color = BrakeCrimson
                        )
                    }
                }
            }
        }
    }

    if (showRouteSheet) {
        RouteSearchSheet(
            searchResults = searchResults,
            searchingPlaces = searchingPlaces,
            calculatingRoute = calculatingRoute,
            onSearchQueryChanged = onSearchDestination,
            onSelectDestination = { dest ->
                onClearSearch()
                onSelectDestination(dest)
            },
            onDismiss = {
                showRouteSheet = false
                onClearSearch()
            }
        )
    }

    if (showPinSheet) {
        DropRoadPinSheet(
            onDropPin = onDropPin,
            onDismiss = { showPinSheet = false }
        )
    }

    if (showPackSheet) {
        PackRidersSheet(
            myUid = myUid,
            myPoint = sessionState.telemetry.currentPoint,
            riders = riders,
            peerAudioStates = sessionState.intercom.peerStates,
            onDismiss = { showPackSheet = false }
        )
    }

    if (showEndSheet) {
        EndTripConfirmationSheet(
            isHost = isHost,
            tripTitle = tripTitle,
            onEndForAll = { onEndTrip(true) },
            onLeaveOnly = { onEndTrip(false) },
            onDismiss = { showEndSheet = false }
        )
    }
}

@Composable
private fun CockpitMapActionButton(
    icon: ImageVector,
    contentDescription: String,
    accent: Color,
    testTag: String,
    badgeCount: Int? = null,
    onClick: () -> Unit
) {
    Box {
        Surface(
            color = GunmetalGlass,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.2.dp, accent.copy(alpha = 0.7f)),
            modifier = Modifier
                .size(54.dp)
                .clickable(onClick = onClick)
                .testTag(testTag)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = accent,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
        if (badgeCount != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(accent),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "$badgeCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = JetInk,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun PackSpeakerPill(
    name: String,
    speaking: Boolean,
    muted: Boolean,
    connected: Boolean
) {
    val borderColor = when {
        speaking -> SafetyLime
        muted -> BrakeCrimson.copy(alpha = 0.7f)
        connected -> ElectricCyan.copy(alpha = 0.6f)
        else -> RimBorder
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (speaking) SafetyLimeDim else GunmetalSurface)
            .border(1.dp, borderColor, RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(
                    when {
                        speaking -> SafetyLime
                        muted -> BrakeCrimson
                        connected -> ElectricCyan
                        else -> SignalAmber
                    }
                )
        )
        Text(
            text = name.take(12),
            style = MaterialTheme.typography.labelSmall,
            color = if (speaking) SafetyLime else MaterialTheme.colorScheme.onSurface
        )
        if (muted) {
            Icon(
                imageVector = Icons.Rounded.MicOff,
                contentDescription = "Muted",
                tint = BrakeCrimson,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}
