package io.github.bags156.dailyfacts.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bags156.dailyfacts.data.AppData
import io.github.bags156.dailyfacts.data.NUTRIENT_BY_KEY
import io.github.bags156.dailyfacts.data.TargetKind
import io.github.bags156.dailyfacts.food.Web
import io.github.bags156.dailyfacts.plan.MealPlans
import io.github.bags156.dailyfacts.plan.Meal
import io.github.bags156.dailyfacts.plan.PlanSettings
import io.github.bags156.dailyfacts.plan.Planner
import io.github.bags156.dailyfacts.plan.ShopLine
import io.github.bags156.dailyfacts.plan.ShoppingList
import io.github.bags156.dailyfacts.plan.Slot
import io.github.bags156.dailyfacts.plan.WeekPlan
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DAY_HEAD = DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.US)
private val WEEK_HEAD = DateTimeFormatter.ofPattern("MMM d", Locale.US)

/** Nutrients the week's summary shows, in order. */
private val SUMMARY = listOf("pro", "fib", "k", "ca", "mg", "fe", "vD", "vC", "fol", "na")

private fun money(v: Double) = "$" + String.format(Locale.US, "%.2f", v)

/** A planner for you, rebuilt when your plan or your prices change. */
@Composable
private fun rememberPlanner(data: AppData, prices: Map<String, Double>): Planner? {
    val context = LocalContext.current
    val p by produceState<Planner?>(null, data.profile, data.weights, prices) {
        value = runCatching { MealPlans.planner(context, data, prices) }.getOrNull()
    }
    return p
}

@Composable
fun MealsScreen(data: AppData) {
    val st by MealPlans.state.collectAsState()
    val planner = rememberPlanner(data, st.prices)
    val plan = st.plan
    var editing by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf(MealPlans.debugView?.takeIf { it != "list" }) }
    val list = remember(plan, planner) { if (plan != null && planner != null) planner.shoppingList(plan.slots, plan.settings.people, plan.onHand) else null }
    val listState = rememberLazyListState()
    LaunchedEffect(list != null) {
        if (list != null && MealPlans.debugView == "list") listState.scrollToItem(listState.layoutInfo.totalItemsCount - 1)
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 120.dp),
    ) {
        item {
            ScreenTitle("Meals")
            Fine(
                "A week of dinners, lunches and breakfasts for your household, picked to fit your grocery budget and to cover your nutrients.",
                Modifier.padding(top = 6.dp),
            )
        }
        if (plan == null || editing) {
            item { PlanSettingsPanel(data, st.settings, plan != null, st.busy, st.error, onDone = { editing = false }) }
        }
        if (plan != null && planner != null && list != null) {
            item { WeekSummary(data, plan, planner, list, st.busy, st.error, onSettings = { editing = !editing }) }
            days(plan, planner, open, { open = if (open == it) null else it }, data)
            item { ShoppingPanel(plan, list, st.prices, planner.pricesAsOf) }
        } else if (plan != null) {
            item { Fine("Loading your plan…", Modifier.padding(top = 24.dp)) }
        }
    }
}

/* ---------- settings ---------- */

@Composable
private fun PlanSettingsPanel(data: AppData, s: PlanSettings, hasPlan: Boolean, busy: Boolean, error: String?, onDone: () -> Unit) {
    val c = LocalInk.current
    val context = LocalContext.current
    var budget by rememberSaveable(s) { mutableStateOf(trim(s.budget)) }
    var people by rememberSaveable(s) { mutableStateOf(s.people) }
    var dinners by rememberSaveable(s) { mutableStateOf(s.dinners) }
    var lunches by rememberSaveable(s) { mutableStateOf(s.lunches) }
    var breakfastDays by rememberSaveable(s) { mutableStateOf(s.breakfastDays) }
    var kinds by rememberSaveable(s) { mutableStateOf(s.breakfastKinds) }
    var avoid by rememberSaveable(s) { mutableStateOf(s.avoid.joinToString(", ")) }

    Panel(if (hasPlan) "Planner settings" else "Plan your week") {
        Field(budget, { budget = it.filter { ch -> ch.isDigit() || ch == '.' }.take(6) }, "Grocery budget for the week ($)", Modifier.fillMaxWidth(), decimal = true)
        Text("People eating", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
        Choices(listOf("1", "2", "3", "4"), people - 1, { people = it + 1 })
        Fine(
            if (people > 1) "Your portions are sized to your calorie budget; everyone else gets a standard serving."
            else "Portions are sized to your calorie budget.",
            Modifier.padding(top = 6.dp),
        )
        Counter("Dinners", dinners, 0..7) { dinners = it }
        Counter("Lunches", lunches, 0..7) { lunches = it }
        Counter("Days with breakfast", breakfastDays, 0..7) { breakfastDays = it }
        Text("Breakfasts to rotate", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
        Choices(listOf("1", "2", "3", "4"), kinds - 1, { kinds = it + 1 })
        Field(
            avoid, { avoid = it.take(120) }, "Foods to leave out", Modifier.fillMaxWidth().padding(top = 14.dp),
            placeholder = "pork, fish, peanuts",
        )
        Fine("Lunches are sometimes last night's dinner, when it keeps.", Modifier.padding(top = 8.dp))
        val settings = PlanSettings(
            budget = budget.toDoubleOrNull()?.coerceIn(20.0, 1000.0) ?: s.budget,
            people = people,
            dinners = dinners,
            lunches = lunches,
            breakfastDays = breakfastDays,
            breakfastKinds = kinds,
            avoid = avoid.split(',').map { it.trim() }.filter { it.isNotEmpty() },
        )
        SpacedRow(Modifier.padding(top = 14.dp)) {
            InkButton(
                if (busy) "Planning…" else if (hasPlan) "Save and re-plan" else "Plan my week",
                onClick = {
                    MealPlans.make(context, data, settings)
                    onDone()
                },
                enabled = !busy && data.profile != null,
            )
            if (hasPlan) InkButton("Cancel", onClick = onDone, ghost = true)
        }
        if (error != null) Text(error, color = c.cal, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun Counter(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        StepButton("−", "Fewer ${label.lowercase()}", enabled = value > range.first) { onChange(value - 1) }
        Text(value.toString(), fontSize = 20.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, modifier = Modifier.width(48.dp))
        StepButton("+", "More ${label.lowercase()}", enabled = value < range.last) { onChange(value + 1) }
    }
}

/* ---------- the week ---------- */

@Composable
private fun WeekSummary(data: AppData, plan: WeekPlan, planner: Planner, list: ShoppingList, busy: Boolean, error: String?, onSettings: () -> Unit) {
    val c = LocalInk.current
    val context = LocalContext.current
    val today = LocalDate.now()
    val ending = MealPlans.ending(plan, today)
    val budget = plan.settings.budget
    val cov = remember(plan, planner) { planner.coverage(plan.slots).associateBy { it.key } }

    Panel("Week of ${plan.weekStart.format(WEEK_HEAD)}") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(money(list.checkout), fontSize = 32.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            Text("of your ${money(budget)} budget", color = c.mute)
        }
        Meter((list.checkout / budget).toFloat(), color = if (list.checkout > budget) c.cal else c.ink, modifier = Modifier.padding(top = 6.dp))
        val notes = buildList {
            add("Estimated groceries at Walmart for ${plan.settings.people} ${if (plan.settings.people == 1) "person" else "people"}, not counting pantry basics.")
            if (list.carriesOver >= 3) add("About ${money(list.carriesOver)} of it is staples you'll still have afterwards (rice, oats, cans, frozen), and next week's plan uses them first.")
            if (plan.onHand.isNotEmpty()) add("Uses what's left of last week's staples first.")
            if (list.checkout > budget) add("Over budget: tap New plan, or raise the budget in Settings.")
        }
        notes.forEach { Fine(it, Modifier.padding(top = 6.dp)) }

        Text("Nutrients from these meals", fontWeight = FontWeight.Black, fontSize = 16.sp, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
        SUMMARY.forEach { k ->
            val cv = cov[k] ?: return@forEach
            val n = NUTRIENT_BY_KEY[k] ?: return@forEach
            val pctV = (cv.ratio * 100).toInt()
            val limit = cv.kind == TargetKind.AtMost
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(n.name, fontSize = 14.sp, modifier = Modifier.width(110.dp))
                Meter(
                    if (limit) cv.ratio.toFloat() else cv.ratio.toFloat().coerceAtMost(1f),
                    color = if (limit && cv.ratio > 1) c.cal else c.meals[1],
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (limit) "$pctV% of limit" else "$pctV%",
                    fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.width(96.dp),
                )
            }
        }
        val kcal = cov["kcal"]?.target ?: 0.0
        Fine(
            "Your portions are sized so each meal brings its share of your calorie budget (breakfast 25%, lunch 30%, dinner 35%; " +
                "snacks get the rest). 100% means the planned meals bring their share of that nutrient.",
            Modifier.padding(top = 8.dp),
        )
        val pro = cov["pro"]
        if (pro != null && pro.ratio < 0.9 && kcal > 0) {
            Fine(
                "Protein is short of your target: a Greek yogurt or cottage cheese snack (about 20 g) closes most of the gap.",
                Modifier.padding(top = 6.dp),
                color = c.ink,
            )
        }
        SpacedRow(Modifier.padding(top = 14.dp)) {
            InkButton(
                if (busy) "Planning…" else if (ending) "Plan next week" else "New plan",
                onClick = { MealPlans.make(context, data) },
                enabled = !busy,
            )
            InkButton("Settings", onClick = onSettings, ghost = true)
        }
        if (!ending && plan.slots.any { it.locked }) Fine("Locked meals stay when you re-plan.", Modifier.padding(top = 6.dp))
        if (error != null) Text(error, color = c.cal, modifier = Modifier.padding(top = 10.dp))
    }
}

private fun LazyListScope.days(plan: WeekPlan, planner: Planner, open: String?, onOpen: (String) -> Unit, data: AppData) {
    val today = LocalDate.now()
    for (d in 0..6) {
        val slots = plan.slots.filter { it.day == d }.sortedBy { it.meal.ordinal }
        if (slots.isEmpty()) continue
        item(key = "day-$d") {
            val c = LocalInk.current
            val date = plan.date(d)
            Column(Modifier.padding(top = 22.dp)) {
                Rule(3.dp)
                Text(
                    date.format(DAY_HEAD) + if (date == today) " · today" else "",
                    fontWeight = FontWeight.Black, fontSize = 18.sp, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                )
                slots.forEach { s ->
                    MealRow(plan, planner, s, open == s.key, { onOpen(s.key) })
                    if (open == s.key) RecipeCard(plan, planner, s, data)
                }
                if (date == today) Fine("Tap a meal to see the recipe and log it.", Modifier.padding(top = 4.dp), color = c.mute)
            }
        }
    }
}

@Composable
private fun MealRow(plan: WeekPlan, planner: Planner, s: Slot, open: Boolean, onClick: () -> Unit) {
    val c = LocalInk.current
    val f = remember(s) { planner.food(s) }
    val logged = MealPlans.logKey(plan, s) in plan.logged
    Column {
        Rule(1.dp, c.edge)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClickLabel = if (open) "Hide recipe" else "Show recipe", role = Role.Button, onClick = onClick)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(10.dp).background(c.meals[s.meal.ordinal]))
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = c.mute, fontSize = 13.sp, fontWeight = FontWeight.Bold)) { append(s.meal.label.uppercase()) }
                        val tags = listOfNotNull(
                            if (s.leftoverOf != null) "leftovers" else null,
                            if (s.locked) "locked" else null,
                            if (logged) "logged" else null,
                        )
                        if (tags.isNotEmpty()) withStyle(SpanStyle(color = c.mute, fontSize = 13.sp)) { append("  ·  " + tags.joinToString(" · ")) }
                    },
                )
                Text(planner.recipe(s.recipeId)?.name ?: s.recipeId, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 10.dp)) {
                Text("${fmt(f.kcal)} cal", fontWeight = FontWeight.Bold)
                Text("${f.protein} g protein", color = c.mute, fontSize = 13.sp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecipeCard(plan: WeekPlan, planner: Planner, s: Slot, data: AppData) {
    val c = LocalInk.current
    val context = LocalContext.current
    val r = planner.recipe(s.recipeId) ?: return
    val people = plan.settings.people
    // Cooking tonight for tomorrow's lunch too? Then the ingredients cover both meals.
    val nextLunch = plan.slots.firstOrNull { it.leftoverOf == s.day && s.meal == Meal.Dinner }
    val servings = s.portion + (people - 1) + (nextLunch?.let { it.portion + (people - 1) } ?: 0.0)
    val f = remember(s) { planner.food(s) }
    val logged = MealPlans.logKey(plan, s) in plan.logged
    val date = plan.date(s.day)

    Column(Modifier.fillMaxWidth().background(c.soft).padding(12.dp)) {
        if (s.leftoverOf != null) {
            Text(
                "Leftovers from ${plan.date(s.leftoverOf).dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }}'s dinner. " +
                    "It was cooked with extra for today.",
                fontSize = 15.sp,
            )
        } else {
            Text(r.blurb, fontSize = 15.sp)
            Fine("${r.minutes} min · ${r.cuisine} · makes ${trim(Math.round(servings * 2) / 2.0)} servings", Modifier.padding(top = 4.dp))
            if (nextLunch != null) Fine("Includes extra for tomorrow's lunch.", Modifier.padding(top = 2.dp), color = c.ink)
            Text("Ingredients", fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
            r.ingredients.forEach { ing ->
                val item = planner.item(ing.item) ?: return@forEach
                val g = ing.g * servings
                Text(
                    buildAnnotatedString {
                        append("• ${item.line(g)}")
                        withStyle(SpanStyle(color = c.mute)) { append("  ${fmt(g)} g") }
                    },
                    fontSize = 15.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Text("Steps", fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
            r.steps.forEachIndexed { i, step -> Text("${i + 1}. $step", fontSize = 15.sp, modifier = Modifier.padding(top = 3.dp)) }
        }
        Text(
            "Your portion: ${Planner.servings(s.portion)} · ${fmt(f.kcal)} cal · ${f.protein} g protein · ${fmt(f.nutrients["fib"] ?: 0.0)} g fiber",
            fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp),
        )
        FlowRow(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            InkButton(
                if (logged) "Logged" else "Log it" + if (date != LocalDate.now()) " for ${date.dayOfWeek.name.take(3).lowercase().replaceFirstChar { it.uppercase() }}" else "",
                onClick = {
                    MealPlans.log(planner, s)?.let { undo -> Toasts.show("Added ${r.name} to ${s.meal.label.lowercase()}", undo) }
                },
                enabled = !logged,
            )
            InkButton("Swap", onClick = { MealPlans.swap(context, data, s.key) }, ghost = true)
            InkButton(if (s.locked) "Unlock" else "Lock", onClick = { MealPlans.toggleLock(s.key) }, ghost = true)
        }
    }
}

/* ---------- the shopping list ---------- */

private fun walmart(context: Context, query: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.walmart.com/search?q=" + Web.encode(query)))) }
}

private fun shareText(plan: WeekPlan, list: ShoppingList): String = buildString {
    append("Groceries for the week of ${plan.weekStart.format(WEEK_HEAD)} (about ${money(list.checkout)})\n")
    list.toBuy.filter { it.packages > 0 }.groupBy { it.item.section }.forEach { (section, lines) ->
        append("\n$section\n")
        lines.forEach { l -> append("- ${if (l.packages > 1) "${l.packages} × " else ""}${l.item.name}\n") }
    }
    if (list.pantry.isNotEmpty()) {
        append("\nCheck the pantry\n")
        list.pantry.forEach { append("- ${it.item.name}\n") }
    }
}

@Composable
private fun ShoppingPanel(plan: WeekPlan, list: ShoppingList, prices: Map<String, Double>, pricesAsOf: String) {
    val c = LocalInk.current
    val context = LocalContext.current
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val buy = list.toBuy.filter { it.packages > 0 }
    val have = list.toBuy.filter { it.packages == 0 }
    val left = buy.filter { it.item.key !in plan.bought }

    Panel("Shopping list") {
        Fine("Tap an item to find it at Walmart, the box to check it off, or the price to fix it.")
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.Bottom) {
            Text("${left.size} to get", fontWeight = FontWeight.Black, fontSize = 18.sp, modifier = Modifier.weight(1f))
            Text("${money(left.sumOf { it.cost })} left", fontWeight = FontWeight.Bold)
        }
        SpacedRow(Modifier.padding(top = 10.dp)) {
            InkButton("Share list", onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText(plan, list))
                runCatching { context.startActivity(Intent.createChooser(send, "Share the shopping list")) }
            })
            InkButton("Walmart", onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.walmart.com/"))) } }, ghost = true)
        }
        buy.groupBy { it.item.section }.forEach { (section, lines) ->
            Text(section, fontWeight = FontWeight.Black, fontSize = 16.sp, modifier = Modifier.padding(top = 18.dp, bottom = 2.dp))
            lines.forEach { l ->
                ShopRow(l, l.item.key in plan.bought, l.item.key in prices, editing == l.item.key, { editing = if (editing == l.item.key) null else l.item.key }) { walmart(context, l.item.query) }
            }
        }
        if (have.isNotEmpty()) {
            Text("Left from last week", fontWeight = FontWeight.Black, fontSize = 16.sp, modifier = Modifier.padding(top = 18.dp, bottom = 2.dp))
            Fine(have.joinToString(", ") { it.item.name.substringBefore(",") })
        }
        if (list.pantry.isNotEmpty()) {
            Text("Check your pantry", fontWeight = FontWeight.Black, fontSize = 16.sp, modifier = Modifier.padding(top = 18.dp, bottom = 2.dp))
            Fine("Basics the recipes use a little of. Not in the total; the price is what one costs if you're out.")
            list.pantry.forEach { l ->
                ShopRow(l, l.item.key in plan.bought, l.item.key in prices, editing == l.item.key, { editing = if (editing == l.item.key) null else l.item.key }, pantry = true) { walmart(context, l.item.query) }
            }
        }
        Fine(
            "Prices are estimates of Walmart store-brand prices (${monthName(pricesAsOf)}) and vary by store. Fix any that are off and the planner uses yours.",
            Modifier.padding(top = 14.dp),
        )
    }
}

private fun monthName(ym: String): String = runCatching {
    LocalDate.parse("$ym-01").format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US))
}.getOrDefault(ym)

@Composable
private fun ShopRow(l: ShopLine, bought: Boolean, yourPrice: Boolean, editing: Boolean, onPrice: () -> Unit, pantry: Boolean = false, onOpen: () -> Unit) {
    val c = LocalInk.current
    Column {
        Rule(1.dp, c.edge)
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clickable(onClickLabel = if (bought) "Uncheck ${l.item.name}" else "Check off ${l.item.name}", role = Role.Checkbox) {
                    MealPlans.toggleBought(l.item.key)
                },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(22.dp).border(2.dp, c.ink).background(if (bought) c.ink else c.bg),
                    contentAlignment = Alignment.Center,
                ) { if (bought) Text("✓", color = c.bg, fontSize = 14.sp, fontWeight = FontWeight.Black) }
            }
            Column(
                Modifier.weight(1f).clickable(onClickLabel = "Find ${l.item.name} at Walmart", role = Role.Button, onClick = onOpen).padding(vertical = 6.dp),
            ) {
                Text(
                    (if (l.packages > 1) "${l.packages} × " else "") + l.item.name,
                    fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (bought) c.mute else c.ink,
                )
                Text(
                    (if (pantry) "about ${l.item.amount(l.grams)}" else "uses ${l.item.amount(l.grams)}") + " · " +
                        l.usedIn.take(2).joinToString(", ") + if (l.usedIn.size > 2) " +${l.usedIn.size - 2}" else "",
                    fontSize = 13.sp, color = c.mute, maxLines = 1,
                )
            }
            Box(
                Modifier.heightIn(min = 48.dp).clickable(onClickLabel = "Change the price", role = Role.Button, onClick = onPrice).padding(start = 10.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Text(
                    money(if (pantry) l.price else l.cost) + if (yourPrice) "*" else "",
                    fontWeight = if (pantry) FontWeight.Normal else FontWeight.Bold,
                    color = if (pantry || bought) c.mute else c.ink,
                )
            }
        }
        if (editing) PriceEditor(l, yourPrice)
    }
}

@Composable
private fun PriceEditor(l: ShopLine, yourPrice: Boolean) {
    var text by rememberSaveable(l.item.key) { mutableStateOf(String.format(Locale.US, "%.2f", l.price)) }
    Column(Modifier.fillMaxWidth().padding(start = 48.dp, bottom = 10.dp)) {
        val label = if (l.item.name.contains(", ")) "Price for ${l.item.name.substringAfter(", ")}" else "Price each"
        Field(text, { text = it.filter { ch -> ch.isDigit() || ch == '.' }.take(7) }, label, Modifier.fillMaxWidth(), decimal = true)
        SpacedRow(Modifier.padding(top = 8.dp)) {
            InkButton("Save price", onClick = { text.toDoubleOrNull()?.let { MealPlans.setPrice(l.item.key, it) } })
            if (yourPrice) InkButton("Use estimate", onClick = { MealPlans.setPrice(l.item.key, null) }, ghost = true)
        }
        Fine("Estimate: ${money(l.item.price)}. * marks a price you set.", Modifier.padding(top = 6.dp))
    }
}

/* ---------- Today: log a planned meal in one tap ---------- */

/** Planned meals for [date] not logged yet, as one-tap buttons. Nothing when there's no plan for that day. */
@Composable
fun PlannedMeals(date: String, data: AppData) {
    val st by MealPlans.state.collectAsState()
    val plan = st.plan ?: return
    val d = runCatching { LocalDate.parse(date) }.getOrNull() ?: return
    val day = java.time.temporal.ChronoUnit.DAYS.between(plan.weekStart, d).toInt()
    if (day !in 0..6) return
    val todo = plan.slots.filter { it.day == day && MealPlans.logKey(plan, it) !in plan.logged }.sortedBy { it.meal.ordinal }
    if (todo.isEmpty()) return
    val planner = rememberPlanner(data, st.prices) ?: return
    Column(Modifier.padding(top = 14.dp)) {
        Text("From your meal plan", fontWeight = FontWeight.Black, fontSize = 15.sp)
        todo.forEach { s ->
            val c = LocalInk.current
            val f = remember(s) { planner.food(s) }
            val name = planner.recipe(s.recipeId)?.name ?: return@forEach
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp).border(1.5.dp, c.ink)
                    .clickable(onClickLabel = "Log $name", role = Role.Button) {
                        MealPlans.log(planner, s)?.let { undo -> Toasts.show("Added $name to ${s.meal.label.lowercase()}", undo) }
                    }
                    .heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).background(c.meals[s.meal.ordinal]))
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text("Log ${s.meal.label.lowercase()}" + if (s.leftoverOf != null) " (leftovers)" else "", fontSize = 13.sp, color = c.mute, fontWeight = FontWeight.Bold)
                    Text(name, fontWeight = FontWeight.Bold)
                }
                Text("${fmt(f.kcal)} cal", fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
            }
        }
    }
}

private fun trim(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.US, "%.1f", v)
