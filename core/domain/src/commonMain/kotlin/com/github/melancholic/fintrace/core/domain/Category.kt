package com.github.melancholic.fintrace.core.domain

import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
enum class Kind { INCOME, EXPENSE }

data class Category(
    val id: CategoryId,
    val parentId: CategoryId?,
    val name: String,
    val kind: Kind,
    val icon: String?,
    val archived: Boolean,
    val system: SystemCategory?,
    val touchedAt: Instant?,
    val pending: Boolean,
)

enum class SystemCategory { INCOME_ROOT, INCOME_OTHERS, EXPENSE_ROOT, EXPENSE_OTHERS }
