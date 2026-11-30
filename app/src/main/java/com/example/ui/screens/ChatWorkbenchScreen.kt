package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Switch
import com.example.R
import com.example.data.local.ChatMessageEntity
import com.example.data.local.DshSettings
import com.example.data.local.FallbackChainEntity
import com.example.data.local.ModelEntity
import com.example.data.local.ModelHealth
import com.example.data.local.ReasoningEffort
import com.example.engine.AttemptStatus
import com.example.engine.ProviderTier
import com.example.ui.AiRoutingUiState
import com.example.ui.StreamingDraft
import com.example.ui.components.HealthStatusBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalDshColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatWorkbenchScreen(
    messages: List<ChatMessageEntity>,
    streamingDraft: StreamingDraft,
    routingState: AiRoutingUiState,
    models: List<ModelEntity>,
    chains: List<FallbackChainEntity>,
    settings: DshSettings,
    isSyncingRoster: Boolean,
    gatewayRunning: Boolean,
    onSendPrompt: (String) -> Unit,
    onStopStreaming: () -> Unit,
    onClearChat: () -> Unit,
    onSelectTarget: (String) -> Unit,
    onCycleReasoning: (ReasoningEffort) -> Unit,
    onRefreshRoster: () -> Unit,
    onSetPreferLocalFirst: (Boolean) -> Unit,
    onToggleTierEnabled: (ProviderTier, Boolean) -> Unit,
    onMoveTierPriority: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val dshColors = LocalDshColors.current
    var inputText by rememberSaveable { mutableStateOf("") }
    var showTargetSheet by remember { mutableStateOf(false) }
    var showRoutingPolicySheet by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val activeTargetLabel = remember(settings.selectedTargetId, models, chains) {
        if (settings.selectedTargetId.startsWith("chain:")) {
            val id = settings.selectedTargetId.removePrefix("chain:")
            val chain = chains.firstOrNull { it.id == id || it.name == id }
            "chain/${chain?.name ?: id}"
        } else {
            models.firstOrNull { it.compositeId == settings.selectedTargetId }?.displayName
                ?: settings.selectedTargetId.substringAfter("::")
        }
    }

    LaunchedEffect(messages.size, streamingDraft.content.length) {
        val totalItems = messages.size + if (streamingDraft.isStreaming) 1 else 0
        if (totalItems > 0) {
            listState.animateScrollToItem(totalItems - 1)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 860.dp)
        ) {
            // Workbench Control Strip (Model/Chain Picker + Reasoning Budget + Token Saver pill)
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, dshColors.borderSubtle),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Target Model/Chain Selector Button
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showTargetSheet = true }
                            .testTag("workbench_model_picker")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (settings.selectedTargetId.startsWith("chain:")) Icons.Filled.Hub else Icons.Filled.Memory,
                                contentDescription = stringResource(R.string.cd_select_model),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = activeTargetLabel,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    // Reasoning Budget Quick Cycle Pill
                    Surface(
                        color = dshColors.reasoningContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                val all = ReasoningEffort.entries
                                val next = all[(all.indexOf(settings.reasoningEffort) + 1) % all.size]
                                onCycleReasoning(next)
                            }
                            .testTag("workbench_reasoning_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Psychology,
                                contentDescription = "Reasoning budget",
                                tint = dshColors.reasoning,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "${settings.reasoningEffort.displayLabel} · ${settings.effectiveTokenCeiling()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = dshColors.reasoning
                            )
                        }
                    }

                    if (messages.isNotEmpty()) {
                        IconButton(
                            onClick = onClearChat,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("workbench_clear_chat")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteSweep,
                                contentDescription = stringResource(R.string.action_clear_chat),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            if (isSyncingRoster) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(2.dp),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // Provider Fallback Cascade Strip (Local Server -> LAN -> OpenCode Zen -> Secondary APIs)
            ProviderFallbackStrip(
                routingState = routingState,
                onToggleLocalFirst = { onSetPreferLocalFirst(!routingState.preferLocalServerFirst) },
                onOpenPolicy = { showRoutingPolicySheet = true }
            )

            // Message Thread or Hero Empty State
            if (messages.isEmpty() && !streamingDraft.isStreaming) {
                WorkbenchHeroEmptyState(
                    activeModelCount = models.count { it.resolvedHealth() != ModelHealth.WITHDRAWN },
                    gatewayRunning = gatewayRunning,
                    compactEnabled = settings.compactToolOutputs,
                    onQuickPrompt = { prompt ->
                        inputText = ""
                        onSendPrompt(prompt)
                    },
                    onRefreshRoster = onRefreshRoster,
                    modifier = Modifier.weight(1f)
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(messages, key = { it.id }) { msg ->
                        ChatBubbleCard(message = msg)
                    }
                    if (streamingDraft.isStreaming) {
                        item(key = "streaming_draft") {
                            StreamingBubbleCard(draft = streamingDraft)
                        }
                    }
                }
            }

            // Bottom Composer Bar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, dshColors.borderSubtle),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.hint_chat_input),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        maxLines = 4,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = dshColors.borderSubtle,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("workbench_prompt_input")
                    )

                    if (streamingDraft.isStreaming) {
                        FilledIconButton(
                            onClick = onStopStreaming,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = dshColors.withdrawn,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .size(50.dp)
                                .testTag("workbench_stop_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Stop,
                                contentDescription = stringResource(R.string.cd_stop_generation)
                            )
                        }
                    } else {
                        FilledIconButton(
                            onClick = {
                                if (inputText.isNotBlank()) {
                                    val toSend = inputText
                                    inputText = ""
                                    onSendPrompt(toSend)
                                }
                            },
                            enabled = inputText.isNotBlank(),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .size(50.dp)
                                .testTag("workbench_send_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = stringResource(R.string.cd_send_message)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showTargetSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showTargetSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            TargetPickerSheetContent(
                selectedTargetId = settings.selectedTargetId,
                chains = chains,
                models = models,
                onSelect = { target ->
                    onSelectTarget(target)
                    showTargetSheet = false
                },
                onRefreshRoster = onRefreshRoster
            )
        }
    }

    if (showRoutingPolicySheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showRoutingPolicySheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            RoutingPolicySheetContent(
                routingState = routingState,
                onToggleTier = onToggleTierEnabled,
                onMoveTier = onMoveTierPriority
            )
        }
    }
}

@Composable
private fun ProviderFallbackStrip(
    routingState: AiRoutingUiState,
    onToggleLocalFirst: () -> Unit,
    onOpenPolicy: () -> Unit
) {
    val dshColors = LocalDshColors.current
    val activeTiers = routingState.tierOrder.filter { routingState.enabledTiers.contains(it) }
    val attempts = routingState.lastAttempts

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            color = if (routingState.preferLocalServerFirst) dshColors.healthyContainer else MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(
                1.dp,
                if (routingState.preferLocalServerFirst) dshColors.healthy.copy(alpha = 0.45f) else dshColors.borderSubtle
            ),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onToggleLocalFirst)
                .testTag("workbench_local_first_chip")
        ) {
            Text(
                text = if (routingState.preferLocalServerFirst) "LOCAL FIRST" else "CLOUD FIRST",
                style = MaterialTheme.typography.labelSmall,
                color = if (routingState.preferLocalServerFirst) dshColors.healthy else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
            )
        }

        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (attempts.isNotEmpty()) {
                items(attempts, key = { it.candidateId }) { att ->
                    val (tint, icon) = when (att.status) {
                        AttemptStatus.SUCCEEDED -> dshColors.healthy to Icons.Filled.CheckCircle
                        AttemptStatus.FAILED -> dshColors.withdrawn to Icons.Filled.ErrorOutline
                        AttemptStatus.ATTEMPTING -> MaterialTheme.colorScheme.primary to Icons.Filled.Bolt
                        else -> MaterialTheme.colorScheme.onSurfaceVariant to null
                    }
                    Surface(
                        color = tint.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onOpenPolicy)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (icon != null) {
                                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
                            }
                            Text(
                                text = buildString {
                                    append(att.tier.shortLabel)
                                    if (att.latencyMs > 0) append(" ${att.latencyMs}ms")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = tint
                            )
                        }
                    }
                }
            } else {
                items(activeTiers, key = { it.name }) { tier ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, dshColors.borderSubtle),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onOpenPolicy)
                    ) {
                        Text(
                            text = tier.shortLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        IconButton(
            onClick = onOpenPolicy,
            modifier = Modifier
                .size(36.dp)
                .testTag("workbench_routing_policy_button")
        ) {
            Icon(
                imageVector = Icons.Filled.Tune,
                contentDescription = "Configure provider fallback order",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun RoutingPolicySheetContent(
    routingState: AiRoutingUiState,
    onToggleTier: (ProviderTier, Boolean) -> Unit,
    onMoveTier: (Int, Int) -> Unit
) {
    val dshColors = LocalDshColors.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "AI Provider Fallback Order",
            style = MaterialTheme.typography.titleLarge
        )
        Text(
            text = "Requests attempt providers from top to bottom. If an upstream fails before emitting tokens, routing silently falls back to the next enabled tier.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        routingState.tierOrder.forEachIndexed { idx, tier ->
            val enabled = routingState.enabledTiers.contains(tier)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(
                    1.dp,
                    if (enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else dshColors.borderSubtle
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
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
                        Text(tier.displayName, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = tier.shortLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onMoveTier(idx, idx - 1) },
                        enabled = idx > 0,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.cd_move_up), modifier = Modifier.size(16.dp))
                    }
                    IconButton(
                        onClick = { onMoveTier(idx, idx + 1) },
                        enabled = idx < routingState.tierOrder.lastIndex,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Filled.ArrowDownward, contentDescription = stringResource(R.string.cd_move_down), modifier = Modifier.size(16.dp))
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = { onToggleTier(tier, it) },
                        modifier = Modifier.testTag("routing_tier_switch_${tier.name.lowercase()}")
                    )
                }
            }
        }

        if (routingState.lastAttempts.isNotEmpty()) {
            Text(
                text = "LAST ROUTE ATTEMPT TRACE",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            routingState.lastAttempts.forEach { att ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${att.providerName} (${att.modelId})",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${att.status.name} · ${att.latencyMs}ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = when (att.status) {
                            AttemptStatus.SUCCEEDED -> dshColors.healthy
                            AttemptStatus.FAILED -> dshColors.withdrawn
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun WorkbenchHeroEmptyState(
    activeModelCount: Int,
    gatewayRunning: Boolean,
    compactEnabled: Boolean,
    onQuickPrompt: (String) -> Unit,
    onRefreshRoster: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dshColors = LocalDshColors.current
    val starterPrompts = remember {
        listOf(
            "Bash Health Check" to "Write a concise bash health check script that verifies an OpenAI-compatible localhost proxy on port 18789.",
            "Reasoning Test" to "Explain in 4 crisp bullet points why pre-first-token failover is safer than mid-stream failover in an LLM gateway.",
            "Test Tool Compaction" to buildSampleVerboseDiffPrompt()
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .clip(MaterialTheme.shapes.large)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_gateway_hero_1796019217353),
                    contentDescription = stringResource(R.string.cd_hero_banner),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.25f),
                                    Color.Black.copy(alpha = 0.86f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = dshColors.healthyContainer.copy(alpha = 0.9f),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = "$activeModelCount LIVE MODELS",
                                style = MaterialTheme.typography.labelSmall,
                                color = dshColors.healthy,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        Surface(
                            color = if (gatewayRunning) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = if (gatewayRunning) "PROXY :18789 ON" else "PROXY IDLE",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (gatewayRunning) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.empty_chat_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White
                    )
                    Text(
                        text = stringResource(R.string.empty_chat_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 2
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Quick Harness Probes",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, dshColors.borderSubtle),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onRefreshRoster() }
                        .testTag("workbench_sync_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.action_refresh_roster),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Sync Free Lane",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        items(starterPrompts) { (title, prompt) ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, dshColors.borderSubtle),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { onQuickPrompt(prompt) }
                    .testTag("starter_prompt_${title.lowercase().replace(" ", "_")}")
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        color = if (title.contains("Compaction")) dshColors.healthyContainer else MaterialTheme.colorScheme.primaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = when {
                                    title.contains("Compaction") -> Icons.Filled.Compress
                                    title.contains("Reasoning") -> Icons.Filled.Psychology
                                    else -> Icons.Filled.Bolt
                                },
                                contentDescription = null,
                                tint = if (title.contains("Compaction")) dshColors.healthy else MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (title.contains("Compaction")) {
                                if (compactEnabled) "Sends a verbose git diff payload to verify live in-place token compaction"
                                else "Token compaction is currently OFF — enable in Gateway tab to measure savings"
                            } else prompt,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatBubbleCard(message: ChatMessageEntity) {
    val dshColors = LocalDshColors.current
    val isUser = message.role == "user"
    var showReasoning by rememberSaveable(message.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            color = if (isUser) {
                MaterialTheme.colorScheme.primaryContainer
            } else if (message.errorMessage.isNotBlank()) {
                dshColors.withdrawnContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isUser) 16.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp
            ),
            border = BorderStroke(
                1.dp,
                when {
                    isUser -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                    message.errorMessage.isNotBlank() -> dshColors.withdrawn.copy(alpha = 0.5f)
                    else -> dshColors.borderSubtle
                }
            ),
            modifier = Modifier.widthIn(max = 680.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!isUser && message.modelUsed.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (message.errorMessage.isNotBlank()) Icons.Filled.WarningAmber else Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = if (message.errorMessage.isNotBlank()) dshColors.withdrawn else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "${message.modelUsed} · ${message.channelUsed}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!isUser && message.reasoningContent.isNotBlank()) {
                    Surface(
                        color = dshColors.reasoningContainer.copy(alpha = 0.6f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable { showReasoning = !showReasoning }
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Psychology,
                                        contentDescription = null,
                                        tint = dshColors.reasoning,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Reasoning Trace (${message.reasoningContent.length} chars)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = dshColors.reasoning
                                    )
                                }
                                Icon(
                                    imageVector = if (showReasoning) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = null,
                                    tint = dshColors.reasoning,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            AnimatedVisibility(visible = showReasoning) {
                                Text(
                                    text = message.reasoningContent,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                        }
                    }
                }

                if (message.content.isNotBlank()) {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                    )
                }

                if (message.errorMessage.isNotBlank()) {
                    Text(
                        text = message.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = dshColors.withdrawn
                    )
                }

                if (!isUser && (message.ttftMs > 0 || message.savedTokens > 0 || message.failoverTrace.isNotBlank())) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (message.ttftMs > 0) {
                            item { TelemetryChip("TTFT ${message.ttftMs}ms", dshColors.reasoning) }
                        }
                        if (message.tokensPerSec > 0) {
                            item { TelemetryChip("${String.format("%.1f", message.tokensPerSec)} tok/s", dshColors.healthy) }
                        }
                        if (message.promptTokens + message.completionTokens > 0) {
                            item {
                                TelemetryChip(
                                    "${message.promptTokens}in / ${message.completionTokens}out",
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (message.savedTokens > 0) {
                            item { TelemetryChip("-${message.savedTokens} saved", dshColors.healthy) }
                        }
                        if (message.failoverTrace.contains("rescued")) {
                            item { TelemetryChip("FAILOVER RESCUED", MaterialTheme.colorScheme.primary) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingBubbleCard(draft: StreamingDraft) {
    val dshColors = LocalDshColors.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dshColors.healthy)
                )
                Text(
                    text = if (draft.activeChannel.isNotBlank()) {
                        "Streaming · ${draft.activeModel} (${draft.activeChannel})"
                    } else {
                        "Routing through ${draft.activeModel}…"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (draft.reasoning.isNotBlank()) {
                Text(
                    text = draft.reasoning,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = dshColors.reasoning,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = draft.content.ifBlank { "Awaiting first token (pre-token failover armed)…" },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun TelemetryChip(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun TargetPickerSheetContent(
    selectedTargetId: String,
    chains: List<FallbackChainEntity>,
    models: List<ModelEntity>,
    onSelect: (String) -> Unit,
    onRefreshRoster: () -> Unit
) {
    val dshColors = LocalDshColors.current
    val activeModels = remember(models) {
        models.filter { it.resolvedHealth() != ModelHealth.WITHDRAWN }
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Select Routing Target",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                IconButton(onClick = onRefreshRoster) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.action_refresh_roster),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        if (chains.isNotEmpty()) {
            item {
                Text(
                    text = "FALLBACK CHAINS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(chains, key = { "chain:${it.id}" }) { chain ->
                val targetKey = "chain:${chain.id}"
                val selected = selectedTargetId == targetKey
                Surface(
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else dshColors.borderSubtle
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { onSelect(targetKey) }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Hub,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "chain/${chain.name}",
                                style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${chain.hopIds().size} hops · ${chain.description}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "ACTIVE MODELS (${activeModels.size})",
                style = MaterialTheme.typography.labelSmall,
                color = dshColors.healthy
            )
        }

        items(activeModels, key = { it.compositeId }) { model ->
            val selected = selectedTargetId == model.compositeId
            Surface(
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else dshColors.borderSubtle
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { onSelect(model.compositeId) }
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = model.modelId,
                            style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = model.channelName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HealthStatusBadge(health = model.resolvedHealth(), latencyMs = model.lastLatencyMs)
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

private fun buildSampleVerboseDiffPrompt(): String {
    val repeatedHunks = buildString {
        appendLine("Summarize the root cause in this <tool_result> git diff in 3 bullet points:")
        appendLine("<tool_result>")
        appendLine("diff --git a/gateway/router.ts b/gateway/router.ts")
        appendLine("index 91c82a1..e41f8b2 100644")
        appendLine("--- a/gateway/router.ts")
        appendLine("+++ b/gateway/router.ts")
        appendLine("@@ -42,10 +42,14 @@ export async function routeRequest(req) {")
        appendLine("-  if (res.status === 429) throw new Error('rate_limit');")
        appendLine("+  if (res.status === 429 && !hasEmittedFirstToken) {")
        appendLine("+    markModelDegraded(hop.modelId, res.status);")
        appendLine("+    continue; // silent pre-token failover to next chain hop")
        appendLine("+  }")
        repeat(48) { i ->
            appendLine("   // unchanged context line $i: preserving stream buffer state and telemetry counters for hop #$i")
        }
        appendLine("@@ -188,6 +192,9 @@ export function enforceReasoningBudget(effort) {")
        appendLine("+  const ceiling = HARD_TOKEN_CEILINGS[effort] ?? 4096;")
        appendLine("+  payload.max_tokens = Math.min(payload.max_tokens ?? ceiling, ceiling);")
        appendLine("</tool_result>")
    }
    return repeatedHunks
}
