package com.example.core.termux

import android.app.Service
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

data class TermuxCommandResult(
    val requestId: String,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val errorCode: Int = 0,
    val errorMessage: String? = null,
    val timedOut: Boolean = false
) {
    val isSuccess: Boolean
        get() = !timedOut && errorCode == 0 && errorMessage.isNullOrBlank() && exitCode == 0
}

object TermuxResultBus {
    const val EXTRA_REQUEST_ID = "mediax_termux_request_id"

    private val pending = ConcurrentHashMap<String, CompletableDeferred<TermuxCommandResult>>()

    fun register(requestId: String): CompletableDeferred<TermuxCommandResult> {
        val deferred = CompletableDeferred<TermuxCommandResult>()
        pending[requestId] = deferred
        return deferred
    }

    fun unregister(requestId: String) {
        pending.remove(requestId)
    }

    fun complete(requestId: String, result: TermuxCommandResult) {
        pending.remove(requestId)?.complete(result)
    }
}

class TermuxResultService : Service() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent != null) {
            val requestId = intent.getStringExtra(TermuxResultBus.EXTRA_REQUEST_ID).orEmpty()
            val bundle = intent.getBundleExtra(TermuxConstants.TermuxServiceResult.EXTRA_PLUGIN_RESULT_BUNDLE)
            if (requestId.isNotBlank()) {
                val stdout = bundle?.getString(TermuxConstants.TermuxServiceResult.EXTRA_PLUGIN_RESULT_BUNDLE_STDOUT).orEmpty()
                val stderr = bundle?.getString(TermuxConstants.TermuxServiceResult.EXTRA_PLUGIN_RESULT_BUNDLE_STDERR).orEmpty()
                val exitCode = bundle?.getInt(TermuxConstants.TermuxServiceResult.EXTRA_PLUGIN_RESULT_BUNDLE_EXIT_CODE, -1) ?: -1
                val err = bundle?.getInt(TermuxConstants.TermuxServiceResult.EXTRA_PLUGIN_RESULT_BUNDLE_ERR, 0) ?: 0
                val errmsg = bundle?.getString(TermuxConstants.TermuxServiceResult.EXTRA_PLUGIN_RESULT_BUNDLE_ERRMSG)

                TermuxResultBus.complete(
                    requestId,
                    TermuxCommandResult(
                        requestId = requestId,
                        exitCode = exitCode,
                        stdout = stdout,
                        stderr = stderr,
                        errorCode = err,
                        errorMessage = errmsg
                    )
                )
            }
        }
        stopSelfResult(startId)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
