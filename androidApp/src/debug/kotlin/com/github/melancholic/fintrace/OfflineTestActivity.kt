package com.github.melancholic.fintrace

import android.app.Activity
import android.os.Bundle
import android.util.Log
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.CategoryContent
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.InitialBalance
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.Transfer
import com.github.melancholic.fintrace.core.domain.TransferContent
import com.github.melancholic.fintrace.core.domain.TransferId
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.newId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

private const val WORKSPACE = "Offline test"
private const val TAG = "offline-test"

// 7.6c's writes through the app's own queue, into the workspace "Offline test" and no other:
// adb shell am start -n com.github.melancholic.fintrace/.OfflineTestActivity --es step prepare
// Steps: prepare (online), write (in airplane mode), show, sync.
class OfflineTestActivity : Activity() {
    private val koin get() = KoinPlatform.getKoin()
    private val ledger by lazy { koin.get<Ledger>() }
    private val outbox by lazy { koin.get<Outbox>() }
    private val sync by lazy { koin.get<Sync>() }
    private val clock by lazy { koin.get<PhoneClock>() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val step = intent.getStringExtra("step")
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val workspace =
                    ledger.workspaces().first().singleOrNull { it.name == WORKSPACE } ?: error("no single workspace '$WORKSPACE'")
                when (step) {
                    "prepare" -> prepare(workspace)
                    "write" -> write(workspace)
                    "sync" -> log("state ${sync.run()}")
                    "show" -> Unit
                    else -> error("unknown step $step")
                }
                show(workspace)
                log("$step done")
            } catch (e: Exception) {
                log("$step failed: $e")
            }
        }
        finish()
    }

    private fun log(text: String) = Log.i(TAG, text)

    private suspend fun Workspace.submit(write: Write) {
        outbox.submit(id, write)
        log("write ${write::class.simpleName}")
        // Core dates by the second, and the order in the feed is by date.
        delay(1_100)
    }

    private fun units(value: Int) = Amount(value * 10_000L)

    private suspend fun Workspace.account(name: String) = ledger.accounts(id).first().single { it.name == name }.id

    private suspend fun Workspace.category(name: String) = ledger.categories(id).first().all.single { it.name == name }.id

    private suspend fun Workspace.root() = ledger.categories(id).first().root(Kind.EXPENSE).id

    private suspend fun Workspace.operation(comment: String) = ledger.feed(id, 1_000).first().items
        .filterIsInstance<Operation>().single { it.comment == comment }.id

    private suspend fun Workspace.transfer(comment: String) = ledger.feed(id, 1_000).first().items
        .filterIsInstance<Transfer>().single { it.comment == comment }.id

    private fun spent(
        account: AccountId,
        category: CategoryId,
        amount: Int,
        comment: String,
        at: OccurredAt = clock.now(),
        kind: Kind = Kind.EXPENSE,
    ) = OperationContent(account, category, kind, units(amount), at, comment)

    private fun moved(
        from: AccountId,
        to: AccountId,
        amount: Int,
        comment: String
    ) = TransferContent(TransferContent.Leg(from, units(amount)), TransferContent.Leg(to, units(amount)), clock.now(), comment)

    // What the offline writes change, archive and delete.
    private suspend fun prepare(workspace: Workspace) = with(workspace) {
        check(ledger.accounts(id).first().isEmpty()) { "prepared already" }
        val root = root()
        listOf("P-main" to 1_000, "P-second" to 500, "P-closing" to 50, "P-closed" to 20).forEach { (name, value) ->
            submit(Write.CreateAccount(AccountId(newId()), name, "EUR", null, InitialBalance(units(value), clock.now())))
        }
        listOf("P-food", "P-old", "P-older", "P-renamed").forEach {
            submit(Write.CreateCategory(CategoryId(newId()), Kind.EXPENSE, CategoryContent(root, it, null)))
        }
        val main = account("P-main")
        val food = category("P-food")
        submit(Write.CreateOperation(OperationId(newId()), spent(main, food, 10, "P-revised")))
        submit(Write.CreateOperation(OperationId(newId()), spent(main, food, 11, "P-cancelled")))
        submit(Write.CreateTransfer(TransferId(newId()), moved(main, account("P-second"), 12, "P-t-revised")))
        submit(Write.CreateTransfer(TransferId(newId()), moved(main, account("P-second"), 13, "P-t-cancelled")))
        submit(Write.RecordBalance(AnchorId(newId()), account("P-second"), units(530), clock.now()))
        submit(Write.ArchiveAccount(account("P-closed")))
        submit(Write.ArchiveCategory(category("P-older")))
    }

    // One of every kind, none of them changing an unsent one: each must reach Core by itself.
    private suspend fun write(workspace: Workspace) = with(workspace) {
        val root = root()
        val main = account("P-main")
        val second = account("P-second")
        val food = category("P-food")
        submit(Write.DeleteBalance(ledger.recordedBalances(second).first().first().id, second))
        val account = AccountId(newId())
        submit(Write.CreateAccount(account, "W-new", "EUR", null, InitialBalance(units(300), clock.now())))
        val category = CategoryId(newId())
        submit(Write.CreateCategory(category, Kind.EXPENSE, CategoryContent(food, "W-child", null)))
        submit(Write.CreateOperation(OperationId(newId()), spent(account, category, 21, "W-before")))
        submit(Write.RecordBalance(AnchorId(newId()), account, units(250), clock.now()))
        submit(Write.CreateOperation(OperationId(newId()), spent(account, category, 22, "W-after")))
        val others = ledger.categories(id).first().others(Kind.INCOME).id
        submit(Write.CreateOperation(OperationId(newId()), spent(main, others, 100, "W-income", kind = Kind.INCOME)))
        submit(Write.ReviseOperation(operation("P-revised"), spent(main, category, 33, "W-revised")))
        submit(Write.CancelOperation(operation("P-cancelled")))
        submit(Write.CreateTransfer(TransferId(newId()), moved(account, main, 40, "W-transfer")))
        submit(Write.ReviseTransfer(transfer("P-t-revised"), moved(second, main, 41, "W-t-revised")))
        submit(Write.CancelTransfer(transfer("P-t-cancelled")))
        submit(Write.ReviseAccount(second, "W-second", null))
        submit(Write.ArchiveAccount(account("P-closing")))
        submit(Write.RestoreAccount(account("P-closed")))
        submit(Write.ReviseCategory(category("P-renamed"), CategoryContent(root, "W-renamed", null)))
        submit(Write.ArchiveCategory(category("P-old")))
        submit(Write.RestoreCategory(category("P-older")))
    }

    private suspend fun show(workspace: Workspace) {
        ledger.accounts(workspace.id).first().sortedBy { it.id.value }.forEach {
            log(
                "account ${it.id.value} ${it.name} archived=${it.archived} ${it.balance.amount.tenThousandths} estimated=${it.balance.estimated} waiting=${it.balance.waiting}"
            )
        }
        ledger.categories(workspace.id).first().all.filter { it.system == null }.sortedBy { it.id.value }.forEach {
            log("category ${it.id.value} ${it.name} parent=${it.parentId?.value} archived=${it.archived}")
        }
        ledger.feed(workspace.id, 1_000).first().items.forEach { log("entry $it") }
        ledger.accounts(workspace.id).first().forEach { account ->
            ledger.recordedBalances(account.id).first().forEach { log("balance ${account.name} $it") }
        }
        log("refused ${outbox.refused().first().map { it.write::class.simpleName + " " + it.refusal.code }}")
    }
}
