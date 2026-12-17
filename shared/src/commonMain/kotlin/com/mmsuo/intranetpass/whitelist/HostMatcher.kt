package com.mmsuo.intranetpass.whitelist

object HostMatcher {
    /**
     * Normalize a browser location.host or user-entered host.
     * Ports are stripped; matching is exact after lowercase.
     * Wildcards and invalid hosts are rejected.
     */
    fun normalize(raw: String): String? {
        val trimmed = raw.trim().lowercase()
        if (trimmed.isEmpty()) return null

        val withoutScheme = when {
            trimmed.startsWith("https://") -> trimmed.removePrefix("https://")
            trimmed.startsWith("http://") -> trimmed.removePrefix("http://")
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

        val host = extractHost(authority) ?: return null
        val cleaned = host.trim().trim('.')
        if (cleaned.isEmpty()) return null
        if (cleaned.any { it.isWhitespace() }) return null
        if (cleaned.contains('*') || cleaned.contains('?')) return null
        if (!isAllowedHost(cleaned)) return null
        return cleaned
    }

    private fun extractHost(authority: String): String? {
        if (authority.startsWith("[")) {
            val end = authority.indexOf(']')
            if (end <= 1) return null
            val host = authority.substring(1, end)
            val rest = authority.substring(end + 1)
            if (rest.isNotEmpty() && !isPortSuffix(rest)) return null
            return host
        }

        val colonCount = authority.count { it == ':' }
        if (colonCount > 1) {
            return authority
        }
        if (colonCount == 1) {
            val host = authority.substringBefore(':')
            val port = authority.substringAfter(':')
            if (host.isEmpty() || port.isEmpty() || !port.all { it.isDigit() }) return null
            return host
        }
        return authority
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
