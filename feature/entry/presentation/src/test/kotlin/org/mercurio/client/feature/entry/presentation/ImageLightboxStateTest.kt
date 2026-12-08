package org.mercurio.client.feature.entry.presentation

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageLightboxStateTest {
    @Test
    fun a_fitted_zoom_reports_no_factor_and_no_pan() {
        val zoom = ImageZoom()

        assertTrue(zoom.isFitted)
        assertEquals(Offset.Zero, zoom.offset)
        assertEquals("1.0×", zoom.factorText)
    }

    @Test
    fun a_pinch_above_the_fit_scale_zooms_and_states_its_factor() {
        val zoom = ImageZoom().zoomedBy(factor = 2f, viewport = VIEWPORT, image = IMAGE)

        assertEquals(2f, zoom.scale)
        assertFalse(zoom.isFitted)
        assertEquals("2.0×", zoom.factorText)
    }

    @Test
    fun a_pinch_never_shrinks_below_the_fit_scale_or_grows_past_the_cap() {
        assertEquals(MIN_ZOOM, ImageZoom().zoomedBy(0.2f, VIEWPORT, IMAGE).scale)
        assertEquals(MAX_ZOOM, ImageZoom().zoomedBy(20f, VIEWPORT, IMAGE).scale)
    }

    @Test
    fun a_fitted_image_cannot_be_panned() {
        val zoom = ImageZoom().pannedBy(Offset(120f, 120f), VIEWPORT, IMAGE)

        assertEquals(Offset.Zero, zoom.offset)
    }

    @Test
    fun a_zoomed_image_pans_within_its_own_drawn_bounds() {
        val zoom = ImageZoom().zoomedBy(2f, VIEWPORT, IMAGE).pannedBy(Offset(10_000f, 10_000f), VIEWPORT, IMAGE)

        assertEquals(expectedPanLimitX(2f), zoom.offset.x, TOLERANCE)
        assertEquals(expectedPanLimitY(2f), zoom.offset.y, TOLERANCE)
    }

    @Test
    fun an_axis_the_image_does_not_fill_stays_centred() {
        val zoom = ImageZoom().zoomedBy(2f, VIEWPORT, IMAGE).pannedBy(Offset(0f, 10_000f), VIEWPORT, IMAGE)

        assertEquals(0f, zoom.offset.y, TOLERANCE)
    }

    @Test
    fun shrinking_the_scale_clamps_a_stale_pan_back_inside_the_bounds() {
        val zoomed = ImageZoom().zoomedBy(4f, VIEWPORT, IMAGE).pannedBy(Offset(10_000f, 10_000f), VIEWPORT, IMAGE)

        val back = zoomed.withScale(MIN_ZOOM, VIEWPORT, IMAGE)

        assertEquals(Offset.Zero, back.offset)
    }

    @Test
    fun a_saved_result_carries_the_album_into_the_banner_state() {
        assertEquals(
            ImageSaveState.Saved("Pictures/Mercurio"),
            MessageImageSaveResult.Saved("Pictures/Mercurio").toSaveState(),
        )
    }

    @Test
    fun a_denied_permission_is_its_own_banner_state() {
        assertEquals(ImageSaveState.Denied, MessageImageSaveResult.PermissionDenied.toSaveState())
    }

    @Test
    fun a_failed_save_is_its_own_banner_state() {
        assertEquals(ImageSaveState.Failed, MessageImageSaveResult.Failed.toSaveState())
    }

    private fun expectedPanLimitX(scale: Float): Float {
        val fit = minOf(VIEWPORT.width / IMAGE.width, VIEWPORT.height / IMAGE.height)
        return (((IMAGE.width * fit * scale) - VIEWPORT.width) / 2f).coerceAtLeast(0f)
    }

    private fun expectedPanLimitY(scale: Float): Float {
        val fit = minOf(VIEWPORT.width / IMAGE.width, VIEWPORT.height / IMAGE.height)
        return (((IMAGE.height * fit * scale) - VIEWPORT.height) / 2f).coerceAtLeast(0f)
    }

    private companion object {
        val VIEWPORT = Size(1_080f, 1_920f)

        val IMAGE = IntSize(800, 600)

        const val TOLERANCE = 0.01f
    }
}
