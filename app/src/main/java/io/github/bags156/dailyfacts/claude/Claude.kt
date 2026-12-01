package io.github.bags156.dailyfacts.claude

import io.github.bags156.dailyfacts.data.AppData
import io.github.bags156.dailyfacts.data.Profile
import io.github.bags156.dailyfacts.data.Repository
import io.github.bags156.dailyfacts.data.plan
import io.github.bags156.dailyfacts.data.trend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class ClaudeException(val status: Int, message: String) : Exception(message)

/** Optional: talks to the Anthropic Messages API with your own key. Used only when you tap a Claude button. */
object Claude {
    private const val ENDPOINT = "https://api.anthropic.com/v1/messages"
    const val MODEL = "claude-haiku-5-5"

    suspend fun ask(key: String, prompt: String, maxTokens: Int = 700): String = withContext(Dispatchers.IO) {
        val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.doOutput = true
            conn.setRequestProperty("x-api-key", key)
            conn.setRequestProperty("anthropic-version", "2026-10-21")
            conn.setRequestProperty("content-type", "application/json")
            val body = JSONObject()
                .put("model", MODEL)
                .put("max_tokens", maxTokens)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(text).getJSONObject("error").getString("message") }.getOrDefault("HTTP $code")
                throw ClaudeException(code, msg)
            }
            val content = JSONObject(text).getJSONArray("content")
            buildString {
                for (i in 0 until content.length()) {
                    val b = content.getJSONObject(i)
                    if (b.optString("type") == "text") append(b.optString("text"))
                }
            }.trim()
        } finally {
            conn.disconnect()
        }
    }

    fun friendly(e: Throwable): String = when {
        e is ClaudeException && (e.status == 401 || e.status == 403) -> "Claude rejected the API key. Check it under Plan."
        e is ClaudeException && (e.status == 429 || e.status == 529) -> "Claude is busy right now. Try again in a minute."
        e is ClaudeException && e.status == 400 && e.message.orEmpty().contains("credit", ignoreCase = true) ->
            "Your Anthropic account is out of credit."
        e is ClaudeException -> "Claude couldn't answer (${e.message})."
        e is IOException -> "No connection to Claude. Check your internet."
        else -> "Something went wrong asking Claude."
    }
}

data class Estimate(val items: List<EstimateItem>, val note: String)
data class EstimateItem(val name: String, val kcal: Int, val protein: Int)

object ClaudeTasks {
    private fun key(): String = Repository.claudeKey() ?: throw ClaudeException(401, "No API key")

    suspend fun estimate(description: String): Estimate {
        val prompt = "You estimate nutrition for entries in a personal food log. Use typical US portions when no amount " +
            "is given, and published values when a chain-restaurant or packaged item is recognizable. Split the entry " +
            "into separate items when it lists several foods.\n\nEntry: $description\n\n" +
            "Reply with JSON only, no other text: {\"items\":[{\"name\":\"short item name with portion\",\"kcal\":0," +
            "\"protein\":0}],\"note\":\"one short sentence naming the main portion assumption\"}"
        val text = Claude.ask(key(), prompt)
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) throw ClaudeException(0, "no estimate")
        val o = JSONObject(text.substring(start, end + 1))
        val arr = o.optJSONArray("items") ?: JSONArray()
        val items = (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = obj.optString("name").trim().take(80)
            val k = obj.optDouble("kcal", -1.0)
            val p = obj.optDouble("protein", 0.0)
            if (name.isBlank() || k !in 0.0..5000.0 || p !in 0.0..300.0) null
            else EstimateItem(name, k.roundToInt(), p.roundToInt())
        }
        if (items.isEmpty()) throw ClaudeException(0, "no estimate")
        return Estimate(items, o.optString("note").take(200))
    }

    suspend fun checkIn(data: AppData, date: LocalDate): String {
        val p = data.profile ?: Profile()
        val t = trend(data.weights)
        val wt = t.lastOrNull()?.avg ?: p.wt
        val pl = plan(p, wt)
        val day = data.day(date.toString())
        val left = pl.budget + day.burned - day.eaten
        val isToday = date == LocalDate.now()
        val prev = (1..7).map { data.day(date.minusDays(it.toLong()).toString()) }.filter { it.food.isNotEmpty() }
        val f = { n: Number -> String.format(Locale.US, "%,d", n.toLong()) }
        val weightLine = if (t.isEmpty()) "no weigh-ins yet" else {
            val last = t.last()
            val from = t.firstOrNull { it.date >= LocalDate.parse(last.date).minusDays(14).toString() } ?: t.first()
            val change = if (from.date < last.date) {
                (if (last.avg <= from.avg) "down " else "up ") + String.format(Locale.US, "%.1f", abs(from.avg - last.avg)) + " lb since ${from.date}"
            } else "first reading"
            String.format(Locale.US, "7-day average %.1f lb, ", last.avg) + change + ", goal ${p.goal.roundToInt()} lb"
        }
        val prompt = "You're the check-in voice inside a personal weight-loss log. The user has a desk job and a mostly " +
            "sedentary routine, and is aiming for slow, steady loss. Write 2 or 3 short sentences, under 70 words, as plain " +
            "text: one honest observation about the day, then one concrete thing to do with the rest of " +
            (if (isToday) "today" else "the week") + ". Warm and direct, never preachy. No lists, emoji or medical claims. " +
            "Never suggest eating under the budget, skipping meals or making up for a big day; if they're over, stay calm " +
            "and point to a walk or tomorrow.\n\n" +
            "Day: ${date.format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.US))}" +
            (if (isToday) ", time now ${LocalTime.now().format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))}" else "") + "\n" +
            "Budget ${f(pl.budget)} cal, eaten ${f(day.eaten)}, logged exercise ${f(day.burned)}, " +
            (if (left >= 0) "${f(left)} left" else "${f(-left)} over") + "\n" +
            "Protein ${f(day.protein)} of ${pl.proteinG} g; water ${f(day.water)} of ${p.water} oz; steps ${f(day.steps)} of ${f(p.steps)}\n" +
            "Foods: " + day.food.joinToString("; ") { "${it.meal}: ${it.name} (${f(it.kcal)})" }.ifBlank { "nothing logged yet" } + "\n" +
            "Workouts: " + day.workouts.joinToString("; ") { "${it.name} ${it.minutes} min" }.ifBlank { "none" } + "\n" +
            "Previous 7 days: ${prev.size} days logged" +
            (if (prev.isNotEmpty()) ", average ${f(prev.sumOf { it.eaten } / prev.size)} cal eaten, ${f(prev.sumOf { it.steps } / prev.size)} steps" else "") + "\n" +
            "Weight: $weightLine"
        return Claude.ask(key(), prompt, maxTokens = 300)
    }

    /** A tiny request to check a key before saving it. */
    suspend fun testKey(key: String) {
        Claude.ask(key, "Reply with the single word OK.", maxTokens = 5)
    }
}
