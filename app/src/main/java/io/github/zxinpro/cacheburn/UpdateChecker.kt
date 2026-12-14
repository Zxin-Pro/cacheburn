package io.github.zxinpro.cacheburn

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 检查 GitHub Releases 是否有新版本。 */
object UpdateChecker {

    private const val REPO = "Zxin-Pro/cacheburn"
    private const val LATEST_URL = "https://api.github.com/repos/$REPO/releases/latest"

    data class UpdateInfo(
        val hasUpdate: Boolean,
        val currentVersion: String,
        val latestTag: String,
        val htmlUrl: String,
        val apkUrl: String,
        val message: String,
    )

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun check(currentVersion: String): UpdateInfo = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(LATEST_URL)
                .header("User-Agent", "CacheBurn/$currentVersion (Android)")
                .header("Accept", "application/vnd.github+json")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext UpdateInfo(
                        false, currentVersion, "", "", "",
                        "检查失败：HTTP ${resp.code}"
                    )
                }
                val j = JSONObject(raw)
                val tag = j.optString("tag_name", "")
                val url = j.optString("html_url", "")
                var apk = ""
                val assets = j.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val n = a.optString("name", "")
                        if (n.endsWith(".apk")) {
                            apk = a.optString("browser_download_url", "")
                            break
                        }
                    }
                }
                val newer = compareVersion(tag, currentVersion) > 0
                val msg = if (newer) "发现新版本 $tag" else "已是最新版本 v$currentVersion"
                UpdateInfo(newer, currentVersion, tag, url, apk, msg)
            }
        } catch (e: Exception) {
            UpdateInfo(
                false, currentVersion, "", "", "",
                "检查失败：${e.javaClass.simpleName}: ${e.message ?: ""}"
            )
        }
    }

    /** 返回 >0 表示 a 比 b 新。只比较数字段，忽略前缀 v。 */
    fun compareVersion(a: String, b: String): Int {
        val pa = parse(a)
        val pb = parse(b)
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return if (x > y) 1 else -1
        }
        return 0
    }

    private fun parse(v: String): List<Int> {
        val clean = v.trim().removePrefix("v").removePrefix("V")
        return clean.split('.', '-', '+')
            .map { part -> part.takeWhile { it.isDigit() } }
            .map { it.toIntOrNull() ?: 0 }
    }
}
