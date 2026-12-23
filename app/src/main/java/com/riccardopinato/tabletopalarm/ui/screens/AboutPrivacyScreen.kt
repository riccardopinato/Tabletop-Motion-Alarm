package com.riccardopinato.tabletopalarm.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.riccardopinato.tabletopalarm.R
import com.riccardopinato.tabletopalarm.BuildConfig
import com.riccardopinato.tabletopalarm.ui.components.UtilityPanel
import com.riccardopinato.tabletopalarm.ui.theme.OmniAccent

@Composable
fun AboutPrivacyScreen(
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.about_back),
                modifier = Modifier
                    .clickable(onClick = onBack)
                    .padding(vertical = 8.dp, horizontal = 2.dp),
                style = MaterialTheme.typography.labelLarge,
                color = OmniAccent
            )

            Text(
                text = "v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = "TABLETOP",
                style = MaterialTheme.typography.labelMedium,
                color = OmniAccent,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = stringResource(R.string.about_title),
                style = MaterialTheme.typography.headlineLarge
            )
        }

        InfoPanel(
            title = stringResource(R.string.about_how_title),
            text =
                stringResource(R.string.about_how_body)
        )

        InfoPanel(
            title = stringResource(R.string.about_data_title),
            text =
                stringResource(R.string.about_data_body)
        )

        InfoPanel(
            title = stringResource(R.string.about_camera_title),
            text =
                stringResource(R.string.about_camera_body)
        )

        InfoPanel(
            title = stringResource(R.string.about_account_title),
            text =
                stringResource(R.string.about_account_body)
        )

        InfoPanel(
            title = stringResource(R.string.about_backup_title),
            text =
                stringResource(R.string.about_backup_body)
        )

        InfoPanel(
            title = stringResource(R.string.about_fgs_title),
            text =
                stringResource(R.string.about_fgs_body)
        )

        InfoPanel(
            title = stringResource(R.string.auto_lock_title),
            text = stringResource(R.string.auto_lock_privacy)
        )

        InfoPanel(
            title = stringResource(R.string.about_limits_title),
            text =
                stringResource(R.string.about_limits_body)
        )
    }
}

@Composable
private fun InfoPanel(
    title: String,
    text: String
) {
    UtilityPanel {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
