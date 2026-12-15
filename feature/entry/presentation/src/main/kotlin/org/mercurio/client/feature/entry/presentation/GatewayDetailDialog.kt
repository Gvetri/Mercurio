package org.mercurio.client.feature.entry.presentation

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

@Composable
internal fun RemoveGatewayConfirmation(onEvent: (EntryUiEvent) -> Unit) {
    AlertDialog(
        onDismissRequest = { onEvent(GatewayUiEvent.Detail.CancelRemoveGatewayClicked) },
        title = { Text(text = stringResource(R.string.dialog_remove_gateway_title)) },
        text = { Text(text = stringResource(R.string.dialog_remove_gateway_body)) },
        confirmButton = {
            TextButton(
                onClick = { onEvent(GatewayUiEvent.Detail.ConfirmRemoveGatewayClicked) },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Text(text = stringResource(R.string.action_remove))
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onEvent(GatewayUiEvent.Detail.CancelRemoveGatewayClicked) },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
    )
}
