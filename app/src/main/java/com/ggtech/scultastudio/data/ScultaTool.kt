package com.ggtech.scultastudio.data

import com.ggtech.scultastudio.model.AppSettings
import com.ggtech.scultastudio.model.GlbModelItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

data class ScultaToolResult(
    val success: Boolean,
    val jsonForAi: String,
    val glbFile: File? = null,
    val scriptText: String = "",
    val filename: String = "",
    val errorMessage: String? = null,
    val scriptHash: String = ""
)

object ScultaTool {
    const val TOOL_NAME = "generate_3d_model"

    private const val MAX_OUTPUT_CHARS = 2200
    private const val MAX_SCRIPT_CHARS = 12000
    private val SAFE_NAME_REGEX = Regex("^[a-zA-Z0-9_-]{1,40}$")
    private val LINE_NUM_REGEX = Regex("""line\s+(\d+)""", RegexOption.IGNORE_CASE)

    fun buildSystemPrompt(cachedScultaDocs: String, extraSyntaxNotes: String): String {
        val base = """
You are GG 3D Studio, a focused AI 3D model generator powered by the Sculta engine (sculta-3d CLI).
You have ONLY ONE tool: `generate_3d_model(script_code, filename)`.

Strict rules:
1. You ONLY build 3D models using Sculta declarative pipe syntax via `generate_3d_model`. Never invent or request any other tool.
2. Verified Sculta rules (NEVER violate these):
   - Use `box(...)`, NEVER `cube(...)`.
   - Accepted primitive functions include: `box`, `cyl`, `cylinder`, `prism`, `cone`, `frustum`, `sphere`, `icosphere`, `torus`, `revolve`, `arc_tube`, `tube`, `extrude2d`, `pipe`, `hollow_cyl`, `loft`, `sheet`, `facets`, `thread`.
   - `color(...)` expects an RGB `(r, g, b)` or RGBA `(r, g, b, a)` tuple, NEVER a hex string.
   - `cone(...)` requires height `h` as its 2nd positional argument (e.g. `cone(r, h)`).
   - Follow the exact function signatures, pipe modifiers, and scene syntax in the Sculta Reference below.
3. Keep `filename` alphanumeric with underscores/hyphens only (no folders or extensions, e.g. `fantasy_sword`).
4. When the user asks to modify the current model, send the full updated Sculta script using the same `filename` (unless asked for a new file).
5. If `generate_3d_model` returns an error, carefully read the error AND audit EVERY line of the entire script so you fix ALL syntax errors at once in the next retry. NEVER repeat the exact same failing script.
6. After `status: "ok"`, reply concisely (1-2 short lines) confirming the model is ready for preview and export.
""".trimIndent()

        return buildString {
            append(base)
            if (cachedScultaDocs.isNotBlank()) {
                append("\n\n=== AUTO-SYNCED SCULTA REFERENCE (FROM INSTALLED CLI) ===\n")
                append(cachedScultaDocs.take(5800))
            }
            if (extraSyntaxNotes.isNotBlank()) {
                append("\n\n=== USER EXTRA SYNTAX NOTES ===\n")
                append(extraSyntaxNotes.take(2500))
            }
        }
    }

    fun toolsArrayOnly(): JSONArray {
        val properties = JSONObject().apply {
            put(
                "script_code",
                JSONObject()
                    .put("type", "string")
                    .put("description", "Valid Sculta declarative script that defines the 3D model.")
            )
            put(
                "filename",
                JSONObject()
                    .put("type", "string")
                    .put("description", "Base model filename without extension or path (only a-z, A-Z, 0-9, _, -).")
            )
        }
        val parameters = JSONObject()
            .put("type", "object")
            .put("properties", properties)
            .put("required", JSONArray().put("script_code").put("filename"))

        val functionObj = JSONObject()
            .put("name", TOOL_NAME)
            .put(
                "description",
                "Saves a Sculta script into sculta_workspace, compiles it to a .glb model through Termux CLI, and returns either the generated .glb metadata or a concise error."
            )
            .put("parameters", parameters)

        return JSONArray().put(
            JSONObject().put("type", "function").put("function", functionObj)
        )
    }

    fun workspaceDir(path: String): File = File(path).apply { if (!exists()) mkdirs() }

    fun listSavedModels(workspacePath: String): List<GlbModelItem> {
        val dir = File(workspacePath)
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return dir.listFiles { file ->
            file.isFile && file.name.endsWith(".glb", ignoreCase = true)
        }?.map { glb ->
            val baseName = glb.name.removeSuffix(".glb")
            val scriptCandidate = File(dir, "$baseName.sculta").takeIf { it.exists() }
            GlbModelItem(
                name = glb.name,
                glbFile = glb,
                scriptFile = scriptCandidate,
                sizeBytes = glb.length(),
                lastModified = glb.lastModified()
            )
        }?.sortedByDescending { it.lastModified } ?: emptyList()
    }

    fun sanitizeFilename(raw: String): String {
        val cleaned = raw.trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .removeSuffix(".glb")
            .removeSuffix(".sculta")
            .removeSuffix(".sc")
            .replace(Regex("[^a-zA-Z0-9_-]"), "_")
            .take(40)
            .trim('_')
        return if (cleaned.isNotEmpty() && SAFE_NAME_REGEX.matches(cleaned)) cleaned
        else "model_${System.currentTimeMillis() % 100000}"
    }

    fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.trim().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun shellSingleQuote(value: String): String =
        "'" + value.replace("'", "'\"'\"'") + "'"

    private fun buildCliCommand(template: String, scriptFile: File, glbFile: File): String {
        val quotedScript = shellSingleQuote(scriptFile.absolutePath)
        val quotedOutput = shellSingleQuote(glbFile.absolutePath)
        val safeTemplate = template.trim().ifEmpty { "sculta eval --strict --scene --out {output} {script}" }
        return if (safeTemplate.contains("{script}") || safeTemplate.contains("{output}")) {
            safeTemplate.replace("{script}", quotedScript).replace("{output}", quotedOutput)
        } else {
            "$safeTemplate $quotedScript -o $quotedOutput"
        }
    }

    private fun extractFailingLineSnippet(scriptCode: String, errorOutput: String): String? {
        val m = LINE_NUM_REGEX.find(errorOutput) ?: return null
        val lineNo = m.groupValues[1].toIntOrNull() ?: return null
        val lines = scriptCode.lines()
        if (lineNo < 1 || lineNo > lines.size) return null
        return "Line $lineNo: ${lines[lineNo - 1].trim()}"
    }

    suspend fun execute(
        rawArgsJson: String,
        settings: AppSettings,
        termuxBridge: TermuxBridge
    ): ScultaToolResult = withContext(Dispatchers.IO) {
        val args = try {
            JSONObject(rawArgsJson)
        } catch (e: Exception) {
            return@withContext errorResult("Invalid tool JSON arguments: ${e.message}")
        }

        val scriptCode = args.optString("script_code", "").trim()
        val rawName = args.optString("filename", "model")
        val scriptHash = sha256(scriptCode)

        if (scriptCode.isBlank()) {
            return@withContext errorResult("script_code is empty. Provide valid Sculta syntax.", scriptHash = scriptHash)
        }
        if (scriptCode.length > MAX_SCRIPT_CHARS) {
            return@withContext errorResult(
                "script_code too large (${scriptCode.length} chars; max $MAX_SCRIPT_CHARS).",
                scriptHash = scriptHash
            )
        }

        val safeName = sanitizeFilename(rawName)
        val dir = try {
            workspaceDir(settings.workspacePath)
        } catch (e: Exception) {
            return@withContext errorResult("Workspace folder error: ${e.message}", scriptHash = scriptHash)
        }

        val scriptFile = File(dir, "$safeName.sculta")
        val glbFile = File(dir, "$safeName.glb")
        if (glbFile.exists()) glbFile.delete()

        try {
            scriptFile.writeText(scriptCode, Charsets.UTF_8)
        } catch (e: Exception) {
            return@withContext errorResult(
                "Failed to save script at ${scriptFile.absolutePath}: ${e.message}. Grant All Files Access in Settings.",
                scriptText = scriptCode, filename = "$safeName.glb", scriptHash = scriptHash
            )
        }

        val cmd = buildCliCommand(settings.cliCommandTemplate, scriptFile, glbFile)
        val termuxRes = termuxBridge.runCommand(cmd, timeoutSec = settings.commandTimeoutSec)
        val trimmedOutput = trimOutput(termuxRes.combinedOutput)

        if (!termuxRes.launchError.isNullOrBlank()) {
            return@withContext errorResult(
                termuxRes.launchError, scriptText = scriptCode, filename = "$safeName.glb",
                scriptHash = scriptHash, exitCode = termuxRes.exitCode
            )
        }
        if (termuxRes.exitCode != 0) {
            val failingLine = extractFailingLineSnippet(scriptCode, trimmedOutput)
            return@withContext errorResult(
                message = "Sculta exited with code ${termuxRes.exitCode}: $trimmedOutput",
                scriptText = scriptCode,
                filename = "$safeName.glb",
                scriptHash = scriptHash,
                exitCode = termuxRes.exitCode,
                failingLine = failingLine
            )
        }
        if (!glbFile.exists() || glbFile.length() < 12L || !hasValidGlbMagic(glbFile)) {
            return@withContext errorResult(
                "Exit code was 0, but no valid .glb was generated at ${glbFile.absolutePath}. Output: $trimmedOutput",
                scriptText = scriptCode, filename = "$safeName.glb",
                scriptHash = scriptHash, exitCode = termuxRes.exitCode
            )
        }

        val okJson = JSONObject()
            .put("status", "ok")
            .put("filename", glbFile.name)
            .put("glb_path", glbFile.absolutePath)
            .put("bytes", glbFile.length())
            .toString()

        ScultaToolResult(
            success = true, jsonForAi = okJson, glbFile = glbFile,
            scriptText = scriptCode, filename = glbFile.name, scriptHash = scriptHash
        )
    }

    private fun hasValidGlbMagic(file: File): Boolean = try {
        FileInputStream(file).use { input ->
            val header = ByteArray(4)
            input.read(header) == 4 &&
                header[0] == 0x67.toByte() && header[1] == 0x6C.toByte() &&
                header[2] == 0x54.toByte() && header[3] == 0x46.toByte()
        }
    } catch (_: Exception) { false }

    private fun trimOutput(text: String): String {
        val clean = text.trim()
        if (clean.length <= MAX_OUTPUT_CHARS) return clean
        return "${clean.take(900)}\n...[truncated]...\n${clean.takeLast(MAX_OUTPUT_CHARS - 920)}"
    }

    private fun errorResult(
        message: String,
        scriptText: String = "",
        filename: String = "",
        scriptHash: String = "",
        exitCode: Int? = null,
        failingLine: String? = null
    ): ScultaToolResult {
        val json = JSONObject()
            .put("status", "error")
            .put("message", message.take(MAX_OUTPUT_CHARS))
        if (exitCode != null) json.put("exit_code", exitCode)
        if (!failingLine.isNullOrBlank()) json.put("failing_line", failingLine)
        json.put(
            "hint",
            "Fix this error AND audit all remaining lines in the script (primitive names, positional args, RGB/RGBA tuples in color()) before retrying."
        )
        return ScultaToolResult(
            success = false, jsonForAi = json.toString(), scriptText = scriptText,
            filename = filename, errorMessage = message, scriptHash = scriptHash
        )
    }
}
