package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DshSettings
import com.example.data.local.ReasoningEffort
import com.example.engine.GatewayServerState
import com.example.ui.components.MonoCodeSnippetCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalDshColors
import kotlin.math.roundToInt

@Composable
fun GatewayScreen(
    gatewayState: GatewayServerState,
    settings: DshSettings,
    loopbackTestResult: Pair<Boolean, String>?,
    onToggleGateway: (Boolean) -> Unit,
    onUpdatePort: (Int) -> Unit,
    onUpdateBindLan: (Boolean) -> Unit,
    onUpdateAutoStart: (Boolean) -> Unit,
    onRunLoopbackTest: () -> Unit,
    onUpdateReasoningEffort: (ReasoningEffort) -> Unit,
    onUpdateEnforceHardBudget: (Boolean) -> Unit,
    onUpdateCustomMaxTokens: (Int) -> Unit,
    onUpdateCompactToolOutputs: (Boolean) -> Unit,
    onUpdateToolOutputMaxChars: (Int) -> Unit,
    onUpdateCompactWhitespace: (Boolean) -> Unit,
    onUpdateSlidingHistoryTurns: (Int) -> Unit,
    onCopiedNotice: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val dshColors = LocalDshColors.current
    var portInput by remember(settings.gatewayPort) { mutableStateOf(settings.gatewayPort.toString()) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 860.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Local Forward Server Control Deck
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(
                        1.dp,
                        if (gatewayState.isRunning) dshColors.healthy.copy(alpha = 0.45f) else dshColors.borderSubtle
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(124.dp)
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
                                                Color.Black.copy(alpha = 0.35f),
                                                Color.Black.copy(alpha = 0.88f)
                                            )
                                        )
                                    )
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.BottomStart)
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (gatewayState.isRunning) dshColors.healthy else dshColors.withdrawn
                                                )
                                        )
                                        Text(
                                            text = if (gatewayState.isRunning) "LOCAL GATEWAY ACTIVE" else "GATEWAY STOPPED",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (gatewayState.isRunning) dshColors.healthy else Color.White.copy(alpha = 0.7f)
                                        )
                                    }
                                    Text(
                                        text = "${gatewayState.host}:${gatewayState.port}",
                                        style = MaterialTheme.typography.headlineSmall.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = Color.White
                                    )
                                    Text(
                                        text = "Served ${gatewayState.requestsServed} req · ${gatewayState.lastRequestSummary}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.78f)
                                    )
                                }

                                Switch(
                                    checked = gatewayState.isRunning,
                                    onCheckedChange = onToggleGateway,
                                    modifier = Modifier.testTag("gateway_power_switch")
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (!gatewayState.lastError.isNullOrBlank()) {
                                Surface(
                                    color = dshColors.withdrawnContainer,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = gatewayState.lastError,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = dshColors.withdrawn,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }

                            // Exposed Protocol Routes
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(
                                    listOf(
                                        "GET /v1/models",
                                        "POST /v1/chat/completions",
                                        "POST /v1/responses",
                                        "POST /v1/messages",
                                        "GET /health"
                                    )
                                ) { route ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, dshColors.borderSubtle)
                                    ) {
                                        Text(
                                            text = route,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }

                            // Port & Apply Row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = portInput,
                                    onValueChange = { portInput = it.filter { ch -> ch.isDigit() }.take(5) },
                                    label = { Text("Forward Port") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("gateway_port_input")
                                )
                                Button(
                                    onClick = {
                                        val parsed = portInput.toIntOrNull()
                                        if (parsed != null && parsed in 1024..65535) {
                                            onUpdatePort(parsed)
                                        }
                                    },
                                    modifier = Modifier.testTag("gateway_apply_port_button")
                                ) {
                                    Text("Apply")
                                }
                            }

                            SettingToggleRow(
                                icon = Icons.Filled.Lan,
                                title = "Expose on LAN (0.0.0.0)",
                                subtitle = "Default is strict loopback (127.0.0.1). Enable to share with devices on your Wi-Fi.",
                                checked = settings.bindLan,
                                onCheckedChange = onUpdateBindLan,
                                testTag = "gateway_lan_switch"
                            )

                            SettingToggleRow(
                                icon = Icons.Filled.Router,
                                title = "Auto-Start on Launch",
                                subtitle = "Boot local OpenAI/Anthropic proxy automatically when opening DSH Free.",
                                checked = settings.autoStartGateway,
                                onCheckedChange = onUpdateAutoStart,
                                testTag = "gateway_autostart_switch"
                            )

                            // Live Loopback Self-Test
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onRunLoopbackTest,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("gateway_loopback_test_button")
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.action_test_loopback))
                                }
                            }

                            loopbackTestResult?.let { (ok, message) ->
                                Surface(
                                    color = if (ok) dshColors.healthyContainer else dshColors.withdrawnContainer,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (ok) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                                            contentDescription = null,
                                            tint = if (ok) dshColors.healthy else dshColors.withdrawn,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = message,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (ok) dshColors.healthy else dshColors.withdrawn
                                        )
                                    }
                                }
                            }

                            MonoCodeSnippetCard(
                                label = "OPENAI & ANTHROPIC BASE URL",
                                code = gatewayState.baseUrl,
                                testTag = "copy_base_url",
                                onCopied = { onCopiedNotice("Copied local base URL") }
                            )

                            MonoCodeSnippetCard(
                                label = "QUICK CURL SMOKE TEST",
                                code = "curl ${gatewayState.baseUrl}/chat/completions \\\n  -H \"Content-Type: application/json\" \\\n  -d '{\"model\":\"chain/free-auto\",\"messages\":[{\"role\":\"user\",\"content\":\"ping\"}]}'",
                                testTag = "copy_curl_snippet",
                                onCopied = { onCopiedNotice("Copied curl command") }
                            )
                        }
                    }
                }
            }

            // 2. Enforced Reasoning Budgets
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, dshColors.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Psychology, contentDescription = null, tint = dshColors.reasoning)
                            Column {
                                Text("Enforced Reasoning Budget", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Translates abstract reasoning_effort into hard output-token ceilings so upstreams cannot ignore depth caps.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(ReasoningEffort.entries) { tier ->
                                FilterChip(
                                    selected = settings.reasoningEffort == tier,
                                    onClick = { onUpdateReasoningEffort(tier) },
                                    label = { Text("${tier.displayLabel} (${tier.defaultBudgetTokens})") },
                                    modifier = Modifier.testTag("reasoning_tier_${tier.name.lowercase()}")
                                )
                            }
                        }

                        SettingToggleRow(
                            icon = Icons.Filled.Psychology,
                            title = "Enforce Hard Output Ceiling",
                            subtitle = "Active binding cap: ${settings.effectiveTokenCeiling()} max tokens per completion.",
                            checked = settings.enforceHardBudget,
                            onCheckedChange = onUpdateEnforceHardBudget,
                            testTag = "reasoning_hard_budget_switch"
                        )

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Max Output Token Ceiling", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    text = "${settings.customMaxOutputTokens} tok",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = dshColors.reasoning
                                )
                            }
                            Slider(
                                value = settings.customMaxOutputTokens.toFloat(),
                                onValueChange = { onUpdateCustomMaxTokens((it / 256f).roundToInt() * 256) },
                                valueRange = 512f..16384f,
                                steps = 30
                            )
                        }
                    }
                }
            }

            // 3. Token Savers & Context Compaction
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, dshColors.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Compress, contentDescription = null, tint = dshColors.healthy)
                            Column {
                                Text("Token Savers & Compaction", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Rewrites oversized tool_result payloads and git diffs in-place before requests leave your device.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        SettingToggleRow(
                            icon = Icons.Filled.Compress,
                            title = "Tool Output & Diff Compaction",
                            subtitle = "Sheds redundant middle bytes in tool_result blocks while preserving head & tail context.",
                            checked = settings.compactToolOutputs,
                            onCheckedChange = onUpdateCompactToolOutputs,
                            testTag = "token_saver_tool_switch"
                        )

                        if (settings.compactToolOutputs) {
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Tool Payload Cap", style = MaterialTheme.typography.labelLarge)
                                    Text(
                                        text = "${settings.toolOutputMaxChars} chars",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = dshColors.healthy
                                    )
                                }
                                Slider(
                                    value = settings.toolOutputMaxChars.toFloat(),
                                    onValueChange = { onUpdateToolOutputMaxChars((it / 200f).roundToInt() * 200) },
                                    valueRange = 600f..8000f
                                )
                            }
                        }

                        SettingToggleRow(
                            icon = Icons.Filled.Compress,
                            title = "Whitespace & Blank-Line Deduplication",
                            subtitle = "Strips trailing spaces and repeated blank lines across prompt turns.",
                            checked = settings.compactWhitespace,
                            onCheckedChange = onUpdateCompactWhitespace,
                            testTag = "token_saver_whitespace_switch"
                        )

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Sliding History Window", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    text = if (settings.slidingHistoryTurns == 0) "Unlimited" else "${settings.slidingHistoryTurns} turns",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = dshColors.healthy
                                )
                            }
                            Slider(
                                value = settings.slidingHistoryTurns.toFloat(),
                                onValueChange = { onUpdateSlidingHistoryTurns(it.roundToInt()) },
                                valueRange = 0f..50f,
                                steps = 24
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
