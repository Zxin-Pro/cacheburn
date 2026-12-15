package io.github.zxinpro.cacheburn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zxinpro.cacheburn.ApiProtocol
import io.github.zxinpro.cacheburn.BuildConfig
import io.github.zxinpro.cacheburn.BurnConfig
import io.github.zxinpro.cacheburn.BurnEngine
import io.github.zxinpro.cacheburn.EngineState
import io.github.zxinpro.cacheburn.MAX_CONCURRENCY
import io.github.zxinpro.cacheburn.UpdateChecker
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private data class ProviderPreset(
    val name: String,
    val protocol: ApiProtocol,
    val baseUrl: String,
    val model: String,
)

private val PRESETS = listOf(
    ProviderPreset("OpenAI", ApiProtocol.OPENAI, "https://api.openai.com/v1", "gpt-4o-mini"),
    ProviderPreset("Anthropic", ApiProtocol.ANTHROPIC, "https://api.anthropic.com", "claude-sonnet-4-5"),
    ProviderPreset("DeepSeek", ApiProtocol.OPENAI, "https://api.deepseek.com/v1", "deepseek-chat"),
    ProviderPreset("OpenRouter", ApiProtocol.OPENAI, "https://openrouter.ai/api/v1", "openai/gpt-4o-mini"),
    ProviderPreset("Gemini", ApiProtocol.OPENAI, "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.0-flash"),
    ProviderPreset("Ollama", ApiProtocol.OPENAI, "http://127.0.0.1:11434/v1", "llama3.2"),
)

@Composable
fun SettingsScreen(
    config: BurnConfig,
    state: EngineState,
    onBack: () -> Unit,
    onSave: (BurnConfig) -> Unit,
) {
    var protocol by remember { mutableStateOf(config.protocol) }
    var baseUrl by remember { mutableStateOf(config.baseUrl) }
    var apiKey by remember { mutableStateOf(config.apiKey) }
    var extraKeys by remember { mutableStateOf(config.extraKeys.joinToString("\n")) }
    var modelsText by remember { mutableStateOf(config.models.joinToString(", ")) }
    var prefixChars by remember { mutableIntStateOf(config.prefixChars.coerceIn(2000, 32000)) }
    var maxTokens by remember { mutableStateOf(config.maxTokens.toString()) }
    var stream by remember { mutableStateOf(config.stream) }
    var concurrency by remember { mutableIntStateOf(config.concurrency.coerceIn(1, MAX_CONCURRENCY)) }
    var intervalMs by remember { mutableIntStateOf(config.intervalMs.coerceIn(0, 2000)) }
    var maxRequests by remember {
        mutableStateOf(if (config.maxRequests <= 0) "" else config.maxRequests.toString())
    }
    var maxRetries by remember { mutableIntStateOf(config.maxRetries.coerceIn(0, 5)) }
    var stopTokens by remember {
        mutableStateOf(if (config.stopAfterTokens <= 0L) "" else config.stopAfterTokens.toString())
    }
    var stopMinutes by remember {
        mutableStateOf(if (config.stopAfterMinutes <= 0) "" else config.stopAfterMinutes.toString())
    }
    var injectCache by remember { mutableStateOf(config.injectCacheControl) }
    var rotate by remember { mutableStateOf(config.rotateModels) }
    var keepAlive by remember { mutableStateOf(config.keepAlive) }
    var keepWarm by remember { mutableStateOf(config.keepWarm) }
    var keepScreenOn by remember { mutableStateOf(config.keepScreenOn) }
    var showKey by remember { mutableStateOf(false) }

    var testing by remember { mutableStateOf(false) }
    var probe by remember { mutableStateOf<BurnEngine.ProbeResult?>(null) }
    var modelList by remember { mutableStateOf<List<String>>(emptyList()) }
    var fetchingModels by remember { mutableStateOf(false) }
    var modelFetchMsg by remember { mutableStateOf<String?>(null) }
    var modelFetchOk by remember { mutableStateOf(false) }
    var showAllModels by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<UpdateChecker.UpdateInfo?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current

    fun buildConfig(): BurnConfig = config.copy(
        protocol = protocol,
        baseUrl = baseUrl.trim(),
        apiKey = apiKey.trim(),
        extraKeys = extraKeys.split(",", "，", "\n", " ")
            .map { it.trim() }
            .filter { it.isNotEmpty() },
        models = modelsText.split(",", "，")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf("gpt-4o-mini") },
        prefixChars = prefixChars,
        maxTokens = maxTokens.toIntOrNull()?.coerceIn(1, 32000) ?: 16,
        stream = stream,
        concurrency = concurrency,
        intervalMs = intervalMs,
        maxRequests = maxRequests.toIntOrNull()?.coerceAtLeast(0) ?: 0,
        maxRetries = maxRetries,
        stopAfterTokens = stopTokens.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
        stopAfterMinutes = stopMinutes.toIntOrNull()?.coerceAtLeast(0) ?: 0,
        injectCacheControl = injectCache,
        rotateModels = rotate,
        keepAlive = keepAlive,
        keepWarm = keepWarm,
        keepScreenOn = keepScreenOn,
    )

    fun applyPreset(p: ProviderPreset) {
        protocol = p.protocol
        baseUrl = p.baseUrl
        modelsText = p.model
        probe = null
        modelList = emptyList()
        modelFetchMsg = null
    }

    fun switchProtocol(p: ApiProtocol) {
        protocol = p
        if (p == ApiProtocol.ANTHROPIC && baseUrl.trim() == "https://api.openai.com/v1") {
            baseUrl = "https://api.anthropic.com"
            if (modelsText.trim() == "gpt-4o-mini") modelsText = "claude-sonnet-4-5"
        }
        if (p == ApiProtocol.OPENAI && baseUrl.trim() == "https://api.anthropic.com") {
            baseUrl = "https://api.openai.com/v1"
            if (modelsText.trim() == "claude-sonnet-4-5") modelsText = "gpt-4o-mini"
        }
        probe = null
        modelList = emptyList()
        modelFetchMsg = null
    }

    fun toggleModel(id: String) {
        val cur = modelsText.split(",", "，").map { it.trim() }.filter { it.isNotEmpty() }
        modelsText = if (cur.contains(id)) {
            cur.filter { it != id }.joinToString(", ")
        } else {
            (cur + id).joinToString(", ")
        }
        probe = null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding(),
    ) {
        // ------------------------------------------------------------ top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = TextHi,
                )
            }
            Text(
                text = "配 置",
                color = TextHi,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
            )
            Spacer(Modifier.weight(1f))
            if (state != EngineState.IDLE) {
                Text(
                    text = "运行中 · 改动下次启动生效",
                    color = Amber,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(end = 10.dp),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // -------------------------------------------------------- endpoint
            Panel(modifier = Modifier.fillMaxWidth()) {
                SectionLabel("接 口")
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProtocolChip(
                        text = "OpenAI 兼容",
                        selected = protocol == ApiProtocol.OPENAI,
                        modifier = Modifier.weight(1f),
                        onClick = { switchProtocol(ApiProtocol.OPENAI) },
                    )
                    ProtocolChip(
                        text = "Anthropic 协议",
                        selected = protocol == ApiProtocol.ANTHROPIC,
                        modifier = Modifier.weight(1f),
                        onClick = { switchProtocol(ApiProtocol.ANTHROPIC) },
                    )
                }

                Spacer(Modifier.height(14.dp))
                SectionLabel("快 速 预 设")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PRESETS.take(3).forEach { preset ->
                        ProtocolChip(
                            text = preset.name,
                            selected = protocol == preset.protocol && baseUrl.trim() == preset.baseUrl,
                            modifier = Modifier.weight(1f),
                            onClick = { applyPreset(preset) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PRESETS.drop(3).forEach { preset ->
                        ProtocolChip(
                            text = preset.name,
                            selected = protocol == preset.protocol && baseUrl.trim() == preset.baseUrl,
                            modifier = Modifier.weight(1f),
                            onClick = { applyPreset(preset) },
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Field(
                    label = "接口地址（Base URL）",
                    value = baseUrl,
                    onValueChange = { baseUrl = it; probe = null },
                    placeholder = "https://api.openai.com/v1",
                )
                Spacer(Modifier.height(10.dp))
                Field(
                    label = "API 密钥（API Key）",
                    value = apiKey,
                    onValueChange = { apiKey = it; probe = null },
                    placeholder = "sk-...",
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailing = {
                        TextButton(onClick = { showKey = !showKey }) {
                            Text(
                                text = if (showKey) "隐藏" else "显示",
                                color = Mint,
                                fontSize = 12.sp,
                            )
                        }
                    },
                )
                Spacer(Modifier.height(10.dp))
                Field(
                    label = "多 Key 池（可选 · 每行一个 · 按请求轮询，摊薄单 Key 限流）",
                    value = extraKeys,
                    onValueChange = { extraKeys = it; probe = null },
                    placeholder = "sk-aaa\nsk-bbb",
                    singleLine = false,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                )
                Spacer(Modifier.height(10.dp))
                Field(
                    label = "模型（逗号分隔，可多选轮换）",
                    value = modelsText,
                    onValueChange = { modelsText = it; probe = null },
                    placeholder = "gpt-4o-mini, gpt-4o",
                )

                Spacer(Modifier.height(10.dp))
                OutlineButton(
                    text = if (fetchingModels) "拉 取 中 …" else "自 动 拉 取 模 型",
                    onClick = {
                        if (!fetchingModels) {
                            fetchingModels = true
                            modelFetchMsg = null
                            modelList = emptyList()
                            showAllModels = false
                            val cfg = buildConfig()
                            scope.launch {
                                val r = BurnEngine.fetchModels(cfg)
                                modelFetchOk = r.ok
                                modelFetchMsg = r.message
                                modelList = r.models.sorted()
                                fetchingModels = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = Cyan.copy(alpha = 0.45f),
                    textColor = Cyan,
                )
                val fetchMsg = modelFetchMsg
                if (fetchMsg != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = (if (modelFetchOk) "✓ " else "✗ ") + fetchMsg +
                            if (modelFetchOk) " · 点模型可加入 / 移出" else "",
                        color = if (modelFetchOk) Mint else Rose,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                if (modelList.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    val selectedModels = modelsText.split(",", "，").map { it.trim() }
                    val shown = if (showAllModels) modelList else modelList.take(12)
                    shown.chunked(2).forEach { rowModels ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rowModels.forEach { m ->
                                ModelChip(
                                    text = m,
                                    selected = selectedModels.contains(m),
                                    modifier = Modifier.weight(1f),
                                    onClick = { toggleModel(m) },
                                )
                            }
                            if (rowModels.size == 1) Spacer(Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    if (modelList.size > 12) {
                        TextButton(onClick = { showAllModels = !showAllModels }) {
                            Text(
                                text = if (showAllModels) "收起" else "展开全部 ${modelList.size} 个",
                                color = Mint,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                OutlineButton(
                    text = if (testing) "测 试 中 …" else "测 试 连 接",
                    onClick = {
                        if (!testing) {
                            testing = true
                            probe = null
                            val cfg = buildConfig()
                            scope.launch {
                                probe = BurnEngine.probe(cfg)
                                testing = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = Mint.copy(alpha = 0.45f),
                    textColor = Mint,
                )
                val result = probe
                if (result != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = (if (result.ok) "✓ " else "✗ ") + result.message,
                        color = if (result.ok) Mint else Rose,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }

            // -------------------------------------------------------- burn params
            Panel(modifier = Modifier.fillMaxWidth()) {
                SectionLabel("燃 烧 参 数")
                Spacer(Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple("标准", 16000, 8),
                        Triple("高速", 24000, 24),
                        Triple("极速", 32000, MAX_CONCURRENCY),
                    ).forEach { (name, chars, conc) ->
                        ProtocolChip(
                            text = name,
                            selected = prefixChars == chars && concurrency == conc && intervalMs == 0,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                prefixChars = chars
                                concurrency = conc
                                intervalMs = 0
                            },
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "一键预设（前缀 / 并发 / 间隔）：标准 16000·8·0ms · 高速 24000·24·0ms · 极速 32000·64·0ms",
                    color = TextLow,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                )
                Spacer(Modifier.height(8.dp))

                SliderRow(
                    title = "固定前缀长度",
                    valueText = "${prefixChars} 字符 ≈ ${(prefixChars * 0.62f).toInt()} tok",
                    value = prefixChars.toFloat(),
                    range = 2000f..32000f,
                    steps = 14,
                    onChange = { v ->
                        prefixChars = ((v / 2000f).roundToInt() * 2000).coerceIn(2000, 32000)
                    },
                )

                Field(
                    label = "每次输出上限（max_tokens · 建议 ≤32，只回一个 OK）",
                    value = maxTokens,
                    onValueChange = { maxTokens = it.filter { ch -> ch.isDigit() } },
                    placeholder = "16",
                    keyboardType = KeyboardType.Number,
                )
                Spacer(Modifier.height(8.dp))

                SliderRow(
                    title = "并发请求",
                    valueText = "$concurrency 路",
                    value = concurrency.toFloat(),
                    range = 1f..MAX_CONCURRENCY.toFloat(),
                    steps = MAX_CONCURRENCY - 2,
                    onChange = { v -> concurrency = v.roundToInt().coerceIn(1, MAX_CONCURRENCY) },
                )
                SliderRow(
                    title = "请求间隔",
                    valueText = "$intervalMs ms",
                    value = intervalMs.toFloat(),
                    range = 0f..2000f,
                    steps = 19,
                    onChange = { v ->
                        intervalMs = ((v / 100f).roundToInt() * 100).coerceIn(0, 2000)
                    },
                )

                Field(
                    label = "请求上限（留空 = 无限）",
                    value = maxRequests,
                    onValueChange = { maxRequests = it.filter { ch -> ch.isDigit() } },
                    placeholder = "无限",
                    keyboardType = KeyboardType.Number,
                )
                Spacer(Modifier.height(10.dp))

                Field(
                    label = "Token 上限（留空 = 无限，到达自动停火）",
                    value = stopTokens,
                    onValueChange = { stopTokens = it.filter { ch -> ch.isDigit() } },
                    placeholder = "无限",
                    keyboardType = KeyboardType.Number,
                )
                Spacer(Modifier.height(10.dp))

                Field(
                    label = "时长上限（分钟，留空 = 无限，到达自动停火）",
                    value = stopMinutes,
                    onValueChange = { stopMinutes = it.filter { ch -> ch.isDigit() } },
                    placeholder = "无限",
                    keyboardType = KeyboardType.Number,
                )
                Spacer(Modifier.height(10.dp))

                SliderRow(
                    title = "失败自动重试",
                    valueText = "$maxRetries 次",
                    value = maxRetries.toFloat(),
                    range = 0f..5f,
                    steps = 4,
                    onChange = { v -> maxRetries = v.roundToInt().coerceIn(0, 5) },
                )
            }

            // -------------------------------------------------------- cache & run
            Panel(modifier = Modifier.fillMaxWidth()) {
                SectionLabel("缓 存 与 运 行")
                Spacer(Modifier.height(6.dp))

                ToggleRow(
                    title = "流式输出（SSE）",
                    subtitle = "stream: true + include_usage，逐块读取并解析最终的 usage；上游不支持 stream_options 时会自动关闭后重试。",
                    checked = stream,
                    onCheckedChange = { stream = it },
                )
                ToggleRow(
                    title = "注入 cache_control（OpenAI 兼容协议）",
                    subtitle = "在 system 块写入 cache_control: ephemeral。OpenAI 官方请关闭（自动前缀缓存即可）；支持 Anthropic 风格缓存的中转站可开启。",
                    checked = injectCache,
                    onCheckedChange = { injectCache = it },
                )
                ToggleRow(
                    title = "多模型轮换",
                    subtitle = "多个模型按请求轮流使用（缓存前缀相同，各自命中各自的上游缓存）。",
                    checked = rotate,
                    onCheckedChange = { rotate = it },
                )
                ToggleRow(
                    title = "暂停保温",
                    subtitle = "暂停期间每 4 分钟自动补发一条请求，维持上游前缀缓存不过期。",
                    checked = keepWarm,
                    onCheckedChange = { keepWarm = it },
                )
                ToggleRow(
                    title = "后台保活（前台服务）",
                    subtitle = "切到后台或息屏后继续空转，状态栏显示常驻通知（通知栏可一键停止）。",
                    checked = keepAlive,
                    onCheckedChange = { keepAlive = it },
                )
                ToggleRow(
                    title = "运行时常亮",
                    subtitle = "空转期间保持屏幕常亮。",
                    checked = keepScreenOn,
                    onCheckedChange = { keepScreenOn = it },
                )
            }

            // -------------------------------------------------------- hint
            Panel(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                SectionLabel("高 缓 存 原 理")
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "每一条请求都带同一段长前缀（逐字节固定、无随机源），只有末尾一句带编号的短句在变。" +
                        "上游的 prefix cache 只需为第一条请求建立一次缓存，之后的请求几乎全部命中；" +
                        "缓存命中的 token 通常只按 10% 计费，于是可以长时间「空转」而账单和缓存率都好看。",
                    color = TextMid,
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                )
            }

            PrimaryButton(
                text = "保 存 配 置",
                onClick = { onSave(buildConfig()) },
                modifier = Modifier.fillMaxWidth(),
            )

            // -------------------------------------------------------- update
            Panel(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        SectionLabel("检 查 更 新")
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "当前版本 v${BuildConfig.VERSION_NAME}",
                            color = TextMid,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    TextButton(
                        onClick = {
                            if (!checkingUpdate) {
                                checkingUpdate = true
                                updateInfo = null
                                scope.launch {
                                    updateInfo = UpdateChecker.check(BuildConfig.VERSION_NAME)
                                    checkingUpdate = false
                                }
                            }
                        }
                    ) {
                        Text(
                            text = if (checkingUpdate) "检查中…" else "检查更新",
                            color = Mint,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                val info = updateInfo
                if (info != null) {
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = (if (info.hasUpdate) "↑ " else "✓ ") + info.message,
                            color = if (info.hasUpdate) Amber else Mint,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.weight(1f),
                        )
                        if (info.hasUpdate) {
                            TextButton(
                                onClick = {
                                    val url = info.htmlUrl.ifEmpty { info.apkUrl }
                                    if (url.isNotEmpty()) {
                                        runCatching { uriHandler.openUri(url) }
                                    }
                                }
                            ) {
                                Text("去下载", color = Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "CacheBurn · MIT 开源 · github.com/Zxin-Pro/cacheburn",
                    color = TextLow,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }

            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun ModelChip(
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
            .padding(horizontal = 8.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (selected) Mint else TextMid,
            fontSize = 10.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SliderRow(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                color = TextHi,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueText,
                color = Mint,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = Mint,
                activeTrackColor = Mint,
                inactiveTrackColor = Color(0xFF1A2B38),
                activeTickColor = Color(0xFF0A141D),
                inactiveTickColor = Color(0xFF2A3D4C),
            ),
        )
    }
}
