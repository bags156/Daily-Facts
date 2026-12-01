# Daily Facts for Android

A weight-loss companion laid out like a Nutrition Facts label for your whole day: calories left as the big number, then your budget, food and exercise, then protein, water and steps as a percent of each goal. Built for a desk-job routine. No account, no cloud service and no analytics. Android 8.0+ (API 26); targets Android 16 (API 36).

This is the phone version of the Daily Facts web page. It keeps its own log on the phone; you can bring the web log over (see **Import from the web version**).

## What it does

- **Plan:** enter age, height, weight, goal and pace (½, 1 or 1½ lb a week). The app works out a daily calorie budget: resting burn from the Mifflin-St Jeor formula, ×1.2 for a desk-job day, minus 500 calories per pound a week. It never goes below 1,500 (men) or 1,200 (women), refuses goals under a healthy BMI for your height, and recalculates from your 7-day trend weight, so the budget comes down as you do. Protein target is 0.8 g per pound of goal weight.
- **Today:** the label, then logging. Type food with calories and protein, pick the meal (it defaults by time of day), or tap a recent item to log it again. Tap the glasses to log water. Workouts add their extra burn above resting (MET − 1) to the day's budget. Everyday steps don't, because the desk-job baseline already counts them. Swipe through past days with ‹ ›; deletes can be undone.
- **Steps from Health Connect:** connect once and each day's step total fills in by itself from whatever writes steps to Health Connect: your Oura Ring app (turn on its Health Connect export), Samsung Health, Google Fit or the phone's pedometer. Health Connect merges sources by your app priority, so steps aren't double-counted. A day where you typed steps yourself is left alone, with a button to switch it back. Reads only; writes nothing.
- **Progress:** log weigh-ins (any day), see a chart of single weigh-ins and the 7-day average against your goal, your recent pace and projected goal date, and a 4-week grid of the days you hit your calorie, water and step goals.
- **Claude (optional):** add your own Anthropic API key under Plan and two buttons appear. **Estimate with Claude** turns "chicken burrito bowl and chips" into items with calories and protein you can edit before adding. **Check in** gives one observation and one next step for the day. Uses `claude-haiku-5-5`, billed to your API account. The key is encrypted with the Android Keystore. Nothing is sent unless you tap one of those buttons, and then only the food text or that day's totals.

## Install

Releases are signed with the public key in `signing/`, so each one installs over the last.

**Obtainium (recommended):** add `https://github.com/bags156/Daily-Facts` as an app. It picks up each new release.

**By hand:** download `Daily-Facts-vX.Y.Z.apk` from Releases and open it on the phone. Allow installs from that source if Android asks.

**Test builds:** every push builds a debug APK under **Actions → Build Android APK → Daily-Facts-debug**. It's signed with the same key, so it also installs over a release.

## Import from the web version

On the web page, go to **Plan → Copy all data as JSON**. In the app, go to **Plan → Your data**, paste it and tap **Import pasted data**. Days you've already logged on the phone are kept; days, weigh-ins and the plan you don't have yet are added. **Import file** reads a file exported from either version.

## Your data

The log is one JSON file in the app's private storage. Android backup is turned off for it (it's health data), so use **Plan → Your data → Export** to keep a copy, especially before changing phones.

## Checking the UI without a phone

Every push to a branch other than `main` runs **UI screenshots**: it boots an emulator, opens the app on sample data (debug builds only), captures every screen in light and dark, and pushes the PNGs and logcat to the `ci-screenshots` branch.

## Releasing

Change `version.txt` (for example to `0.2.0`) and push to `main` or `claude/daily-facts`. **Release APK** builds, tests, signs and publishes `v0.2.0`.

## Limits

Calorie numbers are estimates: formulas for resting burn are typically within about 10% for most people, and food labels and Claude's estimates have their own error. Use the trend on the Progress tab to adjust. This app isn't medical advice; talk to a doctor before a diet if you have a health condition.
