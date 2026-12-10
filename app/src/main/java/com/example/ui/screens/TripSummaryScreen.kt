package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.TripSummaryData
import com.example.ui.theme.AsphaltObsidian
import com.example.ui.theme.CarbonSlate
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GunmetalSurface
import com.example.ui.theme.JetInk
import com.example.ui.theme.RimBorder
import com.example.ui.theme.SafetyLime
import com.example.ui.theme.SafetyLimeDim
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.TelemetryGray
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TripSummaryScreen(
    summary: TripSummaryData,
    onDone: () -> Unit
) {
    BackHandler { onDone() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AsphaltObsidian)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp)
                .widthIn(max = 560.dp)
                .align(Alignment.TopCenter),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(SafetyLimeDim),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = SafetyLime,
                        modifier = Modifier.size(32.dp)
                    )
                }
                Column {
                    Text(
                        text = "RIDE COMPLETE • ${summary.tripCode}",
                        style = MaterialTheme.typography.labelMedium,
                        color = SafetyLime
                    )
                    Text(
                        text = summary.title,
                        style = MaterialTheme.typography.headlineLarge
                    )
                }
            }

            if (summary.destinationName.isNotBlank()) {
                Surface(
                    color = CarbonSlate,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.Place, contentDescription = null, tint = SignalAmber)
                        Column {
                            Text(
                                text = "SHARED DESTINATION",
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalAmber
                            )
                            Text(
                                text = summary.destinationName,
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }
            }

            // Telemetry Grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SummaryStatCard(
                    icon = Icons.Rounded.Timer,
                    label = "CALL & RIDE TIME",
                    value = formatDuration(summary.durationSec),
                    accent = SafetyLime,
                    modifier = Modifier.weight(1f)
                )
                SummaryStatCard(
                    icon = Icons.Rounded.TwoWheeler,
                    label = "DISTANCE",
                    value = String.format(Locale.US, "%.1f km", summary.distanceKm),
                    accent = ElectricCyan,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SummaryStatCard(
                    icon = Icons.Rounded.Speed,
                    label = "PEAK SPEED",
                    value = "${summary.maxSpeedKmh.roundToInt()} km/h",
                    accent = SignalAmber,
                    modifier = Modifier.weight(1f)
                )
                SummaryStatCard(
                    icon = Icons.Rounded.Group,
                    label = "PACK SIZE",
                    value = "${summary.riderNames.size.coerceAtLeast(1)} riders",
                    accent = ElectricCyan,
                    modifier = Modifier.weight(1f)
                )
            }

            Surface(
                color = CarbonSlate,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, RimBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "RIDERS ON THIS TRIP",
                        style = MaterialTheme.typography.labelMedium,
                        color = TelemetryGray
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        summary.riderNames.ifEmpty { listOf("You") }.forEach { name ->
                            Surface(
                                color = GunmetalSurface,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, RimBorder)
                            ) {
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = onDone,
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SafetyLime,
                    contentColor = JetInk
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .testTag("summary_done_button")
            ) {
                Text("RETURN TO RIDE HUB", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun SummaryStatCard(
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = CarbonSlate,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, RimBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TelemetryGray
            )
        }
    }
}
