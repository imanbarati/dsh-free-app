package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.AiRoutingViewModel
import com.example.ui.DshViewModel
import com.example.ui.screens.ChatWorkbenchScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.GatewayScreen
import com.example.ui.screens.ModelsAndChainsScreen
import com.example.ui.theme.DshFreeTheme
import com.example.ui.theme.LocalDshColors
import kotlinx.coroutines.launch

enum class DshDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    WORKBENCH("workbench", R.string.nav_workbench, Icons.Filled.Terminal, Icons.Outlined.Terminal),
    ROSTER("roster", R.string.nav_roster, Icons.Filled.Hub, Icons.Outlined.Hub),
    GATEWAY("gateway", R.string.nav_gateway, Icons.Filled.Router, Icons.Outlined.Router),
    METRICS("metrics", R.string.nav_metrics, Icons.Filled.BarChart, Icons.Outlined.BarChart)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: DshViewModel = viewModel()
            val routingViewModel: AiRoutingViewModel = viewModel(
                factory = AiRoutingViewModel.Factory(applicationContext)
            )
            val settings by viewModel.settings.collectAsStateWithLifecycle()

            DshFreeTheme(darkTheme = settings.darkTheme) {
                DshAppShell(viewModel = viewModel, routingViewModel = routingViewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DshAppShell(
    viewModel: DshViewModel,
    routingViewModel: AiRoutingViewModel
) {
    val channels by viewModel.channels.collectAsStateWithLifecycle()
    val models by viewModel.models.collectAsStateWithLifecycle()
    val chains by viewModel.chains.collectAsStateWithLifecycle()
    val recentLogs by viewModel.recentLogs.collectAsStateWithLifecycle()
    val dailyAggregates by viewModel.dailyAggregates.collectAsStateWithLifecycle()
    val chatMessages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val gatewayState by viewModel.gatewayState.collectAsStateWithLifecycle()
    val metrics by viewModel.dashboardMetrics.collectAsStateWithLifecycle()
    val routingState by routingViewModel.uiState.collectAsStateWithLifecycle()
    val isSyncingRoster by viewModel.isSyncingRoster.collectAsStateWithLifecycle()
    val probingIds by viewModel.probingModelIds.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val loopbackTestResult by viewModel.loopbackTestResult.collectAsStateWithLifecycle()

    var currentDestination by rememberSaveable { mutableStateOf(DshDestination.WORKBENCH) }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val dshColors = LocalDshColors.current

    BackHandler(enabled = currentDestination != DshDestination.WORKBENCH) {
        currentDestination = DshDestination.WORKBENCH
    }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissStatusBanner()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 640.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_app_icon_dsh_1796019215846),
                                contentDescription = stringResource(R.string.cd_app_logo),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    text = stringResource(R.string.subtitle_harness),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    actions = {
                        Surface(
                            color = if (gatewayState.isRunning) dshColors.healthyContainer else MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(
                                1.dp,
                                if (gatewayState.isRunning) dshColors.healthy.copy(alpha = 0.4f) else dshColors.borderSubtle
                            ),
                            onClick = { currentDestination = DshDestination.GATEWAY },
                            modifier = Modifier.testTag("topbar_gateway_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (gatewayState.isRunning) dshColors.healthy else dshColors.withdrawn)
                                )
                                Text(
                                    text = if (gatewayState.isRunning) ":${gatewayState.port}" else "OFF",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (gatewayState.isRunning) dshColors.healthy else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                        IconButton(
                            onClick = { viewModel.toggleDarkTheme() },
                            modifier = Modifier.testTag("topbar_theme_toggle")
                        ) {
                            Icon(
                                imageVector = if (settings.darkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                                contentDescription = stringResource(R.string.cd_toggle_theme),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        DshDestination.entries.forEach { dest ->
                            val selected = currentDestination == dest
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentDestination = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag("nav_${dest.route}")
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
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        DshDestination.entries.forEach { dest ->
                            val selected = currentDestination == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentDestination = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (currentDestination) {
                        DshDestination.WORKBENCH -> ChatWorkbenchScreen(
                            messages = chatMessages,
                            streamingDraft = routingState.toStreamingDraft(),
                            routingState = routingState,
                            models = models,
                            chains = chains,
                            settings = settings,
                            isSyncingRoster = isSyncingRoster,
                            gatewayRunning = gatewayState.isRunning,
                            onSendPrompt = { prompt -> routingViewModel.routePrompt(prompt) },
                            onStopStreaming = routingViewModel::cancelRouting,
                            onClearChat = {
                                routingViewModel.cancelRouting()
                                viewModel.clearChat()
                            },
                            onSelectTarget = viewModel::selectTarget,
                            onCycleReasoning = viewModel::updateReasoningEffort,
                            onRefreshRoster = { viewModel.refreshRoster(silent = false) },
                            onSetPreferLocalFirst = routingViewModel::setPreferLocalServerFirst,
                            onToggleTierEnabled = routingViewModel::toggleTierEnabled,
                            onMoveTierPriority = routingViewModel::moveTierPriority
                        )

                        DshDestination.ROSTER -> ModelsAndChainsScreen(
                            models = models,
                            chains = chains,
                            channels = channels,
                            isSyncingRoster = isSyncingRoster,
                            probingModelIds = probingIds,
                            onRefreshRoster = { viewModel.refreshRoster(silent = false) },
                            onProbeModel = viewModel::probeModel,
                            onProbeTopFree = viewModel::probeTopFreeModels,
                            onOpenModelInChat = { targetId ->
                                viewModel.selectTarget(targetId)
                                currentDestination = DshDestination.WORKBENCH
                            },
                            onToggleChannel = viewModel::toggleChannelEnabled,
                            onSaveChannel = viewModel::upsertChannel,
                            onDeleteChannel = viewModel::deleteChannel,
                            onCreateChain = { name, desc, hops ->
                                viewModel.createOrUpdateChain(null, name, desc, hops)
                            },
                            onMoveChainHop = viewModel::moveChainHop,
                            onRemoveChainHop = viewModel::removeChainHop,
                            onAddHopToChain = viewModel::addHopToChain,
                            onDeleteChain = viewModel::deleteChain
                        )

                        DshDestination.GATEWAY -> GatewayScreen(
                            gatewayState = gatewayState,
                            settings = settings,
                            loopbackTestResult = loopbackTestResult,
                            onToggleGateway = viewModel::toggleGatewayServer,
                            onUpdatePort = viewModel::updateGatewayPort,
                            onUpdateBindLan = viewModel::updateBindLan,
                            onUpdateAutoStart = viewModel::updateAutoStartGateway,
                            onRunLoopbackTest = viewModel::runLoopbackSelfTest,
                            onUpdateReasoningEffort = viewModel::updateReasoningEffort,
                            onUpdateEnforceHardBudget = viewModel::updateEnforceHardBudget,
                            onUpdateCustomMaxTokens = viewModel::updateCustomMaxTokens,
                            onUpdateCompactToolOutputs = viewModel::updateCompactToolOutputs,
                            onUpdateToolOutputMaxChars = viewModel::updateToolOutputMaxChars,
                            onUpdateCompactWhitespace = viewModel::updateCompactWhitespace,
                            onUpdateSlidingHistoryTurns = viewModel::updateSlidingHistoryTurns,
                            onCopiedNotice = { notice ->
                                coroutineScope.launch { snackbarHostState.showSnackbar(notice) }
                            }
                        )

                        DshDestination.METRICS -> DashboardScreen(
                            metrics = metrics,
                            dailyAggregates = dailyAggregates,
                            recentLogs = recentLogs,
                            onClearLogs = viewModel::clearLogs
                        )
                    }
                }
            }
        }
    }
}
