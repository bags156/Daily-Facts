package io.github.bags156.dailyfacts.ai

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.SystemInstruction
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.flow.Flow

/**
 * Gemini Nano through ML Kit's Prompt API. The model lives in Android's AICore system service,
 * so there's nothing to download into the app and nothing leaves the phone.
 */
object NanoEngine {
    private var model: GenerativeModel? = null

    private fun client(): GenerativeModel = model ?: Generation.getClient().also { model = it }

    /** One of [FeatureStatus]: AVAILABLE, DOWNLOADABLE, DOWNLOADING or UNAVAILABLE. */
    suspend fun status(): Int = client().checkStatus()

    fun download(): Flow<DownloadStatus> = client().download()

    suspend fun generate(system: String, user: String, maxTokens: Int): String {
        val request = generateContentRequest(SystemInstruction(system), TextPart(user)) {
            temperature = 0.2f
            topK = 16
            maxOutputTokens = maxTokens.coerceAtMost(256)
        }
        return client().generateContent(request).candidates.firstOrNull()?.text.orEmpty()
    }

    fun close() {
        model?.close()
        model = null
    }

    val AVAILABLE: Int get() = FeatureStatus.AVAILABLE
    val DOWNLOADABLE: Int get() = FeatureStatus.DOWNLOADABLE
    val DOWNLOADING: Int get() = FeatureStatus.DOWNLOADING
}
