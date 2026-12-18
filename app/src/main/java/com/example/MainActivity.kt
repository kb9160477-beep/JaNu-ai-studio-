package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ai.AiStudioEngine
import com.example.auth.authStateFlow
import com.example.data.FirestoreStudioRepository
import com.example.data.LocalCreationsRepository
import com.example.data.PreferencesRepository
import com.example.localization.StudioLocalization
import com.example.media.VideoAdComposer
import com.example.model.AppLanguage
import com.example.model.StudioCategory
import com.example.model.UiState
import com.example.security.configureAppCheck
import com.example.ui.screens.AccountScreen
import com.example.ui.screens.AdminDashboardScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.BannerGeneratorScreen
import com.example.ui.screens.HomeDashboardScreen
import com.example.ui.screens.LogoGeneratorScreen
import com.example.ui.screens.MyCreationsScreen
import com.example.ui.screens.PosterGeneratorScreen
import com.example.ui.screens.SocialMediaContentScreen
import com.example.ui.screens.VideoAdGeneratorScreen
import com.example.ui.theme.BackgroundObsidian
import com.example.ui.theme.JanuStudioTheme
import com.example.viewmodel.StudioViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

const val ROUTE_DASHBOARD = "dashboard"
const val ROUTE_POSTER = "poster"
const val ROUTE_LOGO = "logo"
const val ROUTE_BANNER = "banner"
const val ROUTE_VIDEO = "video"
const val ROUTE_SOCIAL = "social"
const val ROUTE_CREATIONS = "creations"
const val ROUTE_ACCOUNT = "account"
const val ROUTE_ADMIN = "admin"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch Intent before UI or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(BackgroundObsidian.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(BackgroundObsidian.toArgb())
        )

        setContent {
            JanuStudioRoot()
        }
    }
}

@Composable
fun JanuStudioRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefsRepo = remember(context) { PreferencesRepository(context.applicationContext) }
    val language by prefsRepo.languageFlow.collectAsStateWithLifecycle(initialValue = AppLanguage.ENGLISH)
    val isGuestMode by prefsRepo.guestModeFlow.collectAsStateWithLifecycle(initialValue = false)

    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)

    val layoutDirection = if (language == AppLanguage.URDU) LayoutDirection.Rtl else LayoutDirection.Ltr
    val strings = StudioLocalization.get(language)

    val toggleLanguage: () -> Unit = {
        val next = if (language == AppLanguage.ENGLISH) AppLanguage.URDU else AppLanguage.ENGLISH
        scope.launch { prefsRepo.setLanguage(next) }
    }

    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        JanuStudioTheme(language = language) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                val user = currentUser
                if (user == null && !isGuestMode) {
                    AuthScreen(
                        strings = strings,
                        language = language,
                        onToggleLanguage = toggleLanguage,
                        onAuthSuccess = {
                            scope.launch { prefsRepo.setGuestMode(false) }
                        },
                        onContinueAsGuest = {
                            scope.launch { prefsRepo.setGuestMode(true) }
                        }
                    )
                } else {
                    val accountKey = user?.uid ?: "guest"
                    key(accountKey) {
                        val viewModel: StudioViewModel = viewModel(
                            key = accountKey,
                            factory = viewModelFactory {
                                initializer {
                                    val app = checkNotNull(this[APPLICATION_KEY]) {
                                        "APPLICATION_KEY missing from CreationExtras"
                                    }
                                    val firestoreRepo = if (user != null) {
                                        val dbId = app.getString(R.string.firestore_database_id)
                                        val db = FirebaseFirestore.getInstance(dbId)
                                        FirestoreStudioRepository(db)
                                    } else {
                                        null
                                    }
                                    StudioViewModel(
                                        aiEngine = AiStudioEngine(),
                                        localRepo = LocalCreationsRepository(app),
                                        prefsRepo = PreferencesRepository(app),
                                        videoComposer = VideoAdComposer(app),
                                        firestoreRepo = firestoreRepo,
                                        currentUserId = user?.uid,
                                        currentUserEmail = user?.email
                                    )
                                }
                            }
                        )

                        StudioMainShell(
                            viewModel = viewModel,
                            language = language,
                            userEmail = user?.email,
                            onSignedOut = {
                                scope.launch { prefsRepo.setGuestMode(false) }
                            },
                            onGoogleUpgradeSuccess = {
                                scope.launch { prefsRepo.setGuestMode(false) }
                            }
                        )
                    }
                }
            }
        }
    }
}

private data class NavDestinationItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
private fun StudioMainShell(
    viewModel: StudioViewModel,
    language: AppLanguage,
    userEmail: String?,
    onSignedOut: () -> Unit,
    onGoogleUpgradeSuccess: () -> Unit
) {
    val strings = StudioLocalization.get(language)
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_DASHBOARD

    val creationsState by viewModel.creationsState.collectAsStateWithLifecycle()
    val userProfile by viewModel.userProfileState.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    val toggleLanguage = {
        val next = if (language == AppLanguage.ENGLISH) AppLanguage.URDU else AppLanguage.ENGLISH
        viewModel.setLanguage(next)
    }

    val navItems = listOf(
        NavDestinationItem(ROUTE_DASHBOARD, strings.navHome, Icons.Filled.Home, Icons.Outlined.Home, "nav_home"),
        NavDestinationItem(ROUTE_POSTER, strings.navCreate, Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome, "nav_create"),
        NavDestinationItem(ROUTE_CREATIONS, strings.navCreations, Icons.Filled.Collections, Icons.Outlined.Collections, "nav_creations"),
        NavDestinationItem(ROUTE_ACCOUNT, strings.navAccount, Icons.Filled.AccountCircle, Icons.Outlined.AccountCircle, "nav_account")
    )

    val isCreateSection = currentRoute in setOf(ROUTE_POSTER, ROUTE_LOGO, ROUTE_BANNER, ROUTE_VIDEO, ROUTE_SOCIAL)

    val navigateTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val openCategory: (StudioCategory) -> Unit = { category ->
        val route = when (category) {
            StudioCategory.POSTER -> ROUTE_POSTER
            StudioCategory.LOGO -> ROUTE_LOGO
            StudioCategory.BANNER -> ROUTE_BANNER
            StudioCategory.VIDEO -> ROUTE_VIDEO
            StudioCategory.SOCIAL -> ROUTE_SOCIAL
        }
        navController.navigate(route) { launchSingleTop = true }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail && currentRoute != ROUTE_ADMIN) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 4.dp
                    ) {
                        navItems.forEach { item ->
                            val selected = if (item.route == ROUTE_POSTER) isCreateSection else currentRoute == item.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTab(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = { Text(item.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primary,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail && currentRoute != ROUTE_ADMIN) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        navItems.forEach { item ->
                            val selected = if (item.route == ROUTE_POSTER) isCreateSection else currentRoute == item.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTab(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = { Text(item.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primary,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_DASHBOARD
                    ) {
                        composable(ROUTE_DASHBOARD) {
                            val recent = (creationsState as? UiState.Success)?.data.orEmpty()
                            HomeDashboardScreen(
                                strings = strings,
                                language = language,
                                userProfile = userProfile,
                                isGuestMode = viewModel.isGuestMode,
                                recentCreations = recent,
                                onToggleLanguage = toggleLanguage,
                                onOpenTool = openCategory,
                                onOpenCreations = { navigateTab(ROUTE_CREATIONS) }
                            )
                        }
                        composable(ROUTE_POSTER) {
                            PosterGeneratorScreen(
                                viewModel = viewModel,
                                strings = strings,
                                language = language,
                                onToggleLanguage = toggleLanguage,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(ROUTE_LOGO) {
                            LogoGeneratorScreen(
                                viewModel = viewModel,
                                strings = strings,
                                language = language,
                                onToggleLanguage = toggleLanguage,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(ROUTE_BANNER) {
                            BannerGeneratorScreen(
                                viewModel = viewModel,
                                strings = strings,
                                language = language,
                                onToggleLanguage = toggleLanguage,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(ROUTE_VIDEO) {
                            VideoAdGeneratorScreen(
                                viewModel = viewModel,
                                strings = strings,
                                language = language,
                                onToggleLanguage = toggleLanguage,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(ROUTE_SOCIAL) {
                            SocialMediaContentScreen(
                                viewModel = viewModel,
                                strings = strings,
                                language = language,
                                onToggleLanguage = toggleLanguage,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(ROUTE_CREATIONS) {
                            MyCreationsScreen(
                                viewModel = viewModel,
                                strings = strings,
                                language = language,
                                onToggleLanguage = toggleLanguage
                            )
                        }
                        composable(ROUTE_ACCOUNT) {
                            AccountScreen(
                                viewModel = viewModel,
                                strings = strings,
                                language = language,
                                userEmail = userEmail,
                                onToggleLanguage = toggleLanguage,
                                onOpenAdminPanel = {
                                    navController.navigate(ROUTE_ADMIN) { launchSingleTop = true }
                                },
                                onGoogleUpgradeSuccess = onGoogleUpgradeSuccess,
                                onSignedOut = onSignedOut
                            )
                        }
                        composable(ROUTE_ADMIN) {
                            AdminDashboardScreen(
                                viewModel = viewModel,
                                strings = strings,
                                language = language,
                                onToggleLanguage = toggleLanguage,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
