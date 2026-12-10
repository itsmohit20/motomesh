package com.example.data.firebase

import android.content.Context
import com.example.R
import com.example.data.model.LatLngPoint
import com.example.data.model.PlannedRoute
import com.example.data.model.RiderFriend
import com.example.data.model.RiderPresence
import com.example.data.model.RoadPin
import com.example.data.model.SharedPinsDoc
import com.example.data.model.TripHistoryRecord
import com.example.data.model.TripRoom
import com.example.data.model.TripStatus
import com.example.data.model.UserProfile
import com.example.data.model.WebRtcSignal
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

class MotoMeshRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val random = SecureRandom()

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun generateRoomCode(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return buildString(6) {
            repeat(6) { append(alphabet[random.nextInt(alphabet.length)]) }
        }
    }

    // --- USER PROFILE ---

    fun observeProfile(userId: String): Flow<UserProfile?> = flow {
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.GET, path, userId)
                    throw error
                }
        )
    }

    suspend fun ensureUserProfile(
        displayName: String,
        bikeModel: String = ""
    ): Result<UserProfile> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid"
        return try {
            val docRef = db.collection("users").document(uid)
            val existing = docRef.get().await()
            if (existing.exists()) {
                val profile = existing.toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: UserProfile(id = uid, userId = uid, displayName = displayName.take(50))
                Result.success(profile)
            } else {
                val safeName = displayName.trim().ifBlank { "Rider" }.take(50)
                val safeBike = bikeModel.trim().take(60)
                val payload = buildMap<String, Any> {
                    put("userId", uid)
                    put("displayName", safeName)
                    if (safeBike.isNotEmpty()) put("bikeModel", safeBike)
                    put("voiceCommandsEnabled", true)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(payload).await()
                Result.success(
                    UserProfile(
                        id = uid,
                        userId = uid,
                        displayName = safeName,
                        bikeModel = safeBike,
                        voiceCommandsEnabled = true
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateProfile(
        displayName: String,
        bikeModel: String,
        voiceCommandsEnabled: Boolean
    ): Result<Unit> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid"
        return try {
            val safeName = displayName.trim().ifBlank { "Rider" }.take(50)
            val safeBike = bikeModel.trim().take(60)
            val updates = mapOf(
                "displayName" to safeName,
                "bikeModel" to safeBike,
                "voiceCommandsEnabled" to voiceCommandsEnabled,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("users").document(uid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun setActiveTripId(tripCode: String?): Result<Unit> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid"
        return try {
            val value: Any = if (tripCode.isNullOrBlank()) FieldValue.delete() else tripCode.take(128)
            db.collection("users").document(uid).update(
                mapOf(
                    "activeTripId" to value,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- TRIP HISTORY & RIDING BUDDIES ---

    fun observeTripHistory(userId: String): Flow<List<TripHistoryRecord>> = flow {
        val path = "users/$userId/tripHistory"
        emitAll(
            db.collection("users").document(userId).collection("tripHistory")
                .orderBy("endedAt", Query.Direction.DESCENDING)
                .limit(25)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        TripHistoryRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    suspend fun saveTripHistory(
        tripCode: String,
        title: String,
        destinationName: String,
        durationSec: Long,
        distanceKm: Double,
        maxSpeedKmh: Double,
        riderNames: List<String>
    ): Result<Unit> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not signed in"))
        val historyId = "${tripCode}_${System.currentTimeMillis()}"
        val path = "users/$uid/tripHistory/$historyId"
        return try {
            val safeTitle = title.trim().ifBlank { "Group Ride" }.take(80)
            val safeDest = destinationName.trim().take(120)
            val safeNames = riderNames.map { it.trim().take(50) }.filter { it.isNotEmpty() }.distinct().take(20)
            val payload = buildMap<String, Any> {
                put("tripCode", tripCode.take(12))
                put("title", safeTitle)
                if (safeDest.isNotEmpty()) put("destinationName", safeDest)
                put("durationSec", durationSec.coerceIn(0L, 864000L))
                put("distanceKm", distanceKm.coerceIn(0.0, 50000.0))
                put("maxSpeedKmh", maxSpeedKmh.coerceIn(0.0, 500.0))
                put("riderCount", safeNames.size.coerceAtLeast(1).toLong())
                put("riderNames", safeNames)
                put("endedAt", FieldValue.serverTimestamp())
                put("createdAt", FieldValue.serverTimestamp())
            }
            db.collection("users").document(uid)
                .collection("tripHistory").document(historyId)
                .set(payload)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    fun observeFriends(userId: String): Flow<List<RiderFriend>> = flow {
        val path = "users/$userId/friends"
        emitAll(
            db.collection("users").document(userId).collection("friends")
                .orderBy("lastRodeAt", Query.Direction.DESCENDING)
                .limit(30)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        RiderFriend::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    suspend fun recordRidingBuddies(riders: List<RiderPresence>): Result<Unit> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not signed in"))
        return try {
            for (rider in riders) {
                if (rider.uid.isBlank() || rider.uid == uid) continue
                val friendRef = db.collection("users").document(uid)
                    .collection("friends").document(rider.uid)
                val snap = friendRef.get().await()
                val safeName = rider.displayName.trim().ifBlank { "Rider" }.take(50)
                val safeBike = rider.bikeModel.trim().take(60)
                if (snap.exists()) {
                    val currentCount = (snap.getLong("ridesTogether") ?: 1L).coerceAtMost(9999L)
                    val updates = buildMap<String, Any> {
                        put("displayName", safeName)
                        if (safeBike.isNotEmpty()) put("bikeModel", safeBike)
                        put("ridesTogether", currentCount + 1L)
                        put("lastRodeAt", FieldValue.serverTimestamp())
                    }
                    friendRef.update(updates).await()
                } else {
                    val payload = buildMap<String, Any> {
                        put("friendUid", rider.uid)
                        put("displayName", safeName)
                        if (safeBike.isNotEmpty()) put("bikeModel", safeBike)
                        put("ridesTogether", 1L)
                        put("lastRodeAt", FieldValue.serverTimestamp())
                        put("createdAt", FieldValue.serverTimestamp())
                    }
                    friendRef.set(payload).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "users/$uid/friends")
            Result.failure(e)
        }
    }

    // --- LIVE TRIP ROOMS ---

    suspend fun createTrip(
        title: String,
        hostName: String,
        bikeModel: String,
        plannedRoute: PlannedRoute?
    ): Result<TripRoom> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        var chosenCode = generateRoomCode()
        var path = "trips/$chosenCode"
        return try {
            repeat(5) {
                val existing = db.collection("trips").document(chosenCode).get().await()
                if (!existing.exists()) return@repeat
                chosenCode = generateRoomCode()
            }
            path = "trips/$chosenCode"
            val safeTitle = title.trim().ifBlank { "Open Road Ride" }.take(80)
            val safeHost = hostName.trim().ifBlank { "Lead Rider" }.take(50)
            val encodedPoints = plannedRoute?.points?.take(300)?.map { it.encode() }.orEmpty()

            val payload = buildMap<String, Any> {
                put("code", chosenCode)
                put("title", safeTitle)
                put("hostUid", uid)
                put("hostName", safeHost)
                put("status", TripStatus.ACTIVE.name)
                put("memberUids", listOf(uid))
                if (plannedRoute != null) {
                    put("destinationName", plannedRoute.destinationName.take(120))
                    put("destLat", plannedRoute.destLat.coerceIn(-90.0, 90.0))
                    put("destLng", plannedRoute.destLng.coerceIn(-180.0, 180.0))
                    put("routePoints", encodedPoints)
                    put("routeDistanceKm", plannedRoute.distanceKm.coerceIn(0.0, 50000.0))
                    put("routeDurationMin", plannedRoute.durationMin.coerceIn(0L, 100000L))
                }
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }

            db.collection("trips").document(chosenCode).set(payload).await()

            // Initialize host presence doc immediately
            upsertMyPresence(
                tripCode = chosenCode,
                displayName = safeHost,
                bikeModel = bikeModel,
                lat = 0.0,
                lng = 0.0,
                speedKmh = 0.0,
                bearing = 0.0,
                muted = false,
                speaking = false,
                voiceControlActive = true,
                headsetConnected = false,
                online = true,
                trail = emptyList()
            )
            setActiveTripId(chosenCode)

            Result.success(
                TripRoom(
                    id = chosenCode,
                    code = chosenCode,
                    title = safeTitle,
                    hostUid = uid,
                    hostName = safeHost,
                    status = TripStatus.ACTIVE.name,
                    memberUids = listOf(uid),
                    destinationName = plannedRoute?.destinationName.orEmpty(),
                    destLat = plannedRoute?.destLat,
                    destLng = plannedRoute?.destLng,
                    routePoints = encodedPoints,
                    routeDistanceKm = plannedRoute?.distanceKm,
                    routeDurationMin = plannedRoute?.durationMin
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun joinTripByCode(
        rawCode: String,
        displayName: String,
        bikeModel: String
    ): Result<TripRoom> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val code = rawCode.trim().uppercase().filter { it.isLetterOrDigit() }
        if (code.length != 6) {
            return Result.failure(IllegalArgumentException("Enter a valid 6-character ride code."))
        }
        val path = "trips/$code"
        return try {
            val docRef = db.collection("trips").document(code)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                return Result.failure(IllegalStateException("No ride found with code $code."))
            }
            val room = snap.toObject(TripRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: return Result.failure(IllegalStateException("Unable to read ride room $code."))
            if (room.parsedStatus != TripStatus.ACTIVE) {
                return Result.failure(IllegalStateException("This ride has already ended."))
            }
            if (uid !in room.memberUids) {
                if (room.memberUids.size >= 12) {
                    return Result.failure(IllegalStateException("This ride pack is full (max 12 riders)."))
                }
                docRef.update(
                    mapOf(
                        "memberUids" to FieldValue.arrayUnion(uid),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            upsertMyPresence(
                tripCode = code,
                displayName = displayName,
                bikeModel = bikeModel,
                lat = 0.0,
                lng = 0.0,
                speedKmh = 0.0,
                bearing = 0.0,
                muted = false,
                speaking = false,
                voiceControlActive = true,
                headsetConnected = false,
                online = true,
                trail = emptyList()
            )
            setActiveTripId(code)
            val updatedMembers = if (uid in room.memberUids) room.memberUids else room.memberUids + uid
            Result.success(room.copy(memberUids = updatedMembers))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun getActiveTripForUser(userId: String): TripRoom? {
        return try {
            val snap = db.collection("trips")
                .whereArrayContains("memberUids", userId)
                .get()
                .await()
            snap.toObjects(TripRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .firstOrNull { it.parsedStatus == TripStatus.ACTIVE }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "trips")
            null
        }
    }

    fun observeTrip(tripCode: String): Flow<TripRoom?> = flow {
        val uid = requireUserId()
        val path = "trips/$tripCode"
        emitAll(
            db.collection("trips").document(tripCode)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(TripRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    /**
     * Observes each member's live presence document directly via `allow get` (zero list queries).
     */
    fun observeRiders(tripCode: String, memberUids: List<String>): Flow<List<RiderPresence>> {
        val cleanUids = memberUids.distinct().take(12)
        if (cleanUids.isEmpty()) return flowOf(emptyList())
        val uid = auth.currentUser?.uid ?: return flowOf(emptyList())

        val flows = cleanUids.map { riderUid ->
            val path = "trips/$tripCode/riders/$riderUid"
            db.collection("trips").document(tripCode)
                .collection("riders").document(riderUid)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(
                            RiderPresence::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.GET, path, uid)
                    emit(null)
                }
        }
        return combine(flows) { array -> array.filterNotNull() }
    }

    suspend fun upsertMyPresence(
        tripCode: String,
        displayName: String,
        bikeModel: String,
        lat: Double,
        lng: Double,
        speedKmh: Double,
        bearing: Double,
        muted: Boolean,
        speaking: Boolean,
        voiceControlActive: Boolean,
        headsetConnected: Boolean,
        online: Boolean,
        trail: List<LatLngPoint>
    ): Result<Unit> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "trips/$tripCode/riders/$uid"
        return try {
            val safeName = displayName.trim().ifBlank { "Rider" }.take(50)
            val safeBike = bikeModel.trim().take(60)
            val encodedTrail = trail.takeLast(150).map { it.encode() }
            val payload = buildMap<String, Any> {
                put("uid", uid)
                put("displayName", safeName)
                if (safeBike.isNotEmpty()) put("bikeModel", safeBike)
                put("lat", lat.coerceIn(-90.0, 90.0))
                put("lng", lng.coerceIn(-180.0, 180.0))
                put("speedKmh", speedKmh.coerceIn(0.0, 450.0))
                put("bearing", ((bearing % 360.0) + 360.0) % 360.0)
                put("muted", muted)
                put("speaking", speaking)
                put("voiceControlActive", voiceControlActive)
                put("headsetConnected", headsetConnected)
                put("online", online)
                put("trailPoints", encodedTrail)
                put("updatedAt", FieldValue.serverTimestamp())
            }
            db.collection("trips").document(tripCode)
                .collection("riders").document(uid)
                .set(payload)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateSharedRoute(tripCode: String, route: PlannedRoute): Result<Unit> {
        val path = "trips/$tripCode"
        return try {
            requireUserId()
            val updates = mapOf(
                "destinationName" to route.destinationName.take(120),
                "destLat" to route.destLat.coerceIn(-90.0, 90.0),
                "destLng" to route.destLng.coerceIn(-180.0, 180.0),
                "routePoints" to route.points.take(300).map { it.encode() },
                "routeDistanceKm" to route.distanceKm.coerceIn(0.0, 50000.0),
                "routeDurationMin" to route.durationMin.coerceIn(0L, 100000L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("trips").document(tripCode).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun endTripAsHost(tripCode: String): Result<Unit> {
        val path = "trips/$tripCode"
        return try {
            requireUserId()
            db.collection("trips").document(tripCode).update(
                mapOf(
                    "status" to TripStatus.ENDED.name,
                    "endedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            setActiveTripId(null)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun leaveTrip(tripCode: String, isHostAndLastMember: Boolean): Result<Unit> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "trips/$tripCode"
        return try {
            if (isHostAndLastMember) {
                return endTripAsHost(tripCode)
            }
            val snap = db.collection("trips").document(tripCode).get().await()
            val room = snap.toObject(TripRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            if (room != null && room.parsedStatus == TripStatus.ACTIVE) {
                if (room.memberUids.size <= 1 && room.hostUid == uid) {
                    return endTripAsHost(tripCode)
                } else if (uid in room.memberUids && room.memberUids.size > 1) {
                    db.collection("trips").document(tripCode).update(
                        mapOf(
                            "memberUids" to FieldValue.arrayRemove(uid),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            setActiveTripId(null)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- SHARED ROAD PINS ---

    fun observeRoadPins(tripCode: String): Flow<List<RoadPin>> = flow {
        val uid = requireUserId()
        val path = "trips/$tripCode/shared/pins"
        emitAll(
            db.collection("trips").document(tripCode)
                .collection("shared").document("pins")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(
                            SharedPinsDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )?.decodedPins().orEmpty()
                    } else emptyList()
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.GET, path, uid)
                    emit(emptyList())
                }
        )
    }

    suspend fun addRoadPin(tripCode: String, pin: RoadPin): Result<Unit> {
        val path = "trips/$tripCode/shared/pins"
        return try {
            requireUserId()
            val docRef = db.collection("trips").document(tripCode)
                .collection("shared").document("pins")
            val snap = docRef.get().await()
            val existingPins = if (snap.exists()) {
                (snap.get("pins") as? List<*>)?.filterIsInstance<String>().orEmpty()
            } else emptyList()
            val updatedPins = (existingPins + pin.encode()).takeLast(25)
            val payload = mapOf(
                "pins" to updatedPins,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (snap.exists()) {
                docRef.update(payload).await()
            } else {
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- WEBRTC SIGNALING ---

    fun pairIdFor(uidA: String, uidB: String): Pair<String, Pair<String, String>> {
        val (caller, callee) = if (uidA < uidB) uidA to uidB else uidB to uidA
        return "${caller}_${callee}" to (caller to callee)
    }

    fun observeWebRtcSignal(tripCode: String, pairId: String): Flow<WebRtcSignal?> = flow {
        val uid = requireUserId()
        val path = "trips/$tripCode/signals/$pairId"
        emitAll(
            db.collection("trips").document(tripCode)
                .collection("signals").document(pairId)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(
                            WebRtcSignal::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.GET, path, uid)
                    emit(null)
                }
        )
    }

    suspend fun publishOffer(
        tripCode: String,
        callerUid: String,
        calleeUid: String,
        offerSdp: String,
        sessionEpoch: Long
    ): Result<Unit> {
        val pairId = "${callerUid}_${calleeUid}"
        val path = "trips/$tripCode/signals/$pairId"
        return try {
            requireUserId()
            val docRef = db.collection("trips").document(tripCode)
                .collection("signals").document(pairId)
            val snap = docRef.get().await()
            if (snap.exists()) {
                docRef.update(
                    mapOf(
                        "offerSdp" to offerSdp.take(16000),
                        "answerSdp" to FieldValue.delete(),
                        "callerCandidates" to emptyList<String>(),
                        "calleeCandidates" to emptyList<String>(),
                        "sessionEpoch" to sessionEpoch.coerceIn(1L, 10000L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "callerUid" to callerUid,
                        "calleeUid" to calleeUid,
                        "offerSdp" to offerSdp.take(16000),
                        "callerCandidates" to emptyList<String>(),
                        "calleeCandidates" to emptyList<String>(),
                        "sessionEpoch" to sessionEpoch.coerceIn(1L, 10000L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun publishAnswer(
        tripCode: String,
        callerUid: String,
        calleeUid: String,
        answerSdp: String
    ): Result<Unit> {
        val pairId = "${callerUid}_${calleeUid}"
        val path = "trips/$tripCode/signals/$pairId"
        return try {
            requireUserId()
            db.collection("trips").document(tripCode)
                .collection("signals").document(pairId)
                .update(
                    mapOf(
                        "answerSdp" to answerSdp.take(16000),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun appendIceCandidate(
        tripCode: String,
        callerUid: String,
        calleeUid: String,
        isCaller: Boolean,
        encodedCandidate: String
    ): Result<Unit> {
        val pairId = "${callerUid}_${calleeUid}"
        val path = "trips/$tripCode/signals/$pairId"
        return try {
            requireUserId()
            val field = if (isCaller) "callerCandidates" else "calleeCandidates"
            val docRef = db.collection("trips").document(tripCode)
                .collection("signals").document(pairId)
            val snap = docRef.get().await()
            if (!snap.exists()) return Result.success(Unit)
            val existingList = (snap.get(field) as? List<*>)?.filterIsInstance<String>().orEmpty()
            if (existingList.size >= 40) return Result.success(Unit)
            docRef.update(
                mapOf(
                    field to FieldValue.arrayUnion(encodedCandidate.take(1000)),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    private fun logStreamErrorIfAuthenticated(
        error: Throwable,
        op: OperationType,
        path: String,
        expectedUid: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, op, path)
        }
    }
}
