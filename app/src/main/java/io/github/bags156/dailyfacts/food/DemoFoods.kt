package io.github.bags156.dailyfacts.food

import io.github.bags156.dailyfacts.data.AppData

/** Debug builds only: gives the sample month real database nutrients, so screenshots show the full label. */
object DemoFoods {
    fun enrich(data: AppData, db: FoodDb): AppData = data.copy(
        days = data.days.mapValues { (_, day) ->
            day.copy(
                food = day.food.map { f ->
                    val item = FoodParser.parseOne(f.name) ?: return@map f
                    val match = db.search(item.query, 1, item.unit).firstOrNull() ?: return@map f
                    val r = FoodParser.resolve(match, item)
                    match.toFood(r.grams, r.label, f.meal).copy(id = f.id, name = f.name)
                },
            )
        },
    )
}
