package com.senmay.antcom.core.database

/**
 * Stage D Room Database contract constants.
 * Room runtime, entities, DAOs, and KSP processor are added in Stage D
 * to avoid unused persistence overhead during Stage A foundation setup.
 */
object DatabaseSchemaContract {
    const val DATABASE_NAME: String = "antcom_database"
    const val DATABASE_VERSION: Int = 1

    const val TABLE_PEERS: String = "peers"
    const val TABLE_MESSAGES: String = "messages"
    const val TABLE_SEEN_PACKETS: String = "seen_packets"
}

