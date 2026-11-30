package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Token
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.example.data.local.DailyUsageAggregate
import com.example.data.local.RequestLogEntity
import com.example.ui.DashboardMetrics
import com.example.ui.components.MetricKpiCard
import com.example.ui.components.ThroughputSparkBars
import com.example.ui.components.TokenActivityHeatmap
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalDshColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    metrics: DashboardMetrics,
    dailyAggregates: List<DailyUsageAggregate>,
    recentLogs: List<RequestLogEntity>,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dshColors = LocalDshColors.current
    var logFilter by rememberSaveable { mutableStateOf("ALL") }
    var inspectedLog by remember { mutableStateOf<RequestLogEntity?>(null) }

    val filteredLogs = remember(recentLogs, logFilter) {
        when (logFilter) {
            "SUCCESS" -> recentLogs.filter { it.success }
            "FAILOVER" -> recentLogs.filter { it.failoverCount > 0 }
            "ERRORS" -> recentLogs.filter { !it.success }
            "PROXY" -> recentLogs.filter { it.source.startsWith("PROXY") }
            else -> recentLogs
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 860.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Local Privacy Banner & KPI Grid
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricKpiCard(
                            title = "TODAY TOKENS",
                            value = formatCompactNumber(metrics.todayTokens),
                            subtitle = "Lifetime: ${formatCompactNumber(metrics.lifetimeTokens)}",
                            icon = Icons.Filled.Token,
                            accentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        MetricKpiCard(
                            title = "SAVED BY COMPACTION",
                            value = formatCompactNumber(metrics.lifetimeSavedTokens),
                            subtitle = "Zero-telemetry local",
                            icon = Icons.Filled.Compress,
                            accentColor = dshColors.healthy,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricKpiCard(
                            title = "AVG SPEED",
                            value = if (metrics.avgTokensPerSec > 0) "${String.format("%.1f", metrics.avgTokensPerSec)} t/s" else "--",
                            subtitle = "TTFT avg: ${if (metrics.avgTtftMs > 0) "${metrics.avgTtftMs}ms" else "--"}",
                            icon = Icons.Filled.Speed,
                            accentColor = dshColors.reasoning,
                            modifier = Modifier.weight(1f)
                        )
                        MetricKpiCard(
                            title = "RELIABILITY",
                            value = "${metrics.successRatePct}%",
                            subtitle = "${metrics.failoverRescues} failover rescues",
                            icon = Icons.Filled.Hub,
                            accentColor = dshColors.healthy,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 2. 7-Week Token Heatmap Card
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, dshColors.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Token Usage Heatmap", style = MaterialTheme.typography.titleMedium)
                        TokenActivityHeatmap(dailyAggregates = dailyAggregates)
                    }
                }
            }

            // 3. Throughput Spark Bars Card
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, dshColors.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Recent Output Speed (tok/s)", style = MaterialTheme.typography.titleMedium)
                            Icon(Icons.Filled.Bolt, contentDescription = null, tint = dshColors.reasoning, modifier = Modifier.size(18.dp))
                        }
                        ThroughputSparkBars(logs = recentLogs)
                    }
                }
            }

            // 4. Granular Request Log Header + Filters
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Request Logs (${filteredLogs.size})",
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (recentLogs.isNotEmpty()) {
                        IconButton(
                            onClick = onClearLogs,
                            modifier = Modifier.testTag("dashboard_clear_logs_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteSweep,
                                contentDescription = stringResource(R.string.action_clear_logs),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val filters = listOf(
                        "ALL" to "All",
                        "SUCCESS" to "Success",
                        "FAILOVER" to "Failover",
                        "PROXY" to "Local Proxy",
                        "ERRORS" to "Errors"
                    )
                    items(filters) { (key, label) ->
                        FilterChip(
                            selected = logFilter == key,
                            onClick = { logFilter = key },
                            label = { Text(label) }
                        )
                    }
                }
            }

            if (filteredLogs.isEmpty()) {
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
                                text = stringResource(R.string.empty_logs_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = stringResource(R.string.empty_logs_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            items(filteredLogs, key = { it.id }) { log ->
                RequestLogCard(
                    log = log,
                    onClick = { inspectedLog = log }
                )
            }
        }
    }

    inspectedLog?.let { log ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { inspectedLog = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            RequestLogDetailSheet(log = log)
        }
    }
}

@Composable
private fun RequestLogCard(
    log: RequestLogEntity,
    onClick: () -> Unit
) {
    val dshColors = LocalDshColors.current
    val timeText = remember(log.timestampMs) {
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(log.timestampMs))
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, dshColors.borderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("request_log_card_${log.id}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                    Icon(
                        imageVector = if (log.success) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                        contentDescription = null,
                        tint = if (log.success) dshColors.healthy else dshColors.withdrawn,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = log.resolvedModel,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.SemiBold
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "$timeText · HTTP ${log.httpStatus}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = log.source,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = "TTFT ${log.ttftMs}ms · ${String.format("%.1f", log.tokensPerSec)} t/s · ${log.promptTokens + log.completionTokens} tok",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (log.failoverCount > 0 || log.savedTokens > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (log.failoverCount > 0) {
                        Text(
                            text = "Failover hops: ${log.failoverCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (log.savedTokens > 0) {
                        Text(
                            text = "Saved -${log.savedTokens} tok",
                            style = MaterialTheme.typography.labelSmall,
                            color = dshColors.healthy
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RequestLogDetailSheet(log: RequestLogEntity) {
    val dshColors = LocalDshColors.current
    val fullTime = remember(log.timestampMs) {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(log.timestampMs))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Request Telemetry #${log.id}",
            style = MaterialTheme.typography.titleLarge
        )
        Text(
            text = "$fullTime · ${log.source}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        HorizontalDivider(color = dshColors.borderSubtle)

        DetailRow("Requested Target", log.requestedModel)
        DetailRow("Resolved Model", log.resolvedModel)
        DetailRow("Upstream Channel", log.channelName)
        DetailRow("HTTP Status", "${log.httpStatus} (${if (log.success) "OK" else "FAILED"})")
        DetailRow("TTFT / Total", "${log.ttftMs}ms / ${log.totalDurationMs}ms")
        DetailRow("Output Speed", "${String.format("%.2f", log.tokensPerSec)} tok/s")
        DetailRow("Token Split", "${log.promptTokens} in / ${log.completionTokens} out (-${log.savedTokens} saved)")
        DetailRow("Reasoning Tier", log.reasoningTier)
        DetailRow("Failover Trace", log.failoverTrace.ifBlank { "direct" })

        if (log.errorMessage.isNotBlank()) {
            Surface(
                color = dshColors.withdrawnContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = log.errorMessage,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = dshColors.withdrawn,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.widthIn(max = 240.dp)
        )
    }
}

private fun formatCompactNumber(value: Long): String = when {
    value >= 1_000_000 -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
    value >= 1_000 -> String.format(Locale.US, "%.1fK", value / 1_000.0)
    else -> value.toString()
}
