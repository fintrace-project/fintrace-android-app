package com.github.melancholic.fintrace.feature.manage

import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.RefusalReason
import com.github.melancholic.fintrace.core.domain.RefusedContext
import com.github.melancholic.fintrace.core.domain.RefusedWrite
import com.github.melancholic.fintrace.core.domain.TransferContent
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.WriteId
import com.github.melancholic.fintrace.core.domain.contextOf
import com.github.melancholic.fintrace.core.domain.makes
import com.github.melancholic.fintrace.core.domain.refusalReason
import com.github.melancholic.fintrace.core.domain.thing
import com.github.melancholic.fintrace.core.ui.MoneySign
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDateTime
import kotlin.time.Instant

// By workspace name, each in the order the writes were made.
internal suspend fun refusedGroups(
    refused: List<RefusedWrite>,
    ledger: Ledger,
    clock: PhoneClock
): List<RefusedGroup> = refused
    .groupBy { it.workspace.id }
    .map { (id, writes) ->
        val names = Names(writes, ledger)
        RefusedGroup(id, writes.first().workspace.name, names.cards(writes.sortedBy { it.id.seq }, clock))
    }
    .sortedWith(compareBy({ it.name.lowercase() }, { it.workspace.value }))

private class Thing(
    val title: RefusedTitle,
    val figures: List<RefusedFigure> = emptyList(),
    val at: OccurredAt? = null,
    val account: String? = null,
    val expense: Boolean = false,
)

// What a workspace's refused writes name: in the ledger, or made by one of them and so not in it.
private class Names(
    private val refused: List<RefusedWrite>,
    private val ledger: Ledger,
) {
    private val workspace: WorkspaceId = refused.first().workspace.id
    private lateinit var context: RefusedContext

    private val madeAccounts = refused.mapNotNull { it.write as? Write.CreateAccount }.associateBy { it.id }
    private val madeCategories = refused.mapNotNull { it.write as? Write.CreateCategory }.associateBy { it.id }

    private fun account(id: AccountId): Account? = context.accounts.find { it.id == id }

    private fun accountName(id: AccountId) = account(id)?.name ?: madeAccounts[id]?.name

    private fun currency(id: AccountId) = account(id)?.currency ?: madeAccounts[id]?.currency

    private fun categoryName(id: CategoryId) = context.categories[id]?.name ?: madeCategories[id]?.content?.name

    private fun categoryIcon(id: CategoryId) = context.categories[id]?.icon ?: madeCategories[id]?.content?.icon

    private fun accountPicture(id: AccountId) = accountName(id)?.let {
        RefusedPicture.Entity(id.value, it, account(id)?.icon ?: madeAccounts[id]?.icon)
    }

    private fun figure(
        amount: Amount,
        account: AccountId,
        sign: MoneySign = MoneySign.OWN
    ) = RefusedFigure(Money(amount, currency(account).orEmpty()), sign)

    suspend fun cards(writes: List<RefusedWrite>, clock: PhoneClock): List<RefusedCard> {
        val things = writes.associate { write ->
            context = ledger.contextOf(write)
            write.id to (thingOf(write.write) to context)
        }
        val ids = writes.map { it.id }.toSet()
        val behind = writes.filter { it.waitsFor in ids }.groupBy { it.waitsFor }

        fun below(id: WriteId): List<RefusedWrite> = behind[id].orEmpty().flatMap { listOf(it) + below(it.id) }

        return writes.filterNot { it.waitsFor in ids }.map { root ->
            val (thing, seen) = things.getValue(root.id)
            context = seen
            val reason = refusalReason(root.write, root.refusal, seen)
            val gone = root.workspace.gone
            val writable = root.workspace.writable
            val edit = edit(root, reason)
            RefusedCard(
                id = root.id,
                workspace = workspace,
                workspaceName = root.workspace.name,
                title = thing.title,
                at = thing.at?.local ?: clock.local(root.madeAt),
                account = thing.account,
                figures = thing.figures,
                reason = reason,
                edit = edit.takeIf { writable },
                resend = !gone && reason.resendHelps,
                blocked = when {
                    gone -> Blocked.GONE
                    !writable && edit != null -> Blocked.READ_ONLY
                    else -> null
                },
                waiting = below(root.id).sortedBy { it.id.seq }.map { waiting ->
                    val (own, _) = things.getValue(waiting.id)
                    val (awaited, _) = things.getValue(checkNotNull(waiting.waitsFor))
                    RefusedWaiting(waiting.id, own.title, own.figures, awaited.title.name.orEmpty(), own.expense)
                },
                waitingCount = root.waiting,
            )
        }
    }

    // The form that could put it right, had the workspace taken writes.
    private fun edit(refused: RefusedWrite, reason: RefusalReason): RefusedEdit? {
        if (reason is RefusalReason.Deleted || reason == RefusalReason.SystemCategory || reason == RefusalReason.TransferLeg) return null
        val id = refused.id
        val write = refused.write
        if (!write.makes && !context.thingThere) return null
        fun live(account: AccountId) = account(account)?.archived == false
        return when (write) {
            is Write.CreateOperation, is Write.ReviseOperation -> RefusedEdit.Entry(id, transfer = false)

            is Write.CreateTransfer, is Write.ReviseTransfer -> RefusedEdit.Entry(id, transfer = true)

            is Write.CreateAccount -> RefusedEdit.Account(id)

            is Write.ReviseAccount -> RefusedEdit.Account(id).takeIf { live(write.id) }

            is Write.CreateCategory -> RefusedEdit.Category(id)

            is Write.ReviseCategory ->
                RefusedEdit.Category(id).takeIf { context.categories[write.id]?.let { !it.archived && it.system == null } == true }

            is Write.RecordBalance -> RefusedEdit.Balance(id, write.accountId).takeIf { live(write.accountId) }

            else -> null
        }
    }

    private suspend fun thingOf(write: Write): Thing = when (write) {
        is Write.CreateOperation -> operation(RefusedAction.NEW, write.content)

        is Write.ReviseOperation -> operation(RefusedAction.CHANGE, write.content)

        is Write.CancelOperation -> operation(
            RefusedAction.DELETE,
            ledger.operation(write.id)?.let {
                OperationContent(it.account.id, it.category.id, it.kind, it.amount, it.at, it.comment)
            }
        )

        is Write.CreateTransfer -> transfer(RefusedAction.NEW, write.content)

        is Write.ReviseTransfer -> transfer(RefusedAction.CHANGE, write.content)

        is Write.CancelTransfer -> transfer(
            RefusedAction.DELETE,
            ledger.transfer(write.id)?.let {
                TransferContent(
                    TransferContent.Leg(it.source.account.id, it.source.amount),
                    TransferContent.Leg(it.target.account.id, it.target.amount),
                    it.at,
                    it.comment,
                )
            }
        )

        is Write.CreateAccount -> Thing(
            accountTitle(RefusedAction.NEW, write.id, write.name, write.icon),
            listOfNotNull(write.initialBalance?.let { figure(it.value, write.id) }),
        )

        // Called what it is called now: that is what the reader knows it by.
        is Write.ReviseAccount -> Thing(accountTitle(RefusedAction.CHANGE, write.id, accountName(write.id), write.icon))

        is Write.ArchiveAccount -> Thing(accountTitle(RefusedAction.ARCHIVE, write.id, accountName(write.id), null))

        is Write.RestoreAccount -> Thing(accountTitle(RefusedAction.RESTORE, write.id, accountName(write.id), null))

        is Write.CreateCategory -> Thing(categoryTitle(RefusedAction.NEW, write.id, write.content.name, write.content.icon))

        is Write.ReviseCategory -> Thing(
            categoryTitle(RefusedAction.CHANGE, write.id, categoryName(write.id), write.content.icon),
        )

        is Write.ArchiveCategory -> Thing(categoryTitle(RefusedAction.ARCHIVE, write.id, categoryName(write.id), null))

        is Write.RestoreCategory -> Thing(categoryTitle(RefusedAction.RESTORE, write.id, categoryName(write.id), null))

        is Write.RecordBalance -> Thing(
            balanceTitle(RefusedAction.NEW, write.accountId),
            listOfNotNull(figure(write.value, write.accountId)),
            write.at,
        )

        is Write.DeleteBalance -> {
            val balance = ledger.recordedBalances(write.accountId).first().find { it.id == write.id }
            Thing(
                balanceTitle(RefusedAction.DELETE, write.accountId),
                listOfNotNull(balance?.let { figure(it.value, write.accountId) }),
                balance?.at,
            )
        }
    }

    // [content] is null where the entry to delete is not here any more.
    private fun operation(action: RefusedAction, content: OperationContent?): Thing {
        if (content == null) {
            return Thing(RefusedTitle(action, RefusalReason.Thing.ENTRY, null, RefusedPicture.Unknown))
        }
        val name = categoryName(content.categoryId)
        val picture = name?.let {
            RefusedPicture.Category(content.categoryId.value, it, categoryIcon(content.categoryId), accountPicture(content.accountId))
        }
        val sign = if (content.kind == Kind.INCOME) MoneySign.PLUS else MoneySign.MINUS
        return Thing(
            RefusedTitle(action, RefusalReason.Thing.ENTRY, name, picture ?: RefusedPicture.Unknown),
            listOfNotNull(figure(content.amount, content.accountId, sign)),
            content.at,
            accountName(content.accountId),
            expense = content.kind == Kind.EXPENSE,
        )
    }

    private fun transfer(action: RefusedAction, content: TransferContent?): Thing {
        if (content == null) {
            return Thing(RefusedTitle(action, RefusalReason.Thing.TRANSFER, null, RefusedPicture.Transfer))
        }
        val source = accountName(content.source.accountId)
        val target = accountName(content.target.accountId)
        val name = if (source == null || target == null) null else "$source → $target"
        val same = currency(content.source.accountId) == currency(content.target.accountId) &&
            content.source.amount == content.target.amount
        return Thing(
            RefusedTitle(action, RefusalReason.Thing.TRANSFER, name, RefusedPicture.Transfer),
            listOfNotNull(
                figure(content.source.amount, content.source.accountId),
                figure(content.target.amount, content.target.accountId).takeUnless { same },
            ),
            content.at,
        )
    }

    private fun accountTitle(
        action: RefusedAction,
        id: AccountId,
        name: String?,
        icon: String?
    ) = RefusedTitle(
        action,
        RefusalReason.Thing.ACCOUNT,
        name,
        if (name == null) RefusedPicture.Unknown else RefusedPicture.Entity(id.value, name, icon ?: account(id)?.icon),
    )

    private fun categoryTitle(
        action: RefusedAction,
        id: CategoryId,
        name: String?,
        icon: String?
    ) = RefusedTitle(
        action,
        RefusalReason.Thing.CATEGORY,
        name,
        if (name == null) RefusedPicture.Unknown else RefusedPicture.Category(id.value, name, icon ?: categoryIcon(id)),
    )

    private fun balanceTitle(action: RefusedAction, account: AccountId) =
        RefusedTitle(action, RefusalReason.Thing.BALANCE, accountName(account), RefusedPicture.Balance)
}

// A moment as the phone would have shown it then.
private fun PhoneClock.local(instant: Instant): LocalDateTime {
    val micros = instant.epochSeconds * 1_000_000 + instant.nanosecondsOfSecond / 1_000
    val near = OccurredAt(micros, now().offset).local
    return OccurredAt(micros, at(near).offset).local
}
