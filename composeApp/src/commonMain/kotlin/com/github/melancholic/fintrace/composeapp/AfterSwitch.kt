package com.github.melancholic.fintrace.composeapp

import com.github.melancholic.fintrace.core.domain.WorkspaceId

// What to show once another workspace's pages have replaced these: opening one drops every back stack.
internal class AfterSwitch {
    private var pending: Pair<WorkspaceId, List<Any>>? = null

    fun show(workspace: WorkspaceId, routes: List<Any>) {
        pending = workspace to routes
    }

    fun cancel() {
        pending = null
    }

    // Once, and only for the pages of that workspace.
    fun take(workspace: WorkspaceId?): List<Any> {
        // None is open: signed out, so the switch will not be seen through.
        if (workspace == null) pending = null
        val (of, routes) = pending ?: return emptyList()
        if (of != workspace) return emptyList()
        pending = null
        return routes
    }
}
