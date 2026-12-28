package com.ggtech.scultastudio.model

enum class StudioEngine(val id: String, val label: String) {
    CLOUD_3D("cloud_3d", "Cloud 3D"),
    SCULTA_LOCAL("sculta_local", "Sculta Local");

    companion object {
        fun fromId(raw: String?): StudioEngine = when (raw?.trim()?.lowercase()) {
            "sculta_local", "sculta", "local" -> SCULTA_LOCAL
            else -> CLOUD_3D
        }
    }
}

enum class Cloud3DProvider(
    val id: String,
    val label: String,
    val supportsTextTo3D: Boolean,
    val supportsImageTo3D: Boolean,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val modelChoices: List<String>,
    val keyHint: String
) {
    CUSTOM_GPU(
        id = "custom_gpu",
        label = "Google Colab GPU (Free)",
        supportsTextTo3D = true,
        supportsImageTo3D = true,
        defaultBaseUrl = "https://your-link.trycloudflare.com",
        defaultModel = "triposr",
        modelChoices = listOf("triposr", "hunyuan3d-mini"),
        keyHint = "Optional (khali chhod sakte hain)"
    ),
    MESHY_V2(
        id = "meshy_v2",
        label = "Meshy AI v2",
        supportsTextTo3D = true,
        supportsImageTo3D = true,
        defaultBaseUrl = "https://api.meshy.ai/openapi/v2",
        defaultModel = "latest",
        modelChoices = listOf("latest", "meshy-7.5", "meshy-t2.5", "meshy-t3-preview"),
        keyHint = "msy_..."
    ),
    TRIPO_V2(
        id = "tripo_v2",
        label = "Tripo3D v2",
        supportsTextTo3D = true,
        supportsImageTo3D = true,
        defaultBaseUrl = "https://api.tripo3d.ai/v2/openapi",
        defaultModel = "v2.5-20250123",
        modelChoices = listOf("v2.5-20250123", "v2.0-20240919"),
        keyHint = "tsk_..."
    ),
    FAL_AI(
        id = "fal_ai",
        label = "fal.ai (Trellis / Tripo)",
        supportsTextTo3D = false,
        supportsImageTo3D = true,
        defaultBaseUrl = "https://queue.fal.run",
        defaultModel = "fal-ai/trellis",
        modelChoices = listOf("fal-ai/trellis", "tripo3d/tripo/v2.5/image-to-3d"),
        keyHint = "fal key (id:secret)"
    );

    companion object {
        const val COLAB_NOTEBOOK_URL =
            "https://colab.research.google.com/github/ggtechgaming1-crypto/GG3DStudio/blob/main/colab_server/GG3DStudio_Colab_GPU.ipynb"

        fun fromId(raw: String?): Cloud3DProvider =
            values().firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: CUSTOM_GPU
    }
}

data class Cloud3DConfig(
    val provider: Cloud3DProvider = Cloud3DProvider.CUSTOM_GPU,
    val apiKey: String = "",
    val customBaseUrl: String = "",
    val modelName: String = Cloud3DProvider.CUSTOM_GPU.defaultModel,
    val enablePbr: Boolean = true,
    val gameLowPoly: Boolean = true,
    val autoEnhanceHindiPrompt: Boolean = true
) {
    val effectiveBaseUrl: String
        get() = customBaseUrl.trim().trimEnd('/').ifEmpty { provider.defaultBaseUrl }

    val effectiveModel: String
        get() = modelName.trim().ifEmpty { provider.defaultModel }

    val isConfigured: Boolean
        get() = when (provider) {
            Cloud3DProvider.CUSTOM_GPU ->
                effectiveBaseUrl.startsWith("http") &&
                    !effectiveBaseUrl.contains("your-link") &&
                    !effectiveBaseUrl.contains("your-colab-tunnel")
            else -> apiKey.isNotBlank()
        }

    val maskedKey: String
        get() {
            val k = apiKey.trim()
            if (k.isEmpty()) return if (provider == Cloud3DProvider.CUSTOM_GPU) "Optional" else "Missing"
            if (k.length <= 8) return "••••" + k.takeLast(2)
            return "${k.take(4)}••••${k.takeLast(4)}"
        }
}

data class AttachedReferenceImage(
    val uriString: String,
    val displayName: String,
    val sizeKb: Long,
    val jpegBytes: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AttachedReferenceImage) return false
        return uriString == other.uriString && displayName == other.displayName && sizeKb == other.sizeKb
    }

    override fun hashCode(): Int {
        var result = uriString.hashCode()
        result = 31 * result + displayName.hashCode()
        result = 31 * result + sizeKb.hashCode()
        return result
    }
}

data class Cloud3DProgress(
    val stage: String,
    val percent: Int = 0,
    val taskId: String? = null
)
