package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.CoreClient
import com.github.melancholic.fintrace.core.api.Decimal
import com.github.melancholic.fintrace.core.api.OffsetTimestamp
import com.github.melancholic.fintrace.core.api.contract.CreateAccountRequest
import com.github.melancholic.fintrace.core.api.contract.CreateBalanceAnchorRequest
import com.github.melancholic.fintrace.core.api.contract.CreateCategoryRequest
import com.github.melancholic.fintrace.core.api.contract.CreateOperationRequest
import com.github.melancholic.fintrace.core.api.contract.CreateTransferRequest
import com.github.melancholic.fintrace.core.api.contract.OperationKind
import com.github.melancholic.fintrace.core.api.contract.TransferLegRequest
import com.github.melancholic.fintrace.core.api.contract.UpdateAccountRequest
import com.github.melancholic.fintrace.core.api.contract.UpdateCategoryRequest
import com.github.melancholic.fintrace.core.api.contract.UpdateOperationRequest
import com.github.melancholic.fintrace.core.api.contract.UpdateTransferRequest
import com.github.melancholic.fintrace.core.api.contract.client.infrastructure.HttpResponse
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.TransferContent
import com.github.melancholic.fintrace.core.domain.Write

// A queued write as Core's request (contracts 5.4).
internal suspend fun CoreClient.send(workspace: String, write: Write): HttpResponse<*> = when (write) {
    is Write.CreateOperation -> with(write.content) {
        operations.createNewOperation(
            workspace,
            CreateOperationRequest(
                amount.sent(),
                at.sent(),
                kind.sent(),
                accountId.value,
                write.id.value,
                categoryId.value,
                comment,
            ),
        )
    }

    is Write.ReviseOperation -> with(write.content) {
        operations.reviseOperation(
            workspace,
            write.id.value,
            UpdateOperationRequest(amount.sent(), at.sent(), kind.sent(), accountId.value, categoryId.value, comment),
        )
    }

    is Write.CancelOperation -> {
        operations.cancelOperation(workspace, write.id.value)
    }

    is Write.CreateTransfer -> with(write.content) {
        transfers.createTransfer(
            workspace,
            CreateTransferRequest(at.sent(), source.sent(), target.sent(), write.id.value, comment),
        )
    }

    is Write.ReviseTransfer -> with(write.content) {
        transfers.reviseTransfer(
            workspace,
            write.id.value,
            UpdateTransferRequest(at.sent(), source.sent(), target.sent(), comment),
        )
    }

    is Write.CancelTransfer -> {
        transfers.cancelTransfer(workspace, write.id.value)
    }

    is Write.CreateAccount -> {
        accounts.createNewAccount(
            workspace,
            CreateAccountRequest(
                write.name,
                write.currency,
                write.id.value,
                write.icon,
                write.initialBalance?.value?.sent(),
                write.initialBalance?.at?.sent(),
            ),
        )
    }

    is Write.ReviseAccount -> {
        accounts.reviseAccount(workspace, write.id.value, UpdateAccountRequest(write.name, write.icon))
    }

    is Write.ArchiveAccount -> {
        accounts.archiveAccount(workspace, write.id.value)
    }

    is Write.RestoreAccount -> {
        accounts.restoreAccount(workspace, write.id.value)
    }

    is Write.CreateCategory -> with(write.content) {
        categories.createNewCategory(workspace, CreateCategoryRequest(name, parentId.value, write.id.value, icon))
    }

    is Write.ReviseCategory -> with(write.content) {
        categories.reviseCategory(workspace, write.id.value, UpdateCategoryRequest(name, parentId.value, icon))
    }

    is Write.ArchiveCategory -> {
        categories.deleteCategory(workspace, write.id.value)
    }

    is Write.RestoreCategory -> {
        categories.restoreCategory(workspace, write.id.value)
    }

    is Write.RecordBalance -> {
        anchors.createNewBalanceAnchor(
            workspace,
            write.accountId.value,
            CreateBalanceAnchorRequest(write.value.sent(), write.id.value, write.at.sent()),
        )
    }

    is Write.DeleteBalance -> {
        anchors.deleteBalanceAnchor(workspace, write.accountId.value, write.id.value)
    }
}

private fun Amount.sent() = Decimal.ofTenThousandths(tenThousandths)

private fun OccurredAt.sent() = OffsetTimestamp(local, offset)

private fun Kind.sent() = when (this) {
    Kind.INCOME -> OperationKind.INCOME
    Kind.EXPENSE -> OperationKind.EXPENSE
}

private fun TransferContent.Leg.sent() = TransferLegRequest(accountId.value, amount.sent())
