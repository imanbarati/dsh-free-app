package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DshRepository
import com.example.data.local.DailyUsageAggregate
import com.example.data.local.ModelHealth
import com.example.data.local.RequestLogEntity
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalDshColors
import java.util.Calendar

@Composable
fun HealthStatusBadge(
    health: ModelHealth,
    latencyMs: Long = 0L,
    modifier: Modifier = Modifier
) {
    val dshColors = LocalDshColors.current
    val (bg, fg, label) = when (health) {
        ModelHealth.AVAILABLE -> Triple(
            dshColors.healthyContainer,
            dshColors.healthy,
            if (latencyMs > 0) "LIVE · ${latencyMs}ms" else "LIVE"
        )
        ModelHealth.DEGRADED -> Triple(
            dshColors.degradedContainer,
            dshColors.degraded,
            "DEGRADED"
        )
        ModelHealth.WITHDRAWN -> Triple(
            dshColors.withdrawnContainer,
            dshColors.withdrawn,
            "WITHDRAWN"
        )
        ModelHealth.UNKNOWN -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
            "UNPROBED"
        )
    }

    Surface(
        modifier = modifier,
        color = bg,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                maxLines = 1
            )
        }
    }
}

@Composable
fun MetricKpiCard(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val dshColors = LocalDshColors.current
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, dshColors.borderSubtle)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MonoCodeSnippetCard(
    label: String,
    code: String,
    testTag: String,
    onCopied: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val dshColors = LocalDshColors.current

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = dshColors.codeSurface,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, dshColors.borderSubtle)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(code))
                        onCopied(label)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag(testTag)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.cd_copy_snippet),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Text(
                text = code,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * 7-Week GitHub-style local token usage heatmap drawn on Canvas (49 days).
 */
@Composable
fun TokenActivityHeatmap(
    dailyAggregates: List<DailyUsageAggregate>,
    modifier: Modifier = Modifier
) {
    val dshColors = LocalDshColors.current
    val emptyCell = MaterialTheme.colorScheme.surfaceContainerHigh
    val lowColor = dshColors.healthy.copy(alpha = 0.28f)
    val midColor = dshColors.healthy.copy(alpha = 0.58f)
    val highColor = dshColors.healthy
    val peakColor = MaterialTheme.colorScheme.primary

    val cells = remember(dailyAggregates) {
        val map = dailyAggregates.associateBy { it.dayKey }
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -48)
        val out = mutableListOf<Long>()
        repeat(49) {
            val key = DshRepository.formatDayKey(cal.timeInMillis)
            out += (map[key]?.totalTokens ?: 0L)
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        out
    }
    val maxTokens = remember(cells) { cells.maxOrNull()?.coerceAtLeast(1L) ?: 1L }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(106.dp)
        ) {
            val weeks = 7
            val daysPerWeek = 7
            val gap = 6.dp.toPx()
            val cellWidth = (size.width - gap * (weeks - 1)) / weeks
            val cellHeight = (size.height - gap * (daysPerWeek - 1)) / daysPerWeek
            val radius = CornerRadius(4.dp.toPx(), 4.dp.toPx())

            for (week in 0 until weeks) {
                for (day in 0 until daysPerWeek) {
                    val idx = week * daysPerWeek + day
                    val tokens = cells.getOrElse(idx) { 0L }
                    val ratio = tokens.toFloat() / maxTokens.toFloat()
                    val color = when {
                        tokens <= 0L -> emptyCell
                        ratio < 0.25f -> lowColor
                        ratio < 0.55f -> midColor
                        ratio < 0.85f -> highColor
                        else -> peakColor
                    }
                    val left = week * (cellWidth + gap)
                    val top = day * (cellHeight + gap)
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(left, top),
                        size = Size(cellWidth, cellHeight),
                        cornerRadius = radius
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Last 49 days (local only)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("Less", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                listOf(emptyCell, lowColor, midColor, highColor, peakColor).forEach { swatch ->
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(swatch)
                    )
                }
                Text("More", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Throughput (tok/s) & TTFT bar chart for the last 16 inference calls.
 */
@Composable
fun ThroughputSparkBars(
    logs: List<RequestLogEntity>,
    modifier: Modifier = Modifier
) {
    val dshColors = LocalDshColors.current
    val samples = remember(logs) {
        logs.filter { it.source != "PROBE" }.take(16).reversed()
    }
    val maxTps = remember(samples) {
        samples.maxOfOrNull { it.tokensPerSec }?.coerceAtLeast(10.0) ?: 60.0
    }
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val okBarColor = dshColors.reasoning
    val rescueBarColor = MaterialTheme.colorScheme.primary
    val errBarColor = dshColors.withdrawn

    if (samples.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(84.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Run a prompt to chart live tok/s throughput",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
        ) {
            val count = samples.size
            val gap = 6.dp.toPx()
            val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(6.dp.toPx())
            val radius = CornerRadius(4.dp.toPx(), 4.dp.toPx())

            samples.forEachIndexed { idx, log ->
                val x = idx * (barWidth + gap)
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(x, 0f),
                    size = Size(barWidth, size.height),
                    cornerRadius = radius
                )
                val barHeight = if (log.success) {
                    ((log.tokensPerSec / maxTps).toFloat() * size.height).coerceIn(8.dp.toPx(), size.height)
                } else {
                    12.dp.toPx()
                }
                val barColor = when {
                    !log.success -> errBarColor
                    log.failoverCount > 0 -> rescueBarColor
                    else -> okBarColor
                }
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(x, size.height - barHeight),
                    size = Size(barWidth, barHeight),
                    cornerRadius = radius
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Peak: ${String.format("%.1f", maxTps)} tok/s",
                style = MaterialTheme.typography.labelSmall,
                color = dshColors.reasoning
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LegendDot(okBarColor, "Direct")
                LegendDot(rescueBarColor, "Failover")
                LegendDot(errBarColor, "Error")
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
