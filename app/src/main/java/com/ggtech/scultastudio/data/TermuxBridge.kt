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
                exitCode = -1, stdout = "", stderr = "",
                launchError = "Termux ऐप इंस्टॉल नहीं मिला (F-Droid वाला Termux उपयोग करें)।"
            )
        }
        if (!hasRunCommandPermission()) {
            return TermuxCommandResult(
                exitCode = -1, stdout = "", stderr = "",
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

        // Permanent fix for Termux background /usr/bin/env shebang (exit code 126):
        // Define a `sculta` shell helper that automatically invokes `node` when the target is a Node script.
        val prelude = """
            export PATH=/data/data/com.termux/files/usr/bin:${'$'}PATH
            sculta() {
              local bin="${'$'}(type -P sculta 2>/dev/null || type -P sculta-3d 2>/dev/null || true)"
              if [ -z "${'$'}bin" ]; then
                echo "sculta: command not found" >&2
                return 127
              fi
              local real="${'$'}(readlink -f "${'$'}bin" 2>/dev/null || echo "${'$'}bin")"
              if head -n 1 "${'$'}real" 2>/dev/null | grep -qi "node"; then
                node "${'$'}real" "${'$'}@"
              else
                "${'$'}real" "${'$'}@"
              fi
            }
        """.trimIndent()

        val wrapped = "$prelude\n$shellCommand"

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
                    exitCode = -1, stdout = "", stderr = "",
                    launchError = "Termux SecurityException: ~/.termux/termux.properties में allow-external-apps=true सेट करके termux-reload-settings चलाएँ। (${e.message})"
                )
            } catch (e: Exception) {
                TermuxResultReceiver.unregister(requestId)
                return TermuxCommandResult(
                    exitCode = -1, stdout = "", stderr = "",
                    launchError = "Termux सर्विस स्टार्ट नहीं हुई: ${e.message}"
                )
            }

            withTimeoutOrNull(timeoutSec * 1000L) {
                deferred.await()
            } ?: TermuxCommandResult(
                exitCode = -2, stdout = "", stderr = "",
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
            echo "Sculta bin: $(type -P sculta || type -P sculta-3d || echo MISSING)"
            echo "--- sculta --help ---"
            sculta --help 2>&1 | head -n 30
        """.trimIndent()
        return runCommand(diagCmd, timeoutSec = 30)
    }

    /**
     * Extracts exact syntax docs, CLI help, and function signatures directly from
     * the installed `sculta-3d` package in Termux so the AI never has to guess DSL syntax.
     */
    suspend fun extractScultaDocs(): Result<String> {
        val cmd = """
            BIN="${'$'}(type -P sculta 2>/dev/null || type -P sculta-3d 2>/dev/null || true)"
            if [ -z "${'$'}BIN" ]; then
              echo "SCULTA_NOT_FOUND"
              exit 127
            fi
            REAL="${'$'}(readlink -f "${'$'}BIN" 2>/dev/null || echo "${'$'}BIN")"
            echo "=== SCULTA CLI HELP ==="
            sculta --help 2>&1 | head -n 40
            echo ""
            echo "=== SCULTA EVAL HELP ==="
            sculta eval --help 2>&1 | head -n 35
            echo ""
            # Check if sculta itself has a built-in docs / spec / syntax / ref command
            for sub in docs syntax ref spec grammar guide; do
              if sculta --help 2>&1 | grep -qw "${'$'}sub"; then
                echo "=== SCULTA ${'$'}sub ==="
                sculta "${'$'}sub" 2>&1 | head -n 120
              fi
            done
            node -e '
              const fs = require("fs");
              const path = require("path");
              let dir = path.dirname(process.argv[1]);
              for (let i = 0; i < 6; i++) {
                if (fs.existsSync(path.join(dir, "package.json"))) break;
                const parent = path.dirname(dir);
                if (parent === dir) break;
                dir = parent;
              }
              const chunks = [];
              function walk(d, depth) {
                if (depth > 3) return [];
                let out = [];
                try {
                  for (const e of fs.readdirSync(d, { withFileTypes: true })) {
                    if (e.name === "node_modules" || e.name.startsWith(".")) continue;
                    const p = path.join(d, e.name);
                    if (e.isDirectory()) out = out.concat(walk(p, depth + 1));
                    else out.push(p);
                  }
                } catch {}
                return out;
              }
              const allFiles = walk(dir, 0);
              const docPriority = ["SKILL.md", "SYNTAX.md", "DSL.md", "REFERENCE.md", "PROMPT.md", "LANGUAGE.md", "GUIDE.md", "README.md"];
              const mdFiles = allFiles.filter(f => /\.(md|txt)$/i.test(f));
              mdFiles.sort((a, b) => {
                const ia = docPriority.findIndex(k => path.basename(a).toUpperCase() === k.toUpperCase());
                const ib = docPriority.findIndex(k => path.basename(b).toUpperCase() === k.toUpperCase());
                return (ia === -1 ? 99 : ia) - (ib === -1 ? 99 : ib);
              });
              for (const f of mdFiles.slice(0, 4)) {
                try {
                  const txt = fs.readFileSync(f, "utf8").trim();
                  if (txt.length > 40) {
                    chunks.push("=== DOC: " + path.relative(dir, f) + " ===\n" + txt.slice(0, 3200));
                  }
                } catch {}
              }
              // Extract example .sc / .sculta snippets if shipped inside package
              const exFiles = allFiles.filter(f => /\.(sc|sculta|sc3d)$/i.test(f)).slice(0, 3);
              for (const f of exFiles) {
                try {
                  const txt = fs.readFileSync(f, "utf8").trim();
                  if (txt.length > 10) {
                    chunks.push("=== EXAMPLE: " + path.basename(f) + " ===\n" + txt.slice(0, 600));
                  }
                } catch {}
              }
              console.log(chunks.join("\n\n").slice(0, 5200));
            ' "${'$'}REAL" 2>/dev/null || true
        """.trimIndent()

        val res = runCommand(cmd, timeoutSec = 35)
        if (!res.launchError.isNullOrBlank()) {
            return Result.failure(IllegalStateException(res.launchError))
        }
        val combined = res.combinedOutput.trim()
        if (combined.contains("SCULTA_NOT_FOUND") || res.exitCode == 127) {
            return Result.failure(IllegalStateException("Termux में sculta-3d इंस्टॉल नहीं मिला।"))
        }
        if (combined.length < 30) {
            return Result.failure(IllegalStateException("Sculta docs खाली मिले (exit ${res.exitCode})।"))
        }
        return Result.success(combined.take(6200))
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
