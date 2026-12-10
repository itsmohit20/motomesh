const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "rider_alice_101";
const BOB_UID = "rider_bob_202";
const CHARLIE_UID = "rider_charlie_303";
const TRIP_CODE = "M7K4XP";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(offsetMs = 2000) {
  return new Date(Date.now() - offsetMs);
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

// --- 1. UNAUTHENTICATED DENIAL ---

test("Unauthenticated user cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("trips").doc(TRIP_CODE).get());
  await assertFails(unauthDb.collection("trips").get());
  await assertFails(
    unauthDb.collection("trips").doc(TRIP_CODE).set({
      code: TRIP_CODE,
      title: "Rogue Ride",
      hostUid: ALICE_UID,
      hostName: "Alice",
      status: "ACTIVE",
      memberUids: [ALICE_UID],
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
});

// --- 2. USER PROFILE, TRIP HISTORY & FRIENDS ---

test("User profile: owner create/update succeeds; cross-user and ghost-field writes fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Apex Alice",
      bikeModel: "Yamaha MT-09",
      voiceCommandsEnabled: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Valid partial update
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      bikeModel: "Ducati Monster",
      voiceCommandsEnabled: false,
      updatedAt: pastDate(1000),
    })
  );

  // Reject immutable createdAt tamper
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: pastDate(500),
      updatedAt: pastDate(500),
    })
  );

  // Reject ghost field injection
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: pastDate(500),
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Future Rider",
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Cross-user isolation
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hijacked",
      updatedAt: pastDate(500),
    })
  );
});

test("User tripHistory and friends: owner list/create succeeds; cross-user fails", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate(3000);

  // Empty user subcollection list must succeed
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("tripHistory").get()
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("tripHistory")
      .doc("M7K4XP_1700000")
      .set({
        tripCode: TRIP_CODE,
        title: "Canyon Run",
        destinationName: "Alpine Pass",
        durationSec: 3600,
        distanceKm: 84.5,
        maxSpeedKmh: 112.0,
        riderCount: 2,
        riderNames: ["Apex Alice", "Turbo Bob"],
        endedAt: now,
        createdAt: now,
      })
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("friends")
      .doc(BOB_UID)
      .set({
        friendUid: BOB_UID,
        displayName: "Turbo Bob",
        bikeModel: "Kawasaki Z900",
        ridesTogether: 1,
        lastRodeAt: now,
        createdAt: now,
      })
  );

  // Cross-user read denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("tripHistory").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("friends").get()
  );
});

// --- 3. TRIP ROOMS, JOIN/LEAVE, ROUTE UPDATES & TERMINAL LOCK ---

test("Trip room lifecycle: create, join by code, route update, host end, terminal lock", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = pastDate(10000);

  // Lookup nonexistent 6-char code succeeds cleanly
  await assertSucceeds(aliceDb.collection("trips").doc("NOPE99").get());

  // Host Alice creates active trip
  await assertSucceeds(
    aliceDb.collection("trips").doc(TRIP_CODE).set({
      code: TRIP_CODE,
      title: "Sunday Twisties",
      hostUid: ALICE_UID,
      hostName: "Apex Alice",
      status: "ACTIVE",
      memberUids: [ALICE_UID],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Unfiltered list on trips MUST fail; member-filtered list MUST succeed
  await assertFails(aliceDb.collection("trips").get());
  await assertSucceeds(
    aliceDb.collection("trips").where("memberUids", "array-contains", ALICE_UID).get()
  );

  // Bob looks up ACTIVE trip by exact code and joins (adds only self)
  await assertSucceeds(bobDb.collection("trips").doc(TRIP_CODE).get());
  await assertSucceeds(
    bobDb.collection("trips").doc(TRIP_CODE).update({
      memberUids: [ALICE_UID, BOB_UID],
      updatedAt: pastDate(5000),
    })
  );

  // Non-member Charlie cannot update route
  await assertFails(
    charlieDb.collection("trips").doc(TRIP_CODE).update({
      destinationName: "Sneaky Dest",
      updatedAt: pastDate(4000),
    })
  );

  // Member Bob can update shared destination & road route
  await assertSucceeds(
    bobDb.collection("trips").doc(TRIP_CODE).update({
      destinationName: "Big Sur Vista",
      destLat: 36.2704,
      destLng: -121.8081,
      routePoints: ["37.77490,-122.41940", "36.27040,-121.80810"],
      routeDistanceKm: 235.4,
      routeDurationMin: 185,
      updatedAt: pastDate(3000),
    })
  );

  // Non-host Bob cannot end the trip
  await assertFails(
    bobDb.collection("trips").doc(TRIP_CODE).update({
      status: "ENDED",
      endedAt: pastDate(2000),
      updatedAt: pastDate(2000),
    })
  );

  // Host Alice ends the trip
  await assertSucceeds(
    aliceDb.collection("trips").doc(TRIP_CODE).update({
      status: "ENDED",
      endedAt: pastDate(1500),
      updatedAt: pastDate(1500),
    })
  );

  // Terminal state lock: no updates allowed after ENDED
  await assertFails(
    aliceDb.collection("trips").doc(TRIP_CODE).update({
      destinationName: "Post-End Edit",
      updatedAt: pastDate(500),
    })
  );

  // Non-member Charlie cannot inspect an ENDED trip
  await assertFails(charlieDb.collection("trips").doc(TRIP_CODE).get());
});

// --- 4. PARENT GATE: LIVE RIDERS, SHARED PINS & WEBRTC SIGNALS ---

test("Parent Gate enforces membership on riders, shared pins, and WebRTC signaling", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = pastDate(10000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("trips").doc(TRIP_CODE).set({
      code: TRIP_CODE,
      title: "Coastal Loop",
      hostUid: ALICE_UID,
      hostName: "Apex Alice",
      status: "ACTIVE",
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: created,
      updatedAt: created,
    });
  });

  // Member Alice writes her own live GPS presence
  await assertSucceeds(
    aliceDb.collection("trips").doc(TRIP_CODE).collection("riders").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Apex Alice",
      bikeModel: "Yamaha MT-09",
      lat: 37.7749,
      lng: -122.4194,
      speedKmh: 78.5,
      bearing: 142.0,
      muted: false,
      speaking: true,
      voiceControlActive: true,
      headsetConnected: true,
      online: true,
      trailPoints: ["37.77490,-122.41940"],
      updatedAt: pastDate(2000),
    })
  );

  // Member Bob can read Alice's live location, but cannot spoof Alice's presence
  await assertSucceeds(
    bobDb.collection("trips").doc(TRIP_CODE).collection("riders").doc(ALICE_UID).get()
  );
  await assertFails(
    bobDb.collection("trips").doc(TRIP_CODE).collection("riders").doc(ALICE_UID).update({
      muted: true,
      updatedAt: pastDate(1000),
    })
  );

  // Non-member Charlie is blocked by Parent Gate from reading riders or pins
  await assertFails(
    charlieDb.collection("trips").doc(TRIP_CODE).collection("riders").doc(ALICE_UID).get()
  );
  await assertFails(
    charlieDb.collection("trips").doc(TRIP_CODE).collection("shared").doc("pins").get()
  );

  // Shared road pins: member write & read succeed
  await assertSucceeds(
    aliceDb.collection("trips").doc(TRIP_CODE).collection("shared").doc("pins").set({
      pins: ["p1|FUEL|37.78000,-122.42000|Shell Station|Apex Alice|1700000000"],
      updatedAt: pastDate(1500),
    })
  );
  await assertSucceeds(
    bobDb.collection("trips").doc(TRIP_CODE).collection("shared").doc("pins").get()
  );

  // Deterministic WebRTC signaling pair (ALICE < BOB lexicographically)
  const pairId = `${ALICE_UID}_${BOB_UID}`;
  await assertSucceeds(
    aliceDb.collection("trips").doc(TRIP_CODE).collection("signals").doc(pairId).set({
      callerUid: ALICE_UID,
      calleeUid: BOB_UID,
      offerSdp: "v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\n",
      callerCandidates: ["audio|0|candidate:1 1 UDP 2122252543 10.0.0.1 5000 typ host"],
      calleeCandidates: [],
      sessionEpoch: 1,
      updatedAt: pastDate(1200),
    })
  );

  // Callee Bob reads signal and writes answerSdp + calleeCandidates
  await assertSucceeds(
    bobDb.collection("trips").doc(TRIP_CODE).collection("signals").doc(pairId).get()
  );
  await assertSucceeds(
    bobDb.collection("trips").doc(TRIP_CODE).collection("signals").doc(pairId).update({
      answerSdp: "v=0\r\no=- 456 2 IN IP4 127.0.0.1\r\n",
      calleeCandidates: ["audio|0|candidate:2 1 UDP 2122252543 10.0.0.2 5001 typ host"],
      updatedAt: pastDate(800),
    })
  );

  // Non-member Charlie cannot read or hijack the WebRTC signal
  await assertFails(
    charlieDb.collection("trips").doc(TRIP_CODE).collection("signals").doc(pairId).get()
  );
});
