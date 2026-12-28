package com.vian.agent.core.web

import java.net.IDN
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI

/**
 * 浏览器与 Agent 共用的 URL 守卫。
 *
 * 放行策略（用户确认）：
 * - 允许 `http://` 与 `https://`；
 * - 允许公网域名、局域网/回环地址（192.168.x、10.x、172.16-31.x、localhost、127.0.0.1、
 *   *.local、*.lan）以及合法 IP 字面量，人机共用同一套策略；
 *
 * 始终拒绝：
 * - 非 `http`/`https` 协议（`file://`、`javascript:`、`content://`、`ftp://`、`data:`、自定义唤端协议等）；
 * - 格式非法、缺少主机名或超长（> 4096 字符）的 URL；
 * - 云元数据敏感端点（`169.254.169.254`、`169.254.170.2`、`metadata.google.internal`、`fd00:ec2::254`）。
 */
object UrlGuard {

    enum class Decision {
        ALLOWED,
        UNSUPPORTED_SCHEME,
        MALFORMED,
        CLOUD_METADATA,
        NOT_PUBLIC,
        NOT_HTTPS,
        IP_LITERAL,
    }

    data class Verdict(val decision: Decision, val reason: String) {
        val allowed: Boolean get() = decision == Decision.ALLOWED
    }

    /** 静态检查，不触发 DNS 解析。用于地址栏、链接抽取和工具入参校验。 */
    fun check(raw: String): Verdict {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return deny(Decision.MALFORMED, "URL 为空")
        if (trimmed.length > MAX_URL_LENGTH) {
            return deny(Decision.MALFORMED, "URL 过长（上限 $MAX_URL_LENGTH 字符）")
        }

        // 先识别显式非 http/https 协议，避免 data:text/html,<h1>...</h1> 等含特殊字符的 URI
        // 在 URI() 构造阶段就被提前当成 MALFORMED 而掩盖真实的协议拦截原因。
        val explicitScheme = extractLeadingScheme(trimmed)
        if (explicitScheme != null && !explicitScheme.equals("http", ignoreCase = true) &&
            !explicitScheme.equals("https", ignoreCase = true)
        ) {
            return deny(
                Decision.UNSUPPORTED_SCHEME,
                "只允许 http 或 https 协议，当前是 $explicitScheme",
            )
        }

        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return deny(Decision.MALFORMED, "URL 格式非法")

        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return deny(
                Decision.UNSUPPORTED_SCHEME,
                "只允许 http 或 https 协议，当前是 ${uri.scheme ?: "无 scheme"}",
            )
        }

        val rawHost = uri.host?.lowercase()?.takeIf { it.isNotBlank() }
        if (rawHost == null) {
            // Java URI 对带尾点的 IPv4（如 http://169.254.169.254./）会把 host 置空而保留 rawAuthority，
            // 优先识别云元数据绕过变形，其余仍按缺少主机名拒绝。
            val authorityHost = extractHostFromAuthority(uri.rawAuthority)
            if (authorityHost != null) {
                val normalizedAuthority = normalizeHost(authorityHost).trimEnd('.')
                if (isCloudMetadataHost(normalizedAuthority)) {
                    return deny(Decision.CLOUD_METADATA, "禁止访问云元数据地址：$normalizedAuthority")
                }
            }
            return deny(Decision.MALFORMED, "URL 缺少主机名")
        }

        val normalized = normalizeHost(rawHost).trimEnd('.')
        if (normalized.isEmpty()) {
            return deny(Decision.MALFORMED, "URL 主机名无效")
        }

        if (isCloudMetadataHost(normalized)) {
            return deny(Decision.CLOUD_METADATA, "禁止访问云元数据地址：$normalized")
        }

        return Verdict(Decision.ALLOWED, "ok")
    }

    /**
     * 完整判断：静态检查 + 可选 DNS 解析校验。
     *
     * 放行公网与局域网目标，但若域名解析指向云元数据端点（如 `169.254.169.254` / `169.254.170.2`），
     * 仍然拒绝以防 DNS rebinding 泄露云凭据。
     */
    fun checkWithDns(
        raw: String,
        resolver: (String) -> List<InetAddress> = { host ->
            runCatching { InetAddress.getAllByName(host).toList() }.getOrElse { emptyList() }
        },
    ): Verdict {
        val static = check(raw)
        if (!static.allowed) return static

        val trimmed = raw.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return static
        val rawHost = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return static
        val host = stripIpv6Brackets(normalizeHost(rawHost).trimEnd('.'))

        val addresses = resolver(host)
        val blocked = addresses.firstOrNull { isCloudMetadataAddress(it) }
        if (blocked != null) {
            return deny(
                Decision.CLOUD_METADATA,
                "目标解析到云元数据地址（${blocked.hostAddress}），已拒绝",
            )
        }
        return static
    }

    /** URL 是否使用明文 HTTP（用于地址栏安全标识提示）。 */
    fun isInsecureHttp(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        return uri.scheme.equals("http", ignoreCase = true)
    }

    /** URL 是否指向本机或局域网主机（localhost / *.local / *.lan / 私网或回环 IP / 单段主机名）。 */
    fun isLocalOrLan(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        val rawHost = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return false
        val normalized = normalizeHost(rawHost).trimEnd('.')
        return isLocalOrLanHost(normalized)
    }

    /** 判断主机名（不含协议/端口）是否属于本机或局域网。 */
    internal fun isLocalOrLanHost(host: String): Boolean {
        val clean = stripIpv6Brackets(host.trim().lowercase().trimEnd('.'))
        if (clean.isEmpty()) return false
        if (clean == "localhost" || clean.endsWith(".localhost")) return true
        if (clean.endsWith(".local") || clean.endsWith(".lan") || clean.endsWith(".home.arpa")) {
            return true
        }
        if (looksLikeNumericIp(clean)) {
            val addr = runCatching { InetAddress.getByName(clean) }.getOrNull() ?: return false
            return !isPublicAddress(addr)
        }
        // 单段主机名（如 http://nas:8080/）视为局域网主机
        if (!clean.contains('.')) return true
        return false
    }

    /** 是否是公网可路由地址。 */
    fun isPublicAddress(address: InetAddress): Boolean {
        val bytes = address.address
        if (bytes.size == 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            return when {
                b0 == 127 -> false // 回环
                b0 == 0 -> false // 本网络
                b0 == 10 -> false // 私网
                b0 == 172 && b1 in 16..31 -> false // 私网
                b0 == 192 && b1 == 168 -> false // 私网
                b0 == 169 && b1 == 254 -> false // 链路本地，含云元数据 169.254.169.254
                b0 == 100 && b1 in 64..127 -> false // CGNAT 100.64/10
                b0 == 192 && b1 == 0 && bytes[2].toInt() == 0 -> false // 保留
                b0 >= 224 -> false // 组播与保留
                else -> true
            }
        }
        if (bytes.size == 16) {
            val first = bytes[0].toInt() and 0xFF
            val second = bytes[1].toInt() and 0xFF
            // fc00::/7 唯一本地地址
            if (first == 0xFC || first == 0xFD) return false
            // fe80::/10 链路本地
            if (first == 0xFE && second and 0xC0 == 0x80) return false
            // ::1 回环
            if (bytes.take(15).all { it == 0.toByte() } && bytes[15].toInt() == 1) return false
            // :: 回环与未指定
            if (bytes.all { it == 0.toByte() }) return false
            // IPv4 映射地址（::ffff:a.b.c.d）按 IPv4 规则再判一次
            if (bytes.take(10).all { it == 0.toByte() } &&
                bytes[10].toInt() and 0xFF == 0xFF &&
                bytes[11].toInt() and 0xFF == 0xFF
            ) {
                return isPublicAddress(
                    InetAddress.getByAddress(bytes.copyOfRange(12, 16)),
                )
            }
            return true
        }
        return false
    }

    /** 判断主机名或 IP 字面量是否指向云元数据端点（不触发 DNS）。 */
    fun isCloudMetadataHost(host: String): Boolean {
        val clean = stripIpv6Brackets(host.trim().lowercase().trimEnd('.'))
        if (clean.isEmpty()) return false
        if (clean == "metadata.google.internal" || clean.endsWith(".metadata.google.internal")) {
            return true
        }
        if (clean == "metadata.goog" || clean.endsWith(".metadata.goog")) {
            return true
        }
        if (clean == "169.254.169.254" || clean == "169.254.170.2" || clean == "fd00:ec2::254") {
            return true
        }
        // 处理 IPv4-mapped IPv6（如 ::ffff:169.254.169.254）和压缩/零补齐形式（不触发 DNS）
        if (looksLikeNumericIp(clean)) {
            val addr = runCatching { InetAddress.getByName(clean) }.getOrNull()
            if (addr != null && isCloudMetadataAddress(addr)) return true
        }
        // 处理整数/十六进制/八进制 IPv4 变形（如 0xa9fea9fe / 2852039166）
        val parsedIpv4 = parseObfuscatedIpv4(clean)
        if (parsedIpv4 != null && isCloudMetadataAddress(parsedIpv4)) return true
        return false
    }

    /** 判断解析后的 [InetAddress] 是否为云元数据端点。 */
    fun isCloudMetadataAddress(address: InetAddress): Boolean {
        val bytes = address.address
        if (bytes.size == 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            val b2 = bytes[2].toInt() and 0xFF
            val b3 = bytes[3].toInt() and 0xFF
            // 169.254.169.254 (AWS/GCP/Azure/OpenStack) & 169.254.170.2 (AWS ECS)
            return b0 == 169 && b1 == 254 &&
                ((b2 == 169 && b3 == 254) || (b2 == 170 && b3 == 2))
        }
        if (bytes.size == 16) {
            // IPv4-mapped IPv6 ::ffff:a.b.c.d
            if (bytes.take(10).all { it == 0.toByte() } &&
                bytes[10].toInt() and 0xFF == 0xFF &&
                bytes[11].toInt() and 0xFF == 0xFF
            ) {
                return isCloudMetadataAddress(InetAddress.getByAddress(bytes.copyOfRange(12, 16)))
            }
            // AWS IMDSv2 IPv6: fd00:ec2::254
            val isAwsImdsV6 =
                (bytes[0].toInt() and 0xFF) == 0xFD &&
                    (bytes[1].toInt() and 0xFF) == 0x00 &&
                    (bytes[2].toInt() and 0xFF) == 0x0E &&
                    (bytes[3].toInt() and 0xFF) == 0xC2 &&
                    (4..13).all { bytes[it] == 0.toByte() } &&
                    (bytes[14].toInt() and 0xFF) == 0x02 &&
                    (bytes[15].toInt() and 0xFF) == 0x54
            return isAwsImdsV6
        }
        return false
    }

    /** 主机名转 punycode，避免中文域名绕过后缀判断。 */
    fun normalizeHost(host: String): String {
        val lower = host.lowercase()
        if (lower.startsWith("[") && lower.endsWith("]")) return lower
        return runCatching { IDN.toASCII(lower).lowercase() }.getOrDefault(lower)
    }

    private fun stripIpv6Brackets(host: String): String =
        if (host.startsWith("[") && host.endsWith("]")) host.substring(1, host.length - 1) else host

    private fun extractLeadingScheme(raw: String): String? {
        val colon = raw.indexOf(':')
        if (colon <= 0) return null
        val scheme = raw.substring(0, colon)
        if (!scheme[0].isLetter()) return null
        if (!scheme.all { it.isLetterOrDigit() || it == '+' || it == '.' || it == '-' }) return null
        return scheme
    }

    private fun extractHostFromAuthority(authority: String?): String? {
        val raw = authority?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val withoutUser = raw.substringAfterLast('@')
        if (withoutUser.isEmpty()) return null
        if (withoutUser.startsWith('[')) {
            val close = withoutUser.indexOf(']')
            return if (close > 1) withoutUser.substring(0, close + 1) else null
        }
        return withoutUser.substringBefore(':').takeIf { it.isNotEmpty() }
    }

    private fun looksLikeNumericIp(host: String): Boolean {
        if (host.isEmpty()) return false
        if (host.contains(':')) {
            return host.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
        }
        val parts = host.split('.')
        return parts.size == 4 && parts.all { p ->
            p.isNotEmpty() && p.length <= 3 && p.all(Char::isDigit) && (p.toIntOrNull() in 0..255)
        }
    }

    private fun parseObfuscatedIpv4(host: String): Inet4Address? {
        val number = when {
            host.startsWith("0x") && host.length > 2 -> host.substring(2).toLongOrNull(16)
            host.all(Char::isDigit) && host.isNotEmpty() -> host.toLongOrNull(10)
            else -> null
        } ?: return null
        if (number !in 0L..0xFFFF_FFFFL) return null
        val bytes = byteArrayOf(
            ((number shr 24) and 0xFF).toByte(),
            ((number shr 16) and 0xFF).toByte(),
            ((number shr 8) and 0xFF).toByte(),
            (number and 0xFF).toByte(),
        )
        return runCatching { InetAddress.getByAddress(bytes) as? Inet4Address }.getOrNull()
    }

    private fun deny(decision: Decision, reason: String) = Verdict(decision, reason)

    const val MAX_URL_LENGTH = 4096
}
