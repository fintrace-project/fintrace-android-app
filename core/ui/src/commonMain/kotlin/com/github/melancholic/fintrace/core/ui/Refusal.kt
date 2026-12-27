package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.RefusalReason
import com.github.melancholic.fintrace.core.domain.RefusalReason.CategoryFix
import com.github.melancholic.fintrace.core.domain.RefusalReason.Field
import com.github.melancholic.fintrace.core.domain.RefusalReason.Thing
import com.github.melancholic.fintrace.core.ui.resources.Res
import com.github.melancholic.fintrace.core.ui.resources.form_not_refused
import com.github.melancholic.fintrace.core.ui.resources.refusal_account_archived
import com.github.melancholic.fintrace.core.ui.resources.refusal_account_archived_fixed
import com.github.melancholic.fintrace.core.ui.resources.refusal_account_archived_fixed_unnamed
import com.github.melancholic.fintrace.core.ui.resources.refusal_account_archived_form
import com.github.melancholic.fintrace.core.ui.resources.refusal_account_archived_form_unnamed
import com.github.melancholic.fintrace.core.ui.resources.refusal_account_archived_unnamed
import com.github.melancholic.fintrace.core.ui.resources.refusal_account_gone
import com.github.melancholic.fintrace.core.ui.resources.refusal_balance_deleted
import com.github.melancholic.fintrace.core.ui.resources.refusal_category_archived
import com.github.melancholic.fintrace.core.ui.resources.refusal_category_archived_above
import com.github.melancholic.fintrace.core.ui.resources.refusal_category_archived_above_unnamed
import com.github.melancholic.fintrace.core.ui.resources.refusal_category_archived_form
import com.github.melancholic.fintrace.core.ui.resources.refusal_category_archived_form_unnamed
import com.github.melancholic.fintrace.core.ui.resources.refusal_category_archived_itself
import com.github.melancholic.fintrace.core.ui.resources.refusal_category_archived_itself_unnamed
import com.github.melancholic.fintrace.core.ui.resources.refusal_category_archived_unnamed
import com.github.melancholic.fintrace.core.ui.resources.refusal_category_gone
import com.github.melancholic.fintrace.core.ui.resources.refusal_category_unusable
import com.github.melancholic.fintrace.core.ui.resources.refusal_entry_deleted
import com.github.melancholic.fintrace.core.ui.resources.refusal_field_account
import com.github.melancholic.fintrace.core.ui.resources.refusal_field_amount
import com.github.melancholic.fintrace.core.ui.resources.refusal_field_currency
import com.github.melancholic.fintrace.core.ui.resources.refusal_field_date
import com.github.melancholic.fintrace.core.ui.resources.refusal_field_icon
import com.github.melancholic.fintrace.core.ui.resources.refusal_field_name
import com.github.melancholic.fintrace.core.ui.resources.refusal_newer_balance
import com.github.melancholic.fintrace.core.ui.resources.refusal_newer_balance_form
import com.github.melancholic.fintrace.core.ui.resources.refusal_not_accepted
import com.github.melancholic.fintrace.core.ui.resources.refusal_not_newest_balance
import com.github.melancholic.fintrace.core.ui.resources.refusal_read_only
import com.github.melancholic.fintrace.core.ui.resources.refusal_reference
import com.github.melancholic.fintrace.core.ui.resources.refusal_something_gone
import com.github.melancholic.fintrace.core.ui.resources.refusal_system_category
import com.github.melancholic.fintrace.core.ui.resources.refusal_transfer_deleted
import com.github.melancholic.fintrace.core.ui.resources.refusal_transfer_leg
import com.github.melancholic.fintrace.core.ui.resources.refusal_unknown
import com.github.melancholic.fintrace.core.ui.resources.send_again
import com.github.melancholic.fintrace.core.ui.resources.time_on_send_again
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

// [inForm]: said over the form that corrects it, where the thing to do is in view.
@Composable
fun refusalText(reason: RefusalReason, inForm: Boolean = false): String {
    @Composable
    fun named(
        name: String?,
        with: StringResource,
        without: StringResource
    ) = if (name == null) stringResource(without) else stringResource(with, name)

    return when (reason) {
        is RefusalReason.AccountArchived -> when {
            !reason.canPick -> named(
                reason.name,
                Res.string.refusal_account_archived_fixed,
                Res.string.refusal_account_archived_fixed_unnamed,
            )

            inForm -> named(reason.name, Res.string.refusal_account_archived_form, Res.string.refusal_account_archived_form_unnamed)

            else -> named(reason.name, Res.string.refusal_account_archived, Res.string.refusal_account_archived_unnamed)
        }

        is RefusalReason.CategoryArchived -> when (reason.fix) {
            CategoryFix.PICK -> if (inForm) {
                named(reason.name, Res.string.refusal_category_archived_form, Res.string.refusal_category_archived_form_unnamed)
            } else {
                named(reason.name, Res.string.refusal_category_archived, Res.string.refusal_category_archived_unnamed)
            }

            CategoryFix.RESTORE_IT ->
                named(reason.name, Res.string.refusal_category_archived_itself, Res.string.refusal_category_archived_itself_unnamed)

            CategoryFix.RESTORE_ABOVE ->
                named(reason.name, Res.string.refusal_category_archived_above, Res.string.refusal_category_archived_above_unnamed)
        }

        is RefusalReason.Deleted -> stringResource(
            when (reason.thing) {
                Thing.ENTRY -> Res.string.refusal_entry_deleted
                Thing.TRANSFER -> Res.string.refusal_transfer_deleted
                Thing.ACCOUNT -> Res.string.refusal_account_gone
                Thing.CATEGORY -> Res.string.refusal_category_gone
                Thing.BALANCE -> Res.string.refusal_balance_deleted
            },
        )

        is RefusalReason.Missing -> stringResource(
            when (reason.thing) {
                Thing.ACCOUNT -> Res.string.refusal_account_gone
                Thing.CATEGORY -> Res.string.refusal_category_gone
                else -> Res.string.refusal_something_gone
            },
        )

        RefusalReason.NewerBalance ->
            stringResource(if (inForm) Res.string.refusal_newer_balance_form else Res.string.refusal_newer_balance)

        RefusalReason.NotNewestBalance -> stringResource(Res.string.refusal_not_newest_balance)

        RefusalReason.CategoryUnusable -> stringResource(Res.string.refusal_category_unusable)

        RefusalReason.SystemCategory -> stringResource(Res.string.refusal_system_category)

        RefusalReason.TransferLeg -> stringResource(Res.string.refusal_transfer_leg)

        is RefusalReason.ReadOnly -> stringResource(Res.string.refusal_read_only, reason.workspace)

        is RefusalReason.WrongField -> stringResource(
            when (reason.field) {
                Field.NAME -> Res.string.refusal_field_name
                Field.AMOUNT -> Res.string.refusal_field_amount
                Field.DATE -> Res.string.refusal_field_date
                Field.ICON -> Res.string.refusal_field_icon
                Field.CURRENCY -> Res.string.refusal_field_currency
                Field.ACCOUNT -> Res.string.refusal_field_account
            },
        )

        is RefusalReason.Unknown -> listOfNotNull(
            stringResource(Res.string.refusal_unknown),
            reason.reference?.let { stringResource(Res.string.refusal_reference, it) },
        ).joinToString("\n")
    }
}

// The words of a correcting form, shared by the features that have one.
@Composable
fun sendAgainText(): String = stringResource(Res.string.send_again)

@Composable
fun timeOnSendAgainText(): String = stringResource(Res.string.time_on_send_again)

@Composable
fun notRefusedText(): String = stringResource(Res.string.form_not_refused)

// On top of the form that corrects a refused write.
@Composable
fun RefusalNote(reason: RefusalReason) {
    Surface(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        shape = MaterialTheme.shapes.medium,
        color = FintraceTheme.colors.warningSoft,
        contentColor = FintraceTheme.colors.onWarningSoft,
    ) {
        Text(
            stringResource(Res.string.refusal_not_accepted, refusalText(reason, inForm = true)),
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
