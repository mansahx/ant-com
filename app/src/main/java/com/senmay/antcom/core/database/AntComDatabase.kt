package com.senmay.antcom.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.senmay.antcom.core.database.dao.MessageDao
import com.senmay.antcom.core.database.dao.PeerDao
import com.senmay.antcom.core.database.dao.RelayPacketDao
import com.senmay.antcom.core.database.dao.SeenPacketDao
import com.senmay.antcom.core.database.entity.MessageEntity
import com.senmay.antcom.core.database.entity.PeerEntity
import com.senmay.antcom.core.database.entity.RelayPacketEntity
import com.senmay.antcom.core.database.entity.SeenPacketEntity

@Database(
    entities = [
        PeerEntity::class,
        MessageEntity::class,
        SeenPacketEntity::class,
        RelayPacketEntity::class
    ],
    version = DatabaseSchemaContract.DATABASE_VERSION,
    exportSchema = false
)
@TypeConverters(AntComTypeConverters::class)
abstract class AntComDatabase : RoomDatabase() {
    abstract fun peerDao(): PeerDao
    abstract fun messageDao(): MessageDao
    abstract fun seenPacketDao(): SeenPacketDao
    abstract fun relayPacketDao(): RelayPacketDao

    companion object {
        @Volatile
        private var instance: AntComDatabase? = null

        /**
         * Preserves existing Stage D (`v1`) peers, messages, and seen_packets tables while
         * adding the Stage E `relay_queue` store-and-forward table.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `relay_queue` (
                        `messageId` TEXT NOT NULL,
                        `senderId` TEXT NOT NULL,
                        `destinationId` TEXT NOT NULL,
                        `messageType` TEXT NOT NULL,
                        `priority` TEXT NOT NULL,
                        `remainingTtl` INTEGER NOT NULL,
                        `wireBytes` BLOB NOT NULL,
                        `receivedFromNodeId` TEXT NOT NULL,
                        `forwardedToNodeIdsCsv` TEXT NOT NULL,
                        `enqueuedAtEpochMs` INTEGER NOT NULL,
                        `expiresAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`messageId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_relay_queue_destinationId` ON `relay_queue` (`destinationId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_relay_queue_expiresAtEpochMs` ON `relay_queue` (`expiresAtEpochMs`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_relay_queue_enqueuedAtEpochMs` ON `relay_queue` (`enqueuedAtEpochMs`)"
                )
            }
        }

        fun getInstance(context: Context): AntComDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AntComDatabase::class.java,
                    DatabaseSchemaContract.DATABASE_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
