package io.github.bags156.dailyfacts.data

import java.time.LocalDate
import java.util.Random

/** Sample month of logging, used only by debug builds for CI screenshots. */
object Demo {
    private val MENU = mapOf(
        "Breakfast" to listOf(
            Triple("Greek yogurt with berries", 210, 18),
            Triple("2 eggs and wheat toast", 310, 17),
            Triple("Oatmeal with banana", 330, 9),
            Triple("Protein shake", 160, 30),
        ),
        "Lunch" to listOf(
            Triple("Turkey sandwich", 480, 32),
            Triple("Chicken burrito bowl", 640, 44),
            Triple("Grilled chicken salad", 420, 38),
            Triple("Leftover chili", 450, 30),
        ),
        "Dinner" to listOf(
            Triple("Salmon, rice and broccoli", 620, 42),
            Triple("Spaghetti with meat sauce", 720, 34),
            Triple("Chicken stir-fry", 560, 40),
            Triple("2 slices pepperoni pizza", 600, 24),
        ),
        "Snacks" to listOf(
            Triple("Apple", 95, 0),
            Triple("Almonds, 1 oz", 165, 6),
            Triple("String cheese", 80, 7),
            Triple("Popcorn, 3 cups", 95, 3),
        ),
    )

    fun build(today: LocalDate = LocalDate.now()): AppData {
        val rnd = Random(7)
        val profile = Profile(
            sex = "m", age = 36, ft = 5, inch = 11, wt = 231.0, goal = 195.0, pace = 1.0,
            steps = 6000, water = 96, cup = 12, created = today.minusDays(34).toString(),
        )
        val weights = (34 downTo 0).filter { it == 0 || rnd.nextInt(10) < 6 }.map { ago ->
            val lb = 231.0 - (34 - ago) * 0.15 + (rnd.nextGaussian() * 0.7)
            Weigh(today.minusDays(ago.toLong()).toString(), Math.round(lb * 10) / 10.0)
        }
        val days = LinkedHashMap<String, Day>()
        fun pick(meal: String) = MENU.getValue(meal)[rnd.nextInt(4)].let { (n, k, p) -> Food(newId(), n, k, p, meal) }
        for (ago in 27 downTo 1) {
            if (rnd.nextInt(10) == 0) continue
            val food = mutableListOf(pick("Breakfast"), pick("Lunch"), pick("Dinner"))
            repeat(1 + rnd.nextInt(3)) { food += pick("Snacks") }
            if (rnd.nextInt(3) > 0) food += Food(newId(), "Latte, 16 oz", 190, 12, "Breakfast")
            val walks = if (rnd.nextInt(3) == 0) listOf(Workout(newId(), "Walk, brisk", 30, 140)) else emptyList()
            days[today.minusDays(ago.toLong()).toString()] = Day(
                food = food,
                workouts = walks,
                water = 12 * (4 + rnd.nextInt(6)),
                steps = 3200 + rnd.nextInt(5600),
                sleepMin = 340 + rnd.nextInt(130),
            )
        }
        days[today.toString()] = Day(
            food = listOf(pick("Breakfast"), Food(newId(), "Chicken burrito bowl", 640, 44, "Lunch"), Food(newId(), "Almonds, 1 oz", 165, 6, "Snacks")),
            workouts = listOf(Workout(newId(), "Walk, easy pace", 25, 88)),
            water = 48,
            steps = 4210,
            sleepMin = 402,
        )
        return AppData(profile, weights, days)
    }
}
