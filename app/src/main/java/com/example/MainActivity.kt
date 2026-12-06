package com.example

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.ReceiveScreen
import com.example.ui.screens.SendScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.NfcShareViewModel
import kotlinx.coroutines.launch

object AppRoutes {
    const val ROUTE_SEND = "send"
    const val ROUTE_RECEIVE = "receive"
    const val ROUTE_HISTORY = "history"
    const val ROUTE_DIAGNOSTICS = "diagnostics"
}

private data class NavDestinationItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    NfcShareApp()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NfcShareApp(
    viewModel: NfcShareViewModel = viewModel()
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val hardwareStatus by viewModel.hardwareStatus.collectAsStateWithLifecycle()
    val selectedItems by viewModel.selectedItems.collectAsStateWithLifecycle()
    val textMessage by viewModel.textMessage.collectAsStateWithLifecycle()
    val shareMode by viewModel.shareMode.collectAsStateWithLifecycle()
    val senderState by viewModel.senderState.collectAsStateWithLifecycle()
    val receiverState by viewModel.receiverState.collectAsStateWithLifecycle()
    val isReceivingActive by viewModel.isReceivingActive.collectAsStateWithLifecycle()
    val isDiagnosticActive by viewModel.isDiagnosticActive.collectAsStateWithLifecycle()
    val tagInspection by viewModel.tagInspection.collectAsStateWithLifecycle()
    val receivedHistory by viewModel.receivedHistory.collectAsStateWithLifecycle()
    val apduLogs by viewModel.apduLogs.collectAsStateWithLifecycle()

    val navItems = remember {
        listOf(
            NavDestinationItem(
                route = AppRoutes.ROUTE_SEND,
                labelRes = R.string.nav_send,
                selectedIcon = Icons.AutoMirrored.Rounded.Send,
                unselectedIcon = Icons.AutoMirrored.Outlined.Send,
                testTag = "nav_send_tab"
            ),
            NavDestinationItem(
                route = AppRoutes.ROUTE_RECEIVE,
                labelRes = R.string.nav_receive,
                selectedIcon = Icons.Rounded.Download,
                unselectedIcon = Icons.Outlined.Download,
                testTag = "nav_receive_tab"
            ),
            NavDestinationItem(
                route = AppRoutes.ROUTE_HISTORY,
                labelRes = R.string.nav_history,
                selectedIcon = Icons.Rounded.Folder,
                unselectedIcon = Icons.Outlined.Folder,
                testTag = "nav_history_tab"
            ),
            NavDestinationItem(
                route = AppRoutes.ROUTE_DIAGNOSTICS,
                labelRes = R.string.nav_test,
                selectedIcon = Icons.Rounded.BugReport,
                unselectedIcon = Icons.Outlined.BugReport,
                testTag = "nav_diagnostics_tab"
            )
        )
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val openNfcSettings: () -> Unit = {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        navItems.forEach { item ->
                            val selected = currentDestination?.hierarchy?.any { it.route == item.route } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(item.route) },
                                modifier = Modifier.testTag(item.testTag),
                                icon = {
                                    val iconVec = if (selected) item.selectedIcon else item.unselectedIcon
                                    if (item.route == AppRoutes.ROUTE_HISTORY && receivedHistory.isNotEmpty()) {
                                        BadgedBox(
                                            badge = {
                                                Badge { Text(receivedHistory.size.toString()) }
                                            }
                                        ) {
                                            Icon(iconVec, contentDescription = stringResource(item.labelRes))
                                        }
                                    } else {
                                        Icon(iconVec, contentDescription = stringResource(item.labelRes))
                                    }
                                },
                                label = { Text(stringResource(item.labelRes)) }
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
                if (useRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        navItems.forEach { item ->
                            val selected = currentDestination?.hierarchy?.any { it.route == item.route } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(item.route) },
                                modifier = Modifier.testTag(item.testTag),
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) }
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = AppRoutes.ROUTE_SEND,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 720.dp)
                    ) {
                        composable(AppRoutes.ROUTE_SEND) {
                            SendScreen(
                                hardwareStatus = hardwareStatus,
                                selectedItems = selectedItems,
                                textMessage = textMessage,
                                shareMode = shareMode,
                                senderState = senderState,
                                onAddUris = viewModel::addPickedUris,
                                onRemoveItem = viewModel::removeSelectedItem,
                                onClearItems = viewModel::clearSelectedItems,
                                onTextChanged = viewModel::updateTextMessage,
                                onSelectMode = viewModel::selectShareMode,
                                onStartSend = viewModel::startSendingSession,
                                onStopSend = viewModel::stopSendingSession,
                                onDismissState = viewModel::resetSenderState,
                                onOpenNfcSettings = openNfcSettings,
                                onRefreshStatus = viewModel::refreshHardwareStatus
                            )
                        }

                        composable(AppRoutes.ROUTE_RECEIVE) {
                            ReceiveScreen(
                                hardwareStatus = hardwareStatus,
                                isReceivingActive = isReceivingActive,
                                receiverState = receiverState,
                                onStartReceive = viewModel::startReceivingMode,
                                onStopReceive = viewModel::stopReceivingMode,
                                onDismissState = viewModel::resetReceiverState,
                                onOpenNfcSettings = openNfcSettings,
                                onRefreshStatus = viewModel::refreshHardwareStatus,
                                onNavigateToHistory = { navigateToTab(AppRoutes.ROUTE_HISTORY) }
                            )
                        }

                        composable(AppRoutes.ROUTE_HISTORY) {
                            HistoryScreen(
                                items = receivedHistory,
                                onOpenFile = { rec -> viewModel.openReceivedFile(context, rec) },
                                onDeleteRecord = viewModel::deleteHistoryRecord,
                                onNotifyCopied = {
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar("متن در حافظه کپی شد")
                                    }
                                }
                            )
                        }

                        composable(AppRoutes.ROUTE_DIAGNOSTICS) {
                            DiagnosticsScreen(
                                hardwareStatus = hardwareStatus,
                                isDiagnosticActive = isDiagnosticActive,
                                tagInspection = tagInspection,
                                apduLogs = apduLogs,
                                onStartDiagnostic = viewModel::startDiagnosticReader,
                                onStopDiagnostic = viewModel::stopDiagnosticReader,
                                onClearLogs = viewModel::clearLogs,
                                onOpenNfcSettings = openNfcSettings,
                                onRefreshStatus = viewModel::refreshHardwareStatus
                            )
                        }
                    }
                }
            }
        }
    }
}
