# CacheBurn · 缓存焚烧炉

[![Android Build](https://github.com/Zxin-Pro/cacheburn/actions/workflows/android.yml/badge.svg)](https://github.com/Zxin-Pro/cacheburn/actions/workflows/android.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-3CF2C8.svg)](LICENSE)

> 一个 Android 上的「空转 Token 焚烧炉」：**把 prompt cache 命中率拉满**，让固定前缀反复命中缓存，只消耗最便宜的缓存 token。
>
> An Android idle token furnace that keeps the **prompt-cache hit rate** at maximum by sending an identical long prefix with a tiny changing tail on every request.

**通用**：支持任意 OpenAI 兼容端点（`/v1/chat/completions`）以及 Anthropic Messages 端点（`/v1/messages`），不绑定任何中转站。API Key 只保存在本机。

📦 **下载 APK**：[Releases · v2.0.4](https://github.com/Zxin-Pro/cacheburn/releases/latest)（`app-debug.apk`，约 11 MB，minSdk 26 / Android 8.0+）

---

## 它做什么

- 一直循环发聊天请求，**固定一段超长前缀**（默认 16000 字符 ≈ 1 万 token，最高 32000 字符，逐字节固定、无随机源），只有最后一句 user 消息带「轮次 + nonce」在变；
- **吃 token 快**：输入大（~1 万 token）、输出小（`max_tokens 16`，只回一个 `OK`）、默认 8 并发 + 0ms 间隔（最高 64 并发）→ 缓存命中下每分钟可吃上百万 token；设置里还有「标准 / 高速 / 极速」一键预设
- **多 Key 池**：可填多个 API Key，按请求轮询使用，摊薄单个 Key 的限流，跑高并发时不容易撞 429；
- **连接复用**：OkHttp 连接池放到 64+，高并发时不会反复握手拖慢速度；
- 上游的 prefix cache 只需为第一条请求付一次 `cache_creation`，之后几乎全部 `cache_read` 命中；
- 实时大仪表盘显示 **缓存命中率 %** + 近 80 次缓存率曲线 + 请求数 / 速度 / 用时 / 成功率；
- 可暂停、继续、停止、限制请求数；支持并发、模型轮换、后台前台服务保活；
- 双协议：OpenAI 兼容（自动前缀缓存，可选注入 `cache_control`）与 Anthropic Messages（原生 `cache_control: ephemeral`）；
- **流式输出**：`stream: true` + `stream_options.include_usage`，逐块读取 SSE 并解析最终 usage（上游不支持 `stream_options` 会自动回退）；
- **自动拉取模型**：设置页一键 `GET /models`，拉到的模型以 chips 列出，点一下加入 / 移出模型列表；
- **快速预设**：OpenAI / Anthropic / DeepSeek / OpenRouter / Gemini / Ollama 六个服务商一键填好 Base URL 与默认模型；
- **测试连接**：设置页一键发一条 16 token 的最小请求，直接告诉你延迟、模型回复或报错原因；
- **自动重试**：408 / 429 / 5xx / 网络异常指数退避重试（支持 `Retry-After`）；
- **自动停火**：请求数、Token 总数、时长（分钟）三种上限，到点自动停，防跑飞；
- **暂停保温**：暂停时每 4 分钟补发一条请求，维持上游前缀缓存不过期；
- **通知栏实时状态 + 一键停止**：前台服务通知显示缓存率 / 请求数 / token，并可点「停止」；
- **检查更新**：设置页查询 GitHub Releases 最新版本并跳转下载；
- 界面全中文；**日志一键复制**；运行时常亮可关；首次打开的三步上手引导；
- 点「开始空转」时如果还没填 Key，会直接跳到设置页并提示。

### 为什么缓存率能这么高

| 设计 | 作用 |
| --- | --- |
| 固定前缀由 `PrefixFactory` 确定性生成 | App 重启后前缀仍然一致，上游缓存不失效 |
| 变化的只有末尾几十字符 | 命中部分占 prompt 的 99%+ |
| 启动先发 1 条「预热」请求 | 先写入缓存（cache creation），并发 worker 才开跑 |
| 支持 `cache_control: {"type":"ephemeral"}` | Anthropic / 兼容中转站显式标记可缓存块 |
| 解析多种 usage 字段 | `prompt_tokens_details.cached_tokens`、`prompt_cache_hit_tokens`、`cache_read_input_tokens` 等都能统计 |

> 缓存命中率取决于上游是否开启 prompt caching，以及缓存 TTL（通常 5 分钟）。只要并发和间隔合理，命中率通常可以在 90% 以上。

---

## 界面

<img src="docs/preview.jpg" alt="CacheBurn 运行台界面预览" width="330" />

- **运行台**：薄荷绿大圆环缓存率仪表、六格数据卡（requests / success / input tokens / output tokens / throughput / request rate）、最近 80 次缓存率 sparkline、控制按钮、实时日志。
- **配置页**：协议切换（OpenAI 兼容 / Anthropic）、Base URL、API Key（可显隐）、模型列表（逗号分隔轮换）、前缀长度 / max_tokens / 并发 / 间隔 / 请求上限滑块与输入框、三个开关（cache_control、模型轮换、后台保活）。
- 深色科技风配色：墨黑底 `#05090D` + 薄荷 `#3CF2C8` + 琥珀 `#FFB454`。

---

## 使用

1. 从 [Releases](../../releases) 下载 APK（README 顶部的 Actions 徽章里也能拿到构建产物）。
2. 打开 App → 右上角齿轮 → 点一个**服务商预设**（或手填 `Base URL`），填 `API Key`，按需调整前缀长度（默认 12000 字符 ≈ 7.4k token）和并发（默认 2）。
3. 点「**测试连接**」确认可用（显示 ✓ 延迟与模型回复），再点「保存配置」→ 回主页点「开始空转」。
4. 第一条请求会显示 cache miss（建立缓存），之后命中率会迅速爬升并稳定在 90%+。

### 参数说明

| 参数 | 默认 | 说明 |
| --- | --- | --- |
| 协议 | OpenAI 兼容 | 也可选 Anthropic Messages |
| Base URL | `https://api.openai.com/v1` | 会自动补全 `/chat/completions` 或 `/v1/messages` |
| 模型 | `gpt-4o-mini` | 逗号分隔可填多个；打开「多模型轮换」后按请求轮流 |
| 固定前缀长度 | 16000 字符（≈ 1 万 token） | 越大每次吃的输入 token 越多，范围 2000–32000 |
| max_tokens | 16 | 每次输出上限（1–32000）。默认 16：提示词让模型只回一个 `OK` —— **输入大（前缀 ~1 万 token）、输出小（1–2 token）**，快且便宜 |
| 并发请求 | 8（上限 64） | 配合极小输出与 ~1 万 token 前缀；并发越高吃得越快，撞 429 就加多 Key 池 |
| 请求间隔 | 0 ms | 0–2000 ms，默认 0 = 上一条返回立刻发下一条 |
| 多 Key 池 | 空 | 可选，每行一个 Key，按请求轮询使用（摊薄单 Key 限流） |
| 一键预设 | — | 标准 16000 字符·8 并发·0ms ／ 高速 24000·24 ／ 极速 32000·64（均 0ms） |
| 请求上限 | 无限 | 留空 = 一直烧 |
| Token 上限 | 无限 | 输入 + 输出总 token 达到后自动停火 |
| 时长上限 | 无限 | 运行达到指定分钟后自动停火 |
| 失败自动重试 | 2 次 | 408 / 429 / 5xx / 网络异常，指数退避（0–5） |
| cache_control 注入 | 关 | OpenAI 官方请保持关闭；支持 Anthropic 风格缓存的中转站可开启；Anthropic 协议会用到它 |
| 多模型轮换 | 开 | 多模型各自命中各自的缓存前缀 |
| 后台保活 | 开 | 前台服务 + 常驻通知，切后台继续空转（Android 13+ 首次会申请通知权限） |
| 流式输出（SSE） | 开 | `stream: true` + `include_usage`；解码流式 usage，不支持时自动回退 |
| 暂停保温 | 开 | 暂停期间每 4 分钟补发 1 条，维持上游前缀缓存不过期 |
| 运行时常亮 | 开 | 空转期间保持屏幕常亮 |

> 小贴士：**先开关并发 → 看预热完成后的第一条日志**。如果你看到 `预热完成 · in 7420 tok · cache 0 tok · write 7420 tok`，紧接着的请求 `cache 7360 tok`，就说明前缀缓存生效了。

---

## 构建

### GitHub Actions（推荐）

推送到 `main` 或打 `v*` 标签即自动构建：

- `main` / PR：产物上传为 Actions Artifact（`cacheburn-debug-apk`）；
- 打 tag（如 `v1.0.0`）：自动创建 GitHub Release 并附上 APK。

本地构建需要 JDK 17 与 Android SDK 35：

```bash
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

### 项目结构

```
app/src/main/java/io/github/zxinpro/cacheburn/
├── MainActivity.kt        # 入口，edge-to-edge 深色状态栏
├── BurnConfig.kt          # 配置数据类 + SharedPreferences 持久化
├── PrefixFactory.kt       # 确定性固定前缀生成（缓存核心）
├── BurnEngine.kt          # 空转引擎：预热、并发 worker、usage 解析、统计
├── BurnService.kt         # 前台服务保活 + 通知栏实时状态 / 停止
├── UpdateChecker.kt       # GitHub Releases 检查更新
└── ui/
    ├── Theme.kt           # 配色
    ├── UiComponents.kt    # 仪表环 / Sparkline / 按钮 / 卡片 / 输入框
    ├── HomeScreen.kt      # 运行台
    ├── SettingsScreen.kt  # 配置页
    └── CacheBurnRoot.kt   # 根组件与导航
app/src/test/java/io/github/zxinpro/cacheburn/
└── BurnCoreTest.kt        # 单元测试：前缀确定性 / 统计计算
```

CI 会在打包前跑 `./gradlew testDebugUnitTest assembleDebug`。

---

## 签名与更新

- 所有构建（`debug` 与 `release`）统一使用仓库内置的**固定发布签名** `signing/cacheburn.p12`
  （PKCS12，别名 / 口令均为 `cacheburn`，证书 `CN=CacheBurn, O=Zxin-Pro, C=CN`，有效期至 2054 年）。
- 因此 **v2.0.1 及之后的所有版本签名一致，可以直接覆盖安装升级**，不会再出现「签名不一致/装不上」。
- 注意：v2.0.0 及更早的 APK 由 CI 临时 debug 密钥签名（每次构建都在变），从它们升级到 v2.0.1 需要**先卸载旧版一次**，之后就不用再卸了。
- CI 打包后会执行 `apksigner verify --print-certs` 校验签名，证书不是 `CN=CacheBurn` 就直接失败。

## 合规声明

- 本工具仅用于**你自己的 API Key** 以及**允许此类调用**的环境中做缓存 / 压测 / Token 消耗实验；
- 请遵守你所使用服务商的条款与计费规则，产生的任何费用由使用者自行承担；
- 不要把 API Key 提交到仓库或分享给他人（本 App 不会把 Key 发往除你填写的 Base URL 之外的任何地方）。

## License

[MIT](LICENSE)
