package com.github.melancholic.fintrace.feature.manage

import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.RefusalReason
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.WriteId
import com.github.melancholic.fintrace.core.ui.MoneySign
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

sealed interface RefusedState {
    data object Loading : RefusedState

    data object Empty : RefusedState

    data class Listed(
        val groups: List<RefusedGroup>,
        val today: LocalDate,
        val failed: Boolean = false, // the last send or discard did not happen
    ) : RefusedState {
        val cards: List<RefusedCard> get() = groups.flatMap { it.cards }
    }
}

data class RefusedGroup(
    val workspace: WorkspaceId,
    val name: String,
    val cards: List<RefusedCard>,
)

// One refused write and, under it, those a refused create holds back.
data class RefusedCard(
    val id: WriteId,
    val workspace: WorkspaceId,
    val workspaceName: String,
    val title: RefusedTitle,
    val at: LocalDateTime,
    val account: String?,
    val figures: List<RefusedFigure>,
    val reason: RefusalReason,
    val edit: RefusedEdit?,
    val resend: Boolean,
    val blocked: Blocked?,
    val waiting: List<RefusedWaiting>,
    val waitingCount: Int, // those not listed here too
)

data class RefusedWaiting(
    val id: WriteId,
    val title: RefusedTitle,
    val figures: List<RefusedFigure>,
    val waitsFor: String,
    val expense: Boolean,
)

data class RefusedTitle(
    val action: RefusedAction,
    val thing: RefusalReason.Thing,
    val name: String?, // null: the thing is not known any more
    val picture: RefusedPicture,
)

enum class RefusedAction { NEW, CHANGE, DELETE, ARCHIVE, RESTORE }

data class RefusedFigure(
    val money: Money,
    val sign: MoneySign,
)

sealed interface RefusedPicture {
    data class Category(
        val id: String,
        val name: String,
        val icon: String?,
        val account: Entity? = null,
    ) : RefusedPicture

    data class Entity(
        val id: String,
        val name: String,
        val icon: String?,
    ) : RefusedPicture

    data object Balance : RefusedPicture

    data object Transfer : RefusedPicture

    data object Unknown : RefusedPicture
}

// Why nothing of it can be edited here.
enum class Blocked { GONE, READ_ONLY }

// The form that can correct the write of [id].
sealed interface RefusedEdit {
    val id: WriteId

    data class Entry(
        override val id: WriteId,
        val transfer: Boolean
    ) : RefusedEdit

    data class Account(
        override val id: WriteId
    ) : RefusedEdit

    data class Category(
        override val id: WriteId
    ) : RefusedEdit

    data class Balance(
        override val id: WriteId,
        val account: AccountId
    ) : RefusedEdit
}
