package com.example.ui

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.MotoMeshRepository
import com.example.data.model.LatLngPoint
import com.example.data.model.PinType
import com.example.data.model.PlannedRoute
import com.example.data.model.RiderFriend
import com.example.data.model.RiderPresence
import com.example.data.model.RoadPin
import com.example.data.model.RouteSearchResult
import com.example.data.model.TripHistoryRecord
import com.example.data.model.TripRoom
import com.example.data.model.TripStatus
import com.example.data.model.TripSummaryData
import com.example.data.model.UserProfile
import com.example.data.routing.RouteApiService
import com.example.ride.service.ActiveRideSessionState
import com.example.ride.service.RideServiceCommand
import com.example.ride.service.RideSessionController
import com.example.ride.service.RideSessionService
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface DataState<out T> {
    data object Loading : DataState<Nothing>
    data class Success<T>(val data: T) : DataState<T>
    data class Error(val message: String) : DataState<Nothing>
}

sealed interface AppScreen {
    data object Hub : AppScreen
    data class ActiveRide(val tripCode: String) : AppScreen
    data class TripSummary(val summary: TripSummaryData) : AppScreen
}

data class RideUiFeedback(
    val busy: Boolean = false,
    val errorMessage: String? = null,
    val bannerMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class RideViewModel(
    private val repository: MotoMeshRepository,
    private val routeApi: RouteApiService,
    val currentUserId: String,
    initialDisplayName: String
) : ViewModel() {

    private val _screen = MutableStateFlow<AppScreen>(AppScreen.Hub)
    val screen: StateFlow<AppScreen> = _screen.asStateFlow()

    private val _feedback = MutableStateFlow(RideUiFeedback())
    val feedback: StateFlow<RideUiFeedback> = _feedback.asStateFlow()

    private val _activeTripCode = MutableStateFlow<String?>(null)
    private val _resumableTrip = MutableStateFlow<TripRoom?>(null)
    val resumableTrip: StateFlow<TripRoom?> = _resumableTrip.asStateFlow()

    private val _searchResults = MutableStateFlow<List<RouteSearchResult>>(emptyList())
    val searchResults: StateFlow<List<RouteSearchResult>> = _searchResults.asStateFlow()

    private val _searchingPlaces = MutableStateFlow(false)
    val searchingPlaces: StateFlow<Boolean> = _searchingPlaces.asStateFlow()

    private val _calculatingRoute = MutableStateFlow(false)
    val calculatingRoute: StateFlow<Boolean> = _calculatingRoute.asStateFlow()

    val sessionState: StateFlow<ActiveRideSessionState> = RideSessionController.state

    val profileState: StateFlow<DataState<UserProfile?>> = repository.observeProfile(currentUserId)
        .map<UserProfile?, DataState<UserProfile?>> { DataState.Success(it) }
        .catch { error ->
            val root = unwrapFirestoreErrorOrRethrow(error)
            Log.w(TAG, "Profile stream error", root)
            emit(DataState.Error(root.message ?: "Unable to load profile"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), DataState.Loading)

    val tripHistoryState: StateFlow<DataState<List<TripHistoryRecord>>> =
        repository.observeTripHistory(currentUserId)
            .map<List<TripHistoryRecord>, DataState<List<TripHistoryRecord>>> { DataState.Success(it) }
            .catch { error ->
                val root = unwrapFirestoreErrorOrRethrow(error)
                Log.w(TAG, "Trip history stream error", root)
                emit(DataState.Error(root.message ?: "Unable to load trip history"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), DataState.Loading)

    val friendsState: StateFlow<DataState<List<RiderFriend>>> =
        repository.observeFriends(currentUserId)
            .map<List<RiderFriend>, DataState<List<RiderFriend>>> { DataState.Success(it) }
            .catch { error ->
                val root = unwrapFirestoreErrorOrRethrow(error)
                Log.w(TAG, "Friends stream error", root)
                emit(DataState.Error(root.message ?: "Unable to load riding pack"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), DataState.Loading)

    val activeTrip: StateFlow<TripRoom?> = _activeTripCode
        .flatMapLatest { code ->
            if (code.isNullOrBlank()) flowOf(null)
            else repository.observeTrip(code).catch { error ->
                val root = unwrapFirestoreErrorOrRethrow(error)
                Log.w(TAG, "Active trip observer error", root)
                emit(null)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val liveRiders: StateFlow<List<RiderPresence>> = activeTrip
        .flatMapLatest { room ->
            if (room == null || room.code.isBlank() || room.memberUids.isEmpty()) {
                flowOf(emptyList())
            } else {
                repository.observeRiders(room.code, room.memberUids)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val roadPins: StateFlow<List<RoadPin>> = _activeTripCode
        .flatMapLatest { code ->
            if (code.isNullOrBlank()) flowOf(emptyList())
            else repository.observeRoadPins(code)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private var searchJob: Job? = null
    private var appContextRef: Context? = null

    init {
        viewModelScope.launch {
            repository.ensureUserProfile(displayName = initialDisplayName)
            val existing = repository.getActiveTripForUser(currentUserId)
            _resumableTrip.value = existing
            // If foreground service is already running for an active ride, reopen cockpit immediately
            val runningSession = RideSessionController.state.value
            if (runningSession.running && runningSession.tripCode.isNotBlank()) {
                _activeTripCode.value = runningSession.tripCode
                _screen.value = AppScreen.ActiveRide(runningSession.tripCode)
            }
        }

        // Sync member list changes from Firestore into WebRTC mesh automatically
        viewModelScope.launch {
            activeTrip.collect { room ->
                if (room != null) {
                    if (room.parsedStatus == TripStatus.ENDED && _screen.value is AppScreen.ActiveRide) {
                        handleTripEndedRemotely(room)
                    } else if (room.parsedStatus == TripStatus.ACTIVE) {
                        RideSessionController.sendCommand(RideServiceCommand.UpdateMembers(room.memberUids))
                    }
                }
            }
        }

        // Handle "End Trip" tapped directly from the persistent foreground notification
        viewModelScope.launch {
            RideSessionController.endTripRequested.collect { code ->
                if (_activeTripCode.value == code) {
                    val ctx = appContextRef
                    if (ctx != null) {
                        endOrLeaveActiveTrip(ctx, endForEveryone = true)
                    }
                }
            }
        }
    }

    fun attachContext(context: Context) {
        appContextRef = context.applicationContext
    }

    fun clearFeedback() {
        _feedback.value = _feedback.value.copy(errorMessage = null, bannerMessage = null)
    }

    fun showBanner(message: String) {
        _feedback.value = _feedback.value.copy(bannerMessage = message)
    }

    fun updateRiderProfile(displayName: String, bikeModel: String, voiceCommandsEnabled: Boolean) {
        viewModelScope.launch {
            _feedback.value = _feedback.value.copy(busy = true, errorMessage = null)
            repository.updateProfile(displayName, bikeModel, voiceCommandsEnabled)
                .onSuccess {
                    _feedback.value = RideUiFeedback(bannerMessage = "Rider profile saved")
                }
                .onFailure { err ->
                    _feedback.value = RideUiFeedback(errorMessage = err.message ?: "Failed to save profile")
                }
        }
    }

    fun searchDestination(query: String) {
        searchJob?.cancel()
        if (query.trim().length < 2) {
            _searchResults.value = emptyList()
            _searchingPlaces.value = false
            return
        }
        searchJob = viewModelScope.launch {
            _searchingPlaces.value = true
            val results = routeApi.searchPlaces(query)
            _searchResults.value = results
            _searchingPlaces.value = false
        }
    }

    fun clearSearchResults() {
        searchJob?.cancel()
        _searchResults.value = emptyList()
        _searchingPlaces.value = false
    }

    fun startNewRide(
        context: Context,
        tripTitle: String,
        destination: RouteSearchResult?,
        originPoint: LatLngPoint?
    ) {
        appContextRef = context.applicationContext
        viewModelScope.launch {
            _feedback.value = RideUiFeedback(busy = true)
            val profile = (profileState.value as? DataState.Success)?.data
            val riderName = profile?.displayName?.ifBlank { "Rider" } ?: "Rider"
            val bikeModel = profile?.bikeModel.orEmpty()
            val voiceEnabled = profile?.voiceCommandsEnabled ?: true

            var planned: PlannedRoute? = null
            if (destination != null) {
                _calculatingRoute.value = true
                planned = routeApi.fetchRoadRoute(
                    origin = originPoint,
                    destName = destination.shortName,
                    destLat = destination.lat,
                    destLng = destination.lng
                )
                _calculatingRoute.value = false
            }

            repository.createTrip(
                title = tripTitle,
                hostName = riderName,
                bikeModel = bikeModel,
                plannedRoute = planned
            ).onSuccess { room ->
                _resumableTrip.value = room
                _activeTripCode.value = room.code
                RideSessionService.startRide(
                    context = context.applicationContext,
                    tripCode = room.code,
                    tripTitle = room.title,
                    riderUid = currentUserId,
                    riderName = riderName,
                    riderBike = bikeModel,
                    voiceEnabled = voiceEnabled,
                    memberUids = room.memberUids
                )
                _feedback.value = RideUiFeedback(bannerMessage = "Ride ${room.code} live — invite your pack")
                _screen.value = AppScreen.ActiveRide(room.code)
            }.onFailure { err ->
                _feedback.value = RideUiFeedback(errorMessage = err.message ?: "Could not start ride")
            }
        }
    }

    fun joinRideByCode(context: Context, rawCode: String) {
        appContextRef = context.applicationContext
        viewModelScope.launch {
            _feedback.value = RideUiFeedback(busy = true)
            val profile = (profileState.value as? DataState.Success)?.data
            val riderName = profile?.displayName?.ifBlank { "Rider" } ?: "Rider"
            val bikeModel = profile?.bikeModel.orEmpty()
            val voiceEnabled = profile?.voiceCommandsEnabled ?: true

            repository.joinTripByCode(
                rawCode = rawCode,
                displayName = riderName,
                bikeModel = bikeModel
            ).onSuccess { room ->
                _resumableTrip.value = room
                _activeTripCode.value = room.code
                RideSessionService.startRide(
                    context = context.applicationContext,
                    tripCode = room.code,
                    tripTitle = room.title,
                    riderUid = currentUserId,
                    riderName = riderName,
                    riderBike = bikeModel,
                    voiceEnabled = voiceEnabled,
                    memberUids = room.memberUids
                )
                _feedback.value = RideUiFeedback(bannerMessage = "Joined ${room.title} intercom")
                _screen.value = AppScreen.ActiveRide(room.code)
            }.onFailure { err ->
                _feedback.value = RideUiFeedback(errorMessage = err.message ?: "Could not join ride")
            }
        }
    }

    fun resumeTrip(context: Context, room: TripRoom) {
        appContextRef = context.applicationContext
        val profile = (profileState.value as? DataState.Success)?.data
        val riderName = profile?.displayName?.ifBlank { "Rider" } ?: "Rider"
        val bikeModel = profile?.bikeModel.orEmpty()
        val voiceEnabled = profile?.voiceCommandsEnabled ?: true

        _activeTripCode.value = room.code
        if (!RideSessionController.state.value.running ||
            RideSessionController.state.value.tripCode != room.code
        ) {
            RideSessionService.startRide(
                context = context.applicationContext,
                tripCode = room.code,
                tripTitle = room.title,
                riderUid = currentUserId,
                riderName = riderName,
                riderBike = bikeModel,
                voiceEnabled = voiceEnabled,
                memberUids = room.memberUids
            )
        }
        _screen.value = AppScreen.ActiveRide(room.code)
    }

    fun updateDestinationForActiveRide(destination: RouteSearchResult) {
        val code = _activeTripCode.value ?: return
        viewModelScope.launch {
            _calculatingRoute.value = true
            val origin = sessionState.value.telemetry.currentPoint
            val route = routeApi.fetchRoadRoute(
                origin = origin,
                destName = destination.shortName,
                destLat = destination.lat,
                destLng = destination.lng
            )
            _calculatingRoute.value = false
            repository.updateSharedRoute(code, route)
                .onSuccess {
                    _feedback.value = _feedback.value.copy(
                        bannerMessage = "Route updated to ${destination.shortName}"
                    )
                }
                .onFailure { err ->
                    _feedback.value = _feedback.value.copy(
                        errorMessage = err.message ?: "Could not update route"
                    )
                }
        }
    }

    fun setDestinationByCoordinates(lat: Double, lng: Double, label: String = "Pinned Waypoint") {
        updateDestinationForActiveRide(
            RouteSearchResult(displayName = label, shortName = label, lat = lat, lng = lng)
        )
    }

    fun dropRoadPin(type: PinType, customLabel: String) {
        val code = _activeTripCode.value ?: return
        val point = sessionState.value.telemetry.currentPoint
            ?: liveRiders.value.firstOrNull { it.hasValidFix() }?.let { LatLngPoint(it.lat, it.lng) }
        if (point == null) {
            _feedback.value = _feedback.value.copy(
                errorMessage = "Waiting for GPS lock before dropping a pin"
            )
            return
        }
        val profile = (profileState.value as? DataState.Success)?.data
        val author = profile?.displayName?.ifBlank { "Rider" } ?: "Rider"
        val pin = RoadPin(
            id = "p_${System.currentTimeMillis()}",
            type = type,
            lat = point.lat,
            lng = point.lng,
            label = customLabel.trim().ifBlank { type.label },
            authorName = author,
            timestampMs = System.currentTimeMillis()
        )
        viewModelScope.launch {
            repository.addRoadPin(code, pin)
                .onSuccess {
                    _feedback.value = _feedback.value.copy(
                        bannerMessage = "${type.label} shared with pack"
                    )
                }
                .onFailure { err ->
                    _feedback.value = _feedback.value.copy(
                        errorMessage = err.message ?: "Failed to drop pin"
                    )
                }
        }
    }

    fun toggleMute() {
        RideSessionController.sendCommand(RideServiceCommand.ToggleMute)
    }

    fun toggleVoiceCommands() {
        val next = !sessionState.value.voiceCommand.enabled
        RideSessionController.sendCommand(RideServiceCommand.SetVoiceControlEnabled(next))
    }

    fun toggleAudioRoute() {
        RideSessionController.sendCommand(RideServiceCommand.ToggleAudioRoute)
    }

    fun endOrLeaveActiveTrip(context: Context, endForEveryone: Boolean) {
        val room = activeTrip.value
        val code = _activeTripCode.value ?: room?.code ?: return
        val currentSession = sessionState.value
        val ridersSnapshot = liveRiders.value
        val profile = (profileState.value as? DataState.Success)?.data
        val myName = profile?.displayName?.ifBlank { "Rider" } ?: "Rider"

        viewModelScope.launch {
            _feedback.value = RideUiFeedback(busy = true)
            RideSessionService.stopRide(context.applicationContext)

            val isHost = room?.hostUid == currentUserId
            if (isHost && endForEveryone) {
                repository.endTripAsHost(code)
            } else {
                repository.leaveTrip(code, isHostAndLastMember = isHost && (room?.memberUids?.size ?: 1) <= 1)
            }

            val riderNames = (ridersSnapshot.map { it.displayName } + myName)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()

            val summary = TripSummaryData(
                tripCode = code,
                title = room?.title?.ifBlank { currentSession.tripTitle } ?: "Group Ride",
                destinationName = room?.destinationName.orEmpty(),
                durationSec = currentSession.elapsedSec,
                distanceKm = currentSession.telemetry.totalDistanceKm,
                maxSpeedKmh = currentSession.telemetry.maxSpeedKmh,
                riderNames = riderNames
            )

            repository.saveTripHistory(
                tripCode = summary.tripCode,
                title = summary.title,
                destinationName = summary.destinationName,
                durationSec = summary.durationSec,
                distanceKm = summary.distanceKm,
                maxSpeedKmh = summary.maxSpeedKmh,
                riderNames = summary.riderNames
            )
            repository.recordRidingBuddies(ridersSnapshot)

            _activeTripCode.value = null
            _resumableTrip.value = null
            _feedback.value = RideUiFeedback()
            _screen.value = AppScreen.TripSummary(summary)
        }
    }

    private fun handleTripEndedRemotely(room: TripRoom) {
        val ctx = appContextRef ?: return
        val currentSession = sessionState.value
        val ridersSnapshot = liveRiders.value
        val profile = (profileState.value as? DataState.Success)?.data
        val myName = profile?.displayName?.ifBlank { "Rider" } ?: "Rider"

        viewModelScope.launch {
            RideSessionService.stopRide(ctx)
            repository.setActiveTripId(null)

            val riderNames = (ridersSnapshot.map { it.displayName } + myName)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()

            val summary = TripSummaryData(
                tripCode = room.code,
                title = room.title.ifBlank { "Group Ride" },
                destinationName = room.destinationName,
                durationSec = currentSession.elapsedSec,
                distanceKm = currentSession.telemetry.totalDistanceKm,
                maxSpeedKmh = currentSession.telemetry.maxSpeedKmh,
                riderNames = riderNames
            )
            repository.saveTripHistory(
                tripCode = summary.tripCode,
                title = summary.title,
                destinationName = summary.destinationName,
                durationSec = summary.durationSec,
                distanceKm = summary.distanceKm,
                maxSpeedKmh = summary.maxSpeedKmh,
                riderNames = summary.riderNames
            )
            repository.recordRidingBuddies(ridersSnapshot)

            _activeTripCode.value = null
            _resumableTrip.value = null
            _feedback.value = RideUiFeedback(bannerMessage = "Host ended the ride — intercom closed")
            _screen.value = AppScreen.TripSummary(summary)
        }
    }

    fun returnToHub() {
        _screen.value = AppScreen.Hub
    }

    fun minimizeRideToHub() {
        _screen.value = AppScreen.Hub
    }

    private fun unwrapFirestoreErrorOrRethrow(error: Throwable): Throwable {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        return firestoreError ?: error
    }

    private companion object {
        const val TAG = "RideViewModel"
    }
}
