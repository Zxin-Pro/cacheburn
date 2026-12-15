package io.github.zxinpro.cacheburn

import android.content.Context

enum class ApiProtocol { OPENAI, ANTHROPIC }

data class BurnConfig(
    val protocol: ApiProtocol = ApiProtocol.OPENAI,
    val baseUrl: String = "https://api.openai.com/v1",
    val apiKey: String = "",
    /** 多 Key 池（可选）：请求按轮次在池内轮询取 Key，用来摊薄单个 Key 的限流。 */
    val extraKeys: List<String> = emptyList(),
    val models: List<String> = listOf("gpt-4o-mini"),
    /** 固定前缀的字符数（中英混合，约 0.62 token / 字符）。默认 16000 ≈ 1 万 token 输入。 */
    val prefixChars: Int = 16000,
    /** 每次输出上限。默认 16：只让模型回一个 OK —— 输入大、输出小，快且便宜。 */
    val maxTokens: Int = 16,
    /** SSE 流式输出（stream: true）；关闭则使用普通一次性响应。 */
    val stream: Boolean = true,
    /** 并发请求数。默认 8：配合极小输出与 ~1 万 token 前缀，一分钟可吃下百万 token。 */
    val concurrency: Int = 8,
    /** 每个 worker 两次请求之间的间隔（毫秒）。默认 0：跑完就立刻发下一条。 */
    val intervalMs: Int = 0,
    /** 0 = 无限。 */
    val maxRequests: Int = 0,
    /** 408 / 429 / 5xx / 网络错误时的自动重试次数。 */
    val maxRetries: Int = 2,
    /** 总 token（输入 + 输出）达到此值自动停火；0 = 不限。 */
    val stopAfterTokens: Long = 0L,
    /** 运行达到此分钟数自动停火；0 = 不限。 */
    val stopAfterMinutes: Int = 0,
    /** OpenAI 兼容协议下，是否在 system 块里注入 Anthropic 风格 cache_control。 */
    val injectCacheControl: Boolean = false,
    /** 多模型时是否按请求轮换模型。 */
    val rotateModels: Boolean = true,
    /** 是否启动前台服务保活（App 切到后台后继续空转）。 */
    val keepAlive: Boolean = true,
    /** 暂停期间每 4 分钟自动补发一条请求，维持上游前缀缓存不过期。 */
    val keepWarm: Boolean = true,
    /** 运行期间保持屏幕常亮。 */
    val keepScreenOn: Boolean = true,
) {
    /** 全部可用 Key：主 Key 在前，其余来自多 Key 池。 */
    fun keyPool(): List<String> =
        (listOf(apiKey.trim()) + extraKeys.map { it.trim() }).filter { it.isNotEmpty() }
}

object ConfigStore {
    private const val PREF = "cacheburn_prefs"

    fun load(ctx: Context): BurnConfig {
        val p = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val d = BurnConfig()
        val protocol = runCatching {
            ApiProtocol.valueOf(p.getString("protocol", d.protocol.name) ?: d.protocol.name)
        }.getOrDefault(d.protocol)
        val models = (p.getString("models", d.models.joinToString(",")) ?: "")
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { d.models }
        var maxTokens = p.getInt("maxTokens", d.maxTokens)
        var prefixChars = p.getInt("prefixChars", d.prefixChars)
        var concurrency = p.getInt("concurrency", d.concurrency)
        var intervalMs = p.getInt("intervalMs", d.intervalMs)
        val schema = p.getInt("schema", 1)
        if (schema < 3) {
            // 旧版默认（长输出 / 慢速）一次性迁移为新默认：输入大、输出小、吃得快
            if (maxTokens >= 128) maxTokens = d.maxTokens
            if (prefixChars == 12000) prefixChars = d.prefixChars
            if (concurrency == 2) concurrency = d.concurrency
            if (intervalMs == 250) intervalMs = d.intervalMs
        }
        if (schema < 4) {
            // v2.0.3 的默认（4 并发 / 100ms 间隔）迁到「尽量快」：8 并发、0 间隔
            if (concurrency == 4) concurrency = d.concurrency
            if (intervalMs == 100) intervalMs = d.intervalMs
        }
        val extraKeys = (p.getString("extraKeys", "") ?: "")
            .split(",", "，", "\n", " ")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return BurnConfig(
            protocol = protocol,
            baseUrl = p.getString("baseUrl", d.baseUrl) ?: d.baseUrl,
            apiKey = p.getString("apiKey", d.apiKey) ?: d.apiKey,
            extraKeys = extraKeys,
            models = models,
            prefixChars = prefixChars,
            maxTokens = maxTokens,
            stream = p.getBoolean("stream", d.stream),
            concurrency = concurrency,
            intervalMs = intervalMs,
            maxRequests = p.getInt("maxRequests", d.maxRequests),
            maxRetries = p.getInt("maxRetries", d.maxRetries),
            stopAfterTokens = p.getLong("stopAfterTokens", d.stopAfterTokens),
            stopAfterMinutes = p.getInt("stopAfterMinutes", d.stopAfterMinutes),
            injectCacheControl = p.getBoolean("injectCacheControl", d.injectCacheControl),
            rotateModels = p.getBoolean("rotateModels", d.rotateModels),
            keepAlive = p.getBoolean("keepAlive", d.keepAlive),
            keepWarm = p.getBoolean("keepWarm", d.keepWarm),
            keepScreenOn = p.getBoolean("keepScreenOn", d.keepScreenOn),
        )
    }

    fun save(ctx: Context, c: BurnConfig) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("protocol", c.protocol.name)
            .putString("baseUrl", c.baseUrl)
            .putString("apiKey", c.apiKey)
            .putString("extraKeys", c.extraKeys.joinToString("\n"))
            .putString("models", c.models.joinToString(","))
            .putInt("prefixChars", c.prefixChars)
            .putInt("maxTokens", c.maxTokens)
            .putBoolean("stream", c.stream)
            .putInt("concurrency", c.concurrency)
            .putInt("intervalMs", c.intervalMs)
            .putInt("maxRequests", c.maxRequests)
            .putInt("maxRetries", c.maxRetries)
            .putLong("stopAfterTokens", c.stopAfterTokens)
            .putInt("stopAfterMinutes", c.stopAfterMinutes)
            .putBoolean("injectCacheControl", c.injectCacheControl)
            .putBoolean("rotateModels", c.rotateModels)
            .putBoolean("keepAlive", c.keepAlive)
            .putBoolean("keepWarm", c.keepWarm)
            .putBoolean("keepScreenOn", c.keepScreenOn)
            .putInt("schema", 4)
            .apply()
    }
}
