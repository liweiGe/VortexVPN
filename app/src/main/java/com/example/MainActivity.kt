package com.example

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.RssFeed
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.model.VpnStatus
import com.example.ui.components.PerAppProxyDialog
import com.example.ui.screens.ConnectScreen
import com.example.ui.screens.NodesScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SubscriptionsScreen
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricCyanContainer
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.TextMuted
import com.example.ui.theme.VortexVpnTheme
import com.example.ui.viewmodel.AppDestination
import com.example.ui.viewmodel.VortexViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        val app = application as VortexApp
        setContent {
            VortexVpnTheme {
                val vm: VortexViewModel = viewModel(factory = VortexViewModel.Factory(app))
                VortexMainShell(viewModel = vm)
            }
        }
    }
}

private data class NavItemSpec(
    val destination: AppDestination,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val navItems = listOf(
    NavItemSpec(
        destination = AppDestination.CONNECT,
        label = "连接",
        selectedIcon = Icons.Rounded.Shield,
        unselectedIcon = Icons.Outlined.Shield,
        testTag = "nav_tab_connect"
    ),
    NavItemSpec(
        destination = AppDestination.NODES,
        label = "节点",
        selectedIcon = Icons.Rounded.Dns,
        unselectedIcon = Icons.Outlined.Dns,
        testTag = "nav_tab_nodes"
    ),
    NavItemSpec(
        destination = AppDestination.SUBSCRIPTIONS,
        label = "订阅",
        selectedIcon = Icons.Rounded.RssFeed,
        unselectedIcon = Icons.Outlined.RssFeed,
        testTag = "nav_tab_subscriptions"
    ),
    NavItemSpec(
        destination = AppDestination.SETTINGS,
        label = "设置",
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_tab_settings"
    )
)

@Composable
fun VortexMainShell(viewModel: VortexViewModel) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentDest by viewModel.currentDestination.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showPerAppDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.toastMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    // Launcher for official Android VpnService.prepare() consent dialog
    val vpnConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.startVpnConnection(context)
        } else {
            viewModel.onVpnPermissionDenied()
        }
    }

    fun requestVpnConsentAndConnect() {
        val prepareIntent = VpnService.prepare(context)
        if (prepareIntent != null) {
            vpnConsentLauncher.launch(prepareIntent)
        } else {
            viewModel.startVpnConnection(context)
        }
    }

    // Android 13+ runtime notification permission for persistent VPN foreground status
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        requestVpnConsentAndConnect()
    }

    fun onToggleVpnConnection() {
        val status = uiState.runtime.status
        if (status == VpnStatus.CONNECTED || status == VpnStatus.CONNECTING) {
            viewModel.disconnectVpn(context)
            return
        }
        if (uiState.selectedNode == null) {
            viewModel.startVpnConnection(context)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        requestVpnConsentAndConnect()
    }

    BackHandler(enabled = currentDest != AppDestination.CONNECT) {
        viewModel.navigateTo(AppDestination.CONNECT)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = ObsidianVoid,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        containerColor = ObsidianSurface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        navItems.forEach { item ->
                            val selected = currentDest == item.destination
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.navigateTo(item.destination) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = { Text(item.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = ElectricCyan,
                                    selectedTextColor = ElectricCyan,
                                    indicatorColor = ElectricCyanContainer,
                                    unselectedIconColor = TextMuted,
                                    unselectedTextColor = TextMuted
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
                if (useNavRail) {
                    NavigationRail(
                        containerColor = ObsidianSurface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        navItems.forEach { item ->
                            val selected = currentDest == item.destination
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.navigateTo(item.destination) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = { Text(item.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = ElectricCyan,
                                    selectedTextColor = ElectricCyan,
                                    indicatorColor = ElectricCyanContainer,
                                    unselectedIconColor = TextMuted,
                                    unselectedTextColor = TextMuted
                                ),
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }

                Box(
                    contentAlignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 760.dp)
                    ) {
                        when (currentDest) {
                            AppDestination.CONNECT -> ConnectScreen(
                                uiState = uiState,
                                onToggleConnection = ::onToggleVpnConnection,
                                onVerifyGoogle = { viewModel.checkGoogleConnectivity(context) },
                                onOpenNodes = { viewModel.navigateTo(AppDestination.NODES) },
                                onOpenSubscriptions = { viewModel.navigateTo(AppDestination.SUBSCRIPTIONS) },
                                onSelectRoutingMode = viewModel::setRoutingMode,
                                onSelectFastestNode = { viewModel.selectFastestNode(context) },
                                onOpenPerAppProxy = { showPerAppDialog = true }
                            )
                            AppDestination.NODES -> NodesScreen(
                                uiState = uiState,
                                onSelectNode = { node -> viewModel.selectNode(node, context) },
                                onPingNode = viewModel::pingNode,
                                onPingAllVisible = viewModel::pingVisibleNodes,
                                onToggleFavorite = viewModel::toggleFavorite,
                                onDeleteNode = viewModel::deleteNode,
                                onImportRawNodes = viewModel::importNodesFromText,
                                onFilterChange = viewModel::setSubscriptionFilter,
                                onSearchChange = viewModel::setSearchQuery,
                                onToggleSortByLatency = viewModel::toggleSortByLatency,
                                onGoToSubscriptions = { viewModel.navigateTo(AppDestination.SUBSCRIPTIONS) }
                            )
                            AppDestination.SUBSCRIPTIONS -> SubscriptionsScreen(
                                uiState = uiState,
                                onAddSubscription = viewModel::addSubscription,
                                onEditSubscription = viewModel::editSubscription,
                                onRefreshSubscription = viewModel::refreshSubscription,
                                onRefreshAll = viewModel::refreshAllSubscriptions,
                                onDeleteSubscription = viewModel::deleteSubscription,
                                onViewSubscriptionNodes = { subId ->
                                    viewModel.setSubscriptionFilter(subId)
                                    viewModel.navigateTo(AppDestination.NODES)
                                }
                            )
                            AppDestination.SETTINGS -> SettingsScreen(
                                uiState = uiState,
                                onSetDns = viewModel::setDnsServer,
                                onSetDomesticDns = viewModel::setDomesticDnsServer,
                                onSetMtu = viewModel::setMtu,
                                onSetIpv6 = viewModel::setIpv6Enabled,
                                onSetAutoPing = viewModel::setAutoPingOnSync,
                                onSetAutoFailover = viewModel::setAutoFailoverEnabled,
                                onSetNetworkRecovery = viewModel::setNetworkRecoveryEnabled,
                                onOpenPerAppDialog = { showPerAppDialog = true },
                                onApplyGoogleSuitePreset = viewModel::applyGoogleSuitePreset,
                                onUpdateGeoAssets = viewModel::updateGeoAssets,
                                onClearCertCache = { viewModel.clearCertAndDnsCache(context) },
                                onClearLogs = viewModel::clearLogs
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPerAppDialog) {
        PerAppProxyDialog(
            initialMode = uiState.settings.perAppMode,
            initialSelectedPackages = uiState.settings.perAppPackages,
            installedApps = uiState.installedApps,
            isLoadingApps = uiState.isLoadingApps,
            onRequestLoadApps = viewModel::loadInstalledApps,
            onDismiss = { showPerAppDialog = false },
            onConfirm = { mode, pkgs ->
                viewModel.savePerAppProxy(mode, pkgs)
                showPerAppDialog = false
            }
        )
    }
}
