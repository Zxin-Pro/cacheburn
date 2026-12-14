package io.github.zxinpro.cacheburn

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * 生成「逐字节完全固定」的长前缀。
 *
 * 高缓存命中率的本质：前缀永远不变、只有最后一个 user 气泡变化。
 * 本类的输出对同一 targetChars 永远相同（确定性哈希、无随机源），
 * 所以 App 重启后仍然能命中上游可能残留的 prefix cache。
 */
object PrefixFactory {

    private val cache = ConcurrentHashMap<Int, String>()

    fun build(chars: Int): String {
        val size = chars.coerceIn(1000, 200_000)
        return cache.getOrPut(size) { generate(size) }
    }

    /** 粗略 token 估算：中英混合约 0.62 token / 字符。 */
    fun estimateTokens(text: String): Int = (text.length * 0.62f).toInt()

    private fun generate(target: Int): String {
        val sb = StringBuilder(target + 2048)
        sb.append(HEADER)
        var i = 0
        while (sb.length < target) {
            i++
            sb.append(block(i))
        }
        return sb.toString()
    }

    private const val HEADER =
        "[CACHEBURN FIXED ARCHIVE — IMMUTABLE PREFIX]\n" +
            "本段是固定上下文：每一次请求都逐字一致，只用于占据一个可被前缀缓存命中的稳定位置。\n" +
            "The archive below is a deterministic, read-only ledger. Do not modify, reorder or truncate it.\n" +
            "Each request appends a tiny changing question after this prefix; the prefix itself never changes.\n" +
            "------------------------------------------------------------\n"

    private fun block(i: Int): String {
        val h = i.toLong() * 0x9E3779B1L + 0x7F4A7C15L
        val hex1 = String.format(Locale.US, "%08X", (h and 0xFFFFFFFFL))
        val hex2 = String.format(Locale.US, "%08X", ((h shr 13) and 0xFFFFFFFFL))
        val hex3 = String.format(Locale.US, "%04X", ((h shr 29) and 0xFFFFL))
        val f1 = 0.5f + ((h shr 7) and 0x3FFL).toFloat() / 1000f
        val f2 = ((h shr 17) and 0x7FFL).toFloat() / 500f
        val tag = String.format(Locale.US, "%04d", i % 10000)
        return "▍SEGMENT $tag · $hex1\n" +
            "  第 $i 段缓存归档：光栅 $hex1，相位 " + String.format(Locale.US, "%.3f", f1) +
            "，缓存行 $hex2，校验 $hex3。请保持此段逐字不变。\n" +
            "  ledger $hex2 · span " + String.format(Locale.US, "%.2f", f2) +
            " Hz · drift " + String.format(Locale.US, "%.3f", f2 - f1) +
            " · vector " + String.format(Locale.US, "%.3f", f1 * 0.7071f) +
            ", " + String.format(Locale.US, "%.3f", f2 * 0.3183f) +
            " · sealed " + (i % 3 == 0) + "\n"
    }
}
