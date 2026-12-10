package com.example.ride.service

import com.example.ride.audio.HeadsetStatus
import com.example.ride.audio.IntercomSnapshot
import com.example.ride.audio.VoiceCommandState
import com.example.ride.location.RideTelemetry
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class ActiveRideSessionState(
    val running: Boolean = false,
    val tripCode: String = "",
    val tripTitle: String = "",
    val elapsedSec: Long = 0L,
    val telemetry: RideTelemetry = RideTelemetry(),
    val intercom: IntercomSnapshot = IntercomSnapshot(),
    val headset: HeadsetStatus = HeadsetStatus(),
    val voiceCommand: VoiceCommandState = VoiceCommandState()
)

sealed interface RideServiceCommand {
    data class SetMuted(val muted: Boolean, val fromVoice: Boolean = false) : RideServiceCommand
    data object ToggleMute : RideServiceCommand
    data class SetVoiceControlEnabled(val enabled: Boolean) : RideServiceCommand
    data object ToggleAudioRoute : RideServiceCommand
    data class UpdateMembers(val memberUids: List<String>) : RideServiceCommand
    data object StopSession : RideServiceCommand
}

/**
 * Process-wide reactive bridge synchronizing RideSessionService (foreground service)
 * with Jetpack Compose screens and notification actions.
 */
object RideSessionController {
    private val _state = MutableStateFlow(ActiveRideSessionState())
    val state: StateFlow<ActiveRideSessionState> = _state.asStateFlow()

    private val _commands = MutableSharedFlow<RideServiceCommand>(extraBufferCapacity = 32)
    val commands: SharedFlow<RideServiceCommand> = _commands.asSharedFlow()

    private val _endTripRequested = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val endTripRequested: SharedFlow<String> = _endTripRequested.asSharedFlow()

    fun updateState(transform: (ActiveRideSessionState) -> ActiveRideSessionState) {
        _state.value = transform(_state.value)
    }

    fun sendCommand(command: RideServiceCommand) {
        _commands.tryEmit(command)
    }

    fun notifyNotificationEndTrip(tripCode: String) {
        _endTripRequested.tryEmit(tripCode)
    }

    fun reset() {
        _state.value = ActiveRideSessionState()
    }
}
