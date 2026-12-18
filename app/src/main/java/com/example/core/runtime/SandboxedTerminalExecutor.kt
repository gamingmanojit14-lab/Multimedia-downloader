package com.example.core.runtime

import com.example.core.security.UrlSecurityValidator
import com.example.core.security.UrlValidationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

data class TerminalLine(
    val text: String,
    val isError: Boolean = false,
    val isCommand: Boolean = false
)

class SandboxedTerminalExecutor(
    private val runtimeManager: EmbeddedRuntimeManager,
    private val okHttpClient: OkHttpClient
) {
    private var currentDir: File = runtimeManager.rootDir

    fun currentPathLabel(): String {
        val rel = currentDir.relativeToOrNull(runtimeManager.rootDir)?.path.orEmpty()
        return if (rel.isBlank()) "/MediaX" else "/MediaX/$rel"
    }

    suspend fun execute(rawCommand: String): List<TerminalLine> = withContext(Dispatchers.IO) {
        val trimmed = rawCommand.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val tokens = tokenizeArguments(trimmed)
        if (tokens.isEmpty()) return@withContext emptyList()

        val cmd = tokens.first()
        val args = tokens.drop(1)

        when (cmd) {
            "help" -> listOf(
                TerminalLine("MediaX Sandboxed Runtime Shell (v${EmbeddedRuntimeManager.RUNTIME_VERSION})"),
                TerminalLine("Built-in commands:"),
                TerminalLine("  health          Run full runtime & storage health diagnostics"),
                TerminalLine("  engines         Show installed CLI binaries & native engine status"),
                TerminalLine("  abi             Display device CPU architectures & memory"),
                TerminalLine("  env             Print isolated runtime environment variables"),
                TerminalLine("  pwd             Print sandbox working directory"),
                TerminalLine("  ls [dir]        List files inside /MediaX sandbox"),
                TerminalLine("  cd <dir>        Change directory within /MediaX sandbox"),
                TerminalLine("  df              Show private storage budget & free space"),
                TerminalLine("  cat <file>      Inspect text/log file inside /MediaX"),
                TerminalLine("  curl -I <url>   Inspect HTTP headers securely (SSRF-protected)"),
                TerminalLine("  clear           Clear terminal buffer")
            )

            "pwd" -> listOf(TerminalLine(currentDir.absolutePath))

            "env" -> runtimeManager.buildIsolatedEnvironment()
                .entries
                .sortedBy { it.key }
                .map { TerminalLine("${it.key}=${it.value}") }

            "abi" -> {
                val snap = runtimeManager.runHealthCheck()
                listOf(
                    TerminalLine("Primary ABI : ${snap.primaryAbi}"),
                    TerminalLine("All ABIs    : ${snap.supportedAbis.joinToString()}"),
                    TerminalLine("Free RAM    : ${runtimeManager.formatBytes(snap.availableRamBytes)} / ${runtimeManager.formatBytes(snap.totalRamBytes)}")
                )
            }

            "df" -> {
                val snap = runtimeManager.runHealthCheck()
                listOf(
                    TerminalLine("Sandbox Root : ${snap.rootPath}"),
                    TerminalLine("Runtime Used : ${runtimeManager.formatBytes(snap.storageUsedBytes)}"),
                    TerminalLine("Device Free  : ${runtimeManager.formatBytes(snap.storageAvailableBytes)}")
                )
            }

            "health" -> {
                val snap = runtimeManager.runHealthCheck()
                val out = mutableListOf(
                    TerminalLine("Status       : ${if (snap.isHealthy) "HEALTHY" else "ISSUES DETECTED"}"),
                    TerminalLine("Version      : ${snap.runtimeVersion}"),
                    TerminalLine("Primary ABI  : ${snap.primaryAbi}"),
                    TerminalLine("Native Stack : ${if (snap.nativeEnginesReady) "READY (OkHttp + Jsoup + MediaMuxer)" else "DEGRADED"}"),
                    TerminalLine("Storage Used : ${runtimeManager.formatBytes(snap.storageUsedBytes)}")
                )
                snap.issues.forEach { out.add(TerminalLine("WARN: $it", isError = true)) }
                out
            }

            "engines" -> {
                val bins = runtimeManager.inspectCliBinaries()
                val lines = mutableListOf(
                    TerminalLine("mediax-native  [READY]   Android OkHttp/HLS/DASH/MediaMuxer")
                )
                bins.forEach { (name, installed) ->
                    val status = if (installed) "[READY]" else "[NOT INSTALLED]"
                    lines.add(TerminalLine(String.format("%-14s %-16s", name, status), isError = !installed))
                }
                lines
            }

            "ls" -> {
                val target = resolveSandboxPath(args.firstOrNull())
                if (target == null) {
                    listOf(TerminalLine("Access denied: path escapes /MediaX sandbox", isError = true))
                } else if (!target.exists()) {
                    listOf(TerminalLine("No such file or directory: ${args.firstOrNull()}", isError = true))
                } else if (target.isFile) {
                    listOf(TerminalLine("${target.name} (${runtimeManager.formatBytes(target.length())})"))
                } else {
                    val entries = target.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name })) ?: emptyList()
                    if (entries.isEmpty()) listOf(TerminalLine("(empty)"))
                    else entries.map { entry ->
                        val suffix = if (entry.isDirectory) "/" else "  ${runtimeManager.formatBytes(entry.length())}"
                        TerminalLine("${entry.name}$suffix")
                    }
                }
            }

            "cd" -> {
                val targetArg = args.firstOrNull() ?: "."
                val resolved = resolveSandboxPath(targetArg)
                when {
                    resolved == null -> listOf(TerminalLine("Access denied: path escapes /MediaX sandbox", isError = true))
                    !resolved.exists() || !resolved.isDirectory -> listOf(TerminalLine("Not a directory: $targetArg", isError = true))
                    else -> {
                        currentDir = resolved
                        listOf(TerminalLine("cwd -> ${currentPathLabel()}"))
                    }
                }
            }

            "cat" -> {
                val fileArg = args.firstOrNull()
                if (fileArg == null) {
                    listOf(TerminalLine("Usage: cat <relative-file>", isError = true))
                } else {
                    val resolved = resolveSandboxPath(fileArg)
                    when {
                        resolved == null -> listOf(TerminalLine("Access denied: outside /MediaX sandbox", isError = true))
                        !resolved.exists() || !resolved.isFile -> listOf(TerminalLine("File not found: $fileArg", isError = true))
                        resolved.length() > 512 * 1024 -> listOf(TerminalLine("File too large for terminal preview (>512 KB)", isError = true))
                        else -> resolved.readLines().takeLast(200).map { TerminalLine(UrlSecurityValidator.redactSecretsForLog(it)) }
                    }
                }
            }

            "curl" -> executeSafeCurlHead(args)

            else -> executeSandboxedBinary(cmd, args)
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

    private fun executeSandboxedBinary(cmd: String, args: List<String>): List<TerminalLine> {
        val binaryName = if (cmd == "aria2") "aria2c" else cmd
        if (!binaryName.matches(Regex("^[a-zA-Z0-9._-]+$"))) {
            return listOf(TerminalLine("Invalid command name.", isError = true))
        }
        val exe = runtimeManager.resolveExecutable(binaryName)
            ?: return listOf(
                TerminalLine("Command '$cmd' is not installed in /MediaX/runtime/bin.", isError = true),
                TerminalLine("Install compatible binary in Engine Manager or type 'help' for built-in commands.")
            )

        return try {
            val processArgs = listOf(exe.absolutePath) + args
            val pb = ProcessBuilder(processArgs)
                .directory(currentDir)
                .redirectErrorStream(true)
            pb.environment().clear()
            pb.environment().putAll(runtimeManager.buildIsolatedEnvironment())

            val proc = pb.start()
            val finished = proc.waitFor(15, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return listOf(TerminalLine("Process timed out after 15s and was terminated.", isError = true))
            }
            val output = proc.inputStream.bufferedReader().readLines().take(200)
            val exitCode = proc.exitValue()
            val lines = output.map { TerminalLine(UrlSecurityValidator.redactSecretsForLog(it), isError = exitCode != 0) }.toMutableList()
            if (exitCode != 0) {
                lines.add(TerminalLine("Exited with code $exitCode", isError = true))
            }
            if (lines.isEmpty()) lines.add(TerminalLine("(exit $exitCode)"))
            lines
        } catch (e: Exception) {
            listOf(TerminalLine("Execution failed: ${e.message}", isError = true))
        }
    }

    private fun resolveSandboxPath(relativePath: String?): File? {
        if (relativePath.isNullOrBlank() || relativePath == ".") return currentDir
        val candidate = if (relativePath.startsWith("/")) {
            val stripped = relativePath.removePrefix("/MediaX").removePrefix("/")
            File(runtimeManager.rootDir, stripped)
        } else {
            File(currentDir, relativePath)
        }.canonicalFile
        val rootCanonical = runtimeManager.rootDir.canonicalFile
        return if (candidate.path == rootCanonical.path || candidate.path.startsWith(rootCanonical.path + File.separator)) {
            candidate
        } else {
            null
        }
    }

    private fun tokenizeArguments(input: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inSingle = false
        var inDouble = false
        for (ch in input) {
            when {
                ch == '\'' && !inDouble -> inSingle = !inSingle
                ch == '"' && !inSingle -> inDouble = !inDouble
                ch.isWhitespace() && !inSingle && !inDouble -> {
                    if (current.isNotEmpty()) {
                        result.add(current.toString())
                        current.clear()
                    }
                }
                else -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) result.add(current.toString())
        return result
    }
}
