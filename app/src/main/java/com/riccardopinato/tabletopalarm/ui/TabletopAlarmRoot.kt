package com.riccardopinato.tabletopalarm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.riccardopinato.tabletopalarm.AppContainer
import com.riccardopinato.tabletopalarm.R
import com.riccardopinato.tabletopalarm.auth.BiometricAuthManager
import com.riccardopinato.tabletopalarm.model.AppSettings
import com.riccardopinato.tabletopalarm.service.AlarmForegroundService
import com.riccardopinato.tabletopalarm.service.AlarmPhase
import com.riccardopinato.tabletopalarm.service.AlarmStateStore
import com.riccardopinato.tabletopalarm.ui.components.UnlockDialog
import com.riccardopinato.tabletopalarm.ui.screens.AboutPrivacyScreen
import com.riccardopinato.tabletopalarm.ui.screens.AlarmScreen
import com.riccardopinato.tabletopalarm.ui.screens.EventsScreen
import com.riccardopinato.tabletopalarm.ui.screens.OnboardingScreen
import com.riccardopinato.tabletopalarm.ui.screens.ProfileScreen
import com.riccardopinato.tabletopalarm.ui.screens.TriggeredAlarmScreen
import com.riccardopinato.tabletopalarm.ui.theme.OmniAccent
import kotlinx.coroutines.launch

private data class BottomDestination(
    val route: String,
    val label: String,
    val iconRes: Int
)

@Composable
fun TabletopAlarmRoot(
    container: AppContainer,
    biometricAuthManager: BiometricAuthManager,
    widgetArmPending: Boolean = false,
    onWidgetArmConsumed: () -> Boolean = { false }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()

    val runtime by
        AlarmStateStore.state.collectAsStateWithLifecycle()

    val settingsSnapshot by
        container.settingsRepository.settings.collectAsStateWithLifecycle(
            initialValue = null
        )
    val settings = settingsSnapshot ?: AppSettings()

    // A cold widget tap must wait for actual stored settings, never defaults.
    LaunchedEffect(widgetArmPending, settingsSnapshot, runtime.phase) {
        if (widgetArmPending && settingsSnapshot != null &&
            (!settings.onboardingCompleted || runtime.phase != AlarmPhase.DISARMED)
        ) {
            onWidgetArmConsumed()
        }
    }

    val hardware =
        remember {
            container.hardwareDiagnostics.snapshot()
        }

    var showUnlock by remember {
        mutableStateOf(false)
    }

    var unlockError by remember {
        mutableStateOf<Int?>(null)
    }

    fun completeDisarm() {
        showUnlock = false
        unlockError = null
        AlarmForegroundService.disarm(context)
    }

    if (!settings.onboardingCompleted) {
        OnboardingScreen(
            onCompleted = {
                scope.launch {
                    container.settingsRepository.setOnboardingCompleted(true)
                }
            }
        )
        return
    }

    if (runtime.phase == AlarmPhase.TRIGGERED) {
        TriggeredAlarmScreen(
            onUnlock = {
                showUnlock = true
                unlockError = null
            }
        )
    } else {
        val destinations =
            listOf(
                BottomDestination(
                    route = "alarm",
                    label = stringResource(R.string.ux_nav_alarm),
                    iconRes = R.drawable.ic_nav_alarm
                ),
                BottomDestination(
                    route = "events",
                    label = stringResource(R.string.ux_nav_events),
                    iconRes = R.drawable.ic_nav_events
                ),
                BottomDestination(
                    route = "profile",
                    label = stringResource(R.string.ux_nav_profile),
                    iconRes = R.drawable.ic_nav_profile
                )
            )

        val backStackEntry by
            navController.currentBackStackEntryAsState()

        val currentDestination =
            backStackEntry?.destination

        LaunchedEffect(widgetArmPending, currentDestination, settingsSnapshot) {
            if (widgetArmPending && settingsSnapshot?.onboardingCompleted == true &&
                currentDestination != null && !currentDestination.isOn("alarm")
            ) {
                navController.navigate("alarm") {
                    popUpTo(navController.graph.startDestinationId) { inclusive = false }
                    launchSingleTop = true
                }
            }
        }

        val showBottomBar =
            destinations.any { item ->
                currentDestination.isOn(item.route)
            }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (showBottomBar) {
                    UtilityBottomBar(
                        destinations = destinations,
                        currentDestination = currentDestination,
                        onNavigate = { route ->
                            navController.navigate(route) {
                                popUpTo(
                                    navController.graph.startDestinationId
                                ) {
                                    saveState = true
                                }

                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                }
            }
        ) { paddingValues ->
            NavHost(
                navController = navController,
                startDestination = "alarm",
                modifier = Modifier.padding(paddingValues)
            ) {
                composable("alarm") {
                    AlarmScreen(
                        diagnostics = container.hardwareDiagnostics,
                        settingsRepository = container.settingsRepository,
                        securityRepository = container.securityRepository,
                        hardware = hardware,
                        runtime = runtime,
                        widgetArmPending = widgetArmPending,
                        onWidgetArmConsumed = onWidgetArmConsumed,
                        onRequestDisarm = {
                            showUnlock = true
                            unlockError = null
                        }
                    )
                }

                composable("events") {
                    EventsScreen(
                        eventRepository = container.eventRepository
                    )
                }

                composable("profile") {
                    ProfileScreen(
                        settingsRepository = container.settingsRepository,
                        securityRepository = container.securityRepository,
                        biometricAuthManager = biometricAuthManager,
                        batteryDiagnostics = container.batteryDiagnostics,
                        onOpenAboutPrivacy = {
                            navController.navigate("about_privacy")
                        },
                        diagnostics = container.hardwareDiagnostics,
                        hardware = hardware,
                        alarmRunning =
                            runtime.phase != AlarmPhase.DISARMED
                    )
                }

                composable("about_privacy") {
                    AboutPrivacyScreen(
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }
    }

    if (showUnlock) {
        val errorRes = unlockError
        UnlockDialog(
            biometricAvailable = biometricAuthManager.isAvailable(),
            biometricEnabled = settings.biometricEnabled,
            error = if (errorRes != null) stringResource(errorRes) else null,
            onDismiss = {
                showUnlock = false
                unlockError = null
            },
            onPinSubmit = { pin ->
                scope.launch {
                    if (container.securityRepository.verifyPin(pin)) {
                        completeDisarm()
                    } else {
                        unlockError = R.string.security_wrong_pin
                    }
                }
            },
            onBiometric = {
                biometricAuthManager.authenticate { success ->
                    if (success) {
                        completeDisarm()
                    } else {
                        unlockError =
                            R.string.security_biometric_failed
                    }
                }
            }
        )
    }
}

@Composable
private fun UtilityBottomBar(
    destinations: List<BottomDestination>,
    currentDestination: NavDestination?,
    onNavigate: (String) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            destinations.forEach { item ->
                val selected = currentDestination.isOn(item.route)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            onClick = {
                                if (!selected) {
                                    onNavigate(item.route)
                                }
                            }
                        )
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        painter = painterResource(item.iconRes),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = if (selected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text(
                        text = item.label,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight =
                            if (selected) {
                                FontWeight.Bold
                            } else {
                                FontWeight.Medium
                            },
                        color =
                            if (selected) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                    )

                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) {
                                    OmniAccent
                                } else {
                                    MaterialTheme.colorScheme.surface
                                }
                            )
                    )
                }
            }
        }
    }
}

private fun NavDestination?.isOn(
    route: String
): Boolean =
    this
        ?.hierarchy
        ?.any { destination ->
            destination.route == route
        } == true
