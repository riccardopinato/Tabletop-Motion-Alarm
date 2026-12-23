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
class EmergencyLocaleResourcesTest {
    private data class Case(
        val language: String,
        val unlock: String,
        val pinOnly: String,
        val countdown: String,
        val failedPin: String
    )

    @Test fun emergencyActionsAndErrorsResolveInSixLocales() {
        val app = RuntimeEnvironment.getApplication()
        val cases = listOf(
            Case("it", "SBLOCCA E DISATTIVA", "Inserisci il PIN.", "ANNULLA · 5s", "PIN non corretto."),
            Case("en", "UNLOCK AND DISARM", "Enter your PIN.", "CANCEL · 5s", "Incorrect PIN."),
            Case("de", "ENTSPERREN UND DEAKTIVIEREN", "Gib deine PIN ein.", "ABBRECHEN · 5s", "Falsche PIN."),
            Case("es", "DESBLOQUEAR Y DESACTIVAR", "Introduce tu PIN.", "CANCELAR · 5s", "PIN incorrecto."),
            Case("fr", "DÉVERROUILLER ET DÉSACTIVER", "Saisissez votre code PIN.", "ANNULER · 5s", "Code PIN incorrect."),
            Case("pt", "DESBLOQUEAR E DESATIVAR", "Introduz o PIN.", "CANCELAR · 5s", "PIN incorreto.")
        )
        val additionalIds = listOf(
            R.string.triggered_alarm_title,
            R.string.triggered_motion_detected,
            R.string.triggered_auth_hint,
            R.string.alarm_action_arm,
            R.string.alarm_action_cancel_calibration,
            R.string.alarm_action_disarm,
            R.string.alarm_action_close,
            R.string.security_pin_required,
            R.string.security_pin_setup_required,
            R.string.security_set_pin,
            R.string.security_set_pin_hint,
            R.string.security_confirm_pin,
            R.string.security_save_pin,
            R.string.security_cancel,
            R.string.security_unlock_title,
            R.string.security_unlock_pin_or_biometric,
            R.string.security_use_biometric,
            R.string.security_unlock,
            R.string.security_close,
            R.string.security_biometric_failed,
            R.string.security_biometric_prompt_title,
            R.string.security_biometric_prompt_subtitle,
            R.string.security_use_pin
        )
        for (case in cases) {
            val config = Configuration(app.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(case.language))
            }
            val localized = app.createConfigurationContext(config)
            assertEquals(case.language, case.unlock, localized.getString(R.string.alarm_action_unlock_disarm))
            assertEquals(case.language, case.pinOnly, localized.getString(R.string.security_unlock_pin_only))
            assertEquals(case.language, case.countdown, localized.getString(R.string.alarm_action_cancel_countdown, 5))
            assertEquals(case.language, case.failedPin, localized.getString(R.string.security_wrong_pin))
            additionalIds.forEach { id ->
                assertTrue("${case.language}/$id", localized.getString(id).isNotBlank())
            }
            assertTrue(
                case.language,
                localized.getString(R.string.security_unlock_pin_or_biometric) !=
                    localized.getString(R.string.security_unlock_pin_only)
            )
        }
    }

    @Test fun unsupportedLocaleUsesItalianFallbackWithWorkingFormatString() {
        val app = RuntimeEnvironment.getApplication()
        val fallback = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
            setLocale(Locale.forLanguageTag("ja"))
        })
        assertEquals("SBLOCCA E DISATTIVA", fallback.getString(R.string.alarm_action_unlock_disarm))
        assertEquals("ANNULLA · 15s", fallback.getString(R.string.alarm_action_cancel_countdown, 15))
        assertEquals("PIN non corretto.", fallback.getString(R.string.security_wrong_pin))
    }
}
