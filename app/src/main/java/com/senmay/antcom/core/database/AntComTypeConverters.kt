package com.senmay.antcom.core.database

import androidx.room.TypeConverter
import com.senmay.antcom.core.protocol.DeliveryStatus
import com.senmay.antcom.core.protocol.MessagePriority
import com.senmay.antcom.core.protocol.MessageType
import com.senmay.antcom.domain.model.MessageDirection

class AntComTypeConverters {

    @TypeConverter
    fun fromMessageType(value: MessageType): String = value.name

    @TypeConverter
    fun toMessageType(value: String): MessageType =
        runCatching { MessageType.valueOf(value) }.getOrDefault(MessageType.DATA)

    @TypeConverter
    fun fromMessagePriority(value: MessagePriority): String = value.name

    @TypeConverter
    fun toMessagePriority(value: String): MessagePriority =
        runCatching { MessagePriority.valueOf(value) }.getOrDefault(MessagePriority.NORMAL)

    @TypeConverter
    fun fromDeliveryStatus(value: DeliveryStatus): String = value.name

    @TypeConverter
    fun toDeliveryStatus(value: String): DeliveryStatus =
        runCatching { DeliveryStatus.valueOf(value) }.getOrDefault(DeliveryStatus.QUEUED)

    @TypeConverter
    fun fromMessageDirection(value: MessageDirection): String = value.name

    @TypeConverter
    fun toMessageDirection(value: String): MessageDirection =
        runCatching { MessageDirection.valueOf(value) }.getOrDefault(MessageDirection.OUTBOUND)
}

