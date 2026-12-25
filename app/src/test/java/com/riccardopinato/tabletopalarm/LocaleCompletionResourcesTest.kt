package com.riccardopinato.tabletopalarm

import android.content.res.Configuration
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocaleCompletionResourcesTest {
    private data class Case(val language: String, val events: String, val preparing: String, val countdown: String, val active: String)

    @Test fun eventScreenAndAlarmStatusResourcesResolveInSixLocales() {
        val app = RuntimeEnvironment.getApplication()
        val cases = listOf(
            Case("it", "Eventi", "Preparazione allarme", "Attivazione in 5s", "Protezione attiva"),
            Case("en", "Events", "Preparing alarm", "Activation in 5 s", "Protection active"),
            Case("de", "Ereignisse", "Alarm vorbereiten", "Aktivierung in 5 s", "Schutz aktiv"),
            Case("es", "Eventos", "Preparando alarma", "Activación en 5 s", "Protección activa"),
            Case("fr", "Événements", "Préparation de l’alarme", "Activation dans 5 s", "Protection active"),
            Case("pt", "Eventos", "A preparar o alarme", "Ativação em 5 s", "Proteção ativa")
        )
        val ids = listOf(
            R.string.locale_events_kicker,
            R.string.locale_events_title,
            R.string.locale_events_clear,
            R.string.locale_events_empty_title,
            R.string.locale_events_empty_body,
            R.string.locale_event_arming_started,
            R.string.locale_event_armed,
            R.string.locale_event_triggered,
            R.string.locale_event_disarmed,
            R.string.locale_event_cancelled,
            R.string.locale_event_error,
            R.string.locale_status_preparing,
            R.string.locale_notification_preparing_title,
            R.string.locale_notification_prepare_body,
            R.string.locale_status_calibrating,
            R.string.locale_notification_calibrating_title,
            R.string.locale_notification_calibration_body,
            R.string.locale_status_armed,
            R.string.locale_notification_armed_title,
            R.string.locale_notification_armed_body,
            R.string.locale_sensor_missing,
            R.string.locale_notification_sensor_error,
            R.string.locale_status_triggered,
            R.string.locale_notification_triggered_title,
            R.string.locale_notification_triggered_body,
            R.string.locale_notification_triggered_no_recovery,
            R.string.locale_notification_interrupted,
            R.string.locale_storage_error,
            R.string.locale_stopped_storage_error,
            R.string.locale_channel_monitor,
            R.string.locale_channel_monitor_description,
            R.string.locale_channel_alarm,
            R.string.locale_channel_alarm_description,
            R.string.locale_notification_recover_triggered,
            R.string.locale_notification_recover_title,
            R.string.locale_notification_recover_body,
            R.string.locale_status_checking_outputs,
            R.string.locale_status_recovering,
            R.string.locale_status_recalibrating,
            R.string.locale_notification_recalibrating_body,
            R.string.locale_output_lost_default,
            R.string.locale_unlock_hint
        )
        for (case in cases) {
            val localized = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(case.language))
            })
            assertEquals(case.language, case.events, localized.getString(R.string.locale_events_title))
            assertEquals(case.language, case.preparing, localized.getString(R.string.locale_notification_preparing_title))
            assertEquals(case.language, case.countdown, localized.getString(R.string.locale_notification_countdown, 5))
            assertEquals(case.language, case.active, localized.getString(R.string.locale_notification_armed_title))
            assertTrue(case.language, localized.getString(R.string.locale_status_countdown, 15).contains("15"))
            ids.forEach { id -> assertTrue("${case.language}/$id", localized.getString(id).isNotBlank()) }
        }
        val fallback = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
            setLocale(Locale.forLanguageTag("ja"))
        })
        assertEquals("Eventi", fallback.getString(R.string.locale_events_title))
        assertEquals("Protezione attiva", fallback.getString(R.string.locale_notification_armed_title))
        assertEquals("Attivazione in 15s", fallback.getString(R.string.locale_notification_countdown, 15))
    }
}
