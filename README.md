# ANT-COM — Adaptive Network Communication

**ANT-COM** is an experimental, decentralized offline communication research prototype for Android smartphones. It explores how consumer mobile devices can discover nearby peers and exchange verifiable messages over **Bluetooth Low Energy (BLE)** without relying on internet connectivity, Wi-Fi infrastructure, or cellular networks — targeting disaster response and emergency communication scenarios.

> **Research Prototype Notice:** ANT-COM is **not** a conventional consumer chat application. Its core engineering goal is investigating cooperative neighbor discovery, reliable ACK-verified packet delivery, persistent local storage, and deterministic store-and-forward relaying when conventional infrastructure is unavailable.

---

## Project Metadata

| Field | Value |
| :--- | :--- |
| **Application Name** | ANT-COM (Adaptive Network Communication) |
| **Developer** | Ibramansah |
| **Application ID** | `com.senmay.antcom` |
| **Current Version** | `0.5.0` (Stages A–E Baseline) |
| **Platform** | Android (`minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`) |
| **Primary Language** | Kotlin |
| **UI Framework** | Jetpack Compose + Material 3 (Dark-First Technical Dashboard) |
| **Architecture** | Layered Clean MVVM + Repository Pattern + Kotlin Coroutines & Flow |
| **Persistence** | AndroidX Room `2.8.5` (SQLite `v2` with `MIGRATION_1_2`) + KSP `2.3.6` |
| **Build Tooling** | Gradle `9.3.1` (Kotlin DSL) + AGP `9.0.1` (Built-in Kotlin) |

---

## Milestone Status

| Stage | Milestone | Version | Status |
| :---: | :--- | :---: | :--- |
| **Stage A** | Application Foundation (Gradle, API 26–36 BLE Permissions, Dark Material 3 Theme, 5-Tab Navigation, Real Hardware Diagnostics) | `v0.1.0` | **Completed** |
| **Stage B** | Bluetooth Low Energy Foundation (Dual-Role Advertising & Scanning, GATT Server/Client, MTU `517`B, `connectedDevice` Foreground Service) | `v0.2.0` | **Completed (2-Device RF Verified)** |
| **Stage C** | Binary Communication Protocol (`CRC-32` Integrity, MTU Chunking/Reassembly, Serialized GATT Queues, Full-Duplex Beacon, Explicit Receiver `ACK`) | `v0.3.0` | **Completed** |
| **Stage D** | Local Storage with Room Database (`peers`, `messages`, `seen_packets`, Crash Recovery, Priority Offline Outbox Auto-Flush) | `v0.4.0` | **Completed** |
| **Stage E** | Decentralized Relay Foundation (Deterministic TTL Decrement, Duplicate Filtering, Loop Guard, Room `relay_queue` Store-and-Forward, End-to-End `ACK` Relay) | `v0.5.0` | **Experimental Foundation (Pending 3-Device RF Test)** |

> **Engineering Integrity Guarantee:**
> - ANT-COM **never** fabricates nearby Bluetooth peers or simulates GATT connections.
> - Outbound messages **only** transition to `ACKNOWLEDGED` after receiving a valid `CRC-32` `ACK` frame originating from the genuine `destinationId`.
> - Multi-hop relaying is clearly marked **Experimental** pending physical 3-device RF validation. Adaptive routing / Q-Learning is intentionally deferred.

---

## Key Technical Highlights

- **Dual-Role BLE Transport (`core/bluetooth/`):** Advertises a 128-bit ANT-COM Service UUID (`7A9C0001-4E54-434F-4D30-53454E4D4159`) in the primary legacy packet alongside a compact 16-bit Service Data scan response (`0xAC01`) carrying the 32-bit binary Node ID and alias, paired with serialized GATT Client writes and GATT Server notifications (`517`B MTU negotiation).
- **Binary Wire Protocol & Explicit ACK (`core/protocol/`):** Big-endian binary frame (`40B` header + payload up to `1024B` + `4B` `CRC-32`) carrying `messageId` (16B UUID), `senderId`, `destinationId`, UTC timestamp, `MessageType` (`DATA`, `ACK`, `BEACON`, `EMERGENCY`), `MessagePriority`, and `TTL` (`1..16`), plus automatic MTU chunking and out-of-order reassembly.
- **Offline-First Persistence (`core/database/`):** Room SQLite `v2` (`antcom_database`) with four tables (`peers`, `messages`, `seen_packets`, `relay_queue`), non-destructive `MIGRATION_1_2`, crash/restart outbox recovery, and priority-ordered outbox auto-flush upon peer reconnection.
- **Deterministic Relay Foundation (`core/relay/`):** Bounded store-and-forward queue (`EMERGENCY -> HIGH -> NORMAL -> LOW`), strict TTL check/decrement (`ttl <= 1` dropped), persisted `messageId` deduplication, ingress/visited neighbor loop prevention, and end-to-end `ACK` forwarding.

---

## Architecture Overview

```mermaid
flowchart TB
    subgraph Presentation["Presentation Layer (Jetpack Compose + Material 3)"]
        Dashboard["Dashboard"]
        Devices["Devices"]
        Messages["Messages"]
        Network["Network"]
        Settings["Settings"]
    end

    subgraph Domain["Domain Layer (Models, Repositories, Use Cases)"]
        UseCases["Use Cases & Contracts"]
        Models["Domain Entities (Node, Peer, Message, Telemetry)"]
        RepoIf["Repository Interfaces"]
    end

    subgraph Data["Data Layer (Repositories & Room Adapters)"]
        Repos["Repository Implementations"]
        Local["Room Local Data Sources & Node Preferences"]
    end

    subgraph Core["Core Platform, Protocol & Relay Layer"]
        BLE["core/bluetooth (Scanner, Advertiser, GATT Server/Client, FGS)"]
        Proto["core/protocol (Binary CRC-32 Codec, MTU Framer, ACK Engine)"]
        Relay["core/relay (TTL, Dedup, Loop Guard, Store-and-Forward)"]
        DB["core/database (Room v2: peers, messages, seen_packets, relay_queue)"]
        Common["core/common (Node ID Generator, TimeProvider, AppResult)"]
    end

    Presentation --> Domain
    Domain --> RepoIf
    Repos -. implements .-> RepoIf
    Repos --> Local
    Local --> DB
    Repos --> BLE
    Proto --> BLE
    Proto --> Relay
    Relay --> Local
    Repos --> Common
```

---

## Directory Structure

```text
ant-com/
├── app/
│   ├── src/main/java/com/senmay/antcom/
│   │   ├── core/
│   │   │   ├── bluetooth/       # BLE capability/permissions, scanner, advertiser, GATT Server/Client, FGS
│   │   │   ├── common/          # NodeIdGenerator, TimeProvider, AppResult
│   │   │   ├── database/        # Room v2 AntComDatabase, MIGRATION_1_2, Entities, DAOs, TypeConverters
│   │   │   ├── protocol/        # Binary CRC-32 PacketCodec, MTU Framer/Reassembler, ACK ProtocolEngine
│   │   │   └── relay/           # Deterministic RelayEngine, neighbor table, store-and-forward models
│   │   ├── data/
│   │   │   ├── local/           # SharedPreferences node config, Room data sources & mappers
│   │   │   ├── model/           # Local node configuration models
│   │   │   └── repository/      # SystemStatus, Device, BleRadio, Message, Network, Settings repos
│   │   ├── domain/
│   │   │   ├── model/           # Domain entities & telemetry models
│   │   │   ├── repository/      # Repository contracts
│   │   │   └── usecase/         # Focused application use cases
│   │   ├── presentation/
│   │   │   ├── components/      # Reusable Material 3 tactical dashboard components
│   │   │   ├── dashboard/       # Local node identity, hardware diagnostics & live metrics
│   │   │   ├── devices/         # BLE radio control deck, live peers & Room known peer registry
│   │   │   ├── messages/        # Direct & offline outbox composer, ACK RTT latency & packet ledger
│   │   │   ├── network/         # Topology radar canvas & Stage E relay telemetry/toggle
│   │   │   ├── settings/        # Node alias, TTL/priority/relay config, permissions & Room stats
│   │   │   ├── navigation/      # 5-tab navigation graph & dark bottom bar
│   │   │   └── theme/           # Dark-first ANT-COM Material 3 palette & typography
│   │   ├── di/                  # Lightweight manual AppContainer
│   │   ├── AntComApplication.kt
│   │   └── MainActivity.kt
│   └── src/test/java/com/senmay/antcom/   # 40 JVM unit tests (BLE codecs, CRC-32, MTU, ACK, Room, 3-node relay)
├── gradle/
│   └── libs.versions.toml
├── build.gradle.kts
├── settings.gradle.kts
└── README.md
```

---

## Building & Testing

### Prerequisites
- Android SDK (API 36 platform & build-tools, `ANDROID_HOME` configured)
- JDK 17+ (verified on JDK 24 with Gradle `9.3.1` & AGP `9.0.1`)
- Android Studio supporting AGP `9.0+`

### Commands (Windows PowerShell)

```powershell
# Run all 40 JVM unit tests
.\gradlew.bat :app:testDebugUnitTest

# Build Debug APK
.\gradlew.bat :app:assembleDebug
```

The debug APK is generated at:
`app/build/outputs/apk/debug/app-debug.apk`

---

## License

This project is licensed under the **MIT License** — see the [LICENSE](LICENSE) file for details.
