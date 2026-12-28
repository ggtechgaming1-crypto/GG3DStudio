package com.ggtech.scultastudio.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ggtech.scultastudio.model.TermuxCommandResult
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

/**
 * Receives Termux RUN_COMMAND execution results via an explicit PendingIntent.
 */
class TermuxResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RESULT) return
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID) ?: return
        val deferred = pendingRequests.remove(requestId) ?: return

        val bundle = intent.getBundleExtra(EXTRA_RESULT_BUNDLE)
        if (bundle == null) {
            deferred.complete(
                TermuxCommandResult(
                    exitCode = -1,
                    stdout = "",
                    stderr = "",
                    launchError = "Termux returned an empty result bundle."
                )
            )
            return
        }

        val errCode = bundle.getInt("err", -1)
        val errMsg = bundle.getString("errmsg")
        val stdout = bundle.getString("stdout").orEmpty()
        val stderr = bundle.getString("stderr").orEmpty()
        val exitCode = bundle.getInt("exitCode", if (errCode > 0) errCode else 0)

        val formattedLaunchError = if (!errMsg.isNullOrBlank() && errCode > 0) {
            "Termux Error ($errCode): $errMsg"
        } else {
            null
        }

        deferred.complete(
            TermuxCommandResult(
                exitCode = exitCode,
                stdout = stdout,
                stderr = stderr,
                launchError = formattedLaunchError
            )
        )
    }

    companion object {
        const val ACTION_RESULT = "com.ggtech.scultastudio.TERMUX_RESULT"
        const val EXTRA_REQUEST_ID = "gg_request_id"
        private const val EXTRA_RESULT_BUNDLE = "result"

        private val pendingRequests = ConcurrentHashMap<String, CompletableDeferred<TermuxCommandResult>>()

        fun register(requestId: String): CompletableDeferred<TermuxCommandResult> {
            val deferred = CompletableDeferred<TermuxCommandResult>()
            pendingRequests[requestId] = deferred
            return deferred
        }

        fun unregister(requestId: String) {
            pendingRequests.remove(requestId)
        }
    }
}
