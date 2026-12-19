# ANT-COM — Development Roadmap

This roadmap outlines the staged engineering execution plan for **ANT-COM (`com.senmay.antcom`)**. Each stage requires compilation, verification, and honest testing before advancing to the next milestone.

```mermaid
flowchart LR
    A["Stage A\nApp Foundation\nv0.1.0 (Done)"] --> B["Stage B\nBLE Transport\nv0.2.0 (Done)"]
    B --> C["Stage C\nProtocol & ACK\nv0.3.0 (Done)"]
    C --> D["Stage D\nRoom Persistence\nv0.4.0"]
    D --> E["Stage E\nRelay Foundation\nv0.5.0"]
    E --> F["Future Research\nAdaptive Routing"]
```

---

## Stage A — Application Foundation (`v0.1.0`) — COMPLETED

- [x] Initialize Gradle Kotlin DSL Android project (`minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`).
- [x] Configure API-scoped BLE permissions in `AndroidManifest.xml`.
- [x] Establish modular package hierarchy (`core`, `data`, `domain`, `presentation`, `di`).
- [x] Implement dark-first Material 3 theme (`#080B12`, `#111827`, `#168BFF`, `#00D4FF`, `#FFFFFF`, `#9CA3AF`).
- [x] Build reusable technical dashboard UI components.
- [x] Implement 5-tab navigation (`Dashboard`, `Devices`, `Messages`, `Network`, `Settings`).
- [x] Implement real device BLE hardware capability & runtime permission inspection.
- [x] Implement persistent local Node ID and editable Node Alias.
- [x] Author engineering documentation (`README.md`, `PRD.md`, `SYSTEM_ARCHITECTURE.md`, `FLOWCHART.md`, `TECHNICAL_SPECIFICATION.md`, `DEVELOPMENT_ROADMAP.md`).
- [x] Add JVM unit tests and verify Debug APK compilation.

---

## Stage B — Bluetooth Low Energy Foundation (`v0.2.0`) — COMPLETED

- [x] Implement `BleAdvertiserManager` broadcasting ANT-COM Service UUID + compact Node ID via Scan Response (`BleNodeAdvertisementCodec`).
- [x] Implement `BleScannerManager` discovering nearby ANT-COM devices with RSSI & periodic staleness pruning.
- [x] Implement `AntComGattServer` and `AntComGattClient` with MTU negotiation (`517`B), `NODE_METADATA` verification, and serialized GATT handshake.
- [x] Add Android `ForegroundService` (`AntComBleForegroundService`, `connectedDevice`) to maintain active BLE discovery and GATT sessions reliably.
- [x] Wire real `BluetoothAdapter.ACTION_STATE_CHANGED` broadcast receiver into `SystemStatusRepository` and `AntComBleController`.
- [x] Conduct physical 2-device RF bench validation (verified over-the-air discovery, `NODE_METADATA` read, and `517`B MTU GATT link on physical Android devices).

---

## Stage C — Communication Protocol & ACK Verification (`v0.3.0`) — COMPLETED

- [x] Implement deterministic binary frame serializer/deserializer (`AntComPacketCodec`) with `CRC-32` integrity verification matching `core/protocol/PacketHeader`.
- [x] Implement BLE MTU chunking and reassembly layer (`BlePacketFramer` & `BleFrameReassembler`) with serialized GATT write/notify queues.
- [x] Implement full-duplex peer identity beacon handshake and explicit `ACK` generation/correlation (`AntComProtocolEngine`) with timeout and retry management.
- [x] Wire `MessagesScreen` composer, recipient selector, priority tags, ACK RTT latency readout, and retry controls to real connected Stage B GATT links.
- [x] Add exhaustive unit tests covering codec round-trips, CRC corruption rejection, out-of-order MTU chunking, duplicate suppression, and strict ACK state transitions.

---

## Stage D — Local Persistence with Room (`v0.4.0`) — NEXT

- [ ] Add `androidx.room` + `KSP` dependencies to `libs.versions.toml` and `app/build.gradle.kts`.
- [ ] Implement `AntComDatabase`, `PeerDao`, and `MessageDao`.
- [ ] Replace in-memory Stage A/B/C repositories with Room-backed offline-first repositories.
- [ ] Persist pending outbound queue across app restarts and track delivery status audit timestamps.
- [ ] Add Room DAO instrumentation / Robolectric migration tests.

---

## Stage E — Decentralized Relay Foundation (`v0.5.0`)

- [ ] Implement `SeenPacketCache` (Room + in-memory LRU) for duplicate suppression by `messageId`.
- [ ] Implement `RelayEngine`: TTL validation/decrement, destination matching, and neighbor forwarding selection.
- [ ] Implement `StoreAndForwardScheduler` triggered upon new BLE neighbor discovery events.
- [ ] Update `NetworkScreen` to render live single-hop and multi-hop neighbor telemetry observed over real BLE links.
- [ ] Conduct 3-device physical bench test (`Node A -> Node B (Relay) -> Node C`) with end-to-end ACK verification.

---

## Future Research Milestones (Post-v0.5.0 — Strictly Deferred)

- End-to-end payload encryption & sender authentication.
- Empirical link-quality telemetry logging (RSSI stability, packet delivery ratio, hop latency).
- Adaptive decentralized routing / swarm intelligence experiments (only after deterministic multi-hop relay is validated).

