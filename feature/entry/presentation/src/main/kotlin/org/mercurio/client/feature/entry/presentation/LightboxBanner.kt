package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/**
 * The lightbox's one banner: the save result, the share failure, and the action that result offers.
 * A denied permission offers the system settings path; a failed save offers the same save again.
 */
@Composable
internal fun LightboxBanner(
    saveState: ImageSaveState,
    shareFailed: Boolean,
    onOpenSettings: () -> Unit,
    onRetrySave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val message = saveState.bannerText(shareFailed) ?: return
    val action =
        when (saveState) {
            ImageSaveState.Denied ->
                LightboxBannerAction(
                    stringResource(R.string.chat_image_save_settings),
                    onOpenSettings,
                )
            ImageSaveState.Failed -> LightboxBannerAction(stringResource(R.string.chat_try_again_label), onRetrySave)
            ImageSaveState.Idle, ImageSaveState.Saving, is ImageSaveState.Saved -> null
        }
    val spacing = LocalHermesDesignTokens.current.spacing
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(BANNER_CORNER))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = spacing.m, vertical = spacing.s),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (action != null) {
            Text(
                text = action.label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier =
                    Modifier
                        .align(Alignment.End)
                        .heightIn(min = BANNER_ACTION_SIZE)
                        .clickable(onClick = action.onClick)
                        .padding(horizontal = spacing.s, vertical = spacing.xs),
            )
        }
    }
}

private class LightboxBannerAction(
    val label: String,
    val onClick: () -> Unit,
)

@Composable
private fun ImageSaveState.bannerText(shareFailed: Boolean): String? =
    when (this) {
        ImageSaveState.Idle -> if (shareFailed) stringResource(R.string.chat_image_share_failed) else null
        ImageSaveState.Saving -> stringResource(R.string.chat_image_saving)
        is ImageSaveState.Saved -> stringResource(R.string.chat_image_saved, location)
        ImageSaveState.Denied -> stringResource(R.string.chat_image_save_denied, stringResource(R.string.brand_name))
        ImageSaveState.Failed -> stringResource(R.string.chat_image_save_failed)
    }

private val BANNER_CORNER = 12.dp

private val BANNER_ACTION_SIZE = 48.dp
