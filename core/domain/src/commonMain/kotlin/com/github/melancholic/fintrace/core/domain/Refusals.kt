package com.github.melancholic.fintrace.core.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

// Why a write was refused, to be said in the app's words (design record §3.7).
sealed interface RefusalReason {
    // Whether the same write could be accepted later.
    val resendHelps: Boolean get() = true

    // [canPick]: the write could name another account instead.
    data class AccountArchived(
        val name: String?,
        val canPick: Boolean
    ) : RefusalReason

    data class CategoryArchived(
        val name: String?,
        val fix: CategoryFix
    ) : RefusalReason

    // What the write changes is not there.
    data class Deleted(
        val thing: Thing
    ) : RefusalReason {
        override val resendHelps get() = false
    }

    // Something the write names is not there; null where the phone cannot tell what.
    data class Missing(
        val thing: Thing?
    ) : RefusalReason {
        override val resendHelps get() = thing == null
    }

    data object NewerBalance : RefusalReason

    data object NotNewestBalance : RefusalReason

    data object CategoryUnusable : RefusalReason {
        override val resendHelps get() = false
    }

    data object SystemCategory : RefusalReason {
        override val resendHelps get() = false
    }

    data object TransferLeg : RefusalReason {
        override val resendHelps get() = false
    }

    data class ReadOnly(
        val workspace: String
    ) : RefusalReason

    data class WrongField(
        val field: Field
    ) : RefusalReason

    data class Unknown(
        val reference: String?
    ) : RefusalReason

    enum class CategoryFix { PICK, RESTORE_IT, RESTORE_ABOVE }

    enum class Thing { ENTRY, TRANSFER, ACCOUNT, CATEGORY, BALANCE }

    enum class Field { NAME, AMOUNT, DATE, ICON, CURRENCY, ACCOUNT }
}

// What the phone holds of the workspace a refused write belongs to.
class RefusedContext(
    val workspace: String,
    val accounts: List<Account>,
    val categories: CategoryTree,
    val thingThere: Boolean, // of a write that changes something: whether it still is
    val current: FeedItem? = null, // the entry a revise changes, as it is now
)

suspend fun Ledger.contextOf(refused: RefusedWrite): RefusedContext {
    val accounts = accounts(refused.workspace.id).first()
    val categories = categories(refused.workspace.id).first()
    val there = when (val write = refused.write) {
        is Write.ReviseOperation -> operation(write.id) != null

        is Write.CancelOperation -> operation(write.id) != null

        is Write.ReviseTransfer -> transfer(write.id) != null

        is Write.CancelTransfer -> transfer(write.id) != null

        is Write.ReviseAccount -> accounts.any { it.id == write.id }

        is Write.ArchiveAccount -> accounts.any { it.id == write.id }

        is Write.RestoreAccount -> accounts.any { it.id == write.id }

        is Write.ReviseCategory -> categories[write.id] != null

        is Write.ArchiveCategory -> categories[write.id] != null

        is Write.RestoreCategory -> categories[write.id] != null

        is Write.DeleteBalance -> recordedBalances(write.accountId).first().any { it.id == write.id }

        is Write.CreateOperation, is Write.CreateTransfer, is Write.CreateAccount,
        is Write.CreateCategory, is Write.RecordBalance,
        -> true
    }
    val current = when (val write = refused.write) {
        is Write.ReviseOperation -> operation(write.id)
        is Write.ReviseTransfer -> transfer(write.id)
        else -> null
    }
    return RefusedContext(refused.workspace.name, accounts, categories, there, current)
}

// A form that corrects a write belongs to the write's workspace, whichever is open.
fun Ledger.formWorkspace(refused: RefusedWrite?): Flow<Workspace> = if (refused == null) {
    openWorkspace().filterNotNull()
} else {
    workspaces().map { all -> all.find { it.id == refused.workspace.id } }.filterNotNull()
}

// False once the write of [id] is sent or discarded; true where no write is corrected.
fun Outbox.stillRefused(id: WriteId?): Flow<Boolean> = if (id == null) flowOf(true) else refused().map { all -> all.any { it.id == id } }

fun refusalReason(
    write: Write,
    refusal: Refusal,
    context: RefusedContext
): RefusalReason = when (refusal.code) {
    "ACCOUNT_ARCHIVED" -> accountArchived(write, context)
    "CATEGORY_ARCHIVED" -> categoryArchived(write, context)
    "NOT_FOUND" -> notFound(write, context)
    "ANCHOR_ORDER" -> if (write is Write.DeleteBalance) RefusalReason.NotNewestBalance else RefusalReason.NewerBalance
    "CATEGORY_KIND_MISMATCH", "CATEGORY_PARENT_REFUSED", "OPERATION_CATEGORY_REFUSED" -> RefusalReason.CategoryUnusable
    "SYSTEM_CATEGORY" -> RefusalReason.SystemCategory
    "TRANSFER_VIA_OPERATIONS" -> RefusalReason.TransferLeg
    "WORKSPACE_READ_ONLY" -> RefusalReason.ReadOnly(context.workspace)
    "VALIDATION_FAILED" -> wrongField(refusal)
    else -> RefusalReason.Unknown(refusal.traceId)
}

private fun accountArchived(write: Write, context: RefusedContext): RefusalReason {
    // What the entry is on already, it may stay on: that side is not the cause.
    val moved = when {
        write is Write.ReviseOperation && context.current is Operation ->
            write.accountIds.filterNot { it == context.current.account.id }

        write is Write.ReviseTransfer && context.current is Transfer -> listOfNotNull(
            write.content.source.accountId.takeIf { it != context.current.source.account.id },
            write.content.target.accountId.takeIf { it != context.current.target.account.id },
        )

        else -> write.accountIds
    }
    val name = moved.firstNotNullOfOrNull { id -> context.accounts.find { it.id == id && it.archived }?.name }
    val canPick = when (write) {
        is Write.CreateOperation, is Write.ReviseOperation, is Write.CreateTransfer, is Write.ReviseTransfer -> true
        else -> false
    }
    return RefusalReason.AccountArchived(name, canPick)
}

private fun categoryArchived(write: Write, context: RefusedContext): RefusalReason {
    val tree = context.categories
    fun archived(id: CategoryId?) = id?.let { tree[it] }?.takeIf { it.archived }?.name
    fun pick(id: CategoryId) = RefusalReason.CategoryArchived(archived(id), RefusalReason.CategoryFix.PICK)
    return when (write) {
        is Write.CreateOperation -> pick(write.content.categoryId)

        is Write.ReviseOperation -> if ((context.current as? Operation)?.category?.id == write.content.categoryId) {
            RefusalReason.CategoryArchived(null, RefusalReason.CategoryFix.PICK)
        } else {
            pick(write.content.categoryId)
        }

        is Write.CreateCategory -> pick(write.content.parentId)

        is Write.ReviseCategory -> archived(write.id)
            ?.let { RefusalReason.CategoryArchived(it, RefusalReason.CategoryFix.RESTORE_IT) }
            ?: pick(write.content.parentId)

        is Write.RestoreCategory ->
            RefusalReason.CategoryArchived(archived(tree[write.id]?.parentId), RefusalReason.CategoryFix.RESTORE_ABOVE)

        else -> RefusalReason.CategoryArchived(null, RefusalReason.CategoryFix.PICK)
    }
}

private fun notFound(write: Write, context: RefusedContext): RefusalReason {
    val own = write.thing
    val changes = !write.makes
    if (changes && !context.thingThere) return RefusalReason.Deleted(own)
    if (write.accountIds.any { id -> write !is Write.ReviseAccount && context.accounts.none { it.id == id } }) {
        return RefusalReason.Missing(RefusalReason.Thing.ACCOUNT)
    }
    if (write.categoryIds.any { context.categories[it] == null }) return RefusalReason.Missing(RefusalReason.Thing.CATEGORY)
    // All it names is here, so it is the thing itself that Core does not have.
    return if (changes) RefusalReason.Deleted(own) else RefusalReason.Missing(null)
}

private fun wrongField(refusal: Refusal): RefusalReason {
    val names = refusal.fields.map { it.substringAfterLast('.') to it }
    fun any(vararg wanted: String) = names.any { (last, whole) -> last in wanted || whole in wanted }
    val field = when {
        any("name") -> RefusalReason.Field.NAME
        any("accountId") -> RefusalReason.Field.ACCOUNT
        any("categoryId", "parentId") -> return RefusalReason.CategoryUnusable
        any("amount", "initialBalance", "value") -> RefusalReason.Field.AMOUNT
        any("occurredAt", "initialBalanceAt") -> RefusalReason.Field.DATE
        any("icon") -> RefusalReason.Field.ICON
        any("currency") -> RefusalReason.Field.CURRENCY
        else -> return RefusalReason.Unknown(refusal.traceId)
    }
    return RefusalReason.WrongField(field)
}

// The id of what the write makes or changes.
val Write.subjectId: String
    get() = when (this) {
        is Write.CreateOperation -> id.value
        is Write.ReviseOperation -> id.value
        is Write.CancelOperation -> id.value
        is Write.CreateTransfer -> id.value
        is Write.ReviseTransfer -> id.value
        is Write.CancelTransfer -> id.value
        is Write.CreateAccount -> id.value
        is Write.ReviseAccount -> id.value
        is Write.ArchiveAccount -> id.value
        is Write.RestoreAccount -> id.value
        is Write.CreateCategory -> id.value
        is Write.ReviseCategory -> id.value
        is Write.ArchiveCategory -> id.value
        is Write.RestoreCategory -> id.value
        is Write.RecordBalance -> id.value
        is Write.DeleteBalance -> id.value
    }

// Whether the write makes its thing, rather than changing one that is there.
val Write.makes: Boolean
    get() = when (this) {
        is Write.CreateOperation, is Write.CreateTransfer, is Write.CreateAccount,
        is Write.CreateCategory, is Write.RecordBalance,
        -> true

        else -> false
    }

val Write.thing: RefusalReason.Thing
    get() = when (this) {
        is Write.CreateOperation, is Write.ReviseOperation, is Write.CancelOperation -> RefusalReason.Thing.ENTRY
        is Write.CreateTransfer, is Write.ReviseTransfer, is Write.CancelTransfer -> RefusalReason.Thing.TRANSFER
        is Write.CreateAccount, is Write.ReviseAccount, is Write.ArchiveAccount, is Write.RestoreAccount -> RefusalReason.Thing.ACCOUNT
        is Write.CreateCategory, is Write.ReviseCategory, is Write.ArchiveCategory, is Write.RestoreCategory -> RefusalReason.Thing.CATEGORY
        is Write.RecordBalance, is Write.DeleteBalance -> RefusalReason.Thing.BALANCE
    }

// The accounts the write is made on or changes, as far as it says.
private val Write.accountIds: List<AccountId>
    get() = when (this) {
        is Write.CreateOperation -> listOf(content.accountId)
        is Write.ReviseOperation -> listOf(content.accountId)
        is Write.CreateTransfer -> listOf(content.source.accountId, content.target.accountId)
        is Write.ReviseTransfer -> listOf(content.source.accountId, content.target.accountId)
        is Write.ReviseAccount -> listOf(id)
        is Write.ArchiveAccount -> listOf(id)
        is Write.RestoreAccount -> listOf(id)
        is Write.RecordBalance -> listOf(accountId)
        is Write.DeleteBalance -> listOf(accountId)
        else -> emptyList()
    }

private val Write.categoryIds: List<CategoryId>
    get() = when (this) {
        is Write.CreateOperation -> listOf(content.categoryId)
        is Write.ReviseOperation -> listOf(content.categoryId)
        is Write.CreateCategory -> listOf(content.parentId)
        is Write.ReviseCategory -> listOf(content.parentId)
        else -> emptyList()
    }
