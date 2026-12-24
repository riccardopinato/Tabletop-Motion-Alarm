package com.riccardopinato.tabletopalarm.ui.screens

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.riccardopinato.tabletopalarm.R
import com.riccardopinato.tabletopalarm.ui.components.UtilityPrimaryAction
import com.riccardopinato.tabletopalarm.ui.theme.OmniAccent
import com.riccardopinato.tabletopalarm.ui.theme.OmniHero
import com.riccardopinato.tabletopalarm.ui.theme.OmniHeroMuted
import com.riccardopinato.tabletopalarm.ui.theme.OmniHeroText
import java.util.Locale

private data class OnboardingPage(
    @StringRes val title: Int,
    @StringRes val text: Int
)

@StringRes
internal fun onboardingBatteryGuidance(manufacturer: String, brand: String): Int {
    val names = setOf(
        manufacturer.trim().lowercase(Locale.ROOT),
        brand.trim().lowercase(Locale.ROOT)
    )
    return when {
        "samsung" in names -> R.string.guidance_battery_samsung
        names.any { it in setOf("xiaomi", "redmi", "poco") } ->
            R.string.guidance_battery_xiaomi
        else -> R.string.guidance_battery_generic
    }
}

@Composable
fun OnboardingScreen(
    onCompleted: () -> Unit
) {
    val batteryGuide = remember {
        onboardingBatteryGuidance(Build.MANUFACTURER.orEmpty(), Build.BRAND.orEmpty())
    }
    val pages = remember(batteryGuide) {
        listOf(
            OnboardingPage(R.string.guidance_protect_title, R.string.guidance_protect_body),
            OnboardingPage(R.string.guidance_reaction_title, R.string.guidance_reaction_body),
            OnboardingPage(R.string.guidance_security_title, R.string.guidance_security_body),
            OnboardingPage(R.string.guidance_test_title, R.string.guidance_test_body),
            OnboardingPage(R.string.guidance_battery_title, batteryGuide)
        )
    }

    var savedPage by rememberSaveable { mutableIntStateOf(0) }
    val page = savedPage.coerceIn(pages.indices)
    val current = pages[page]
    val scrollState = remember(page) { ScrollState(0) }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .heightIn(min = maxHeight)
                .padding(horizontal = 22.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                pages.indices.forEach { index ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (index <= page) {
                                    OmniAccent
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                }
                            )
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(30.dp),
                color = OmniHero,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(OmniAccent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = (page + 1).toString().padStart(2, '0'),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = OmniAccent
                        )
                    }

                    Text(
                        text = stringResource(current.title),
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        color = OmniHeroText
                    )

                    Text(
                        text = stringResource(current.text),
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        color = OmniHeroMuted
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                UtilityPrimaryAction(
                    label =
                        if (page < pages.lastIndex) {
                            stringResource(R.string.guidance_continue)
                        } else {
                            stringResource(R.string.guidance_start)
                        },
                    enabled = true,
                    onClick = {
                        if (page < pages.lastIndex) {
                            savedPage = page + 1
                        } else {
                            onCompleted()
                        }
                    }
                )

                if (page < pages.lastIndex) {
                    Text(
                        text = stringResource(R.string.guidance_skip),
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .clickable(role = Role.Button, onClick = onCompleted)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
