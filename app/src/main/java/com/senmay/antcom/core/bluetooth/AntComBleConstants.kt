package com.senmay.antcom.core.bluetooth

import java.util.UUID

/**
 * Canonical Bluetooth Low Energy (BLE) GATT and Advertising identifiers for ANT-COM nodes.
 */
object AntComBleConstants {
    /** Primary advertised 128-bit ANT-COM Service UUID. */
    val SERVICE_UUID: UUID = UUID.fromString("7A9C0001-4E54-434F-4D30-53454E4D4159")

    /**
     * Compact 16-bit Service Data UUID carried inside BLE Scan Response packets so the
     * primary advertisement stays well under the 31-byte legacy BLE limit while still
     * broadcasting the local ANT-COM Node ID and truncated alias.
     */
    val SCAN_RESPONSE_SERVICE_DATA_UUID: UUID =
        UUID.fromString("0000AC01-0000-1000-8000-00805F9B34FB")

    /** READ characteristic exposing local Node ID, alias, protocol version, and app version. */
    val NODE_METADATA_CHARACTERISTIC_UUID: UUID =
        UUID.fromString("7A9C0002-4E54-434F-4D30-53454E4D4159")

    /** WRITE / WRITE_NO_RESPONSE characteristic for incoming Stage C protocol frames. */
    val PACKET_INGRESS_RX_CHARACTERISTIC_UUID: UUID =
        UUID.fromString("7A9C0003-4E54-434F-4D30-53454E4D4159")

    /** NOTIFY / INDICATE characteristic for outgoing frames and explicit ACK packets. */
    val PACKET_EGRESS_TX_CHARACTERISTIC_UUID: UUID =
        UUID.fromString("7A9C0004-4E54-434F-4D30-53454E4D4159")

    /** Standard Bluetooth SIG Client Characteristic Configuration Descriptor (CCCD). */
    val CCCD_DESCRIPTOR_UUID: UUID =
        UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

    /** Preferred GATT MTU negotiation request size in bytes. */
    const val PREFERRED_MTU_BYTES: Int = 517

    /** Minimum BLE ATT default payload ceiling prior to MTU negotiation. */
    const val DEFAULT_MTU_BYTES: Int = 23

    /** Stale unconnected peer expiration window during active scanning. */
    const val PEER_STALE_TIMEOUT_MS: Long = 30_000L

    /** Interval between periodic stale-peer sweeps. */
    const val PEER_SWEEP_INTERVAL_MS: Long = 5_000L

    /** Maximum UTF-8 alias bytes embedded in scan response service data. */
    const val MAX_ADV_ALIAS_BYTES: Int = 16
}
