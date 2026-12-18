package com.example.core.termux

/**
 * Official Termux RUN_COMMAND API constants aligned with com.termux.shared.termux.TermuxConstants.
 */
object TermuxConstants {
    const val TERMUX_PACKAGE_NAME = "com.termux"
    const val TERMUX_APP_NAME = "Termux"
    const val PERMISSION_RUN_COMMAND = "com.termux.permission.RUN_COMMAND"

    const val TERMUX_FILES_DIR_PATH = "/data/data/com.termux/files"
    const val TERMUX_PREFIX_DIR_PATH = "$TERMUX_FILES_DIR_PATH/usr"
    const val TERMUX_BIN_PREFIX_DIR_PATH = "$TERMUX_PREFIX_DIR_PATH/bin"
    const val TERMUX_HOME_DIR_PATH = "$TERMUX_FILES_DIR_PATH/home"
    const val TERMUX_PROPERTIES_PATH = "$TERMUX_HOME_DIR_PATH/.termux/termux.properties"

    const val MEDIAX_TERMUX_WORKSPACE = "$TERMUX_HOME_DIR_PATH/.mediax"
    const val MEDIAX_TERMUX_SCRIPTS_DIR = "$MEDIAX_TERMUX_WORKSPACE/scripts"
    const val MEDIAX_TERMUX_TASKS_DIR = "$MEDIAX_TERMUX_WORKSPACE/tasks"
    const val MEDIAX_TERMUX_LOGS_DIR = "$MEDIAX_TERMUX_WORKSPACE/logs"
    const val MEDIAX_TERMUX_VAULT_DIR = "$MEDIAX_TERMUX_WORKSPACE/vault"
    const val MEDIAX_SHARED_DOWNLOAD_DIR = "$TERMUX_HOME_DIR_PATH/storage/shared/Download/MediaX"

    const val BASH_PATH = "$TERMUX_BIN_PREFIX_DIR_PATH/bash"
    const val SH_PATH = "$TERMUX_BIN_PREFIX_DIR_PATH/sh"
    const val ENV_PATH = "$TERMUX_BIN_PREFIX_DIR_PATH/env"

    const val PROPERTY_ALLOW_EXTERNAL_APPS = "allow-external-apps=true"

    object RunCommandService {
        const val SERVICE_NAME = "com.termux.app.RunCommandService"
        const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"

        const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
        const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
        const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
        const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
        const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"
        const val EXTRA_PENDING_INTENT = "com.termux.RUN_COMMAND_PENDING_INTENT"

        const val VALUE_SESSION_ACTION_NO_SWITCH = "0"
        const val VALUE_SESSION_ACTION_KEEP_OPEN = "1"
    }

    object TermuxServiceResult {
        const val EXTRA_PLUGIN_RESULT_BUNDLE = "result"
        const val EXTRA_PLUGIN_RESULT_BUNDLE_STDOUT = "stdout"
        const val EXTRA_PLUGIN_RESULT_BUNDLE_STDERR = "stderr"
        const val EXTRA_PLUGIN_RESULT_BUNDLE_EXIT_CODE = "exitCode"
        const val EXTRA_PLUGIN_RESULT_BUNDLE_ERR = "err"
        const val EXTRA_PLUGIN_RESULT_BUNDLE_ERRMSG = "errmsg"
    }
}
