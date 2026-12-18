package com.example.core.termux

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.core.security.UrlSecurityValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

enum class TermuxConnectionState {
    NOT_INSTALLED,
    PERMISSION_REQUIRED,
    EXTERNAL_APPS_DISABLED,
    CONNECTED_UNVERIFIED,
    CONNECTED_READY,
    DISCONNECTED,
    ERROR
}

enum class TermuxToolInstallState {
    INSTALLED_IN_TERMUX,
    NOT_INSTALLED,
    CHECKING,
    INSTALLING,
    UPDATE_AVAILABLE,
    ERROR,
    UNSUPPORTED_ARCH
}

data class TermuxToolStatus(
    val toolId: String,
    val executableName: String,
    val installState: TermuxToolInstallState,
    val resolvedPath: String? = null,
    val version: String = "Not Installed",
    val isHealthy: Boolean = false,
    val note: String = ""
)

data class TermuxEnvironmentSnapshot(
    val isTermuxInstalled: Boolean = false,
    val termuxVersionName: String = "Not installed",
    val termuxVersionCode: Long = 0L,
    val isRunCommandServiceAvailable: Boolean = false,
    val hasRunCommandPermission: Boolean = false,
    val isUserAuthorized: Boolean = false,
    val allowExternalAppsEnabled: Boolean? = null,
    val sharedStorageConfigured: Boolean? = null,
    val supervisorInstalled: Boolean? = null,
    val deviceArch: String = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a",
    val termuxArch: String? = null,
    val connectionState: TermuxConnectionState = TermuxConnectionState.NOT_INSTALLED,
    val lastHealthCheckAt: Long = 0L,
    val lastError: String? = null,
    val tools: Map<String, TermuxToolStatus> = emptyMap()
)

class TermuxConnectionManager(private val context: Context) {

    private val _snapshot = MutableStateFlow(TermuxEnvironmentSnapshot())
    val snapshot: StateFlow<TermuxEnvironmentSnapshot> = _snapshot.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private var userAuthorized: Boolean = false
    private var manuallyDisconnected: Boolean = false

    fun setUserAuthorized(authorized: Boolean) {
        userAuthorized = authorized
        refreshLocalStatus()
    }

    fun refreshLocalStatus(): TermuxEnvironmentSnapshot {
        val pm = context.packageManager
        val pkgInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(TermuxConstants.TERMUX_PACKAGE_NAME, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(TermuxConstants.TERMUX_PACKAGE_NAME, 0)
            }
        }.getOrNull()

        val installed = pkgInfo != null
        val versionName = pkgInfo?.versionName ?: "Not installed"
        val versionCode = if (pkgInfo != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode
            else @Suppress("DEPRECATION") pkgInfo.versionCode.toLong()
        } else 0L

        val serviceIntent = Intent(TermuxConstants.RunCommandService.ACTION_RUN_COMMAND).apply {
            setClassName(TermuxConstants.TERMUX_PACKAGE_NAME, TermuxConstants.RunCommandService.SERVICE_NAME)
        }
        val serviceResolved = if (installed) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.resolveService(serviceIntent, PackageManager.ResolveInfoFlags.of(0)) != null
                } else {
                    @Suppress("DEPRECATION")
                    pm.resolveService(serviceIntent, 0) != null
                }
            }.getOrDefault(false)
        } else false

        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            TermuxConstants.PERMISSION_RUN_COMMAND
        ) == PackageManager.PERMISSION_GRANTED

        val prev = _snapshot.value
        val state = when {
            !installed -> TermuxConnectionState.NOT_INSTALLED
            !hasPerm -> TermuxConnectionState.PERMISSION_REQUIRED
            manuallyDisconnected -> TermuxConnectionState.DISCONNECTED
            prev.allowExternalAppsEnabled == false -> TermuxConnectionState.EXTERNAL_APPS_DISABLED
            prev.connectionState == TermuxConnectionState.CONNECTED_READY && userAuthorized -> TermuxConnectionState.CONNECTED_READY
            else -> TermuxConnectionState.CONNECTED_UNVERIFIED
        }

        val updated = prev.copy(
            isTermuxInstalled = installed,
            termuxVersionName = versionName,
            termuxVersionCode = versionCode,
            isRunCommandServiceAvailable = serviceResolved,
            hasRunCommandPermission = hasPerm,
            isUserAuthorized = userAuthorized,
            deviceArch = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            connectionState = state
        )
        _snapshot.value = updated
        return updated
    }

    fun disconnect() {
        manuallyDisconnected = true
        _snapshot.value = _snapshot.value.copy(
            connectionState = TermuxConnectionState.DISCONNECTED
        )
        appendLog("Termux backend disconnected by user.")
    }

    suspend fun reconnect(): TermuxEnvironmentSnapshot {
        manuallyDisconnected = false
        refreshLocalStatus()
        return checkRuntimeHealth()
    }

    fun buildRunCommandIntent(
        requestId: String,
        commandPath: String,
        arguments: Array<String>,
        workdir: String = TermuxConstants.TERMUX_HOME_DIR_PATH,
        background: Boolean = true,
        sessionAction: String = TermuxConstants.RunCommandService.VALUE_SESSION_ACTION_NO_SWITCH
    ): Intent {
        val resultServiceIntent = Intent(context, TermuxResultService::class.java).apply {
            putExtra(TermuxResultBus.EXTRA_REQUEST_ID, requestId)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val pendingIntent = PendingIntent.getService(
            context,
            requestId.hashCode(),
            resultServiceIntent,
            flags
        )

        return Intent(TermuxConstants.RunCommandService.ACTION_RUN_COMMAND).apply {
            setClassName(TermuxConstants.TERMUX_PACKAGE_NAME, TermuxConstants.RunCommandService.SERVICE_NAME)
            putExtra(TermuxConstants.RunCommandService.EXTRA_COMMAND_PATH, commandPath)
            putExtra(TermuxConstants.RunCommandService.EXTRA_ARGUMENTS, arguments)
            putExtra(TermuxConstants.RunCommandService.EXTRA_WORKDIR, workdir)
            putExtra(TermuxConstants.RunCommandService.EXTRA_BACKGROUND, background)
            putExtra(TermuxConstants.RunCommandService.EXTRA_SESSION_ACTION, sessionAction)
            putExtra(TermuxConstants.RunCommandService.EXTRA_PENDING_INTENT, pendingIntent)
        }
    }

    suspend fun executeAuthorizedCommand(
        commandPath: String,
        arguments: Array<String>,
        workdir: String = TermuxConstants.TERMUX_HOME_DIR_PATH,
        background: Boolean = true,
        timeoutMs: Long = 20_000L
    ): TermuxCommandResult = withContext(Dispatchers.IO) {
        val status = refreshLocalStatus()
        if (!status.isTermuxInstalled) {
            return@withContext TermuxCommandResult(
                requestId = "",
                exitCode = -1,
                stdout = "",
                stderr = "",
                errorMessage = "Termux (com.termux) is not installed on this device."
            )
        }
        if (!status.hasRunCommandPermission) {
            return@withContext TermuxCommandResult(
                requestId = "",
                exitCode = -1,
                stdout = "",
                stderr = "",
                errorMessage = "Missing com.termux.permission.RUN_COMMAND permission."
            )
        }
        if (!userAuthorized) {
            return@withContext TermuxCommandResult(
                requestId = "",
                exitCode = -1,
                stdout = "",
                stderr = "",
                errorMessage = "Termux execution is awaiting user authorization in Setup Wizard."
            )
        }

        val requestId = UUID.randomUUID().toString()
        val deferred = TermuxResultBus.register(requestId)
        val intent = buildRunCommandIntent(
            requestId = requestId,
            commandPath = commandPath,
            arguments = arguments,
            workdir = workdir,
            background = background
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        } catch (se: SecurityException) {
            TermuxResultBus.unregister(requestId)
            appendLog("SecurityException invoking Termux RUN_COMMAND: ${se.message}")
            return@withContext TermuxCommandResult(
                requestId = requestId,
                exitCode = -1,
                stdout = "",
                stderr = "",
                errorMessage = "Permission denied by Android/Termux. Ensure RUN_COMMAND is granted and allow-external-apps=true is set."
            )
        } catch (e: Exception) {
            TermuxResultBus.unregister(requestId)
            appendLog("Failed to start Termux RunCommandService: ${e.message}")
            return@withContext TermuxCommandResult(
                requestId = requestId,
                exitCode = -1,
                stdout = "",
                stderr = "",
                errorMessage = e.message ?: "Unable to reach Termux RunCommandService."
            )
        }

        val result = withTimeoutOrNull(timeoutMs) { deferred.await() }
        if (result == null) {
            TermuxResultBus.unregister(requestId)
            appendLog("Termux command timed out after ${timeoutMs}ms (${commandPath.substringAfterLast('/')}).")
            return@withContext TermuxCommandResult(
                requestId = requestId,
                exitCode = -1,
                stdout = "",
                stderr = "",
                timedOut = true,
                errorMessage = "Termux did not return a result in time. Verify allow-external-apps=true in ~/.termux/termux.properties and disable battery optimization for Termux."
            )
        }

        val errCombined = listOfNotNull(result.errorMessage, result.stderr.takeIf { it.isNotBlank() }).joinToString(" ")
        if (errCombined.contains("allow-external-apps", ignoreCase = true)) {
            _snapshot.value = _snapshot.value.copy(
                allowExternalAppsEnabled = false,
                connectionState = TermuxConnectionState.EXTERNAL_APPS_DISABLED,
                lastError = "Termux blocked external execution because allow-external-apps=true is not enabled."
            )
        }
        result
    }

    /**
     * Runs a fixed, read-only health & executable discovery probe inside Termux.
     */
    suspend fun checkRuntimeHealth(): TermuxEnvironmentSnapshot = withContext(Dispatchers.IO) {
        val base = refreshLocalStatus()
        if (!base.isTermuxInstalled || !base.hasRunCommandPermission || !userAuthorized) {
            return@withContext base
        }

        markToolsChecking()

        val probeScript = """
            echo "ARCH=$(uname -m)"
            if grep -Eq '^[[:space:]]*allow-external-apps[[:space:]]*=[[:space:]]*true' "${'$'}HOME/.termux/termux.properties" 2>/dev/null; then
              echo "EXT_APPS=1"
            else
              echo "EXT_APPS=0"
            fi
            if [ -d "${'$'}HOME/storage/shared" ]; then echo "STORAGE=1"; else echo "STORAGE=0"; fi
            if [ -x "${'$'}HOME/.mediax/scripts/mediax_supervisor.sh" ]; then echo "SUPERVISOR=1"; else echo "SUPERVISOR=0"; fi
            for tool in python ffmpeg ffprobe yt-dlp aria2c gallery-dl streamlink lux you-get wget curl; do
              p="${'$'}(command -v "${'$'}tool" 2>/dev/null || true)"
              if [ -n "${'$'}p" ] && [ -x "${'$'}p" ]; then
                case "${'$'}tool" in
                  ffmpeg|ffprobe) v="${'$'}("${'$'}p" -version 2>/dev/null | head -n 1)" ;;
                  aria2c) v="${'$'}("${'$'}p" --version 2>/dev/null | head -n 1)" ;;
                  lux) v="${'$'}("${'$'}p" -v 2>/dev/null | head -n 1)" ;;
                  *) v="${'$'}("${'$'}p" --version 2>/dev/null | head -n 1)" ;;
                esac
                echo "TOOL|${'$'}tool|1|${'$'}p|${'$'}v"
              else
                echo "TOOL|${'$'}tool|0||"
              fi
            done
        """.trimIndent()

        val result = executeAuthorizedCommand(
            commandPath = TermuxConstants.BASH_PATH,
            arguments = arrayOf("-lc", probeScript),
            background = true,
            timeoutMs = 20_000L
        )

        if (!result.errorMessage.isNullOrBlank() || result.timedOut) {
            val isExtAppsError = result.errorMessage?.contains("allow-external-apps", ignoreCase = true) == true
            val updated = _snapshot.value.copy(
                allowExternalAppsEnabled = if (isExtAppsError) false else _snapshot.value.allowExternalAppsEnabled,
                connectionState = if (isExtAppsError) TermuxConnectionState.EXTERNAL_APPS_DISABLED else TermuxConnectionState.ERROR,
                lastHealthCheckAt = System.currentTimeMillis(),
                lastError = result.errorMessage
            )
            _snapshot.value = updated
            appendLog("Health check error: ${result.errorMessage}")
            return@withContext updated
        }

        var termuxArch: String? = null
        var extApps = false
        var storageReady = false
        var supervisorReady = false
        val toolMap = linkedMapOf<String, TermuxToolStatus>()

        for (rawLine in result.stdout.lines()) {
            val line = rawLine.trim()
            when {
                line.startsWith("ARCH=") -> termuxArch = line.removePrefix("ARCH=")
                line.startsWith("EXT_APPS=") -> extApps = line.removePrefix("EXT_APPS=") == "1"
                line.startsWith("STORAGE=") -> storageReady = line.removePrefix("STORAGE=") == "1"
                line.startsWith("SUPERVISOR=") -> supervisorReady = line.removePrefix("SUPERVISOR=") == "1"
                line.startsWith("TOOL|") -> {
                    val parts = line.split("|", limit = 5)
                    val exe = parts.getOrNull(1).orEmpty()
                    val found = parts.getOrNull(2) == "1"
                    val path = parts.getOrNull(3)?.takeIf { it.isNotBlank() }
                    val version = parts.getOrNull(4)?.takeIf { it.isNotBlank() } ?: if (found) "Installed" else "Not Installed"
                    val id = if (exe == "aria2c") "aria2" else exe
                    toolMap[id] = TermuxToolStatus(
                        toolId = id,
                        executableName = exe,
                        installState = if (found) TermuxToolInstallState.INSTALLED_IN_TERMUX else TermuxToolInstallState.NOT_INSTALLED,
                        resolvedPath = path,
                        version = version.take(48),
                        isHealthy = found,
                        note = if (found) "Verified in Termux ($path)" else "Not installed in Termux"
                    )
                }
            }
        }

        val finalState = when {
            !extApps -> TermuxConnectionState.EXTERNAL_APPS_DISABLED
            else -> TermuxConnectionState.CONNECTED_READY
        }

        val updated = _snapshot.value.copy(
            allowExternalAppsEnabled = extApps,
            sharedStorageConfigured = storageReady,
            supervisorInstalled = supervisorReady,
            termuxArch = termuxArch,
            connectionState = finalState,
            lastHealthCheckAt = System.currentTimeMillis(),
            lastError = if (!extApps) "allow-external-apps=true not detected in ~/.termux/termux.properties" else null,
            tools = toolMap
        )
        _snapshot.value = updated
        appendLog("Termux health check: state=$finalState, arch=$termuxArch, toolsReady=${toolMap.values.count { it.isHealthy }}/${toolMap.size}")
        updated
    }

    private fun markToolsChecking() {
        val current = _snapshot.value.tools
        if (current.isEmpty()) return
        _snapshot.value = _snapshot.value.copy(
            tools = current.mapValues { (_, v) ->
                v.copy(installState = TermuxToolInstallState.CHECKING)
            }
        )
    }

    fun getToolStatus(engineId: String): TermuxToolStatus? = _snapshot.value.tools[engineId]

    fun openTermuxApp(): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(TermuxConstants.TERMUX_PACKAGE_NAME)
            ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    fun openAppInfoForMediaX() {
        openPackageAppInfo(context.packageName)
    }

    fun openAppInfoForTermux() {
        openPackageAppInfo(TermuxConstants.TERMUX_PACKAGE_NAME)
    }

    private fun openPackageAppInfo(pkg: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", pkg, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun openBatteryOptimizationSettings() {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun appendLog(message: String) {
        val safe = UrlSecurityValidator.redactSecretsForLog(message)
        val ts = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        _logs.value = (_logs.value + "$ts | $safe").takeLast(200)
    }
}
