package com.example.core.termux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class TermuxPackageSpec(
    val id: String,
    val displayName: String,
    val category: String,
    val executableName: String,
    val description: String
)

class TermuxPackageManager(
    private val connectionManager: TermuxConnectionManager
) {
    private val _isInstalling = MutableStateFlow(false)
    val isInstalling: StateFlow<Boolean> = _isInstalling.asStateFlow()

    private val _installLogs = MutableStateFlow<List<String>>(emptyList())
    val installLogs: StateFlow<List<String>> = _installLogs.asStateFlow()

    val coreSystemPackages: List<TermuxPackageSpec> = listOf(
        TermuxPackageSpec("python", "Python", "Runtime", "python", "Python interpreter required for yt-dlp & gallery-dl"),
        TermuxPackageSpec("ffmpeg", "FFmpeg / FFprobe", "Media Processor", "ffmpeg", "Audio/video merging, remuxing, transcoding & inspection"),
        TermuxPackageSpec("aria2", "aria2", "Downloader", "aria2c", "Multi-connection HTTP/HTTPS/FTP downloader"),
        TermuxPackageSpec("curl", "cURL", "Transfer", "curl", "HTTP transfer & stream diagnostics"),
        TermuxPackageSpec("wget", "Wget", "Transfer", "wget", "Direct & recursive HTTP/FTP transfer"),
        TermuxPackageSpec("git", "Git", "Tooling", "git", "Source repository utility"),
        TermuxPackageSpec("jq", "jq", "JSON", "jq", "Structured JSON processor for manifests"),
        TermuxPackageSpec("openssl", "OpenSSL", "TLS", "openssl", "TLS certificates & cryptographic tooling"),
        TermuxPackageSpec("nodejs", "Node.js", "JS Runtime", "node", "JavaScript runtime for extractor challenges")
    )

    val pythonTools: List<TermuxPackageSpec> = listOf(
        TermuxPackageSpec("yt-dlp", "yt-dlp", "Extractor", "yt-dlp", "Primary video/audio & playlist extractor"),
        TermuxPackageSpec("gallery-dl", "gallery-dl", "Gallery", "gallery-dl", "Image gallery & album downloader"),
        TermuxPackageSpec("streamlink", "Streamlink", "Live Stream", "streamlink", "Live stream quality extractor"),
        TermuxPackageSpec("you-get", "you-get", "Extractor", "you-get", "Alternative media stream extractor")
    )

    val additionalEngines: List<TermuxPackageSpec> = listOf(
        TermuxPackageSpec("lux", "Lux", "Extractor", "lux", "Go-based media downloader (installed when repository/arch supports it)")
    )

    private val allowedPackageIds: Set<String> =
        (coreSystemPackages + pythonTools + additionalEngines).map { it.id }.toSet()

    /**
     * Exact user-visible first-time setup command to run inside Termux.
     * Configures allow-external-apps=true, runs termux-setup-storage, creates shared folders,
     * and writes MediaX's fixed package & supervisor scripts into ~/.mediax/scripts/.
     */
    fun buildCopyableSetupCommand(): String {
        return "mkdir -p ~/.termux ~/.mediax/scripts ~/.mediax/tasks ~/.mediax/logs ~/storage/shared/Download/MediaX && " +
            "(grep -Eq '^\\s*allow-external-apps\\s*=\\s*true' ~/.termux/termux.properties 2>/dev/null || echo 'allow-external-apps=true' >> ~/.termux/termux.properties) && " +
            "termux-setup-storage && termux-reload-settings"
    }

    /**
     * Ensures ~/.mediax/scripts/mediax_pkg.sh and mediax_supervisor.sh exist on Termux side.
     * Called only after explicit user authorization via RUN_COMMAND.
     */
    suspend fun installSupervisorScripts(): Boolean = withContext(Dispatchers.IO) {
        val pkgScriptB64 = android.util.Base64.encodeToString(
            buildTermuxPkgScript().toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP
        )
        val supScriptB64 = android.util.Base64.encodeToString(
            buildSupervisorScript().toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP
        )

        val setupCmd = """
            mkdir -p "${TermuxConstants.MEDIAX_TERMUX_SCRIPTS_DIR}" "${TermuxConstants.MEDIAX_TERMUX_TASKS_DIR}" "${TermuxConstants.MEDIAX_TERMUX_LOGS_DIR}" "${TermuxConstants.MEDIAX_SHARED_DOWNLOAD_DIR}"
            echo "$pkgScriptB64" | base64 -d > "${TermuxConstants.MEDIAX_TERMUX_SCRIPTS_DIR}/mediax_pkg.sh"
            echo "$supScriptB64" | base64 -d > "${TermuxConstants.MEDIAX_TERMUX_SCRIPTS_DIR}/mediax_supervisor.sh"
            chmod 700 "${TermuxConstants.MEDIAX_TERMUX_SCRIPTS_DIR}/mediax_pkg.sh" "${TermuxConstants.MEDIAX_TERMUX_SCRIPTS_DIR}/mediax_supervisor.sh"
            echo "SCRIPTS_READY"
        """.trimIndent()

        val res = connectionManager.executeAuthorizedCommand(
            commandPath = TermuxConstants.BASH_PATH,
            arguments = arrayOf("-lc", setupCmd),
            background = true,
            timeoutMs = 15_000L
        )
        val ok = res.isSuccess && res.stdout.contains("SCRIPTS_READY")
        appendInstallLog(if (ok) "Supervisor & package scripts verified in ~/.mediax/scripts/" else "Failed to deploy supervisor scripts: ${res.errorMessage ?: res.stderr}")
        ok
    }

    suspend fun installPackages(selectedIds: List<String>): TermuxCommandResult = withContext(Dispatchers.IO) {
        val safeIds = selectedIds.filter { it in allowedPackageIds }.distinct()
        if (safeIds.isEmpty()) {
            return@withContext TermuxCommandResult("", -1, "", "", errorMessage = "No valid packages selected.")
        }
        _isInstalling.value = true
        try {
            installSupervisorScripts()
            appendInstallLog("Installing in Termux: ${safeIds.joinToString(", ")}")
            val res = connectionManager.executeAuthorizedCommand(
                commandPath = "${TermuxConstants.MEDIAX_TERMUX_SCRIPTS_DIR}/mediax_pkg.sh",
                arguments = (listOf("install") + safeIds).toTypedArray(),
                background = true,
                timeoutMs = 180_000L
            )
            logCommandOutput("install", res)
            connectionManager.checkRuntimeHealth()
            res
        } finally {
            _isInstalling.value = false
        }
    }

    suspend fun installAllPackages(): TermuxCommandResult {
        val allIds = (coreSystemPackages + pythonTools + additionalEngines).map { it.id }
        return installPackages(allIds)
    }

    suspend fun updateAllPackages(): TermuxCommandResult = withContext(Dispatchers.IO) {
        _isInstalling.value = true
        try {
            installSupervisorScripts()
            appendInstallLog("Updating all Termux packages & Python engines…")
            val res = connectionManager.executeAuthorizedCommand(
                commandPath = "${TermuxConstants.MEDIAX_TERMUX_SCRIPTS_DIR}/mediax_pkg.sh",
                arguments = arrayOf("update-all"),
                background = true,
                timeoutMs = 180_000L
            )
            logCommandOutput("update-all", res)
            connectionManager.checkRuntimeHealth()
            res
        } finally {
            _isInstalling.value = false
        }
    }

    suspend fun updateSinglePackage(packageId: String): TermuxCommandResult = withContext(Dispatchers.IO) {
        if (packageId !in allowedPackageIds) {
            return@withContext TermuxCommandResult("", -1, "", "", errorMessage = "Unknown package: $packageId")
        }
        _isInstalling.value = true
        try {
            installSupervisorScripts()
            appendInstallLog("Updating $packageId in Termux…")
            val res = connectionManager.executeAuthorizedCommand(
                commandPath = "${TermuxConstants.MEDIAX_TERMUX_SCRIPTS_DIR}/mediax_pkg.sh",
                arguments = arrayOf("update", packageId),
                background = true,
                timeoutMs = 120_000L
            )
            logCommandOutput("update:$packageId", res)
            connectionManager.checkRuntimeHealth()
            res
        } finally {
            _isInstalling.value = false
        }
    }

    suspend fun repairEnvironment(): TermuxCommandResult = withContext(Dispatchers.IO) {
        _isInstalling.value = true
        try {
            installSupervisorScripts()
            appendInstallLog("Running dpkg/pkg repair in Termux…")
            val res = connectionManager.executeAuthorizedCommand(
                commandPath = "${TermuxConstants.MEDIAX_TERMUX_SCRIPTS_DIR}/mediax_pkg.sh",
                arguments = arrayOf("repair"),
                background = true,
                timeoutMs = 120_000L
            )
            logCommandOutput("repair", res)
            connectionManager.checkRuntimeHealth()
            res
        } finally {
            _isInstalling.value = false
        }
    }

    private fun logCommandOutput(action: String, res: TermuxCommandResult) {
        res.stdout.lines().filter { it.isNotBlank() }.takeLast(40).forEach {
            appendInstallLog("[$action] $it")
        }
        if (res.stderr.isNotBlank()) {
            res.stderr.lines().filter { it.isNotBlank() }.takeLast(20).forEach {
                appendInstallLog("[$action:err] $it")
            }
        }
        if (!res.errorMessage.isNullOrBlank()) {
            appendInstallLog("[$action:error] ${res.errorMessage}")
        }
    }

    private fun appendInstallLog(line: String) {
        _installLogs.value = (_installLogs.value + line).takeLast(250)
        connectionManager.appendLog(line)
    }

    private fun buildTermuxPkgScript(): String = """
        #!/data/data/com.termux/files/usr/bin/bash
        set -u
        ACTION="§{1:-verify}"
        shift || true
        LOG_FILE="§HOME/.mediax/logs/install.log"
        mkdir -p "§HOME/.mediax/logs"

        log() {
          echo "[§(date '+%H:%M:%S')] §*" | tee -a "§LOG_FILE"
        }

        pkg_available() {
          apt-cache show "§1" >/dev/null 2>&1
        }

        install_pkg() {
          local p="§1"
          local bin_name="§p"
          [ "§p" = "aria2" ] && bin_name="aria2c"
          [ "§p" = "nodejs" ] && bin_name="node"
          if command -v "§bin_name" >/dev/null 2>&1; then
            log "SKIP §p (already installed at §(command -v "§bin_name"))"
            return 0
          fi
          if pkg_available "§p"; then
            log "Installing Termux package: §p"
            pkg install -y "§p" >>"§LOG_FILE" 2>&1 || log "WARN: Failed to install §p"
          else
            log "UNAVAILABLE: §p not present in current Termux repository"
          fi
        }

        install_pip_tool() {
          local tool="§1"
          if command -v "§tool" >/dev/null 2>&1; then
            log "SKIP §tool (already installed)"
            return 0
          fi
          if ! command -v python >/dev/null 2>&1; then
            install_pkg python
          fi
          log "Installing Python tool: §tool"
          python -m pip install --upgrade "§tool" >>"§LOG_FILE" 2>&1 || log "WARN: pip install §tool failed"
        }

        case "§ACTION" in
          install)
            pkg update -y >>"§LOG_FILE" 2>&1 || true
            for target in "§@"; do
              case "§target" in
                python|ffmpeg|aria2|curl|wget|git|jq|openssl|nodejs|lux)
                  install_pkg "§target"
                  ;;
                yt-dlp|gallery-dl|streamlink|you-get)
                  install_pip_tool "§target"
                  ;;
                *)
                  log "REJECTED unknown package: §target"
                  ;;
              esac
            done
            ;;
          update)
            target="§{1:-}"
            case "§target" in
              yt-dlp|gallery-dl|streamlink|you-get)
                python -m pip install --upgrade "§target" >>"§LOG_FILE" 2>&1 || true
                ;;
              python|ffmpeg|aria2|curl|wget|git|jq|openssl|nodejs|lux)
                pkg upgrade -y "§target" >>"§LOG_FILE" 2>&1 || true
                ;;
            esac
            ;;
          update-all)
            pkg update -y >>"§LOG_FILE" 2>&1 || true
            pkg upgrade -y >>"§LOG_FILE" 2>&1 || true
            if command -v python >/dev/null 2>&1; then
              for pytool in yt-dlp gallery-dl streamlink you-get; do
                if command -v "§pytool" >/dev/null 2>&1; then
                  python -m pip install --upgrade "§pytool" >>"§LOG_FILE" 2>&1 || true
                fi
              done
            fi
            ;;
          repair)
            dpkg --configure -a >>"§LOG_FILE" 2>&1 || true
            pkg install -f -y >>"§LOG_FILE" 2>&1 || true
            ;;
        esac
        log "Action §ACTION finished."
    """.trimIndent().replace("§", "$")

    private fun buildSupervisorScript(): String = """
        #!/data/data/com.termux/files/usr/bin/bash
        set -u
        CMD="§{1:-status}"
        shift || true
        TASKS_DIR="§HOME/.mediax/tasks"
        VAULT_DIR="§HOME/.mediax/vault"
        mkdir -p "§TASKS_DIR" "§VAULT_DIR"

        case "§CMD" in
          start-yt-dlp)
            TASK_ID="§1"
            URL="§2"
            FORMAT_ARG="§3"
            OUT_TEMPLATE="§VAULT_DIR/§{TASK_ID}_§4.%(ext)s"
            PID_FILE="§TASKS_DIR/§{TASK_ID}.pid"
            LOG_FILE="§TASKS_DIR/§{TASK_ID}.log"
            STATUS_FILE="§TASKS_DIR/§{TASK_ID}.status"
            FILE_FILE="§TASKS_DIR/§{TASK_ID}.file"
            echo "RUNNING" > "§STATUS_FILE"
            (
              EXTRA_ARGS=""
              if command -v ffmpeg >/dev/null 2>&1; then
                EXTRA_ARGS="--merge-output-format mp4"
              fi
              yt-dlp --newline --no-exec --no-playlist §EXTRA_ARGS -f "§FORMAT_ARG" -o "§OUT_TEMPLATE" "§URL" >"§LOG_FILE" 2>&1
              RC=§?
              if [ "§RC" -eq 0 ]; then
                FOUND="§(find "§VAULT_DIR" -maxdepth 1 -type f -name "§{TASK_ID}_*" ! -name "*.part" ! -name "*.ytdl" | head -n 1)"
                [ -n "§FOUND" ] && echo "§FOUND" > "§FILE_FILE"
                echo "COMPLETED" > "§STATUS_FILE"
              else
                echo "FAILED:§RC" > "§STATUS_FILE"
              fi
            ) &
            echo §! > "§PID_FILE"
            echo "STARTED|§!"
            ;;
          start-aria2)
            TASK_ID="§1"
            URL="§2"
            OUT_NAME="§3"
            CONNS="§{4:-4}"
            PID_FILE="§TASKS_DIR/§{TASK_ID}.pid"
            LOG_FILE="§TASKS_DIR/§{TASK_ID}.log"
            STATUS_FILE="§TASKS_DIR/§{TASK_ID}.status"
            FILE_FILE="§TASKS_DIR/§{TASK_ID}.file"
            OUT_TARGET="§VAULT_DIR/§{TASK_ID}_§OUT_NAME"
            echo "§OUT_TARGET" > "§FILE_FILE"
            echo "RUNNING" > "§STATUS_FILE"
            (
              aria2c -c -x "§CONNS" -s "§CONNS" -d "§VAULT_DIR" -o "§{TASK_ID}_§OUT_NAME" "§URL" >"§LOG_FILE" 2>&1
              RC=§?
              [ "§RC" -eq 0 ] && echo "COMPLETED" > "§STATUS_FILE" || echo "FAILED:§RC" > "§STATUS_FILE"
            ) &
            echo §! > "§PID_FILE"
            echo "STARTED|§!"
            ;;
          start-cli)
            ENGINE="§1"
            TASK_ID="§2"
            URL="§3"
            OUT_NAME="§4"
            PID_FILE="§TASKS_DIR/§{TASK_ID}.pid"
            LOG_FILE="§TASKS_DIR/§{TASK_ID}.log"
            STATUS_FILE="§TASKS_DIR/§{TASK_ID}.status"
            FILE_FILE="§TASKS_DIR/§{TASK_ID}.file"
            echo "RUNNING" > "§STATUS_FILE"
            (
              case "§ENGINE" in
                gallery-dl)
                  TASK_VAULT="§VAULT_DIR/§TASK_ID"
                  mkdir -p "§TASK_VAULT"
                  echo "§TASK_VAULT" > "§FILE_FILE"
                  gallery-dl -D "§TASK_VAULT" "§URL" >"§LOG_FILE" 2>&1
                  ;;
                streamlink)
                  OUT_TARGET="§VAULT_DIR/§{TASK_ID}_§OUT_NAME"
                  echo "§OUT_TARGET" > "§FILE_FILE"
                  streamlink -o "§OUT_TARGET" "§URL" best >"§LOG_FILE" 2>&1
                  ;;
                wget)
                  OUT_TARGET="§VAULT_DIR/§{TASK_ID}_§OUT_NAME"
                  echo "§OUT_TARGET" > "§FILE_FILE"
                  wget -c -O "§OUT_TARGET" "§URL" >"§LOG_FILE" 2>&1
                  ;;
                curl)
                  OUT_TARGET="§VAULT_DIR/§{TASK_ID}_§OUT_NAME"
                  echo "§OUT_TARGET" > "§FILE_FILE"
                  curl -L -C - -o "§OUT_TARGET" "§URL" >"§LOG_FILE" 2>&1
                  ;;
                lux)
                  echo "§VAULT_DIR/§{TASK_ID}_§OUT_NAME" > "§FILE_FILE"
                  lux -o "§VAULT_DIR" -O "§{TASK_ID}_§OUT_NAME" "§URL" >"§LOG_FILE" 2>&1
                  ;;
                you-get)
                  echo "§VAULT_DIR/§{TASK_ID}_§OUT_NAME" > "§FILE_FILE"
                  you-get -o "§VAULT_DIR" -O "§{TASK_ID}_§OUT_NAME" "§URL" >"§LOG_FILE" 2>&1
                  ;;
              esac
              RC=§?
              [ "§RC" -eq 0 ] && echo "COMPLETED" > "§STATUS_FILE" || echo "FAILED:§RC" > "§STATUS_FILE"
            ) &
            echo §! > "§PID_FILE"
            echo "STARTED|§!"
            ;;
          status)
            TASK_ID="§1"
            STATUS_FILE="§TASKS_DIR/§{TASK_ID}.status"
            LOG_FILE="§TASKS_DIR/§{TASK_ID}.log"
            PID_FILE="§TASKS_DIR/§{TASK_ID}.pid"
            FILE_FILE="§TASKS_DIR/§{TASK_ID}.file"
            STATE="§(cat "§STATUS_FILE" 2>/dev/null || echo 'UNKNOWN')"
            PID="§(cat "§PID_FILE" 2>/dev/null || echo '')"
            OUT_PATH="§(cat "§FILE_FILE" 2>/dev/null || echo '')"
            LAST_LINE="§(tail -n 1 "§LOG_FILE" 2>/dev/null || echo '')"
            echo "§{STATE}|§{PID}|§{OUT_PATH}|§{LAST_LINE}"
            ;;
          save-to-gallery)
            SRC_PATH="§1"
            CATEGORY="§{2:-VIDEO}"
            case "§CATEGORY" in
              IMAGE) DEST_DIR="§HOME/storage/shared/Pictures/MediaX" ;;
              AUDIO) DEST_DIR="§HOME/storage/shared/Music/MediaX" ;;
              VIDEO) DEST_DIR="§HOME/storage/shared/Movies/MediaX" ;;
              *) DEST_DIR="§HOME/storage/shared/Download/MediaX" ;;
            esac
            mkdir -p "§DEST_DIR"
            if [ -d "§SRC_PATH" ]; then
              cp -r "§SRC_PATH"/* "§DEST_DIR/" 2>/dev/null || true
              command -v termux-media-scan >/dev/null 2>&1 && termux-media-scan -r "§DEST_DIR" >/dev/null 2>&1 || true
              echo "SAVED|§DEST_DIR"
            elif [ -f "§SRC_PATH" ]; then
              BASE="§(basename "§SRC_PATH")"
              DEST_FILE="§DEST_DIR/§BASE"
              cp "§SRC_PATH" "§DEST_FILE"
              command -v termux-media-scan >/dev/null 2>&1 && termux-media-scan "§DEST_FILE" >/dev/null 2>&1 || true
              echo "SAVED|§DEST_FILE"
            else
              echo "MISSING|§SRC_PATH"
              exit 1
            fi
            ;;
          delete-file)
            TARGET_PATH="§1"
            case "§TARGET_PATH" in
              "§VAULT_DIR"/*)
                rm -rf "§TARGET_PATH" 2>/dev/null || true
                echo "DELETED"
                ;;
              *)
                echo "REJECTED"
                exit 1
                ;;
            esac
            ;;
          pause)
            TASK_ID="§1"
            PID="§(cat "§TASKS_DIR/§{TASK_ID}.pid" 2>/dev/null || true)"
            [ -n "§PID" ] && kill -STOP "§PID" 2>/dev/null && echo "PAUSED" > "§TASKS_DIR/§{TASK_ID}.status"
            ;;
          resume)
            TASK_ID="§1"
            PID="§(cat "§TASKS_DIR/§{TASK_ID}.pid" 2>/dev/null || true)"
            [ -n "§PID" ] && kill -CONT "§PID" 2>/dev/null && echo "RUNNING" > "§TASKS_DIR/§{TASK_ID}.status"
            ;;
          cancel)
            TASK_ID="§1"
            PID="§(cat "§TASKS_DIR/§{TASK_ID}.pid" 2>/dev/null || true)"
            [ -n "§PID" ] && kill -TERM "§PID" 2>/dev/null || true
            echo "CANCELLED" > "§TASKS_DIR/§{TASK_ID}.status"
            ;;
          ffmpeg-merge)
            VIDEO_IN="§1"
            AUDIO_IN="§2"
            OUT_FILE="§3"
            ffmpeg -y -i "§VIDEO_IN" -i "§AUDIO_IN" -c copy "§OUT_FILE"
            ;;
          ffprobe-inspect)
            MEDIA_IN="§1"
            ffprobe -v quiet -print_format json -show_format -show_streams "§MEDIA_IN"
            ;;
          ytdlp-json)
            URL="§1"
            yt-dlp --dump-single-json --no-warnings --no-exec "§URL"
            ;;
        esac
    """.trimIndent().replace("§", "$")
}
