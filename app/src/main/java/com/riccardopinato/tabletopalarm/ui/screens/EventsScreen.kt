package com.riccardopinato.tabletopalarm.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.riccardopinato.tabletopalarm.R
import com.riccardopinato.tabletopalarm.data.EventRepository
import com.riccardopinato.tabletopalarm.model.AlarmEvent
import com.riccardopinato.tabletopalarm.model.AlarmEventType
import com.riccardopinato.tabletopalarm.ui.components.UtilityPanel
import com.riccardopinato.tabletopalarm.ui.theme.OmniAccent
import com.riccardopinato.tabletopalarm.ui.theme.OmniDanger
import com.riccardopinato.tabletopalarm.ui.theme.OmniWarning
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun EventsScreen(
    eventRepository: EventRepository
) {
    val events by
        eventRepository.events.collectAsStateWithLifecycle()
    val clearFailed by eventRepository.clearFailed.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = stringResource(R.string.locale_events_kicker),
                    style = MaterialTheme.typography.labelMedium,
                    color = OmniAccent,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    text = stringResource(R.string.locale_events_title),
                    style = MaterialTheme.typography.headlineLarge
                )
            }

            if (events.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.locale_events_clear),
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.small)
                        .clickable(onClick = eventRepository::clear)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = OmniDanger
                )
            }
        }

        if (clearFailed) {
            Text(
                text = stringResource(R.string.event_history_clear_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
        }

        if (eventRepository.historyUnavailable) {
            Text(
                text = stringResource(R.string.event_history_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
        } else if (events.isEmpty()) {
            UtilityPanel {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.locale_events_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        text = stringResource(R.string.locale_events_empty_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                items(
                    items = events,
                    key = { it.id }
                ) { event ->
                    EventPanel(event)
                }
            }
        }
    }
}

@Composable
private fun EventPanel(
    event: AlarmEvent
) {
    UtilityPanel {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(15.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 5.dp)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(eventAccent(event.type))
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = stringResource(event.type.labelRes()),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )

                Text(
                    text = formatEventTimestamp(event.timestamp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (event.detail.isNotBlank()) {
                    Text(
                        text = event.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private fun eventAccent(
    type: AlarmEventType
): Color =
    when (type) {
        AlarmEventType.ARMING_STARTED -> OmniWarning
        AlarmEventType.ARMED -> OmniAccent
        AlarmEventType.TRIGGERED -> OmniDanger
        AlarmEventType.DISARMED -> OmniAccent
        AlarmEventType.CANCELED -> OmniWarning
        AlarmEventType.ERROR -> OmniDanger
    }

private fun AlarmEventType.labelRes(): Int =
    when (this) {
        AlarmEventType.ARMING_STARTED -> R.string.locale_event_arming_started
        AlarmEventType.ARMED -> R.string.locale_event_armed
        AlarmEventType.TRIGGERED -> R.string.locale_event_triggered
        AlarmEventType.DISARMED -> R.string.locale_event_disarmed
        AlarmEventType.CANCELED -> R.string.locale_event_cancelled
        AlarmEventType.ERROR -> R.string.locale_event_error
    }

private fun formatEventTimestamp(
    timestamp: Long
): String =
    SimpleDateFormat(
        "dd/MM/yyyy HH:mm:ss",
        Locale.getDefault()
    ).format(Date(timestamp))
