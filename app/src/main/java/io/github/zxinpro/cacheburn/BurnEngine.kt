package io.github.zxinpro.cacheburn

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

enum class EngineState { IDLE, RUNNING, PAUSED }

fun protocolLabel(p: ApiProtocol): String =
    if (p == ApiProtocol.OPENAI) "OpenAI 兼容" else "Anthropic 协议"

/** 并发上限（同时最多这么多路请求）。 */
const val MAX_CONCURRENCY = 64

enum class LogLevel { INFO, OK, WARN, ERR }

data class LogLine(val time: String, val level: LogLevel, val text: String)

data class BurnStats(
    val ok: Long = 0L,
    val err: Long = 0L,
    val promptTokens: Long = 0L,
    val cachedTokens: Long = 0L,
    val cacheWriteTokens: Long = 0L,
    val completionTokens: Long = 0L,
    val elapsedMs: Long = 0L,
    val currentModel: String = "—",
    val inFlight: Int = 0,
) {
    val requests: Long get() = ok + err
    val cacheRate: Float
        get() = if (promptTokens > 0L) cachedTokens.toFloat() / promptTokens.toFloat() else 0f
    val totalTokens: Long get() = promptTokens + completionTokens
    val successRate: Float get() = if (requests > 0L) ok.toFloat() / requests.toFloat() else 0f
    val requestsPerSec: Float get() = if (elapsedMs > 0L) requests * 1000f / elapsedMs else 0f
    val tokensPerSec: Float get() = if (elapsedMs > 0L) totalTokens * 1000f / elapsedMs else 0f
}

/**
 * 空转引擎：固定超长前缀 + 每轮只变尾部 → 上游 prefix cache 命中率最大化。
 *
 * 一条请求的 token 结构：
 *   [ 固定 prefix ······ 数千 ~ 数万 token · 每次都一样 → cache hit ]
 *   [ 变化的 user 尾巴 · 几十 token → cache miss ]
 */
object BurnEngine {

    private val _state = MutableStateFlow(EngineState.IDLE)
    val state: StateFlow<EngineState> = _state.asStateFlow()

    private val _stats = MutableStateFlow(BurnStats())
    val stats: StateFlow<BurnStats> = _stats.asStateFlow()

    /** 最近 80 次请求的缓存命中率样本（0..1，旧 → 新）。 */
    private val _samples = MutableStateFlow<List<Float>>(emptyList())
    val samples: StateFlow<List<Float>> = _samples.asStateFlow()

    private val _logs = MutableStateFlow<List<LogLine>>(emptyList())
    val logs: StateFlow<List<LogLine>> = _logs.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** worker 专用线程池：避开 Dispatchers.IO 默认 64 线程的 parallelism 限制，并发再高也不排队。 */
    private val workerDispatcher = Executors.newCachedThreadPool { r ->
        Thread(r, "burn-worker").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        // 默认连接池只留 5 条空闲连接：并发 > 5 时会不停关连接重开、反复 TLS 握手
        .connectionPool(ConnectionPool(MAX_CONCURRENCY + 8, 5, TimeUnit.MINUTES))
        .build()

    private val activeCalls = ConcurrentHashMap<Call, Boolean>()
    private val seq = AtomicInteger(0)
    private val okCount = AtomicLong(0)
    private val errCount = AtomicLong(0)
    private val promptTokens = AtomicLong(0)
    private val cachedTokens = AtomicLong(0)
    private val cacheWriteTokens = AtomicLong(0)
    private val completionTokens = AtomicLong(0)
    private val startAt = AtomicLong(0)
    private val lastActivityAt = AtomicLong(0)
    private val warmGuard = AtomicBoolean(false)
    private val inFlightCount = AtomicInteger(0)

    @Volatile
    private var streamUsageSupported = true

    private val logLock = Any()
    private val sampleLock = Any()
    private var lastErrorLogAt = 0L
    private var runJob: Job? = null
    private var tickJob: Job? = null
    private var activeConfig: BurnConfig? = null

    @Volatile
    private var lastModel: String = "—"

    private val timeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

    private const val WARM_INTERVAL_MS = 240_000L

    // ------------------------------------------------------------------ control

    fun start(config: BurnConfig) {
        if (_state.value != EngineState.IDLE) return
        val c = config.copy(
            baseUrl = config.baseUrl.trim(),
            apiKey = config.apiKey.trim(),
            models = config.models.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { BurnConfig().models },
        )
        if (c.apiKey.isEmpty()) {
            log(LogLevel.ERR, "缺少 API Key，无法点火")
            return
        }
        if (!c.baseUrl.startsWith("http://") && !c.baseUrl.startsWith("https://")) {
            log(LogLevel.ERR, "Base URL 必须以 http:// 或 https:// 开头")
            return
        }

        activeConfig = c
        seq.set(0)
        okCount.set(0)
        errCount.set(0)
        promptTokens.set(0)
        cachedTokens.set(0)
        cacheWriteTokens.set(0)
        completionTokens.set(0)
        startAt.set(SystemClock.elapsedRealtime())
        lastActivityAt.set(SystemClock.elapsedRealtime())
        warmGuard.set(false)
        streamUsageSupported = true
        lastModel = c.models.first()
        _samples.value = emptyList()
        _logs.value = emptyList()
        _stats.value = BurnStats(currentModel = lastModel)
        _state.value = EngineState.RUNNING
        log(
            LogLevel.INFO,
            "点火 · ${protocolLabel(c.protocol)} · ${if (c.stream) "流式" else "非流式"} · ${c.concurrency} 并发 · 前缀 ${c.prefixChars} 字符 · 上限 ${if (c.maxRequests > 0) "${c.maxRequests} 次" else "无限"}"
        )

        runJob = scope.launch {
            try {
                val prefix = PrefixFactory.build(c.prefixChars)
                log(LogLevel.INFO, "固定前缀就绪 · ${prefix.length} 字符 ≈ ${PrefixFactory.estimateTokens(prefix)} tok")

                // 预热：第一条请求负责在上游建立 prefix cache（cache_creation）
                // 固定用极小的输出上限，避免慢模型 / 长输出时预热要等很久才开始发并发请求
                log(LogLevel.INFO, "开始预热 · 建立前缀缓存…")
                sendOne(
                    c.copy(maxTokens = minOf(c.maxTokens, 16)),
                    prefix,
                    seq.incrementAndGet(),
                    warmup = true,
                )

                coroutineScope {
                    repeat(c.concurrency.coerceIn(1, MAX_CONCURRENCY)) { id ->
                        launch(workerDispatcher) { worker(id, c, prefix) }
                    }
                }

                // 所有 worker 正常退出 → 达到请求上限
                tickJob?.cancel()
                publish()
                _state.value = EngineState.IDLE
                log(LogLevel.INFO, "达到请求上限 ${c.maxRequests}，自动停火")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tickJob?.cancel()
                publish()
                _state.value = EngineState.IDLE
                log(LogLevel.ERR, "引擎异常：${e.javaClass.simpleName}: ${e.message ?: ""}")
            }
        }

        tickJob = scope.launch {
            while (isActive) {
                delay(400)
                publish()
                checkLimits(c)
            }
        }
    }

    /** 达到 Token / 时长上限时自动停火。 */
    private fun checkLimits(c: BurnConfig) {
        if (_state.value == EngineState.IDLE) return
        val tokens = promptTokens.get() + completionTokens.get()
        if (c.stopAfterTokens > 0L && tokens >= c.stopAfterTokens) {
            log(LogLevel.INFO, "达到 Token 上限 ${c.stopAfterTokens}，自动停火")
            stop()
            return
        }
        if (c.stopAfterMinutes > 0) {
            val elapsed = SystemClock.elapsedRealtime() - startAt.get()
            if (elapsed >= c.stopAfterMinutes * 60_000L) {
                log(LogLevel.INFO, "达到时长上限 ${c.stopAfterMinutes} 分钟，自动停火")
                stop()
            }
        }
    }

    fun pause() {
        if (_state.value == EngineState.RUNNING) {
            _state.value = EngineState.PAUSED
            log(LogLevel.WARN, "已暂停（不发新请求，缓存 TTL 仍会倒计时）")
        }
    }

    fun resume() {
        if (_state.value == EngineState.PAUSED) {
            _state.value = EngineState.RUNNING
            log(LogLevel.INFO, "继续空转")
        }
    }

    fun stop() {
        if (_state.value == EngineState.IDLE) return
        _state.value = EngineState.IDLE
        runJob?.cancel()
        tickJob?.cancel()
        runJob = null
        tickJob = null
        activeCalls.keys.forEach { it.cancel() }
        activeCalls.clear()
        publish()
        log(LogLevel.INFO, "停火 · 累计 ${okCount.get() + errCount.get()} 次请求（成功 ${okCount.get()} / 失败 ${errCount.get()}）")
    }

    fun reset() {
        if (_state.value != EngineState.IDLE) return
        seq.set(0)
        okCount.set(0)
        errCount.set(0)
        promptTokens.set(0)
        cachedTokens.set(0)
        cacheWriteTokens.set(0)
        completionTokens.set(0)
        startAt.set(0)
        lastModel = "—"
        _samples.value = emptyList()
        _logs.value = emptyList()
        _stats.value = BurnStats()
    }

    // ------------------------------------------------------------------ probe

    data class ProbeResult(val ok: Boolean, val latencyMs: Long, val message: String)

    /**
     * 发一条最小请求，验证 Base URL / Key / 模型是否可用。
     * 不走重试、不计入统计。
     */
    suspend fun probe(config: BurnConfig): ProbeResult = withContext(Dispatchers.IO) {
        val c = config.copy(
            baseUrl = config.baseUrl.trim(),
            apiKey = config.apiKey.trim(),
            models = config.models.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { BurnConfig().models },
        )
        if (c.apiKey.isEmpty()) return@withContext ProbeResult(false, 0L, "缺少 API Key")
        if (!c.baseUrl.startsWith("http://") && !c.baseUrl.startsWith("https://")) {
            return@withContext ProbeResult(false, 0L, "Base URL 必须以 http(s):// 开头")
        }
        val model = c.models.first()
        val probeConfig = c.copy(injectCacheControl = false, maxTokens = 16)
        val payload = when (c.protocol) {
            ApiProtocol.OPENAI -> buildOpenAiPayload(
                probeConfig,
                model,
                "You are a connectivity probe. Reply with the single word OK.",
                "ping"
            )
            ApiProtocol.ANTHROPIC -> buildAnthropicPayload(
                probeConfig,
                model,
                "You are a connectivity probe. Reply with the single word OK.",
                "ping"
            )
        }

        val builder = Request.Builder()
            .url(resolveUrl(c))
            .header("Content-Type", "application/json")
            .header("User-Agent", "CacheBurn/1.0 (Android)")
        when (c.protocol) {
            ApiProtocol.OPENAI -> builder.header("Authorization", "Bearer ${c.apiKey}")
            ApiProtocol.ANTHROPIC -> {
                builder.header("x-api-key", c.apiKey)
                builder.header("anthropic-version", "2023-06-01")
            }
        }
        val call = http.newCall(builder.post(payload.toRequestBody(JSON_MEDIA)).build())
        call.timeout().timeout(20, TimeUnit.SECONDS)
        val t0 = SystemClock.elapsedRealtime()
        try {
            call.execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val ms = SystemClock.elapsedRealtime() - t0
                if (resp.isSuccessful) {
                    val reply = extractReply(raw, c.protocol)
                    val tail = if (reply.isNotEmpty()) " · 回复: ${reply.take(24)}" else ""
                    ProbeResult(true, ms, "连接成功 · $model · ${ms}ms$tail")
                } else {
                    ProbeResult(false, ms, "HTTP ${resp.code} · ${composeError(raw)}")
                }
            }
        } catch (e: Exception) {
            ProbeResult(false, 0L, "${e.javaClass.simpleName}: ${e.message ?: ""}")
        }
    }

    private fun extractReply(raw: String, protocol: ApiProtocol): String {
        return try {
            val root = JSONObject(raw)
            when (protocol) {
                ApiProtocol.OPENAI -> {
                    val choices = root.optJSONArray("choices")
                    val msg = choices?.optJSONObject(0)?.optJSONObject("message")
                    msg?.optString("content", "") ?: ""
                }
                ApiProtocol.ANTHROPIC -> {
                    val content = root.optJSONArray("content")
                    content?.optJSONObject(0)?.optString("text", "") ?: ""
                }
            }.replace("\n", " ").trim()
        } catch (_: Exception) {
            ""
        }
    }

    // ------------------------------------------------------------------ models

    data class ModelsResult(val ok: Boolean, val models: List<String>, val message: String)

    /** 自动拉取模型列表：GET {base}/models。 */
    suspend fun fetchModels(config: BurnConfig): ModelsResult = withContext(Dispatchers.IO) {
        val c = config.copy(
            baseUrl = config.baseUrl.trim(),
            apiKey = config.apiKey.trim(),
        )
        if (c.apiKey.isEmpty()) return@withContext ModelsResult(false, emptyList(), "缺少 API Key")
        if (!c.baseUrl.startsWith("http://") && !c.baseUrl.startsWith("https://")) {
            return@withContext ModelsResult(false, emptyList(), "Base URL 必须以 http(s):// 开头")
        }
        val builder = Request.Builder()
            .url(resolveModelsUrl(c))
            .header("User-Agent", "CacheBurn/1.0 (Android)")
            .get()
        when (c.protocol) {
            ApiProtocol.OPENAI -> builder.header("Authorization", "Bearer ${c.apiKey}")
            ApiProtocol.ANTHROPIC -> {
                builder.header("x-api-key", c.apiKey)
                builder.header("anthropic-version", "2023-06-01")
            }
        }
        val call = http.newCall(builder.build())
        call.timeout().timeout(20, TimeUnit.SECONDS)
        try {
            call.execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext ModelsResult(false, emptyList(), "HTTP ${resp.code} · ${composeError(raw)}")
                }
                val list = parseModels(raw)
                if (list.isEmpty()) {
                    ModelsResult(false, emptyList(), "接口返回了空模型列表")
                } else {
                    ModelsResult(true, list, "已拉取 ${list.size} 个模型")
                }
            }
        } catch (e: Exception) {
            ModelsResult(false, emptyList(), "${e.javaClass.simpleName}: ${e.message ?: ""}")
        }
    }

    private fun resolveModelsUrl(c: BurnConfig): String {
        val base = c.baseUrl.trim().trimEnd('/')
        return when {
            base.endsWith("/models") -> base
            base.endsWith("/chat/completions") -> base.removeSuffix("/chat/completions") + "/models"
            base.endsWith("/messages") -> base.removeSuffix("/messages") + "/models"
            base.endsWith("/v1") || base.contains("/v1/") || base.contains("/v1beta") -> "$base/models"
            else -> "$base/v1/models"
        }
    }

    private fun parseModels(raw: String): List<String> {
        val out = LinkedHashSet<String>()
        try {
            val root = JSONObject(raw)
            val arr = root.optJSONArray("data") ?: root.optJSONArray("models")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    when (val item = arr.opt(i)) {
                        is JSONObject -> {
                            val id = item.optString("id", item.optString("name", item.optString("model", "")))
                            if (id.isNotEmpty()) out.add(id)
                        }
                        is String -> if (item.isNotEmpty()) out.add(item)
                    }
                }
            }
        } catch (_: Exception) {
        }
        return out.toList()
    }

    // ------------------------------------------------------------------ workers

    private suspend fun worker(workerId: Int, c: BurnConfig, prefix: String) {
        while (true) {
            when (_state.value) {
                EngineState.RUNNING -> Unit
                EngineState.PAUSED -> {
                    if (c.keepWarm) maybeKeepWarm(c, prefix)
                    delay(150)
                    continue
                }
                else -> return
            }

            val n = seq.incrementAndGet()
            if (c.maxRequests > 0 && n > c.maxRequests) return

            try {
                sendOne(c, prefix, n, warmup = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errCount.incrementAndGet()
                logThrottled(LogLevel.ERR, "请求 #$n 异常：${e.javaClass.simpleName}: ${e.message ?: ""}")
            }

            if (c.intervalMs > 0) delay(c.intervalMs.toLong())
        }
    }

    private suspend fun sendOne(c: BurnConfig, prefix: String, n: Int, warmup: Boolean) {
        var attempt = 0
        while (true) {
            val model = pickModel(c, n)
            lastModel = model
            val suffix = suffixFor(n)
            val payload = when (c.protocol) {
                ApiProtocol.OPENAI -> buildOpenAiPayload(c, model, prefix, suffix)
                ApiProtocol.ANTHROPIC -> buildAnthropicPayload(c, model, prefix, suffix)
            }

            val builder = Request.Builder()
                .url(resolveUrl(c))
                .header("Content-Type", "application/json")
                .header("User-Agent", "CacheBurn/1.0 (Android)")
            val pool = c.keyPool()
            val key = if (pool.isEmpty()) "" else pool[((n - 1).toLong() % pool.size).toInt()]
            when (c.protocol) {
                ApiProtocol.OPENAI -> builder.header("Authorization", "Bearer $key")
                ApiProtocol.ANTHROPIC -> {
                    builder.header("x-api-key", key)
                    builder.header("anthropic-version", "2023-06-01")
                }
            }

            val call = http.newCall(builder.post(payload.toRequestBody(JSON_MEDIA)).build())
            activeCalls[call] = true
            inFlightCount.incrementAndGet()
            var retry = false
            var retryWaitMs = -1L
            var retryReason = ""
            try {
                call.execute().use { resp ->
                    if (resp.isSuccessful) {
                        if (c.stream) {
                            val u = readStream(resp, c.protocol)
                            if (u.prompt == 0L && u.completion == 0L) {
                                logThrottled(LogLevel.WARN, "流式响应未解析到 usage（可在设置里关闭流式输出）")
                            }
                            handleUsage(u, n, warmup, model)
                        } else {
                            val raw = resp.body?.string().orEmpty()
                            handleSuccess(c, raw, n, warmup, model)
                        }
                    } else {
                        val raw = resp.body?.string().orEmpty()
                        val code = resp.code
                        val transient = code == 408 || code == 429 || code in 500..599
                        if (code == 400 && c.stream && streamUsageSupported && raw.contains("stream_options")) {
                            streamUsageSupported = false
                            retry = true
                            retryReason = "上游不支持 stream_options，已自动关闭 include_usage 重试"
                        } else if (transient && attempt < c.maxRetries) {
                            retry = true
                            retryReason = "HTTP $code"
                            retryWaitMs = parseRetryAfterMs(resp.header("Retry-After"))
                        } else {
                            errCount.incrementAndGet()
                            logThrottled(LogLevel.ERR, "HTTP $code · ${composeError(raw)}")
                        }
                    }
                }
            } catch (e: IOException) {
                if (call.isCanceled()) return
                if (attempt < c.maxRetries) {
                    retry = true
                    retryReason = e.javaClass.simpleName
                } else {
                    throw e
                }
            } finally {
                activeCalls.remove(call)
                inFlightCount.decrementAndGet()
                lastActivityAt.set(SystemClock.elapsedRealtime())
            }

            if (!retry) return
            attempt++
            val wait = if (retryWaitMs >= 0L) {
                retryWaitMs.coerceAtMost(30_000L)
            } else {
                (700L shl (attempt - 1)).coerceAtMost(10_000L)
            }
            logThrottled(LogLevel.WARN, "$retryReason · ${wait}ms 后重试 ($attempt/${c.maxRetries})")
            delay(wait)
        }
    }

    private fun handleSuccess(c: BurnConfig, raw: String, n: Int, warmup: Boolean, model: String) {
        handleUsage(parseUsage(raw, c.protocol), n, warmup, model)
    }

    private fun handleUsage(u: Usage, n: Int, warmup: Boolean, model: String) {
        okCount.incrementAndGet()
        promptTokens.addAndGet(u.prompt)
        cachedTokens.addAndGet(u.cached)
        cacheWriteTokens.addAndGet(u.cacheWrite)
        completionTokens.addAndGet(u.completion)

        val rate = if (u.prompt > 0L) {
            (u.cached.toFloat() / u.prompt.toFloat()).coerceIn(0f, 1f)
        } else 0f
        pushSample(rate)

        if (warmup) {
            log(
                LogLevel.OK,
                "预热完成 · $model · in ${u.prompt} tok · cache ${u.cached} tok · write ${u.cacheWrite} tok"
            )
        } else if (n <= 3 || n % 25 == 0) {
            log(
                LogLevel.OK,
                "#$n · cache ${(rate * 100).toInt()}% · in ${u.prompt} · out ${u.completion}"
            )
        }
    }

    private fun parseRetryAfterMs(header: String?): Long {
        if (header.isNullOrBlank()) return -1L
        val secs = header.trim().toLongOrNull() ?: return -1L
        return (secs * 1000L).coerceAtLeast(0L)
    }

    /** 读取 SSE 流，累积 usage（流式下 usage 可能分散在多个事件里）。 */
    private fun readStream(resp: Response, protocol: ApiProtocol): Usage {
        var prompt = 0L
        var cached = 0L
        var cacheWrite = 0L
        var completion = 0L
        val source = resp.body?.source() ?: return Usage(0, 0, 0, 0)
        while (true) {
            val line = source.readUtf8Line() ?: break
            if (!line.startsWith("data:")) continue
            val data = line.removePrefix("data:").trim()
            if (data.isEmpty()) continue
            if (data == "[DONE]") break
            val obj = try {
                JSONObject(data)
            } catch (_: Exception) {
                continue
            }
            if (protocol == ApiProtocol.ANTHROPIC && obj.optString("type") == "message_stop") break
            if (protocol == ApiProtocol.ANTHROPIC) {
                val u1 = obj.optJSONObject("message")?.optJSONObject("usage")
                if (u1 != null) {
                    val input = u1.optLong("input_tokens", 0)
                    val read = u1.optLong("cache_read_input_tokens", 0)
                    val write = u1.optLong("cache_creation_input_tokens", 0)
                    if (input + read + write > 0L) {
                        prompt = input + read + write
                        cached = read
                        cacheWrite = write
                    }
                    val out = u1.optLong("output_tokens", 0)
                    if (out > 0L) completion = out
                }
                val u2 = obj.optJSONObject("usage")
                if (u2 != null) {
                    val out = u2.optLong("output_tokens", 0)
                    if (out > completion) completion = out
                    val input = u2.optLong("input_tokens", 0)
                    val read = u2.optLong("cache_read_input_tokens", 0)
                    val write = u2.optLong("cache_creation_input_tokens", 0)
                    if (input + read + write > 0L) {
                        prompt = input + read + write
                        cached = read
                        cacheWrite = write
                    }
                }
            } else {
                val u = obj.optJSONObject("usage") ?: continue
                val p = u.optLong("prompt_tokens", 0)
                val comp = u.optLong("completion_tokens", 0)
                if (p > 0L) {
                    prompt = p
                    val d = u.optJSONObject("prompt_tokens_details")
                    var hit = d?.optLong("cached_tokens", 0) ?: 0L
                    if (hit == 0L) hit = u.optLong("prompt_cache_hit_tokens", 0)
                    if (hit == 0L) hit = u.optLong("cache_read_input_tokens", 0)
                    if (hit == 0L) hit = u.optLong("cached_tokens", 0)
                    cached = hit
                }
                if (comp > 0L) completion = comp
            }
        }
        return Usage(prompt, cached, cacheWrite, completion)
    }

    /** 暂停期间定期补发一条请求，维持上游 prefix cache 不过期。 */
    private suspend fun maybeKeepWarm(c: BurnConfig, prefix: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastActivityAt.get() < WARM_INTERVAL_MS) return
        if (!warmGuard.compareAndSet(false, true)) return
        try {
            if (_state.value != EngineState.PAUSED) return
            val n = seq.incrementAndGet()
            sendOne(c, prefix, n, warmup = false)
            log(LogLevel.INFO, "保温请求 #$n 已发送（维持前缀缓存）")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 保温失败不计数，等下一个周期
        } finally {
            lastActivityAt.set(SystemClock.elapsedRealtime())
            warmGuard.set(false)
        }
    }

    // ------------------------------------------------------------------ payloads

    private fun buildOpenAiPayload(c: BurnConfig, model: String, prefix: String, suffix: String): String {
        val root = JSONObject()
        root.put("model", model)
        root.put("max_tokens", c.maxTokens)
        if (c.stream) {
            root.put("stream", true)
            if (streamUsageSupported) {
                val opts = JSONObject()
                opts.put("include_usage", true)
                root.put("stream_options", opts)
            }
        } else {
            root.put("stream", false)
        }

        val messages = JSONArray()
        val sys = JSONObject()
        sys.put("role", "system")
        if (c.injectCacheControl) {
            val parts = JSONArray()
            val part = JSONObject()
            part.put("type", "text")
            part.put("text", prefix)
            val cc = JSONObject()
            cc.put("type", "ephemeral")
            part.put("cache_control", cc)
            parts.put(part)
            sys.put("content", parts)
        } else {
            sys.put("content", prefix)
        }
        messages.put(sys)

        val user = JSONObject()
        user.put("role", "user")
        user.put("content", suffix)
        messages.put(user)

        root.put("messages", messages)
        return root.toString()
    }

    private fun buildAnthropicPayload(c: BurnConfig, model: String, prefix: String, suffix: String): String {
        val root = JSONObject()
        root.put("model", model)
        root.put("max_tokens", c.maxTokens)
        if (c.stream) root.put("stream", true)

        if (c.injectCacheControl) {
            // Anthropic 原生 prompt caching：把固定前缀标成 ephemeral 缓存块
            val sysArr = JSONArray()
            val block = JSONObject()
            block.put("type", "text")
            block.put("text", prefix)
            val cc = JSONObject()
            cc.put("type", "ephemeral")
            block.put("cache_control", cc)
            sysArr.put(block)
            root.put("system", sysArr)
        } else {
            root.put("system", prefix)
        }

        val messages = JSONArray()
        val user = JSONObject()
        user.put("role", "user")
        user.put("content", suffix)
        messages.put(user)
        root.put("messages", messages)
        return root.toString()
    }

    private fun resolveUrl(c: BurnConfig): String {
        val base = c.baseUrl.trim().trimEnd('/')
        return when (c.protocol) {
            ApiProtocol.OPENAI -> when {
                base.endsWith("/chat/completions") -> base
                base.endsWith("/v1") -> "$base/chat/completions"
                else -> "$base/v1/chat/completions"
            }
            ApiProtocol.ANTHROPIC -> when {
                base.endsWith("/messages") -> base
                base.endsWith("/v1") -> "$base/messages"
                else -> "$base/v1/messages"
            }
        }
    }

    private fun pickModel(c: BurnConfig, n: Int): String {
        if (c.models.isEmpty()) return ""
        return if (c.rotateModels) c.models[(n - 1) % c.models.size] else c.models[0]
    }

    /** 请求尾部（每次变化，位于缓存前缀之后）：只让模型回一个 OK —— 输入大、输出小，快且便宜。 */
    private fun suffixFor(n: Int): String {
        return "Cycle #$n · nonce ${nonce(6)} · Reply with the single word: OK"
    }

    private fun nonce(len: Int): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val sb = StringBuilder(len)
        repeat(len) { sb.append(alphabet[Random.nextInt(alphabet.length)]) }
        return sb.toString()
    }

    // ------------------------------------------------------------------ usage parsing

    private data class Usage(
        val prompt: Long,
        val cached: Long,
        val cacheWrite: Long,
        val completion: Long,
    )

    private fun parseUsage(raw: String, protocol: ApiProtocol): Usage {
        val root = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return Usage(0, 0, 0, 0)
        }
        val u = root.optJSONObject("usage") ?: return Usage(0, 0, 0, 0)

        if (protocol == ApiProtocol.ANTHROPIC && u.has("input_tokens")) {
            val input = u.optLong("input_tokens", 0)
            val read = u.optLong("cache_read_input_tokens", 0)
            val write = u.optLong("cache_creation_input_tokens", 0)
            val out = u.optLong("output_tokens", 0)
            return Usage(input + read + write, read, write, out)
        }

        // OpenAI 兼容：prompt_tokens / prompt_tokens_details.cached_tokens
        // 兼容 DeepSeek（prompt_cache_hit_tokens）、部分中转站（cached_tokens / cache_read_input_tokens）
        val prompt = u.optLong("prompt_tokens", u.optLong("input_tokens", 0))
        val completion = u.optLong("completion_tokens", u.optLong("output_tokens", 0))
        val details = u.optJSONObject("prompt_tokens_details") ?: u.optJSONObject("input_tokens_details")
        var cached = details?.optLong("cached_tokens", 0) ?: 0L
        if (cached == 0L) cached = details?.optLong("cache_read_input_tokens", 0) ?: 0L
        if (cached == 0L) cached = u.optLong("prompt_cache_hit_tokens", 0)
        if (cached == 0L) cached = u.optLong("cache_read_input_tokens", 0)
        if (cached == 0L) cached = u.optLong("cached_tokens", 0)
        val write = u.optLong("cache_creation_input_tokens", 0)
        return Usage(prompt, cached, write, completion)
    }

    private fun composeError(raw: String): String {
        val flat = raw.replace("\n", " ").trim().take(260)
        return try {
            val j = JSONObject(raw)
            val err = j.optJSONObject("error")
            val msg = err?.optString("message") ?: j.optString("message", "")
            if (msg.isNotEmpty()) msg.take(200) else flat
        } catch (_: Exception) {
            flat
        }
    }

    // ------------------------------------------------------------------ publishing

    private fun publish() {
        val started = startAt.get()
        val elapsed = if (started > 0L) maxOf(0L, SystemClock.elapsedRealtime() - started) else 0L
        _stats.value = BurnStats(
            ok = okCount.get(),
            err = errCount.get(),
            promptTokens = promptTokens.get(),
            cachedTokens = cachedTokens.get(),
            cacheWriteTokens = cacheWriteTokens.get(),
            completionTokens = completionTokens.get(),
            elapsedMs = elapsed,
            currentModel = lastModel,
            inFlight = inFlightCount.get(),
        )
    }

    private fun pushSample(rate: Float) {
        synchronized(sampleLock) {
            val cur = _samples.value
            _samples.value = if (cur.size >= 80) cur.drop(1) + rate else cur + rate
        }
    }

    private fun log(level: LogLevel, text: String) {
        val line = LogLine(LocalTime.now().format(timeFmt), level, text)
        synchronized(logLock) {
            _logs.value = (_logs.value + line).takeLast(120)
        }
    }

    private fun logThrottled(level: LogLevel, text: String) {
        val now = SystemClock.elapsedRealtime()
        val pass = synchronized(logLock) {
            if (now - lastErrorLogAt < 800L) {
                false
            } else {
                lastErrorLogAt = now
                true
            }
        }
        if (pass) log(level, text)
    }

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
}
