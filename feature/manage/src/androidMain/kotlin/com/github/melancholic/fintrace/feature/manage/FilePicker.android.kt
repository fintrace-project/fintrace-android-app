package com.github.melancholic.fintrace.feature.manage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.github.melancholic.fintrace.core.domain.ImportFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.RawSource
import kotlinx.io.asSource
import java.io.FileNotFoundException

@Composable
internal actual fun rememberFilePicker(onPicked: (ImportFile) -> Unit): (() -> Unit)? {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        // Describing a cloud document may go to the network.
        if (uri != null) scope.launch { onPicked(withContext(Dispatchers.IO) { PickedDocument(context, uri) }) }
    }
    // A dump has no type a phone knows it by.
    return { picker.launch(arrayOf("*/*")) }
}

// Read through the access the picker gave, which ends with the task: opening may fail later.
private class PickedDocument(
    private val context: Context,
    private val uri: Uri,
) : ImportFile {
    override val name: String
    override val size: Long?

    init {
        var named: String? = null
        var bytes: Long? = null
        // A provider that will not describe the file may still open it, or say why not then.
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use {
                    if (it.moveToFirst()) {
                        named = it.getString(0)
                        if (!it.isNull(1)) bytes = it.getLong(1)
                    }
                }
        }
        name = named ?: uri.lastPathSegment.orEmpty()
        size = bytes
    }

    override fun open(): RawSource = (context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()).asSource()
}
