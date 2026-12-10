package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.LatLngPoint
import com.example.data.model.PinType
import com.example.data.model.RiderPresence
import com.example.data.model.RouteSearchResult
import com.example.data.model.haversineKm
import com.example.ride.audio.PeerAudioState
import com.example.ui.theme.BrakeCrimson
import com.example.ui.theme.CarbonSlate
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GunmetalSurface
import com.example.ui.theme.JetInk
import com.example.ui.theme.RimBorder
import com.example.ui.theme.SafetyLime
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.TelemetryGray
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteSearchSheet(
    searchResults: List<RouteSearchResult>,
    searchingPlaces: Boolean,
    calculatingRoute: Boolean,
    onSearchQueryChanged: (String) -> Unit,
    onSelectDestination: (RouteSearchResult) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CarbonSlate
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "SHARED PACK ROUTE",
                style = MaterialTheme.typography.headlineMedium,
                color = SignalAmber
            )
            Text(
                text = "Search a destination or long-press anywhere on the map to sync a road route to all riders.",
                style = MaterialTheme.typography.bodyMedium,
                color = TelemetryGray
            )

            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    onSearchQueryChanged(it)
                },
                label = { Text("Search destination") },
                placeholder = { Text("Pass, fuel town, lookout, restaurant…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchingPlaces || calculatingRoute) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = SignalAmber
                        )
                    } else if (query.isNotEmpty()) {
                        IconButton(onClick = {
                            query = ""
                            onSearchQueryChanged("")
                        }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                colors = cockpitFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("active_route_search_input")
            )

            if (searchResults.isNotEmpty()) {
                Surface(
                    color = GunmetalSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, RimBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                ) {
                    LazyColumn {
                        items(searchResults) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSelectDestination(item)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Rounded.Place, contentDescription = null, tint = SignalAmber)
                                Column {
                                    Text(
                                        text = item.shortName,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TelemetryGray,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            HorizontalDivider(color = RimBorder)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DropRoadPinSheet(
    onDropPin: (PinType, String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var note by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CarbonSlate
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "DROP PACK ROAD PIN",
                style = MaterialTheme.typography.headlineMedium,
                color = SafetyLime
            )
            OutlinedTextField(
                value = note,
                onValueChange = { if (it.length <= 40) note = it },
                label = { Text("Short note (Optional)") },
                placeholder = { Text("Gravel on apex, Shell station, Coffee…") },
                singleLine = true,
                colors = cockpitFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PinQuickButton(
                    icon = Icons.Rounded.Warning,
                    label = "HAZARD",
                    accent = BrakeCrimson,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onDropPin(PinType.HAZARD, note)
                        onDismiss()
                    }
                )
                PinQuickButton(
                    icon = Icons.Rounded.LocalGasStation,
                    label = "FUEL STOP",
                    accent = ElectricCyan,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onDropPin(PinType.FUEL, note)
                        onDismiss()
                    }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PinQuickButton(
                    icon = Icons.Rounded.Flag,
                    label = "REGROUP",
                    accent = SafetyLime,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onDropPin(PinType.REGROUP, note)
                        onDismiss()
                    }
                )
                PinQuickButton(
                    icon = Icons.Rounded.PhotoCamera,
                    label = "BREAK",
                    accent = SignalAmber,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onDropPin(PinType.SCENIC, note)
                        onDismiss()
                    }
                )
            }
        }
    }
}

@Composable
private fun PinQuickButton(
    icon: ImageVector,
    label: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = GunmetalSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.5.dp, accent),
        modifier = modifier
            .height(72.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(24.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = label, style = MaterialTheme.typography.labelLarge, color = accent)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PackRidersSheet(
    myUid: String,
    myPoint: LatLngPoint?,
    riders: List<RiderPresence>,
    peerAudioStates: Map<String, PeerAudioState>,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CarbonSlate
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Groups, contentDescription = null, tint = ElectricCyan)
                Text(
                    text = "PACK TELEMETRY & AUDIO (${riders.size})",
                    style = MaterialTheme.typography.headlineMedium,
                    color = ElectricCyan
                )
            }

            LazyColumn(
                modifier = Modifier.heightIn(max = 340.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(riders, key = { it.uid }) { rider ->
                    val isMe = rider.uid == myUid
                    val audioState = peerAudioStates[rider.uid]
                    val distanceText = if (!isMe && myPoint != null && rider.hasValidFix()) {
                        val km = haversineKm(myPoint, LatLngPoint(rider.lat, rider.lng))
                        if (km < 1.0) "${(km * 1000).roundToInt()} m away"
                        else String.format(Locale.US, "%.1f km away", km)
                    } else if (isMe) {
                        "Your bike"
                    } else {
                        "Acquiring GPS…"
                    }

                    val audioBadge = when {
                        isMe -> if (rider.muted) "MUTED" else "LIVE MIC"
                        audioState == PeerAudioState.CONNECTED -> "VOICE CONNECTED"
                        audioState == PeerAudioState.RECONNECTING -> "RECONNECTING"
                        else -> "LINKING AUDIO…"
                    }

                    Surface(
                        color = GunmetalSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            1.dp,
                            if (rider.speaking) SafetyLime else RimBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (rider.speaking) SafetyLime
                                        else if (rider.muted) BrakeCrimson.copy(alpha = 0.2f)
                                        else ElectricCyan.copy(alpha = 0.2f)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (rider.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                    contentDescription = null,
                                    tint = if (rider.speaking) JetInk
                                    else if (rider.muted) BrakeCrimson
                                    else ElectricCyan
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = if (isMe) "${rider.displayName} (You)" else rider.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (rider.headsetConnected) {
                                        Icon(
                                            Icons.Rounded.Headphones,
                                            contentDescription = "Headset connected",
                                            tint = SafetyLime,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "$distanceText • $audioBadge",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (audioState == PeerAudioState.CONNECTED || isMe) SafetyLime else TelemetryGray
                                )
                            }
                            Text(
                                text = "${rider.speedKmh.roundToInt()} km/h",
                                style = MaterialTheme.typography.headlineMedium,
                                color = ElectricCyan
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EndTripConfirmationSheet(
    isHost: Boolean,
    tripTitle: String,
    onEndForAll: () -> Unit,
    onLeaveOnly: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CarbonSlate
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "END RIDE & VOICE CALL?",
                style = MaterialTheme.typography.headlineMedium,
                color = BrakeCrimson
            )
            Text(
                text = "Closing \"$tripTitle\" will disconnect the ongoing internet intercom, stop live GPS sharing, and save your ride summary.",
                style = MaterialTheme.typography.bodyMedium,
                color = TelemetryGray
            )

            if (isHost) {
                Button(
                    onClick = {
                        onDismiss()
                        onEndForAll()
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BrakeCrimson,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .testTag("confirm_end_trip_all_button")
                ) {
                    Icon(Icons.Rounded.CallEnd, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("END TRIP FOR ENTIRE PACK", style = MaterialTheme.typography.labelLarge)
                }
            }

            OutlinedButton(
                onClick = {
                    onDismiss()
                    onLeaveOnly()
                },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.5.dp, if (isHost) SignalAmber else BrakeCrimson),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = if (isHost) SignalAmber else BrakeCrimson
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .testTag("confirm_leave_trip_button")
            ) {
                Text(
                    text = if (isHost) "LEAVE ONLY (KEEP PACK ON CALL)" else "LEAVE RIDE & DISCONNECT CALL",
                    style = MaterialTheme.typography.labelLarge
                )
            }

            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, RimBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text("KEEP RIDING", color = TelemetryGray, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
