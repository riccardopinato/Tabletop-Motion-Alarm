package com.riccardopinato.tabletopalarm

import android.content.Intent
import android.content.res.Configuration
import com.riccardopinato.tabletopalarm.ui.screens.privacyPolicyIntent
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
class PrivacyLocaleResourcesTest {
    @Test fun privacyPolicyOpensExactPublishedHttpsAddressInExternalHandler() {
        val intent = privacyPolicyIntent()
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertTrue(intent.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertEquals("https://rp-digital-legal-portal.web.app/tabletop-motion-alarm.html", intent.dataString)
        assertEquals(null, intent.component)
    }

    @Test fun privacyAndPermissionCopyResolvesInAllSixLocales() {
        val app = RuntimeEnvironment.getApplication()
        val cases = listOf(
            Triple("it", "Info e privacy", "Continua"),
            Triple("en", "About and privacy", "Continue"),
            Triple("de", "Info und Datenschutz", "Weiter"),
            Triple("es", "Información y privacidad", "Continuar"),
            Triple("fr", "Informations et confidentialité", "Continuer"),
            Triple("pt", "Informações e privacidade", "Continuar")
        )
        val bodyIds = listOf(
            R.string.about_how_body, R.string.about_data_body,
            R.string.about_camera_body, R.string.about_account_body,
            R.string.about_backup_body, R.string.about_fgs_body,
            R.string.about_limits_body, R.string.about_policy_open, R.string.about_policy_open_failed,
            R.string.permission_intro,
            R.string.permission_flash_body, R.string.permission_notifications_body
        )
        for ((language, title, action) in cases) {
            val config = Configuration(app.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(language))
            }
            val localized = app.createConfigurationContext(config)
            assertEquals(language, "Tabletop Motion Alarm", localized.getString(R.string.app_name))
            assertEquals(language, title, localized.getString(R.string.about_title))
            assertEquals(language, action, localized.getString(R.string.permission_continue))
            bodyIds.forEach { id ->
                assertTrue("$language/$id", localized.getString(id).isNotBlank())
            }
        }
        val fallback = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
            setLocale(Locale.forLanguageTag("ja"))
        })
        assertEquals("Tabletop Motion Alarm", fallback.getString(R.string.app_name))
        assertEquals("Info e privacy", fallback.getString(R.string.about_title))
    }
}
