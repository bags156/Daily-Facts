package io.github.bags156.dailyfacts.food

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MenuTest {
    /** How Toast's ordering pages read as text (from a search result for Wright's BBQ, Bentonville). */
    private val toastText = """
        SANDWICHES
        - Smoked Chicken Sandwich
        Served with Choice of One Side
        ${'$'}12.00
        - Chicken Bacon Ranch Sandwich
        Smoked Chicken, Bacon Burnt Ends, Ranch Dressing. Served with Choice of One Side.
        ${'$'}14.00
        - Woo Pig${'$'}13.00Out of stock
        Pulled Pork Topped with Jalapeño Cheddar Sausage, Coleslaw, BBQ Sauce. Served with Choice of One Side
        - Pumba${'$'}19.00Out of stock
        BOWLS/NACHOS
        - Rocketman
        ${'$'}14.00
        Add to cart
    """.trimIndent()

    @Test
    fun readsDishesFromPageText() {
        val items = MenuParser.itemsFromText(toastText)
        val woo = items.single { it.name == "Woo Pig" }
        assertEquals("$13.00", woo.price)
        assertTrue(woo.description, woo.description.startsWith("Pulled Pork Topped with Jalapeño Cheddar Sausage"))
        assertEquals("SANDWICHES", woo.section)
        val cbr = items.single { it.name == "Chicken Bacon Ranch Sandwich" }
        assertEquals("$14.00", cbr.price)
        assertTrue(cbr.description.startsWith("Smoked Chicken, Bacon Burnt Ends"))
        assertEquals("BOWLS/NACHOS", items.single { it.name == "Rocketman" }.section)
        assertTrue(items.none { it.name.startsWith("Served") || it.name.startsWith("Add") })
    }

    @Test
    fun readsSchemaOrgMenus() {
        val html = """
            <html><head><title>Joe's Diner | Menu</title>
            <script type="application/ld+json">{"@context":"https://schema.org","@type":"Restaurant","name":"Joe's Diner",
            "hasMenu":{"@type":"Menu","hasMenuSection":[{"@type":"MenuSection","name":"Burgers","hasMenuItem":[
            {"@type":"MenuItem","name":"Patty Melt","description":"Beef patty, Swiss cheese, grilled onions on rye","offers":{"@type":"Offer","price":"11.50"}}]}]}}</script>
            </head><body><h1>Joe&#39;s Diner</h1></body></html>
        """.trimIndent()
        val page = MenuParser.parse(html, "https://joesdiner.example/menu")
        assertEquals("Joe's Diner", page.title)
        val melt = page.items.single { it.name == "Patty Melt" }
        assertEquals("Burgers", melt.section)
        assertEquals("$11.50", melt.price)
        assertEquals("Beef patty, Swiss cheese, grilled onions on rye", melt.description)
    }

    @Test
    fun readsOrderingSiteState() {
        val html = """
            <html><head><meta property="og:site_name" content="Smoke &amp; Co"></head><body><div id="root"></div>
            <script>window.__APP_STATE__ = {"menus":[{"name":"Lunch","groups":[{"name":"Plates","items":[
              {"__typename":"MenuItem","name":"Brisket Plate","description":"Half pound of brisket, two sides","price":21.5},
              {"__typename":"MenuItem","name":"Sweet Tea","description":"","price":3}
            ]}]}]};</script></body></html>
        """.trimIndent()
        val page = MenuParser.parse(html, "https://smoke.example")
        assertEquals("Smoke & Co", page.title)
        val plate = page.items.single { it.name == "Brisket Plate" }
        assertEquals("$21.50", plate.price)
        assertEquals("Plates", plate.section)
        assertTrue(page.items.any { it.name == "Sweet Tea" })
    }

    @Test
    fun readsPlainHtmlMenus() {
        val html = """
            <div class="item"><h3>Brisket Sandwich</h3><p>Chopped brisket, pickles, onions on a potato bun.</p><span class="price">${'$'}12.00</span></div>
            <div class="item"><h3>Frito Pie</h3><p>Fritos, chili, cheese, onions</p><span class="price">${'$'}9</span></div>
        """.trimIndent()
        val items = MenuParser.parse(html, "https://x.example").items
        assertEquals(listOf("Brisket Sandwich", "Frito Pie"), items.map { it.name })
        assertEquals("$9", items[1].price)
    }

    @Test
    fun findsTheDishHoweverItsWritten() {
        val items = listOf(MenuItem("Woo Pig"), MenuItem("Pumba"), MenuItem("Wright's Smash Burger"), MenuItem("2 Meat Sandwich"), MenuItem("Brisket Sandwich"))
        assertEquals("Woo Pig", MenuMatch.best(items, "woopig").first().name)
        assertEquals("Woo Pig", MenuMatch.best(items, "the woo pig").first().name)
        assertEquals("Wright's Smash Burger", MenuMatch.best(items, "smash burger").first().name)
        assertEquals("Brisket Sandwich", MenuMatch.best(items, "brisket sandwhich").first().name)
        assertEquals("2 Meat Sandwich", MenuMatch.best(items, "two meat sandwich").first().name)
        assertTrue(MenuMatch.best(items, "pad thai").isEmpty())
    }

    @Test
    fun findsADescriptionInRunningText() {
        val snippet = "Smoked Chicken, Bacon Burnt Ends, Ranch Dressing. Served with Choice of One Side.\n- Woo Pig\$13.00Out of stock\n" +
            "Pulled Pork Topped with Jalapeño Cheddar Sausage, Coleslaw, BBQ Sauce. Served with Choice of One Side\n- Pumba\$19.00Out of stock"
        assertEquals(
            "Pulled Pork Topped with Jalapeño Cheddar Sausage, Coleslaw, BBQ Sauce. Served with Choice of One Side",
            MenuMatch.around(snippet, "woopig"),
        )
        assertNull(MenuMatch.around(snippet, "brisket taco"))
    }

    @Test
    fun followsAHomePagesMenuLink() {
        val html = """<a href="/about">About us</a> <a href="/menu">Menu</a> <a href="https://order.toasttab.com/online/wrights">Order Online</a> <a href="tel:4795551234">Call</a>"""
        assertEquals(listOf("https://order.toasttab.com/online/wrights", "https://wrightsbbq.example/menu"), MenuSearch.menuLinks(html, "https://wrightsbbq.example/"))
    }

    @Test
    fun unwrapsSearchResultLinks() {
        assertEquals("https://wrightsbbq.com/menu/", MenuSearch.unwrap("https://duckduckgo.com/l/?uddg=https%3A%2F%2Fwrightsbbq.com%2Fmenu%2F&rut=abc"))
        assertEquals("https://wrightsbbq.com/menu/", MenuSearch.unwrap("//duckduckgo.com/l/?uddg=https%3A%2F%2Fwrightsbbq.com%2Fmenu%2F"))
        val b64 = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("https://wrightsbbq.com/".toByteArray())
        assertEquals("https://wrightsbbq.com/", MenuSearch.unwrap("https://www.bing.com/ck/a?!&&p=abc&u=a1$b64&ntb=1"))
        val hits = MenuSearch.hitsFromLinks(
            listOf(
                "https://duckduckgo.com/l/?uddg=https%3A%2F%2Fwrightsbbq.com%2F" to "Wright's Barbecue - Bentonville",
                "https://duckduckgo.com/settings" to "Settings",
                "https://www.facebook.com/wrightsbbq" to "Wright's BBQ | Facebook",
                "https://duckduckgo.com/l/?uddg=https%3A%2F%2Fwrightsbbq.com%2F" to "Wright's Barbecue - Bentonville",
                "https://www.yelp.com/biz/wrights-barbecue-bentonville" to "WRIGHT'S BARBECUE - Updated December 2026",
            ),
        )
        assertEquals(listOf("https://wrightsbbq.com/", "https://www.yelp.com/biz/wrights-barbecue-bentonville"), hits.map { it.url })
    }

    @Test
    fun readsCaloriesTheRestaurantLists() {
        assertEquals(850, MenuMatch.calories("Woo Pig \$13.00 850 Cal"))
        assertEquals(1250, MenuMatch.calories("Two Meat Plate 1,250 calories"))
        assertEquals(650, MenuMatch.calories("Brisket Sandwich 650-900 cal"))
        assertEquals(null, MenuMatch.calories("Woo Pig \$13.00"))
        val text = "Woo Pig\n\$13.00 · 850 Cal\nPulled Pork Topped with Jalapeño Cheddar Sausage\nPumba\n\$19.00 · 1,400 Cal"
        assertEquals(850, MenuMatch.listedCalories(text, "woopig"))
        assertEquals(null, MenuMatch.listedCalories("Woo Pig\nPulled pork, slaw\n\$13.00\nPumba\n1,400 Cal", "woo pig"))
        val html = """<script type="application/ld+json">{"@type":"MenuItem","name":"Woo Pig","description":"Pulled pork, sausage, slaw",
            "offers":{"price":"13.00"},"nutrition":{"@type":"NutritionInformation","calories":"850 calories"}}</script>"""
        assertEquals(850, MenuParser.parse(html, "https://x.example").items.single().kcal)
        val f = MenuSearch.dishOn(MenuParser.fromText(text, "https://wrightsbbq.example/menu", "Wright's"), "woo pig")
        assertEquals(850, f.listedKcal)
    }

    @Test
    fun knowsWhenASiteTurnsTheAppAway() {
        val check = MenuPage("https://order.toasttab.com/online/x", "Just a moment...", emptyList(), "order.toasttab.com\nVerifying you are human. This may take a few seconds.")
        assertTrue(MenuSearch.isBlocked(check))
        assertTrue(!MenuSearch.isBlocked(MenuPage("https://x.example", "Joe's Diner", listOf(MenuItem("Patty Melt")), "")))
        assertEquals("Wrights BBQ", MenuSearch.nameFromUrl("https://order.toasttab.com/online/wrights-bbq-new-location-208-ne-3rd-st"))
        assertEquals("Wrights BBQ", MenuSearch.nameFromUrl("https://www.toasttab.com/wrights-bbq-exisiting-location-2212-main-dr/v3"))
        assertEquals("Whole Hog Cafe Fayetteville", MenuSearch.nameFromUrl("https://www.toasttab.com/local/order/whole-hog-cafe-fayetteville"))
        assertEquals("wrightsbbq", MenuSearch.nameFromUrl("https://www.wrightsbbq.com/menu/"))
    }

    @Test
    fun understandsHowYouSayIt() {
        val q = RestaurantQuery.parse("I went to wrights bbq in Bentonville AR and got the woopig")!!
        assertEquals("woopig", q.dish)
        assertEquals("wrights bbq", q.placeName)
        assertEquals("Bentonville AR", q.city)
        assertEquals(RestaurantQuery("woo pig", "wrights"), RestaurantQuery.parse("woo pig at wrights"))
        assertEquals("brisket sandwich", RestaurantQuery.parse("had the brisket sandwich from Wright's Barbecue")!!.dish)
        assertEquals("chicken burrito bowl", RestaurantQuery.parse("I'm at Chipotle, had a chicken burrito bowl")!!.dish)
        assertNull(RestaurantQuery.parse("2 eggs and toast"))
        assertNull(RestaurantQuery.parse("coffee at home"))
        assertNull(RestaurantQuery.parse("salad with chicken from last night"))
        assertNull(RestaurantQuery.parse("orange juice from concentrate"))
        assertEquals("https://order.toasttab.com/online/wrights", Web.firstUrl("Wrights BBQ https://order.toasttab.com/online/wrights."))
    }

    @Test
    fun breaksTheWooPigIntoParts() {
        val parts = DishParts.guess("Woo Pig", "Pulled Pork Topped with Jalapeño Cheddar Sausage, Coleslaw, BBQ Sauce. Served with Choice of One Side")
        assertEquals(listOf("pulled pork", "smoked sausage", "coleslaw", "barbecue sauce", "hamburger bun"), parts.map { it.query })
        assertEquals(5.0, parts[0].amount!!, 0.01)
        assertEquals("oz", parts[0].unit)
        assertEquals(2.0, parts[1].amount!!, 0.01)
        assertTrue(DishParts.hasChoice("Served with Choice of One Side"))

        val burger = DishParts.guess("Wright's Smash Burger", "Brisket Smash Burger, American Cheese, Dijonnaise, Charred Onions, Pickles.")
        assertEquals(listOf("ground beef patty", "american cheese", "mayonnaise", "cooked onions", "pickles", "hamburger bun"), burger.map { it.query })
        val tacos = DishParts.guess("Street Tacos (3)", "Carne asada, onion, cilantro, salsa verde on corn tortillas")
        assertEquals(3.0, tacos.single { it.query == "corn tortilla" }.amount!!, 0.01)
        assertTrue(DishParts.guess("Two Meat Plate", "Two meats of your choice with 2 sides").isEmpty())
    }

    @Test
    fun wooPigComesOutAroundSevenHundredCalories() {
        val db = listOf("src/main/assets/foods.dat", "app/src/main/assets/foods.dat").map { File(it) }.firstOrNull { it.exists() }
            ?.inputStream()?.let { FoodDb.load(it) } ?: return
        val parts = DishParts.guess("Woo Pig", "Pulled Pork Topped with Jalapeño Cheddar Sausage, Coleslaw, BBQ Sauce")
        val kcal = parts.sumOf { p ->
            val f = db.search(p.query, 1, p.unit).first()
            f.nutrientsFor(FoodParser.resolve(f, p).grams)["kcal"] ?: 0.0
        }
        assertTrue("Woo Pig came to $kcal", kcal in 600.0..900.0)
    }

    /**
     * Reads real restaurant pages; runs only with MENU_LIVE=1 (a CI step), and writes what it saw to
     * build/menu-live.txt instead of failing, since the sites change.
     */
    @Test
    fun liveMenuPages() {
        if (System.getenv("MENU_LIVE") != "1") return
        val urls = listOf(
            "https://order.toasttab.com/online/wrights-bbq-new-location-208-ne-3rd-st",
            "https://www.toasttab.com/local/order/wrights-bbq-new-location-208-ne-3rd-st",
            "https://www.toasttab.com/wrights-bbq-new-location-208-ne-3rd-st/v3",
            "https://wrightsbbq.com/",
        )
        val out = StringBuilder()
        for (u in urls) {
            val r = runCatching { Web.get(u) }
            out.append("== $u\nHTTP: ").append(r.map { "${it.code} ${it.body.length} chars, final ${it.url}" }.getOrElse { "failed: ${it.message}" }).append('\n')
            r.getOrNull()?.let { res ->
                out.append("menu links: ").append(MenuSearch.menuLinks(res.body, res.url).take(6)).append('\n')
                out.append("first 600 chars of text: ").append(MenuParser.htmlToText(res.body).take(600).replace('\n', '|')).append('\n')
            }
            val page = runBlocking { MenuSearch.readMenu(u, null) }
            val f = MenuSearch.dishOn(page, "woopig")
            out.append("title: ${page.title}; items: ${page.items.size}; woo pig: ${f.match}\n")
            page.items.take(12).forEach { out.append("  - ${it.name} | ${it.price} | ${it.description.take(80)} | ${it.section}\n") }
        }
        // Searching without a key, over plain HTTP (the phone also has its browser for this).
        val (hits, text) = runBlocking { MenuSearch.browserSearch("wrights bbq bentonville ar menu woopig", null) {} }
        out.append("== DuckDuckGo without a key: ${hits.size} results, ${text.length} chars\n")
        hits.take(8).forEach { out.append("  - ${it.title} | ${it.url}\n") }
        val found = runBlocking { MenuSearch.find(null, RestaurantQuery("woopig", "wrights bbq in bentonville ar"), null) {} }
        out.append("find without a key: page ${found.page?.url} (${found.page?.items?.size} dishes), match ${found.match}, listed ${found.listedKcal}, note ${found.note}\n")
        File("build").mkdirs()
        File("build/menu-live.txt").writeText(out.toString())
        assertNotNull(out)
    }
}
