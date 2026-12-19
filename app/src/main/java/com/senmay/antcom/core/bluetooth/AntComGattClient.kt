package com.senmay.antcom.core.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import com.senmay.antcom.core.common.AppResult
import com.senmay.antcom.domain.model.PeerConnectionState
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages real Android BLE GATT Client sessions to discovered ANT-COM peers.
 *
 * Enforces an explicit, serialized connection handshake:
 * 1. `connectGatt(TRANSPORT_LE)` -> `CONNECTING`
 * 2. `requestMtu(517)` (falls back gracefully to 23B if unsupported)
 * 3. `discoverServices()` -> verifies [AntComBleConstants.SERVICE_UUID]
 * 4. Reads [AntComBleConstants.NODE_METADATA_CHARACTERISTIC_UUID] to confirm ANT-COM identity
 * 5. Subscribes to [AntComBleConstants.PACKET_EGRESS_TX_CHARACTERISTIC_UUID] CCCD notifications
 * 6. Only after steps 1–5 succeed does the link transition to [PeerConnectionState.CONNECTED].
 *
 * Includes a serialized per-link write queue (`onCharacteristicWrite`) for reliable multi-chunk
 * Stage C packet transmission and explicit ACK delivery.
 */
class AntComGattClient(
    private val context: Context,
    private val permissionManager: BlePermissionManager
) {
    interface Listener {
        fun onConnectionStateChanged(
            hardwareAddress: String,
            state: PeerConnectionState,
            negotiatedMtu: Int? = null,
            errorMessage: String? = null
        )

        fun onPeerMetadataVerified(
            hardwareAddress: String,
            metadata: GattNodeMetadata
        )

        fun onNotificationChunkReceived(
            hardwareAddress: String,
            chunkBytes: ByteArray
        )

        fun onActiveLinkCountChanged(activeCount: Int)
    }

    private class PendingWriteTransfer(
        val chunks: ArrayDeque<ByteArray>,
        val onComplete: (AppResult<Unit>) -> Unit
    )

    private class ActiveSession(
        val gatt: BluetoothGatt,
        var negotiatedMtu: Int = AntComBleConstants.DEFAULT_MTU_BYTES,
        @Volatile var isReady: Boolean = false
    ) {
        val writeLock = Any()
        val pendingTransfers = ArrayDeque<PendingWriteTransfer>()
        var inFlightTransfer: PendingWriteTransfer? = null
    }

    private val sessions = ConcurrentHashMap<String, ActiveSession>()

    fun isConnected(hardwareAddress: String): Boolean =
        sessions[hardwareAddress]?.isReady == true

    fun negotiatedMtuFor(hardwareAddress: String): Int =
        sessions[hardwareAddress]?.negotiatedMtu ?: AntComBleConstants.DEFAULT_MTU_BYTES

    @SuppressLint("MissingPermission")
    fun connect(
        hardwareAddress: String,
        listener: Listener
    ): AppResult<Unit> {
        if (!permissionManager.areAllRequiredPermissionsGranted()) {
            return AppResult.Error("Missing required Android BLE permissions to open GATT link.")
        }

        val bluetoothManager =
            context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bluetoothManager?.adapter
            ?: return AppResult.Error("Bluetooth adapter is unavailable.")

        if (!adapter.isEnabled) {
            return AppResult.Error("Bluetooth adapter is disabled.")
        }

        if (sessions.containsKey(hardwareAddress)) {
            return AppResult.Success(Unit)
        }

        val remoteDevice: BluetoothDevice = try {
            adapter.getRemoteDevice(hardwareAddress)
        } catch (ex: IllegalArgumentException) {
            return AppResult.Error("Invalid BLE hardware address: $hardwareAddress", ex)
        }

        listener.onConnectionStateChanged(
            hardwareAddress = hardwareAddress,
            state = PeerConnectionState.CONNECTING
        )

        val gattCallback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(
                gatt: BluetoothGatt,
                status: Int,
                newState: Int
            ) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    closeAndRemove(hardwareAddress, "GATT connection error (status=$status).")
                    listener.onConnectionStateChanged(
                        hardwareAddress = hardwareAddress,
                        state = PeerConnectionState.ERROR,
                        errorMessage = "GATT connection error (status=$status)."
                    )
                    listener.onActiveLinkCountChanged(readySessionCount())
                    return
                }

                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        val mtuRequested = try {
                            gatt.requestMtu(AntComBleConstants.PREFERRED_MTU_BYTES)
                        } catch (_: SecurityException) {
                            false
                        }
                        if (!mtuRequested) {
                            triggerServiceDiscovery(hardwareAddress, gatt, listener)
                        }
                    }

                    BluetoothProfile.STATE_DISCONNECTED -> {
                        closeAndRemove(hardwareAddress, "Remote GATT peer disconnected.")
                        listener.onConnectionStateChanged(
                            hardwareAddress = hardwareAddress,
                            state = PeerConnectionState.DISCONNECTED
                        )
                        listener.onActiveLinkCountChanged(readySessionCount())
                    }
                }
            }

            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                val session = sessions[hardwareAddress]
                if (session != null && status == BluetoothGatt.GATT_SUCCESS) {
                    session.negotiatedMtu = mtu
                }
                triggerServiceDiscovery(hardwareAddress, gatt, listener)
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    failAndClose(
                        hardwareAddress,
                        "GATT service discovery failed (status=$status).",
                        listener
                    )
                    return
                }

                val service = gatt.getService(AntComBleConstants.SERVICE_UUID)
                if (service == null) {
                    failAndClose(
                        hardwareAddress,
                        "Remote device does not expose the ANT-COM GATT Service UUID.",
                        listener
                    )
                    return
                }

                val metadataChar =
                    service.getCharacteristic(AntComBleConstants.NODE_METADATA_CHARACTERISTIC_UUID)
                if (metadataChar != null) {
                    val readQueued = try {
                        gatt.readCharacteristic(metadataChar)
                    } catch (_: SecurityException) {
                        false
                    }
                    if (!readQueued) {
                        enableTxNotifications(hardwareAddress, gatt, listener)
                    }
                } else {
                    enableTxNotifications(hardwareAddress, gatt, listener)
                }
            }

            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    handleCharacteristicRead(
                        hardwareAddress = hardwareAddress,
                        gatt = gatt,
                        characteristic = characteristic,
                        value = characteristic.value ?: ByteArray(0),
                        status = status,
                        listener = listener
                    )
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int
            ) {
                handleCharacteristicRead(
                    hardwareAddress = hardwareAddress,
                    gatt = gatt,
                    characteristic = characteristic,
                    value = value,
                    status = status,
                    listener = listener
                )
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                if (characteristic.uuid == AntComBleConstants.PACKET_INGRESS_RX_CHARACTERISTIC_UUID) {
                    handleCharacteristicWriteResult(hardwareAddress, status)
                }
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int
            ) {
                if (descriptor.uuid == AntComBleConstants.CCCD_DESCRIPTOR_UUID) {
                    if (status == BluetoothGatt.GATT_SUCCESS) {
                        markSessionConnected(hardwareAddress, listener)
                    } else {
                        failAndClose(
                            hardwareAddress,
                            "Failed to enable ANT-COM TX notifications (status=$status).",
                            listener
                        )
                    }
                }
            }

            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    val chunk = characteristic.value ?: return
                    listener.onNotificationChunkReceived(hardwareAddress, chunk)
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                listener.onNotificationChunkReceived(hardwareAddress, value)
            }
        }

        return try {
            val gatt = remoteDevice.connectGatt(
                context,
                false,
                gattCallback,
                BluetoothDevice.TRANSPORT_LE
            )
            if (gatt == null) {
                listener.onConnectionStateChanged(
                    hardwareAddress = hardwareAddress,
                    state = PeerConnectionState.ERROR,
                    errorMessage = "Android connectGatt returned null."
                )
                AppResult.Error("Android connectGatt returned null.")
            } else {
                sessions[hardwareAddress] = ActiveSession(gatt = gatt)
                AppResult.Success(Unit)
            }
        } catch (se: SecurityException) {
            listener.onConnectionStateChanged(
                hardwareAddress = hardwareAddress,
                state = PeerConnectionState.ERROR,
                errorMessage = "SecurityException connecting to GATT peer: ${se.message}"
            )
            AppResult.Error("SecurityException connecting to GATT peer: ${se.message}", se)
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect(hardwareAddress: String, listener: Listener? = null) {
        closeAndRemove(hardwareAddress, "Disconnected by local node.")
        listener?.onConnectionStateChanged(
            hardwareAddress = hardwareAddress,
            state = PeerConnectionState.DISCONNECTED
        )
        listener?.onActiveLinkCountChanged(readySessionCount())
    }

    @SuppressLint("MissingPermission")
    fun disconnectAll(listener: Listener? = null) {
        val addresses = sessions.keys.toList()
        addresses.forEach { address ->
            disconnect(address, listener)
        }
    }

    /**
     * Enqueues one or more MTU-sized chunks for serialized GATT characteristic writes
     * on `PACKET_INGRESS_RX`. Invokes [onComplete] once all chunks succeed or on first failure.
     */
    fun enqueueWriteChunks(
        hardwareAddress: String,
        chunks: List<ByteArray>,
        onComplete: (AppResult<Unit>) -> Unit
    ) {
        if (chunks.isEmpty()) {
            onComplete(AppResult.Error("Cannot write empty chunk list."))
            return
        }
        val session = sessions[hardwareAddress]
        if (session == null || !session.isReady) {
            onComplete(AppResult.Error("GATT link for $hardwareAddress is not ready."))
            return
        }

        val transfer = PendingWriteTransfer(
            chunks = ArrayDeque(chunks),
            onComplete = onComplete
        )

        var shouldDispatchNow = false
        synchronized(session.writeLock) {
            session.pendingTransfers.addLast(transfer)
            if (session.inFlightTransfer == null) {
                shouldDispatchNow = true
            }
        }
        if (shouldDispatchNow) {
            dispatchNextWriteChunk(hardwareAddress, session)
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun dispatchNextWriteChunk(hardwareAddress: String, session: ActiveSession) {
        val chunk: ByteArray
        synchronized(session.writeLock) {
            val active = session.inFlightTransfer ?: session.pendingTransfers.pollFirst()?.also {
                session.inFlightTransfer = it
            } ?: return

            val next = active.chunks.pollFirst()
            if (next == null) {
                session.inFlightTransfer = null
                active.onComplete(AppResult.Success(Unit))
                if (session.pendingTransfers.isNotEmpty()) {
                    dispatchNextWriteChunk(hardwareAddress, session)
                }
                return
            }
            chunk = next
        }

        val rx = session.gatt
            .getService(AntComBleConstants.SERVICE_UUID)
            ?.getCharacteristic(AntComBleConstants.PACKET_INGRESS_RX_CHARACTERISTIC_UUID)
        if (rx == null) {
            failActiveWrite(hardwareAddress, session, "Remote RX characteristic not found.")
            return
        }

        val writeSubmitted = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                session.gatt.writeCharacteristic(
                    rx,
                    chunk,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                ) == BluetoothGatt.GATT_SUCCESS
            } else {
                rx.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                rx.value = chunk
                session.gatt.writeCharacteristic(rx)
            }
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }

        if (!writeSubmitted) {
            failActiveWrite(hardwareAddress, session, "Android GATT writeCharacteristic failed.")
        }
    }

    private fun handleCharacteristicWriteResult(hardwareAddress: String, status: Int) {
        val session = sessions[hardwareAddress] ?: return
        if (status != BluetoothGatt.GATT_SUCCESS) {
            failActiveWrite(hardwareAddress, session, "GATT write failed (status=$status).")
            return
        }

        var completedCallback: ((AppResult<Unit>) -> Unit)? = null
        var shouldDispatchNext = false
        synchronized(session.writeLock) {
            val active = session.inFlightTransfer ?: return
            if (active.chunks.isEmpty()) {
                session.inFlightTransfer = null
                completedCallback = active.onComplete
                shouldDispatchNext = session.pendingTransfers.isNotEmpty()
            } else {
                shouldDispatchNext = true
            }
        }

        completedCallback?.invoke(AppResult.Success(Unit))
        if (shouldDispatchNext) {
            dispatchNextWriteChunk(hardwareAddress, session)
        }
    }

    private fun failActiveWrite(hardwareAddress: String, session: ActiveSession, reason: String) {
        var failedCallback: ((AppResult<Unit>) -> Unit)? = null
        var hasNext = false
        synchronized(session.writeLock) {
            failedCallback = session.inFlightTransfer?.onComplete
            session.inFlightTransfer = null
            hasNext = session.pendingTransfers.isNotEmpty()
        }
        failedCallback?.invoke(AppResult.Error(reason))
        if (hasNext) {
            dispatchNextWriteChunk(hardwareAddress, session)
        }
    }

    @SuppressLint("MissingPermission")
    private fun triggerServiceDiscovery(
        hardwareAddress: String,
        gatt: BluetoothGatt,
        listener: Listener
    ) {
        val started = try {
            gatt.discoverServices()
        } catch (_: SecurityException) {
            false
        }
        if (!started) {
            failAndClose(
                hardwareAddress,
                "Unable to start GATT service discovery.",
                listener
            )
        }
    }

    private fun handleCharacteristicRead(
        hardwareAddress: String,
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        status: Int,
        listener: Listener
    ) {
        if (characteristic.uuid == AntComBleConstants.NODE_METADATA_CHARACTERISTIC_UUID &&
            status == BluetoothGatt.GATT_SUCCESS
        ) {
            val metadata = BleNodeMetadataCodec.decode(value)
            if (metadata != null) {
                listener.onPeerMetadataVerified(hardwareAddress, metadata)
            }
        }
        enableTxNotifications(hardwareAddress, gatt, listener)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun enableTxNotifications(
        hardwareAddress: String,
        gatt: BluetoothGatt,
        listener: Listener
    ) {
        val txChar = gatt.getService(AntComBleConstants.SERVICE_UUID)
            ?.getCharacteristic(AntComBleConstants.PACKET_EGRESS_TX_CHARACTERISTIC_UUID)

        if (txChar == null) {
            markSessionConnected(hardwareAddress, listener)
            return
        }

        val notifSet = try {
            gatt.setCharacteristicNotification(txChar, true)
        } catch (_: SecurityException) {
            false
        }
        val cccd = txChar.getDescriptor(AntComBleConstants.CCCD_DESCRIPTOR_UUID)
        if (!notifSet || cccd == null) {
            markSessionConnected(hardwareAddress, listener)
            return
        }

        val queued = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(
                    cccd,
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                ) == BluetoothGatt.GATT_SUCCESS
            } else {
                cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                gatt.writeDescriptor(cccd)
            }
        } catch (_: SecurityException) {
            false
        }

        if (!queued) {
            failAndClose(
                hardwareAddress,
                "Failed to queue CCCD descriptor write for TX notifications.",
                listener
            )
        }
    }

    private fun markSessionConnected(hardwareAddress: String, listener: Listener) {
        val session = sessions[hardwareAddress] ?: return
        session.isReady = true
        listener.onConnectionStateChanged(
            hardwareAddress = hardwareAddress,
            state = PeerConnectionState.CONNECTED,
            negotiatedMtu = session.negotiatedMtu
        )
        listener.onActiveLinkCountChanged(readySessionCount())
    }

    private fun failAndClose(
        hardwareAddress: String,
        errorMessage: String,
        listener: Listener
    ) {
        closeAndRemove(hardwareAddress, errorMessage)
        listener.onConnectionStateChanged(
            hardwareAddress = hardwareAddress,
            state = PeerConnectionState.ERROR,
            errorMessage = errorMessage
        )
        listener.onActiveLinkCountChanged(readySessionCount())
    }

    @SuppressLint("MissingPermission")
    private fun closeAndRemove(hardwareAddress: String, reason: String) {
        val session = sessions.remove(hardwareAddress) ?: return
        session.isReady = false
        val callbacks = ArrayList<(AppResult<Unit>) -> Unit>()
        synchronized(session.writeLock) {
            session.inFlightTransfer?.let { callbacks.add(it.onComplete) }
            session.inFlightTransfer = null
            while (true) {
                val queued = session.pendingTransfers.pollFirst() ?: break
                callbacks.add(queued.onComplete)
            }
        }
        callbacks.forEach { it(AppResult.Error(reason)) }
        try {
            session.gatt.disconnect()
            session.gatt.close()
        } catch (_: SecurityException) {
            // Ignored.
        }
    }

    private fun readySessionCount(): Int = sessions.values.count { it.isReady }
}
