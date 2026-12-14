# 发布签名密钥

`cacheburn.p12` 是本项目**唯一且固定**的发布签名（PKCS12 格式），所有版本（debug / release）都由它签名，
用于保证每次更新 APK 签名一致、可以直接覆盖安装。

| 项 | 值 |
| --- | --- |
| 文件 | `signing/cacheburn.p12` |
| 类型 | PKCS12 |
| 别名 alias | `cacheburn` |
| 库口令 / 密钥口令 | `cacheburn` / `cacheburn` |
| 证书 | `CN=CacheBurn, O=Zxin-Pro, C=CN` |
| 算法 | RSA 2048 / SHA256withRSA |
| 有效期 | 2026-12-15 → 2054-05-02 |
| 证书 SHA-256 | `52:9A:8C:EF:F8:97:58:00:8B:D7:FB:DB:F1:43:4E:D3:34:FE:1F:25:80:CA:44:B5:56:B4:AF:3F:01:9E:1B:52` |

> 这是开源项目的公开发布密钥（口令公开写在 build.gradle.kts 里），只用于统一签名，**不要**用来存任何私密信息。
> 请勿更换或删除该文件，否则后续版本将无法覆盖安装。
