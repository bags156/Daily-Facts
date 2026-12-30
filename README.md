# Daily Facts for Android

A weight-loss companion laid out like a Nutrition Facts label for your whole day: calories left as the big number, then your budget, food and exercise, then protein, water and steps as a percent of each goal. Built for a desk-job routine. No account, no cloud service and no analytics. Android 8.0+ (API 26); targets Android 16 (API 36).

This is the phone version of the Daily Facts web page. It keeps its own log on the phone; you can bring the web log over (see **Import from the web version**). Food understanding and health suggestions run on the phone with Gemini Nano or Gemma 4.

## What it does

- **Plan:** enter age, height, weight, goal and pace (½, 1 or 1½ lb a week). The app works out a daily calorie budget: resting burn from the Mifflin-St Jeor formula, ×1.2 for a desk-job day, minus 500 calories per pound a week. It never goes below 1,500 (men) or 1,200 (women), refuses goals under a healthy BMI for your height, and recalculates from your 7-day trend weight, so the budget comes down as you do. Protein target is 0.8 g per pound of goal weight.
- **Log food in plain words:** type "2 eggs, toast with butter and a large latte" and tap **Look up**. The on-device AI splits it into foods and amounts and picks the closest match from the built-in USDA food database; you can change the match or the amount before adding. Recent foods are one tap.
- **Scan barcodes:** **Scan barcode** opens Google's scanner (no camera permission needed). The product comes from Open Food Facts; if it isn't there, type its Nutrition Facts once and it scans next time. Every product is cached on the phone, so rescans work offline.
- **Restaurant dishes:** for places that don't publish nutrition, open the restaurant's menu in your browser and **Share → Daily Facts**, then tap what you had (or just type "went to Wright's BBQ in Bentonville and got the Woo Pig": the app searches DuckDuckGo in an off-screen browser on the phone, opens the menu and finds the dish; a Tavily or Brave key makes searching more reliable). If the restaurant lists the dish's calories, the app shows them and can match its estimate to them. Otherwise it reads the dish's menu description, breaks it into parts with typical restaurant portions (on-device AI, or the app's own portion rules), and looks each part up in the USDA database. The Woo Pig (pulled pork topped with jalapeño cheddar sausage, coleslaw and BBQ sauce) comes out around 740 calories before the side. Each part can be adjusted, sides can be added, and it's logged as one food marked as an estimate. Chain restaurants already in the USDA database (a Big Mac, say) come straight from there. Menus built by scripts (Toast and other ordering sites) are opened in an off-screen browser on the phone.
- **Nutrition label:** the Today tab reads like a Nutrition Facts panel for your day: calories left, then total fat, saturated fat, sodium, carbohydrate, fiber, sugars and protein, then vitamin D, calcium, iron and potassium, water and steps, each against your daily goal.
- **Health tab:** a week of findings from plain rules (protein, fiber, sodium, saturated fat, 14 vitamins and minerals against the National Academies' targets for your age and sex, calories against the floor, water, steps, sleep, weight pace), with foods that would help. The on-device AI turns them into three suggestions and answers questions like "can I fit pizza in tonight?" using your actual numbers. Full table of macros, vitamins and minerals for today or the 7-day average.
- **Meals tab (meal planner):** set a weekly grocery budget, how many people are eating, and how many dinners, lunches and breakfasts to plan (say $125 for two, 5 dinners, 5 lunches, a rotation of 3 breakfasts). The app picks a week from its 39 recipes (Mexican, Indian, Greek, Korean-style, Cajun and more; most under 40 minutes). Recipes are chosen so the meals cover your nutrient targets, the groceries fit the budget, and proteins and cuisines don't repeat too much, with a fish meal or two and a meatless dinner. Some lunches are the night before's leftovers. Your portion is sized to your calorie budget (breakfast 25%, lunch 30%, dinner 35%; the rest is for snacks), and everyone else gets a standard serving. Each recipe shows ingredients for the whole household, steps, and your portion's calories and protein, with **Swap**, **Lock** and **Log it**. Today shows the day's planned meals as one-tap buttons. The shopping list is grouped by aisle with estimated Walmart prices. Tap an item to search for it at Walmart (the app opens if it's installed), check items off, share the list, or fix a price: the planner plans with your prices from then on. Staples left over (rice, oats, cans, frozen) are used first the following week. Nutrients come from the same USDA database as the log. Recipes and prices are in `scripts/planner_data.py`.
- **Meal reminders:** turn on breakfast, lunch and dinner reminders in Settings and set each time. A reminder only shows if that meal isn't logged yet, says how many calories and how much protein you have left, and opens Today with that meal selected.
- **Water, steps, activity, weight:** tap glasses for water, or log a water as food ("lime LaCroix", "16 oz water", a scanned bottle) and it counts toward the water goal too (plain, sparkling, mineral and flavored waters; not coffee, tea or soda); steps fill in from Health Connect (your Oura Ring app's export, or the phone's pedometer); workouts add their burn above resting (MET − 1); weigh-ins show a 7-day trend, recent pace and goal date, plus a 4-week grid of goals met.

## On-device AI

Chosen under **Settings → On-device AI**:

- **Gemini Nano (default):** Google's on-device model, kept by Android's AICore service and reached through ML Kit's Prompt API. Nothing to download into the app. Supported on the OnePlus 15. It isn't available with an unlocked bootloader or with AICore disabled. Choose **Full** (better answers) or **Fast**, and **Stable** or **Preview** (Google's newest, when offered).
- **Gemma 4:** Google's open model (Apache 2.0), run inside the app by LiteRT-LM. Choose **E2B** (2.6 GB, faster) or **E4B** (3.7 GB, smarter), and **GPU** or **CPU**. A one-time download from Hugging Face (`litert-community/gemma-4-E2B-it-litert-lm` / `gemma-4-E4B-it-litert-lm`), or **Choose file** if you already have the `.litertlm` file. If Gemma ever closes the app while loading or answering on the GPU, the next start switches it to the CPU and says so.
- **Off:** food lookups use the plain database search; findings still update.

Also in Settings: whether the model reads food descriptions (off = plain search, quicker), a **Test** button that times a sample answer, and a log of recent AI activity (load times, timeouts, crashes) for troubleshooting on the phone. A lookup never waits forever: if the model doesn't answer in time, it falls back to the plain search and says why.

The model reads text and writes words. Nutrient numbers always come from the database, and the health findings come from fixed rules, so a model mistake can't change your totals. It's prompted not to diagnose, not to suggest supplement doses, and never to suggest eating under the calorie floor.

## Data and privacy

- Food data: USDA FoodData Central, public domain. FNDDS survey foods (as eaten, with household portions) and SR Legacy (ingredients): 13,224 foods with 22 nutrients each. Rebuilt by **Actions → Build food data** (`scripts/build_foods.py`).
- Your log is one JSON file in the app's private storage, and the meal plan another. Prices are estimates written into the app; it doesn't connect to Walmart, which only opens when you tap an item. Android backup is off for it (health data), so use **Settings → Your data → Export** now and then.
- Health Connect: reads steps and, if you turn it on, sleep. Writes nothing.
- The internet is used only for barcode lookups (the barcode number goes to Open Food Facts; nothing else; can be turned off in Settings), the optional Gemma download, and restaurant menus: a page you share is read directly from the restaurant's site, and searching sends the restaurant, city and dish you typed to DuckDuckGo (or Bing or Brave Search if it shows a robot check), or to Tavily or Brave's API if you add a key under **Settings → Restaurant menus**. Tavily's free plan has 1,000 searches a month with no card; Brave needs a card on file.

## Install

Releases are signed with the public key in `signing/`, so each one installs over the last.

**Obtainium (recommended):** add `https://github.com/bags156/Daily-Facts` as an app. It picks up each new release.

**By hand:** download `Daily-Facts-vX.Y.Z.apk` from Releases and open it on the phone. Allow installs from that source if Android asks.

**Test builds:** every push builds a debug APK under **Actions → Build Android APK → Daily-Facts-debug**. It's signed with the same key, so it also installs over a release.

## Import from the web version

On the web page, go to **Plan → Copy all data as JSON**. In the app, go to **Settings → Your data**, paste it and tap **Import pasted data**. Days you've already logged on the phone are kept; days, weigh-ins and the plan you don't have yet are added. **Import file** reads a file exported from either version.

## Checking the UI without a phone

Every push to a branch other than `main` runs **UI screenshots**: it boots an emulator, opens the app on sample data (debug builds only), captures every screen in light and dark, and pushes the PNGs and logcat to the `ci-screenshots` branch.

## Releasing

Change `version.txt` (for example to `0.2.0`) and push to `main` or `claude/daily-facts`. **Release APK** builds, tests, signs and publishes `v0.2.0`.

## Limits

Calorie numbers are estimates. Restaurant dishes are the roughest, since menus rarely give weights (expect about ±25–30%). Formulas for resting burn are typically within about 10% for most people, and database portions and food labels have their own error. Use the trend on the Progress tab to adjust. Grocery prices are estimates of Walmart store-brand prices from December 2026 and vary by store and week; correct the ones that are off. This app isn't medical advice; talk to a doctor before a diet if you have a health condition.
