package com.example.core.security

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.URL
import java.util.Locale

sealed class UrlValidationResult {
    data class Valid(val normalizedUrl: String, val host: String, val scheme: String) : UrlValidationResult()
    data class Invalid(val reason: String, val suggestion: String) : UrlValidationResult()
}

object UrlSecurityValidator {

    private val ALLOWED_SCHEMES = setOf("http", "https")
    private val BLOCKED_HOSTS = setOf(
        "localhost",
        "localhost.localdomain",
        "0.0.0.0",
        "127.0.0.1",
        "::1",
        "[::1]",
        "metadata.google.internal",
        "169.254.169.254"
    )

    fun validateSyntax(rawInput: String): UrlValidationResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return UrlValidationResult.Invalid(
                reason = "URL is empty.",
                suggestion = "Paste a valid http:// or https:// webpage or media URL."
            )
        }
        val candidate = if (!trimmed.contains("://")) "https://$trimmed" else trimmed
        val uri = try {
            URI(candidate)
        } catch (e: Exception) {
            return UrlValidationResult.Invalid(
                reason = "Malformed URL syntax: ${e.message ?: "invalid characters"}.",
                suggestion = "Check for spaces or unsupported characters in the URL."
            )
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme == null || scheme !in ALLOWED_SCHEMES) {
            return UrlValidationResult.Invalid(
                reason = "Unsupported protocol '${scheme ?: "none"}'.",
                suggestion = "Only standard HTTP and HTTPS URLs are permitted."
            )
        }

        if (!uri.userInfo.isNullOrBlank()) {
            return UrlValidationResult.Invalid(
                reason = "Embedded credentials in URL are blocked for security.",
                suggestion = "Remove username/password segments from the URL."
            )
        }

        val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.')
        if (host.isNullOrBlank()) {
            return UrlValidationResult.Invalid(
                reason = "Missing hostname in URL.",
                suggestion = "Include a valid domain name (for example, https://example.com/video)."
            )
        }

        if (host in BLOCKED_HOSTS || host.endsWith(".local") || host.endsWith(".internal")) {
            return UrlValidationResult.Invalid(
                reason = "Local or internal network addresses are blocked (SSRF protection).",
                suggestion = "Use a publicly reachable internet URL."
            )
        }

        if (isPrivateOrReservedIpLiteral(host)) {
            return UrlValidationResult.Invalid(
                reason = "Private, loopback, or link-local IP addresses are not allowed.",
                suggestion = "Provide a public media or webpage URL."
            )
        }

        val normalized = normalizeUrl(uri)
        return UrlValidationResult.Valid(normalizedUrl = normalized, host = host, scheme = scheme)
    }

    /**
     * Resolves DNS and confirms no target IP falls into loopback, private, link-local,
     * multicast, or carrier-grade NAT ranges before opening a connection.
     */
    fun validateNetworkTarget(urlString: String): UrlValidationResult {
        val syntax = validateSyntax(urlString)
        if (syntax is UrlValidationResult.Invalid) return syntax
        val valid = syntax as UrlValidationResult.Valid

        return try {
            val addresses = InetAddress.getAllByName(valid.host)
            if (addresses.isEmpty()) {
                return UrlValidationResult.Invalid(
                    reason = "DNS resolution returned no addresses for ${valid.host}.",
                    suggestion = "Verify the domain name and your internet connection."
                )
            }
            for (addr in addresses) {
                if (isUnsafeAddress(addr)) {
                    return UrlValidationResult.Invalid(
                        reason = "Blocked redirect or DNS target resolving to a non-public address.",
                        suggestion = "Public media hosts only; local network destinations are restricted."
                    )
                }
            }
            valid
        } catch (e: Exception) {
            UrlValidationResult.Invalid(
                reason = "Unable to resolve host '${valid.host}'.",
                suggestion = "Check your internet connection or verify the domain spelling."
            )
        }
    }

    fun isUnsafeAddress(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress ||
            addr.isLoopbackAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress
        ) {
            return true
        }
        return when (addr) {
            is Inet4Address -> {
                val b = addr.address
                val o0 = b[0].toInt() and 0xFF
                val o1 = b[1].toInt() and 0xFF
                // 0.0.0.0/8, 10.0.0.0/8, 100.64.0.0/10 (CGNAT), 127.0.0.0/8, 169.254.0.0/16, 172.16.0.0/12, 192.168.0.0/16
                o0 == 0 ||
                    o0 == 10 ||
                    (o0 == 100 && o1 in 64..127) ||
                    o0 == 127 ||
                    (o0 == 169 && o1 == 254) ||
                    (o0 == 172 && o1 in 16..31) ||
                    (o0 == 192 && o1 == 168) ||
                    o0 >= 224
            }
            is Inet6Address -> {
                val b = addr.address
                val first = b[0].toInt() and 0xFF
                // fc00::/7 unique local, fe80::/10 link-local
                (first and 0xFE) == 0xFC || (first == 0xFE && (b[1].toInt() and 0xC0) == 0x80)
            }
            else -> true
        }
    }

    private fun isPrivateOrReservedIpLiteral(host: String): Boolean {
        val clean = host.removePrefix("[").removeSuffix("]")
        val ipv4Regex = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")
        val match = ipv4Regex.matchEntire(clean)
        if (match != null) {
            val parts = match.groupValues.drop(1).mapNotNull { it.toIntOrNull() }
            if (parts.size == 4 && parts.all { it in 0..255 }) {
                val o0 = parts[0]
                val o1 = parts[1]
                return o0 == 0 || o0 == 10 || (o0 == 100 && o1 in 64..127) ||
                    o0 == 127 || (o0 == 169 && o1 == 254) || (o0 == 172 && o1 in 16..31) ||
                    (o0 == 192 && o1 == 168) || o0 >= 224
            }
        }
        return clean == "::1" || clean == "::" || clean.startsWith("fe80:") ||
            clean.startsWith("fc") || clean.startsWith("fd")
    }

    fun normalizeUrl(raw: String): String {
        return try {
            normalizeUrl(URI(raw.trim()))
        } catch (_: Exception) {
            raw.trim()
        }
    }

    private fun normalizeUrl(uri: URI): String {
        val scheme = (uri.scheme ?: "https").lowercase(Locale.ROOT)
        val host = (uri.host ?: "").lowercase(Locale.ROOT)
        val port = when {
            uri.port == -1 -> ""
            scheme == "http" && uri.port == 80 -> ""
            scheme == "https" && uri.port == 443 -> ""
            else -> ":${uri.port}"
        }
        val path = uri.rawPath.orEmpty().ifEmpty { "/" }
        val query = uri.rawQuery?.let { "?$it" } ?: ""
        return "$scheme://$host$port$path$query"
    }

    fun sanitizeFilename(rawName: String, fallback: String = "media_download"): String {
        val base = rawName
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace("..", "_")
            .trim()
            .trim('.')
            .take(120)
        return if (base.isBlank()) fallback else base
    }

    fun redactSecretsForLog(text: String): String {
        return text
            .replace(Regex("(?i)(authorization|cookie|set-cookie|x-api-key|token|password)=[^&\\s]+"), "$1=[REDACTED]")
            .replace(Regex("(?i)(bearer\\s+)[A-Za-z0-9._-]+"), "$1[REDACTED]")
    }

    fun extractHost(url: String): String {
        return try {
            URL(url).host.lowercase(Locale.ROOT)
        } catch (_: Exception) {
            ""
        }
    }
}
