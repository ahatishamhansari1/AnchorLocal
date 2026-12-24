package com.anchorlocal.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.anchorlocal.AppConfig
import com.anchorlocal.AppContainer
import com.anchorlocal.ui.chat.ChatScreen
import com.anchorlocal.ui.chat.ChatViewModel
import com.anchorlocal.ui.components.LiveStatusBar
import com.anchorlocal.ui.models.ModelHubScreen
import com.anchorlocal.ui.models.ModelHubViewModel
import kotlinx.coroutines.delay

private enum class AnchorTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    CHAT("chat", "Chat", Icons.Rounded.ChatBubbleOutline),
    MODELS("models", "Models", Icons.Rounded.DownloadForOffline),
}

@Composable
fun MainScaffold(container: AppContainer) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AnchorTab.CHAT.route

    val modelState by container.modelManager.state.collectAsStateWithLifecycle()
    val strictOffline by container.strictOfflinePolicy.enabled.collectAsStateWithLifecycle()
    val blockedCount by container.strictOfflinePolicy.blockedRequestCount.collectAsStateWithLifecycle()

    var memorySnapshot by remember { mutableStateOf(container.memoryInfoProvider.snapshot()) }
    LaunchedEffect(Unit) {
        while (true) {
            memorySnapshot = container.memoryInfoProvider.snapshot()
            delay(AppConfig.RAM_POLL_INTERVAL_MS)
        }
    }

    val chatViewModel: ChatViewModel = viewModel(factory = ChatViewModel.Factory(container))
    val modelHubViewModel: ModelHubViewModel = viewModel(factory = ModelHubViewModel.Factory(container))

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            NavigationBar {
                AnchorTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = currentRoute == tab.route,
                        onClick = {
                            navController.navigate(tab.route) {
                                popUpTo(AnchorTab.CHAT.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LiveStatusBar(
                modelState = modelState,
                memory = memorySnapshot,
                strictOfflineEnabled = strictOffline,
                blockedRequests = blockedCount,
                onToggleStrictOffline = { container.strictOfflinePolicy.toggle() },
                onModelChipClick = {
                    navController.navigate(AnchorTab.MODELS.route) {
                        popUpTo(AnchorTab.CHAT.route) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
            )

            NavHost(
                navController = navController,
                startDestination = AnchorTab.CHAT.route,
                modifier = Modifier.weight(1f),
            ) {
                composable(AnchorTab.CHAT.route) {
                    ChatScreen(
                        viewModel = chatViewModel,
                        onOpenModelHub = {
                            navController.navigate(AnchorTab.MODELS.route) {
                                popUpTo(AnchorTab.CHAT.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                    )
                }
                composable(AnchorTab.MODELS.route) {
                    ModelHubScreen(
                        viewModel = modelHubViewModel,
                        onLoadedChatModel = {
                            // Keep user on Models screen if they want to verify status,
                            // or let them tap Chat explicitly.
                        },
                    )
                }
            }
        }
    }
}
