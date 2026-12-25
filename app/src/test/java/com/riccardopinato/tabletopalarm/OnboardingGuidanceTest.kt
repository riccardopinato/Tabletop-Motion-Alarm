package com.riccardopinato.tabletopalarm

import android.content.res.Configuration
import com.riccardopinato.tabletopalarm.ui.screens.onboardingBatteryGuidance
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
class OnboardingGuidanceTest {
    @Test fun batteryGuidanceUsesManufacturerOrBrandWithGenericFallback() {
        assertEquals(R.string.guidance_battery_samsung, onboardingBatteryGuidance(" SAMSUNG ", "Samsung"))
        assertEquals(R.string.guidance_battery_xiaomi, onboardingBatteryGuidance("Xiaomi", "Redmi"))
        assertEquals(R.string.guidance_battery_xiaomi, onboardingBatteryGuidance("unknown", "POCO"))
        assertEquals(R.string.guidance_battery_generic, onboardingBatteryGuidance("Google", "google"))
        assertEquals(R.string.guidance_battery_generic, onboardingBatteryGuidance("", ""))
    }

    @Test fun onboardingAndOemGuidanceResolveInAllSixLocales() {
        val app = RuntimeEnvironment.getApplication()
        val cases = listOf(
            "it" to "Fai una prova",
            "en" to "Try it first",
            "de" to "Probiere es aus",
            "es" to "Haz una prueba",
            "fr" to "Fais un essai",
            "pt" to "Faz um teste"
        )
        val additionalIds = listOf(
            R.string.guidance_protect_title, R.string.guidance_protect_body,
            R.string.guidance_reaction_title, R.string.guidance_reaction_body,
            R.string.guidance_security_title, R.string.guidance_security_body,
            R.string.guidance_test_body, R.string.guidance_battery_title,
            R.string.guidance_battery_generic, R.string.guidance_battery_xiaomi,
            R.string.guidance_battery_samsung, R.string.guidance_continue,
            R.string.guidance_start, R.string.guidance_skip
        )
        val genericCopies = mutableSetOf<String>()
        val xiaomiCopies = mutableSetOf<String>()
        val samsungCopies = mutableSetOf<String>()
        val movementCopies = mutableSetOf<String>()
        for ((language, expectedTitle) in cases) {
            val config = Configuration(app.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(language))
            }
            val localized = app.createConfigurationContext(config)
            assertEquals(language, expectedTitle, localized.getString(R.string.guidance_test_title))
            additionalIds.forEach { id ->
                assertTrue("$language/$id", localized.getString(id).isNotBlank())
            }
            genericCopies.add(localized.getString(R.string.guidance_battery_generic))
            xiaomiCopies.add(localized.getString(R.string.guidance_battery_xiaomi))
            samsungCopies.add(localized.getString(R.string.guidance_battery_samsung))
            movementCopies.add(localized.getString(R.string.guidance_test_body))
            assertTrue(language, localized.getString(R.string.guidance_battery_xiaomi).contains("HyperOS"))
            assertTrue(language, localized.getString(R.string.guidance_battery_samsung).contains("Samsung"))
        }
        assertEquals(6, genericCopies.size)
        assertEquals(6, xiaomiCopies.size)
        assertEquals(6, samsungCopies.size)
        assertEquals(6, movementCopies.size)
    }
}
