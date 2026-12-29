# RelayTalk — Project Handoff Guide (Ready for v2.0)

This document is designed so another AI assistant or Android developer can immediately understand, build, and extend **RelayTalk** into **v2.0** without losing context or breaking existing functionality.

---

## 1. Project Identity & Stack

| Field | Value |
|---|---|
| **App Name** | RelayTalk |
| **Package / Namespace** | `com.example` (do not rename directories) |
| **Application ID** | `com.aistudio.relaytalk.kqvznm` |
| **Version** | `versionCode = 1`, `versionName = "1.0"` |
| **Language / UI** | Kotlin + Jetpack Compose + Material Design 3 |
| **Architecture** | MVVM + manual `AppContainer` DI + Coroutines / `StateFlow` |
| **Build Config** | Gradle Kotlin DSL (`agp 9.1.1`, `kotlin 2.4.21`, `composeBom 2026.06.01`, `minSdk 24`, `compileSdk 37`, `targetSdk 37`) |
| **Local Storage** | Room `2.7.0` (`relaytalk.db`, schema v3, destructive migration enabled) + DataStore Preferences `1.1.7` (`relaytalk_prefs`) |
| **Networking / Mesh** | Google Play Services Nearby Connections `19.5.1`, custom UDP LAN mesh (`LanPacketFramer` + `LocalLanMeshTransport`), OkHttp `4.10.0` WebSocket MQTT over TLS |
| **Maps & Location** | OSMDroid `6.1.20` + Play Services Location `21.3.0` + direct `LocationManager.GPS_PROVIDER` + `GnssStatus.Callback` + `SensorManager` compass |
| **Tests** | JUnit + Robolectric `4.16.1` (`RelayCoreUnitTest`, `ExampleRobolectricTest`) |

---

## 2. What RelayTalk Does

RelayTalk is a real-time **digital walkie-talkie, encrypted text/photo messenger, live GPS map, and offline compass radar** for teams of up to ~20 members. Every phone acts as an **equal peer/relay node** (no central hub or manual hotspot required) with **multi-hop forwarding up to 7 hops**, combining:

1. **Offline Nearby Mesh**: Google Nearby Connections (`Strategy.P2P_CLUSTER`, optional `STAR` toggle) over Bluetooth + Wi-Fi Direct.
2. **Automatic Wi-Fi / Hotspot LAN Booster**: Zero-config chunked UDP (`RT2`) and peer beacons (`RTB`) on **UDP port `45678`**, with `MulticastLock` and client-isolation-proof Hub reflection.
3. **Encrypted Internet Bridge**: Free public TLS MQTT-over-WebSocket brokers with automatic failover (`wss://broker.emqx.io:8084/mqtt`, `wss://broker.hivemq.com:8884/mqtt`). Automatically bridges offline mesh peers with remote internet peers.
4. **Zero-Hub Group Admin Controls**: Optional PIN-protected Admin mode (default PIN `"1234"`, changeable in Setup) providing priority speaker override, per-member mute/unmute, quiet/unlock channel, and floor reset—verified inside the encrypted payload via `VoiceCrypto.adminPinHash()`.

---

## 3. Codebase & File Map

### App Shell & DI
- `app/src/main/java/com/example/RelayTalkApp.kt` — `Application` subclass initializing `AppContainer` and `CrashGuard`.
- `app/src/main/java/com/example/AppContainer.kt` — Manual singleton container (`crashGuard`, `logger`, `settingsStore`, `database`, `audioManager`, `locationTracker`, `relayEngine`).
- `app/src/main/java/com/example/MainActivity.kt` — Edge-to-edge host, handles widget deep-link extra (`RelayWidgetContract.EXTRA_OPEN_TAB`), headset/media/volume-key PTT & Latch toggle.

### Core Protocol, Audio & Crypto (`core/`, `audio/`)
- `core/ProtocolModels.kt` — `PacketType`, `AdminAction`, `ConnectionBadge`, `TalkMode`, `MeshRadioMode`, `GpsMode`, `LocationFix` (with altitude/speed/bearing/provider/sats), `GeoUtils` (distance, bearing, cardinal, speed, coords, GPS quality), `RelayEnvelope` (v4), `PeerInfo`, `RadioSnapshot`, `ReadinessIssue`.
- `core/VoiceCrypto.kt` — PBKDF2/SHA-256 derived AES-256-GCM encryption per normalized channel + passphrase, invite code encoder/decoder, `adminPinHash(channelCode, pin)`.
- `core/ImaAdpcmCodec.kt` — 4:1 IMA ADPCM speech codec (8 kHz mono).
- `core/CrashGuard.kt` & `core/EventLogger.kt` — Uncaught crash capture & structured in-app diagnostics log.
- `audio/VoiceAudioManager.kt` (~957 lines) — Streams ~320 ms live ADPCM chunks, auto-plays incoming live chunks & clips with WakeLock + AudioFocus, drains `AudioTrack` cleanly, plays roger/busy tones, and **auto-mutes during cellular & WhatsApp/VoIP calls** (`AudioManager.OnModeChangedListener` + poll + focus loss).

### Networking & Relay Engine (`network/`)
- `network/SmartRelayEngine.kt` (~2,113 lines) — Central coordinator: deduplication (`seenMessageIds`, LRU 1024), TTL forwarding (`DEFAULT_TTL = 7`), bidirectional mesh↔LAN↔internet bridging, live speaker floor lock + admin priority override, private 1-to-1 talk/call-ping/chat/photo routing, presence/profile/GPS telemetry sync, hardware readiness checks, auto-availability status computation.
- `network/NearbyMeshTransport.kt` — Google Nearby Connections wrapper (`P2P_CLUSTER` / `P2P_STAR`).
- `network/LocalLanMeshTransport.kt` (~550 lines) — Automatic Wi-Fi / Hotspot UDP mesh with RSSI `dBm` signal quality (`signalLabel`) and peer beacons.
- `network/LanPacketFramer.kt` — Splits/reassembles large UDP payloads (voice/photos) with out-of-order & duplicate safety (`RT2` frames, `RTB` beacons).
- `network/MqttInternetTransport.kt` — Custom lightweight MQTT 3.1.1 over OkHttp WebSocket client with `MqttCodec` and dual TLS broker failover.

### Location, Background Service & Widgets (`location/`, `service/`, `widget/`)
- `location/TeamLocationTracker.kt` — Dual-provider tracker (`FusedLocationProviderClient` + direct `LocationManager.GPS_PROVIDER`), `GpsMode` (`HIGH_ACCURACY` 3s/1m vs `BALANCED` 10s/3m), real GNSS satellite telemetry (`GnssStatus.Callback`), live compass heading (`SensorManager` with `DisplayManager` rotation remapping), instant high-accuracy fix request, and offline breadcrumb trail (max 120 points, >= 4 m spacing).
- `service/WalkieForegroundService.kt` — Keeps radio/relay alive with `PARTIAL_WAKE_LOCK` + `WifiLock`, ongoing notification, live speaker alert, message notifications, and `onTaskRemoved()` AlarmManager restart attempt.
- `service/BootRestartReceiver.kt` — Restarts service on `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`.
- `widget/RelayWidgets.kt` — `RelayRadioWidgetProvider` (4×2 resizable dashboard), `RelayQuickPttWidgetProvider` (2×2 compact PTT), `RelayWidgetActionReceiver` (`ACTION_TOGGLE_TALK`, `ACTION_REFRESH_GPS`), and `RelayWidgetUpdater`.

### Persistence (`data/`)
- `data/SettingsStore.kt` — DataStore Preferences (`nodeId`, `displayName`, `role`, `statusNote`, `phoneNumber`, `avatarBase64`, `channelCode`, `passphrase`, `internetEnabled`, `meshEnabled`, `lanEnabled`, `shareLocation`, `volumePttEnabled`, `rogerBeep`, `keepScreenOn`, `pocketRelayMode`, `autoPlayIncoming`, `talkMode`, `meshRadioMode`, `isGroupAdmin`, `adminPin`, `gpsMode`, `themeMode`).
- `data/VoiceClipDatabase.kt` — Room v3 database (`voice_clips`, `team_members`, `chat_messages`).
- `data/AvatarUtils.kt` — Profile avatar & compressed chat photo bitmap/Base64 helpers.

### UI (`ui/`)
- `ui/MainViewModel.kt` — Single `AndroidViewModel` owning navigation tab state (`AppTab`: `RADIO`, `MAP`, `TEAM`, `CHAT`, `SETUP`), private call state, PTT/Latch/Admin/GPS actions, widget refresh syncing.
- `ui/RelayTalkRoot.kt` — Mandatory permissions gate, adaptive `NavigationBar` / `NavigationRail`, incoming call ring banner, and persistent `GlobalFloatingPttOverlay`.
- `ui/components/GlobalFloatingPttButton.kt` — Draggable, snap-to-edge persistent PTT button visible on every screen with Hold/Latch support and expandable quick menu (`Share GPS`, `Live Map`, `Radio`).
- `ui/components/OfflineRadarView.kt` — 100% offline Compose Canvas compass radar with auto-scaling distance rings, live heading cone, rotating cardinals, target bearing line, and tappable peer blips.
- `ui/components/SharedComponents.kt` — Avatars, badges, bridge ribbon, waveforms, crash/readiness banners, formatting helpers.
- `ui/screens/RadioScreen.kt`, `MapScreen.kt`, `TeamScreen.kt`, `ChatScreen.kt`, `PrivateTalkScreen.kt`, `SetupScreen.kt`
- `ui/theme/Color.kt`, `Theme.kt`, `Type.kt` — Clean Google-inspired light/dark palette + bundled local fonts (`jetbrains_mono.ttf`, `plus_jakarta_sans.ttf`, `space_grotesk.ttf`).

### Key Resources
- `app/src/main/AndroidManifest.xml` — Permissions (Network, Wi-Fi, Audio, BT legacy + 12+, Nearby Wi-Fi, Location, Boot, FGS `connectedDevice|mediaPlayback`), service, boot receiver, 2 widget providers, widget action receiver.
- `app/src/main/res/layout/widget_relay_radio.xml` & `widget_quick_ptt.xml` — Native `RemoteViews` widget layouts.
- `app/src/main/res/xml/widget_radio_info.xml` & `widget_ptt_info.xml` — AppWidget provider configs.
- `app/src/main/res/drawable/widget_*.xml` & `ic_widget_*.xml` — Widget shapes and icons.

---

## 4. Wire Protocol Reference (`RelayEnvelope` v4)

All packets transmitted over Nearby Connections, UDP LAN, and MQTT share a UTF-8 JSON envelope:

```json
{
  "v": 4,
  "id": "uuid-or-stream_seq",
  "t": "voice|voice_live|presence|profile|chat|photo|call_ping|admin_cmd",
  "sid": "sender-node-id",
  "sn": "Sender Name",
  "rid": "optional-private-recipient-id",
  "ts": 1700000000000,
  "ttl": 7,
  "mttl": 7,
  "sr": 8000,
  "dur": 0,
  "inet": false,
  "nc": 2,
  "adm": false,
  "stm": "optional-live-stream-id",
  "seq": 0,
  "fin": false,
  "rt": ["Sender", "Relay1"],
  "p": "base64(AES-256-GCM encrypted payload)"
}
```

- **Presence JSON payload (encrypted)**: `name`, `role`, `st`, `inet`, `nc`, `adm`, plus optional GPS telemetry `lat`, `lng`, `acc`, `lts`, `alt`, `spd`, `brg`, `sats`, `prov`.
- **Audio**: 8 kHz mono PCM encoded with IMA ADPCM (4:1), streamed in ~320 ms chunks as `voice_live`.
- **Channel Key Derivation**: Normalized uppercase channel code + passphrase → SHA-256/derived AES-256-GCM key & Nearby `serviceId = "com.aistudio.relaytalk.<shortMeshId>"`.
- **UDP LAN**: Port `45678`. Beacon prefix `RTB`, chunked packet prefix `RT2`.
- **Admin Commands**: Encrypted `admin_cmd` packets verified with `VoiceCrypto.adminPinHash(channelCode, adminPin)` before executing locally (`MUTE_USER`, `UNMUTE_USER`, `MUTE_ALL`, `UNMUTE_ALL`, `RELEASE_FLOOR`).

---

## 5. Known Constraints & Rules to Preserve

1. **Do NOT claim software can bypass Android/hardware limits**: Single-hop RF range obeys device radio hardware/FCC power limits; Force Stop is enforced by Android OS until the user reopens the app; OS Settings always allow revoking permissions.
2. **Do NOT run a manual `WifiP2pManager` loop concurrently with Nearby Connections**: Fighting over the Wi-Fi Direct chip causes disconnects on many Android phones.
3. **Preserve signing & config**: Never delete/modify `debug.keystore`, `signingConfigs`, `buildTypes.*.signingConfig`, or `local.properties` (don't create one).
4. **Preserve `MAJOR_CAPABILITY_SERVER_SIDE_GEMINI_API`** in `metadata.json` if continuing inside AI Studio.
5. **Preserve Room v3 compatibility**: Changing `TeamMemberEntity`/`VoiceClipEntity`/`ChatMessageEntity` requires either a proper `Migration` or understanding that `fallbackToDestructiveMigration(dropAllTables = true)` wipes local history.
6. **Display Rotation**: Always read rotation via `DisplayManager` (`getDisplay(Display.DEFAULT_DISPLAY)?.rotation`), never deprecated `WindowManager.defaultDisplay`.
7. **Touch Targets**: Keep all interactive Compose elements at `>= 48.dp` and raw pointer tracking (`awaitEachGesture`) on PTT buttons so slight thumb drift never cancels a transmission.

---

## 6. Verification Commands

```bash
# Compile APK / check errors
./gradlew :app:assembleDebug

# Run core unit + Robolectric tests
./gradlew :app:testDebugUnitTest --tests "com.example.RelayCoreUnitTest" --tests "com.example.ExampleRobolectricTest"
```

---

## 7. High-Value Ideas for RelayTalk 2.0

- **Modularize large files**: Split `SmartRelayEngine.kt` (2,113 lines) into `FloorController`, `PresenceSync`, `AdminCommandHandler`, and `PacketRouter`; split `VoiceAudioManager.kt` (957 lines) into `CallMonitor`, `LiveAudioPlayer`, and `PttRecorder`.
- **Replace/augment public MQTT brokers**: Add custom/self-hosted MQTT broker URL + auth support in Setup so teams aren't dependent on shared test brokers (`emqx.io` / `hivemq.com`).
- **True Long-Range Hardware Option (500 m – 5+ km)**: Add optional USB-Serial / BLE companion adapter support for LoRa modules (e.g., ESP32 + SX1262 / Meshtastic protocol) for genuine kilometer-scale offline text/GPS/voice-burst relay.
- **Offline Map Tile Caching**: Add a one-tap region tile pre-downloader or bundled vector offline map option alongside the existing offline Compass Radar.
- **Audio Upgrades**: Optional higher bitrate codec / noise suppression / echo cancellation / jitter buffer tuning for noisy outdoor environments.
- **Stronger Admin Security**: Replace shared PIN hash with asymmetric Ed25519 admin keypair signing (QR code invite for members, private key held only by Admin).
- **Widget & Quick Settings**: Add an Android Quick Settings Tile for instant channel status & mute toggle, plus dark-mode widget variants (`drawable-night/`).
- **Navigation Compose**: Migrate tab & private-talk state switching in `MainViewModel`/`RelayTalkRoot` to type-safe Navigation Compose with deep links.

---

## 8. Ready-to-Paste Prompt for Your Next AI

Copy and paste the block below along with your exported project ZIP or GitHub repository link:

> I am moving my Android app **RelayTalk** to version 2.0. Please read `HANDOFF_V2.md` in the root folder first to understand the exact architecture, wire protocol (`RelayEnvelope` v4), file map, constraints, and test commands.
>
> Key rules:
> - Keep `namespace = "com.example"` and `applicationId = "com.aistudio.relaytalk.kqvznm"`.
> - Preserve existing protocol compatibility (`UDP 45678`, `AES-256-GCM`, `IMA ADPCM 8 kHz`, `TTL = 7`, `ADMIN_CMD` verification).
> - Never modify `signingConfigs` or claim to bypass Android OS/FCC RF limits.
> - Before coding any major refactor, summarize your plan briefly and run `./gradlew :app:testDebugUnitTest --tests "com.example.RelayCoreUnitTest" --tests "com.example.ExampleRobolectricTest"` after changes.
>
> For RelayTalk 2.0, here is what I want to build next:
> [WRITE YOUR 2.0 GOALS HERE]
