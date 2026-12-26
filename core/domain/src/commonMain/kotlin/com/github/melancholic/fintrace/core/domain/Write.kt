package com.github.melancholic.fintrace.core.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface Write {

    @Serializable
    @SerialName("operation.create")
    data class CreateOperation(
        val id: OperationId,
        val content: OperationContent
    ) : Write

    @Serializable
    @SerialName("operation.revise")
    data class ReviseOperation(
        val id: OperationId,
        val content: OperationContent
    ) : Write

    @Serializable
    @SerialName("operation.cancel")
    data class CancelOperation(
        val id: OperationId
    ) : Write

    @Serializable
    @SerialName("transfer.create")
    data class CreateTransfer(
        val id: TransferId,
        val content: TransferContent
    ) : Write

    @Serializable
    @SerialName("transfer.revise")
    data class ReviseTransfer(
        val id: TransferId,
        val content: TransferContent
    ) : Write

    @Serializable
    @SerialName("transfer.cancel")
    data class CancelTransfer(
        val id: TransferId
    ) : Write

    @Serializable
    @SerialName("account.create")
    data class CreateAccount(
        val id: AccountId,
        val name: String,
        val currency: String,
        val icon: String?,
        val initialBalance: InitialBalance?,
    ) : Write

    @Serializable
    @SerialName("account.revise")
    data class ReviseAccount(
        val id: AccountId,
        val name: String,
        val icon: String?
    ) : Write

    @Serializable
    @SerialName("account.archive")
    data class ArchiveAccount(
        val id: AccountId
    ) : Write

    @Serializable
    @SerialName("account.restore")
    data class RestoreAccount(
        val id: AccountId
    ) : Write

    // The kind is the parent's: kept so that the local copy can file it, never sent.
    @Serializable
    @SerialName("category.create")
    data class CreateCategory(
        val id: CategoryId,
        val kind: Kind,
        val content: CategoryContent
    ) : Write

    // A move is a revise with another parent.
    @Serializable
    @SerialName("category.revise")
    data class ReviseCategory(
        val id: CategoryId,
        val content: CategoryContent
    ) : Write

    @Serializable
    @SerialName("category.archive")
    data class ArchiveCategory(
        val id: CategoryId
    ) : Write

    @Serializable
    @SerialName("category.restore")
    data class RestoreCategory(
        val id: CategoryId
    ) : Write

    @Serializable
    @SerialName("balance.record")
    data class RecordBalance(
        val id: AnchorId,
        val accountId: AccountId,
        val value: Amount,
        val at: OccurredAt,
    ) : Write

    @Serializable
    @SerialName("balance.delete")
    data class DeleteBalance(
        val id: AnchorId,
        val accountId: AccountId
    ) : Write
}

@Serializable
data class OperationContent(
    val accountId: AccountId,
    val categoryId: CategoryId,
    val kind: Kind,
    val amount: Amount,
    val at: OccurredAt,
    val comment: String?,
)

@Serializable
data class TransferContent(
    val source: Leg,
    val target: Leg,
    val at: OccurredAt,
    val comment: String?
) {
    @Serializable
    data class Leg(
        val accountId: AccountId,
        val amount: Amount
    )
}

@Serializable
data class CategoryContent(
    val parentId: CategoryId,
    val name: String,
    val icon: String?
)

@Serializable
data class InitialBalance(
    val value: Amount,
    val at: OccurredAt
)
