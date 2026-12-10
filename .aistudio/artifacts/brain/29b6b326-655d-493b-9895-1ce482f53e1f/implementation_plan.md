# MotoMesh — Motorcycle Intercom & Live Route Sharing

MotoMesh is a high-contrast, dark-cockpit Android app built for motorcycle riding groups to stay connected on a continuous internet voice call while sharing live GPS locations, riding trails, and a group route until the trip ends. Hands-free voice mute/unmute, headset audio routing, and oversized glove-friendly controls keep riders focused on the road.

---

## User Review & Critical Decisions

> [!IMPORTANT]
> Your confirmed preferences from our setup questions shape the entire design below. Please review and approve to begin building (including provisioning Firebase Auth & Firestore for multi-rider real-time sync).

- **Confirmed — Target Audience**: Motorcyclists with helmet audio and glove-friendly oversized controls.
- **Confirmed — Ongoing Voice Call**: Continuous internet intercom running until the trip ends, optimized for headphones/Bluetooth helmet headsets with **voice-enabled hands-free mute & unmute** (plus audible headset confirmation tones and glove-sized tap fallback).
- **Confirmed — Live Maps & Routing**: **OpenStreetMap (`osmdroid`)** working immediately out of the box with zero API key setup, paired with road-following route calculation and live rider markers.
- **Confirmed — Visual Aesthetic**: **High-contrast dark cockpit** with deep asphalt surfaces and vivid safety-lime/amber accents for maximum readability in sunlight and night rides.
- **Recommended Default — Account & Real-Time Sync**: Google Sign-In via Android Credential Manager backed by Firebase Firestore for real-time rider positions, invite codes, trip history, and WebRTC call signaling.

---

## 1. Overview & Core Concept

- **What It Does**: Lets a rider create or join a live **Ride Room** using a 6-character trip code or shareable invite link. Once inside an active trip, all riders join a persistent internet voice intercom and share real-time GPS location, speed, heading, planned route, and quick road pins (fuel, hazard, regroup) on a live dark map—staying active in the background even when the screen is off until the rider taps **End Trip**.
- **Target Audience / Persona**: Motorcycle riders traveling in pairs or packs (2–6 riders) wearing Bluetooth helmet intercoms or wired earbuds, needing reliable long-range internet audio (no Bluetooth distance drop-offs) and instant visibility into where everyone in the pack is along the route.
- **Key Value**: Combines unlimited-range cellular voice intercom, hands-free voice mute/unmute with audio feedback, and live pack route tracking in one glare-free motorcycle cockpit—no paid intercom hardware or API keys required.

---

## 2. User Experience & Visual Design

### Key User Flows

1. **Quick Sign-In & Cockpit Home**:
   - Riders sign in once with Google Sign-In (auto sign-in on returning launches).
   - **Ride Hub** displays rider callsign/bike badge, headset connection status pill, two oversized primary actions (**Start a Ride** and **Join with Code**), a **Friends / Pack** quick-invite roster, and **Recent Trips** with distance/duration summaries.
2. **Create or Join a Trip**:
   - **Host**: Enters trip name, optionally searches/picks a destination on the map to generate a shared road route, and gets a large high-contrast 6-character code + Android Share Sheet button to invite rider friends.
   - **Friend**: Enters the 6-character code (or taps an invite) to drop straight into the live Ride Cockpit.
3. **Active Ride Cockpit (Map + Persistent Intercom)**:
   - **Top Telemetry Bar**: Trip timer, live speed (`km/h`), pack member count, connected headset indicator (Bluetooth/Wired), and quick **Share Code** button.
   - **Full-Bleed Dark Live Map**: Shows the shared amber road route, each rider's directional arrow pin with name, live speed, distance away, and speaking/muted ring, plus shared **Fuel / Hazard / Regroup** markers. Includes one-tap **Recenter on Pack** and **Drop Pin** buttons.
   - **Live Rider Audio Strip**: Compact horizontal avatars pulsing in safety-lime when a friend is speaking, showing real-time connection state (`Connected`, `Connecting`, `Muted`).
   - **Glove-Friendly Intercom Dock**:
     - **Voice-Control Toggle (`"Mute"` / `"Unmute"`)**: Keeps hands-free voice command recognition active through the rider's headphones, playing distinct audible headset chimes (double high chime = **Mic Live**, low single tone = **Muted**) so riders confirm state without looking down.
     - **Oversized Mic Button (76dp)**: Massive high-contrast fallback tap target for gloved thumbs, showing live waveform level when speaking.
     - **Headset Audio Route & End Trip**: Dedicated headset route selector and a hold-or-confirm **End Trip** control that cleanly terminates the call, stops GPS streaming, and saves trip stats.
4. **Background & Screen-Off Continuity**:
   - Locking the screen keeps the internet voice call and live GPS trail running via an Android Foreground Service with a persistent notification offering quick **Mute / Unmute** and **End Trip** actions.
5. **Trip Summary & History**:
   - Ending a trip reveals a ride recap card (total duration, distance ridden, top/avg speed, route trail preview, and rider pack list) saved to the rider's trip history.

### Visual Identity & Theme

- **Aesthetic Direction**: **Tactile Motorcycle Cockpit** — inspired by modern TFT sportbike instrument clusters: razor-sharp legibility, zero visual clutter, subtle luminous accents over matte asphalt darkness, and oversized gloved touch zones.
- **Color Palette & Mood** (Dark-first Material 3 semantic scheme):
  - `--background` / Canvas: Deep Asphalt Obsidian (`#0A0C0F`)
  - `--surface` / Cards: Carbon Slate (`#14181F`) with crisp `1dp` Rim Borders (`#262E3B`)
  - `--surface-elevated` / Dock: Gunmetal Glass (`#1B212B` at 92% opacity over map)
  - `--primary` / Mic Live & Primary CTA: Safety Lime (`#B8FF2C`) with Jet Black (`#0A0C0F`) ink for extreme contrast
  - `--secondary` / Shared Route & Navigation: Signal Amber (`#FF9F1C`)
  - `--tertiary` / Speed & Telemetry: Electric Cyan (`#00E5FF`)
  - `--error` / Muted, Hazards & End Trip: Brake Crimson (`#FF3B30`)
- **Typography & Hierarchy** (Bundled local Google Fonts):
  - **Display & Telemetry Numbers**: `Rajdhani` (Bold/SemiBold) — angular, motorcycle-cluster inspired numerals for speed, distance, and trip codes.
  - **UI Labels & Controls**: `Inter` (Medium/SemiBold) — ultra-legible navigation labels and rider badges.
  - **Status & Timers**: `JetBrains Mono` (Medium) — tabular alignment for call timer, coordinates, and room codes so numbers never jitter while riding.
- **Component Styling & Layout**:
  - Material 3 components tailored with crisp `16dp–20dp` chamfered-feel rounded corners, minimum `64dp` touch targets during active trips (`>= 48dp` everywhere else), edge-to-edge layout with safe status/navigation bar insets, and responsive `NavigationRail` / split-pane support on wider displays.

### Interactive Feedback & Motion

- **Speaking Pulse**: Real-time audio energy ring around active speakers' map markers and dock avatars.
- **Audible + Haptic Confirmation**: Distinct headset confirmation chimes + strong haptic vibration whenever voice commands or taps toggle mute, drop a pin, or connect a rider.
- **Spring Transitions**: Snappy `spring()` reveals for bottom sheets (Destination Search, Drop Pin, Rider List) and `AnimatedVisibility` state banners for reconnecting network or GPS lock acquisition.
- **Zero-State & Error Recovery**: Clear permission walkthrough cards (Location, Microphone, Notifications, Bluetooth Connect), friendly empty states for trip history/pack roster, and automatic reconnection banners if cellular signal dips during a ride.

---

## 3. Key Product Decisions & Trade-Offs

- **Decision 1: Real Peer-to-Peer Internet Voice Calls via WebRTC + Firestore Signaling**
  - *Chosen Approach*: Use the Android WebRTC SDK (`io.getstream:stream-webrtc-android`) in an audio-only mesh topology with Firestore subcollections exchanging SDP offers/answers and ICE candidates, plus public Google STUN servers for NAT traversal.
  - *Why*: Delivers genuine, low-latency internet voice calling directly between riders with zero third-party voice API keys, no monthly billing accounts required, and full control over mute state and headphone audio routing.
  - *Alternatives Considered*: Agora/Twilio Voice SDKs (require developer API keys, token servers, and external billing setup); push-to-talk audio file uploads (too laggy for natural riding conversation).
- **Decision 2: Voice-Enabled Hands-Free Mute/Unmute Optimized for Headphones**
  - *Chosen Approach*: Combine Android's `AudioManager` communication routing (prioritizing Bluetooth helmet headsets and wired headphones) with an on-device `SpeechRecognizer` command listener for spoken **"Mute" / "Unmute"** triggers, headphone media-button toggle support, and distinct `ToneGenerator` audio chimes played straight into the headphones.
  - *Why*: Motorcyclists cannot safely tap screens while riding; spoken mute/unmute with audible confirmation chimes works entirely through helmet headphones. Including headset-button and glove-sized tap fallbacks guarantees reliability even in heavy wind noise or on devices where concurrent microphone capture restricts speech recognition during active calls.
  - *Alternatives Considered*: Cloud speech-to-text APIs (adds latency, data usage, and extra API setup); tap-only mute (unsafe while riding).
- **Decision 3: Zero-Key OpenStreetMap + Public OSRM Routing**
  - *Chosen Approach*: Render live dark-styled map tiles using `osmdroid` (CartoDB Dark Matter with OpenStreetMap fallback and disk tile caching), geocode destination searches via Nominatim, and calculate shared road routes via the public OSRM routing endpoint.
  - *Why*: Works immediately out of the box with no Google Maps billing account or API key configuration, while delivering real road-following routes, smooth panning, custom rider markers, and dark cockpit aesthetics.
  - *Alternatives Considered*: Google Maps SDK (requires external API key setup); static Canvas map (cannot show real roads or navigation routes).
- **Decision 4: Persistent Foreground Service for Full-Trip Continuity**
  - *Chosen Approach*: Run active WebRTC audio sessions, voice-command monitoring, and Fused Location GPS updates inside an Android Foreground Service declared with `foregroundServiceType="location|microphone"` (Play Policy compliant), tied strictly to trip start/end.
  - *Why*: Ensures the internet call and live location broadcast continue uninterrupted when the rider locks the screen or pockets the phone, stopping cleanly the moment the trip ends.

---

## 4. Technical Architecture & Data Strategy *(Technical Reference)*

### Architecture & Component Diagram

```
┌─────────────────────────────────────────────────────────────────────────┐
│                       Jetpack Compose UI (MVVM)                         │
│  ┌──────────────┐  ┌────────────────────┐  ┌─────────────────────────┐  │
│  │  AuthScreen  │  │  RideHub / Setup   │  │   ActiveRideCockpit     │  │
│  │ (Google Sign │  │  • Start / Join    │  │  • OSM Dark Live Map    │  │
│  │  In Gate)    │  │  • Pack & History  │  │  • Intercom & Voice Bar │  │
│  └──────┬───────┘  └─────────┬──────────┘  └────────────┬────────────┘  │
└─────────┼────────────────────┼──────────────────────────┼───────────────┘
          │                    ▼                          ▼
          │       ┌───────────────────────────────────────────────┐
          │       │    RideViewModel (StateFlow / UiState)        │
          │       │  • Active Trip, Riders, Route, Call & Mic     │
          │       └───────┬───────────────────────────────┬───────┘
          │               │                               │
          ▼               ▼                               ▼
┌───────────────────┐ ┌───────────────────────────┐ ┌───────────────────────────┐
│  AuthRepository   │ │   RideSessionService      │ │  Trip & Route Data Layer  │
│  • Credential Mgr │ │  (Foreground: loc | mic)  │ │  • TripRepository         │
│  • Firebase Auth  │ │  • WebRtcIntercomManager  │ │    (Firestore Named DB)   │
│                   │ │  • VoiceCommandController │ │  • RouteApiService        │
│                   │ │  • HeadsetAudioRouter     │ │    (OSRM + Nominatim)     │
│                   │ │  • LocationTracker (GPS)  │ │  • RideTelemetryCalc      │
└───────────────────┘ └─────────────┬─────────────┘ └─────────────┬─────────────┘
                                    │                             │
                                    ▼                             ▼
                   ┌───────────────────────────────────────────────────┐
                   │   Cloud Backend (Firebase Firestore Named DB)     │
                   │  • /users/{uid} & /users/{uid}/tripHistory/{id}   │
                   │  • /trips/{tripId} (code, route, status, members) │
                   │  • /trips/{tripId}/riders/{uid} (live GPS/mic)    │
                   │  • /trips/{tripId}/pins/{pinId} (road alerts)     │
                   │  • /trips/{tripId}/signals/{pairId} (WebRTC SDP)  │
                   └───────────────────────────────────────────────────┘
```

### Data Model & State

- **User Profile (`/users/{uid}`)**: Rider UID, display name, bike/callsign label, preferred voice-command mode, and saved friends list.
- **Trip Room (`/trips/{tripId}`)**: Unique 6-character join `code`, `title`, `hostUid`, `status` (`ACTIVE` / `ENDED`), `memberUids` list (denormalized for zero-trust security rules), optional shared destination (`destName`, `destLat`, `destLng`), encoded planned route polyline points, `createdAt`, and `endedAt`.
- **Live Rider Presence (`/trips/{tripId}/riders/{uid}`)**: Denormalized `memberUids`, `displayName`, `lat`, `lng`, `speedKmh`, `bearing`, `muted`, `speaking`, `headsetConnected`, `trailPoints` (recent GPS breadcrumbs), and `updatedAt`.
- **Shared Road Pins (`/trips/{tripId}/pins/{pinId}`)**: Pin type (`FUEL`, `HAZARD`, `REGROUP`, `SCENIC`), label, coordinates, author UID/name, and timestamp.
- **WebRTC Signaling (`/trips/{tripId}/signals/{signalId}`)**: Peer-to-peer SDP offers, SDP answers, and ICE candidate subcollection scoped strictly to authenticated trip members so riders automatically connect audio upon joining.
- **Trip History (`/users/{uid}/tripHistory/{tripId}`)**: Persisted summary of completed trips (title, date, duration, distance km, max speed, fellow riders, and route snapshot).

### Interactive Component & State Mapping

- **Auth Gate**: Unauthenticated users see the branded MotoMesh sign-in screen with Google Sign-In (`GetSignInWithGoogleOption`). Authenticated sessions scope ViewModels by `uid` and immediately hydrate the Ride Hub.
- **Start / Join Ride Flow**:
  - *Start Ride* validates trip name, optionally resolves a destination via Nominatim + fetches road polyline via OSRM, writes the `/trips/{tripId}` document, starts `RideSessionService`, and navigates straight into `ActiveRideCockpit`.
  - *Join Ride* looks up an active trip by 6-character `code`, appends the rider's `uid` to `memberUids`, initializes their presence doc, starts `RideSessionService`, and triggers automatic WebRTC peer handshakes with all current riders.
- **Active Ride Cockpit Controls**:
  - *Voice Command Toggle*: Starts/stops `VoiceCommandController` listening for `"mute"`, `"mic off"`, `"unmute"`, `"mic on"`; toggles `WebRtcIntercomManager.setMuted()`, plays audible confirmation chime in headphones, and updates `/riders/{uid}.muted`.
  - *Oversized Mute Button*: Instant one-tap mute/unmute synchronized with the voice controller and persistent notification action.
  - *Headset Route Button*: Displays live Bluetooth SCO / Wired Headset / Speaker state and cycles communication audio routing cleanly.
  - *Route & Pin Controls*: Search destination sheet updates the shared trip route for every rider in real time; **Drop Pin** places a live marker visible across all connected riders' maps; **Recenter** toggles camera follow mode between Self and Whole Pack bounds.
  - *End Trip*: Prompts quick confirmation (preventing accidental glove taps), disconnects WebRTC peers, stops `RideSessionService`, writes trip stats to `tripHistory`, marks trip ended (if host) or leaves room, and transitions to the Trip Summary screen.

### Key Sequences & Integrations

- **Permissions & Play Policy Compliance**:
  - Manifest declares `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `BLUETOOTH_CONNECT`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`, and `WAKE_LOCK`.
  - Runtime permissions are requested cleanly in Compose via `ActivityResultContracts.RequestMultiplePermissions()` with clear rationale cards before starting an active ride.
- **Security Rules & Testing**:
  - Zero-trust `firestore.rules` enforce authentication on all paths, validate schema fields and server timestamps, restrict user profile/history to `request.auth.uid`, and scope live rider locations, road pins, and WebRTC signaling strictly to riders listed in the trip's `memberUids`. Verified locally against the Firestore emulator before deployment.
