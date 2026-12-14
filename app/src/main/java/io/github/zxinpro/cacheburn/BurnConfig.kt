package io.github.zxinpro.cacheburn

import android.content.Context

enum class ApiProtocol { OPENAI, ANTHROPIC }

data class BurnConfig(
    val protocol: ApiProtocol = ApiProtocol.OPENAI,
    val baseUrl: String = "https://api.openai.com/v1",
    val apiKey: String = "",
    val models: List<String> = listOf("gpt-4o-mini"),
    /** 固定前缀的字符数（中英混合，约 0.62 token / 字符）。 */
    val prefixChars: Int = 12000,
    val maxTokens: Int = 32,
    val concurrency: Int = 2,
    val intervalMs: Int = 250,
    /** 0 = 无限。 */
    val maxRequests: Int = 0,
    /** 408 / 429 / 5xx / 网络错误时的自动重试次数。 */
    val maxRetries: Int = 2,
    /** 总 token（输入 + 输出）达到此值自动停火；0 = 不限。 */
    val stopAfterTokens: Long = 0L,
    /** 估算费用达到此值（USD）自动停火；0 = 不限。 */
    val stopAfterCostUsd: Float = 0f,
    /** 计费单价（USD / 1M token），仅用于本地估算。默认取 gpt-4o-mini 的价格。 */
    val priceInput: Float = 0.15f,
    val priceCacheHit: Float = 0.075f,
    val priceOutput: Float = 0.60f,
    /** OpenAI 兼容协议下，是否在 system 块里注入 Anthropic 风格 cache_control。 */
    val injectCacheControl: Boolean = false,
    /** 多模型时是否按请求轮换模型。 */
    val rotateModels: Boolean = true,
    /** 是否启动前台服务保活（App 切到后台后继续空转）。 */
    val keepAlive: Boolean = true,
)

/** 本次运行估算花费（USD）：未命中输入按全价、命中输入按缓存价、输出按输出价。 */
fun estimateCostUsd(prompt: Long, cached: Long, completion: Long, c: BurnConfig): Double {
    val hit = cached.coerceIn(0L, prompt.coerceAtLeast(0L)).toDouble()
    val miss = (prompt - hit).coerceAtLeast(0.0)
    return (miss * c.priceInput + hit * c.priceCacheHit + completion * c.priceOutput) / 1_000_000.0
}

/** 如果所有输入都按未命中计费时的花费（用于算「省了多少」）。 */
fun estimateFullCostUsd(prompt: Long, completion: Long, c: BurnConfig): Double =
    (prompt * c.priceInput.toDouble() + completion * c.priceOutput.toDouble()) / 1_000_000.0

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
        return BurnConfig(
            protocol = protocol,
            baseUrl = p.getString("baseUrl", d.baseUrl) ?: d.baseUrl,
            apiKey = p.getString("apiKey", d.apiKey) ?: d.apiKey,
            models = models,
            prefixChars = p.getInt("prefixChars", d.prefixChars),
            maxTokens = p.getInt("maxTokens", d.maxTokens),
            concurrency = p.getInt("concurrency", d.concurrency),
            intervalMs = p.getInt("intervalMs", d.intervalMs),
            maxRequests = p.getInt("maxRequests", d.maxRequests),
            maxRetries = p.getInt("maxRetries", d.maxRetries),
            stopAfterTokens = p.getLong("stopAfterTokens", d.stopAfterTokens),
            stopAfterCostUsd = p.getFloat("stopAfterCostUsd", d.stopAfterCostUsd),
            priceInput = p.getFloat("priceInput", d.priceInput),
            priceCacheHit = p.getFloat("priceCacheHit", d.priceCacheHit),
            priceOutput = p.getFloat("priceOutput", d.priceOutput),
            injectCacheControl = p.getBoolean("injectCacheControl", d.injectCacheControl),
            rotateModels = p.getBoolean("rotateModels", d.rotateModels),
            keepAlive = p.getBoolean("keepAlive", d.keepAlive),
        )
    }

    fun save(ctx: Context, c: BurnConfig) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("protocol", c.protocol.name)
            .putString("baseUrl", c.baseUrl)
            .putString("apiKey", c.apiKey)
            .putString("models", c.models.joinToString(","))
            .putInt("prefixChars", c.prefixChars)
            .putInt("maxTokens", c.maxTokens)
            .putInt("concurrency", c.concurrency)
            .putInt("intervalMs", c.intervalMs)
            .putInt("maxRequests", c.maxRequests)
            .putInt("maxRetries", c.maxRetries)
            .putLong("stopAfterTokens", c.stopAfterTokens)
            .putFloat("stopAfterCostUsd", c.stopAfterCostUsd)
            .putFloat("priceInput", c.priceInput)
            .putFloat("priceCacheHit", c.priceCacheHit)
            .putFloat("priceOutput", c.priceOutput)
            .putBoolean("injectCacheControl", c.injectCacheControl)
            .putBoolean("rotateModels", c.rotateModels)
            .putBoolean("keepAlive", c.keepAlive)
            .apply()
    }
}
