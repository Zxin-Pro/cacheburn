package io.github.zxinpro.cacheburn.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zxinpro.cacheburn.BurnConfig
import io.github.zxinpro.cacheburn.BurnEngine
import io.github.zxinpro.cacheburn.EngineState
import io.github.zxinpro.cacheburn.estimateCostUsd
import io.github.zxinpro.cacheburn.estimateFullCostUsd
import java.util.Locale

@Composable
fun HomeScreen(
    config: BurnConfig,
    state: EngineState,
    onOpenSettings: () -> Unit,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
) {
    val stats by BurnEngine.stats.collectAsState()
    val samples by BurnEngine.samples.collectAsState()
    val logs by BurnEngine.logs.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
    ) {
        Spacer(Modifier.height(6.dp))

        // ------------------------------------------------------------ header
        Row(verticalAlignment = Alignment.CenterVertically) {
            LogoMark()
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "CACHEBURN",
                    color = TextHi,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.5.sp,
                )
                Text(
                    text = "空闲 Token 焚烧炉 · 高缓存命中模式",
                    color = TextLow,
                    fontSize = 10.sp,
                )
            }
            IconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = "设置",
                    tint = TextMid,
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // ------------------------------------------------------------ status row
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatePill(state)
            Spacer(Modifier.width(10.dp))
            Text(
                text = stats.currentModel,
                color = TextMid,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = config.protocol.name,
                color = TextLow,
                fontSize = 9.sp,
                letterSpacing = 1.5.sp,
            )
        }

        Spacer(Modifier.height(6.dp))

        // ------------------------------------------------------------ gauge
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            CacheGauge(
                rate = stats.cacheRate,
                cachedTokens = stats.cachedTokens,
                promptTokens = stats.promptTokens,
            )
        }

        Spacer(Modifier.height(10.dp))

        // ------------------------------------------------------------ stats grid
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(
                    label = "REQUESTS",
                    value = fmtCount(stats.requests),
                    unit = "次",
                    accent = Mint,
                    modifier = Modifier.weight(1f),
                )
                StatCard(
                    label = "SUCCESS",
                    value = if (stats.requests == 0L) "—" else String.format(Locale.US, "%.1f%%", stats.successRate * 100f),
                    accent = Cyan,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(
                    label = "INPUT TOKENS",
                    value = fmtCount(stats.promptTokens),
                    unit = "tok",
                    accent = Amber,
                    modifier = Modifier.weight(1f),
                )
                StatCard(
                    label = "OUTPUT TOKENS",
                    value = fmtCount(stats.completionTokens),
                    unit = "tok",
                    accent = Violet,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(
                    label = "THROUGHPUT",
                    value = String.format(Locale.US, "%.1f", stats.tokensPerSec),
                    unit = "tok/s",
                    accent = Mint,
                    modifier = Modifier.weight(1f),
                )
                StatCard(
                    label = "REQUEST RATE",
                    value = String.format(Locale.US, "%.2f", stats.requestsPerSec),
                    unit = "req/s",
                    accent = Cyan,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // ------------------------------------------------------------ cost
        val costUsd = estimateCostUsd(stats.promptTokens, stats.cachedTokens, stats.completionTokens, config)
        val fullCostUsd = estimateFullCostUsd(stats.promptTokens, stats.completionTokens, config)
        val savedUsd = (fullCostUsd - costUsd).coerceAtLeast(0.0)
        val savedPct = if (fullCostUsd > 0.0) savedUsd / fullCostUsd * 100.0 else 0.0
        val hasPrice = config.priceInput > 0f || config.priceCacheHit > 0f || config.priceOutput > 0f

        Panel(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("ESTIMATED COST", modifier = Modifier.weight(1f))
                Text(
                    text = if (hasPrice) String.format(Locale.US, "\$%.4f", costUsd) else "未配置单价",
                    color = Amber,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CostCell(
                    label = "缓存省下",
                    value = if (hasPrice) String.format(Locale.US, "\$%.4f", savedUsd) else "—",
                    color = Mint,
                    modifier = Modifier.weight(1f),
                )
                CostCell(
                    label = "全价本应",
                    value = if (hasPrice) String.format(Locale.US, "\$%.4f", fullCostUsd) else "—",
                    color = TextMid,
                    modifier = Modifier.weight(1f),
                )
                CostCell(
                    label = "节省比例",
                    value = if (hasPrice) String.format(Locale.US, "%.1f%%", savedPct) else "—",
                    color = Cyan,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // ------------------------------------------------------------ sparkline
        Panel(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("CACHE HIT · 最近 80 次", modifier = Modifier.weight(1f))
                Text(
                    text = String.format(Locale.US, "%.1f%%", stats.cacheRate * 100f),
                    color = Mint,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Spacer(Modifier.height(8.dp))
            Sparkline(
                samples = samples,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp),
            )
        }

        Spacer(Modifier.height(12.dp))

        // ------------------------------------------------------------ controls
        when (state) {
            EngineState.IDLE -> PrimaryButton(
                text = "开 始 空 转",
                onClick = onStart,
                modifier = Modifier.fillMaxWidth(),
            )

            EngineState.RUNNING -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlineButton(
                    text = "暂停",
                    onClick = onPause,
                    modifier = Modifier.weight(1f),
                    borderColor = Amber.copy(alpha = 0.5f),
                    textColor = Amber,
                )
                PrimaryButton(
                    text = "停 止",
                    onClick = onStop,
                    modifier = Modifier.weight(1f),
                    colors = listOf(Color(0xFFFF7A8C), Color(0xFFFF5D73)),
                )
            }

            EngineState.PAUSED -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton(
                    text = "继 续",
                    onClick = onResume,
                    modifier = Modifier.weight(1f),
                )
                OutlineButton(
                    text = "停止",
                    onClick = onStop,
                    modifier = Modifier.weight(1f),
                    borderColor = Rose.copy(alpha = 0.5f),
                    textColor = Rose,
                )
            }
        }

        if (state == EngineState.IDLE && stats.requests > 0L) {
            Spacer(Modifier.height(4.dp))
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = "清空统计",
                    color = TextLow,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .clickable(onClick = { BurnEngine.reset() })
                        .padding(8.dp),
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // ------------------------------------------------------------ logs
        Panel(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
            SectionLabel("LIVE LOG")
            Spacer(Modifier.height(8.dp))
            if (logs.isEmpty()) {
                Text(
                    text = "等待点火…",
                    color = TextLow,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                )
            } else {
                logs.takeLast(7).reversed().forEach { line ->
                    LogRow(line = line)
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // ------------------------------------------------------------ footer
        Text(
            text = "PREFIX ${config.prefixChars} 字符 · MAX_TOKENS ${config.maxTokens} · 并发 ${config.concurrency} · 间隔 ${config.intervalMs}ms",
            color = TextLow,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = config.baseUrl,
            color = TextLow.copy(alpha = 0.75f),
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(22.dp))
    }
}

@Composable
private fun CostCell(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(label, color = TextLow, fontSize = 10.sp)
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            color = color,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
        )
    }
}
