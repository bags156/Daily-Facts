package io.github.bags156.dailyfacts.food

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.zip.GZIPInputStream

/** Plain HTTP for menu pages and search, with a size cap, gzip and redirects. Works on the phone and in JVM tests. */
object Web {
    /** A phone browser's identity, so restaurant sites send the same page they'd show you. */
    const val USER_AGENT = "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    data class Response(val code: Int, val url: String, val body: String, val contentType: String)

    class HttpError(val code: Int, message: String) : IOException(message)

    fun get(url: String, headers: Map<String, String> = emptyMap(), maxBytes: Int = 6_000_000, timeoutMs: Int = 15_000): Response {
        var current = url
        repeat(6) {
            val c = (url(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                setRequestProperty("Accept-Encoding", "gzip")
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location") ?: throw HttpError(code, "Redirect without a location")
                    current = resolve(current, loc)
                    return@repeat
                }
                val stream = if (code >= 400) c.errorStream else c.inputStream
                val body = stream?.let { read(if (c.contentEncoding.equals("gzip", true)) GZIPInputStream(it) else it, maxBytes) }.orEmpty()
                if (code >= 400) throw HttpError(code, "HTTP $code from ${url(current).host}")
                return Response(code, current, body, c.contentType.orEmpty())
            } finally {
                c.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    fun postJson(url: String, json: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 30_000): Response {
        val c = (url(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "DailyFacts (Android; github.com/bags156/Daily-Facts)")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            c.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val body = (if (code >= 400) c.errorStream else c.inputStream)?.let { read(it, 8_000_000) }.orEmpty()
            if (code >= 400) throw HttpError(code, "HTTP $code: ${body.take(200)}")
            return Response(code, url, body, c.contentType.orEmpty())
        } finally {
            c.disconnect()
        }
    }

    fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun url(s: String): URL = URI(s.replace(" ", "%20")).toURL()

    /** [href] relative to [base] ("/menu" on https://wrightsbbq.com -> https://wrightsbbq.com/menu). */
    fun resolve(base: String, href: String): String = URI(base.replace(" ", "%20")).resolve(href.trim().replace(" ", "%20")).toString()

    private fun read(input: InputStream, maxBytes: Int): String = input.use { s ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < maxBytes) {
            val n = s.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        out.toString("UTF-8")
    }

    /** The first web address in shared text ("Wright's BBQ https://order.toasttab.com/..."). */
    fun firstUrl(text: String): String? =
        Regex("""https?://[^\s<>"']+""").find(text)?.value?.trimEnd('.', ',', ')', ']', '!', '?')
}
