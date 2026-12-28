package com.ggtech.scultastudio.data

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import com.ggtech.scultastudio.model.TermuxCommandResult
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

class TermuxBridge(private val context: Context) {

    private val requestCodeGen = AtomicInteger(1000)

    fun isTermuxInstalled(): Boolean = try {
        context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    } catch (_: Exception) {
        false
    }

    fun hasRunCommandPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, PERMISSION_RUN_COMMAND) ==
            PackageManager.PERMISSION_GRANTED

    fun hasStorageAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    suspend fun runCommand(
        shellCommand: String,
        timeoutSec: Int = 90
    ): TermuxCommandResult {
        if (!isTermuxInstalled()) {
            return TermuxCommandResult(
                exitCode = -1,
                stdout = "",
                stderr = "",
                launchError = "Termux ऐप इंस्टॉल नहीं मिला (F-Droid वाला Termux उपयोग करें)।"
            )
        }
        if (!hasRunCommandPermission()) {
            return TermuxCommandResult(
                exitCode = -1,
                stdout = "",
                stderr = "",
                launchError = "Termux RUN_COMMAND परमिशन नहीं मिली। Settings में जाकर 'Termux Perm' पर टैप करें।"
            )
        }

        val requestId = UUID.randomUUID().toString()
        val deferred = TermuxResultReceiver.register(requestId)

        val resultIntent = Intent(context, TermuxResultReceiver::class.java).apply {
            action = TermuxResultReceiver.ACTION_RESULT
            putExtra(TermuxResultReceiver.EXTRA_REQUEST_ID, requestId)
        }

        val pendingFlags = PendingIntent.FLAG_ONE_SHOT or
            PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCodeGen.incrementAndGet(),
            resultIntent,
            pendingFlags
        )

        val wrapped = "export PATH=/data/data/com.termux/files/usr/bin:\$PATH; $shellCommand"

        val serviceIntent = Intent().apply {
            action = ACTION_RUN_COMMAND
            component = ComponentName(TERMUX_PACKAGE, TERMUX_RUN_SERVICE)
            putExtra(EXTRA_COMMAND_PATH, TERMUX_BASH_PATH)
            putExtra(EXTRA_ARGUMENTS, arrayOf("-lc", wrapped))
            putExtra(EXTRA_WORKDIR, TERMUX_HOME)
            putExtra(EXTRA_BACKGROUND, true)
            putExtra(EXTRA_SESSION_ACTION, "0")
            putExtra(EXTRA_PENDING_INTENT, pendingIntent)
        }

        return try {
            try {
                context.startService(serviceIntent)
            } catch (e: SecurityException) {
                TermuxResultReceiver.unregister(requestId)
                return TermuxCommandResult(
                    exitCode = -1,
                    stdout = "",
                    stderr = "",
                    launchError = "Termux SecurityException: ~/.termux/termux.properties में allow-external-apps=true सेट करके termux-reload-settings चलाएँ। (${e.message})"
                )
            } catch (e: Exception) {
                TermuxResultReceiver.unregister(requestId)
                return TermuxCommandResult(
                    exitCode = -1,
                    stdout = "",
                    stderr = "",
                    launchError = "Termux सर्विस स्टार्ट नहीं हुई: ${e.message}"
                )
            }

            withTimeoutOrNull(timeoutSec * 1000L) {
                deferred.await()
            } ?: TermuxCommandResult(
                exitCode = -2,
                stdout = "",
                stderr = "",
                launchError = "Termux कमांड टाइमआउट (${timeoutSec}s)। चेक करें कि allow-external-apps=true है और Termux बैकग्राउंड में किल नहीं हुआ।"
            )
        } finally {
            TermuxResultReceiver.unregister(requestId)
        }
    }

    suspend fun runDiagnostics(): TermuxCommandResult {
        val diagCmd = """
            echo "=== Termux Environment ==="
            whoami
            echo "Node: $(command -v node || echo MISSING) $(node -v 2>/dev/null || true)"
            echo "NPM: $(command -v npm || echo MISSING)"
            echo "Sculta: $(command -v sculta || command -v sculta-3d || echo MISSING)"
            if command -v sculta >/dev/null 2>&1; then
              echo "--- sculta --help ---"
              sculta --help 2>&1 | head -n 25
            elif command -v sculta-3d >/dev/null 2>&1; then
              echo "--- sculta-3d --help ---"
              sculta-3d --help 2>&1 | head -n 25
            fi
        """.trimIndent()
        return runCommand(diagCmd, timeoutSec = 30)
    }

    companion object {
        const val TERMUX_PACKAGE = "com.termux"
        const val PERMISSION_RUN_COMMAND = "com.termux.permission.RUN_COMMAND"

        private const val TERMUX_RUN_SERVICE = "com.termux.app.RunCommandService"
        private const val TERMUX_BASH_PATH = "/data/data/com.termux/files/usr/bin/bash"
        private const val TERMUX_HOME = "/data/data/com.termux/files/home"

        private const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
        private const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
        private const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
        private const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
        private const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
        private const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"
        private const val EXTRA_PENDING_INTENT = "com.termux.RUN_COMMAND_PENDING_INTENT"

        const val TERMUX_SETUP_SNIPPET =
            "termux-setup-storage && pkg update -y && pkg install -y nodejs && npm install -g sculta-3d && mkdir -p ~/.termux && grep -q '^allow-external-apps=true' ~/.termux/termux.properties 2>/dev/null || echo 'allow-external-apps=true' >> ~/.termux/termux.properties && termux-reload-settings"
    }
}
