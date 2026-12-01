package io.github.bags156.dailyfacts.ui

import android.content.Context
import io.github.bags156.dailyfacts.ai.AppScope
import io.github.bags156.dailyfacts.ai.Diag
import io.github.bags156.dailyfacts.food.BarcodeResult
import io.github.bags156.dailyfacts.food.Barcodes
import io.github.bags156.dailyfacts.food.Lookup
import io.github.bags156.dailyfacts.food.LookupResult
import io.github.bags156.dailyfacts.food.Product
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the Log food card is showing. */
data class LogUi(
    val busy: String? = null,
    val error: String? = null,
    val result: LookupResult? = null,
    val scanned: Product? = null,
    val unknownCode: String? = null,
)

/**
 * The Log food card's work and results, kept outside the screen so a lookup keeps going (and its result
 * stays) when you scroll, switch tabs or turn the phone.
 */
object FoodLog {
    val ui = MutableStateFlow(LogUi())
    private var job: Job? = null

    val working: Boolean get() = job?.isActive == true

    fun lookUp(context: Context, text: String) {
        val t = text.trim()
        if (t.isEmpty() || working) return
        val app = context.applicationContext
        ui.value = LogUi(busy = "Searching the food database…")
        job = AppScope.scope.launch {
            val r = runCatching { Lookup.run(app, t) { s -> ui.update { it.copy(busy = s) } } }
            ui.value = r.fold(
                onSuccess = { res ->
                    LogUi(
                        result = res.takeIf { it.items.isNotEmpty() },
                        error = when {
                            res.items.isEmpty() -> "Nothing in the food database matched \"$t\". Try simpler words (\"turkey sandwich\"), or enter the calories yourself."
                            res.missing.isNotEmpty() -> "Couldn't find: ${res.missing.joinToString(", ")}."
                            else -> null
                        },
                    )
                },
                onFailure = {
                    Diag.log("Lookup \"${t.take(40)}\" failed: ${it.message}")
                    LogUi(error = "The lookup failed (${it.message}). Try again, or enter the calories yourself.")
                },
            )
        }
    }

    fun barcode(raw: String) {
        if (working) return
        ui.value = LogUi(busy = "Looking up barcode…")
        job = AppScope.scope.launch {
            ui.value = when (val r = runCatching { Barcodes.lookup(raw) }.getOrElse { BarcodeResult.Offline(Barcodes.normalize(raw)) }) {
                is BarcodeResult.Found -> LogUi(scanned = r.product)
                is BarcodeResult.NotFound -> LogUi(
                    unknownCode = r.barcode,
                    error = "Barcode ${r.barcode} isn't in Open Food Facts yet. Enter it from the label once and it'll scan next time.",
                )
                is BarcodeResult.NoNutrition -> LogUi(
                    unknownCode = r.barcode,
                    error = "${r.name.ifBlank { "That product" }} has no nutrition facts in Open Food Facts. Enter them from the label once and it'll scan next time.",
                )
                is BarcodeResult.OnlineOff -> LogUi(
                    unknownCode = r.barcode,
                    error = "Barcode ${r.barcode} isn't saved on the phone, and online lookups are off in Settings. Enter it from the label.",
                )
                is BarcodeResult.Offline -> LogUi(
                    unknownCode = r.barcode,
                    error = "No connection to look up barcode ${r.barcode}. You can enter it from the label.",
                )
            }
        }
    }

    fun error(message: String) = ui.update { it.copy(error = message, busy = null) }
    fun setResult(r: LookupResult?) = ui.update { it.copy(result = r) }
    fun setScanned(p: Product?) = ui.update { it.copy(scanned = p, unknownCode = null, error = null) }
    fun clearUnknown() = ui.update { it.copy(unknownCode = null, error = null) }
    fun clear() {
        ui.value = LogUi()
    }
}
