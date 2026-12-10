package com.example

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.firebase.MotoMeshRepository
import com.example.data.firebase.authStateFlow
import com.example.data.firebase.signOutUser
import com.example.data.routing.RouteApiService
import com.example.ride.service.RideSessionService
import com.example.ui.AppScreen
import com.example.ui.RideViewModel
import com.example.ui.screens.ActiveRideCockpitScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.RideHubScreen
import com.example.ui.screens.TripSummaryScreen
import com.example.ui.theme.MotoMeshTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            MotoMeshTheme {
                AppNavigation(
                    onKeepScreenOnChanged = { keepOn ->
                        if (keepOn) {
                            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        } else {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun AppNavigation(
    onKeepScreenOnChanged: (Boolean) -> Unit
) {
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(
        initialValue = auth.currentUser
    )
    val user = currentUser

    if (user == null) {
        LaunchedEffect(Unit) { onKeepScreenOnChanged(false) }
        AuthScreen(onAuthSuccess = { /* authStateFlow updates automatically */ })
    } else {
        val uid = user.uid
        val displayName = user.displayName?.takeIf { it.isNotBlank() } ?: "Rider"
        key(uid) {
            AuthenticatedMotoMeshApp(
                currentUserId = uid,
                initialDisplayName = displayName,
                onKeepScreenOnChanged = onKeepScreenOnChanged
            )
        }
    }
}

@Composable
private fun AuthenticatedMotoMeshApp(
    currentUserId: String,
    initialDisplayName: String,
    onKeepScreenOnChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: RideViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                RideViewModel(
                    repository = MotoMeshRepository(db),
                    routeApi = RouteApiService(),
                    currentUserId = currentUserId,
                    initialDisplayName = initialDisplayName
                )
            }
        }
    )

    LaunchedEffect(context) {
        viewModel.attachContext(context)
    }

    val screen by viewModel.screen.collectAsStateWithLifecycle()
    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val historyState by viewModel.tripHistoryState.collectAsStateWithLifecycle()
    val friendsState by viewModel.friendsState.collectAsStateWithLifecycle()
    val resumableTrip by viewModel.resumableTrip.collectAsStateWithLifecycle()
    val activeTrip by viewModel.activeTrip.collectAsStateWithLifecycle()
    val liveRiders by viewModel.liveRiders.collectAsStateWithLifecycle()
    val roadPins by viewModel.roadPins.collectAsStateWithLifecycle()
    val sessionState by viewModel.sessionState.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val searchingPlaces by viewModel.searchingPlaces.collectAsStateWithLifecycle()
    val calculatingRoute by viewModel.calculatingRoute.collectAsStateWithLifecycle()

    DisposableEffect(screen) {
        onKeepScreenOnChanged(screen is AppScreen.ActiveRide)
        onDispose { onKeepScreenOnChanged(false) }
    }

    when (val current = screen) {
        AppScreen.Hub -> {
            RideHubScreen(
                profileState = profileState,
                historyState = historyState,
                friendsState = friendsState,
                resumableTrip = resumableTrip,
                sessionState = sessionState,
                feedback = feedback,
                searchResults = searchResults,
                searchingPlaces = searchingPlaces,
                onSearchQueryChanged = viewModel::searchDestination,
                onClearSearch = viewModel::clearSearchResults,
                onStartRide = { title, dest ->
                    viewModel.startNewRide(
                        context = context,
                        tripTitle = title,
                        destination = dest,
                        originPoint = sessionState.telemetry.currentPoint
                    )
                },
                onJoinRide = { code ->
                    viewModel.joinRideByCode(context, code)
                },
                onResumeTrip = { room ->
                    viewModel.resumeTrip(context, room)
                },
                onSaveProfile = { name, bike, voiceDefault ->
                    viewModel.updateRiderProfile(name, bike, voiceDefault)
                },
                onSignOut = {
                    signOutUser(
                        credentialManager = credentialManager,
                        scope = scope,
                        beforeSignOut = {
                            RideSessionService.stopRide(context.applicationContext)
                        }
                    )
                },
                onDismissFeedback = viewModel::clearFeedback
            )
        }

        is AppScreen.ActiveRide -> {
            ActiveRideCockpitScreen(
                myUid = currentUserId,
                tripRoom = activeTrip,
                riders = liveRiders,
                roadPins = roadPins,
                sessionState = sessionState,
                feedback = feedback,
                searchResults = searchResults,
                searchingPlaces = searchingPlaces,
                calculatingRoute = calculatingRoute,
                onSearchDestination = viewModel::searchDestination,
                onClearSearch = viewModel::clearSearchResults,
                onSelectDestination = viewModel::updateDestinationForActiveRide,
                onLongPressDestination = { lat, lng ->
                    viewModel.setDestinationByCoordinates(lat, lng)
                },
                onDropPin = viewModel::dropRoadPin,
                onToggleMute = viewModel::toggleMute,
                onToggleVoiceCommands = viewModel::toggleVoiceCommands,
                onToggleAudioRoute = viewModel::toggleAudioRoute,
                onEndTrip = { endForAll ->
                    viewModel.endOrLeaveActiveTrip(context, endForEveryone = endForAll)
                },
                onMinimizeToHub = viewModel::minimizeRideToHub,
                onDismissFeedback = viewModel::clearFeedback
            )
        }

        is AppScreen.TripSummary -> {
            TripSummaryScreen(
                summary = current.summary,
                onDone = viewModel::returnToHub
            )
        }
    }
}
