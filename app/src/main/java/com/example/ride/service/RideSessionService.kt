package com.example.ride.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.firebase.MotoMeshRepository
import com.example.ride.audio.HeadsetAudioRouter
import com.example.ride.audio.VoiceCommandController
import com.example.ride.audio.WebRtcIntercomManager
import com.example.ride.location.RideLocationTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Persistent foreground service keeping the WebRTC group internet call, hands-free
 * headphone voice mute/unmute, and live GPS route sharing active until the trip ends.
 */
class RideSessionService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var repository: MotoMeshRepository
    private lateinit var headsetRouter: HeadsetAudioRouter
    private lateinit var voiceCommands: VoiceCommandController
    private lateinit var locationTracker: RideLocationTracker
    private lateinit var intercom: WebRtcIntercomManager

    private var wakeLock: PowerManager.WakeLock? = null
    private var timerJob: Job? = null
    private var heartbeatJob: Job? = null
    private var collectorsJob: Job? = null

    private var activeTripCode: String = ""
    private var activeTripTitle: String = "Active Ride"
    private var riderUid: String = ""
    private var riderName: String = "Rider"
    private var riderBike: String = ""
    private var sessionStartMs: Long = 0L
    private var lastPeerCount: Int = 0

    override fun onCreate() {
        super.onCreate()
        repository = MotoMeshRepository(applicationContext)
        headsetRouter = HeadsetAudioRouter(applicationContext)
        locationTracker = RideLocationTracker(applicationContext)
        intercom = WebRtcIntercomManager(applicationContext, repository, serviceScope)
        voiceCommands = VoiceCommandController(applicationContext) { shouldMute ->
            applyMuteState(muted = shouldMute, playCue = true)
        }
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_RIDE -> {
                val tripCode = intent.getStringExtra(EXTRA_TRIP_CODE).orEmpty()
                val title = intent.getStringExtra(EXTRA_TRIP_TITLE).orEmpty().ifBlank { "Group Ride" }
                val uid = intent.getStringExtra(EXTRA_RIDER_UID).orEmpty()
                val name = intent.getStringExtra(EXTRA_RIDER_NAME).orEmpty().ifBlank { "Rider" }
                val bike = intent.getStringExtra(EXTRA_RIDER_BIKE).orEmpty()
                val voiceEnabled = intent.getBooleanExtra(EXTRA_VOICE_ENABLED, true)
                val initialMembers = intent.getStringArrayListExtra(EXTRA_MEMBER_UIDS).orEmpty()

                if (tripCode.isNotBlank() && uid.isNotBlank()) {
                    startRideSession(tripCode, title, uid, name, bike, voiceEnabled, initialMembers)
                }
            }

            ACTION_TOGGLE_MUTE -> {
                val nextMuted = !RideSessionController.state.value.intercom.muted
                applyMuteState(muted = nextMuted, playCue = true)
            }

            ACTION_END_FROM_NOTIFICATION -> {
                val code = activeTripCode
                stopRideSessionAndSelf()
                if (code.isNotBlank()) {
                    RideSessionController.notifyNotificationEndTrip(code)
                }
            }

            ACTION_STOP_RIDE -> {
                stopRideSessionAndSelf()
            }
        }
        return START_STICKY
    }

    private fun startRideSession(
        tripCode: String,
        title: String,
        uid: String,
        name: String,
        bike: String,
        voiceEnabled: Boolean,
        initialMembers: List<String>
    ) {
        activeTripCode = tripCode
        activeTripTitle = title
        riderUid = uid
        riderName = name
        riderBike = bike
        sessionStartMs = System.currentTimeMillis()
        lastPeerCount = initialMembers.count { it != uid }

        enterForegroundSafe()
        acquireWakeLock()

        headsetRouter.startMonitoring()
        headsetRouter.activateIntercomAudio()

        val hasAudioPerm = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasAudioPerm) {
            intercom.start(tripCode = tripCode, myUid = uid, initialMuted = false)
            intercom.syncMembers(initialMembers)
            voiceCommands.setEnabled(voiceEnabled)
        }

        val hasLocationPerm = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (hasLocationPerm) {
            locationTracker.startTracking()
        }

        RideSessionController.updateState {
            it.copy(
                running = true,
                tripCode = tripCode,
                tripTitle = title,
                elapsedSec = 0L
            )
        }

        observeSubsystems()
        startClockAndPresenceSync()
        refreshNotification()
    }

    private fun observeSubsystems() {
        collectorsJob?.cancel()
        collectorsJob = serviceScope.launch {
            launch {
                locationTracker.telemetry.collect { telemetry ->
                    RideSessionController.updateState { it.copy(telemetry = telemetry) }
                }
            }
            launch {
                intercom.snapshot.collect { snap ->
                    RideSessionController.updateState { it.copy(intercom = snap) }
                    refreshNotification()
                }
            }
            launch {
                headsetRouter.status.collect { hs ->
                    RideSessionController.updateState { it.copy(headset = hs) }
                }
            }
            launch {
                voiceCommands.state.collect { vc ->
                    RideSessionController.updateState { it.copy(voiceCommand = vc) }
                }
            }
            launch {
                RideSessionController.commands.collect { cmd ->
                    handleCommand(cmd)
                }
            }
        }
    }

    private fun handleCommand(command: RideServiceCommand) {
        when (command) {
            is RideServiceCommand.SetMuted -> applyMuteState(command.muted, playCue = true)
            RideServiceCommand.ToggleMute -> {
                val next = !RideSessionController.state.value.intercom.muted
                applyMuteState(next, playCue = true)
            }
            is RideServiceCommand.SetVoiceControlEnabled -> {
                voiceCommands.setEnabled(command.enabled)
                pushPresenceSnapshot()
            }
            RideServiceCommand.ToggleAudioRoute -> {
                headsetRouter.toggleRouteMode()
            }
            is RideServiceCommand.UpdateMembers -> {
                val remoteCount = command.memberUids.count { it != riderUid }
                if (remoteCount > lastPeerCount) {
                    headsetRouter.playRiderJoinedCue()
                }
                lastPeerCount = remoteCount
                intercom.syncMembers(command.memberUids)
                refreshNotification()
            }
            RideServiceCommand.StopSession -> stopRideSessionAndSelf()
        }
    }

    private fun applyMuteState(muted: Boolean, playCue: Boolean) {
        val currentMuted = RideSessionController.state.value.intercom.muted
        intercom.setMuted(muted)
        if (playCue && currentMuted != muted) {
            if (muted) headsetRouter.playMicMutedCue() else headsetRouter.playMicLiveCue()
        }
        refreshNotification()
        pushPresenceSnapshot()
    }

    private fun startClockAndPresenceSync() {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            while (isActive) {
                val elapsed = ((System.currentTimeMillis() - sessionStartMs) / 1000L).coerceAtLeast(0L)
                RideSessionController.updateState { it.copy(elapsedSec = elapsed) }
                delay(1000L)
            }
        }

        heartbeatJob?.cancel()
        heartbeatJob = serviceScope.launch(Dispatchers.IO) {
            while (isActive) {
                pushPresenceSnapshot()
                delay(2800L)
            }
        }
    }

    private fun pushPresenceSnapshot() {
        val code = activeTripCode
        if (code.isBlank()) return
        val state = RideSessionController.state.value
        val pt = state.telemetry.currentPoint
        serviceScope.launch(Dispatchers.IO) {
            repository.upsertMyPresence(
                tripCode = code,
                displayName = riderName,
                bikeModel = riderBike,
                lat = pt?.lat ?: 0.0,
                lng = pt?.lng ?: 0.0,
                speedKmh = state.telemetry.speedKmh,
                bearing = state.telemetry.bearing,
                muted = state.intercom.muted,
                speaking = state.intercom.localSpeaking,
                voiceControlActive = state.voiceCommand.enabled,
                headsetConnected = state.headset.connected,
                online = true,
                trail = state.telemetry.trail
            )
        }
    }

    private fun stopRideSessionAndSelf() {
        val code = activeTripCode
        activeTripCode = ""
        timerJob?.cancel()
        heartbeatJob?.cancel()
        collectorsJob?.cancel()
        voiceCommands.release()
        locationTracker.stopTracking()
        intercom.stop()
        headsetRouter.stopMonitoring()
        releaseWakeLock()

        if (code.isNotBlank()) {
            val state = RideSessionController.state.value
            val pt = state.telemetry.currentPoint
            serviceScope.launch(Dispatchers.IO) {
                repository.upsertMyPresence(
                    tripCode = code,
                    displayName = riderName,
                    bikeModel = riderBike,
                    lat = pt?.lat ?: 0.0,
                    lng = pt?.lng ?: 0.0,
                    speedKmh = 0.0,
                    bearing = state.telemetry.bearing,
                    muted = true,
                    speaking = false,
                    voiceControlActive = false,
                    headsetConnected = false,
                    online = false,
                    trail = state.telemetry.trail
                )
            }
        }

        RideSessionController.reset()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun enterForegroundSafe() {
        val notification = buildNotification()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                var types = 0
                val hasLoc = ContextCompat.checkSelfPermission(
                    this, Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
                    this, Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                val hasMic = ContextCompat.checkSelfPermission(
                    this, Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (hasLoc) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                if (hasMic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                if (types != 0) {
                    startForeground(NOTIFICATION_ID, notification, types)
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure { err ->
            Log.e(TAG, "Foreground start warning: ${err.message}", err)
            runCatching { startForeground(NOTIFICATION_ID, notification) }
        }
    }

    private fun refreshNotification() {
        if (activeTripCode.isBlank()) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val state = RideSessionController.state.value
        val muted = state.intercom.muted
        val peers = state.intercom.connectedPeerCount

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleMuteIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, RideSessionService::class.java).apply { action = ACTION_TOGGLE_MUTE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val endTripIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, RideSessionService::class.java).apply { action = ACTION_END_FROM_NOTIFICATION },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val micStatus = if (muted) "Mic Muted" else "Mic Live"
        val peerText = if (peers == 1) "1 rider on call" else "$peers riders on call"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("$activeTripTitle • $activeTripCode")
            .setContentText("$micStatus • $peerText • Live GPS route active")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openAppIntent)
            .addAction(
                0,
                if (muted) "Unmute" else "Mute",
                toggleMuteIntent
            )
            .addAction(
                0,
                "End Trip",
                endTripIntent
            )
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MotoMesh::RideSessionLock").apply {
                acquire(6 * 60 * 60 * 1000L) // up to 6 hours, released immediately when trip ends
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
            wakeLock = null
        }
    }

    override fun onDestroy() {
        stopRideSessionAndSelf()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RideSessionService"
        private const val CHANNEL_ID = "motomesh_active_ride_channel"
        private const val NOTIFICATION_ID = 4401

        const val ACTION_START_RIDE = "com.example.motomesh.START_RIDE"
        const val ACTION_STOP_RIDE = "com.example.motomesh.STOP_RIDE"
        const val ACTION_TOGGLE_MUTE = "com.example.motomesh.TOGGLE_MUTE"
        const val ACTION_END_FROM_NOTIFICATION = "com.example.motomesh.END_FROM_NOTIFICATION"

        const val EXTRA_TRIP_CODE = "trip_code"
        const val EXTRA_TRIP_TITLE = "trip_title"
        const val EXTRA_RIDER_UID = "rider_uid"
        const val EXTRA_RIDER_NAME = "rider_name"
        const val EXTRA_RIDER_BIKE = "rider_bike"
        const val EXTRA_VOICE_ENABLED = "voice_enabled"
        const val EXTRA_MEMBER_UIDS = "member_uids"

        fun startRide(
            context: Context,
            tripCode: String,
            tripTitle: String,
            riderUid: String,
            riderName: String,
            riderBike: String,
            voiceEnabled: Boolean,
            memberUids: List<String>
        ) {
            val intent = Intent(context, RideSessionService::class.java).apply {
                action = ACTION_START_RIDE
                putExtra(EXTRA_TRIP_CODE, tripCode)
                putExtra(EXTRA_TRIP_TITLE, tripTitle)
                putExtra(EXTRA_RIDER_UID, riderUid)
                putExtra(EXTRA_RIDER_NAME, riderName)
                putExtra(EXTRA_RIDER_BIKE, riderBike)
                putExtra(EXTRA_VOICE_ENABLED, voiceEnabled)
                putStringArrayListExtra(EXTRA_MEMBER_UIDS, ArrayList(memberUids))
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopRide(context: Context) {
            val intent = Intent(context, RideSessionService::class.java).apply {
                action = ACTION_STOP_RIDE
            }
            runCatching { context.startService(intent) }
        }
    }
}
