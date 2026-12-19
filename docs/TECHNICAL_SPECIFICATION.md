# ANT-COM — Technical Specification

- **Application ID:** `com.senmay.antcom`
- **Version:** `0.1.0`
- **Minimum SDK:** API 26 (Android 8.0 Oreo)
- **Target / Compile SDK:** API 36 (Android 16)

---

## 1. Platform & Build Configuration

| Component | Specification |
| :--- | :--- |
| **Build System** | Gradle 9.3.1 (Kotlin DSL) + Version Catalog (`gradle/libs.versions.toml`) |
| **Android Gradle Plugin** | `9.0.1` (Built-in Kotlin support) |
| **Kotlin / Compose Compiler** | Kotlin `2.2.21` + `org.jetbrains.kotlin.plugin.compose` |
| **Jetpack Compose BOM** | `2026.02.00` (Material 3, UI, Foundation, Material Icons Extended) |
| **Navigation** | `androidx.navigation:navigation-compose` |
| **Lifecycle / ViewModel** | `androidx.lifecycle:lifecycle-runtime-compose`, `lifecycle-viewmodel-compose` |
| **Concurrency** | `kotlinx-coroutines-android` (`StateFlow`, structured concurrency) |
| **Persistence (Stage A)** | App-private `SharedPreferences` (local node ID & alias only) |
| **Persistence (Stage D — Planned)** | AndroidX Room + KSP (`room-runtime`, `room-ktx`, `room-compiler`) |

---

## 2. Android Permissions Strategy

ANT-COM implements strict Android API-level permission scoping to support API 26 through API 36:

| Android Version | Required Permissions | Purpose |
| :--- | :--- | :--- |
| **Android 8.0 – 11 (API 26–30)** | `BLUETOOTH` (`maxSdkVersion=30`), `BLUETOOTH_ADMIN` (`maxSdkVersion=30`), `ACCESS_FINE_LOCATION` (`maxSdkVersion=30`), `ACCESS_COARSE_LOCATION` (`maxSdkVersion=30`) | BLE scanning and peripheral discovery on pre-Android 12 stacks. |
| **Android 12+ (API 31+)** | `BLUETOOTH_SCAN` (`neverForLocation`), `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT` | Discovering ANT-COM peers, advertising local node presence, and establishing GATT links without requesting GPS location. |

Hardware feature declaration:
```xml
<uses-feature
    android:name="android.hardware.bluetooth_le"
    android:required="false" />
```

---

## 3. Local Node Identity Specification

- Every ANT-COM installation generates a persistent, cryptographically random node identifier on first launch via `SecureRandom` and stores it locally.
- **Format:** `ANT-XXXXXXXX` (8 uppercase hexadecimal characters, 32-bit compact display ID backed by a stable 64-bit / UUID identifier for future packet headers).
- **Alias:** User-editable human-readable label (default: `Node-<last4>`, max 24 characters) used solely for operator readability in field testing.

---

## 4. BLE GATT Service Specification (Stage B Blueprint)

Defined in `core/bluetooth/AntComBleConstants.kt`:

| Role | UUID | Properties |
| :--- | :--- | :--- |
| **ANT-COM Primary Service** | `7A9C0001-4E54-434F-4D30-53454E4D4159` | Advertised 128-bit Service UUID |
| **Node Metadata Characteristic** | `7A9C0002-4E54-434F-4D30-53454E4D4159` | `READ` — Node ID, alias, protocol version |
| **Packet Ingress (RX) Characteristic** | `7A9C0003-4E54-434F-4D30-53454E4D4159` | `WRITE`, `WRITE_NO_RESPONSE` — Incoming protocol frames |
| **Packet Egress / ACK (TX) Characteristic** | `7A9C0004-4E54-434F-4D30-53454E4D4159` | `NOTIFY`, `INDICATE` — Outgoing frames and explicit `ACK` packets |

- **MTU Strategy:** Request `MTU = 517` upon GATT connection; fall back to chunked fragmentation if negotiated MTU `< 247` bytes.

---

## 5. Communication Protocol Specification (Stage C Contract)

Defined in `core/protocol/`:

### Logical Packet Fields

| Field | Type | Size / Format | Description |
| :--- | :--- | :--- | :--- |
| `protocolVersion` | `Byte` | 1 byte | Wire format version (`0x01`) |
| `messageType` | `MessageType` | 1 byte | `DATA` (`0x01`), `ACK` (`0x02`), `BEACON` (`0x03`), `EMERGENCY` (`0x04`) |
| `priority` | `MessagePriority` | 1 byte | `LOW` (`0`), `NORMAL` (`1`), `HIGH` (`2`), `EMERGENCY` (`3`) |
| `ttl` | `Int` (unsigned byte) | 1 byte | Remaining hop count (`1..16`, default `1` for direct Stage C, configurable in Stage E) |
| `messageId` | `String` (UUID) | 16 bytes binary | Globally unique identifier for deduplication and ACK matching |
| `senderId` | `String` | 8–16 bytes | Originating ANT-COM Node ID |
| `destinationId` | `String` | 8–16 bytes | Target Node ID or `BROADCAST` sentinel |
| `timestampEpochMs` | `Long` | 8 bytes | Origin creation timestamp (UTC milliseconds) |
| `payloadLength` | `Int` | 2 bytes | UTF-8 payload byte count |
| `payload` | `ByteArray` | Variable | Message body (or acknowledged `messageId` for `ACK` packets) |

### Delivery State Machine

- `QUEUED`: Persisted locally; awaiting link availability.
- `TRANSMITTING`: Actively writing frame bytes over an open GATT session.
- `SENT_UNACKED`: GATT write succeeded locally, waiting for remote `ACK` frame.
- `ACKNOWLEDGED`: Valid `ACK` frame referencing `messageId` received from destination.
- `FAILED`: Exhausted retries or TTL expired without acknowledgment.

> **Invariant:** A message MUST NEVER transition to `ACKNOWLEDGED` solely because a local GATT write callback returned `GATT_SUCCESS`.

---

## 6. Local Database Schema Specification (Stage D Blueprint)

Planned Room database (`antcom_database`, version `1`) tables:

1. **`peers`**
   - `nodeId` (PK), `alias`, `macAddress` (nullable/ephemeral), `rssiDbm`, `connectionState`, `firstSeenEpochMs`, `lastSeenEpochMs`
2. **`messages`**
   - `messageId` (PK), `senderId`, `destinationId`, `messageType`, `priority`, `ttl`, `payloadText`, `deliveryStatus`, `direction` (`OUTBOUND` / `INBOUND` / `RELAY`), `createdAtEpochMs`, `acknowledgedAtEpochMs` (nullable), `retryCount`
3. **`seen_packets`** (Stage E)
   - `messageId` (PK), `firstSeenEpochMs`, `expiresAtEpochMs`

---

## 7. Design System Specification

| Token | Hex | Material 3 Role |
| :--- | :--- | :--- |
| Deep Black | `#080B12` | `background` |
| Dark Navy | `#111827` | `surface`, `surfaceContainer` |
| Elevated Navy | `#172033` | `surfaceContainerHigh` |
| Subtle Border | `#1F2D45` | `outlineVariant` |
| Electric Blue | `#168BFF` | `primary` |
| Cyan Accent | `#00D4FF` | `secondary` |
| Pure White | `#FFFFFF` | `onBackground`, `onSurface` |
| Muted Slate | `#9CA3AF` | `onSurfaceVariant` |
| Operational Green | `#10B981` | Positive telemetry / ACK verified |
| Standby Amber | `#F59E0B` | Permission / stage standby warning |
| Alert Red | `#EF4444` | Hardware error / delivery failure |

