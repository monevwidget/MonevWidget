package id.monev.widget.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import id.monev.widget.ui.about.AboutScreen
import id.monev.widget.ui.auth.SiapKerjaLoginScreen
import id.monev.widget.ui.autosubmit.AutoSubmitScreen
import id.monev.widget.ui.autosubmit.AutoSubmitViewModel
import id.monev.widget.ui.dashboard.DashboardScreen
import id.monev.widget.ui.dashboard.DashboardViewModel
import id.monev.widget.ui.friends.FriendsScreen
import id.monev.widget.ui.friends.FriendsViewModel
import id.monev.widget.ui.theme.MonevTheme
import id.monev.widget.ui.setup.ReadinessViewModel
import id.monev.widget.ui.setup.SetupScreen
import id.monev.widget.ui.themes.ThemeStoreScreen
import id.monev.widget.ui.themes.ThemeStoreViewModel

/** Top-level destinations for MonevWidget. */
enum class MonevScreen {
    Login,
    Dashboard,
    Themes,
    Friends,
    AutoSubmit,
    Setup,
    About,
}

/** Root Compose entrypoint managing session bootstrap and screen transitions. */
@Composable
fun MonevAppRoot(
    deps: MonevUiDependencies,
    modifier: Modifier = Modifier,
) {
    MonevTheme {
        var currentScreen by rememberSaveable { mutableStateOf<MonevScreen?>(null) }
        var allowBackFromLogin by rememberSaveable { mutableStateOf(false) }
        var sessionGeneration by rememberSaveable { mutableIntStateOf(0) }

        LaunchedEffect(deps) {
            if (currentScreen == null) {
                val hasSession = deps.monevRepository.hasValidSession()
                currentScreen = if (hasSession) MonevScreen.Dashboard else MonevScreen.Login
            }
        }

        Surface(
            modifier = modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            when (currentScreen) {
                null -> {
                    SessionBootstrapScreen()
                }

                MonevScreen.Login -> {
                    if (allowBackFromLogin) {
                        BackHandler {
                            currentScreen = MonevScreen.Dashboard
                        }
                    }
                    SiapKerjaLoginScreen(
                        monevRepository = deps.monevRepository,
                        reminderScheduler = deps.reminderScheduler,
                        widgetUpdater = deps.widgetUpdater,
                        canNavigateBack = allowBackFromLogin,
                        onNavigateBack = {
                            if (allowBackFromLogin) {
                                currentScreen = MonevScreen.Dashboard
                            }
                        },
                        onLoginSuccess = {
                            sessionGeneration++
                            allowBackFromLogin = false
                            // First login: walk through the reminder setup once. Later logins go straight in.
                            currentScreen = if (deps.readinessStore.isSetupSeen()) MonevScreen.Dashboard else MonevScreen.Setup
                        },
                    )
                }

                MonevScreen.Dashboard,
                MonevScreen.Themes,
                MonevScreen.Friends,
                MonevScreen.AutoSubmit,
                MonevScreen.Setup,
                MonevScreen.About,
                -> {
                    val dashboardViewModel: DashboardViewModel = viewModel(
                        key = "dashboard_$sessionGeneration",
                        factory = remember(deps, sessionGeneration) {
                            object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    return DashboardViewModel(
                                        monevRepository = deps.monevRepository,
                                        themeRepository = deps.themeRepository,
                                        reminderScheduler = deps.reminderScheduler,
                                        widgetUpdater = deps.widgetUpdater,
                                    ) as T
                                }
                            }
                        },
                    )

                    val themeStoreViewModel: ThemeStoreViewModel = viewModel(
                        key = "themes_$sessionGeneration",
                        factory = remember(deps, sessionGeneration) {
                            object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    return ThemeStoreViewModel(
                                        monevRepository = deps.monevRepository,
                                        themeRepository = deps.themeRepository,
                                        donationRepository = deps.donationRepository,
                                        widgetUpdater = deps.widgetUpdater,
                                        ed25519PublicKeyConfigured = deps.ed25519PublicKeyConfigured,
                                    ) as T
                                }
                            }
                        },
                    )

                    val friendsViewModel: FriendsViewModel = viewModel(
                        key = "friends_$sessionGeneration",
                        factory = remember(deps, sessionGeneration) {
                            object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    return FriendsViewModel(
                                        buddyRepository = deps.buddyRepository,
                                        monevRepository = deps.monevRepository,
                                    ) as T
                                }
                            }
                        },
                    )

                    val autoSubmitViewModel: AutoSubmitViewModel = viewModel(
                        key = "auto_submit_$sessionGeneration",
                        factory = remember(deps, sessionGeneration) {
                            object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    return AutoSubmitViewModel(
                                        store = deps.autoSubmitStore,
                                        runner = deps.autoSubmitRunner,
                                        scheduler = deps.autoSubmitScheduler,
                                        monevRepository = deps.monevRepository,
                                    ) as T
                                }
                            }
                        },
                    )

                    val readinessViewModel: ReadinessViewModel = viewModel(
                        key = "readiness_$sessionGeneration",
                        factory = remember(deps, sessionGeneration) {
                            object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    return ReadinessViewModel(
                                        probe = deps.platformProbe,
                                        store = deps.readinessStore,
                                        heartbeat = deps.alarmHeartbeatStore,
                                    ) as T
                                }
                            }
                        },
                    )

                    when (currentScreen) {
                        MonevScreen.Dashboard -> {
                            DashboardScreen(
                                viewModel = dashboardViewModel,
                                onNavigateToThemes = { currentScreen = MonevScreen.Themes },
                                onNavigateToFriends = { currentScreen = MonevScreen.Friends },
                                onNavigateToAutoSubmit = { currentScreen = MonevScreen.AutoSubmit },
                                onNavigateToSetup = { currentScreen = MonevScreen.Setup },
                                readinessViewModel = readinessViewModel,
                                onNavigateToAbout = { currentScreen = MonevScreen.About },
                                onReloginRequired = {
                                    allowBackFromLogin = true
                                    currentScreen = MonevScreen.Login
                                },
                            )
                        }

                        MonevScreen.Themes -> {
                            BackHandler {
                                currentScreen = MonevScreen.Dashboard
                            }
                            ThemeStoreScreen(
                                viewModel = themeStoreViewModel,
                                onNavigateBack = { currentScreen = MonevScreen.Dashboard },
                            )
                        }

                        MonevScreen.Setup -> {
                            BackHandler {
                                readinessViewModel.markSetupSeen()
                                currentScreen = MonevScreen.Dashboard
                            }
                            SetupScreen(
                                viewModel = readinessViewModel,
                                onDone = { currentScreen = MonevScreen.Dashboard },
                            )
                        }

                        MonevScreen.AutoSubmit -> {
                            BackHandler {
                                currentScreen = MonevScreen.Dashboard
                            }
                            AutoSubmitScreen(
                                viewModel = autoSubmitViewModel,
                                onNavigateBack = { currentScreen = MonevScreen.Dashboard },
                            )
                        }

                        MonevScreen.Friends -> {
                            BackHandler {
                                currentScreen = MonevScreen.Dashboard
                            }
                            FriendsScreen(
                                viewModel = friendsViewModel,
                                onNavigateBack = { currentScreen = MonevScreen.Dashboard },
                            )
                        }

                        MonevScreen.About -> {
                            BackHandler {
                                currentScreen = MonevScreen.Dashboard
                            }
                            AboutScreen(
                                monevRepository = deps.monevRepository,
                                widgetUpdater = deps.widgetUpdater,
                                onNavigateBack = { currentScreen = MonevScreen.Dashboard },
                                onLoggedOut = {
                                    sessionGeneration++
                                    allowBackFromLogin = false
                                    currentScreen = MonevScreen.Login
                                },
                            )
                        }

                        else -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionBootstrapScreen() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "MonevWidget",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Memeriksa sesi SiapKerja...",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
