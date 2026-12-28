package com.ggtech.scultastudio.data

import com.ggtech.scultastudio.model.ApiImportPreview
import com.ggtech.scultastudio.model.ApiImportResult
import com.ggtech.scultastudio.model.ApiMode
import com.ggtech.scultastudio.model.ApiPresets
import com.ggtech.scultastudio.model.ApiProfile
import com.ggtech.scultastudio.model.AppSettings
import com.ggtech.scultastudio.model.ImportMergeMode
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.UUID

/**
 * GG Code <-> GG 3D Studio universal API profile JSON importer/exporter.
 * Auto-detects multi-profile backups, arrays, provider maps, key maps,
 * single-profile objects, and nested full-backup containers.
 */
object ApiBackupCodec {

    private const val EXPORT_FORMAT = "gg_api_profiles"
    private const val EXPORT_VERSION = 1

    private val PROFILE_ARRAY_KEYS = listOf(
        "profiles", "apiProfiles", "api_profiles", "providers",
        "apiProviders", "api_providers", "apis", "savedApis",
        "saved_apis", "customProviders", "custom_providers",
        "endpoints", "configs", "connections"
    )

    private val CONTAINER_OBJECT_KEYS = listOf(
        "apiConfig", "api_config", "apiSettings", "api_settings",
        "llmConfig", "llm_config", "aiConfig", "ai_config",
        "settings", "config", "data"
    )

    private val KEY_MAP_KEYS = listOf("apiKeys", "api_keys", "keys")

    fun exportToJson(
        settings: AppSettings,
        includeApiKeys: Boolean = true,
        pretty: Boolean = true
    ): String {
        val root = JSONObject().apply {
            put("format", EXPORT_FORMAT)
            put("version", EXPORT_VERSION)
            put("exportedFrom", "GG 3D Studio")
            put("exportedAt", System.currentTimeMillis())
            put("activeProfileId", settings.activeProfileId)
            put("autoFallbackOn429", settings.autoFallbackOn429)
            put("temperature", settings.temperature.toDouble())
            put("maxTokens", settings.maxTokens)

            val arr = JSONArray()
            for (p in settings.profiles) {
                arr.put(profileToJson(p, includeApiKeys))
            }
            put("profiles", arr)
        }
        return if (pretty) root.toString(2) else root.toString()
    }

    fun profileToJson(profile: ApiProfile, includeApiKeys: Boolean = true): JSONObject {
        val obj = JSONObject()
        obj.put("id", profile.id)
        obj.put("name", profile.name)
        obj.put("providerId", profile.providerId)
        obj.put("apiMode", profile.apiMode.id)
        obj.put("baseUrl", profile.baseUrl)
        obj.put("apiKey", if (includeApiKeys) profile.apiKey else "")
        obj.put("modelId", profile.modelId)
        obj.put("enabled", profile.enabled)
        if (profile.availableModels.isNotEmpty()) {
            val modelsArr = JSONArray()
            for (m in profile.availableModels) modelsArr.put(m)
            obj.put("models", modelsArr)
        }
        if (profile.temperature != null) obj.put("temperature", profile.temperature.toDouble())
        if (profile.maxTokens != null) obj.put("maxTokens", profile.maxTokens)
        if (profile.extraHeaders.isNotEmpty()) {
            val hdr = JSONObject()
            for ((k, v) in profile.extraHeaders) hdr.put(k, v)
            obj.put("headers", hdr)
        }
        return obj
    }

    fun parseProfilesArrayJson(rawJson: String): Pair<List<ApiProfile>, String?> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return emptyList<ApiProfile>() to null
        return try {
            val obj = JSONObject(trimmed)
            val arr = obj.optJSONArray("profiles") ?: return emptyList<ApiProfile>() to null
            val list = mutableListOf<ApiProfile>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                parseSingleProfileObject(item, null, i)?.let { list.add(it) }
            }
            val activeId = optStr(obj, "activeProfileId").ifBlank { null }
            list to activeId
        } catch (_: Exception) {
            emptyList<ApiProfile>() to null
        }
    }

    fun parseImportPreview(rawJson: String): Result<ApiImportPreview> {
        val clean = rawJson.trim().removePrefix("\uFEFF")
        if (clean.isEmpty()) {
            return Result.failure(IllegalArgumentException("JSON text खाली है।"))
        }

        val parsedRoot = try {
            JSONTokener(clean).nextValue()
        } catch (e: Exception) {
            return Result.failure(IllegalArgumentException("Valid JSON नहीं है: ${e.message}"))
        }

        val warnings = mutableListOf<String>()
        val extracted = mutableListOf<ApiProfile>()
        var preferredActiveId: String? = null
        var formatLabel = "Generic JSON"
        var globalTemp: Float? = null
        var globalMaxTok: Int? = null

        when (parsedRoot) {
            is JSONArray -> {
                formatLabel = "JSON Array"
                for (i in 0 until parsedRoot.length()) {
                    val obj = parsedRoot.optJSONObject(i) ?: continue
                    parseSingleProfileObject(obj, null, i)?.let { extracted.add(it) }
                }
            }

            is JSONObject -> {
                val fmt = optStr(parsedRoot, "format")
                if (fmt == EXPORT_FORMAT) formatLabel = "GG API Backup"
                preferredActiveId = firstNonBlank(
                    parsedRoot,
                    "activeProfileId", "active_profile_id",
                    "selectedProfileId", "selected_profile_id",
                    "activeProviderId", "active_provider_id",
                    "activeProvider", "active_provider"
                ).ifBlank { null }

                globalTemp = optFloat(parsedRoot, "temperature", "temp")
                globalMaxTok = optInt(parsedRoot, "maxTokens", "max_tokens", "maxOutputTokens")

                extractFromObject(parsedRoot, extracted, warnings) { detected ->
                    if (formatLabel == "Generic JSON") formatLabel = detected
                }

                val activeHint = preferredActiveId
                if (activeHint != null && extracted.none { it.id == activeHint }) {
                    val matched = extracted.firstOrNull {
                        it.providerId.equals(activeHint, ignoreCase = true) ||
                            it.name.equals(activeHint, ignoreCase = true)
                    }
                    if (matched != null) preferredActiveId = matched.id
                }
            }

            else -> {
                return Result.failure(
                    IllegalArgumentException("JSON object ({...}) या array ([...]) अपेक्षित है।")
                )
            }
        }

        val deduped = extracted
            .map { it.sanitized() }
            .filter { it.baseUrl.isNotBlank() || it.apiKey.isNotBlank() || it.modelId.isNotBlank() }

        if (deduped.isEmpty()) {
            return Result.failure(
                IllegalArgumentException(
                    "इस JSON में कोई API profile (baseUrl / apiKey / model / provider) नहीं मिला। Sample: {\"profiles\":[{\"name\":\"DeepSeek\",\"baseUrl\":\"https://api.deepseek.com/v1\",\"apiKey\":\"sk-...\",\"model\":\"deepseek-chat\"}]}"
                )
            )
        }

        val missingKeys = deduped.count { !it.isLocalEndpoint && it.apiKey.isBlank() }
        if (missingKeys > 0) {
            warnings.add("$missingKeys profile में API Key खाली है (Merge mode में पुरानी सेव की गई Key सुरक्षित रहेगी)।")
        }
        val missingModels = deduped.count { it.modelId.isBlank() }
        if (missingModels > 0) {
            warnings.add("$missingModels profile में Model ID खाली है; import के बाद Edit करके भर दें।")
        }

        return Result.success(
            ApiImportPreview(
                sourceFormatLabel = formatLabel,
                profiles = deduped,
                preferredActiveId = preferredActiveId,
                warnings = warnings,
                globalTemperature = globalTemp?.coerceIn(0f, 1.5f),
                globalMaxTokens = globalMaxTok?.coerceIn(256, 4096)
            )
        )
    }

    fun applyImport(
        current: AppSettings,
        preview: ApiImportPreview,
        mode: ImportMergeMode
    ): Pair<AppSettings, ApiImportResult> {
        var added = 0
        var updated = 0

        val nextProfiles = if (mode == ImportMergeMode.REPLACE) {
            added = preview.profiles.size
            preview.profiles.map { it.sanitized() }
        } else {
            val mutable = current.profiles.toMutableList()
            for (incomingRaw in preview.profiles) {
                val incoming = incomingRaw.sanitized()
                val matchIdx = mutable.indexOfFirst { existing ->
                    existing.id == incoming.id ||
                        (existing.name.equals(incoming.name, ignoreCase = true) &&
                            normalizeBaseForCompare(existing.baseUrl) ==
                            normalizeBaseForCompare(incoming.baseUrl))
                }
                if (matchIdx >= 0) {
                    val existing = mutable[matchIdx]
                    val mergedKey = incoming.apiKey.ifBlank { existing.apiKey }
                    val mergedModel = incoming.modelId.ifBlank { existing.modelId }
                    val mergedUrl = incoming.baseUrl.ifBlank { existing.baseUrl }
                    val mergedModels = (incoming.availableModels + existing.availableModels + listOf(mergedModel))
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .take(40)
                    mutable[matchIdx] = incoming.copy(
                        id = existing.id,
                        baseUrl = mergedUrl,
                        apiKey = mergedKey,
                        modelId = mergedModel,
                        availableModels = mergedModels,
                        extraHeaders = if (incoming.extraHeaders.isNotEmpty()) incoming.extraHeaders else existing.extraHeaders
                    ).sanitized()
                    updated++
                } else {
                    mutable.add(incoming)
                    added++
                }
            }
            mutable
        }

        val prefId = preview.preferredActiveId
        val resolvedActiveId = when {
            prefId != null && nextProfiles.any { it.id == prefId } -> prefId
            prefId != null ->
                nextProfiles.firstOrNull {
                    it.providerId.equals(prefId, ignoreCase = true) ||
                        it.name.equals(prefId, ignoreCase = true)
                }?.id ?: nextProfiles.firstOrNull { it.id == current.activeProfileId }?.id
                    ?: nextProfiles.first().id
            mode == ImportMergeMode.REPLACE ->
                nextProfiles.firstOrNull { it.isConfigured }?.id ?: nextProfiles.first().id
            current.profiles.none { it.isConfigured } ->
                nextProfiles.firstOrNull { it.isConfigured }?.id ?: current.activeProfileId
            else ->
                nextProfiles.firstOrNull { it.id == current.activeProfileId }?.id ?: nextProfiles.first().id
        }

        val nextSettings = current.copy(
            profiles = nextProfiles,
            activeProfileId = resolvedActiveId,
            temperature = preview.globalTemperature ?: current.temperature,
            maxTokens = preview.globalMaxTokens ?: current.maxTokens
        )

        val summary = ApiImportResult(
            addedCount = added,
            updatedCount = updated,
            totalProfiles = nextProfiles.size,
            activeProfileName = nextSettings.activeProfile.name
        )
        return nextSettings to summary
    }

    private fun extractFromObject(
        obj: JSONObject,
        out: MutableList<ApiProfile>,
        warnings: MutableList<String>,
        onDetected: (String) -> Unit
    ) {
        for (key in PROFILE_ARRAY_KEYS) {
            val child = obj.opt(key)
            if (child is JSONArray && child.length() > 0) {
                onDetected("Multi-Profile JSON ($key)")
                for (i in 0 until child.length()) {
                    val item = child.optJSONObject(i) ?: continue
                    parseSingleProfileObject(item, null, i)?.let { out.add(it) }
                }
                if (out.isNotEmpty()) return
            } else if (child is JSONObject && child.length() > 0) {
                val before = out.size
                parseProviderMap(child, out)
                if (out.size > before) {
                    onDetected("Provider Map JSON ($key)")
                    return
                }
            }
        }

        for (mapKey in KEY_MAP_KEYS) {
            val mapObj = obj.optJSONObject(mapKey) ?: continue
            val keysIter = mapObj.keys()
            val before = out.size
            while (keysIter.hasNext()) {
                val providerHint = keysIter.next()
                val rawVal = mapObj.opt(providerHint)
                if (rawVal is String && rawVal.isNotBlank() && !rawVal.equals("null", true)) {
                    val preset = ApiPresets.findByProviderHint(providerHint)
                    if (preset != null) {
                        out.add(
                            ApiProfile(
                                name = preset.label,
                                providerId = preset.id,
                                apiMode = preset.apiMode,
                                baseUrl = preset.baseUrl,
                                apiKey = rawVal.trim(),
                                modelId = preset.defaultModel,
                                availableModels = preset.suggestedModels
                            )
                        )
                    } else {
                        warnings.add("Unknown provider key '$providerHint' skipped (baseUrl unavailable).")
                    }
                } else if (rawVal is JSONObject) {
                    parseSingleProfileObject(rawVal, providerHint, out.size)?.let { out.add(it) }
                }
            }
            if (out.size > before) {
                onDetected("Key Map JSON ($mapKey)")
                return
            }
        }

        if (looksLikeSingleProfile(obj)) {
            parseSingleProfileObject(obj, null, 0)?.let {
                onDetected("Single Profile JSON")
                out.add(it)
                return
            }
        }

        for (containerKey in CONTAINER_OBJECT_KEYS) {
            val nested = obj.optJSONObject(containerKey) ?: continue
            val before = out.size
            extractFromObject(nested, out, warnings, onDetected)
            if (out.size > before) {
                onDetected("Nested Backup ($containerKey)")
                return
            }
        }

        val before = out.size
        parseProviderMap(obj, out)
        if (out.size > before) {
            onDetected("Provider Dictionary JSON")
        }
    }

    private fun parseProviderMap(mapObj: JSONObject, out: MutableList<ApiProfile>) {
        val iter = mapObj.keys()
        var idx = 0
        while (iter.hasNext()) {
            val hint = iter.next()
            val value = mapObj.optJSONObject(hint) ?: continue
            if (looksLikeSingleProfile(value)) {
                parseSingleProfileObject(value, hint, idx++)?.let { out.add(it) }
            }
        }
    }

    private fun looksLikeSingleProfile(obj: JSONObject): Boolean {
        val signalKeys = listOf(
            "baseUrl", "base_url", "endpoint", "apiUrl", "api_url", "url", "apiBase", "api_base",
            "apiKey", "api_key", "key", "token", "secret",
            "model", "modelId", "model_id", "defaultModel", "default_model", "selectedModel"
        )
        return signalKeys.any { obj.has(it) && !obj.isNull(it) }
    }

    private fun parseSingleProfileObject(
        obj: JSONObject,
        hintKey: String?,
        index: Int
    ): ApiProfile? {
        val rawProvider = firstNonBlank(
            obj,
            "providerId", "provider_id", "provider", "vendor", "type", "apiType", "api_type", "format"
        ).ifBlank { hintKey.orEmpty() }

        val rawUrl = firstNonBlank(
            obj,
            "baseUrl", "base_url", "endpoint", "apiUrl", "api_url", "url", "host", "serverUrl", "apiBase", "api_base"
        )

        val rawKey = extractApiKey(obj)
        val rawModel = firstNonBlank(
            obj,
            "modelId", "model_id", "model", "defaultModel", "default_model",
            "selectedModel", "selected_model", "activeModel", "active_model"
        )
        val rawName = firstNonBlank(
            obj,
            "name", "label", "title", "displayName", "profileName", "providerName"
        ).ifBlank { hintKey.orEmpty() }

        val rawMode = firstNonBlank(obj, "apiMode", "api_mode", "mode", "protocol")

        if (rawUrl.isBlank() && rawKey.isBlank() && rawModel.isBlank()) return null

        val preset = ApiPresets.findByProviderHint(rawProvider)
            ?: ApiPresets.findByProviderHint(rawUrl)
            ?: ApiPresets.findByProviderHint(rawName)
            ?: ApiPresets.findByProviderHint(rawModel)

        val normalizedUrl = normalizeEndpointToBaseUrl(rawUrl).ifBlank {
            preset?.baseUrl.orEmpty()
        }

        val apiMode = detectApiMode(rawMode, rawProvider, rawUrl, normalizedUrl, preset?.apiMode)
        val finalBaseUrl = if (
            apiMode == ApiMode.GEMINI_NATIVE &&
            normalizedUrl.contains("generativelanguage.googleapis.com")
        ) {
            normalizedUrl.removeSuffix("/openai").trimEnd('/')
        } else {
            normalizedUrl
        }

        val parsedModels = parseModelsList(obj)
        val cleanModel = normalizeModelId(rawModel)
            .ifBlank { parsedModels.firstOrNull().orEmpty() }
            .ifBlank { preset?.defaultModel.orEmpty() }

        val finalName = rawName.ifBlank {
            preset?.label ?: "API ${index + 1}"
        }
        val finalProviderId = preset?.id ?: rawProvider.lowercase().ifBlank { "custom" }

        val headers = mutableMapOf<String, String>()
        val hdrObj = obj.optJSONObject("headers") ?: obj.optJSONObject("extraHeaders")
        if (hdrObj != null) {
            val hKeys = hdrObj.keys()
            while (hKeys.hasNext()) {
                val hk = hKeys.next()
                val hv = optStr(hdrObj, hk)
                if (hv.isNotBlank()) headers[hk] = hv
            }
        }

        val enabled = when {
            obj.has("enabled") && !obj.isNull("enabled") -> obj.optBoolean("enabled", true)
            obj.has("isEnabled") && !obj.isNull("isEnabled") -> obj.optBoolean("isEnabled", true)
            else -> true
        }

        val id = firstNonBlank(obj, "id", "profileId", "profile_id").ifBlank {
            UUID.randomUUID().toString()
        }

        return ApiProfile(
            id = id,
            name = finalName,
            providerId = finalProviderId,
            apiMode = apiMode,
            baseUrl = finalBaseUrl,
            apiKey = rawKey,
            modelId = cleanModel,
            availableModels = (listOf(cleanModel) + parsedModels + (preset?.suggestedModels ?: emptyList()))
                .filter { it.isNotBlank() }
                .distinct(),
            temperature = optFloat(obj, "temperature", "temp"),
            maxTokens = optInt(obj, "maxTokens", "max_tokens", "maxOutputTokens", "max_output_tokens"),
            extraHeaders = headers,
            enabled = enabled
        )
    }

    private fun extractApiKey(obj: JSONObject): String {
        val direct = firstNonBlank(
            obj,
            "apiKey", "api_key", "key", "token", "secret", "authToken", "auth_token", "accessKey", "access_key"
        )
        if (direct.isNotBlank()) return direct

        val keysArr = obj.optJSONArray("apiKeys") ?: obj.optJSONArray("keys")
        if (keysArr != null) {
            for (i in 0 until keysArr.length()) {
                val item = keysArr.opt(i)
                if (item is String && item.isNotBlank() && !item.equals("null", true)) {
                    return item.trim()
                }
            }
        }
        return ""
    }

    private fun parseModelsList(obj: JSONObject): List<String> {
        val keys = listOf("models", "availableModels", "available_models", "modelList", "model_list")
        val out = mutableListOf<String>()
        for (k in keys) {
            val arr = obj.optJSONArray(k) ?: continue
            for (i in 0 until arr.length()) {
                val v = arr.opt(i)
                val name = when (v) {
                    is String -> v
                    is JSONObject -> firstNonBlank(v, "id", "name", "model", "modelId")
                    else -> ""
                }
                val clean = normalizeModelId(name)
                if (clean.isNotBlank()) out.add(clean)
            }
        }
        return out.distinct()
    }

    private fun detectApiMode(
        rawMode: String,
        rawProvider: String,
        rawUrl: String,
        normalizedUrl: String,
        presetMode: ApiMode?
    ): ApiMode {
        if (rawMode.isNotBlank()) return ApiMode.fromId(rawMode)
        if (rawUrl.contains("generateContent", ignoreCase = true)) return ApiMode.GEMINI_NATIVE
        if (normalizedUrl.contains("generativelanguage.googleapis.com", ignoreCase = true) &&
            !normalizedUrl.contains("/openai", ignoreCase = true)
        ) {
            return ApiMode.GEMINI_NATIVE
        }
        if (rawProvider.contains("gemini_native", ignoreCase = true) ||
            rawProvider.contains("native_gemini", ignoreCase = true)
        ) {
            return ApiMode.GEMINI_NATIVE
        }
        return presetMode ?: ApiMode.OPENAI_COMPAT
    }

    fun normalizeEndpointToBaseUrl(rawUrl: String): String {
        var clean = rawUrl.trim().trimEnd('/')
        if (clean.isEmpty()) return ""
        clean = clean.removeSuffix("/chat/completions")
        clean = clean.removeSuffix("/models")
        val modelsIdx = clean.indexOf("/models/")
        if (clean.contains("generativelanguage.googleapis.com") && modelsIdx > 0) {
            clean = clean.substring(0, modelsIdx)
        }
        return clean.trimEnd('/')
    }

    fun normalizeModelId(raw: String): String =
        raw.trim().removePrefix("models/").trim()

    private fun normalizeBaseForCompare(url: String): String =
        normalizeEndpointToBaseUrl(url).lowercase().trimEnd('/')

    private fun optStr(obj: JSONObject, key: String): String {
        if (!obj.has(key) || obj.isNull(key)) return ""
        val v = obj.opt(key) ?: return ""
        val s = v.toString().trim()
        return if (s.equals("null", ignoreCase = true)) "" else s
    }

    private fun firstNonBlank(obj: JSONObject, vararg keys: String): String {
        for (k in keys) {
            val v = optStr(obj, k)
            if (v.isNotBlank()) return v
        }
        return ""
    }

    private fun optFloat(obj: JSONObject, vararg keys: String): Float? {
        for (k in keys) {
            if (obj.has(k) && !obj.isNull(k)) {
                val d = obj.optDouble(k, Double.NaN)
                if (!d.isNaN() && !d.isInfinite()) return d.toFloat()
            }
        }
        return null
    }

    private fun optInt(obj: JSONObject, vararg keys: String): Int? {
        for (k in keys) {
            if (obj.has(k) && !obj.isNull(k)) {
                val raw = optStr(obj, k)
                val parsed = raw.toIntOrNull()
                if (parsed != null) return parsed
            }
        }
        return null
    }
}
