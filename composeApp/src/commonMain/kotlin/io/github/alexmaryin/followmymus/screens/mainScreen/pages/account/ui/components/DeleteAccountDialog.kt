package io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import followmymus.composeapp.generated.resources.Res
import followmymus.composeapp.generated.resources.cancel_dialog_button
import followmymus.composeapp.generated.resources.delete_account_dialog_confirm
import followmymus.composeapp.generated.resources.delete_account_dialog_input_label
import followmymus.composeapp.generated.resources.delete_account_dialog_instruction
import followmymus.composeapp.generated.resources.delete_account_dialog_title
import followmymus.composeapp.generated.resources.delete_account_dialog_warning
import followmymus.composeapp.generated.resources.delete_account_export_favorites
import followmymus.composeapp.generated.resources.download
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun DeleteAccountDialog(
    nickname: String,
    input: String,
    isDeleting: Boolean,
    isExporting: Boolean,
    onInputChange: (String) -> Unit,
    onExportFavorites: () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = !isDeleting,
            dismissOnClickOutside = !isDeleting,
        ),
        title = {
            Text(
                text = stringResource(Res.string.delete_account_dialog_title),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column {
                Text(
                    text = stringResource(Res.string.delete_account_dialog_warning),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(
                    onClick = onExportFavorites,
                    enabled = !isExporting
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.download),
                        contentDescription = null
                    )
                    Text(stringResource(Res.string.delete_account_export_favorites))
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(Res.string.delete_account_dialog_instruction),
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = onInputChange,
                    singleLine = true,
                    label = { Text(stringResource(Res.string.delete_account_dialog_input_label)) },
                    supportingText = {
                        Text(
                            text = nickname,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        )
                    },
                    enabled = !isDeleting,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = input.trim() == nickname && !isDeleting,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                if (isDeleting) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(Res.string.delete_account_dialog_confirm))
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isDeleting,
            ) {
                Text(stringResource(Res.string.cancel_dialog_button))
            }
        },
    )
}
