package io.github.bags156.dailyfacts.ai

import android.content.Context
import android.content.SharedPreferences
import com.google.mlkit.genai.common.DownloadStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class AiEngine(val key: String, val label: String) {
    Nano("nano", "Gemini Nano"),
    Gemma("gemma", "Gemma 4"),
    Off("off", "Off"),
}

sealed class AiState {
    data object Checking : AiState()
    data object Ready : AiState()
    data class NeedsSetup(val message: String) : AiState()
    data class Working(val message: String, val progress: Float?) : AiState()
    data class Unavailable(val message: String) : AiState()
    data object Off : AiState()
}

class AiNotReady : Exception("On-device AI isn't ready")

/** Which on-device model is in use and whether it's ready. Gemini Nano unless you pick Gemma 4 or Off under Plan. */
object LocalAi {
    private lateinit var prefs: SharedPreferences
    private val _engine = MutableStateFlow(AiEngine.Nano)
    val engine: StateFlow<AiEngine> = _engine.asStateFlow()
    private val _state = MutableStateFlow<AiState>(AiState.Checking)
    val state: StateFlow<AiState> = _state.asStateFlow()

    val ready: Boolean get() = _state.value is AiState.Ready

    /** Debug builds only: lets screenshots show the AI features without a model. */
    var fake: ((String) -> String)? = null

    private const val NANO_UNAVAILABLE =
        "Gemini Nano isn't available from Android's AICore service right now. It may be turned off, still updating after " +
            "setup, or blocked (it doesn't run with an unlocked bootloader). Choose Gemma 4 instead, or use the food database alone."

    fun init(context: Context) {
        prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        _engine.value = AiEngine.entries.firstOrNull { it.key == prefs.getString("aiEngine", "nano") } ?: AiEngine.Nano
    }

    fun setEngine(context: Context, e: AiEngine) {
        prefs.edit().putString("aiEngine", e.key).apply()
        if (e != AiEngine.Gemma) GemmaEngine.close()
        _engine.value = e
        _state.value = AiState.Checking
    }

    var gemmaDownloadId: Long
        get() = prefs.getLong("gemmaDownload", 0)
        private set(v) = prefs.edit().putLong("gemmaDownload", v).apply()

    suspend fun refresh(context: Context) {
        if (fake != null) {
            _state.value = AiState.Ready
            return
        }
        _state.value = when (_engine.value) {
            AiEngine.Off -> AiState.Off
            AiEngine.Nano -> runCatching {
                when (NanoEngine.status()) {
                    NanoEngine.AVAILABLE -> AiState.Ready
                    NanoEngine.DOWNLOADABLE -> AiState.NeedsSetup("Android can add Gemini Nano to its AICore service. It downloads once over Wi-Fi and stays on the phone.")
                    NanoEngine.DOWNLOADING -> AiState.Working("Android is downloading Gemini Nano…", null)
                    else -> AiState.Unavailable(NANO_UNAVAILABLE)
                }
            }.getOrElse { AiState.Unavailable(NANO_UNAVAILABLE) }
            AiEngine.Gemma -> when {
                GemmaEngine.installed(context) -> AiState.Ready
                gemmaDownloadId > 0 -> when (val d = GemmaEngine.checkDownload(context, gemmaDownloadId)) {
                    is GemmaDownload.Running -> AiState.Working(
                        "Downloading Gemma 4: ${d.done / 1_000_000} of ${d.total / 1_000_000} MB",
                        (d.done.toFloat() / d.total).coerceIn(0f, 1f),
                    )
                    GemmaDownload.Finished -> {
                        gemmaDownloadId = 0
                        AiState.Ready
                    }
                    is GemmaDownload.Failed -> {
                        gemmaDownloadId = 0
                        AiState.NeedsSetup(d.reason)
                    }
                    GemmaDownload.None -> {
                        gemmaDownloadId = 0
                        AiState.NeedsSetup("Gemma 4 needs a one-time download of about 2.6 GB.")
                    }
                }
                else -> AiState.NeedsSetup("Gemma 4 needs a one-time download of about 2.6 GB.")
            }
        }
    }

    fun downloadNano(context: Context, scope: CoroutineScope) {
        scope.launch {
            runCatching {
                NanoEngine.download().collect { s ->
                    _state.value = when (s) {
                        is DownloadStatus.DownloadStarted -> AiState.Working("Android is downloading Gemini Nano…", 0f)
                        is DownloadStatus.DownloadProgress -> AiState.Working("Android is downloading Gemini Nano…", null)
                        is DownloadStatus.DownloadFailed -> AiState.NeedsSetup("The Gemini Nano download failed. Try again on Wi-Fi.")
                        is DownloadStatus.DownloadCompleted -> AiState.Ready
                        else -> _state.value
                    }
                }
            }.onFailure { _state.value = AiState.Unavailable(NANO_UNAVAILABLE) }
            refresh(context)
        }
    }

    fun downloadGemma(context: Context) {
        gemmaDownloadId = GemmaEngine.startDownload(context)
        _state.value = AiState.Working("Starting the Gemma 4 download…", 0f)
    }

    fun cancelGemma(context: Context) {
        GemmaEngine.cancelDownload(context, gemmaDownloadId)
        gemmaDownloadId = 0
        _state.value = AiState.NeedsSetup("Gemma 4 needs a one-time download of about 2.6 GB.")
    }

    fun deleteGemma(context: Context) {
        GemmaEngine.delete(context)
        _state.value = AiState.NeedsSetup("Gemma 4 needs a one-time download of about 2.6 GB.")
    }

    fun gemmaImported() {
        _state.value = AiState.Ready
    }

    suspend fun generate(context: Context, system: String, user: String, maxTokens: Int): String {
        fake?.let { return it(user) }
        if (!ready) throw AiNotReady()
        return when (_engine.value) {
            AiEngine.Nano -> NanoEngine.generate(system, user, maxTokens)
            AiEngine.Gemma -> GemmaEngine.generate(context, system, user, maxTokens)
            AiEngine.Off -> throw AiNotReady()
        }
    }
}
