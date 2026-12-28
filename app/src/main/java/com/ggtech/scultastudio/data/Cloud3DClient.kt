package com.ggtech.scultastudio.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.ggtech.scultastudio.model.AttachedReferenceImage
import com.ggtech.scultastudio.model.Cloud3DConfig
import com.ggtech.scultastudio.model.Cloud3DProgress
import com.ggtech.scultastudio.model.Cloud3DProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class Cloud3DResult(
    val glbFile: File,
    val providerLabel: String,
    val taskId: String? = null
)

class Cloud3DClient {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val jpegMedia = "image/jpeg".toMediaType()

    /** Downscales & compresses gallery photos to clean <= 1024px JPEG for fast reliable Image-to-3D upload */
    suspend fun loadReferenceImage(context: Context, uri: Uri): Result<AttachedReferenceImage> =
        withContext(Dispatchers.IO) {
            try {
                val displayName = resolveDisplayName(context, uri) ?: "reference.jpg"
                val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: return@withContext Result.failure(IllegalStateException("इमेज पढ़ने की अनुमति नहीं मिली।"))

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    return@withContext Result.failure(IllegalArgumentException("यह वैध इमेज फाइल नहीं है।"))
                }

                var sample = 1
                val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
                while (maxSide / sample > 1400) sample *= 2

                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                    ?: return@withContext Result.failure(IllegalStateException("इमेज डिकोड नहीं हो सकी।"))

                val finalBitmap = if (maxOf(decoded.width, decoded.height) > 1024) {
                    val scale = 1024f / maxOf(decoded.width, decoded.height).toFloat()
                    val w = (decoded.width * scale).toInt().coerceAtLeast(32)
                    val h = (decoded.height * scale).toInt().coerceAtLeast(32)
                    Bitmap.createScaledBitmap(decoded, w, h, true).also {
                        if (it !== decoded) decoded.recycle()
                    }
                } else {
                    decoded
                }

                val out = ByteArrayOutputStream()
                finalBitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                finalBitmap.recycle()
                val jpeg = out.toByteArray()

                Result.success(
                    AttachedReferenceImage(
                        uriString = uri.toString(),
                        displayName = displayName,
                        sizeKb = (jpeg.size / 1024L).coerceAtLeast(1L),
                        jpegBytes = jpeg
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun testConnection(config: Cloud3DConfig): Result<String> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext Result.failure(
                IllegalStateException("पहले ${config.provider.label} की API Key या Server URL भरें।")
            )
        }
        try {
            when (config.provider) {
                Cloud3DProvider.MESHY_V2 -> {
                    val req = Request.Builder()
                        .url("${config.effectiveBaseUrl}/text-to-3d?page_size=1")
                        .addHeader("Authorization", "Bearer ${config.apiKey.trim()}")
                        .get()
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) Result.success("सफल: Meshy API v2 कनेक्टेड।")
                        else if (resp.code == 401 || resp.code == 403) Result.failure(IllegalStateException("HTTP ${resp.code}: API Key अमान्य है।"))
                        else Result.success("कनेक्टेड (HTTP ${resp.code})।")
                    }
                }

                Cloud3DProvider.TRIPO_V2 -> {
                    val req = Request.Builder()
                        .url("${config.effectiveBaseUrl}/user/balance")
                        .addHeader("Authorization", "Bearer ${config.apiKey.trim()}")
                        .get()
                        .build()
                    client.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            Result.failure(IllegalStateException("HTTP ${resp.code}: ${extractError(body)}"))
                        } else {
                            val data = try { JSONObject(body).optJSONObject("data") } catch (_: Exception) { null }
                            val bal = data?.opt("balance")?.toString() ?: "OK"
                            Result.success("सफल: Tripo3D कनेक्टेड (Balance: $bal)")
                        }
                    }
                }

                Cloud3DProvider.FAL_AI -> {
                    if (!config.apiKey.contains(":") && config.apiKey.length < 16) {
                        Result.failure(IllegalStateException("fal.ai key सही नहीं लग रही (आमतौर पर id:secret फॉर्मेट में होती है)।"))
                    } else {
                        Result.success("सफल: fal.ai key सेव है (${config.effectiveModel})। Reference photo लगाकर टेस्ट करें।")
                    }
                }

                Cloud3DProvider.CUSTOM_GPU -> {
                    val req = Request.Builder()
                        .url("${config.effectiveBaseUrl}/health")
                        .apply {
                            if (config.apiKey.isNotBlank()) addHeader("Authorization", "Bearer ${config.apiKey.trim()}")
                        }
                        .get()
                        .build()
                    client.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (resp.isSuccessful) {
                            val info = try {
                                val j = JSONObject(body)
                                val gpu = j.optString("gpu", "")
                                val eng = j.optString("engine", "")
                                val modes = if (j.optBoolean("text_to_3d", false)) "Text + Photo" else "Photo-to-3D"
                                listOf(gpu, eng, modes).filter { it.isNotBlank() }.joinToString(" • ")
                            } catch (_: Exception) { "" }
                            val suffix = if (info.isNotBlank()) " ($info)" else ""
                            Result.success("सफल: Colab GPU Online$suffix")
                        } else {
                            Result.failure(IllegalStateException("HTTP ${resp.code}: ${extractError(body)}"))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("कनेक्शन एरर: ${e.message ?: e.javaClass.simpleName}"))
        }
    }

    suspend fun generateModel(
        config: Cloud3DConfig,
        prompt: String,
        referenceImage: AttachedReferenceImage?,
        workspacePath: String,
        suggestedFilename: String,
        onProgress: (Cloud3DProgress) -> Unit
    ): Result<Cloud3DResult> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext Result.failure(
                IllegalStateException("${config.provider.label} सेट नहीं है। Settings → Cloud 3D Engine में API Key / Server URL डालें।")
            )
        }
        if (referenceImage == null && !config.provider.supportsTextTo3D) {
            return@withContext Result.failure(
                IllegalStateException("${config.provider.label} को Reference Image चाहिए। नीचे गैलरी आइकन से फोटो अटैच करें।")
            )
        }

        try {
            when (config.provider) {
                Cloud3DProvider.MESHY_V2 ->
                    runMeshyV2(config, prompt, referenceImage, workspacePath, suggestedFilename, onProgress)
                Cloud3DProvider.TRIPO_V2 ->
                    runTripoV2(config, prompt, referenceImage, workspacePath, suggestedFilename, onProgress)
                Cloud3DProvider.FAL_AI ->
                    runFalAi(config, referenceImage!!, workspacePath, suggestedFilename, onProgress)
                Cloud3DProvider.CUSTOM_GPU ->
                    runCustomGpu(config, prompt, referenceImage, workspacePath, suggestedFilename, onProgress)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // =========================================================================
    // 1. MESHY API v2 (https://api.meshy.ai/openapi/v2)
    // =========================================================================
    private suspend fun runMeshyV2(
        config: Cloud3DConfig,
        prompt: String,
        referenceImage: AttachedReferenceImage?,
        workspacePath: String,
        suggestedFilename: String,
        onProgress: (Cloud3DProgress) -> Unit
    ): Result<Cloud3DResult> {
        val base = config.effectiveBaseUrl
        val isImageMode = referenceImage != null
        val endpoint = if (isImageMode) "$base/image-to-3d" else "$base/text-to-3d"

        onProgress(Cloud3DProgress(if (isImageMode) "Meshy पर Reference Photo अपलोड हो रही है..." else "Meshy पर 3D टास्क बन रहा है...", 5))

        val bodyJson = JSONObject().apply {
            if (isImageMode) {
                val b64 = Base64.encodeToString(referenceImage!!.jpegBytes, Base64.NO_WRAP)
                put("image_url", "data:image/jpeg;base64,$b64")
            } else {
                put("prompt", prompt)
            }
            put("ai_model", config.effectiveModel)
            put("should_texture", true)
            put("texture_model", "meshy-7")
            put("enable_pbr", config.enablePbr)
            put("target_formats", JSONArray().put("glb"))
            if (config.gameLowPoly && (config.effectiveModel == "latest" || config.effectiveModel == "meshy-7.5")) {
                put("should_remesh", true)
            }
        }

        val createReq = Request.Builder()
            .url(endpoint)
            .addHeader("Authorization", "Bearer ${config.apiKey.trim()}")
            .addHeader("Content-Type", "application/json")
            .post(bodyJson.toString().toRequestBody(jsonMedia))
            .build()

        val taskId = client.newCall(createReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return Result.failure(IllegalStateException("Meshy Create Error (HTTP ${resp.code}): ${extractError(raw)}"))
            }
            val obj = JSONObject(raw)
            obj.optString("id", "").ifBlank { obj.optString("result", "") }
        }

        if (taskId.isBlank()) {
            return Result.failure(IllegalStateException("Meshy से task ID नहीं मिला।"))
        }

        onProgress(Cloud3DProgress("Meshy 3D मॉडल बन रहा है...", 10, taskId))

        var glbUrl = ""
        val maxPolls = 120 // ~10 mins max
        for (i in 0 until maxPolls) {
            if (!coroutineContext.isActive) return Result.failure(IllegalStateException("Canceled"))
            val pollReq = Request.Builder()
                .url("$base/tasks/$taskId")
                .addHeader("Authorization", "Bearer ${config.apiKey.trim()}")
                .get()
                .build()

            var waitSec = 5L
            client.newCall(pollReq).execute().use { resp ->
                val retryHeader = resp.header("Retry-After")?.toLongOrNull()
                if (retryHeader != null && retryHeader in 2L..20L) waitSec = retryHeader
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("Meshy Poll Error (HTTP ${resp.code}): ${extractError(raw)}"))
                }
                val obj = JSONObject(raw)
                val status = obj.optString("status", "").uppercase()
                val progress = obj.optInt("progress", 10).coerceIn(5, 95)

                when (status) {
                    "SUCCEEDED" -> {
                        val output = obj.optJSONObject("output")
                        val modelUrls = output?.optJSONObject("model_urls") ?: obj.optJSONObject("model_urls")
                        glbUrl = modelUrls?.optString("glb", "").orEmpty()
                        onProgress(Cloud3DProgress("3D मॉडल तैयार! .glb डाउनलोड हो रहा है...", 96, taskId))
                    }
                    "FAILED", "CANCELED", "EXPIRED" -> {
                        val errMsg = obj.optJSONObject("task_error")?.optString("message", "")
                            ?.takeIf { it.isNotBlank() } ?: status
                        return Result.failure(IllegalStateException("Meshy Task $status: $errMsg"))
                    }
                    else -> {
                        val stageLabel = if (status == "PENDING") "Queue में इंतजार..." else "Mesh और Texture बन रहा है..."
                        onProgress(Cloud3DProgress("$stageLabel ($progress%)", progress, taskId))
                    }
                }
            }

            if (glbUrl.isNotBlank()) break
            delay(waitSec * 1000L)
        }

        if (glbUrl.isBlank()) {
            return Result.failure(IllegalStateException("Meshy से .glb डाउनलोड लिंक नहीं मिला या टाइमआउट हो गया।"))
        }

        val savedFile = downloadGlb(glbUrl, workspacePath, suggestedFilename, authHeader = null)
            .getOrElse { return Result.failure(it) }

        onProgress(Cloud3DProgress("मॉडल तैयार!", 100, taskId))
        return Result.success(Cloud3DResult(savedFile, config.provider.label, taskId))
    }

    // =========================================================================
    // 2. TRIPO3D API v2 (https://api.tripo3d.ai/v2/openapi)
    // =========================================================================
    private suspend fun runTripoV2(
        config: Cloud3DConfig,
        prompt: String,
        referenceImage: AttachedReferenceImage?,
        workspacePath: String,
        suggestedFilename: String,
        onProgress: (Cloud3DProgress) -> Unit
    ): Result<Cloud3DResult> {
        val base = config.effectiveBaseUrl
        val auth = "Bearer ${config.apiKey.trim()}"

        val taskPayload = if (referenceImage != null) {
            onProgress(Cloud3DProgress("Tripo3D पर Reference Photo अपलोड हो रही है...", 8))
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", "reference.jpg", referenceImage.jpegBytes.toRequestBody(jpegMedia))
                .build()
            val uploadReq = Request.Builder()
                .url("$base/upload")
                .addHeader("Authorization", auth)
                .post(multipart)
                .build()

            val imageToken = client.newCall(uploadReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("Tripo Upload Error (HTTP ${resp.code}): ${extractError(raw)}"))
                }
                val root = JSONObject(raw)
                if (root.optInt("code", 0) != 0) {
                    return Result.failure(IllegalStateException("Tripo Upload Error: ${root.optString("message")}"))
                }
                root.optJSONObject("data")?.optString("image_token", "").orEmpty()
            }
            if (imageToken.isBlank()) {
                return Result.failure(IllegalStateException("Tripo3D से image_token नहीं मिला।"))
            }

            JSONObject().apply {
                put("type", "image_to_model")
                put("model_version", config.effectiveModel)
                put("file", JSONObject().put("type", "jpg").put("file_token", imageToken))
                put("texture", true)
                put("pbr", config.enablePbr)
                if (config.gameLowPoly) put("face_limit", 18000)
            }
        } else {
            onProgress(Cloud3DProgress("Tripo3D पर Text-to-3D टास्क बन रहा है...", 8))
            JSONObject().apply {
                put("type", "text_to_model")
                put("model_version", config.effectiveModel)
                put("prompt", prompt)
                put("texture", true)
                put("pbr", config.enablePbr)
                if (config.gameLowPoly) put("face_limit", 18000)
            }
        }

        val createReq = Request.Builder()
            .url("$base/task")
            .addHeader("Authorization", auth)
            .addHeader("Content-Type", "application/json")
            .post(taskPayload.toString().toRequestBody(jsonMedia))
            .build()

        val taskId = client.newCall(createReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return Result.failure(IllegalStateException("Tripo Task Error (HTTP ${resp.code}): ${extractError(raw)}"))
            }
            val root = JSONObject(raw)
            if (root.optInt("code", 0) != 0) {
                return Result.failure(IllegalStateException("Tripo Error: ${root.optString("message")}"))
            }
            root.optJSONObject("data")?.optString("task_id", "").orEmpty()
        }

        if (taskId.isBlank()) {
            return Result.failure(IllegalStateException("Tripo3D से task_id नहीं मिला।"))
        }

        var glbUrl = ""
        for (i in 0 until 120) {
            if (!coroutineContext.isActive) return Result.failure(IllegalStateException("Canceled"))
            val pollReq = Request.Builder()
                .url("$base/task/$taskId")
                .addHeader("Authorization", auth)
                .get()
                .build()

            client.newCall(pollReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("Tripo Poll Error (HTTP ${resp.code}): ${extractError(raw)}"))
                }
                val data = JSONObject(raw).optJSONObject("data")
                    ?: return Result.failure(IllegalStateException("Tripo response में data नहीं मिला।"))
                val status = data.optString("status", "").lowercase()
                val progress = data.optInt("progress", 15).coerceIn(5, 95)

                when (status) {
                    "success" -> {
                        val out = data.optJSONObject("output")
                        glbUrl = out?.optString("pbr_model", "").orEmpty()
                            .ifBlank { out?.optString("model", "").orEmpty() }
                            .ifBlank { out?.optString("base_model", "").orEmpty() }
                        onProgress(Cloud3DProgress("Tripo3D मॉडल तैयार! .glb डाउनलोड हो रहा है...", 96, taskId))
                    }
                    "failed", "cancelled", "banned", "expired" -> {
                        return Result.failure(IllegalStateException("Tripo3D Task $status"))
                    }
                    else -> {
                        onProgress(Cloud3DProgress("Tripo3D बन रहा है ($status • $progress%)", progress, taskId))
                    }
                }
            }
            if (glbUrl.isNotBlank()) break
            delay(4000L)
        }

        if (glbUrl.isBlank()) {
            return Result.failure(IllegalStateException("Tripo3D से .glb URL नहीं मिला या टाइमआउट हो गया।"))
        }

        val savedFile = downloadGlb(glbUrl, workspacePath, suggestedFilename, authHeader = null)
            .getOrElse { return Result.failure(it) }

        onProgress(Cloud3DProgress("मॉडल तैयार!", 100, taskId))
        return Result.success(Cloud3DResult(savedFile, config.provider.label, taskId))
    }

    // =========================================================================
    // 3. FAL.AI QUEUE REST API (https://queue.fal.run/{modelPath})
    // =========================================================================
    private suspend fun runFalAi(
        config: Cloud3DConfig,
        referenceImage: AttachedReferenceImage,
        workspacePath: String,
        suggestedFilename: String,
        onProgress: (Cloud3DProgress) -> Unit
    ): Result<Cloud3DResult> {
        val base = config.effectiveBaseUrl
        val modelPath = config.effectiveModel.trimStart('/')
        val auth = "Key ${config.apiKey.trim()}"
        val b64 = Base64.encodeToString(referenceImage.jpegBytes, Base64.NO_WRAP)

        onProgress(Cloud3DProgress("fal.ai ($modelPath) पर इमेज भेजी जा रही है...", 10))

        val inputJson = JSONObject().apply {
            put("image_url", "data:image/jpeg;base64,$b64")
            if (modelPath.contains("tripo", ignoreCase = true)) {
                put("pbr", config.enablePbr)
                if (config.gameLowPoly) put("face_limit", 18000)
            } else {
                put("texture_size", if (config.gameLowPoly) "1024" else "2048")
            }
        }

        val submitReq = Request.Builder()
            .url("$base/$modelPath")
            .addHeader("Authorization", auth)
            .addHeader("Content-Type", "application/json")
            .post(inputJson.toString().toRequestBody(jsonMedia))
            .build()

        var statusUrl = ""
        var responseUrl = ""
        var requestId = ""

        client.newCall(submitReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return Result.failure(IllegalStateException("fal.ai Submit Error (HTTP ${resp.code}): ${extractError(raw)}"))
            }
            val obj = JSONObject(raw)
            requestId = obj.optString("request_id", "")
            statusUrl = obj.optString("status_url", "")
            responseUrl = obj.optString("response_url", "")
        }

        if (statusUrl.isBlank() || responseUrl.isBlank()) {
            return Result.failure(IllegalStateException("fal.ai से status_url/response_url नहीं मिला।"))
        }

        var completed = false
        for (i in 0 until 120) {
            if (!coroutineContext.isActive) return Result.failure(IllegalStateException("Canceled"))
            val pollReq = Request.Builder()
                .url(statusUrl)
                .addHeader("Authorization", auth)
                .get()
                .build()

            client.newCall(pollReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("fal.ai Status Error (HTTP ${resp.code}): ${extractError(raw)}"))
                }
                val obj = JSONObject(raw)
                val status = obj.optString("status", "").uppercase()
                when (status) {
                    "COMPLETED" -> completed = true
                    "FAILED", "CANCELED" -> return Result.failure(IllegalStateException("fal.ai Job $status"))
                    else -> {
                        val pos = obj.optInt("queue_position", -1)
                        val pct = (15 + i * 2).coerceAtMost(90)
                        val msg = if (status == "IN_QUEUE" && pos >= 0) "fal.ai Queue position #$pos..." else "fal.ai 3D मॉडल बन रहा है..."
                        onProgress(Cloud3DProgress(msg, pct, requestId))
                    }
                }
            }
            if (completed) break
            delay(3500L)
        }

        if (!completed) {
            return Result.failure(IllegalStateException("fal.ai जॉब टाइमआउट हो गया।"))
        }

        onProgress(Cloud3DProgress("fal.ai से .glb रिजल्ट लोड हो रहा है...", 94, requestId))
        val resReq = Request.Builder()
            .url(responseUrl)
            .addHeader("Authorization", auth)
            .get()
            .build()

        val glbUrl = client.newCall(resReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return Result.failure(IllegalStateException("fal.ai Result Error (HTTP ${resp.code}): ${extractError(raw)}"))
            }
            val root = JSONObject(raw)
            val data = root.optJSONObject("data") ?: root
            listOf("pbr_model", "model_mesh", "base_model", "glb_file", "mesh")
                .mapNotNull { key -> data.optJSONObject(key)?.optString("url", "")?.takeIf { it.isNotBlank() } }
                .firstOrNull()
                ?: data.optString("glb_url", "")
        }

        if (glbUrl.isBlank()) {
            return Result.failure(IllegalStateException("fal.ai रिजल्ट में .glb URL नहीं मिला।"))
        }

        val savedFile = downloadGlb(glbUrl, workspacePath, suggestedFilename, authHeader = null)
            .getOrElse { return Result.failure(it) }

        onProgress(Cloud3DProgress("मॉडल तैयार!", 100, requestId))
        return Result.success(Cloud3DResult(savedFile, config.provider.label, requestId))
    }

    // =========================================================================
    // 4. CUSTOM / COLAB GPU SERVER (POST {baseUrl}/generate)
    // =========================================================================
    private suspend fun runCustomGpu(
        config: Cloud3DConfig,
        prompt: String,
        referenceImage: AttachedReferenceImage?,
        workspacePath: String,
        suggestedFilename: String,
        onProgress: (Cloud3DProgress) -> Unit
    ): Result<Cloud3DResult> {
        val base = config.effectiveBaseUrl
        val auth = config.apiKey.trim().takeIf { it.isNotBlank() }?.let { "Bearer $it" }

        val payload = JSONObject().apply {
            put("prompt", prompt)
            put("model", config.effectiveModel)
            put("pbr", config.enablePbr)
            put("low_poly", config.gameLowPoly)
            put("format", "glb")
            if (referenceImage != null) {
                put("image_base64", Base64.encodeToString(referenceImage.jpegBytes, Base64.NO_WRAP))
            }
        }

        // 1. Try Async Job Queue (POST /jobs -> poll GET /jobs/{id}) to avoid Cloudflare 100s timeout
        onProgress(Cloud3DProgress("Google Colab GPU से कनेक्ट हो रहा है...", 5))
        val jobReq = Request.Builder()
            .url("$base/jobs")
            .addHeader("Content-Type", "application/json")
            .apply { if (auth != null) addHeader("Authorization", auth) }
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()

        var jobId = ""
        var useSyncFallback = false
        client.newCall(jobReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 404 || resp.code == 405) {
                useSyncFallback = true
            } else if (!resp.isSuccessful) {
                return Result.failure(
                    IllegalStateException("Colab GPU Error (HTTP ${resp.code}): ${extractError(raw)}")
                )
            } else {
                jobId = try { JSONObject(raw).optString("job_id", "") } catch (_: Exception) { "" }
                if (jobId.isBlank()) useSyncFallback = true
            }
        }

        if (!useSyncFallback && jobId.isNotBlank()) {
            onProgress(Cloud3DProgress("Colab GPU पर 3D मॉडल बन रहा है...", 10, jobId))
            var glbPathOrUrl = ""

            for (i in 0 until 160) {
                if (!coroutineContext.isActive) return Result.failure(IllegalStateException("Canceled"))
                val pollReq = Request.Builder()
                    .url("$base/jobs/$jobId")
                    .apply { if (auth != null) addHeader("Authorization", auth) }
                    .get()
                    .build()

                client.newCall(pollReq).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return Result.failure(
                            IllegalStateException("Colab Poll Error (HTTP ${resp.code}): ${extractError(raw)}")
                        )
                    }
                    val obj = JSONObject(raw)
                    val status = obj.optString("status", "").lowercase()
                    val stage = obj.optString("stage", "3D मॉडल बन रहा है...").ifBlank { "3D मॉडल बन रहा है..." }
                    val pct = obj.optInt("progress", 20).coerceIn(5, 96)

                    when (status) {
                        "succeeded", "completed", "done" -> {
                            glbPathOrUrl = obj.optString("glb_url", "")
                            onProgress(Cloud3DProgress("मॉडल तैयार! .glb डाउनलोड हो रहा है...", 97, jobId))
                        }
                        "failed", "error" -> {
                            val errMsg = obj.optString("error", "Colab job failed").ifBlank { "Colab job failed" }
                            return Result.failure(IllegalStateException("Colab Error: $errMsg"))
                        }
                        else -> {
                            onProgress(Cloud3DProgress(stage, pct, jobId))
                        }
                    }
                }

                if (glbPathOrUrl.isNotBlank()) break
                delay(2500L)
            }

            if (glbPathOrUrl.isBlank()) {
                return Result.failure(IllegalStateException("Colab GPU जॉब टाइमआउट हो गया।"))
            }

            val fullGlbUrl = if (glbPathOrUrl.startsWith("http", ignoreCase = true)) {
                glbPathOrUrl
            } else {
                "$base/${glbPathOrUrl.trimStart('/')}"
            }

            val outFile = downloadGlb(fullGlbUrl, workspacePath, suggestedFilename, auth)
                .getOrElse { return Result.failure(it) }
            onProgress(Cloud3DProgress("मॉडल तैयार!", 100, jobId))
            return Result.success(Cloud3DResult(outFile, config.provider.label, jobId))
        }

        // 2. Sync Fallback (POST /generate) for legacy custom servers
        onProgress(Cloud3DProgress("Custom / Colab GPU Server पर मॉडल बन रहा है...", 20))
        val reqBuilder = Request.Builder()
            .url("$base/generate")
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMedia))
        if (auth != null) reqBuilder.addHeader("Authorization", auth)

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val contentType = resp.header("Content-Type").orEmpty().lowercase()
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            if (!resp.isSuccessful) {
                return Result.failure(
                    IllegalStateException("Custom Server Error (HTTP ${resp.code}): ${extractError(bytes.toString(Charsets.UTF_8))}")
                )
            }

            if (contentType.contains("gltf") || contentType.contains("octet-stream") || hasGlbMagic(bytes)) {
                val outFile = saveGlbBytes(bytes, workspacePath, suggestedFilename)
                    .getOrElse { return Result.failure(it) }
                onProgress(Cloud3DProgress("मॉडल तैयार!", 100))
                return Result.success(Cloud3DResult(outFile, config.provider.label))
            }

            val json = JSONObject(bytes.toString(Charsets.UTF_8))
            val glbB64 = json.optString("glb_base64", "")
            if (glbB64.isNotBlank()) {
                val decoded = Base64.decode(glbB64, Base64.DEFAULT)
                val outFile = saveGlbBytes(decoded, workspacePath, suggestedFilename)
                    .getOrElse { return Result.failure(it) }
                onProgress(Cloud3DProgress("मॉडल तैयार!", 100))
                return Result.success(Cloud3DResult(outFile, config.provider.label))
            }
            val glbUrl = json.optString("glb_url", "")
            if (glbUrl.isNotBlank()) {
                val outFile = downloadGlb(glbUrl, workspacePath, suggestedFilename, auth)
                    .getOrElse { return Result.failure(it) }
                onProgress(Cloud3DProgress("मॉडल तैयार!", 100))
                return Result.success(Cloud3DResult(outFile, config.provider.label))
            }

            return Result.failure(IllegalStateException("Custom server से .glb फाइल या glb_url नहीं मिला।"))
        }
    }

    private fun downloadGlb(
        url: String,
        workspacePath: String,
        suggestedFilename: String,
        authHeader: String?
    ): Result<File> {
        val reqBuilder = Request.Builder().url(url).get()
        if (!authHeader.isNullOrBlank()) reqBuilder.addHeader("Authorization", authHeader)

        return try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException(".glb डाउनलोड फेल (HTTP ${resp.code})।"))
                }
                saveGlbBytes(bytes, workspacePath, suggestedFilename)
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException(".glb डाउनलोड एरर: ${e.message}"))
        }
    }

    private fun saveGlbBytes(bytes: ByteArray, workspacePath: String, suggestedFilename: String): Result<File> {
        if (!hasGlbMagic(bytes)) {
            return Result.failure(IllegalStateException("डाउनलोड हुई फाइल वैध .glb (glTF binary) नहीं है।"))
        }
        val dir = ScultaTool.workspaceDir(workspacePath)
        val safeBase = ScultaTool.sanitizeFilename(suggestedFilename)
        val outFile = File(dir, "$safeBase.glb")
        outFile.writeBytes(bytes)
        return Result.success(outFile)
    }

    private fun hasGlbMagic(bytes: ByteArray): Boolean =
        bytes.size >= 12 &&
            bytes[0] == 0x67.toByte() &&
            bytes[1] == 0x6C.toByte() &&
            bytes[2] == 0x54.toByte() &&
            bytes[3] == 0x46.toByte()

    private fun extractError(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "Empty error response"
        return try {
            val json = JSONObject(trimmed)
            val direct = json.optString("message", "").ifBlank { json.optString("detail", "") }
            if (direct.isNotBlank()) direct.take(300)
            else json.optJSONObject("error")?.optString("message", "")?.takeIf { it.isNotBlank() }?.take(300)
                ?: trimmed.take(300)
        } catch (_: Exception) {
            trimmed.take(300)
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) {
        uri.lastPathSegment?.substringAfterLast('/')
    }
}
