# ANT-COM — Adaptive Network Communication

**ANT-COM** is an experimental, decentralized offline communication research prototype for Android smartphones. It explores how consumer mobile devices can discover nearby peers and exchange messages over **Bluetooth Low Energy (BLE)** without relying on internet connectivity, Wi-Fi infrastructure, or cellular networks — targeting disaster response and emergency communication scenarios.

> **Research Prototype Notice:** ANT-COM is **not** a conventional consumer chat application. Its core engineering goal is investigating cooperative neighbor discovery, reliable ACK-verified message exchange, and future decentralized store-and-forward / multi-hop relay protocols.

---

## Project Metadata

| Field | Value |
| :--- | :--- |
| **Application Name** | ANT-COM (Adaptive Network Communication) |
| **Developer** | Ibramansah |
| **Application ID** | `com.senmay.antcom` |
| **Current Version** | `0.3.0` (Stage C — Communication Protocol & Explicit ACK Verification) |
| **Platform** | Android (Minimum SDK API 26 / Android 8.0 Oreo) |
| **Primary Language** | Kotlin |
| **UI Framework** | Jetpack Compose + Material 3 (Dark-First Tactical Dashboard) |
| **Architecture** | Clean Layered MVVM + Repository Pattern + Kotlin Coroutines & Flow |

---

## Current Milestone Status

| Stage | Milestone | Status |
| :---: | :--- | :--- |
| **Stage A** | Application Foundation (Gradle, Manifest, Permissions, Theme, Navigation, 5 Screens, Reusable UI) | **Completed (v0.1.0)** |
| **Stage B** | Bluetooth Low Energy Foundation (Advertising, Scanning, GATT Server/Client, Connection Lifecycle) | **Completed (v0.2.0)** |
| **Stage C** | Binary Communication Protocol (CRC-32 Framing, MTU Chunking, Message IDs, TTL, Priority, Explicit ACK) | **Completed (v0.3.0)** |
| **Stage D** | Local Persistence Layer (Room Database for Peers, Messages, Outbox, Delivery Audit Log) | Planned |
| **Stage E** | Decentralized Relay Foundation (Duplicate Filtering, TTL Decrement, Store-and-Forward) | Planned (Architecture only) |

> **Engineering Integrity Guarantee:** ANT-COM never fabricates nearby Bluetooth peers, never simulates GATT connections, and never marks a message as delivered without an explicit receiver acknowledgment (ACK).

---

## Architecture Overview

```mermaid
flowchart TB
    subgraph Presentation["Presentation Layer (Jetpack Compose + Material 3)"]
        Dashboard["Dashboard Screen"]
        Devices["Devices Screen"]
        Messages["Messages Screen"]
        Network["Network Screen"]
        Settings["Settings Screen"]
    end

    subgraph Domain["Domain Layer (Pure Kotlin Models & Use Cases)"]
        UseCases["Use Cases & Contracts"]
        Models["Domain Entities (Node, Peer, Message, Telemetry)"]
        RepoIf["Repository Interfaces"]
    end

    subgraph Data["Data Layer (Repositories & Local Sources)"]
        Repos["Repository Implementations"]
        Local["Local Preferences / Future Room DB"]
    end

    subgraph Core["Core Platform & Protocol Layer"]
        BLE["core/bluetooth (Capability, Permissions, Stage B GATT)"]
        Proto["core/protocol (Frame Contract, Types, Priorities)"]
        DB["core/database (Stage D Room Schema Contract)"]
        Common["core/common (Node ID, Time, Result)"]
    end

    Presentation --> Domain
    Domain --> RepoIf
    Repos -. implements .-> RepoIf
    Repos --> Local
    Repos --> Core
```

---

## Directory Structure

```text
ant-com/
├── docs/
│   ├── PRD.md                       # Product Requirements Document
│   ├── SYSTEM_ARCHITECTURE.md       # Layered architecture & design decisions
│   ├── FLOWCHART.md                 # System, permission, BLE, and relay flowcharts
│   ├── TECHNICAL_SPECIFICATION.md   # Wire protocol, BLE GATT, Room schema, SDK specs
│   └── DEVELOPMENT_ROADMAP.md       # Phased Stages A–E engineering plan
├── app/
│   └── src/main/java/com/senmay/antcom/
│       ├── core/
│       │   ├── bluetooth/           # Real BLE capability/permission inspection & Stage B contracts
│       │   ├── protocol/            # Packet header, message types, priorities, delivery states
│       │   ├── database/            # Stage D Room schema contract
│       │   └── common/              # Local node identity, time provider, result wrappers
│       ├── data/
│       │   ├── local/               # Local node preference storage
│       │   ├── model/               # Data layer models
│       │   └── repository/          # Repository implementations backed by real device telemetry
│       ├── domain/
│       │   ├── model/               # Domain models
│       │   ├── repository/          # Repository contracts
│       │   └── usecase/             # Application use cases
│       ├── presentation/
│       │   ├── components/          # Reusable Material 3 technical dashboard components
│       │   ├── dashboard/           # Local node & radio readiness overview
│       │   ├── devices/             # BLE peer discovery & connection management UI
│       │   ├── messages/            # Message queue & ACK-verified delivery log UI
│       │   ├── network/             # Topology canvas & relay telemetry UI
│       │   ├── settings/            # Node alias, permissions & hardware diagnostics
│       │   ├── navigation/          # 5-tab navigation graph & bottom bar
│       │   └── theme/               # Dark-first ANT-COM Material 3 palette & typography
│       ├── di/                      # Lightweight manual AppContainer
│       ├── AntComApplication.kt
│       └── MainActivity.kt
└── README.md
```

---

## Engineering Documentation

1. [Product Requirements Document](docs/PRD.md)
2. [System Architecture](docs/SYSTEM_ARCHITECTURE.md)
3. [System Flowcharts](docs/FLOWCHART.md)
4. [Technical Specification](docs/TECHNICAL_SPECIFICATION.md)
5. [Development Roadmap](docs/DEVELOPMENT_ROADMAP.md)

---

## Building the Project

### Prerequisites
- Android SDK (API 36 platform & build-tools, `ANDROID_HOME` configured)
- JDK 17+ (verified with JDK 24 & Gradle 9.3.1)
- Android Studio (latest stable supporting AGP 9.0+)

### Commands (PowerShell)

```powershell
# Run JVM unit tests
.\gradlew.bat :app:testDebugUnitTest

# Build Debug APK
.\gradlew.bat :app:assembleDebug
```

The debug APK is generated at:
`app/build/outputs/apk/debug/app-debug.apk`

