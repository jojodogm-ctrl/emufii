package eu.emufii.app.library

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object RomFileLocation {
    enum class Result { Opened, Unavailable, NoFileManager }

    fun available(rom: Rom): Boolean = rom.uri.scheme == "content"

    suspend fun reveal(context: Context, rom: Rom): Result {
        withContext(Dispatchers.IO) {
            try {
                parent(context, rom.uri)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        } ?: return Result.Unavailable

        // DocumentsUI accepts a file URI with the directory MIME type and opens its parent.
        for (name in listOf("com.google.android.documentsui", "com.android.documentsui")) {
            if (start(context, view(rom.uri).setPackage(name))) return Result.Opened
        }
        return Result.NoFileManager
    }

    private fun parent(context: Context, uri: Uri): Uri? {
        if (uri.scheme != "content" || !DocumentsContract.isDocumentUri(context, uri)) return null
        val resolver = context.contentResolver
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use {
            if (!it.moveToFirst() || it.isNull(0) || it.getString(0) == DocumentsContract.Document.MIME_TYPE_DIR) return null
        } ?: return null
        val path = DocumentsContract.findDocumentPath(resolver, uri)?.path ?: return null
        if (path.size < 2 || path.last() != DocumentsContract.getDocumentId(uri)) return null
        val parentId = path[path.lastIndex - 1]
        return if (DocumentsContract.isTreeUri(uri)) DocumentsContract.buildDocumentUriUsingTree(uri, parentId)
        else DocumentsContract.buildDocumentUri(uri.authority, parentId)
    }

    private fun view(uri: Uri): Intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
