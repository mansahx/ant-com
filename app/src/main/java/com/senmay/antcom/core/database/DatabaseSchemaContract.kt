package com.senmay.antcom.core.database

/**
 * Room Database schema constants for ANT-COM (Stages D & E).
 */
object DatabaseSchemaContract {
    const val DATABASE_NAME: String = "antcom_database"
    const val DATABASE_VERSION: Int = 2

    const val TABLE_PEERS: String = "peers"
    const val TABLE_MESSAGES: String = "messages"
    const val TABLE_SEEN_PACKETS: String = "seen_packets"
    const val TABLE_RELAY_QUEUE: String = "relay_queue"

    /** Default retention window for seen-packet deduplication entries (24 hours). */
    const val SEEN_PACKET_RETENTION_MS: Long = 24L * 60L * 60L * 1000L

    /** Default store-and-forward retention window for queued relay frames (1 hour). */
    const val RELAY_PACKET_RETENTION_MS: Long = 60L * 60L * 1000L

    /** Maximum bounded store-and-forward queue capacity to prevent storage exhaustion. */
    const val MAX_RELAY_QUEUE_SIZE: Int = 100
}
