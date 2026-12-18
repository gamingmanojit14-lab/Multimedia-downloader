package com.example.core.runtime

import com.example.core.security.UrlSecurityValidator
import com.example.core.security.UrlValidationResult
import com.example.core.termux.TermuxConnectionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class TerminalLine(
    val text: String,
    val isError: Boolean = false,
    val isCommand: Boolean = false
)

/**
 * Restricted diagnostics console allowing only fixed, read-only MediaX + Termux status actions.
 * Arbitrary shell execution is explicitly disallowed.
 */
class SandboxedTerminalExecutor(
    private val runtimeManager: EmbeddedRuntimeManager,
    private val termuxConnectionManager: TermuxConnectionManager,
    private val okHttpClient: OkHttpClient
) {
    fun currentPathLabel(): String = "mediax://termux-diagnostics"

    suspend fun execute(rawCommand: String): List<TerminalLine> = withContext(Dispatchers.IO) {
        val trimmed = rawCommand.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        val tokens = trimmed.split(Regex("\\s+"))
        val cmd = tokens.first().lowercase()
        val args = tokens.drop(1)

        when (cmd) {
            "help" -> listOf(
                TerminalLine("MediaX Termux Integration Diagnostics (Read-Only Allowlist)"),
                TerminalLine("Supported commands:"),
                TerminalLine("  health          Run workspace & Termux backend health check"),
                TerminalLine("  termux          Show Termux connection, permission & arch status"),
                TerminalLine("  engines         List Termux tool paths & versions"),
                TerminalLine("  abi             Display device CPU architecture & memory"),
                TerminalLine("  df              Show local workspace storage usage"),
                TerminalLine("  curl -I <url>   Inspect HTTP headers securely (SSRF-protected)"),
                TerminalLine("  clear           Clear console buffer")
            )

            "termux" -> {
                val snap = termuxConnectionManager.refreshLocalStatus()
                listOf(
                    TerminalLine("Termux Installed   : ${snap.isTermuxInstalled} (${snap.termuxVersionName})"),
                    TerminalLine("RUN_COMMAND Perm   : ${snap.hasRunCommandPermission}"),
                    TerminalLine("User Authorized    : ${snap.isUserAuthorized}"),
                    TerminalLine("allow-external-apps: ${snap.allowExternalAppsEnabled ?: "Unverified"}"),
                    TerminalLine("Shared Storage     : ${snap.sharedStorageConfigured ?: "Unverified"}"),
                    TerminalLine("Connection State   : ${snap.connectionState}"),
                    TerminalLine("Termux Arch        : ${snap.termuxArch ?: snap.deviceArch}")
                )
            }

            "abi" -> {
                val snap = runtimeManager.runHealthCheck()
                listOf(
                    TerminalLine("Device ABI : ${snap.primaryAbi} (${snap.supportedAbis.joinToString()})"),
                    TerminalLine("Termux ABI : ${termuxConnectionManager.snapshot.value.termuxArch ?: "Run 'health' to detect"}"),
                    TerminalLine("Free RAM   : ${runtimeManager.formatBytes(snap.availableRamBytes)} / ${runtimeManager.formatBytes(snap.totalRamBytes)}")
                )
            }

            "df" -> {
                val snap = runtimeManager.runHealthCheck()
                listOf(
                    TerminalLine("Workspace    : ${snap.rootPath}"),
                    TerminalLine("Local Used   : ${runtimeManager.formatBytes(snap.storageUsedBytes)}"),
                    TerminalLine("Device Free  : ${runtimeManager.formatBytes(snap.storageAvailableBytes)}")
                )
            }

            "health" -> {
                val localSnap = runtimeManager.runHealthCheck()
                val termuxSnap = termuxConnectionManager.checkRuntimeHealth()
                val out = mutableListOf(
                    TerminalLine("Workspace   : ${if (localSnap.isHealthy) "HEALTHY" else "ISSUES"}"),
                    TerminalLine("Termux      : ${termuxSnap.connectionState}"),
                    TerminalLine("Device ABI  : ${localSnap.primaryAbi} | Termux Arch: ${termuxSnap.termuxArch ?: "N/A"}"),
                    TerminalLine("Tools Ready : ${termuxSnap.tools.values.count { it.isHealthy }} / ${termuxSnap.tools.size}")
                )
                termuxSnap.lastError?.let { out.add(TerminalLine("Termux Note : $it", isError = true)) }
                out
            }

            "engines" -> {
                val tools = termuxConnectionManager.snapshot.value.tools
                val lines = mutableListOf(
                    TerminalLine("mediax-http      [NATIVE KOTLIN]  Ready"),
                    TerminalLine("mediax-hls-dash  [NATIVE KOTLIN]  Ready")
                )
                if (tools.isEmpty()) {
                    lines.add(TerminalLine("Termux tools not probed yet — run 'health' or verify Termux setup.", isError = true))
                } else {
                    tools.values.forEach { tool ->
                        val state = if (tool.isHealthy) "[TERMUX READY]" else "[NOT INSTALLED]"
                        lines.add(TerminalLine(String.format("%-16s %-15s %s", tool.toolId, state, tool.version), isError = !tool.isHealthy))
                    }
                }
                lines
            }

            "curl" -> executeSafeCurlHead(args)

            else -> listOf(
                TerminalLine("Command '$cmd' is not in MediaX's read-only diagnostics allowlist.", isError = true),
                TerminalLine("Arbitrary unrestricted shell execution is disabled. Type 'help' for allowed commands.")
            )
        }
    }

    private fun executeSafeCurlHead(args: List<String>): List<TerminalLine> {
        val urlArg = args.lastOrNull { !it.startsWith("-") }
            ?: return listOf(TerminalLine("Usage: curl -I <https://url>", isError = true))
        val validation = UrlSecurityValidator.validateNetworkTarget(urlArg)
        if (validation is UrlValidationResult.Invalid) {
            return listOf(TerminalLine("Blocked: ${validation.reason}", isError = true))
        }
        val valid = validation as UrlValidationResult.Valid
        return try {
            val req = Request.Builder().url(valid.normalizedUrl).head().build()
            okHttpClient.newCall(req).execute().use { resp ->
                val out = mutableListOf(TerminalLine("HTTP/${resp.protocol} ${resp.code} ${resp.message}"))
                resp.headers.names().take(18).forEach { name ->
                    if (!name.equals("set-cookie", ignoreCase = true)) {
                        out.add(TerminalLine("$name: ${resp.header(name)}"))
                    }
                }
                out
            }
        } catch (e: Exception) {
            listOf(TerminalLine("curl error: ${e.message ?: "network failure"}", isError = true))
        }
    }
}
