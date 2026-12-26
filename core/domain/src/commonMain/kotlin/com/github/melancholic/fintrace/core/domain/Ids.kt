package com.github.melancholic.fintrace.core.domain

import kotlinx.serialization.Serializable
import kotlin.jvm.JvmInline
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@JvmInline
@Serializable
value class WorkspaceId(
    val value: String
)

@JvmInline
@Serializable
value class AccountId(
    val value: String
)

@JvmInline
@Serializable
value class CategoryId(
    val value: String
)

@JvmInline
@Serializable
value class OperationId(
    val value: String
)

@JvmInline
@Serializable
value class TransferId(
    val value: String
)

@JvmInline
@Serializable
value class AnchorId(
    val value: String
)

@JvmInline
value class WriteId(
    val seq: Long
)

@OptIn(ExperimentalUuidApi::class)
fun newId(): String = Uuid.generateV7().toString()
