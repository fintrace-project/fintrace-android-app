package com.github.melancholic.fintrace.feature.forms

import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.Transfer
import com.github.melancholic.fintrace.core.domain.TransferContent
import com.github.melancholic.fintrace.core.domain.Write
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

private const val KEY = "original"

// The entry an edit started from, as the write that would leave it as it is. Kept with the draft: the entry
// may change before a killed app is opened again, and the draft must not be compared with the new one.
internal class Original(
    val write: Write,
) {
    val transfer: TransferContent? get() = (write as? Write.ReviseTransfer)?.content
    private val operation: OperationContent? get() = (write as? Write.ReviseOperation)?.content

    val at: OccurredAt get() = checkNotNull(transfer?.at ?: operation?.at)
    val comment: String? get() = if (transfer != null) transfer?.comment else operation?.comment
    val accounts: List<AccountId>
        get() = transfer?.let { listOf(it.source.accountId, it.target.accountId) } ?: listOfNotNull(operation?.accountId)

    fun save(state: SavedStateHandle) {
        state[KEY] = Json.encodeToString(Write.serializer(), write)
    }

    companion object {
        fun of(entry: FeedItem): Original? = when (entry) {
            is Operation -> with(entry) {
                Write.ReviseOperation(id, OperationContent(account.id, category.id, kind, amount, at, comment))
            }

            is Transfer -> with(entry) {
                Write.ReviseTransfer(id, TransferContent(leg(source), leg(target), at, comment))
            }

            else -> null
        }?.let(::Original)

        private fun leg(leg: Transfer.Leg) = TransferContent.Leg(leg.account.id, leg.amount)

        // A refused write as the change it amounts to; null for one that is not of an entry.
        fun of(write: Write): Original? = when (write) {
            is Write.CreateOperation -> Write.ReviseOperation(write.id, write.content)
            is Write.CreateTransfer -> Write.ReviseTransfer(write.id, write.content)
            is Write.ReviseOperation, is Write.ReviseTransfer -> write
            else -> null
        }?.let(::Original)

        fun restore(state: SavedStateHandle): Original? = try {
            state.get<String>(KEY)?.let { Original(Json.decodeFromString(Write.serializer(), it)) }
        } catch (_: SerializationException) {
            null
        }
    }
}
