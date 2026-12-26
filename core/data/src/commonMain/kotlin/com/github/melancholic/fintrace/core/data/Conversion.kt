package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.Decimal
import com.github.melancholic.fintrace.core.api.OffsetTimestamp
import com.github.melancholic.fintrace.core.api.contract.AccountResponse
import com.github.melancholic.fintrace.core.api.contract.BalanceAnchorResponse
import com.github.melancholic.fintrace.core.api.contract.CategoryResponse
import com.github.melancholic.fintrace.core.api.contract.OperationKind
import com.github.melancholic.fintrace.core.api.contract.WorkspaceFeedItemDTO
import com.github.melancholic.fintrace.core.data.db.Account_row
import com.github.melancholic.fintrace.core.data.db.Anchor_row
import com.github.melancholic.fintrace.core.data.db.Category_row
import com.github.melancholic.fintrace.core.data.db.Entry_row
import com.github.melancholic.fintrace.core.domain.OccurredAt
import kotlinx.serialization.SerializationException

// Core's answers as rows of layer 0.

internal fun OffsetTimestamp.occurred() = OccurredAt.of(local, offset)

private fun OffsetTimestamp.micros() = occurred().epochMicros

internal fun AccountResponse.row(balance: Decimal?) = Account_row(
    layer = 0,
    id = id,
    workspace_id = workspaceId,
    name = name,
    currency = currency,
    icon = icon,
    archived = if (archived) 1 else 0,
    balance = balance?.toTenThousandths(),
    touched_at = touchedAt?.micros(),
    pending = 0,
)

internal fun CategoryResponse.row() = Category_row(
    layer = 0,
    id = id,
    workspace_id = workspaceId,
    parent_id = parentId,
    name = name,
    kind = kind.name,
    system_code = systemCode?.name,
    icon = icon,
    archived = if (archived) 1 else 0,
    touched_at = touchedAt?.micros(),
    pending = 0,
)

internal fun BalanceAnchorResponse.row(): Anchor_row {
    val at = occurredAt.occurred()
    return Anchor_row(
        layer = 0,
        id = id,
        workspace_id = workspaceId,
        account_id = accountId,
        value_ = value.toTenThousandths(),
        difference = difference?.toTenThousandths(),
        occurred_at = at.epochMicros,
        offset_seconds = at.offset.totalSeconds.toLong(),
        local_day = at.day.toString(),
        pending = 0,
        removed = 0,
    )
}

internal fun WorkspaceFeedItemDTO.rows(workspace: String): List<Entry_row> = when (this) {
    is WorkspaceFeedItemDTO.Operation -> {
        val sign = when (item.kind) {
            OperationKind.INCOME -> 1
            OperationKind.EXPENSE -> -1
            OperationKind.TRANSFER -> throw SerializationException("An operation of a transfer's kind")
        }
        listOf(
            entry(
                workspace,
                id = item.id,
                side = "NONE",
                account = item.accountId,
                kind = item.kind.name,
                category = item.categoryId,
                amount = sign * item.amount.toTenThousandths(),
                at = item.occurredAt,
                comment = item.comment,
                rate = null,
            ),
        )
    }

    is WorkspaceFeedItemDTO.Transfer -> {
        listOf("SOURCE" to item.source, "TARGET" to item.target).map { (side, leg) ->
            entry(
                workspace,
                id = item.id,
                side = side,
                account = leg.accountId,
                kind = OperationKind.TRANSFER.name,
                category = null,
                amount = (if (side == "SOURCE") -1 else 1) * leg.amount.toTenThousandths(),
                at = item.occurredAt,
                comment = item.comment,
                rate = item.rate.toString(),
            )
        }
    }
}

private fun entry(
    workspace: String,
    id: String,
    side: String,
    account: String,
    kind: String,
    category: String?,
    amount: Long,
    at: OffsetTimestamp,
    comment: String?,
    rate: String?,
): Entry_row {
    val occurred = at.occurred()
    return Entry_row(
        layer = 0,
        id = id,
        side = side,
        workspace_id = workspace,
        account_id = account,
        kind = kind,
        category_id = category,
        amount = amount,
        occurred_at = occurred.epochMicros,
        offset_seconds = occurred.offset.totalSeconds.toLong(),
        local_day = occurred.day.toString(),
        comment = comment,
        rate = rate,
        pending = 0,
        removed = 0,
    )
}
