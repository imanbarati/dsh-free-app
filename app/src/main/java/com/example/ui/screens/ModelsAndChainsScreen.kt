package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelProtocol
import com.example.data.local.FallbackChainEntity
import com.example.data.local.ModelEntity
import com.example.data.local.ModelHealth
import com.example.ui.components.HealthStatusBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalDshColors

@Composable
fun ModelsAndChainsScreen(
    models: List<ModelEntity>,
    chains: List<FallbackChainEntity>,
    channels: List<ChannelEntity>,
    isSyncingRoster: Boolean,
    probingModelIds: Set<String>,
    onRefreshRoster: () -> Unit,
    onProbeModel: (ModelEntity) -> Unit,
    onProbeTopFree: () -> Unit,
    onOpenModelInChat: (String) -> Unit,
    onToggleChannel: (ChannelEntity, Boolean) -> Unit,
    onSaveChannel: (String?, String, String, String, ChannelProtocol, Boolean, String) -> Unit,
    onDeleteChannel: (String) -> Unit,
    onCreateChain: (String, String, List<String>) -> Unit,
    onMoveChainHop: (FallbackChainEntity, Int, Int) -> Unit,
    onRemoveChainHop: (FallbackChainEntity, String) -> Unit,
    onAddHopToChain: (FallbackChainEntity, String) -> Unit,
    onDeleteChain: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedSubTab by rememberSaveable { mutableIntStateOf(0) }
    val subTabs = listOf("Roster (${models.size})", "Chains (${chains.size})", "Channels (${channels.size})")

    var editingChannel by remember { mutableStateOf<ChannelEntity?>(null) }
    var showAddChannelDialog by remember { mutableStateOf(false) }
    var showNewChainDialog by remember { mutableStateOf(false) }
    var addHopTargetChain by remember { mutableStateOf<FallbackChainEntity?>(null) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 860.dp)
        ) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                subTabs.forEachIndexed { index, label ->
                    SegmentedButton(
                        selected = selectedSubTab == index,
                        onClick = { selectedSubTab = index },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = subTabs.size),
                        modifier = Modifier.testTag("roster_subtab_$index")
                    ) {
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            when (selectedSubTab) {
                0 -> LiveRosterTab(
                    models = models,
                    isSyncing = isSyncingRoster,
                    probingIds = probingModelIds,
                    onRefresh = onRefreshRoster,
                    onProbe = onProbeModel,
                    onProbeTopFree = onProbeTopFree,
                    onUseInChat = onOpenModelInChat,
                    modifier = Modifier.weight(1f)
                )

                1 -> FallbackChainsTab(
                    chains = chains,
                    models = models,
                    onNewChain = { showNewChainDialog = true },
                    onUseChainInChat = { chain -> onOpenModelInChat("chain:${chain.id}") },
                    onMoveHop = onMoveChainHop,
                    onRemoveHop = onRemoveChainHop,
                    onRequestAddHop = { chain -> addHopTargetChain = chain },
                    onDeleteChain = onDeleteChain,
                    modifier = Modifier.weight(1f)
                )

                else -> ChannelsTab(
                    channels = channels,
                    isSyncing = isSyncingRoster,
                    onRefresh = onRefreshRoster,
                    onAddChannel = {
                        editingChannel = null
                        showAddChannelDialog = true
                    },
                    onEditChannel = { ch ->
                        editingChannel = ch
                        showAddChannelDialog = true
                    },
                    onToggleChannel = onToggleChannel,
                    onDeleteChannel = onDeleteChannel,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (showAddChannelDialog) {
        ChannelEditorDialog(
            initial = editingChannel,
            onDismiss = { showAddChannelDialog = false },
            onSave = { name, baseUrl, apiKey, protocol, isFree, headers ->
                onSaveChannel(editingChannel?.id, name, baseUrl, apiKey, protocol, isFree, headers)
                showAddChannelDialog = false
            }
        )
    }

    if (showNewChainDialog) {
        NewChainDialog(
            availableModels = models.filter { it.resolvedHealth() != ModelHealth.WITHDRAWN },
            onDismiss = { showNewChainDialog = false },
            onCreate = { name, desc, hops ->
                onCreateChain(name, desc, hops)
                showNewChainDialog = false
            }
        )
    }

    addHopTargetChain?.let { chain ->
        val existing = chain.hopIds().toSet()
        val candidates = models.filter {
            it.resolvedHealth() != ModelHealth.WITHDRAWN && !existing.contains(it.compositeId)
        }
        AlertDialog(
            onDismissRequest = { addHopTargetChain = null },
            title = { Text("Add Hop to chain/${chain.name}") },
            text = {
                if (candidates.isEmpty()) {
                    Text("All active models are already in this chain. Refresh roster to discover more models.")
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.height(280.dp)
                    ) {
                        items(candidates, key = { it.compositeId }) { model ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.small)
                                    .clickable {
                                        onAddHopToChain(chain, model.compositeId)
                                        addHopTargetChain = null
                                    }
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = model.modelId,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily)
                                    )
                                    Text(
                                        text = model.channelName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { addHopTargetChain = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun LiveRosterTab(
    models: List<ModelEntity>,
    isSyncing: Boolean,
    probingIds: Set<String>,
    onRefresh: () -> Unit,
    onProbe: (ModelEntity) -> Unit,
    onProbeTopFree: () -> Unit,
    onUseInChat: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val dshColors = LocalDshColors.current
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var healthFilter by rememberSaveable { mutableStateOf("ALL") }

    val filtered = remember(models, searchQuery, healthFilter) {
        models.filter { m ->
            val matchesQuery = searchQuery.isBlank() ||
                m.modelId.contains(searchQuery, ignoreCase = true) ||
                m.channelName.contains(searchQuery, ignoreCase = true)
            val matchesFilter = when (healthFilter) {
                "LIVE" -> m.resolvedHealth() == ModelHealth.AVAILABLE
                "DEGRADED" -> m.resolvedHealth() == ModelHealth.DEGRADED
                "WITHDRAWN" -> m.resolvedHealth() == ModelHealth.WITHDRAWN
                "FREE" -> m.isFree
                else -> true
            }
            matchesQuery && matchesFilter
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onRefresh,
                    enabled = !isSyncing,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("roster_refresh_button")
                ) {
                    if (isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Sync Live Roster")
                }

                OutlinedButton(
                    onClick = onProbeTopFree,
                    modifier = Modifier.testTag("roster_probe_batch_button")
                ) {
                    Icon(Icons.Filled.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Probe Top 5")
                }
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Filter models or providers…") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("roster_search_input")
            )
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val filters = listOf("ALL" to "All", "FREE" to "Free Lane", "LIVE" to "Live", "DEGRADED" to "Degraded", "WITHDRAWN" to "Withdrawn")
                items(filters) { (key, label) ->
                    FilterChip(
                        selected = healthFilter == key,
                        onClick = { healthFilter = key },
                        label = { Text(label) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, dshColors.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (models.isEmpty()) "No live models loaded yet" else "No models match this filter",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Tap Sync Live Roster to fetch active models straight from OpenCode Zen or your enabled channels.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        items(filtered, key = { it.compositeId }) { model ->
            val isProbing = probingIds.contains(model.compositeId)
            val health = model.resolvedHealth()
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(
                    1.dp,
                    if (health == ModelHealth.WITHDRAWN) dshColors.withdrawn.copy(alpha = 0.45f) else dshColors.borderSubtle
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = model.modelId,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    append(model.channelName)
                                    if (model.isFree) append(" · FREE")
                                    if (model.supportsReasoning) append(" · REASONING")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        HealthStatusBadge(health = health, latencyMs = model.lastLatencyMs)
                    }

                    if (model.refusalReason.isNotBlank()) {
                        Surface(
                            color = if (health == ModelHealth.WITHDRAWN) dshColors.withdrawnContainer else dshColors.degradedContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.WarningAmber,
                                    contentDescription = null,
                                    tint = if (health == ModelHealth.WITHDRAWN) dshColors.withdrawn else dshColors.degraded,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "HTTP ${model.lastHttpStatus}: ${model.refusalReason}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (health == ModelHealth.WITHDRAWN) dshColors.withdrawn else dshColors.degraded,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onProbe(model) },
                            enabled = !isProbing,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (isProbing) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(6.dp))
                                Text("Probing…")
                            } else {
                                Icon(Icons.Filled.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Probe")
                            }
                        }

                        Button(
                            onClick = { onUseInChat(model.compositeId) },
                            enabled = health != ModelHealth.WITHDRAWN,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (health == ModelHealth.WITHDRAWN) "Withdrawn" else "Chat")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FallbackChainsTab(
    chains: List<FallbackChainEntity>,
    models: List<ModelEntity>,
    onNewChain: () -> Unit,
    onUseChainInChat: (FallbackChainEntity) -> Unit,
    onMoveHop: (FallbackChainEntity, Int, Int) -> Unit,
    onRemoveHop: (FallbackChainEntity, String) -> Unit,
    onRequestAddHop: (FallbackChainEntity) -> Unit,
    onDeleteChain: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val dshColors = LocalDshColors.current
    val modelsByComposite = remember(models) { models.associateBy { it.compositeId } }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Button(
                onClick = onNewChain,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("chains_create_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_add_chain))
            }
        }

        items(chains, key = { it.id }) { chain ->
            val hops = chain.hopIds()
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, dshColors.borderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Hub, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column {
                                Text(
                                    text = "chain/${chain.name}",
                                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = chain.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (!chain.isDefault) {
                            IconButton(onClick = { onDeleteChain(chain.id) }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = stringResource(R.string.cd_delete_item),
                                    tint = dshColors.withdrawn
                                )
                            }
                        }
                    }

                    if (hops.isEmpty()) {
                        Text(
                            text = "Dynamic mode: automatically routes through top live free-lane models.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        hops.forEachIndexed { idx, compId ->
                            val model = modelsByComposite[compId]
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = CircleShape,
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "${idx + 1}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = model?.modelId ?: compId.substringAfter("::"),
                                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (model != null) {
                                            Text(
                                                text = "${model.channelName} · ${model.resolvedHealth().name}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { onMoveHop(chain, idx, idx - 1) },
                                        enabled = idx > 0,
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.cd_move_up), modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(
                                        onClick = { onMoveHop(chain, idx, idx + 1) },
                                        enabled = idx < hops.lastIndex,
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(Icons.Filled.ArrowDownward, contentDescription = stringResource(R.string.cd_move_down), modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(
                                        onClick = { onRemoveHop(chain, compId) },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_remove_hop), modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onRequestAddHop(chain) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Hop")
                        }
                        Button(
                            onClick = { onUseChainInChat(chain) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Use Chain")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelsTab(
    channels: List<ChannelEntity>,
    isSyncing: Boolean,
    onRefresh: () -> Unit,
    onAddChannel: () -> Unit,
    onEditChannel: (ChannelEntity) -> Unit,
    onToggleChannel: (ChannelEntity, Boolean) -> Unit,
    onDeleteChannel: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val dshColors = LocalDshColors.current

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onAddChannel,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("channels_add_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_add_channel))
                }
                OutlinedButton(
                    onClick = onRefresh,
                    enabled = !isSyncing
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sync")
                }
            }
        }

        items(channels, key = { it.id }) { channel ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(
                    1.dp,
                    if (channel.enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f) else dshColors.borderSubtle
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = channel.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (channel.isFreeLane) {
                                    Surface(
                                        color = dshColors.healthyContainer,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = "FREE LANE",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = dshColors.healthy,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = channel.baseUrl,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = channel.enabled,
                            onCheckedChange = { onToggleChannel(channel, it) },
                            modifier = Modifier.testTag("channel_toggle_${channel.id}")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = buildString {
                                append(if (channel.resolvedProtocol() == ChannelProtocol.ANTHROPIC_COMPAT) "Anthropic API" else "OpenAI API")
                                append(" · ${channel.modelCount} models")
                                if (channel.apiKey.isBlank() && !channel.isFreeLane) append(" · Key needed")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row {
                            IconButton(onClick = { onEditChannel(channel) }) {
                                Icon(
                                    Icons.Filled.Edit,
                                    contentDescription = stringResource(R.string.cd_edit_channel),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            if (channel.id != "opencode-zen-free") {
                                IconButton(onClick = { onDeleteChannel(channel.id) }) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = stringResource(R.string.cd_delete_item),
                                        tint = dshColors.withdrawn,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (channel.lastSyncError.isNotBlank()) {
                        Text(
                            text = "Last sync note: ${channel.lastSyncError}",
                            style = MaterialTheme.typography.labelSmall,
                            color = dshColors.degraded,
                            maxLines = 2
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelEditorDialog(
    initial: ChannelEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, ChannelProtocol, Boolean, String) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var baseUrl by remember { mutableStateOf(initial?.baseUrl ?: "https://") }
    var apiKey by remember { mutableStateOf(initial?.apiKey ?: "") }
    var protocol by remember { mutableStateOf(initial?.resolvedProtocol() ?: ChannelProtocol.OPENAI_COMPAT) }
    var isFree by remember { mutableStateOf(initial?.isFreeLane ?: false) }
    var headers by remember { mutableStateOf(initial?.customHeaders ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Upstream Channel" else "Edit ${initial.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Channel Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Base URL (e.g. https://.../v1)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key / Token (blank or 'public' for free)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = protocol == ChannelProtocol.OPENAI_COMPAT,
                        onClick = { protocol = ChannelProtocol.OPENAI_COMPAT },
                        label = { Text("OpenAI Compat") }
                    )
                    FilterChip(
                        selected = protocol == ChannelProtocol.ANTHROPIC_COMPAT,
                        onClick = { protocol = ChannelProtocol.ANTHROPIC_COMPAT },
                        label = { Text("Anthropic Compat") }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Mark as Free Lane", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = isFree, onCheckedChange = { isFree = it })
                }
                OutlinedTextField(
                    value = headers,
                    onValueChange = { headers = it },
                    label = { Text("Extra Headers (Key: Value per line)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, baseUrl, apiKey, protocol, isFree, headers) },
                enabled = name.isNotBlank() && baseUrl.startsWith("http")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun NewChainDialog(
    availableModels: List<ModelEntity>,
    onDismiss: () -> Unit,
    onCreate: (String, String, List<String>) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selectedHops by remember { mutableStateOf<List<String>>(emptyList()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Fallback Chain") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Chain slug (e.g. coding-fast)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Tap models in priority order (${selectedHops.size} selected):",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.height(180.dp)
                ) {
                    itemsIndexed(availableModels, key = { _, m -> m.compositeId }) { _, model ->
                        val orderIdx = selectedHops.indexOf(model.compositeId)
                        Surface(
                            color = if (orderIdx >= 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.small)
                                .clickable {
                                    selectedHops = if (orderIdx >= 0) {
                                        selectedHops - model.compositeId
                                    } else {
                                        selectedHops + model.compositeId
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = model.modelId,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (orderIdx >= 0) {
                                    Text(
                                        text = "#${orderIdx + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, description, selectedHops) },
                enabled = name.isNotBlank()
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
