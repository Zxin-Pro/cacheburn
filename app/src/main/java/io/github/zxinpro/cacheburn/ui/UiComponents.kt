package io.github.zxinpro.cacheburn.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zxinpro.cacheburn.EngineState
import io.github.zxinpro.cacheburn.LogLevel
import io.github.zxinpro.cacheburn.LogLine
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

// ------------------------------------------------------------------ helpers

fun fmtCount(n: Long): String = when {
    n >= 1_000_000_000L -> String.format(Locale.US, "%.2fB", n / 1_000_000_000.0)
    n >= 1_000_000L -> String.format(Locale.US, "%.2fM", n / 1_000_000.0)
    n >= 10_000L -> String.format(Locale.US, "%.1fk", n / 1_000.0)
    else -> String.format(Locale.US, "%,d", n)
}

fun fmtElapsed(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

// ------------------------------------------------------------------ containers

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(PanelBg.copy(alpha = 0.88f))
            .border(1.dp, LineCol.copy(alpha = 0.9f), RoundedCornerShape(20.dp))
            .padding(contentPadding),
        content = content,
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        color = TextLow,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.8.sp,
    )
}

@Composable
fun StatCard(
    label: String,
    value: String,
    unit: String = "",
    accent: Color = Mint,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF0B1620))
            .border(1.dp, LineCol.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Spacer(Modifier.width(6.dp))
            Text(label, color = TextMid, fontSize = 10.sp, letterSpacing = 1.sp, maxLines = 1)
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                color = TextHi,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
            )
            if (unit.isNotEmpty()) {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = unit,
                    color = TextLow,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
        }
    }
}

// ------------------------------------------------------------------ gauge

@Composable
fun CacheGauge(
    rate: Float,
    cachedTokens: Long,
    promptTokens: Long,
    modifier: Modifier = Modifier,
) {
    val animated by animateFloatAsState(
        targetValue = rate.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 650),
        label = "cacheRate",
    )
    val pulse by rememberInfiniteTransition(label = "gaugePulse").animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseAlpha",
    )

    Box(modifier = modifier.size(244.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 16.dp.toPx()
            val radius = (size.minDimension - stroke) / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val tl = Offset(center.x - radius, center.y - radius)
            val arcSize = Size(radius * 2f, radius * 2f)

            // outer tick ring
            val tickCount = 60
            for (i in 0 until tickCount) {
                val angle = Math.toRadians(i * 360.0 / tickCount - 90.0)
                val major = i % 5 == 0
                val r1 = radius + stroke * 0.68f
                val r2 = r1 + if (major) 9.dp.toPx() else 4.dp.toPx()
                drawLine(
                    color = if (major) Color(0xFF294152) else Color(0xFF172835),
                    start = Offset(
                        center.x + cos(angle).toFloat() * r1,
                        center.y + sin(angle).toFloat() * r1,
                    ),
                    end = Offset(
                        center.x + cos(angle).toFloat() * r2,
                        center.y + sin(angle).toFloat() * r2,
                    ),
                    strokeWidth = if (major) 1.7.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // track
            drawArc(
                color = Color(0xFF11222F),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = tl,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )

            // inner hairline
            drawCircle(
                color = Color(0xFF172B3A),
                radius = radius - 24.dp.toPx(),
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )

            if (animated > 0.001f) {
                val sweep = 360f * animated
                // glow
                drawArc(
                    color = Mint.copy(alpha = 0.14f * pulse),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = tl,
                    size = arcSize,
                    style = Stroke(width = stroke + 14.dp.toPx(), cap = StrokeCap.Round),
                )
                // main arc
                drawArc(
                    brush = Brush.linearGradient(
                        colors = listOf(Cyan, Mint, Color(0xFF9CFFE2)),
                        start = Offset(0f, 0f),
                        end = Offset(size.width, size.height),
                    ),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = tl,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (promptTokens == 0L) {
                Text(
                    text = "--",
                    color = TextHi,
                    fontSize = 46.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                )
            } else {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = String.format(Locale.US, "%.1f", animated * 100f),
                        color = TextHi,
                        fontSize = 46.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        text = "%",
                        color = Mint,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 6.dp, start = 2.dp),
                    )
                }
            }
            Text(
                text = "缓 存 命 中 率",
                color = Mint,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.5.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "命中 ${fmtCount(cachedTokens)} · 输入 ${fmtCount(promptTokens)}",
                color = TextMid,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

// ------------------------------------------------------------------ sparkline

@Composable
fun Sparkline(
    samples: List<Float>,
    modifier: Modifier = Modifier,
    lineColor: Color = Mint,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawLine(
            color = Color(0xFF162835),
            start = Offset(0f, h / 2f),
            end = Offset(w, h / 2f),
            strokeWidth = 1.dp.toPx(),
        )
        if (samples.size < 2) return@Canvas

        val stepX = w / (samples.size - 1).toFloat()
        val pts = samples.mapIndexed { i, v ->
            Offset(i * stepX, h - v.coerceIn(0f, 1f) * h)
        }
        val line = Path().apply {
            moveTo(pts.first().x, pts.first().y)
            for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
        }
        val fill = Path().apply {
            moveTo(pts.first().x, h)
            for (p in pts) lineTo(p.x, p.y)
            lineTo(pts.last().x, h)
            close()
        }
        drawPath(
            path = fill,
            brush = Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.30f), lineColor.copy(alpha = 0.02f)),
                startY = 0f,
                endY = h,
            ),
        )
        drawPath(
            path = line,
            color = lineColor,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawCircle(color = lineColor.copy(alpha = 0.25f), radius = 6.dp.toPx(), center = pts.last())
        drawCircle(color = lineColor, radius = 2.6.dp.toPx(), center = pts.last())
    }
}

// ------------------------------------------------------------------ controls

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: List<Color> = listOf(Color(0xFF2EE6BE), Color(0xFF2AA8F0)),
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(
                brush = Brush.horizontalGradient(
                    if (enabled) colors else listOf(Color(0xFF20333F), Color(0xFF1A2A35))
                )
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 17.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (enabled) Color(0xFF001814) else TextLow,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
        )
    }
}

@Composable
fun OutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    borderColor: Color = LineCol,
    textColor: Color = TextHi,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF0D1A24))
            .border(1.dp, borderColor, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
fun ProtocolChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Mint.copy(alpha = 0.14f) else Color(0xFF0A141D))
            .border(1.dp, if (selected) Mint.copy(alpha = 0.65f) else LineCol, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (selected) Mint else TextMid,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

// ------------------------------------------------------------------ small bits

@Composable
fun StatePill(state: EngineState, modifier: Modifier = Modifier) {
    val label: String
    val color: Color
    when (state) {
        EngineState.RUNNING -> {
            label = "运行中"
            color = Mint
        }
        EngineState.PAUSED -> {
            label = "已暂停"
            color = Amber
        }
        else -> {
            label = "空闲"
            color = TextLow
        }
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
        )
    }
}

@Composable
fun LogoMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(30.dp)) {
        val sw = 2.6.dp.toPx()
        val inset = sw
        val side = size.minDimension - sw * 2f
        drawArc(
            color = Color(0xFF203849),
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(side, side),
            style = Stroke(width = sw, cap = StrokeCap.Round),
        )
        drawArc(
            brush = Brush.linearGradient(listOf(Cyan, Mint)),
            startAngle = -90f,
            sweepAngle = 250f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(side, side),
            style = Stroke(width = sw, cap = StrokeCap.Round),
        )
        drawCircle(color = Amber, radius = size.minDimension * 0.14f)
    }
}

@Composable
fun LogRow(line: LogLine, modifier: Modifier = Modifier) {
    val color = when (line.level) {
        LogLevel.OK -> Mint
        LogLevel.INFO -> Cyan
        LogLevel.WARN -> Amber
        LogLevel.ERR -> Rose
    }
    Row(modifier = modifier.padding(vertical = 3.dp)) {
        Text(
            text = line.time,
            color = TextLow,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .padding(top = 5.dp)
                .size(5.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = line.text,
            color = if (line.level == LogLevel.ERR) Rose.copy(alpha = 0.92f) else TextMid,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
fun Field(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
    singleLine: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label, fontSize = 12.sp) },
        placeholder = {
            if (placeholder.isNotEmpty()) {
                Text(placeholder, color = TextLow, fontSize = 13.sp)
            }
        },
        singleLine = singleLine,
        shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = visualTransformation,
        trailingIcon = trailing,
        textStyle = TextStyle(color = TextHi, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = TextHi,
            unfocusedTextColor = TextHi,
            focusedContainerColor = Color(0xFF0A141D),
            unfocusedContainerColor = Color(0xFF0A141D),
            focusedBorderColor = Mint,
            unfocusedBorderColor = LineCol,
            focusedLabelColor = Mint,
            unfocusedLabelColor = TextMid,
            cursorColor = Mint,
            focusedPlaceholderColor = TextLow,
            unfocusedPlaceholderColor = TextLow,
        ),
    )
}

@Composable
fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(title, color = TextHi, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = TextLow, fontSize = 10.sp, lineHeight = 14.sp)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF00201A),
                checkedTrackColor = Mint,
                checkedBorderColor = Mint,
                uncheckedThumbColor = TextMid,
                uncheckedTrackColor = Color(0xFF162633),
                uncheckedBorderColor = LineCol,
            ),
        )
    }
}
