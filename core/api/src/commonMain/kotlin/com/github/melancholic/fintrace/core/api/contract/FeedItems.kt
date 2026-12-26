package com.github.melancholic.fintrace.core.api.contract

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// The two `oneOf` unions of the feeds, over the generated item types. The names are the spec's, as the
// generated pages refer to them.

@Serializable(with = WorkspaceFeedItemSerializer::class)
sealed interface WorkspaceFeedItemDTO {
    data class Operation(
        val item: OperationFeedItemDTO,
    ) : WorkspaceFeedItemDTO

    data class Transfer(
        val item: WorkspaceTransferFeedItemDTO,
    ) : WorkspaceFeedItemDTO
}

@Serializable(with = AccountFeedItemSerializer::class)
sealed interface AccountFeedItemDTO {
    data class Operation(
        val item: OperationFeedItemDTO,
    ) : AccountFeedItemDTO

    data class Transfer(
        val item: AccountTransferFeedItemDTO,
    ) : AccountFeedItemDTO

    data class BalanceAnchor(
        val item: BalanceAnchorFeedItemDTO,
    ) : AccountFeedItemDTO

    data class Difference(
        val item: DifferenceFeedItemDTO,
    ) : AccountFeedItemDTO
}

// Not kotlinx's class discriminator: `type` is also a property of every item.
internal abstract class FeedItemSerializer<T : Any>(
    name: String,
) : KSerializer<T> {
    override val descriptor = buildClassSerialDescriptor(name)

    final override fun deserialize(decoder: Decoder): T {
        val json = decoder as JsonDecoder
        val element = json.decodeJsonElement()
        val type = ((element as? JsonObject)?.get("type") as? JsonPrimitive)?.contentOrNull
        val entry = FeedItemType.entries.firstOrNull { it.value == type }
        return entry?.let { json.read(it, element) }
            ?: throw SerializationException("Unknown feed item type: $type")
    }

    // Null when this feed has no items of the type.
    protected abstract fun JsonDecoder.read(type: FeedItemType, element: JsonElement,): T?

    protected fun <I> JsonDecoder.item(serializer: KSerializer<I>, element: JsonElement,): I =
        json.decodeFromJsonElement(serializer, element)
}

internal object WorkspaceFeedItemSerializer :
    FeedItemSerializer<WorkspaceFeedItemDTO>("fintrace.WorkspaceFeedItem") {
    override fun JsonDecoder.read(type: FeedItemType, element: JsonElement,) = when (type) {
        FeedItemType.OPERATION -> {
            WorkspaceFeedItemDTO.Operation(item(OperationFeedItemDTO.serializer(), element))
        }

        FeedItemType.TRANSFER -> {
            WorkspaceFeedItemDTO.Transfer(item(WorkspaceTransferFeedItemDTO.serializer(), element))
        }

        FeedItemType.BALANCE_ANCHOR, FeedItemType.DIFFERENCE -> {
            null
        }
    }

    override fun serialize(encoder: Encoder, value: WorkspaceFeedItemDTO,) = when (value) {
        is WorkspaceFeedItemDTO.Operation -> {
            encoder.encodeSerializableValue(OperationFeedItemDTO.serializer(), value.item)
        }

        is WorkspaceFeedItemDTO.Transfer -> {
            encoder.encodeSerializableValue(WorkspaceTransferFeedItemDTO.serializer(), value.item)
        }
    }
}

internal object AccountFeedItemSerializer : FeedItemSerializer<AccountFeedItemDTO>("fintrace.AccountFeedItem") {
    override fun JsonDecoder.read(type: FeedItemType, element: JsonElement,) = when (type) {
        FeedItemType.OPERATION -> {
            AccountFeedItemDTO.Operation(item(OperationFeedItemDTO.serializer(), element))
        }

        FeedItemType.TRANSFER -> {
            AccountFeedItemDTO.Transfer(item(AccountTransferFeedItemDTO.serializer(), element))
        }

        FeedItemType.BALANCE_ANCHOR -> {
            AccountFeedItemDTO.BalanceAnchor(item(BalanceAnchorFeedItemDTO.serializer(), element))
        }

        FeedItemType.DIFFERENCE -> {
            AccountFeedItemDTO.Difference(item(DifferenceFeedItemDTO.serializer(), element))
        }
    }

    override fun serialize(encoder: Encoder, value: AccountFeedItemDTO,) = when (value) {
        is AccountFeedItemDTO.Operation -> {
            encoder.encodeSerializableValue(OperationFeedItemDTO.serializer(), value.item)
        }

        is AccountFeedItemDTO.Transfer -> {
            encoder.encodeSerializableValue(AccountTransferFeedItemDTO.serializer(), value.item)
        }

        is AccountFeedItemDTO.BalanceAnchor -> {
            encoder.encodeSerializableValue(BalanceAnchorFeedItemDTO.serializer(), value.item)
        }

        is AccountFeedItemDTO.Difference -> {
            encoder.encodeSerializableValue(DifferenceFeedItemDTO.serializer(), value.item)
        }
    }
}
