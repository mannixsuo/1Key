package com.mmsuo.intranetpass.whitelist

object HostMatcher {
    /**
     * Normalize a browser location.host or user-entered host.
     * Ports are stripped; matching is exact after lowercase.
     */
    fun normalize(raw: String): String? {
        val trimmed = raw.trim().lowercase()
        if (trimmed.isEmpty()) return null

        val withoutScheme = trimmed
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')

        val host = withoutScheme.substringBefore(':').trim('.')
        if (host.isEmpty()) return null
        if (host.any { it.isWhitespace() }) return null
        return host
    }
}
