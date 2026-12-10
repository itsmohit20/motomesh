package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HeadsetOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.RiderFriend
import com.example.data.model.RouteSearchResult
import com.example.data.model.TripHistoryRecord
import com.example.data.model.TripRoom
import com.example.data.model.UserProfile
import com.example.ride.audio.HeadsetAudioRouter
import com.example.ride.audio.HeadsetStatus
import com.example.ride.service.ActiveRideSessionState
import com.example.ui.DataState
import com.example.ui.RideUiFeedback
import com.example.ui.theme.AsphaltObsidian
import com.example.ui.theme.BrakeCrimson
import com.example.ui.theme.BrakeCrimsonDim
import com.example.ui.theme.CarbonSlate
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GunmetalSurface
import com.example.ui.theme.JetInk
import com.example.ui.theme.RimBorder
import com.example.ui.theme.SafetyLime
import com.example.ui.theme.SafetyLimeDim
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberDim
import com.example.ui.theme.TelemetryGray
import java.util.Locale

private enum class PendingRideAction {
    START_RIDE,
    JOIN_RIDE
}

@Composable
fun RideHubScreen(
    profileState: DataState<UserProfile?>,
    historyState: DataState<List<TripHistoryRecord>>,
    friendsState: DataState<List<RiderFriend>>,
    resumableTrip: TripRoom?,
    sessionState: ActiveRideSessionState,
    feedback: RideUiFeedback,
    searchResults: List<RouteSearchResult>,
    searchingPlaces: Boolean,
    onSearchQueryChanged: (String) -> Unit,
    onClearSearch: () -> Unit,
    onStartRide: (title: String, destination: RouteSearchResult?) -> Unit,
    onJoinRide: (code: String) -> Unit,
    onResumeTrip: (TripRoom) -> Unit,
    onSaveProfile: (name: String, bike: String, voiceDefault: Boolean) -> Unit,
    onSignOut: () -> Unit,
    onDismissFeedback: () -> Unit
) {
    val context = LocalContext.current

    // Monitor helmet Bluetooth / wired headset status live on Hub
    val headsetMonitor = remember(context) { HeadsetAudioRouter(context) }
    val hubHeadset by headsetMonitor.status.collectAsStateWithLifecycle()
    DisposableEffect(headsetMonitor) {
        headsetMonitor.startMonitoring()
        onDispose { headsetMonitor.stopMonitoring() }
    }
    val effectiveHeadset: HeadsetStatus =
        if (sessionState.running) sessionState.headset else hubHeadset

    var showStartSheet by remember { mutableStateOf(false) }
    var showJoinDialog by remember { mutableStateOf(false) }
    var showProfileSheet by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<PendingRideAction?>(null) }
    var showPermissionDialog by remember { mutableStateOf(false) }

    val requiredPermissions = remember {
        buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
    }

    fun hasCoreRidePermissions(): Boolean {
        val loc = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val mic = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        return loc && mic
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val action = pendingAction
        pendingAction = null
        when (action) {
            PendingRideAction.START_RIDE -> showStartSheet = true
            PendingRideAction.JOIN_RIDE -> showJoinDialog = true
            null -> Unit
        }
    }

    fun triggerActionWithPermissions(action: PendingRideAction) {
        if (hasCoreRidePermissions()) {
            when (action) {
                PendingRideAction.START_RIDE -> showStartSheet = true
                PendingRideAction.JOIN_RIDE -> showJoinDialog = true
            }
        } else {
            pendingAction = action
            showPermissionDialog = true
        }
    }

    val profile = (profileState as? DataState.Success)?.data
    val callsign = profile?.displayName?.ifBlank { "Rider" } ?: "Rider"
    val bikeModel = profile?.bikeModel.orEmpty()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AsphaltObsidian)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .widthIn(max = 640.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // 1. Cockpit Top Bar
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_motomesh_logo_1796907563649),
                            contentDescription = "MotoMesh emblem",
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Column {
                            Text(
                                text = callsign.uppercase(),
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = bikeModel.ifBlank { "Tap gear icon to set bike" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = TelemetryGray,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(
                        onClick = { showProfileSheet = true },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(CarbonSlate)
                            .testTag("profile_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Rider profile and settings",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // 2. Feedback Error / Banner
            item {
                AnimatedVisibility(visible = feedback.errorMessage != null || feedback.bannerMessage != null) {
                    val isErr = feedback.errorMessage != null
                    Surface(
                        color = if (isErr) BrakeCrimsonDim else SafetyLimeDim,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, if (isErr) BrakeCrimson else SafetyLime),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onDismissFeedback() }
                    ) {
                        Text(
                            text = feedback.errorMessage ?: feedback.bannerMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                        )
                    }
                }
            }

            // 3. Resume Active Ride Banner (if active ride is running or live in Firestore)
            if (resumableTrip != null) {
                item {
                    Surface(
                        color = SafetyLimeDim,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.5.dp, SafetyLime),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onResumeTrip(resumableTrip) }
                            .testTag("resume_active_ride_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(SafetyLime),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.RadioButtonChecked,
                                    contentDescription = null,
                                    tint = JetInk
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "LIVE RIDE • ${resumableTrip.code}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SafetyLime
                                )
                                Text(
                                    text = resumableTrip.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (sessionState.running) {
                                        "Intercom active • Tap to return to cockpit"
                                    } else {
                                        "${resumableTrip.memberUids.size} rider(s) • Tap to rejoin call"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TelemetryGray
                                )
                            }
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = "Resume ride",
                                tint = SafetyLime,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                }
            }

            // 4. Hero Headset & Voice Intercom Readiness Card
            item {
                HeadsetStatusHeroCard(headset = effectiveHeadset)
            }

            // 5. Glove-Friendly Primary Action Tiles (Start Ride & Join with Code)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        color = SafetyLime,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(128.dp)
                            .clickable(enabled = !feedback.busy) {
                                triggerActionWithPermissions(PendingRideAction.START_RIDE)
                            }
                            .testTag("start_ride_tile")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.TwoWheeler,
                                contentDescription = null,
                                tint = JetInk,
                                modifier = Modifier.size(34.dp)
                            )
                            Column {
                                Text(
                                    text = "START RIDE",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = JetInk
                                )
                                Text(
                                    text = "Host call & route",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = JetInk.copy(alpha = 0.78f)
                                )
                            }
                        }
                    }

                    Surface(
                        color = CarbonSlate,
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(1.5.dp, SignalAmber),
                        modifier = Modifier
                            .weight(1f)
                            .height(128.dp)
                            .clickable(enabled = !feedback.busy) {
                                triggerActionWithPermissions(PendingRideAction.JOIN_RIDE)
                            }
                            .testTag("join_ride_tile")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = SignalAmber,
                                modifier = Modifier.size(32.dp)
                            )
                            Column {
                                Text(
                                    text = "JOIN PACK",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = SignalAmber
                                )
                                Text(
                                    text = "Enter 6-char code",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TelemetryGray
                                )
                            }
                        }
                    }
                }
            }

            // 6. Riding Pack (Friends Roster)
            item {
                SectionHeader(
                    icon = Icons.Rounded.Group,
                    title = "YOUR RIDING PACK",
                    accent = ElectricCyan
                )
            }

            item {
                when (friendsState) {
                    DataState.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = ElectricCyan,
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp
                            )
                        }
                    }

                    is DataState.Error -> {
                        Text(
                            text = friendsState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = BrakeCrimson
                        )
                    }

                    is DataState.Success -> {
                        if (friendsState.data.isEmpty()) {
                            Surface(
                                color = CarbonSlate,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, RimBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Start a ride and share your 6-character code — buddies who ride with you automatically appear here.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TelemetryGray,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(friendsState.data, key = { it.friendUid }) { friend ->
                                    RiderFriendCard(friend = friend)
                                }
                            }
                        }
                    }
                }
            }

            // 7. Recent Trips History
            item {
                SectionHeader(
                    icon = Icons.Rounded.History,
                    title = "RECENT RIDES",
                    accent = SignalAmber
                )
            }

            when (historyState) {
                DataState.Loading -> {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = SignalAmber,
                                modifier = Modifier.size(26.dp),
                                strokeWidth = 2.dp
                            )
                        }
                    }
                }

                is DataState.Error -> {
                    item {
                        Text(
                            text = historyState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = BrakeCrimson
                        )
                    }
                }

                is DataState.Success -> {
                    if (historyState.data.isEmpty()) {
                        item {
                            Surface(
                                color = CarbonSlate,
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(1.dp, RimBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "No completed trips yet",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = "Your distance, peak speed, call duration, and pack stats will log here after every ride.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TelemetryGray
                                    )
                                }
                            }
                        }
                    } else {
                        items(historyState.data, key = { it.id }) { record ->
                            TripHistoryCard(record = record)
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showPermissionDialog) {
        AlertDialog(
            onDismissRequest = {
                showPermissionDialog = false
                pendingAction = null
            },
            containerColor = CarbonSlate,
            title = {
                Text(
                    text = stringResource(R.string.permission_rationale_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = SafetyLime
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.permission_rationale_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TelemetryGray
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPermissionDialog = false
                        permissionLauncher.launch(requiredPermissions)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SafetyLime,
                        contentColor = JetInk
                    )
                ) {
                    Text("ALLOW & CONTINUE", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showPermissionDialog = false
                    pendingAction = null
                }) {
                    Text("Not Now", color = TelemetryGray)
                }
            }
        )
    }

    if (showStartSheet) {
        StartRideSheet(
            searchResults = searchResults,
            searchingPlaces = searchingPlaces,
            busy = feedback.busy,
            onSearchQueryChanged = onSearchQueryChanged,
            onStartRide = { title, dest ->
                showStartSheet = false
                onClearSearch()
                onStartRide(title, dest)
            },
            onDismiss = {
                showStartSheet = false
                onClearSearch()
            }
        )
    }

    if (showJoinDialog) {
        JoinRideDialog(
            busy = feedback.busy,
            onJoin = { code ->
                showJoinDialog = false
                onJoinRide(code)
            },
            onDismiss = { showJoinDialog = false }
        )
    }

    if (showProfileSheet) {
        ProfileSettingsSheet(
            profile = profile,
            onSave = onSaveProfile,
            onSignOut = onSignOut,
            onDismiss = { showProfileSheet = false }
        )
    }
}

@Composable
private fun HeadsetStatusHeroCard(headset: HeadsetStatus) {
    val accent = if (headset.connected) SafetyLime else SignalAmber
    val icon = when {
        headset.bluetoothConnected -> Icons.Rounded.BluetoothAudio
        headset.wiredConnected -> Icons.Rounded.Headphones
        else -> Icons.Rounded.HeadsetOff
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, RimBorder),
        color = CarbonSlate,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(142.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_hero_cockpit_1796907566074),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                AsphaltObsidian.copy(alpha = 0.94f),
                                AsphaltObsidian.copy(alpha = 0.72f),
                                AsphaltObsidian.copy(alpha = 0.45f)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    color = if (headset.connected) SafetyLimeDim else SignalAmberDim,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, accent)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (headset.connected) headset.deviceName else "Connect Helmet Headphones",
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Column {
                    Text(
                        text = "HANDS-FREE VOICE INTERCOM",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Say \"Mute\" or \"Unmute\" in your headphones — calls run nonstop until trip ends.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TelemetryGray
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    accent: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = accent
        )
    }
}

@Composable
private fun RiderFriendCard(friend: RiderFriend) {
    Surface(
        color = CarbonSlate,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, RimBorder),
        modifier = Modifier.width(154.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(ElectricCyan.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = friend.displayName.take(2).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan
                )
            }
            Text(
                text = friend.displayName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = friend.bikeModel.ifBlank { "${friend.ridesTogether} ride(s) together" },
                style = MaterialTheme.typography.bodyMedium,
                color = TelemetryGray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TripHistoryCard(record: TripHistoryRecord) {
    Surface(
        color = CarbonSlate,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, RimBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (record.destinationName.isNotBlank()) {
                        Text(
                            text = "To ${record.destinationName}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SignalAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    color = GunmetalSurface,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = record.tripCode,
                        style = MaterialTheme.typography.labelSmall,
                        color = TelemetryGray,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                HistoryMetric(
                    icon = Icons.Rounded.Timer,
                    value = formatDuration(record.durationSec),
                    color = SafetyLime
                )
                HistoryMetric(
                    icon = Icons.Rounded.TwoWheeler,
                    value = String.format(Locale.US, "%.1f km", record.distanceKm),
                    color = ElectricCyan
                )
                HistoryMetric(
                    icon = Icons.Rounded.Speed,
                    value = "${record.maxSpeedKmh.toInt()} km/h",
                    color = SignalAmber
                )
                HistoryMetric(
                    icon = Icons.Rounded.Group,
                    value = "${record.riderCount}",
                    color = TelemetryGray
                )
            }
        }
    }
}

@Composable
private fun HistoryMetric(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    value: String,
    color: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(15.dp))
        Text(text = value, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

fun formatDuration(totalSec: Long): String {
    val hrs = totalSec / 3600
    val mins = (totalSec % 3600) / 60
    val secs = totalSec % 60
    return if (hrs > 0) {
        String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}
