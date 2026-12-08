package org.mercurio.client.feature.entry.wiring

import android.Manifest
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.mercurio.client.feature.entry.presentation.MessageImageExport
import org.mercurio.client.feature.entry.presentation.MessageImageSaveResult
import org.mercurio.client.feature.entry.presentation.MessageImageShareResult
import java.io.File
import java.io.IOException

/**
 * Writes a Message image to the device media store and shares it through the declared file provider.
 *
 * A save inserts exactly one row under `Pictures/Mercurio` and reports where it landed. Below API 29
 * the media store needs the storage permission, so a missing grant is reported as its own outcome
 * instead of a silent failure. A share writes the accepted bytes to the app's cache, hands out a
 * read-only content URI, and names no app-external path.
 */
class AndroidMessageImageExport(
    context: Context,
    private val uriForFile: (File) -> Uri = { file -> fileProviderUri(context, file) },
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val context = context.applicationContext

    @Suppress("SwallowedException")
    suspend fun save(export: MessageImageExport): MessageImageSaveResult =
        withContext(dispatcher) {
            if (!canSave()) return@withContext MessageImageSaveResult.PermissionDenied
            try {
                insertImage(export, saveContentValues(export, Build.VERSION.SDK_INT))
            } catch (error: IOException) {
                MessageImageSaveResult.Failed
            } catch (error: SecurityException) {
                MessageImageSaveResult.PermissionDenied
            }
        }

    @Suppress("SwallowedException")
    suspend fun share(export: MessageImageExport): MessageImageShareResult =
        withContext(dispatcher) {
            try {
                val file = writeShareFile(export)
                context.startActivity(shareChooser(uriForFile(file), export.mediaType))
                MessageImageShareResult.Shared
            } catch (error: IOException) {
                MessageImageShareResult.Failed
            } catch (error: SecurityException) {
                MessageImageShareResult.Failed
            }
        }

    private fun insertImage(
        export: MessageImageExport,
        values: ContentValues,
    ): MessageImageSaveResult {
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri == null || !resolver.write(uri, export.bytes)) {
            uri?.let { resolver.delete(it, null, null) }
            return MessageImageSaveResult.Failed
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            resolver.update(uri, publishValues(), null, null)
        }
        return MessageImageSaveResult.Saved(SAVED_LOCATION)
    }

    private fun ContentResolver.write(
        uri: Uri,
        bytes: ByteArray,
    ): Boolean {
        val output = openOutputStream(uri) ?: return false
        return runCatching { output.use { stream -> stream.write(bytes) } }.isSuccess
    }

    private fun publishValues(): ContentValues = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }

    /** Whether a save can write without the runtime storage grant. */
    fun canSave(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    private fun writeShareFile(export: MessageImageExport): File {
        val directory = File(context.cacheDir, SHARE_DIRECTORY_NAME)
        check(directory.isDirectory || directory.mkdirs()) { "Could not prepare the image share." }
        return File(directory, export.fileName).apply { writeBytes(export.bytes) }
    }

    private fun shareChooser(
        uri: Uri,
        mediaType: String,
    ): Intent {
        val share =
            Intent(Intent.ACTION_SEND).apply {
                type = mediaType.substringBefore(';').trim()
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        return Intent
            .createChooser(share, context.getString(R.string.chat_image_share_chooser))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    internal companion object {
        const val FILE_PROVIDER_AUTHORITY_SUFFIX = ".diagnostics"
        const val SHARE_DIRECTORY_NAME = "images"
        const val SAVED_LOCATION = "Pictures/Mercurio"

        private fun fileProviderUri(
            context: Context,
            file: File,
        ): Uri = FileProvider.getUriForFile(context, "${context.packageName}$FILE_PROVIDER_AUTHORITY_SUFFIX", file)
    }
}

/** The media-store row one save inserts, written for the platform version that reads it. */
internal fun saveContentValues(
    export: MessageImageExport,
    sdkInt: Int,
): ContentValues =
    ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, export.fileName)
        put(MediaStore.Images.Media.MIME_TYPE, export.mediaType.substringBefore(';').trim())
        if (sdkInt >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.RELATIVE_PATH, AndroidMessageImageExport.SAVED_LOCATION)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    }
