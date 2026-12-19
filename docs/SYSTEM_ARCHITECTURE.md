# ANT-COM — System Architecture

- **Application ID:** `com.senmay.antcom`
- **Version:** `0.1.0`
- **Architecture Style:** Layered Clean Architecture + MVVM + Repository Pattern

---

## 1. Architectural Principles

1. **Strict Separation of Concerns:** Jetpack Compose screens observe immutable `StateFlow` UI models from `ViewModel`s. UI code never accesses Android `BluetoothAdapter`, `BluetoothGatt`, or raw storage directly.
2. **Unidirectional Data Flow (UDF):** User intents flow downward into ViewModels and Use Cases; real device state and repository streams flow upward as reactive Kotlin `Flow`s.
3. **Hardware-Truth Instrumentation:** Every state exposed to the UI must trace back to real OS APIs (`PackageManager`, `BluetoothManager`, `ContextCompat.checkSelfPermission`, `SharedPreferences`, and later Room / BLE GATT).
4. **Incremental Evolvability:** Interfaces in `domain/repository` and contracts in `core/bluetooth`, `core/protocol`, and `core/database` allow Stages B–E to plug in without rewriting the Presentation layer.

---

## 2. High-Level Layered Diagram

```mermaid
flowchart TD
    subgraph UI["Presentation Layer (Jetpack Compose)"]
        Nav["AntComNavHost (5 Destinations)"]
        Dash["DashboardScreen + DashboardViewModel"]
        Dev["DevicesScreen + DevicesViewModel"]
        Msg["MessagesScreen + MessagesViewModel"]
        Net["NetworkScreen + NetworkViewModel"]
        Set["SettingsScreen + SettingsViewModel"]
        Comp["Reusable Components + AntComTheme"]
    end

    subgraph Domain["Domain Layer"]
        UC["Use Cases\n(ObserveSystemStatus, ObservePeers,\nObserveMessages, ObserveNetworkTelemetry,\nUpdateNodeAlias)"]
        DM["Domain Models\n(NodeIdentity, BluetoothHardwareState,\nPeerDevice, AntMessage, NetworkTelemetry)"]
        RI["Repository Interfaces"]
    end

    subgraph Data["Data Layer"]
        RepoImpl["Repository Implementations\n(SystemStatus, Device, Message,\nNetwork, Settings)"]
        Prefs["LocalPreferencesDataSource"]
    end

    subgraph Core["Core Layer"]
        BleCore["core/bluetooth\n(BleCapabilityInspector,\nBlePermissionManager,\nAntComBleConstants,\nBleTransportContract)"]
        ProtoCore["core/protocol\n(PacketHeader, MessageType,\nMessagePriority, DeliveryStatus)"]
        DbCore["core/database\n(DatabaseSchemaContract — Stage D)"]
        CommonCore["core/common\n(NodeIdGenerator, TimeProvider, AppResult)"]
    end

    Nav --> Dash & Dev & Msg & Net & Set
    Dash & Dev & Msg & Net & Set --> Comp
    Dash & Dev & Msg & Net & Set --> UC
    UC --> RI
    UC --> DM
    RepoImpl -. implements .-> RI
    RepoImpl --> Prefs
    RepoImpl --> BleCore
    RepoImpl --> ProtoCore
    RepoImpl --> CommonCore
```

---

## 3. Package Responsibilities

| Package | Responsibility |
| :--- | :--- |
| `com.senmay.antcom.core.bluetooth` | Android BLE capability detection, API-level-aware runtime permission inspection, ANT-COM GATT Service/Characteristic UUID definitions, and Stage B transport contract interfaces. |
| `com.senmay.antcom.core.protocol` | Canonical protocol constants, `MessageType`, `MessagePriority`, `DeliveryStatus`, and `PacketHeader` specification for Stage C wire framing. |
| `com.senmay.antcom.core.database` | Schema version constants and entity contract documentation preparing Stage D Room integration. |
| `com.senmay.antcom.core.common` | Deterministic local node ID generator (`ANT-XXXXXXXX`), clock abstraction (`TimeProvider`), and generic `AppResult` wrapper. |
| `com.senmay.antcom.data.local` | App-private `SharedPreferences` persistence for local node ID and editable node alias. |
| `com.senmay.antcom.data.repository` | Concrete repository implementations exposing reactive `StateFlow`s backed by real system inspection (and honest empty collections until Stage B–D). |
| `com.senmay.antcom.domain.*` | Framework-agnostic entities, repository abstractions, and focused use cases. |
| `com.senmay.antcom.presentation.*` | Material 3 theme, reusable tactical dashboard components, navigation graph, and five feature modules (`dashboard`, `devices`, `messages`, `network`, `settings`). |
| `com.senmay.antcom.di` | Lightweight manual `AppContainer` instantiated in `AntComApplication`, avoiding annotation-processing overhead in Stage A while preserving full constructor injection and testability. |

---

## 4. Key Architectural Decisions (ADR Summary)

### ADR-001: Manual Dependency Injection (`AppContainer`) in Stage A
- **Decision:** Use an explicit `AppContainer` wired in `AntComApplication` with a typed `ViewModelProvider.Factory`.
- **Rationale:** Keeps build times fast, avoids Hilt/KSP complexity before Room (Stage D) is introduced, and makes every repository and ViewModel trivially unit-testable with fake/stub implementations in tests only.

### ADR-002: `android.hardware.bluetooth_le` Marked `required="false"`
- **Decision:** Declare `<uses-feature android:name="android.hardware.bluetooth_le" android:required="false" />`.
- **Rationale:** Allows installation on Android emulators and test devices without BLE hardware so the Dashboard and Settings diagnostic panels can visibly detect and report `BLE Unsupported` rather than failing at install time.

### ADR-003: AGP 9.0 Built-in Kotlin + Gradle 9.3.1
- **Decision:** Standardize on AGP 9.0.1 with built-in Kotlin support (`org.jetbrains.kotlin.plugin.compose` for Compose) and Gradle 9.3.1.
- **Rationale:** Aligns with current stable Android tooling, supports JDK 17–24 cleanly, and avoids deprecated legacy AGP DSL APIs.

### ADR-004: Honest Empty State Over Mocked BLE Peers
- **Decision:** `DeviceRepositoryImpl`, `MessageRepositoryImpl`, and `NetworkRepositoryImpl` emit empty peer/message sets and `Standby` relay telemetry until Stage B/C/D/E are implemented.
- **Rationale:** Enforces scientific rigor and prevents misleading test results where UI artifacts are mistaken for real RF links.

---

## 5. Threading & Lifecycle Model

- **Main Thread:** Exclusively Compose rendering and lightweight UI state collection (`collectAsStateWithLifecycle`).
- **State Refresh:** `MainActivity` observes `Lifecycle.Event.ON_RESUME` and invokes `systemStatusRepository.refresh()` so Bluetooth toggles in Android Quick Settings or permission grants in System Settings immediately reflect across all screens.
- **Background I/O (Stages B–E):** BLE GATT callbacks, Room queries, and packet serialization will execute on dedicated coroutine dispatchers (`Dispatchers.IO` / serialized actor scope) managed by a future Android Foreground Service in Stage B.

