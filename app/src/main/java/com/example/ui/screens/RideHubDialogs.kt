package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.RouteSearchResult
import com.example.data.model.UserProfile
import com.example.ui.theme.BrakeCrimson
import com.example.ui.theme.CarbonSlate
import com.example.ui.theme.GunmetalSurface
import com.example.ui.theme.JetInk
import com.example.ui.theme.RimBorder
import com.example.ui.theme.SafetyLime
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.TelemetryGray

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StartRideSheet(
    searchResults: List<RouteSearchResult>,
    searchingPlaces: Boolean,
    busy: Boolean,
    onSearchQueryChanged: (String) -> Unit,
    onStartRide: (title: String, destination: RouteSearchResult?) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tripTitle by remember { mutableStateOf("Weekend Pack Ride") }
    var destinationQuery by remember { mutableStateOf("") }
    var selectedDest by remember { mutableStateOf<RouteSearchResult?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CarbonSlate,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "START GROUP RIDE",
                style = MaterialTheme.typography.headlineMedium,
                color = SafetyLime
            )

            OutlinedTextField(
                value = tripTitle,
                onValueChange = { if (it.length <= 60) tripTitle = it },
                label = { Text("Ride Title") },
                singleLine = true,
                colors = cockpitFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("start_ride_title_input")
            )

            OutlinedTextField(
                value = destinationQuery,
                onValueChange = {
                    destinationQuery = it
                    selectedDest = null
                    onSearchQueryChanged(it)
                },
                label = { Text("Shared Destination (Optional)") },
                placeholder = { Text("Search mountain pass, cafe, town…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchingPlaces) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = SignalAmber
                        )
                    } else if (destinationQuery.isNotEmpty()) {
                        IconButton(onClick = {
                            destinationQuery = ""
                            selectedDest = null
                            onSearchQueryChanged("")
                        }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear destination")
                        }
                    }
                },
                singleLine = true,
                colors = cockpitFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("start_ride_destination_input")
            )

            if (selectedDest != null) {
                Surface(
                    color = GunmetalSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SignalAmber),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.Place, contentDescription = null, tint = SignalAmber)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selectedDest!!.shortName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Road route will sync live to all riders",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TelemetryGray
                            )
                        }
                    }
                }
            } else if (searchResults.isNotEmpty()) {
                Surface(
                    color = GunmetalSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, RimBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 190.dp)
                ) {
                    LazyColumn {
                        items(searchResults) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedDest = item
                                        destinationQuery = item.shortName
                                        onSearchQueryChanged("")
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Place,
                                    contentDescription = null,
                                    tint = SignalAmber,
                                    modifier = Modifier.size(20.dp)
                                )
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

            Button(
                onClick = { onStartRide(tripTitle.ifBlank { "Group Ride" }, selectedDest) },
                enabled = !busy,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SafetyLime,
                    contentColor = JetInk
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .testTag("confirm_start_ride_button")
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = JetInk,
                        strokeWidth = 2.5.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Launching Cockpit…", fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Rounded.TwoWheeler, contentDescription = null)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "LAUNCH RIDE & INTERCOM",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
fun JoinRideDialog(
    busy: Boolean,
    onJoin: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var code by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CarbonSlate,
        title = {
            Text(
                text = "JOIN PACK BY CODE",
                style = MaterialTheme.typography.headlineMedium,
                color = SignalAmber
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Enter the 6-character code shared by your lead rider to connect to their live voice call and map route.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TelemetryGray
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { raw ->
                        code = raw.uppercase().filter { it.isLetterOrDigit() }.take(6)
                    },
                    label = { Text("6-Char Ride Code") },
                    placeholder = { Text("e.g. M7K4XP") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineMedium,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    colors = cockpitFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("join_code_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onJoin(code) },
                enabled = code.length == 6 && !busy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = SignalAmber,
                    contentColor = JetInk
                ),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("confirm_join_ride_button")
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = JetInk,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("JOIN CALL", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TelemetryGray)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSettingsSheet(
    profile: UserProfile?,
    onSave: (displayName: String, bikeModel: String, voiceCommandsEnabled: Boolean) -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember(profile) { mutableStateOf(profile?.displayName ?: "Rider") }
    var bike by remember(profile) { mutableStateOf(profile?.bikeModel ?: "") }
    var voiceDefault by remember(profile) { mutableStateOf(profile?.voiceCommandsEnabled ?: true) }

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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "RIDER CALLSIGN & GEAR",
                style = MaterialTheme.typography.headlineMedium,
                color = SafetyLime
            )

            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 40) name = it },
                label = { Text("Rider Callsign") },
                singleLine = true,
                colors = cockpitFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_name_input")
            )

            OutlinedTextField(
                value = bike,
                onValueChange = { if (it.length <= 50) bike = it },
                label = { Text("Motorcycle (Optional)") },
                placeholder = { Text("e.g. Yamaha MT-09, KTM Duke 390") },
                singleLine = true,
                colors = cockpitFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_bike_input")
            )

            Surface(
                color = GunmetalSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, RimBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Voice Mute / Unmute by Default",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Say \"Mute\" or \"Unmute\" through helmet headphones.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TelemetryGray
                        )
                    }
                    Switch(
                        checked = voiceDefault,
                        onCheckedChange = { voiceDefault = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = JetInk,
                            checkedTrackColor = SafetyLime
                        ),
                        modifier = Modifier.testTag("voice_default_switch")
                    )
                }
            }

            Button(
                onClick = {
                    onSave(name.ifBlank { "Rider" }, bike, voiceDefault)
                    onDismiss()
                },
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SafetyLime,
                    contentColor = JetInk
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("save_profile_button")
            ) {
                Text("SAVE RIDER PROFILE", style = MaterialTheme.typography.labelLarge)
            }

            OutlinedButton(
                onClick = {
                    onDismiss()
                    onSignOut()
                },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, BrakeCrimson),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = BrakeCrimson),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("sign_out_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("SIGN OUT", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
fun cockpitFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = SafetyLime,
    unfocusedBorderColor = RimBorder,
    focusedLabelColor = SafetyLime,
    unfocusedLabelColor = TelemetryGray,
    cursorColor = SafetyLime,
    focusedContainerColor = GunmetalSurface,
    unfocusedContainerColor = GunmetalSurface
)
