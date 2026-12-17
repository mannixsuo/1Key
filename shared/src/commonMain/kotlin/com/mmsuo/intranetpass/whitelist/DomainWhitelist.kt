package com.mmsuo.intranetpass.whitelist

/**
 * Exact-host allowlist used by the browser extension fill gate.
 * Entries are stored after [HostMatcher.normalize]; matching never uses subdomain wildcards.
 */
class DomainWhitelist {
    private val hosts = linkedSetOf<String>()

    fun hosts(): List<String> = hosts.toList()

    fun replaceAll(next: List<String>) {
        hosts.clear()
        next.forEach { host ->
            HostMatcher.normalize(host)?.let(hosts::add)
        }
    }

    fun add(rawHost: String): Result<String> {
        val normalized = HostMatcher.normalize(rawHost)
            ?: return Result.failure(IllegalArgumentException("Invalid host: $rawHost"))
        hosts.add(normalized)
        return Result.success(normalized)
    }

    fun remove(host: String) {
        HostMatcher.normalize(host)?.let(hosts::remove)
    }

    fun matches(rawHost: String): Boolean {
        val normalized = HostMatcher.normalize(rawHost) ?: return false
        return hosts.contains(normalized)
    }
}
