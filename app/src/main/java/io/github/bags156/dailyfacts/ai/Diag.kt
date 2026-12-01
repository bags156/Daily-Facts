package io.github.bags156.dailyfacts.ai

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Work that must outlive a screen (a lookup keeps going if you scroll or switch tabs). */
object AppScope {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * Runs [block] off the caller's job and waits at most [ms]. A model call stuck in native code can't be
     * interrupted, so on timeout the caller moves on (null) and the call finishes in the background.
     */
    suspend fun <T> within(ms: Long, block: suspend () -> T): Result<T>? {
        val d = scope.async(Dispatchers.Default) { runCatching { block() } }
        return withTimeoutOrNull(ms) { d.await() }
    }
}

/** The last few things the on-device AI did, shown under Settings so problems are visible on the phone. */
object Diag {
    private var prefs: SharedPreferences? = null
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        _lines.value = prefs?.getString("diag", null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
    }

    fun log(message: String) {
        val line = LocalTime.now().format(DateTimeFormatter.ofPattern("h:mm a", Locale.US)) + "  " + message.take(240)
        val next = (listOf(line) + _lines.value).take(10)
        _lines.value = next
        prefs?.edit()?.putString("diag", next.joinToString("\n"))?.apply()
        android.util.Log.i("DailyFacts", message)
    }

    fun seconds(ms: Long): String = String.format(Locale.US, "%.1f s", ms / 1000.0)
}
