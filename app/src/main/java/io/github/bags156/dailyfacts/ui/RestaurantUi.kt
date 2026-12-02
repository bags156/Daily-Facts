package io.github.bags156.dailyfacts.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bags156.dailyfacts.data.Food
import io.github.bags156.dailyfacts.food.DishEstimate
import io.github.bags156.dailyfacts.food.Dishes
import io.github.bags156.dailyfacts.food.MenuItem
import io.github.bags156.dailyfacts.food.MenuMatch
import io.github.bags156.dailyfacts.food.RestaurantQuery
import io.github.bags156.dailyfacts.food.SearchKey
import io.github.bags156.dailyfacts.food.Web

/** Find a restaurant's menu (search, a pasted link, or a page shared from the browser) and pick the dish. */
@Composable
internal fun RestaurantCard(m: MenuUi, busy: Boolean) {
    val c = LocalInk.current
    val context = LocalContext.current
    var place by remember(m.place) { mutableStateOf(m.place) }
    var dish by remember(m.dish) { mutableStateOf(m.dish) }
    val hasKey = SearchKey.key != null

    fun find() = FoodLog.restaurant(context, place, dish)

    Column(Modifier.fillMaxWidth().padding(top = 12.dp).border(1.5.dp, c.ink).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Restaurant dish", fontWeight = FontWeight.Black, fontSize = 18.sp, modifier = Modifier.weight(1f))
            Box(
                Modifier.size(44.dp).clickable(onClickLabel = "Close", role = Role.Button) { FoodLog.clear() },
                contentAlignment = Alignment.Center,
            ) { Text("×", fontSize = 22.sp, color = c.mute) }
        }
        Field(
            place, { place = it.take(300) }, "Restaurant and city, or a menu link", Modifier.fillMaxWidth(),
            placeholder = "Wright's BBQ, Bentonville", imeAction = ImeAction.Next,
        )
        Field(
            dish, { dish = it.take(80) }, "What you had", Modifier.fillMaxWidth().padding(top = 6.dp),
            placeholder = "Woo Pig", imeAction = ImeAction.Search, onDone = { find() },
        )
        SpacedRow(Modifier.padding(top = 10.dp)) {
            InkButton("Find it", onClick = { find() }, enabled = !busy && place.isNotBlank())
            if (m.needsKey || (m.page == null && m.note != null)) {
                InkButton("Estimate from the name", ghost = true, enabled = !busy && dish.isNotBlank(), onClick = { FoodLog.estimateByName(context, place, dish) })
            }
        }
        m.note?.let { Text(it, color = c.cal, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 8.dp)) }

        if (m.needsKey && m.page == null) {
            Fine(
                "You can open the menu in your browser and use Share → Daily Facts instead. A web search key in Settings also finds menus more reliably.",
                Modifier.padding(top = 8.dp),
            )
            SpacedRow(Modifier.padding(top = 8.dp)) {
                InkButton("Search in browser", ghost = true, onClick = {
                    val q = RestaurantQuery(dish, place).let { listOf(it.placeName, it.city, "menu").filter { s -> s.isNotBlank() }.joinToString(" ") }
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://duckduckgo.com/?q=" + Web.encode(q)))) }
                })
                InkButton("Settings", ghost = true, onClick = { Nav.tab = Tab.Settings })
            }
        } else if (m.page == null && !busy && m.note == null) {
            Fine(
                (if (hasKey) "Searches the web with your key" else "Searches the web on your phone, opens the restaurant's menu") +
                    " and finds the dish. If the restaurant lists its calories, you'll see them; otherwise the app estimates from the description. " +
                    "You can also paste a menu link, or share a menu page from your browser to Daily Facts.",
                Modifier.padding(top = 8.dp),
            )
        }

        m.page?.let { page ->
            var filter by remember(page) { mutableStateOf(m.dish) }
            val f = filter.trim()
            val shown = if (f.isEmpty()) page.items
            else page.items.filter { it.name.contains(f, true) || it.description.contains(f, true) || MenuMatch.score(it.name, f) >= 0.6 }
            Text(
                "${page.title.ifBlank { page.host }} · ${page.items.size} dishes" + if (page.title.isNotBlank()) " on ${page.host}" else "",
                fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(top = 12.dp),
            )
            Field(filter, { filter = it.take(60) }, "Find on this menu", Modifier.fillMaxWidth().padding(top = 4.dp), imeAction = ImeAction.Search, onDone = {})
            Fine("Tap what you had.", Modifier.padding(top = 6.dp))
            shown.take(40).forEach { item -> MenuRow(item, enabled = !busy) { FoodLog.pick(context, item) } }
            if (shown.size > 40) Fine("Showing 40 of ${shown.size}. Type above to narrow it down.", Modifier.padding(top = 6.dp))
            if (shown.isEmpty()) Fine("Nothing on this menu matches \"$f\".", Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun MenuRow(item: MenuItem, enabled: Boolean, onPick: () -> Unit) {
    val c = LocalInk.current
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp)
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, onClickLabel = "Estimate ${item.name}", role = Role.Button, onClick = onPick),
    ) {
        Rule(1.dp, c.edge)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(item.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
            listOfNotNull(item.kcal?.let { "${fmt(it)} cal" }, item.price).takeIf { it.isNotEmpty() }?.let {
                Text(it.joinToString(" · "), fontSize = 14.sp, color = c.mute, modifier = Modifier.padding(start = 8.dp))
            }
        }
        if (item.description.isNotBlank()) {
            Text(item.description, fontSize = 13.sp, lineHeight = 17.sp, color = c.mute, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A restaurant dish's estimate: its parts (editable), a side or extra to add, and logging it as one food. */
@Composable
internal fun DishCard(e: DishEstimate, meal: String, busy: Boolean, hasMenu: Boolean, onAdd: (Food) -> Unit) {
    val c = LocalInk.current
    val context = LocalContext.current
    val total = Dishes.toFood(e, meal)
    var extra by remember(e.dish) { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).border(1.5.dp, c.ink).background(c.soft).padding(12.dp)) {
        Text(e.dish.name, fontWeight = FontWeight.Black, fontSize = 20.sp, lineHeight = 24.sp)
        val sub = listOfNotNull(e.place.takeIf { it.isNotBlank() }, e.dish.price, e.source?.let { "menu from $it" })
        if (sub.isNotEmpty()) Text(sub.joinToString(" · "), fontSize = 13.sp, color = c.mute)
        if (e.dish.description.isNotBlank()) {
            Text("“${e.dish.description}”", fontSize = 14.sp, lineHeight = 19.sp, fontStyle = FontStyle.Italic, modifier = Modifier.padding(top = 6.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Estimate", fontWeight = FontWeight.Black, fontSize = 18.sp, modifier = Modifier.weight(1f))
            Text("≈ ${fmt(total.kcal)} cal · ${fmt(total.protein)} g protein", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        e.listedKcal?.let { listed ->
            val off = kotlin.math.abs(total.kcal - listed) > maxOf(25, listed / 20)
            Text(
                "${e.source ?: "The menu"} lists ${fmt(listed)} calories for this" + if (off) "." else ", and the parts below match it.",
                fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 6.dp),
            )
            if (off) {
                InkButton("Use the listed ${fmt(listed)}", ghost = true, modifier = Modifier.padding(top = 6.dp), enabled = !busy, onClick = { FoodLog.setDish(e.matchListed()) })
            }
        }
        LookupRows(
            e.lookup, meal,
            onChange = { FoodLog.setDish(e.copy(lookup = it)) },
            onEmpty = { FoodLog.setDish(null) },
            from = { "menu: ${it.parsed.text.lowercase()}" },
        )
        if (e.choice) {
            Text("Doesn't include your side. Add it below.", color = c.cal, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
        }
        SpacedRow(Modifier.padding(top = 8.dp)) {
            Field(
                extra, { extra = it.take(80) }, "Add a side or extra", Modifier.weight(1f),
                placeholder = "mac and cheese", imeAction = ImeAction.Search,
                onDone = { if (extra.isNotBlank()) { FoodLog.addToDish(context, extra); extra = "" } },
            )
            InkButton("Add", ghost = true, enabled = !busy && extra.isNotBlank(), onClick = { FoodLog.addToDish(context, extra); extra = "" })
        }
        Fine(
            if (e.listedKcal != null && kotlin.math.abs(total.kcal - e.listedKcal) <= maxOf(25, e.listedKcal / 20)) {
                "Calories from the restaurant; protein, vitamins and minerals estimated from the parts with USDA FoodData Central, so treat those as rough."
            } else {
                (if (e.byAi) "Parts read on the phone by on-device AI" else "Parts worked out from the menu description") +
                    " with typical restaurant portions; nutrients from USDA FoodData Central. Restaurants don't publish weights, so this is " +
                    "likely within 25–30%. Use − + if yours was bigger or smaller."
            },
            Modifier.padding(top = 10.dp),
        )
        e.lookup.aiNote?.let { Fine(it, Modifier.padding(top = 6.dp), color = c.cal) }
        if (hasMenu) {
            Text(
                "Back to the menu",
                color = c.ink, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                modifier = Modifier.padding(top = 4.dp).heightIn(min = 44.dp).clickable(role = Role.Button) { FoodLog.backToMenu() }.padding(vertical = 12.dp),
            )
        }
        SpacedRow(Modifier.padding(top = 6.dp)) {
            InkButton("Add to $meal", enabled = !busy, onClick = { onAdd(total) })
            InkButton("Discard", ghost = true, onClick = { FoodLog.clear() })
        }
    }
}
