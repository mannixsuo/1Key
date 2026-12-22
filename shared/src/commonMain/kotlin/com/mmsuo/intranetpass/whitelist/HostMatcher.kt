package com.mmsuo.intranetpass.whitelist

/**
 * 填充匹配用的 host 规范化（无单独白名单）。
 * Autofill host normalization — no separate domain whitelist.
 */
object HostMatcher {
    /**
     * 规范化浏览器 location.host 或用户输入的站点。
     * 小写后精确匹配；非默认端口保留（http 的 80、https 的 443 省略），无协议时保留显式端口。
     * 拒绝通配符与非法 host。支持粘贴完整 http(s) URL。
     *
     * Normalize browser location.host or user-entered host. Exact lowercase match.
     * Non-default ports are kept (http 80 and https 443 omitted); an explicit port
     * without a scheme is kept. Wildcards and invalid hosts rejected.
     */
    fun normalize(raw: String): String? {
        val trimmed = raw.trim().lowercase()
        if (trimmed.isEmpty()) return null

        val scheme = when {
            trimmed.startsWith("https://") -> "https"
            trimmed.startsWith("http://") -> "http"
            else -> null
        }
        val withoutScheme = when (scheme) {
            "https" -> trimmed.removePrefix("https://")
            "http" -> trimmed.removePrefix("http://")
            else -> trimmed
        }

        if (withoutScheme.contains('*')) return null

        val authority = withoutScheme
            .substringBefore('/')
            .substringBefore('#')
            .let { value ->
                val queryIndex = value.indexOf('?')
                if (queryIndex < 0) {
                    value
                } else {
                    val query = value.substring(queryIndex + 1)
                    if (query.contains('=') || query.contains('&')) {
                        value.substring(0, queryIndex)
                    } else {
                        return null
                    }
                }
            }
            .substringAfterLast('@')

        if (authority.isEmpty()) return null

        val parsed = extractHostPort(authority) ?: return null
        val cleaned = parsed.host.trim().trim('.')
        if (cleaned.isEmpty()) return null
        if (cleaned.any { it.isWhitespace() }) return null
        if (cleaned.contains('*') || cleaned.contains('?')) return null
        if (!isAllowedHost(cleaned)) return null

        val port = parsed.port?.let { parsePort(it) ?: return null }
        if (port == null || port == defaultPort(scheme)) return cleaned
        return if (isIpv6(cleaned)) "[$cleaned]:$port" else "$cleaned:$port"
    }

    private data class HostPort(val host: String, val port: String?)

    private fun extractHostPort(authority: String): HostPort? {
        if (authority.startsWith("[")) {
            val end = authority.indexOf(']')
            if (end <= 1) return null
            val host = authority.substring(1, end)
            val rest = authority.substring(end + 1)
            if (rest.isEmpty()) return HostPort(host, null)
            if (!isPortSuffix(rest)) return null
            return HostPort(host, rest.substring(1))
        }

        val colonCount = authority.count { it == ':' }
        if (colonCount > 1) {
            return HostPort(authority, null)
        }
        if (colonCount == 1) {
            val host = authority.substringBefore(':')
            val port = authority.substringAfter(':')
            if (host.isEmpty() || port.isEmpty() || !port.all { it.isDigit() }) return null
            return HostPort(host, port)
        }
        return HostPort(authority, null)
    }

    private fun parsePort(raw: String): Int? {
        val port = raw.toIntOrNull() ?: return null
        return port.takeIf { it in 1..65535 }
    }

    private fun defaultPort(scheme: String?): Int? = when (scheme) {
        "http" -> 80
        "https" -> 443
        else -> null
    }

    private fun isPortSuffix(rest: String): Boolean {
        if (!rest.startsWith(":")) return false
        val port = rest.substring(1)
        return port.isNotEmpty() && port.all { it.isDigit() }
    }

    private fun isAllowedHost(host: String): Boolean {
        if (isIpv4(host) || isIpv6(host)) return true
        return isHostname(host)
    }

    private fun isIpv4(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() &&
                part.length <= 3 &&
                part.all { it.isDigit() } &&
                part.toInt() in 0..255
        }
    }

    private fun isIpv6(host: String): Boolean {
        if (!host.contains(':')) return false
        if (host.any { it !in "0123456789abcdef:" }) return false
        return host.count { it == ':' } >= 2
    }

    private fun isHostname(host: String): Boolean {
        if (host.length > 253) return false
        if (host.contains(':')) return false
        val labels = host.split('.')
        if (labels.any { it.isEmpty() }) return false
        return labels.all { label ->
            label.length <= 63 &&
                label.all { it.isLetterOrDigit() || it == '-' || it == '_' } &&
                !label.startsWith('-') &&
                !label.endsWith('-')
        }
    }
}
