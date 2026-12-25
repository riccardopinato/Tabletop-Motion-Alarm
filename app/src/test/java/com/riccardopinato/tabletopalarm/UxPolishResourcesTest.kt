package com.riccardopinato.tabletopalarm

import android.content.res.Configuration
import com.riccardopinato.tabletopalarm.hardware.HardwareSnapshot
import com.riccardopinato.tabletopalarm.ui.components.unavailableOptionalHardware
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
class UxPolishResourcesTest {
    private data class Case(val locale: String, val inactive: String, val profile: String)

    @Test fun localizedHomeAndNavigationUseRequestedLocaleAndFormatArguments() {
        val app = RuntimeEnvironment.getApplication()
        val cases = listOf(
            Case("it", "Allarme non attivo", "Profilo"),
            Case("en", "Alarm inactive", "Profile"),
            Case("de", "Alarm inaktiv", "Profil"),
            Case("es", "Alarma inactiva", "Perfil"),
            Case("fr", "Alarme inactive", "Profil"),
            Case("pt", "Alarme inativo", "Perfil")
        )
        for (case in cases) {
            val context = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(case.locale))
            })
            assertEquals(case.locale, case.inactive, context.getString(R.string.ux_alarm_idle))
            assertEquals(case.locale, case.profile, context.getString(R.string.ux_nav_profile))
            assertTrue(case.locale, context.getString(R.string.ux_arm_explanation, 15).contains("15"))
            assertTrue(case.locale, context.getString(R.string.ux_optional_missing, "X-Y").contains("X-Y"))
            assertTrue(case.locale, context.getString(R.string.ux_version, "1.0.0").contains("1.0.0"))
            assertEquals(case.locale, "5 s", context.getString(R.string.ux_seconds, 5))
            assertTrue(case.locale, context.getString(R.string.ux_accelerometer_required).isNotBlank())
        }
    }

    @Test fun italianNoOutputAlertRetainsExistingExactMeaning() {
        val app = RuntimeEnvironment.getApplication()
        val context = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
            setLocale(Locale.ITALIAN)
        })
        assertEquals(
            "Nessun avviso disponibile. Controlla volume allarme, vibrazione o permesso del flash.",
            context.getString(R.string.ux_no_alarm_output)
        )
    }

    @Test fun compactSummaryRetainsEveryOptionalMissingComponentAndNotTheMandatoryAccelerometer() {
        for (mask in 0..15) {
            val hasAccelerometer = mask and 1 != 0
            val hasGyroscope = mask and 2 != 0
            val hasFlash = mask and 4 != 0
            val hasVibrator = mask and 8 != 0
            val hardware = HardwareSnapshot(hasAccelerometer, hasGyroscope, hasFlash, hasVibrator)
            val actual = unavailableOptionalHardware(hardware)
            val expected = buildList {
                if (!hasGyroscope) add(R.string.ux_gyroscope)
                if (!hasFlash) add(R.string.ux_flash)
                if (!hasVibrator) add(R.string.ux_vibration)
            }
            assertEquals("mask=$mask", expected, actual)
            assertTrue("mask=$mask", R.string.ux_accelerometer !in actual)
        }
    }
}
