package com.riccardopinato.tabletopalarm.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.riccardopinato.tabletopalarm.R

@Composable
fun PermissionInfoDialog(
    needsCamera: Boolean,
    needsNotifications: Boolean,
    onContinue: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(R.string.permission_title))
        },
        text = {
            Column(
                verticalArrangement =
                    Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    stringResource(R.string.permission_intro)
                )

                if (needsCamera) {
                    PermissionExplanation(
                        title = stringResource(R.string.permission_flash_title),
                        text = stringResource(R.string.permission_flash_body)
                    )
                }

                if (needsNotifications) {
                    PermissionExplanation(
                        title = stringResource(R.string.permission_notifications_title),
                        text = stringResource(R.string.permission_notifications_body)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onContinue
            ) {
                Text(stringResource(R.string.permission_continue))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss
            ) {
                Text(stringResource(R.string.permission_cancel))
            }
        }
    )
}

@Composable
private fun PermissionExplanation(
    title: String,
    text: String
) {
    Column(
        verticalArrangement =
            Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = title,
            style =
                MaterialTheme
                    .typography
                    .labelMedium,
            fontWeight = FontWeight.Bold
        )

        Text(
            text = text,
            style =
                MaterialTheme
                    .typography
                    .bodySmall
        )
    }
}
