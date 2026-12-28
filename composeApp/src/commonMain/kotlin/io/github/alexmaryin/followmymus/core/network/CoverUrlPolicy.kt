package io.github.alexmaryin.followmymus.core.network

import io.ktor.http.*

private const val COVER_ART_ARCHIVE_HOST = "coverartarchive.org"
private const val ARCHIVE_ORG_HOST = "archive.org"
private const val ARCHIVE_ORG_SUFFIX = ".archive.org"
private val HTTP_PREFIX = Regex("^http://", RegexOption.IGNORE_CASE)

/** Returns true when [raw] is an HTTPS URL on an allowed Cover Art host. */
internal fun isValidCoverUrl(raw: String?): Boolean {
    if (raw.isNullOrBlank()) return false
    val url = runCatching { Url(raw) }.getOrNull() ?: return false
    if (url.protocol != URLProtocol.HTTPS) return false
    return isAllowedCoverHost(url.host)
}

internal fun isAllowedCoverHost(host: String): Boolean {
    val normalized = host.lowercase()
    return normalized == COVER_ART_ARCHIVE_HOST ||
        normalized == ARCHIVE_ORG_HOST ||
        normalized.endsWith(ARCHIVE_ORG_SUFFIX)
}

/**
 * Returns [raw] normalized to HTTPS when its host is an allowed cover host.
 *
 * Cover Art Archive API responses return `http://coverartarchive.org/...`
 * image and thumbnail URLs. Allowed-host URLs are upgraded to `https://` so
 * they can be persisted and loaded without ever issuing a plain-HTTP request;
 * other schemes and hosts are rejected.
 */
internal fun String?.toAllowedCoverUrl(): String? {
    val raw = this?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val url = runCatching { Url(raw) }.getOrNull() ?: return null
    if (!isAllowedCoverHost(url.host)) return null
    val secured = when (url.protocol) {
        URLProtocol.HTTPS -> raw
        URLProtocol.HTTP -> raw.replaceFirst(HTTP_PREFIX, "https://")
        else -> return null
    }
    return secured.takeIf { isValidCoverUrl(it) }
}

/**
 * Resolves a redirect `Location` value against [baseUrl]. Relative targets
 * are resolved against the base origin/path; the caller must still validate
 * the result against the cover host allowlist before requesting it.
 */
internal fun resolveCoverRedirect(baseUrl: String, location: String): String {
    val trimmed = location.trim()
    if (trimmed.startsWith("https://", ignoreCase = true) ||
        trimmed.startsWith("http://", ignoreCase = true)
    ) {
        return trimmed
    }

    val base = runCatching { Url(baseUrl) }.getOrNull() ?: return trimmed
    val scheme = base.protocol.name
    val port = if (base.specifiedPort != DEFAULT_PORT && base.specifiedPort != base.protocol.defaultPort) {
        ":${base.specifiedPort}"
    } else {
        ""
    }
    val origin = "$scheme://${base.host}$port"

    return when {
        trimmed.startsWith("//") -> "$scheme:$trimmed"
        trimmed.startsWith("/") -> origin + trimmed
        else -> {
            val directory = base.encodedPath.substringBeforeLast('/', "")
            "$origin$directory/$trimmed"
        }
    }
}
