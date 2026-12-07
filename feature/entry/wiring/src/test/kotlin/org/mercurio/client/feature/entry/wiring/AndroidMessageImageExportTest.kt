package org.mercurio.client.feature.entry.wiring

import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.presentation.MessageImageExport
import org.mercurio.client.feature.entry.presentation.MessageImageSaveResult
import org.mercurio.client.feature.entry.presentation.MessageImageShareResult
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidMessageImageExportTest {
    private val application = RuntimeEnvironment.getApplication()

    @Test
    fun a_save_row_names_the_file_its_type_the_album_and_the_pending_flag() {
        val values = saveContentValues(export(), 35)

        assertEquals("mercurio-chart.png", values.getAsString(MediaStore.Images.Media.DISPLAY_NAME))
        assertEquals("image/png", values.getAsString(MediaStore.Images.Media.MIME_TYPE))
        assertEquals("Pictures/Mercurio", values.getAsString(MediaStore.Images.Media.RELATIVE_PATH))
        assertEquals(1, values.getAsInteger(MediaStore.Images.Media.IS_PENDING))
    }

    @Test
    fun a_save_row_below_api_29_carries_no_relative_path() {
        val values = saveContentValues(export(), 28)

        assertNull(values.getAsString(MediaStore.Images.Media.RELATIVE_PATH))
        assertEquals("mercurio-chart.png", values.getAsString(MediaStore.Images.Media.DISPLAY_NAME))
    }

    @Test
    @Config(sdk = [28])
    fun a_save_below_api_29_without_the_storage_permission_is_denied() =
        runTest {
            val exporter = AndroidMessageImageExport(application, uriForFile = { file -> Uri.fromFile(file) })

            val result = exporter.save(export())

            assertEquals(MessageImageSaveResult.PermissionDenied, result)
        }

    @Test
    fun a_share_writes_the_bytes_into_the_declared_cache_directory() =
        runTest {
            val exported = mutableListOf<File>()
            val exporter =
                AndroidMessageImageExport(
                    application,
                    uriForFile = { file ->
                        exported += file
                        Uri.parse("content://test.provider/images/${file.name}")
                    },
                )

            val result = exporter.share(export())

            assertEquals(MessageImageShareResult.Shared, result)
            val file = exported.single()
            assertEquals("images", file.parentFile?.name)
            assertEquals("mercurio-chart.png", file.name)
            assertEquals(listOf<Byte>(1, 2, 3), file.readBytes().toList())
        }

    @Test
    fun a_share_offers_a_read_only_content_uri_through_a_chooser() =
        runTest {
            val exporter =
                AndroidMessageImageExport(
                    application,
                    uriForFile = { file -> Uri.parse("content://test.provider/images/${file.name}") },
                )

            exporter.share(export())

            val chooser = shadowOf(application).nextStartedActivity
            assertEquals(Intent.ACTION_CHOOSER, chooser.action)
            val share = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            assertEquals(Intent.ACTION_SEND, share?.action)
            assertEquals("image/png", share?.type)
            assertEquals(
                "content://test.provider/images/mercurio-chart.png",
                share?.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.toString(),
            )
            assertTrue((share?.flags ?: 0) and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertTrue(chooser.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        }

    private fun export(): MessageImageExport =
        MessageImageExport(
            bytes = byteArrayOf(1, 2, 3),
            mediaType = "image/png",
            fileName = "mercurio-chart.png",
        )
}
