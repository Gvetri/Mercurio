package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

@Composable
internal fun GatewayDetailEditForm(
    detail: GatewayDetailUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    Text(
        text = stringResource(R.string.gateway_detail_edit_lede),
        style = MaterialTheme.typography.bodyMedium,
        color = tokens.colorScheme.onSurfaceVariant,
    )
    GatewayDetailBanner(detail)
    GatewayDetailVerificationRow(detail)
    GatewayDetailMachineLabelField(detail, onEvent)
    GatewayDetailCredentialEditField(detail, onEvent)
    GatewayDetailEditActions(detail, onEvent)
}

@Composable
private fun GatewayDetailMachineLabelField(
    detail: GatewayDetailUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    val pending = detail.isVerifying || detail.isSaving
    val machineLabel = rememberEchoSafeTextFieldBuffer(detail.machineLabel, detail.connectionId)
    OutlinedTextField(
        value = machineLabel.value,
        onValueChange = { change ->
            if (machineLabel.onUserChange(change)) {
                onEvent(GatewayUiEvent.Detail.GatewayDetailMachineLabelChanged(change.text))
            }
        },
        modifier = Modifier.fillMaxWidth(),
        enabled = !pending,
        singleLine = true,
        shape = tokens.shapes.small,
        label = {
            Text(
                text = stringResource(R.string.gateway_detail_fact_machine_label),
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.08.em),
            )
        },
        supportingText = {
            Text(
                text = stringResource(R.string.gateway_detail_machine_label_support),
                style = MaterialTheme.typography.bodySmall,
            )
        },
        keyboardOptions =
            KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Text,
                imeAction = ImeAction.Next,
            ),
    )
}

@Composable
private fun GatewayDetailCredentialEditField(
    detail: GatewayDetailUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    val pending = detail.isVerifying || detail.isSaving
    val rejected = detail.errorCategory == EntryErrorCategory.AUTHENTICATION_FAILED
    var credentialVisible by remember(detail.connectionId) { mutableStateOf(false) }
    val credential = rememberEchoSafeTextFieldBuffer(detail.credential, detail.connectionId)
    OutlinedTextField(
        value = credential.value,
        onValueChange = { change ->
            if (credential.onUserChange(change)) {
                onEvent(GatewayUiEvent.Detail.GatewayDetailCredentialChanged(change.text))
            }
        },
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics { if (!credentialVisible) password() },
        enabled = !pending,
        isError = rejected,
        singleLine = true,
        shape = tokens.shapes.small,
        visualTransformation = if (credentialVisible) VisualTransformation.None else CredentialMask,
        label = { GatewayDetailCredentialLabel() },
        trailingIcon = {
            GatewayCredentialVisibilityToggle(
                visible = credentialVisible,
                enabled = !pending,
                onToggle = { credentialVisible = !credentialVisible },
            )
        },
        supportingText = { GatewayDetailCredentialSupport(rejected = rejected) },
        keyboardOptions = GatewayCredentialKeyboardOptions,
    )
}

@Composable
private fun GatewayDetailCredentialLabel() {
    Text(
        text = stringResource(R.string.gateway_credential_label),
        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.08.em),
    )
}

@Composable
private fun GatewayCredentialVisibilityToggle(
    visible: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val description =
        stringResource(
            if (visible) R.string.connection_credential_hide else R.string.connection_credential_show,
        )
    TextButton(
        onClick = onToggle,
        enabled = enabled,
        modifier =
            Modifier
                .heightIn(min = 48.dp)
                .semantics { contentDescription = description },
    ) {
        Text(
            text =
                stringResource(
                    if (visible) R.string.gateway_bracket_hide else R.string.gateway_bracket_show,
                ),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

private val GatewayCredentialKeyboardOptions =
    KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        keyboardType = KeyboardType.Password,
        imeAction = ImeAction.Done,
    )

@Composable
private fun GatewayDetailCredentialSupport(rejected: Boolean) {
    val tokens = LocalHermesDesignTokens.current
    Text(
        text =
            stringResource(
                if (rejected) R.string.gateway_error_credential else R.string.gateway_detail_credential_support,
            ),
        style = MaterialTheme.typography.bodySmall,
        color = if (rejected) tokens.colorScheme.error else tokens.colorScheme.onSurfaceVariant,
        modifier =
            if (rejected) {
                Modifier.semantics { liveRegion = LiveRegionMode.Assertive }
            } else {
                Modifier
            },
    )
}

@Composable
private fun GatewayDetailEditActions(
    detail: GatewayDetailUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    val pending = detail.isVerifying || detail.isSaving
    val saveEnabled = !pending && detail.credential.isNotBlank()
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.s),
    ) {
        Button(
            onClick = { onEvent(GatewayUiEvent.Detail.GatewayDetailSaveClicked) },
            enabled = saveEnabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = tokens.shapes.small,
        ) {
            Text(text = stringResource(R.string.gateway_action_verify_and_save))
        }
        OutlinedButton(
            onClick = { onEvent(GatewayUiEvent.Detail.GatewayDetailCancelEditClicked) },
            enabled = !pending,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = tokens.shapes.small,
        ) {
            Text(text = stringResource(R.string.action_cancel))
        }
    }
}
