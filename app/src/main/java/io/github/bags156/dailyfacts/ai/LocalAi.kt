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

/** Which on-device model is in use and whether it's ready. Gemini Nano unless you pick Gemma 4 or Off in Settings. */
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
        GemmaEngine.useGpu = prefs.getBoolean("gemmaGpu", true)
        GemmaEngine.model = GemmaModel.entries.firstOrNull { it.key == prefs.getString("gemmaModel", "e2b") } ?: GemmaModel.E2B
        NanoEngine.fast = prefs.getBoolean("nanoFast", false)
        NanoEngine.preview = prefs.getBoolean("nanoPreview", false)
        // The app died while Gemma was loading or answering last time: don't crash again the same way.
        prefs.getString(GemmaEngine.GUARD, null)?.let { what ->
            val gpu = what.endsWith("GPU")
            val phase = if (what.startsWith("load")) "loading" else "answering"
            if (gpu) {
                setGemmaGpu(false)
                Diag.log("Gemma 4 closed the app while $phase on the GPU. Switched it to the CPU, which is slower but steadier.")
            } else if (what.startsWith("load")) {
                prefs.edit().putString("aiEngine", AiEngine.Off.key).apply()
                _engine.value = AiEngine.Off
                Diag.log("Gemma 4 closed the app while loading on the CPU, so on-device AI is off. Try Gemini Nano, or delete and re-download Gemma 4.")
            } else {
                Diag.log("Gemma 4 closed the app while answering on the CPU.")
            }
            prefs.edit().remove(GemmaEngine.GUARD).commit()
        }
    }

    val gemmaGpu: Boolean get() = prefs.getBoolean("gemmaGpu", true)

    /** Settings: let the AI read food descriptions (otherwise lookups use the plain search). */
    val useForLookups: Boolean get() = prefs.getBoolean("aiLookups", true)

    fun setUseForLookups(on: Boolean) = prefs.edit().putBoolean("aiLookups", on).apply()

    /** Load Gemma 4 when the app opens, so it's ready by the time you've typed. Android may close the app (and unload it) in the background. */
    val gemmaPreload: Boolean get() = prefs.getBoolean("gemmaPreload", true)

    fun setGemmaPreload(on: Boolean) = prefs.edit().putBoolean("gemmaPreload", on).apply()

    /** Called when the app comes to the front. */
    fun warmUp(context: Context) {
        if (engine.value != AiEngine.Gemma || !ready || !useForLookups || !gemmaPreload || GemmaEngine.loaded || fake != null) return
        AppScope.scope.launch {
            runCatching { GemmaEngine.warm(context.applicationContext) }
                .onFailure { Diag.log("Gemma 4 couldn't load ahead of time: ${it.message}") }
        }
    }

    val nanoFast: Boolean get() = prefs.getBoolean("nanoFast", false)
    val nanoPreview: Boolean get() = prefs.getBoolean("nanoPreview", false)

    fun setNano(context: Context, fast: Boolean, preview: Boolean) {
        prefs.edit().putBoolean("nanoFast", fast).putBoolean("nanoPreview", preview).apply()
        NanoEngine.fast = fast
        NanoEngine.preview = preview
        NanoEngine.close()
        _state.value = AiState.Checking
    }

    fun setGemmaModel(m: GemmaModel) {
        prefs.edit().putString("gemmaModel", m.key).apply()
        GemmaEngine.close()
        GemmaEngine.model = m
        _state.value = AiState.Checking
    }

    private fun needsGemma() = "Gemma 4 ${GemmaEngine.model.name} needs a one-time download of about ${GemmaEngine.model.label.substringAfter("· ")}."

    fun setGemmaGpu(on: Boolean) {
        prefs.edit().putBoolean("gemmaGpu", on).apply()
        GemmaEngine.useGpu = on
        GemmaEngine.close()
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
                        "Downloading Gemma 4 ${GemmaEngine.model.name}: ${d.done / 1_000_000} of ${d.total / 1_000_000} MB",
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
                        AiState.NeedsSetup(needsGemma())
                    }
                }
                else -> AiState.NeedsSetup(needsGemma())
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
        _state.value = AiState.NeedsSetup(needsGemma())
    }

    fun deleteGemma(context: Context) {
        GemmaEngine.delete(context)
        _state.value = AiState.NeedsSetup(needsGemma())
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
