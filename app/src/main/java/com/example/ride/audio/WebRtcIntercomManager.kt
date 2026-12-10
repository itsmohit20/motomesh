package com.example.ride.audio

import android.content.Context
import android.util.Log
import com.example.data.firebase.MotoMeshRepository
import com.example.data.model.WebRtcSignal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.ConcurrentHashMap

enum class PeerAudioState {
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    DISCONNECTED
}

data class IntercomSnapshot(
    val muted: Boolean = false,
    val localSpeaking: Boolean = false,
    val peerStates: Map<String, PeerAudioState> = emptyMap(),
    val connectedPeerCount: Int = 0
)

/**
 * Manages full-duplex WebRTC audio mesh connections between motorcycle pack members,
 * using Firestore signaling docs and public STUN servers so calls stay active until the trip ends.
 */
class WebRtcIntercomManager(
    context: Context,
    private val repository: MotoMeshRepository,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext
    private var factory: PeerConnectionFactory? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var audioDeviceModule: JavaAudioDeviceModule? = null

    private var activeTripCode: String = ""
    private var localUid: String = ""
    private var statsJob: Job? = null

    private val peers = ConcurrentHashMap<String, PeerSession>()

    private val _snapshot = MutableStateFlow(IntercomSnapshot())
    val snapshot: StateFlow<IntercomSnapshot> = _snapshot.asStateFlow()

    private class PeerSession(
        val peerUid: String,
        val pairId: String,
        val callerUid: String,
        val calleeUid: String,
        val isCaller: Boolean,
        val connection: PeerConnection,
        val addedCandidates: MutableSet<String> = ConcurrentHashMap.newKeySet(),
        var appliedOffer: String? = null,
        var appliedAnswer: String? = null,
        var observerJob: Job? = null
    )

    fun start(tripCode: String, myUid: String, initialMuted: Boolean = false) {
        activeTripCode = tripCode
        localUid = myUid
        initializeFactoryIfNeeded()
        setMuted(initialMuted)
        startSpeakingStatsLoop()
    }

    fun syncMembers(memberUids: List<String>) {
        if (activeTripCode.isBlank() || localUid.isBlank()) return
        val remoteUids = memberUids.filter { it.isNotBlank() && it != localUid }.toSet()

        // Tear down peers who left the trip
        val stalePeers = peers.keys.filter { it !in remoteUids }
        stalePeers.forEach { removePeer(it) }

        // Establish peer connections for any newly joined riders
        remoteUids.forEach { peerUid ->
            if (!peers.containsKey(peerUid)) {
                createPeerSession(peerUid)
            }
        }
        publishSnapshot()
    }

    fun setMuted(muted: Boolean) {
        localAudioTrack?.setEnabled(!muted)
        _snapshot.value = _snapshot.value.copy(
            muted = muted,
            localSpeaking = if (muted) false else _snapshot.value.localSpeaking
        )
    }

    fun stop() {
        statsJob?.cancel()
        statsJob = null
        peers.keys.toList().forEach { removePeer(it) }
        peers.clear()
        runCatching { localAudioTrack?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { factory?.dispose() }
        runCatching { audioDeviceModule?.release() }
        localAudioTrack = null
        audioSource = null
        factory = null
        audioDeviceModule = null
        activeTripCode = ""
        localUid = ""
        _snapshot.value = IntercomSnapshot()
    }

    private fun initializeFactoryIfNeeded() {
        if (factory != null) return
        runCatching {
            val initOpts = PeerConnectionFactory.InitializationOptions.builder(appContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
            PeerConnectionFactory.initialize(initOpts)

            val adm = JavaAudioDeviceModule.builder(appContext)
                .setUseHardwareAcousticEchoCanceler(true)
                .setUseHardwareNoiseSuppressor(true)
                .createAudioDeviceModule()
            audioDeviceModule = adm

            val pcf = PeerConnectionFactory.builder()
                .setAudioDeviceModule(adm)
                .createPeerConnectionFactory()
            factory = pcf

            val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
            }
            val src = pcf.createAudioSource(constraints)
            audioSource = src
            val track = pcf.createAudioTrack("motomesh_local_audio", src)
            track.setEnabled(!_snapshot.value.muted)
            localAudioTrack = track
        }.onFailure { err ->
            Log.e(TAG, "WebRTC initialization failed: ${err.message}", err)
        }
    }

    private fun createPeerSession(peerUid: String) {
        val pcf = factory ?: return
        val (pairId, roles) = repository.pairIdFor(localUid, peerUid)
        val (callerUid, calleeUid) = roles
        val isCaller = (localUid == callerUid)

        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer()
        )
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val pcObserver = object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate == null) return
                val encoded = "${candidate.sdpMid}|${candidate.sdpMLineIndex}|${candidate.sdp}"
                scope.launch {
                    repository.appendIceCandidate(
                        tripCode = activeTripCode,
                        callerUid = callerUid,
                        calleeUid = calleeUid,
                        isCaller = isCaller,
                        encodedCandidate = encoded
                    )
                }
            }

            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                val mapped = when (newState) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> PeerAudioState.CONNECTED
                    PeerConnection.IceConnectionState.DISCONNECTED -> PeerAudioState.RECONNECTING
                    PeerConnection.IceConnectionState.FAILED,
                    PeerConnection.IceConnectionState.CLOSED -> PeerAudioState.DISCONNECTED
                    else -> PeerAudioState.CONNECTING
                }
                updatePeerState(peerUid, mapped)
            }

            override fun onSignalingChange(p0: PeerConnection.SignalingState?) = Unit
            override fun onIceConnectionReceivingChange(p0: Boolean) = Unit
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) = Unit
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) = Unit
            override fun onAddStream(p0: MediaStream?) = Unit
            override fun onRemoveStream(p0: MediaStream?) = Unit
            override fun onDataChannel(p0: DataChannel?) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                val remoteTrack = receiver?.track()
                if (remoteTrack is AudioTrack) {
                    remoteTrack.setEnabled(true)
                }
            }
        }

        val pc = pcf.createPeerConnection(rtcConfig, pcObserver) ?: return
        localAudioTrack?.let { track ->
            pc.addTrack(track, listOf("motomesh_stream_$localUid"))
        }

        val session = PeerSession(
            peerUid = peerUid,
            pairId = pairId,
            callerUid = callerUid,
            calleeUid = calleeUid,
            isCaller = isCaller,
            connection = pc
        )
        peers[peerUid] = session
        updatePeerState(peerUid, PeerAudioState.CONNECTING)

        session.observerJob = scope.launch {
            repository.observeWebRtcSignal(activeTripCode, pairId).collect { signal ->
                if (signal != null) {
                    handleRemoteSignal(session, signal)
                }
            }
        }

        if (isCaller) {
            initiateOffer(session)
        }
    }

    private fun initiateOffer(session: PeerSession) {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
        }
        session.connection.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (desc == null) return
                session.connection.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        scope.launch {
                            repository.publishOffer(
                                tripCode = activeTripCode,
                                callerUid = session.callerUid,
                                calleeUid = session.calleeUid,
                                offerSdp = desc.description,
                                sessionEpoch = 1L
                            )
                        }
                    }
                }, desc)
            }
        }, constraints)
    }

    private fun handleRemoteSignal(session: PeerSession, signal: WebRtcSignal) {
        if (session.isCaller) {
            val remoteAnswer = signal.answerSdp
            if (!remoteAnswer.isNullOrBlank() && remoteAnswer != session.appliedAnswer) {
                session.appliedAnswer = remoteAnswer
                val sdp = SessionDescription(SessionDescription.Type.ANSWER, remoteAnswer)
                session.connection.setRemoteDescription(SimpleSdpObserver(), sdp)
            }
            applyRemoteIceCandidates(session, signal.calleeCandidates)
        } else {
            val remoteOffer = signal.offerSdp
            if (!remoteOffer.isNullOrBlank() && remoteOffer != session.appliedOffer) {
                session.appliedOffer = remoteOffer
                val sdp = SessionDescription(SessionDescription.Type.OFFER, remoteOffer)
                session.connection.setRemoteDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        createAndPublishAnswer(session)
                    }
                }, sdp)
            }
            applyRemoteIceCandidates(session, signal.callerCandidates)
        }
    }

    private fun createAndPublishAnswer(session: PeerSession) {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
        }
        session.connection.createAnswer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (desc == null) return
                session.connection.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        scope.launch {
                            repository.publishAnswer(
                                tripCode = activeTripCode,
                                callerUid = session.callerUid,
                                calleeUid = session.calleeUid,
                                answerSdp = desc.description
                            )
                        }
                    }
                }, desc)
            }
        }, constraints)
    }

    private fun applyRemoteIceCandidates(session: PeerSession, rawCandidates: List<String>) {
        rawCandidates.forEach { encoded ->
            if (session.addedCandidates.add(encoded)) {
                val firstSep = encoded.indexOf('|')
                val secondSep = if (firstSep >= 0) encoded.indexOf('|', firstSep + 1) else -1
                if (firstSep >= 0 && secondSep > firstSep) {
                    val sdpMid = encoded.substring(0, firstSep)
                    val mLineIndex = encoded.substring(firstSep + 1, secondSep).toIntOrNull() ?: 0
                    val sdp = encoded.substring(secondSep + 1)
                    session.connection.addIceCandidate(IceCandidate(sdpMid, mLineIndex, sdp))
                }
            }
        }
    }

    private fun removePeer(peerUid: String) {
        peers.remove(peerUid)?.let { session ->
            session.observerJob?.cancel()
            runCatching { session.connection.close() }
            runCatching { session.connection.dispose() }
        }
        val nextMap = _snapshot.value.peerStates.toMutableMap().apply { remove(peerUid) }
        _snapshot.value = _snapshot.value.copy(
            peerStates = nextMap,
            connectedPeerCount = nextMap.values.count { it == PeerAudioState.CONNECTED }
        )
    }

    private fun updatePeerState(peerUid: String, state: PeerAudioState) {
        val nextMap = _snapshot.value.peerStates.toMutableMap().apply { put(peerUid, state) }
        _snapshot.value = _snapshot.value.copy(
            peerStates = nextMap,
            connectedPeerCount = nextMap.values.count { it == PeerAudioState.CONNECTED }
        )
    }

    private fun publishSnapshot() {
        val current = _snapshot.value
        val activePeers = current.peerStates.filterKeys { peers.containsKey(it) }
        _snapshot.value = current.copy(
            peerStates = activePeers,
            connectedPeerCount = activePeers.values.count { it == PeerAudioState.CONNECTED }
        )
    }

    private fun startSpeakingStatsLoop() {
        statsJob?.cancel()
        statsJob = scope.launch {
            while (isActive) {
                delay(750L)
                val muted = _snapshot.value.muted
                if (muted) {
                    if (_snapshot.value.localSpeaking) {
                        _snapshot.value = _snapshot.value.copy(localSpeaking = false)
                    }
                    continue
                }
                val samplePeer = peers.values.firstOrNull()?.connection ?: continue
                samplePeer.getStats { report ->
                    var speakingNow = false
                    for (stat in report.statsMap.values) {
                        if (stat.type == "media-source") {
                            val level = (stat.members["audioLevel"] as? Number)?.toDouble() ?: 0.0
                            if (level > 0.025) {
                                speakingNow = true
                                break
                            }
                        }
                    }
                    if (_snapshot.value.localSpeaking != speakingNow && !_snapshot.value.muted) {
                        _snapshot.value = _snapshot.value.copy(localSpeaking = speakingNow)
                    }
                }
            }
        }
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) {
            Log.w(TAG, "SDP create failure: $error")
        }

        override fun onSetFailure(error: String?) {
            Log.w(TAG, "SDP set failure: $error")
        }
    }

    private companion object {
        const val TAG = "WebRtcIntercom"
    }
}
