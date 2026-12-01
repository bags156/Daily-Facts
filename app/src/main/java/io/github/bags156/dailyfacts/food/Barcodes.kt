package io.github.bags156.dailyfacts.food

import android.content.Context
import androidx.core.util.AtomicFile
import io.github.bags156.dailyfacts.data.Food
import io.github.bags156.dailyfacts.data.NUTRIENT_BY_KEY
import io.github.bags156.dailyfacts.data.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

/** A packaged food: label nutrients per 100 g and its serving size. */
data class Product(
    val barcode: String,
    val name: String,
    val brand: String,
    val per100: Map<String, Double>,
    val servingGrams: Double?,
    val servingLabel: String?,
    /** "Open Food Facts" or "Your label". */
    val source: String,
) {
    val title: String get() = if (brand.isBlank() || name.contains(brand, ignoreCase = true)) name else "$brand $name"

    fun toFood(grams: Double, portion: String, meal: String): Food {
        val nu = per100.mapValues { it.value * grams / 100.0 }
        return Food(
            id = newId(),
            name = title.take(120),
            kcal = (nu["kcal"] ?: 0.0).roundToInt(),
            protein = (nu["pro"] ?: 0.0).roundToInt(),
            meal = meal,
            grams = grams,
            portion = portion,
            nutrients = nu,
            waterOz = io.github.bags156.dailyfacts.data.Hydration.waterOz("$title $name", grams, nu["kcal"] ?: 0.0, portion),
        )
    }

    fun toJson(): JSONObject = JSONObject()
        .put("b", barcode).put("n", name).put("br", brand).put("src", source)
        .put("per100", JSONObject().apply { per100.forEach { (k, v) -> put(k, v) } })
        .apply {
            servingGrams?.let { put("sg", it) }
            servingLabel?.let { put("sl", it) }
        }

    companion object {
        fun fromJson(o: JSONObject): Product? {
            val per = o.optJSONObject("per100") ?: return null
            val map = buildMap { for (k in per.keys()) per.optDouble(k, Double.NaN).takeIf { !it.isNaN() }?.let { put(k, it) } }
            return Product(
                barcode = o.optString("b").ifBlank { return null },
                name = o.optString("n").ifBlank { "Scanned food" },
                brand = o.optString("br"),
                per100 = map,
                servingGrams = o.optDouble("sg", Double.NaN).takeIf { !it.isNaN() && it > 0 },
                servingLabel = o.optString("sl").takeIf { it.isNotBlank() },
                source = o.optString("src", "Open Food Facts"),
            )
        }
    }
}

sealed class BarcodeResult {
    data class Found(val product: Product) : BarcodeResult()
    data class NotFound(val barcode: String) : BarcodeResult()
    data class NoNutrition(val barcode: String, val name: String) : BarcodeResult()
    data class Offline(val barcode: String) : BarcodeResult()
    data class OnlineOff(val barcode: String) : BarcodeResult()
}

/**
 * Barcode lookups. The camera scan happens on the phone; finding the product sends only the barcode
 * number to Open Food Facts (open data, no account). Every product found, or typed in from its label,
 * is kept on the phone, so scanning it again works offline.
 */
object Barcodes {
    private lateinit var file: File
    private val lock = Mutex()
    private var cache: MutableMap<String, Product>? = null

    private var prefs: android.content.SharedPreferences? = null

    /** Settings: look up barcodes the phone hasn't seen before at Open Food Facts. */
    val online: Boolean get() = prefs?.getBoolean("barcodeOnline", true) ?: true

    fun setOnline(on: Boolean) {
        prefs?.edit()?.putBoolean("barcodeOnline", on)?.apply()
    }

    fun init(context: Context) {
        file = File(context.filesDir, "products.json")
        prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }

    suspend fun savedCount(): Int = withContext(Dispatchers.IO) { lock.withLock { load().size } }

    private fun load(): MutableMap<String, Product> {
        cache?.let { return it }
        val m = runCatching {
            val o = JSONObject(AtomicFile(file).readFully().toString(Charsets.UTF_8))
            buildMap { for (k in o.keys()) o.optJSONObject(k)?.let { Product.fromJson(it) }?.let { put(k, it) } }
        }.getOrDefault(emptyMap()).toMutableMap()
        cache = m
        return m
    }

    private fun save(m: Map<String, Product>) {
        val o = JSONObject().apply { m.forEach { (k, v) -> put(k, v.toJson()) } }
        val af = AtomicFile(file)
        val out = af.startWrite()
        try {
            out.write(o.toString().toByteArray(Charsets.UTF_8))
            af.finishWrite(out)
        } catch (e: Exception) {
            af.failWrite(out)
        }
    }

    suspend fun remember(p: Product) = withContext(Dispatchers.IO) {
        lock.withLock {
            val m = load()
            m[p.barcode] = p
            save(m)
        }
    }

    suspend fun lookup(raw: String): BarcodeResult = withContext(Dispatchers.IO) {
        val code = normalize(raw)
        lock.withLock { load()[code] }?.let { return@withContext BarcodeResult.Found(it) }
        if (!online) return@withContext BarcodeResult.OnlineOff(code)
        val candidates = listOf(code, code.trimStart('0').padStart(12, '0'), "0$code").distinct()
        var reached = false
        for (c in candidates) {
            val r = runCatching { fetch(c) }.getOrNull() ?: continue
            reached = true
            if (r.optInt("status") != 1) continue
            val p = r.optJSONObject("product") ?: continue
            val product = fromOff(code, p)
            if (product == null || product.per100["kcal"] == null) {
                return@withContext BarcodeResult.NoNutrition(code, p.optString("product_name"))
            }
            remember(product)
            return@withContext BarcodeResult.Found(product)
        }
        if (reached) BarcodeResult.NotFound(code) else BarcodeResult.Offline(code)
    }

    private fun fetch(code: String): JSONObject {
        val fields = "product_name,brands,serving_size,serving_quantity,nutriments"
        val conn = URL("https://world.openfoodfacts.org/api/v2/product/$code?fields=$fields").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("User-Agent", "DailyFacts-Android/0.2 (https://github.com/bags156/Daily-Facts)")
            val code2 = conn.responseCode
            val body = (if (code2 in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            return if (body.isBlank()) JSONObject().put("status", 0) else JSONObject(body)
        } finally {
            conn.disconnect()
        }
    }

    /** Open Food Facts stores per-100 g values in grams (sodium and vitamins included); convert to this app's units. */
    private fun fromOff(barcode: String, p: JSONObject): Product? {
        val n = p.optJSONObject("nutriments") ?: return null
        fun v(key: String): Double? = n.optDouble("${key}_100g", Double.NaN).takeIf { !it.isNaN() && it >= 0 }
        val per = LinkedHashMap<String, Double>()
        val kcal = v("energy-kcal") ?: v("energy")?.let { it / 4.184 }
        kcal?.let { per["kcal"] = it }
        v("proteins")?.let { per["pro"] = it }
        v("carbohydrates")?.let { per["carb"] = it }
        v("fat")?.let { per["fat"] = it }
        v("fiber")?.let { per["fib"] = it }
        v("sugars")?.let { per["sug"] = it }
        v("saturated-fat")?.let { per["sat"] = it }
        val mg = mapOf("cholesterol" to "chol", "sodium" to "na", "potassium" to "k", "calcium" to "ca", "iron" to "fe",
            "magnesium" to "mg", "zinc" to "zn", "vitamin-c" to "vC", "vitamin-e" to "vE", "vitamin-b6" to "b6")
        val ug = mapOf("vitamin-a" to "vA", "vitamin-d" to "vD", "vitamin-k" to "vK", "vitamin-b12" to "b12", "folates" to "fol")
        for ((off, key) in mg) v(off)?.let { per[key] = it * 1000 }
        for ((off, key) in ug) v(off)?.let { per[key] = it * 1_000_000 }
        if (per["na"] == null) v("salt")?.let { per["na"] = it * 1000 / 2.5 }
        val serving = p.optDouble("serving_quantity", Double.NaN).takeIf { !it.isNaN() && it > 0 }
        return Product(
            barcode = barcode,
            name = p.optString("product_name").trim().ifBlank { "Scanned food" },
            brand = p.optString("brands").substringBefore(',').trim(),
            per100 = per.filterKeys { it in NUTRIENT_BY_KEY },
            servingGrams = serving,
            servingLabel = p.optString("serving_size").trim().takeIf { it.isNotBlank() },
            source = "Open Food Facts",
        )
    }

    /** Digits only; UPC-E (8 digits starting with 0 or 1) expanded to UPC-A. */
    fun normalize(raw: String): String {
        val d = raw.filter { it.isDigit() }
        return if (d.length == 8 && (d[0] == '0' || d[0] == '1')) upcEtoA(d) else d
    }

    fun upcEtoA(e: String): String {
        val ns = e[0]
        val m = e.substring(1, 7)
        val check = e[7]
        val body = when (m[5]) {
            '0', '1', '2' -> "${m[0]}${m[1]}${m[5]}0000${m[2]}${m[3]}${m[4]}"
            '3' -> "${m[0]}${m[1]}${m[2]}00000${m[3]}${m[4]}"
            '4' -> "${m[0]}${m[1]}${m[2]}${m[3]}00000${m[4]}"
            else -> "${m[0]}${m[1]}${m[2]}${m[3]}${m[4]}0000${m[5]}"
        }
        return "$ns$body$check"
    }
}
