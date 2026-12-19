package com.senmay.antcom.core.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import com.senmay.antcom.core.common.AppResult
import java.util.ArrayDeque
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Real Android BLE GATT Server hosting the ANT-COM Service and Characteristics:
 * - [AntComBleConstants.NODE_METADATA_CHARACTERISTIC_UUID] (READ)
 * - [AntComBleConstants.PACKET_INGRESS_RX_CHARACTERISTIC_UUID] (WRITE / WRITE_NO_RESPONSE)
 * - [AntComBleConstants.PACKET_EGRESS_TX_CHARACTERISTIC_UUID] (NOTIFY + CCCD descriptor)
 *
 * Includes serialized per-client notification queueing (`onNotificationSent`) and negotiated
 * MTU tracking (`onMtuChanged`) for reliable multi-chunk Stage C transmissions and ACKs.
 */
class AntComGattServer(
    private val context: Context,
    private val permissionManager: BlePermissionManager,
    private val metadataBytesProvider: () -> ByteArray
) {
    interface Listener {
        fun onGattServerStarted()
        fun onGattServerStopped()
        fun onGattServerError(errorMessage: String)
        fun onSubscribedClientCountChanged(count: Int)
        fun onClientDisconnected(deviceAddress: String)
        fun onInboundChunkReceived(deviceAddress: String, chunkBytes: ByteArray)
    }

    private class PendingNotificationTransfer(
        val device: BluetoothDevice,
        val chunks: ArrayDeque<ByteArray>,
        val onComplete: (AppResult<Unit>) -> Unit
    )

    private var gattServer: BluetoothGattServer? = null
    private var txCharacteristic: BluetoothGattCharacteristic? = null
    private var currentListener: Listener? = null

    private val connectedClients: MutableSet<String> =
        Collections.newSetFromMap(ConcurrentHashMap())
    private val subscribedClients = ConcurrentHashMap<String, BluetoothDevice>()
    private val clientMtuByAddress = ConcurrentHashMap<String, Int>()

    private val notifyLock = Any()
    private val notifyQueues = HashMap<String, ArrayDeque<PendingNotificationTransfer>>()
    private val inFlightTransfers = HashMap<String, PendingNotificationTransfer>()

    @Volatile
    var isRunning: Boolean = false
        private set

    fun hasSubscribedClient(deviceAddress: String): Boolean =
        isRunning && subscribedClients.containsKey(deviceAddress)

    fun negotiatedMtuFor(deviceAddress: String): Int =
        clientMtuByAddress[deviceAddress] ?: AntComBleConstants.DEFAULT_MTU_BYTES

    @SuppressLint("MissingPermission")
    fun start(listener: Listener): AppResult<Unit> {
        if (!permissionManager.areAllRequiredPermissionsGranted()) {
            return AppResult.Error("Missing required Android BLE permissions for GATT server.")
        }

        val bluetoothManager =
            context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                ?: return AppResult.Error("BluetoothManager is unavailable.")
        val adapter = bluetoothManager.adapter
            ?: return AppResult.Error("Bluetooth adapter is unavailable.")

        if (!adapter.isEnabled) {
            return AppResult.Error("Bluetooth adapter is disabled.")
        }

        if (isRunning && gattServer != null) {
            return AppResult.Success(Unit)
        }

        currentListener = listener

        val callback = object : BluetoothGattServerCallback() {
            override fun onConnectionStateChange(
                device: BluetoothDevice,
                status: Int,
                newState: Int
            ) {
                val address = device.address ?: return
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    connectedClients.add(address)
                } else {
                    connectedClients.remove(address)
                    val wasSubscribed = subscribedClients.remove(address) != null
                    clientMtuByAddress.remove(address)
                    failQueuedTransfersFor(address, "Remote GATT client disconnected.")
                    currentListener?.onSubscribedClientCountChanged(subscribedClients.size)
                    if (wasSubscribed) {
                        currentListener?.onClientDisconnected(address)
                    }
                }
            }

            override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
                val address = device.address ?: return
                if (mtu >= AntComBleConstants.DEFAULT_MTU_BYTES) {
                    clientMtuByAddress[address] = mtu
                }
            }

            override fun onServiceAdded(status: Int, service: BluetoothGattService?) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    isRunning = true
                    currentListener?.onGattServerStarted()
                } else {
                    isRunning = false
                    currentListener?.onGattServerError("Failed to register ANT-COM GATT service (status=$status).")
                }
            }

            override fun onCharacteristicReadRequest(
                device: BluetoothDevice,
                requestId: Int,
                offset: Int,
                characteristic: BluetoothGattCharacteristic
            ) {
                val server = gattServer ?: return
                if (characteristic.uuid == AntComBleConstants.NODE_METADATA_CHARACTERISTIC_UUID) {
                    val fullBytes = metadataBytesProvider()
                    val slice = if (offset >= fullBytes.size) {
                        ByteArray(0)
                    } else {
                        fullBytes.copyOfRange(offset, fullBytes.size)
                    }
                    try {
                        server.sendResponse(
                            device,
                            requestId,
                            BluetoothGatt.GATT_SUCCESS,
                            offset,
                            slice
                        )
                    } catch (_: SecurityException) {
                        // Permission revoked mid-callback.
                    }
                } else {
                    try {
                        server.sendResponse(
                            device,
                            requestId,
                            BluetoothGatt.GATT_READ_NOT_PERMITTED,
                            0,
                            null
                        )
                    } catch (_: SecurityException) {
                        // Ignored.
                    }
                }
            }

            override fun onCharacteristicWriteRequest(
                device: BluetoothDevice,
                requestId: Int,
                characteristic: BluetoothGattCharacteristic,
                preparedWrite: Boolean,
                responseNeeded: Boolean,
                offset: Int,
                value: ByteArray?
            ) {
                val server = gattServer ?: return
                if (characteristic.uuid == AntComBleConstants.PACKET_INGRESS_RX_CHARACTERISTIC_UUID) {
                    val chunk = value ?: ByteArray(0)
                    if (responseNeeded) {
                        try {
                            server.sendResponse(
                                device,
                                requestId,
                                BluetoothGatt.GATT_SUCCESS,
                                offset,
                                null
                            )
                        } catch (_: SecurityException) {
                            // Ignored.
                        }
                    }
                    if (chunk.isNotEmpty()) {
                        currentListener?.onInboundChunkReceived(device.address, chunk)
                    }
                } else if (responseNeeded) {
                    try {
                        server.sendResponse(
                            device,
                            requestId,
                            BluetoothGatt.GATT_WRITE_NOT_PERMITTED,
                            0,
                            null
                        )
                    } catch (_: SecurityException) {
                        // Ignored.
                    }
                }
            }

            override fun onDescriptorWriteRequest(
                device: BluetoothDevice,
                requestId: Int,
                descriptor: BluetoothGattDescriptor,
                preparedWrite: Boolean,
                responseNeeded: Boolean,
                offset: Int,
                value: ByteArray?
            ) {
                val server = gattServer ?: return
                if (descriptor.uuid == AntComBleConstants.CCCD_DESCRIPTOR_UUID) {
                    val enabled = value != null && (
                        value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ||
                            value.contentEquals(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE)
                        )
                    if (enabled) {
                        subscribedClients[device.address] = device
                    } else {
                        subscribedClients.remove(device.address)
                        failQueuedTransfersFor(device.address, "Client unsubscribed from TX notifications.")
                    }
                    currentListener?.onSubscribedClientCountChanged(subscribedClients.size)

                    if (responseNeeded) {
                        try {
                            server.sendResponse(
                                device,
                                requestId,
                                BluetoothGatt.GATT_SUCCESS,
                                offset,
                                value
                            )
                        } catch (_: SecurityException) {
                            // Ignored.
                        }
                    }
                } else if (responseNeeded) {
                    try {
                        server.sendResponse(
                            device,
                            requestId,
                            BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED,
                            0,
                            null
                        )
                    } catch (_: SecurityException) {
                        // Ignored.
                    }
                }
            }

            override fun onNotificationSent(device: BluetoothDevice, status: Int) {
                val address = device.address ?: return
                handleNotificationSent(address, status)
            }
        }

        return try {
            val server = bluetoothManager.openGattServer(context, callback)
                ?: return AppResult.Error("Android openGattServer returned null.")
            gattServer = server

            val service = BluetoothGattService(
                AntComBleConstants.SERVICE_UUID,
                BluetoothGattService.SERVICE_TYPE_PRIMARY
            )

            val metadataCharacteristic = BluetoothGattCharacteristic(
                AntComBleConstants.NODE_METADATA_CHARACTERISTIC_UUID,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ
            )

            val rxCharacteristic = BluetoothGattCharacteristic(
                AntComBleConstants.PACKET_INGRESS_RX_CHARACTERISTIC_UUID,
                BluetoothGattCharacteristic.PROPERTY_WRITE or
                    BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_WRITE
            )

            val txChar = BluetoothGattCharacteristic(
                AntComBleConstants.PACKET_EGRESS_TX_CHARACTERISTIC_UUID,
                BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                BluetoothGattCharacteristic.PERMISSION_READ
            )
            val cccd = BluetoothGattDescriptor(
                AntComBleConstants.CCCD_DESCRIPTOR_UUID,
                BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
            )
            txChar.addDescriptor(cccd)
            txCharacteristic = txChar

            service.addCharacteristic(metadataCharacteristic)
            service.addCharacteristic(rxCharacteristic)
            service.addCharacteristic(txChar)

            val added = server.addService(service)
            if (!added) {
                stop()
                AppResult.Error("Failed to submit ANT-COM service to Android GATT server.")
            } else {
                AppResult.Success(Unit)
            }
        } catch (se: SecurityException) {
            stop()
            AppResult.Error("SecurityException opening GATT server: ${se.message}", se)
        } catch (ex: Exception) {
            stop()
            AppResult.Error("Failed to open GATT server: ${ex.message}", ex)
        }
    }

    /**
     * Enqueues one or more MTU-sized notification chunks for sequential delivery on
     * `PACKET_EGRESS_TX` to a subscribed remote client.
     */
    fun enqueueNotificationChunks(
        deviceAddress: String,
        chunks: List<ByteArray>,
        onComplete: (AppResult<Unit>) -> Unit
    ) {
        if (chunks.isEmpty()) {
            onComplete(AppResult.Error("Cannot notify empty chunk list."))
            return
        }
        val device = subscribedClients[deviceAddress]
        if (!isRunning || gattServer == null || txCharacteristic == null || device == null) {
            onComplete(AppResult.Error("Client $deviceAddress is not subscribed to TX notifications."))
            return
        }

        val transfer = PendingNotificationTransfer(
            device = device,
            chunks = ArrayDeque(chunks),
            onComplete = onComplete
        )

        var shouldDispatchNow = false
        synchronized(notifyLock) {
            val queue = notifyQueues.getOrPut(deviceAddress) { ArrayDeque() }
            queue.addLast(transfer)
            if (!inFlightTransfers.containsKey(deviceAddress)) {
                shouldDispatchNow = true
            }
        }
        if (shouldDispatchNow) {
            dispatchNextChunk(deviceAddress)
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun dispatchNextChunk(deviceAddress: String) {
        val transfer: PendingNotificationTransfer
        val chunk: ByteArray
        synchronized(notifyLock) {
            val existing = inFlightTransfers[deviceAddress]
            if (existing != null) {
                transfer = existing
            } else {
                val queue = notifyQueues[deviceAddress]
                val next = queue?.pollFirst() ?: return
                inFlightTransfers[deviceAddress] = next
                transfer = next
            }
            val nextChunk = transfer.chunks.pollFirst()
            if (nextChunk == null) {
                inFlightTransfers.remove(deviceAddress)
                transfer.onComplete(AppResult.Success(Unit))
                if (notifyQueues[deviceAddress]?.isNotEmpty() == true) {
                    dispatchNextChunk(deviceAddress)
                }
                return
            }
            chunk = nextChunk
        }

        val server = gattServer
        val tx = txCharacteristic
        if (server == null || tx == null) {
            failActiveTransfer(deviceAddress, "GATT server stopped during transmission.")
            return
        }

        val sentOk = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                server.notifyCharacteristicChanged(transfer.device, tx, false, chunk) ==
                    BluetoothGatt.GATT_SUCCESS
            } else {
                tx.value = chunk
                server.notifyCharacteristicChanged(transfer.device, tx, false)
            }
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }

        if (!sentOk) {
            failActiveTransfer(deviceAddress, "Android notifyCharacteristicChanged failed for $deviceAddress.")
        }
    }

    private fun handleNotificationSent(deviceAddress: String, status: Int) {
        if (status != BluetoothGatt.GATT_SUCCESS) {
            failActiveTransfer(deviceAddress, "GATT notification failed (status=$status).")
            return
        }

        var completedCallback: ((AppResult<Unit>) -> Unit)? = null
        var hasMoreForCurrent = false
        var hasNextQueued = false
        synchronized(notifyLock) {
            val active = inFlightTransfers[deviceAddress] ?: return
            if (active.chunks.isEmpty()) {
                inFlightTransfers.remove(deviceAddress)
                completedCallback = active.onComplete
                hasNextQueued = notifyQueues[deviceAddress]?.isNotEmpty() == true
            } else {
                hasMoreForCurrent = true
            }
        }

        completedCallback?.invoke(AppResult.Success(Unit))
        if (hasMoreForCurrent || hasNextQueued) {
            dispatchNextChunk(deviceAddress)
        }
    }

    private fun failActiveTransfer(deviceAddress: String, reason: String) {
        var failedCallback: ((AppResult<Unit>) -> Unit)? = null
        var hasNext = false
        synchronized(notifyLock) {
            val active = inFlightTransfers.remove(deviceAddress)
            failedCallback = active?.onComplete
            hasNext = notifyQueues[deviceAddress]?.isNotEmpty() == true
        }
        failedCallback?.invoke(AppResult.Error(reason))
        if (hasNext) {
            dispatchNextChunk(deviceAddress)
        }
    }

    private fun failQueuedTransfersFor(deviceAddress: String, reason: String) {
        val callbacks = ArrayList<(AppResult<Unit>) -> Unit>()
        synchronized(notifyLock) {
            inFlightTransfers.remove(deviceAddress)?.let { callbacks.add(it.onComplete) }
            val queue = notifyQueues.remove(deviceAddress)
            if (queue != null) {
                while (true) {
                    val queued = queue.pollFirst() ?: break
                    callbacks.add(queued.onComplete)
                }
            }
        }
        callbacks.forEach { it(AppResult.Error(reason)) }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        val server = gattServer
        gattServer = null
        txCharacteristic = null
        isRunning = false
        val addresses = subscribedClients.keys.toList()
        connectedClients.clear()
        subscribedClients.clear()
        clientMtuByAddress.clear()
        addresses.forEach { failQueuedTransfersFor(it, "GATT server stopped.") }
        currentListener?.onSubscribedClientCountChanged(0)
        if (server != null) {
            try {
                server.clearServices()
                server.close()
            } catch (_: SecurityException) {
                // Ignored during teardown.
            } catch (_: IllegalStateException) {
                // Ignored if Bluetooth was already turned off.
            }
        }
        currentListener?.onGattServerStopped()
    }
}
