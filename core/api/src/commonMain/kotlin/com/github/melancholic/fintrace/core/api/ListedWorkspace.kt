package com.github.melancholic.fintrace.core.api

import com.github.melancholic.fintrace.core.api.contract.WorkspaceResponse
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

sealed interface ListedWorkspace {
    val id: String

    data class Readable(
        val workspace: WorkspaceResponse,
    ) : ListedWorkspace {
        override val id get() = workspace.id
    }

    // Listed, but in words this version does not know.
    data class Unreadable(
        override val id: String,
    ) : ListedWorkspace
}

// Item by item: the generated list would fail whole over one workspace's new status.
fun listedWorkspaces(body: String): List<ListedWorkspace> =
    CoreJson.parseToJsonElement(body).jsonObject.getValue("items").jsonArray.map { item ->
        try {
            ListedWorkspace.Readable(CoreJson.decodeFromJsonElement<WorkspaceResponse>(item))
        } catch (_: SerializationException) {
            ListedWorkspace.Unreadable(item.jsonObject.getValue("id").jsonPrimitive.content)
        }
    }
