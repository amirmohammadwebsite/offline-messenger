package com.arena.offlinemessenger.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.arena.offlinemessenger.ui.screens.ChatScreen
import com.arena.offlinemessenger.ui.screens.ChatsScreen
import com.arena.offlinemessenger.ui.screens.ConnectionsScreen
import com.arena.offlinemessenger.ui.screens.FilesScreen
import com.arena.offlinemessenger.ui.screens.GuideScreen
import com.arena.offlinemessenger.ui.screens.NearbyScreen
import com.arena.offlinemessenger.ui.screens.SecurityScreen
import com.arena.offlinemessenger.ui.screens.SettingsScreen
import com.arena.offlinemessenger.ui.screens.TrustedDevicesScreen
import com.arena.offlinemessenger.ui.viewmodel.ChatViewModel
import com.arena.offlinemessenger.ui.viewmodel.MainViewModel

private data class BottomItem(val route: String, val label: String, val icon: ImageVector)

private val bottomItems = listOf(
    BottomItem(NavRoutes.CHATS, "گفت‌وگوها", Icons.Default.ChatBubble),
    BottomItem(NavRoutes.NEARBY, "اطراف", Icons.Default.Radar),
    BottomItem(NavRoutes.CONNECTIONS, "اتصال‌ها", Icons.Default.Hub),
    BottomItem("files", "فایل‌ها", Icons.Default.Folder),
    BottomItem(NavRoutes.SETTINGS, "تنظیمات", Icons.Default.Settings)
)

@Composable
fun AppRoot(
    mainViewModel: MainViewModel,
    chatViewModel: ChatViewModel,
    onStartService: () -> Unit,
    onStopService: () -> Unit
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiMessage by mainViewModel.uiMessage.collectAsState()
    val approval by mainViewModel.approvalRequest.collectAsState()

    LaunchedEffect(uiMessage) {
        uiMessage?.let {
            snackbarHostState.showSnackbar(it.text)
            mainViewModel.consumeUiMessage()
        }
    }

    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showBottomBar = currentRoute in bottomItems.map { it.route }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    bottomItems.forEach { item ->
                        val selected = currentRoute == item.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(item.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = { Text(item.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = NavRoutes.CHATS,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(NavRoutes.CHATS) {
                ChatsScreen(
                    viewModel = mainViewModel,
                    onOpenChat = { peerId, peerName ->
                        mainViewModel.openConversation(peerId, peerName)
                        navController.navigate(NavRoutes.chat(peerId, peerName))
                    }
                )
            }
            composable(NavRoutes.NEARBY) {
                NearbyScreen(
                    viewModel = mainViewModel,
                    onOpenChat = { peerId, peerName ->
                        mainViewModel.openConversation(peerId, peerName)
                        navController.navigate(NavRoutes.chat(peerId, peerName))
                    }
                )
            }
            composable(NavRoutes.CONNECTIONS) {
                ConnectionsScreen(
                    viewModel = mainViewModel,
                    onStartService = onStartService,
                    onStopService = onStopService
                )
            }
            composable("files") {
                FilesScreen(viewModel = mainViewModel, onBack = { navController.popBackStack() })
            }
            composable(NavRoutes.SETTINGS) {
                SettingsScreen(
                    viewModel = mainViewModel,
                    onOpenTrusted = { navController.navigate(NavRoutes.TRUSTED_DEVICES) },
                    onOpenSecurity = { navController.navigate(NavRoutes.SECURITY) },
                    onOpenGuide = { navController.navigate(NavRoutes.GUIDE) }
                )
            }
            composable(NavRoutes.TRUSTED_DEVICES) {
                TrustedDevicesScreen(viewModel = mainViewModel, onBack = { navController.popBackStack() })
            }
            composable(NavRoutes.SECURITY) {
                SecurityScreen(viewModel = mainViewModel, onBack = { navController.popBackStack() })
            }
            composable(NavRoutes.GUIDE) {
                GuideScreen(onBack = { navController.popBackStack() })
            }
            composable(
                route = NavRoutes.CHAT,
                arguments = listOf(
                    navArgument("peerId") { type = NavType.StringType },
                    navArgument("peerName") { type = NavType.StringType }
                )
            ) { backStackEntry ->
                val peerId = Uri.decode(backStackEntry.arguments?.getString("peerId") ?: "")
                val peerName = Uri.decode(backStackEntry.arguments?.getString("peerName") ?: "")
                ChatScreen(
                    peerId = peerId,
                    peerNameArg = peerName,
                    viewModel = chatViewModel,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }

    if (approval != null) {
        val req = approval!!
        AlertDialog(
            onDismissRequest = { mainViewModel.dismissApproval() },
            title = { Text("درخواست اتصال") },
            text = {
                Text("دستگاه «${req.displayName}» می‌خواهد متصل شود.\n\nاثر انگشت:\n${req.fingerprint}\n\nاگر این دستگاه را می‌شناسید تأیید کنید.")
            },
            confirmButton = {
                TextButton(onClick = { mainViewModel.approveConnection(req.linkId, trust = true) }) {
                    Text("تأیید و اعتماد")
                }
            },
            dismissButton = {
                TextButton(onClick = { mainViewModel.rejectConnection(req.linkId) }) {
                    Text("رد کردن")
                }
            }
        )
    }
}
