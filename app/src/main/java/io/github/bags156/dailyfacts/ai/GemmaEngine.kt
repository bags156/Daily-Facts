package io.github.bags156.dailyfacts.ai

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** The two Gemma 4 sizes LiteRT-LM runs on phones. */
enum class GemmaModel(val key: String, val label: String, val fileName: String, val page: String, val approxBytes: Long, val note: String) {
    E2B(
        "e2b", "E2B · 2.6 GB", "gemma-4-E2B-it.litertlm", "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm",
        2_580_000_000L, "Faster and lighter. Plenty for reading food descriptions.",
    ),
    E4B(
        "e4b", "E4B · 3.7 GB", "gemma-4-E4B-it.litertlm", "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm",
        3_650_000_000L, "Smarter suggestions and answers, about half as fast, needs more free memory.",
    ),
}

/** Where a Gemma download stands. */
sealed class GemmaDownload {
    data class Running(val done: Long, val total: Long) : GemmaDownload()
    data object Finished : GemmaDownload()
    data class Failed(val reason: String) : GemmaDownload()
    data object None : GemmaDownload()
}

/**
 * Gemma 4 E2B (Apache-2.0, ~2.6 GB) run by LiteRT-LM inside the app. Optional: chosen under
 * Settings → On-device AI. The file is downloaded once by Android's download manager, or imported
 * from a file you already have.
 */
object GemmaEngine {
    /** Set from Settings. */
    var model: GemmaModel = GemmaModel.E2B

    val PAGE: String get() = model.page

    private var engine: Engine? = null
    private var backendName = ""
    private val lock = Mutex()

    /** True once the model is in memory (the first answer after opening the app loads it). */
    val loaded: Boolean get() = engine != null

    /** Set from Settings: false after a GPU crash, or if you choose the CPU. */
    var useGpu = true

    private fun guard(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Written just before risky native work and cleared after; if the app dies in between, the next start sees it. */
    private fun mark(context: Context, what: String?) {
        val e = guard(context).edit()
        if (what == null) e.remove(GUARD) else e.putString(GUARD, what)
        e.commit()
    }

    const val GUARD = "gemmaCrashGuard"

    fun modelFile(context: Context, m: GemmaModel = model): File = File(context.getExternalFilesDir(null) ?: context.filesDir, m.fileName)

    private fun partFile(context: Context): File = File(context.getExternalFilesDir(null) ?: context.filesDir, "${model.fileName}.part")

    fun installed(context: Context, m: GemmaModel = model): Boolean = modelFile(context, m).let { it.exists() && it.length() > 500_000_000L }

    suspend fun generate(context: Context, system: String, user: String, maxTokens: Int): String = withContext(Dispatchers.IO) {
        lock.withLock {
            val e = engine ?: open(context).also { engine = it }
            val config = ConversationConfig(
                systemInstruction = Contents.of(system),
                samplerConfig = SamplerConfig(topK = 16, topP = 0.95, temperature = 0.2),
                maxOutputToken = maxTokens,
            )
            mark(context, "run-$backendName")
            try {
                e.createConversation(config).use { c -> c.sendMessage(user).toString() }
            } finally {
                mark(context, null)
            }
        }
    }

    /** Loads the model now, so the next lookup doesn't wait for it. Does nothing when it's already loaded. */
    suspend fun warm(context: Context) = withContext(Dispatchers.IO) {
        lock.withLock { if (engine == null && installed(context)) engine = open(context) }
    }

    /** GPU first (fast on Snapdragon), CPU if the GPU path won't start. Loading takes a few seconds. */
    private fun open(context: Context): Engine {
        val path = modelFile(context).absolutePath
        var last: Throwable? = null
        val backends = if (useGpu) listOf("GPU", "CPU") else listOf("CPU")
        for (name in backends) {
            val backend: Backend = if (name == "GPU") Backend.GPU() else Backend.CPU()
            val t0 = System.currentTimeMillis()
            val e = Engine(EngineConfig(modelPath = path, backend = backend, cacheDir = context.cacheDir.absolutePath))
            mark(context, "load-$name")
            try {
                e.initialize()
                mark(context, null)
                backendName = name
                Diag.log("Gemma 4 loaded on the $name in ${Diag.seconds(System.currentTimeMillis() - t0)}")
                return e
            } catch (t: Throwable) {
                mark(context, null)
                last = t
                Diag.log("Gemma 4 couldn't start on the $name: ${t.message}")
                runCatching { e.close() }
            }
        }
        throw IllegalStateException("Gemma couldn't start: ${last?.message}", last)
    }

    fun close() {
        runCatching { engine?.close() }
        engine = null
        backendName = ""
    }

    /* ---------- getting the model file ---------- */

    fun startDownload(context: Context): Long {
        partFile(context).delete()
        val dm = context.getSystemService(DownloadManager::class.java)
        val req = DownloadManager.Request(Uri.parse("${model.page}/resolve/main/${model.fileName}"))
            .setTitle("Gemma 4 ${model.name} for Daily Facts")
            .setDescription("On-device AI model, ${model.label.substringAfter("· ")}")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, null, "${model.fileName}.part")
            .setAllowedOverMetered(true)
        return dm.enqueue(req)
    }

    /** Checks a download; when it has finished, moves the file into place. */
    fun checkDownload(context: Context, id: Long): GemmaDownload {
        if (id <= 0) return GemmaDownload.None
        val dm = context.getSystemService(DownloadManager::class.java)
        dm.query(DownloadManager.Query().setFilterById(id)).use { c ->
            if (!c.moveToFirst()) return GemmaDownload.None
            val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            return when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    val part = partFile(context)
                    if (part.exists()) {
                        modelFile(context).delete()
                        part.renameTo(modelFile(context))
                    }
                    if (installed(context)) GemmaDownload.Finished else GemmaDownload.Failed("The downloaded file is incomplete.")
                }
                DownloadManager.STATUS_FAILED -> GemmaDownload.Failed(
                    when (reason) {
                        401, 403 -> "Hugging Face asked for a sign-in. Download the file in your browser, then use Choose file."
                        404 -> "The model file has moved. Download it in your browser, then use Choose file."
                        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Not enough free storage (needs about ${model.label.substringAfter("· ")})."
                        else -> "The download failed (code $reason). Try again, or download in your browser and use Choose file."
                    },
                )
                else -> GemmaDownload.Running(done, if (total > 0) total else model.approxBytes)
            }
        }
    }

    fun cancelDownload(context: Context, id: Long) {
        if (id > 0) context.getSystemService(DownloadManager::class.java).remove(id)
        partFile(context).delete()
    }

    /** Copies a model file you picked (for example from Downloads) into the app. */
    suspend fun importFrom(context: Context, uri: Uri, onProgress: (Long) -> Unit): Boolean = withContext(Dispatchers.IO) {
        val part = partFile(context)
        val ok = runCatching {
            context.contentResolver.openInputStream(uri)!!.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(1 shl 20)
                    var copied = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        copied += n
                        if (copied % (64L shl 20) < n) onProgress(copied)
                    }
                }
            }
            true
        }.getOrDefault(false)
        if (ok && part.length() > 500_000_000L) {
            close()
            modelFile(context).delete()
            part.renameTo(modelFile(context))
        } else {
            part.delete()
            false
        }
    }

    fun delete(context: Context) {
        close()
        modelFile(context).delete()
        partFile(context).delete()
    }
}
