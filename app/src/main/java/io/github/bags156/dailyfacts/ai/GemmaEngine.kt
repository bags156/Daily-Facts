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

/** Where a Gemma download stands. */
sealed class GemmaDownload {
    data class Running(val done: Long, val total: Long) : GemmaDownload()
    data object Finished : GemmaDownload()
    data class Failed(val reason: String) : GemmaDownload()
    data object None : GemmaDownload()
}

/**
 * Gemma 4 E2B (Apache-2.0, ~2.6 GB) run by LiteRT-LM inside the app. Optional: chosen under
 * Plan → On-device AI. The file is downloaded once by Android's download manager, or imported
 * from a file you already have.
 */
object GemmaEngine {
    const val FILE_NAME = "gemma-4-E2B-it.litertlm"
    const val PAGE = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm"
    const val URL = "$PAGE/resolve/main/$FILE_NAME"
    const val APPROX_BYTES = 2_580_000_000L

    private var engine: Engine? = null
    private val lock = Mutex()

    fun modelFile(context: Context): File = File(context.getExternalFilesDir(null) ?: context.filesDir, FILE_NAME)

    private fun partFile(context: Context): File = File(context.getExternalFilesDir(null) ?: context.filesDir, "$FILE_NAME.part")

    fun installed(context: Context): Boolean = modelFile(context).let { it.exists() && it.length() > 500_000_000L }

    suspend fun generate(context: Context, system: String, user: String, maxTokens: Int): String = withContext(Dispatchers.IO) {
        lock.withLock {
            val e = engine ?: open(context).also { engine = it }
            val config = ConversationConfig(
                systemInstruction = Contents.of(system),
                samplerConfig = SamplerConfig(topK = 16, topP = 0.95, temperature = 0.2),
                maxOutputToken = maxTokens,
            )
            e.createConversation(config).use { c -> c.sendMessage(user).toString() }
        }
    }

    /** GPU first (fast on Snapdragon), CPU if the GPU path won't start. Loading takes a few seconds. */
    private fun open(context: Context): Engine {
        val path = modelFile(context).absolutePath
        var last: Throwable? = null
        for (backend in listOf<Backend>(Backend.GPU(), Backend.CPU())) {
            val e = Engine(EngineConfig(modelPath = path, backend = backend, cacheDir = context.cacheDir.absolutePath))
            try {
                e.initialize()
                return e
            } catch (t: Throwable) {
                last = t
                runCatching { e.close() }
            }
        }
        throw IllegalStateException("Gemma couldn't start: ${last?.message}", last)
    }

    fun close() {
        runCatching { engine?.close() }
        engine = null
    }

    /* ---------- getting the model file ---------- */

    fun startDownload(context: Context): Long {
        partFile(context).delete()
        val dm = context.getSystemService(DownloadManager::class.java)
        val req = DownloadManager.Request(Uri.parse(URL))
            .setTitle("Gemma 4 for Daily Facts")
            .setDescription("On-device AI model, about 2.6 GB")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, null, "$FILE_NAME.part")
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
                        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Not enough free storage (needs about 2.6 GB)."
                        else -> "The download failed (code $reason). Try again, or download in your browser and use Choose file."
                    },
                )
                else -> GemmaDownload.Running(done, if (total > 0) total else APPROX_BYTES)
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
