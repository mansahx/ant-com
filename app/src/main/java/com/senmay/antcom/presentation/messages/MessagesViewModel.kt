package com.senmay.antcom.presentation.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.senmay.antcom.core.common.AppResult
import com.senmay.antcom.core.protocol.DeliveryStatus
import com.senmay.antcom.core.protocol.MessagePriority
import com.senmay.antcom.core.protocol.MessageType
import com.senmay.antcom.domain.model.AntMessage
import com.senmay.antcom.domain.model.PeerConnectionState
import com.senmay.antcom.domain.model.PeerDevice
import com.senmay.antcom.domain.usecase.ObserveKnownPeersUseCase
import com.senmay.antcom.domain.usecase.ObserveMessagesUseCase
import com.senmay.antcom.domain.usecase.ObservePeersUseCase
import com.senmay.antcom.domain.usecase.ObserveSettingsUseCase
import com.senmay.antcom.domain.usecase.ObserveSystemStatusUseCase
import com.senmay.antcom.domain.usecase.RetryFailedMessageUseCase
import com.senmay.antcom.domain.usecase.SendDirectMessageUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

enum class MessageFilter(val label: String) {
    ALL("All"),
    PENDING("Pending"),
    ACKNOWLEDGED("ACK Verified"),
    FAILED("Failed")
}

data class RecipientOption(
    val nodeId: String,
    val alias: String,
    val isOnline: Boolean
)

data class MessagesUiState(
    val localNodeId: String,
    val recipientOptions: List<RecipientOption>,
    val selectedRecipientNodeId: String?,
    val isSelectedRecipientOnline: Boolean,
    val connectedPeerCount: Int,
    val selectedPriority: MessagePriority,
    val defaultTtl: Int,
    val selectedFilter: MessageFilter,
    val messages: List<AntMessage>,
    val pendingOutboxCount: Int,
    val draftText: String,
    val composerNotice: String?,
    val isNoticeError: Boolean
)

class MessagesViewModel(
    observeSystemStatus: ObserveSystemStatusUseCase,
    observeMessages: ObserveMessagesUseCase,
    observePeers: ObservePeersUseCase,
    observeKnownPeers: ObserveKnownPeersUseCase,
    observeSettings: ObserveSettingsUseCase,
    private val sendDirectMessage: SendDirectMessageUseCase,
    private val retryFailedMessage: RetryFailedMessageUseCase
) : ViewModel() {

    private val selectedFilter = MutableStateFlow(MessageFilter.ALL)
    private val selectedRecipientOverride = MutableStateFlow<String?>(null)
    private val selectedPriority = MutableStateFlow(
        if (observeSettings().value.preferEmergencyPriority) {
            MessagePriority.EMERGENCY
        } else {
            MessagePriority.NORMAL
        }
    )
    private val draftText = MutableStateFlow("")
    private val noticeState = MutableStateFlow<Pair<String?, Boolean>>(null to false)

    private data class ComposerSelection(
        val filter: MessageFilter,
        val recipientOverride: String?,
        val priority: MessagePriority,
        val draft: String,
        val notice: Pair<String?, Boolean>
    )

    private data class PeerLists(
        val livePeers: List<PeerDevice>,
        val knownPeers: List<PeerDevice>
    )

    private val composerSelection = combine(
        selectedFilter,
        selectedRecipientOverride,
        selectedPriority,
        draftText,
        noticeState
    ) { filter, recipient, priority, draft, notice ->
        ComposerSelection(filter, recipient, priority, draft, notice)
    }

    private val combinedPeers = combine(
        observePeers(),
        observeKnownPeers()
    ) { live, known ->
        PeerLists(live, known)
    }

    val uiState: StateFlow<MessagesUiState> = combine(
        observeSystemStatus(),
        observeMessages(),
        combinedPeers,
        observeSettings(),
        composerSelection
    ) { snapshot, allMessages, peerLists, settings, selection ->
        val connectedPeers = peerLists.livePeers.filter {
            it.connectionState == PeerConnectionState.CONNECTED
        }
        val connectedIds = connectedPeers.map { it.nodeId }.toSet()

        val onlineOptions = connectedPeers.map {
            RecipientOption(nodeId = it.nodeId, alias = it.alias, isOnline = true)
        }
        val offlineOptions = peerLists.knownPeers
            .filterNot { it.nodeId in connectedIds }
            .map {
                RecipientOption(nodeId = it.nodeId, alias = it.alias, isOnline = false)
            }
        val allOptions = onlineOptions + offlineOptions

        val selectedOption = selection.recipientOverride
            ?.let { id -> allOptions.firstOrNull { it.nodeId == id } }
            ?: allOptions.firstOrNull()

        val pendingCount = allMessages.count {
            it.deliveryStatus == DeliveryStatus.QUEUED ||
                it.deliveryStatus == DeliveryStatus.TRANSMITTING ||
                it.deliveryStatus == DeliveryStatus.SENT_UNACKED
        }

        val filtered = when (selection.filter) {
            MessageFilter.ALL -> allMessages
            MessageFilter.PENDING -> allMessages.filter {
                it.deliveryStatus == DeliveryStatus.QUEUED ||
                    it.deliveryStatus == DeliveryStatus.TRANSMITTING ||
                    it.deliveryStatus == DeliveryStatus.SENT_UNACKED
            }

            MessageFilter.ACKNOWLEDGED -> allMessages.filter {
                it.deliveryStatus == DeliveryStatus.ACKNOWLEDGED
            }

            MessageFilter.FAILED -> allMessages.filter {
                it.deliveryStatus == DeliveryStatus.FAILED
            }
        }

        MessagesUiState(
            localNodeId = snapshot.nodeIdentity.nodeId,
            recipientOptions = allOptions,
            selectedRecipientNodeId = selectedOption?.nodeId,
            isSelectedRecipientOnline = selectedOption?.isOnline == true,
            connectedPeerCount = connectedPeers.size,
            selectedPriority = selection.priority,
            defaultTtl = settings.defaultTtl,
            selectedFilter = selection.filter,
            messages = filtered,
            pendingOutboxCount = pendingCount,
            draftText = selection.draft,
            composerNotice = selection.notice.first,
            isNoticeError = selection.notice.second
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MessagesUiState(
            localNodeId = observeSystemStatus().value.nodeIdentity.nodeId,
            recipientOptions = emptyList(),
            selectedRecipientNodeId = null,
            isSelectedRecipientOnline = false,
            connectedPeerCount = 0,
            selectedPriority = selectedPriority.value,
            defaultTtl = observeSettings().value.defaultTtl,
            selectedFilter = MessageFilter.ALL,
            messages = emptyList(),
            pendingOutboxCount = 0,
            draftText = "",
            composerNotice = null,
            isNoticeError = false
        )
    )

    fun onFilterSelected(filter: MessageFilter) {
        selectedFilter.value = filter
    }

    fun onRecipientSelected(nodeId: String) {
        selectedRecipientOverride.value = nodeId
        noticeState.value = null to false
    }

    fun onPrioritySelected(priority: MessagePriority) {
        selectedPriority.value = priority
    }

    fun onDraftChanged(text: String) {
        draftText.value = text
        if (noticeState.value.first != null) {
            noticeState.value = null to false
        }
    }

    fun onSendPacket() {
        val current = uiState.value
        val targetNodeId = current.selectedRecipientNodeId
        if (targetNodeId == null) {
            noticeState.value =
                "No known or connected ANT-COM peers yet. Discover a peer on the Devices tab first." to true
            return
        }

        val messageType = if (current.selectedPriority == MessagePriority.EMERGENCY) {
            MessageType.EMERGENCY
        } else {
            MessageType.DATA
        }

        when (
            val result = sendDirectMessage(
                destinationNodeId = targetNodeId,
                payload = current.draftText,
                messageType = messageType,
                priority = current.selectedPriority,
                queueIfOffline = true
            )
        ) {
            is AppResult.Success -> {
                draftText.value = ""
                val msg = result.data
                noticeState.value = if (current.isSelectedRecipientOnline) {
                    "Packet ${msg.messageId.take(8)} transmitted to $targetNodeId — awaiting explicit receiver ACK." to false
                } else {
                    "Packet ${msg.messageId.take(8)} saved in Room offline outbox — will transmit automatically when $targetNodeId connects." to false
                }
            }

            is AppResult.Error -> {
                noticeState.value = result.message to true
            }
        }
    }

    fun onRetryMessage(messageId: String) {
        when (val result = retryFailedMessage(messageId)) {
            is AppResult.Success -> {
                noticeState.value =
                    "Retrying packet ${messageId.take(8)} — awaiting explicit receiver ACK." to false
            }

            is AppResult.Error -> {
                noticeState.value = result.message to true
            }
        }
    }
}
