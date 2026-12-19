# ANT-COM — Product Requirements Document (PRD)

- **Product:** ANT-COM (Adaptive Network Communication)
- **Application ID:** `com.senmay.antcom`
- **Version:** `0.1.0`
- **Author / Developer:** Ibramansah
- **Status:** Stage A Baseline Approved

---

## 1. Executive Summary

Natural disasters, infrastructure failures, and remote field operations frequently disable cellular towers and internet backbones. **ANT-COM** is an Android-based wireless network research prototype engineered to investigate infrastructure-free, smartphone-to-smartphone communication using **Bluetooth Low Energy (BLE)**.

Rather than acting as a conventional internet messaging app, ANT-COM provides an observable, instrumented engineering platform to study:
1. Decentralized peer discovery over BLE advertising and scanning.
2. Direct point-to-point GATT message exchange with explicit receiver acknowledgment (`ACK`).
3. Persistent local queuing for intermittent connectivity (`store-and-forward`).
4. Future cooperative multi-hop relaying inspired by distributed swarm intelligence.

---

## 2. Problem Statement

Conventional mobile communication relies on centralized infrastructure (cell towers, ISP routing, cloud servers). When infrastructure collapses:
- Smartphones remain powered and possess short-range radios (BLE), yet cannot exchange emergency messages.
- Existing research prototypes often lack clean architectural separation, hide transport failure states, or falsely simulate delivery.

ANT-COM addresses this by building a rigorously structured, transparent Android client where every hardware state, permission, link, and delivery status reflects ground truth.

---

## 3. Target Users & Research Use Cases

| Persona | Primary Need |
| :--- | :--- |
| **Wireless Network Researcher** | Inspect real BLE hardware capability, neighbor visibility, link state, packet TTL/priority fields, and verified ACK delivery metrics. |
| **Emergency Response Prototype Tester** | Exchange short emergency text/status payloads between nearby Android handsets with zero internet or cellular SIM access. |
| **Android Systems Engineer** | Extend protocol serialization, Room persistence, and relay forwarding engines incrementally without coupling UI to BLE callbacks. |

---

## 4. Scope & Phased Functional Requirements

### Stage A — Application Foundation (Current Release: v0.1.0)
- **FR-A1:** Initialize Gradle Kotlin DSL Android project (`minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`).
- **FR-A2:** Declare Android 8.0–11 and Android 12+ scoped BLE permissions in `AndroidManifest.xml` without breaking installation on non-BLE emulators.
- **FR-A3:** Implement dark-first Material 3 design system (`#080B12` Deep Black, `#111827` Dark Navy, `#168BFF` Electric Blue, `#00D4FF` Cyan, `#FFFFFF` White, `#9CA3AF` Secondary Text).
- **FR-A4:** Provide 5 primary navigation destinations: **Dashboard**, **Devices**, **Messages**, **Network**, and **Settings**.
- **FR-A5:** Display real Android device hardware capability (BLE support, peripheral advertising support, Bluetooth adapter state, OS API level, runtime permission status) and a persistent local Node ID.
- **FR-A6:** Establish clean MVVM, Repository, Domain, and Core module boundaries for Stages B–E.

### Stage B — Bluetooth Low Energy Foundation (Next)
- **FR-B1:** Real BLE advertising with ANT-COM custom Service UUID and local Node ID metadata.
- **FR-B2:** Real BLE scanning filtering for ANT-COM peers with RSSI signal strength and last-seen timestamps.
- **FR-B3:** GATT Server and GATT Client lifecycle management for bidirectional characteristic exchange.
- **FR-B4:** Accurate real-time connection state reporting (`Disconnected`, `Connecting`, `Connected`, `Error`).

### Stage C — Communication Protocol
- **FR-C1:** Deterministic binary/framed packet encoding containing: `messageId`, `senderId`, `destinationId`, `timestamp`, `messageType`, `payload`, `ttl`, `priority`, and checksum/version metadata.
- **FR-C2:** Explicit `ACK` frame returned by destination node upon payload receipt and verification.
- **FR-C3:** Delivery state machine (`QUEUED` -> `TRANSMITTING` -> `SENT_UNACKED` -> `ACKNOWLEDGED` | `FAILED`).

### Stage D — Local Persistence (Room Database)
- **FR-D1:** Persist discovered peer metadata (`PeerEntity`).
- **FR-D2:** Persist message history, pending outbox queue, and delivery audit timestamps (`MessageEntity`).
- **FR-D3:** Survive process death and offline intervals cleanly via reactive Room `Flow` queries.

### Stage E — Relay Foundation
- **FR-E1:** Duplicate packet suppression cache keyed by `messageId`.
- **FR-E2:** TTL decrement and drop rule (`ttl == 0`).
- **FR-E3:** Store-and-forward queue triggering on newly encountered neighbors.

---

## 5. Non-Functional Requirements & Guardrails

1. **Zero Fabrication Policy:** Production code must never emit fake Bluetooth devices, simulated GATT connections, or synthetic `ACKNOWLEDGED` states.
2. **Offline-First Operation:** Zero runtime internet permission required; all core operations must run in airplane mode with Bluetooth enabled.
3. **Lifecycle Safety:** Permissions and Bluetooth state must refresh accurately across Android activity lifecycle transitions.
4. **Explicit Research Scope Boundary:** Q-Learning and adaptive swarm routing algorithms are strictly deferred until Stages A–E are validated on physical Android devices.
5. **Minimal Dependencies:** Avoid speculative libraries; add dependencies only at the stage where they are actively required.

---

## 6. Out of Scope (v0.1.0)

- End-to-end cryptographic key exchange (planned post-Stage E).
- Voice/media streaming over BLE.
- Wi-Fi Direct / LoRa / Mesh hardware bridges.
- Q-Learning or reinforcement-based adaptive routing.
- Cloud sync or centralized user accounts.

