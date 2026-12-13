package id.monev.widget.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import id.monev.widget.R
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.ui.about.AboutScreen
import id.monev.widget.ui.auth.SiapKerjaLoginScreen
import id.monev.widget.ui.autosubmit.AutoSubmitScreen
import id.monev.widget.ui.autosubmit.AutoSubmitViewModel
import id.monev.widget.ui.components.StateScreen
import id.monev.widget.ui.dashboard.DashboardScreen
import id.monev.widget.ui.dashboard.DashboardViewModel
import id.monev.widget.ui.friends.FriendsScreen
import id.monev.widget.ui.friends.FriendsViewModel
import id.monev.widget.ui.theme.MonevTheme
import id.monev.widget.ui.setup.ReadinessViewModel
import id.monev.widget.ui.setup.SetupScreen
import id.monev.widget.ui.themes.ThemeStoreScreen
import id.monev.widget.ui.themes.ThemeStoreViewModel
import id.monev.widget.ui.update.updateBannerFor
import id.monev.widget.ui.welcome.WelcomeScreen
import id.monev.widget.widget.WidgetMascotState
import id.monev.widget.worker.MonevNotificationHelper

/** Top-level destinations for MonevWidget. */
enum class MonevScreen {
    Welcome,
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
    initialTarget: String? = null,
) {
    MonevTheme {
        var currentScreen by rememberSaveable { mutableStateOf<MonevScreen?>(null) }
        var allowBackFromLogin by rememberSaveable { mutableStateOf(false) }
        var sessionGeneration by rememberSaveable { mutableIntStateOf(0) }
        val context = LocalContext.current

        LaunchedEffect(deps, initialTarget) {
            if (currentScreen == null) {
                val hasSession = deps.monevRepository.hasValidSession()
                currentScreen = when {
                    hasSession && initialTarget == MonevNotificationHelper.TARGET_FRIENDS -> MonevScreen.Friends
                    hasSession -> MonevScreen.Dashboard
                    // A first-time user meets the welcome screen once; a logged-out or expired session goes straight to login.
                    !hasSeenWelcome(context) -> MonevScreen.Welcome
                    else -> MonevScreen.Login
                }
            } else if (
                initialTarget == MonevNotificationHelper.TARGET_FRIENDS &&
                currentScreen != MonevScreen.Welcome &&
                currentScreen != MonevScreen.Login
            ) {
                currentScreen = MonevScreen.Friends
            }
        }

        Surface(
            modifier = modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            AnimatedContent(
                targetState = currentScreen,
                transitionSpec = { screenTransition() },
                label = "screen-transition",
            ) { screen ->
            when (screen) {
                null -> {
                    SessionBootstrapScreen()
                }

                MonevScreen.Welcome -> {
                    WelcomeScreen(
                        onStart = {
                            markWelcomeSeen(context)
                            currentScreen = MonevScreen.Login
                        },
                    )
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
                                        onThemeSynced = { deps.buddyRepository.pushCurrentTheme() },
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

                    val updateState by deps.updateManager.state.collectAsStateWithLifecycle()
                    val updateSettings by deps.updateManager.settings.collectAsStateWithLifecycle()
                    LaunchedEffect(screen) {
                        if (screen == MonevScreen.Dashboard) deps.updateManager.checkIfDue()
                    }

                    when (screen) {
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
                                updateBanner = updateBannerFor(updateState, updateSettings.dismissedVersion),
                                onDismissUpdate = { deps.updateManager.dismissBanner() },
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
                                updateManager = deps.updateManager,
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
}

/** How deep a screen sits: moving to a deeper one slides in from the right, going back slides in from the left. */
private fun MonevScreen?.depth(): Int = when (this) {
    null -> -1
    MonevScreen.Welcome -> 0
    MonevScreen.Login -> 1
    MonevScreen.Dashboard -> 2
    else -> 3
}

private const val WELCOME_PREFS = "monev_welcome"
private const val WELCOME_SEEN_KEY = "seen"

private fun hasSeenWelcome(context: Context): Boolean = runCatching {
    context.getSharedPreferences(WELCOME_PREFS, Context.MODE_PRIVATE).getBoolean(WELCOME_SEEN_KEY, false)
}.getOrDefault(true)

private fun markWelcomeSeen(context: Context) {
    runCatching {
        context.getSharedPreferences(WELCOME_PREFS, Context.MODE_PRIVATE).edit().putBoolean(WELCOME_SEEN_KEY, true).apply()
    }
}

private fun AnimatedContentTransitionScope<MonevScreen?>.screenTransition(): ContentTransform {
    val forward = targetState.depth() > initialState.depth()
    val offset = 6
    return if (forward) {
        (slideInHorizontally(tween(260)) { it / offset } + fadeIn(tween(260))) togetherWith
            (slideOutHorizontally(tween(260)) { -it / offset } + fadeOut(tween(160)))
    } else {
        (slideInHorizontally(tween(260)) { -it / offset } + fadeIn(tween(260))) togetherWith
            (slideOutHorizontally(tween(260)) { it / offset } + fadeOut(tween(160)))
    }
}

@Composable
private fun SessionBootstrapScreen() {
    StateScreen(
        title = stringResource(R.string.app_name),
        message = stringResource(R.string.boot_checking_session),
        themeId = ThemeCatalog.DEFAULT_THEME_ID,
        mascotState = WidgetMascotState.CHILL_HOLIDAY,
    )
}
