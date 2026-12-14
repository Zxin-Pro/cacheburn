package io.github.zxinpro.cacheburn.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zxinpro.cacheburn.BurnConfig
import io.github.zxinpro.cacheburn.BurnEngine
import io.github.zxinpro.cacheburn.EngineState
import io.github.zxinpro.cacheburn.protocolLabel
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
    val clipboard = LocalClipboardManager.current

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
                    text = "缓存焚烧炉",
                    color = TextHi,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.5.sp,
                )
                Text(
                    text = "CACHEBURN · 高缓存命中模式",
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
                text = protocolLabel(config.protocol),
                color = TextLow,
                fontSize = 9.sp,
                letterSpacing = 1.5.sp,
            )
        }

        Spacer(Modifier.height(6.dp))

        val configured = config.apiKey.isNotBlank() && config.baseUrl.startsWith("http")
        val showOnboarding = !configured && state == EngineState.IDLE && stats.requests == 0L

        if (showOnboarding) {
            // -------------------------------------------------------- quick start
            Spacer(Modifier.height(12.dp))
            Panel(modifier = Modifier.fillMaxWidth(), contentPadding = 18.dp) {
                SectionLabel("快 速 开 始")
                Spacer(Modifier.height(10.dp))
                Text("三步开始空转", color = TextHi, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                StepRow("1", "选服务商预设，或手填 Base URL")
                StepRow("2", "填 API Key 和模型名")
                StepRow("3", "点「测试连接」确认可用，再开始空转")
                Spacer(Modifier.height(14.dp))
                PrimaryButton(
                    text = "去 配 置",
                    onClick = onOpenSettings,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            // -------------------------------------------------------- gauge
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CacheGauge(
                    rate = stats.cacheRate,
                    cachedTokens = stats.cachedTokens,
                    promptTokens = stats.promptTokens,
                )
            }

            Spacer(Modifier.height(10.dp))

            // -------------------------------------------------------- metric strip
            Panel(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StripCell("请求", fmtCount(stats.requests), Mint, Modifier.weight(1f))
                    StripDivider()
                    StripCell(
                        label = if (stats.inFlight > 0) "速度·进行中 ${stats.inFlight}" else "速度 次/秒",
                        value = String.format(Locale.US, "%.2f", stats.requestsPerSec),
                        color = Amber,
                        modifier = Modifier.weight(1.15f),
                    )
                    StripDivider()
                    StripCell("用时", fmtElapsed(stats.elapsedMs), Cyan, Modifier.weight(1f))
                    StripDivider()
                    StripCell(
                        label = "成功率",
                        value = if (stats.requests == 0L) "—" else String.format(Locale.US, "%.0f%%", stats.successRate * 100f),
                        color = Violet,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // ------------------------------------------------------------ sparkline
        Panel(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("缓存命中率 · 最近 80 次", modifier = Modifier.weight(1f))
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("运 行 日 志", modifier = Modifier.weight(1f))
                if (logs.isNotEmpty()) {
                    Text(
                        text = "复制",
                        color = Mint,
                        fontSize = 10.sp,
                        modifier = Modifier
                            .clickable {
                                clipboard.setText(
                                    AnnotatedString(
                                        logs.joinToString("\n") { "${it.time} ${it.text}" }
                                    )
                                )
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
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
            text = "前缀 ${config.prefixChars} 字符 · 每次输出 ${config.maxTokens} · 并发 ${config.concurrency} · 间隔 ${config.intervalMs}ms · ${if (config.stream) "流式" else "非流式"}",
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
private fun StripCell(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            color = color,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = TextLow,
            fontSize = 9.sp,
            letterSpacing = 0.5.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun StripDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(26.dp)
            .background(LineCol.copy(alpha = 0.6f))
    )
}

@Composable
private fun StepRow(number: String, text: String) {
    Row(
        modifier = Modifier.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(50))
                .background(Mint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number,
                color = Mint,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(text = text, color = TextMid, fontSize = 12.sp, lineHeight = 17.sp)
    }
}
