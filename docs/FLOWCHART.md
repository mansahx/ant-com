# ANT-COM — System Flowcharts

This document defines the operational flows for ANT-COM across application lifecycle, permission gating, BLE discovery/GATT exchange (Stage B), ACK-verified message delivery (Stage C/D), and future store-and-forward relaying (Stage E).

---

## 1. Application Startup & Hardware Readiness Flow (Stage A — Active)

```mermaid
flowchart TD
    Start([App Launch: MainActivity]) --> InitContainer[Initialize AppContainer\nLoad or Generate Persistent Node ID]
    InitContainer --> InspectHW[Inspect Real Device Hardware\nBLE Feature + Peripheral Advertising + BT Adapter]
    InspectHW --> CheckAPI{Android API >= 31?}
    CheckAPI -- Yes --> Check31[Check BLUETOOTH_SCAN,\nBLUETOOTH_ADVERTISE,\nBLUETOOTH_CONNECT]
    CheckAPI -- No --> CheckLegacy[Check ACCESS_FINE_LOCATION\n+ Legacy Manifest BT Permissions]
    Check31 --> PublishState[Emit BluetoothHardwareState\nto SystemStatusRepository StateFlow]
    CheckLegacy --> PublishState
    PublishState --> RenderUI[Render AntComApp Shell\n5-Tab Material 3 Navigation]
    RenderUI --> OnResume{Activity ON_RESUME\nor Permission Result?}
    OnResume -- Yes --> InspectHW
```

---

## 2. BLE Neighbor Discovery & GATT Session Flow (Stage B — Planned)

```mermaid
flowchart TD
    Trigger([User Enables Radio / Node Active]) --> Gate{BLE Supported &\nBT Enabled &\nPermissions Granted?}
    Gate -- No --> Block[Show Actionable Hardware/Permission Banner\nDo Not Start Scan or Advertise]
    Gate -- Yes --> DualRole[Start Dual-Role BLE Controller]

    DualRole --> Advertise[Start BLE Peripheral Advertising\nService UUID + Compact Node ID]
    DualRole --> Server[Open BluetoothGattServer\nRegister TX/RX/ACK Characteristics]
    DualRole --> Scan[Start BLE Scanner\nFilter by ANT-COM Service UUID]

    Scan --> PeerFound[Peer Advertisement Detected\nExtract Node ID + RSSI + Timestamp]
    PeerFound --> UpdatePeers[Upsert Peer in DeviceRepository\nConnectionState = DISCOVERED]
    UpdatePeers --> ConnectIntent{Message Queued or\nUser Initiates Link?}
    ConnectIntent -- Yes --> GattConnect[Connect BluetoothGatt Client\nRequest MTU Negotiation]
    GattConnect --> DiscoverSvc{ANT-COM Service\nDiscovered?}
    DiscoverSvc -- Yes --> Connected[State = CONNECTED\nReady for Stage C Packet Exchange]
    DiscoverSvc -- No --> Disconnect[Close GATT + Report Link Failure]
```

---

## 3. ACK-Verified Message Transmission Flow (Stage C & D — Planned)

```mermaid
flowchart TD
    Compose([Origin Node Creates Message]) --> PersistOutbox[Insert Message in Room DB\nStatus = QUEUED, TTL = Default]
    PersistOutbox --> Encode[Serialize Binary Frame\nHeader + MessageID + Src + Dst + TTL + Priority + Payload]
    Encode --> PeerCheck{Direct Link to\nDestination Active?}
    PeerCheck -- No --> HoldQueue[Retain in Pending Outbox\nAwait Neighbor / Stage E Relay]
    PeerCheck -- Yes --> WriteChar[Write Frame to Peer GATT RX Characteristic\nStatus = TRANSMITTING]
    WriteChar --> WriteOK{GATT Write Callback\nSuccess?}
    WriteOK -- No --> RetryOrFail[Increment Retry Counter\nStatus = FAILED if Retries Exhausted]
    WriteOK -- Yes --> WaitAck[Status = SENT_UNACKED\nStart ACK Timeout Timer]
    WaitAck --> AckRecv{Explicit ACK Frame\nMatching MessageID Received?}
    AckRecv -- Yes --> MarkAck[Update Room DB\nStatus = ACKNOWLEDGED\nRecord AckTimestamp]
    AckRecv -- Timeout --> RetryOrFail
```

---

## 4. Store-and-Forward Relay Decision Flow (Stage E — Future Architecture)

```mermaid
flowchart TD
    Incoming([Receive ANT-COM Frame via GATT]) --> Parse[Validate Protocol Version & Frame Integrity]
    Parse -- Invalid --> DropBad[Drop Malformed Frame + Log Metric]
    Parse -- Valid --> DupCheck{MessageID in\nSeen-Packet Cache?}
    DupCheck -- Yes --> DropDup[Drop Duplicate Frame]
    DupCheck -- No --> RecordSeen[Add MessageID to Seen Cache]
    RecordSeen --> DestCheck{DestinationID ==\nLocal NodeID?}
    DestCheck -- Yes --> DeliverLocal[Persist to Inbox\nTransmit Explicit ACK to Sender]
    DestCheck -- No --> TtlCheck{TTL > 1?}
    TtlCheck -- No --> DropTtl[Drop Expired Packet\nTTL Exhausted]
    TtlCheck -- Yes --> Decrement[Decrement TTL = TTL - 1\nStore in Relay Forwarding Queue]
    Decrement --> NeighborAvail{Eligible Unvisited\nNeighbor Connected?}
    NeighborAvail -- Yes --> Forward[Forward Frame to Neighbor\nAwait Hop Confirmation]
    NeighborAvail -- No --> StoreWait[Keep in Store-and-Forward Queue\nUntil Next Neighbor Discovery]
```

