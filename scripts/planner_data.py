#!/usr/bin/env python3
"""Recipes and grocery items for the meal planner -> app/src/main/assets/planner.json.

Every ingredient is a grocery item; every item names the USDA food (exact description in foods.dat) its
nutrients come from, so a recipe's nutrition is computed in the app, not typed in. Prices are estimates of
Walmart (Bentonville, AR) shelf prices for store-brand items, written December 2026; the app lets you correct
any price, and the planner uses your prices from then on.

Run: python3 scripts/planner_data.py   (checks every food against foods.dat and prints each recipe's numbers)
"""
import gzip
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "app", "src", "main", "assets")

# key: (name, USDA food or None, grams per package, price, section, walmart search, flags)
# flags: "pantry" = you likely have it; charged by the amount used, listed under "Check your pantry".
#        "keeps"  = keeps for weeks (shelf-stable, frozen, root vegetables); the leftover isn't wasted.
#        "each"   = sold one at a time; the package is one piece.
ITEMS = {
    # Meat & seafood
    "chicken_thigh": ("Boneless skinless chicken thighs, 3 lb pack", "Chicken, broilers or fryers, dark meat, thigh, meat only, raw", 1361, 8.97, "Meat & seafood", "great value boneless skinless chicken thighs", ""),
    "chicken_breast": ("Boneless skinless chicken breasts, 2.5 lb pack", "Chicken, broiler or fryers, breast, skinless, boneless, meat only, raw", 1134, 8.47, "Meat & seafood", "great value boneless skinless chicken breasts", ""),
    "ground_turkey": ("Ground turkey 93% lean, 1 lb", "Turkey, ground, 93% lean, 7% fat, raw", 454, 4.97, "Meat & seafood", "93% lean ground turkey 1 lb", ""),
    "ground_beef": ("Ground beef 90% lean, 1 lb", "Beef, ground, 90% lean meat / 10% fat, raw", 454, 6.47, "Meat & seafood", "90% lean ground beef 1 lb", ""),
    "pork_tenderloin": ("Pork tenderloin, about 1.25 lb", "Pork, fresh, loin, tenderloin, separable lean only, raw", 567, 5.47, "Meat & seafood", "pork tenderloin", ""),
    "salmon": ("Frozen Atlantic salmon fillets, 1 lb", "Fish, salmon, Atlantic, farmed, raw", 454, 7.47, "Frozen", "great value frozen atlantic salmon fillets", "keeps"),
    "tilapia": ("Frozen tilapia fillets, 2 lb", "Fish, tilapia, raw", 907, 8.48, "Frozen", "great value frozen tilapia fillets", "keeps"),
    "tuna": ("Chunk light tuna in water, 5 oz can", "Fish, tuna, light, canned in water, drained solids (Includes foods for USDA's Food Distribution Program)", 113, 0.98, "Canned & dry", "great value chunk light tuna in water 5 oz", "keeps"),
    "canned_salmon": ("Pink salmon, 14.75 oz can", "Fish, salmon, pink, canned, drained solids", 300, 4.47, "Canned & dry", "pink salmon 14.75 oz can", "keeps"),
    "turkey_sausage": ("Smoked turkey sausage, 13 oz", "Turkey or chicken sausage", 369, 2.97, "Meat & seafood", "smoked turkey sausage 13 oz", ""),
    "tofu": ("Firm tofu, 14 oz", "Tofu, raw, firm, prepared with calcium sulfate", 397, 1.98, "Produce", "firm tofu 14 oz", ""),
    # Dairy & eggs
    "eggs": ("Large eggs, 18 count", "Egg, whole, raw, fresh", 900, 4.27, "Dairy & eggs", "great value large eggs 18 count", ""),
    "greek_yogurt": ("Plain nonfat Greek yogurt, 32 oz", "Yogurt, Greek, nonfat milk, plain", 907, 4.47, "Dairy & eggs", "great value plain nonfat greek yogurt 32 oz", ""),
    "cottage_cheese": ("Low-fat cottage cheese, 24 oz", "Cheese, cottage, low fat", 680, 3.27, "Dairy & eggs", "great value low fat cottage cheese 24 oz", ""),
    "milk": ("2% milk, half gallon", "Milk, reduced fat (2%)", 1950, 2.24, "Dairy & eggs", "great value 2% milk half gallon", ""),
    "cheddar": ("Shredded sharp cheddar, 8 oz", "Cheese, Cheddar", 227, 2.48, "Dairy & eggs", "great value shredded sharp cheddar 8 oz", ""),
    "feta": ("Crumbled feta, 6 oz", "Cheese, Feta", 170, 2.98, "Dairy & eggs", "great value crumbled feta 6 oz", ""),
    "mozzarella": ("Shredded part-skim mozzarella, 8 oz", "Cheese, Mozzarella, part skim", 227, 2.48, "Dairy & eggs", "great value shredded part skim mozzarella 8 oz", ""),
    "parmesan": ("Grated parmesan, 8 oz", "Cheese, Parmesan, hard", 227, 3.47, "Dairy & eggs", "great value grated parmesan 8 oz", "keeps"),
    # Produce
    "spinach": ("Spinach, 10 oz bag", "Spinach, raw", 283, 2.98, "Produce", "fresh spinach 10 oz", ""),
    "romaine": ("Romaine hearts, 3 count", "Romaine lettuce, raw", 567, 2.98, "Produce", "romaine hearts 3 count", ""),
    "onion": ("Yellow onions, 3 lb bag", "Onions, raw", 1361, 2.97, "Produce", "yellow onions 3 lb bag", "keeps"),
    "garlic": ("Garlic, 1 bulb", "Garlic, raw", 40, 0.58, "Produce", "fresh garlic bulb", "keeps"),
    "ginger": ("Fresh ginger, small piece", "Ginger root, raw", 40, 0.45, "Produce", "fresh ginger root", "keeps"),
    "bell_pepper": ("Bell peppers", "Peppers, sweet, red, raw", 150, 0.98, "Produce", "bell pepper", "each"),
    "carrots": ("Carrots, 2 lb bag", "Carrots, raw", 907, 1.97, "Produce", "carrots 2 lb bag", "keeps"),
    "celery": ("Celery, 1 bunch", "Celery, raw", 450, 1.78, "Produce", "celery bunch", ""),
    "cucumber": ("Cucumbers", "Cucumber, with peel, raw", 300, 0.68, "Produce", "cucumber", "each"),
    "tomato": ("Roma tomatoes, 1 lb", "Tomatoes, red, ripe, raw, year round average", 454, 1.18, "Produce", "roma tomatoes", ""),
    "cabbage": ("Green cabbage, 1 head", "Cabbage, green, raw", 900, 1.47, "Produce", "green cabbage", "keeps"),
    "sweet_potato": ("Sweet potatoes, 3 lb bag", "Sweet potato, raw, unprepared (Includes foods for USDA's Food Distribution Program)", 1361, 3.47, "Produce", "sweet potatoes 3 lb bag", "keeps"),
    "potatoes": ("Russet potatoes, 5 lb bag", "Potatoes, russet, flesh and skin, raw (Includes foods for USDA's Food Distribution Program)", 2268, 3.97, "Produce", "russet potatoes 5 lb bag", "keeps"),
    "zucchini": ("Zucchini, 1 lb", "Squash, summer, zucchini, includes skin, raw", 454, 1.47, "Produce", "zucchini", ""),
    "avocado": ("Avocados", "Avocados, raw, California", 140, 0.98, "Produce", "hass avocado", "each"),
    "lime": ("Limes", "Lime juice, raw", 30, 0.33, "Produce", "limes", "each"),
    "lemon": ("Lemons", "Lemon juice, raw", 45, 0.58, "Produce", "lemons", "each"),
    "cilantro": ("Cilantro, 1 bunch", "Cilantro, raw", 60, 0.68, "Produce", "cilantro bunch", ""),
    "green_onion": ("Green onions, 1 bunch", "Onions, spring or scallions (includes tops and bulb), raw", 100, 0.68, "Produce", "green onions bunch", ""),
    "banana": ("Bananas", "Bananas, raw", 118, 0.27, "Produce", "bananas", "each"),
    "apple": ("Apples, 3 lb bag", "Apples, raw, with skin (Includes foods for USDA's Food Distribution Program)", 1361, 4.47, "Produce", "gala apples 3 lb bag", "keeps"),
    # Frozen
    "broccoli": ("Frozen broccoli florets, 12 oz", "Broccoli, frozen, chopped, unprepared", 340, 1.27, "Frozen", "great value frozen broccoli florets 12 oz", "keeps"),
    "green_beans": ("Frozen green beans, 12 oz", "Beans, snap, green, frozen, cooked, boiled, drained without salt", 340, 1.27, "Frozen", "great value frozen cut green beans 12 oz", "keeps"),
    "corn": ("Frozen sweet corn, 12 oz", "Corn, sweet, yellow, frozen, kernels cut off cob, boiled, drained, without salt", 340, 1.27, "Frozen", "great value frozen sweet corn 12 oz", "keeps"),
    "peas": ("Frozen peas, 12 oz", "Green peas, frozen, cooked, no added fat", 340, 1.27, "Frozen", "great value frozen sweet peas 12 oz", "keeps"),
    "berries": ("Frozen mixed berries, 32 oz", "Berries, frozen", 907, 6.47, "Frozen", "great value frozen mixed berries 32 oz", "keeps"),
    "edamame": ("Frozen shelled edamame, 12 oz", "Edamame, frozen, prepared", 340, 2.48, "Frozen", "frozen shelled edamame 12 oz", "keeps"),
    # Grains & bread
    "brown_rice": ("Brown rice, 2 lb", "Rice, brown, long-grain, raw (Includes foods for USDA's Food Distribution Program)", 907, 2.32, "Grains & bread", "great value long grain brown rice 2 lb", "keeps"),
    "quinoa": ("Quinoa, 12 oz", "Quinoa, uncooked", 340, 3.47, "Grains & bread", "great value quinoa 12 oz", "keeps"),
    "oats": ("Old fashioned oats, 42 oz", "Oats, raw", 1190, 4.48, "Grains & bread", "great value old fashioned oats 42 oz", "keeps"),
    "ww_pasta": ("Whole wheat spaghetti, 1 lb", "Pasta, whole-wheat, dry (Includes foods for USDA's Food Distribution Program)", 454, 1.42, "Grains & bread", "great value whole wheat spaghetti 16 oz", "keeps"),
    "ww_tortillas": ("Whole wheat tortillas, 8 count", "Tortillas, ready-to-bake or -fry, flour, shelf stable", 360, 2.48, "Grains & bread", "great value whole wheat tortillas 8 count", ""),
    "corn_tortillas": ("Corn tortillas, 30 count", "Tortillas, ready-to-bake or -fry, corn", 780, 2.24, "Grains & bread", "corn tortillas 30 count", "keeps"),
    "ww_bread": ("100% whole wheat bread, 20 oz", "Bread, whole-wheat, commercially prepared", 567, 1.97, "Grains & bread", "great value 100% whole wheat bread", ""),
    "ww_pita": ("Whole wheat pita, 6 count", "Bread, pita, whole-wheat", 384, 2.98, "Grains & bread", "whole wheat pita bread", ""),
    # Canned & dry
    "black_beans": ("Black beans, 15 oz can", "Beans, black turtle, mature seeds, canned", 240, 0.88, "Canned & dry", "great value black beans 15 oz", "keeps"),
    "chickpeas": ("Chickpeas, 15 oz can", "Chickpeas (garbanzo beans, bengal gram), mature seeds, canned, drained solids", 240, 0.88, "Canned & dry", "great value garbanzo beans 15 oz", "keeps"),
    "kidney_beans": ("Kidney beans, 15 oz can", "Beans, kidney, all types, mature seeds, canned", 240, 0.88, "Canned & dry", "great value dark red kidney beans 15 oz", "keeps"),
    "white_beans": ("Cannellini beans, 15 oz can", "Beans, white, mature seeds, canned", 240, 0.98, "Canned & dry", "great value cannellini beans 15 oz", "keeps"),
    "lentils": ("Lentils, 1 lb bag", "Lentils, raw", 454, 1.62, "Canned & dry", "great value lentils 1 lb", "keeps"),
    "diced_tomatoes": ("Diced tomatoes, 14.5 oz can", "Tomatoes, crushed, canned", 411, 0.98, "Canned & dry", "great value diced tomatoes 14.5 oz", "keeps"),
    "tomato_sauce": ("Tomato sauce, 15 oz can", "Tomato sauce, canned, no salt added", 425, 0.88, "Canned & dry", "great value tomato sauce 15 oz", "keeps"),
    "coconut_milk": ("Light coconut milk, 13.5 oz can", "Nuts, coconut milk, canned (liquid expressed from grated meat and water)", 400, 1.98, "Canned & dry", "light coconut milk 13.5 oz", "keeps"),
    "broth": ("Low-sodium chicken broth, 32 oz", "Soup, chicken broth, low sodium, canned", 946, 1.97, "Canned & dry", "great value low sodium chicken broth 32 oz", "keeps"),
    "enchilada_sauce": ("Red enchilada sauce, 10 oz", "Enchilada sauce, red", 283, 1.28, "Canned & dry", "red enchilada sauce 10 oz", "keeps"),
    "salsa": ("Medium salsa, 16 oz", "Salsa, red", 454, 2.48, "Canned & dry", "great value medium salsa 16 oz", "keeps"),
    "marinara": ("Marinara sauce, 24 oz", "Sauce, pasta, spaghetti/marinara, ready-to-serve", 680, 1.98, "Canned & dry", "great value marinara pasta sauce 24 oz", "keeps"),
    "peanut_butter": ("Creamy peanut butter, 16 oz", "Peanut butter, smooth style, without salt", 454, 2.32, "Canned & dry", "great value creamy peanut butter 16 oz", "keeps"),
    "hummus": ("Classic hummus, 10 oz", "Hummus, plain", 283, 2.98, "Dairy & eggs", "classic hummus 10 oz", ""),
    "flaxseed": ("Ground flaxseed, 16 oz", "Seeds, flaxseed", 454, 3.98, "Canned & dry", "ground flaxseed 16 oz", "keeps"),
    "almonds": ("Whole almonds, 6 oz", "Nuts, almonds", 170, 3.48, "Canned & dry", "great value whole almonds 6 oz", "keeps"),
    # Pantry: charged by what's used
    "olive_oil": ("Olive oil", "Olive oil", 500, 5.97, "Pantry", "great value extra virgin olive oil", "pantry"),
    "soy_sauce": ("Reduced-sodium soy sauce", "Soy sauce, reduced sodium", 444, 2.28, "Pantry", "less sodium soy sauce", "pantry"),
    "honey": ("Honey", "Honey", 340, 3.98, "Pantry", "great value honey 12 oz", "pantry"),
    "sesame_oil": ("Toasted sesame oil", "Sesame oil", 148, 3.48, "Pantry", "toasted sesame oil", "pantry"),
    "vinegar": ("Apple cider vinegar", "Vinegar, cider", 946, 1.98, "Pantry", "apple cider vinegar", "pantry"),
    "mustard": ("Dijon mustard", "Mustard, prepared, yellow", 340, 1.48, "Pantry", "dijon mustard", "pantry"),
    "sriracha": ("Sriracha", "Sauce, hot chile, sriracha", 482, 3.98, "Pantry", "sriracha hot chili sauce", "pantry"),
    "cumin": ("Ground cumin", "Spices, cumin seed", 45, 1.24, "Pantry", "great value ground cumin", "pantry"),
    "chili_powder": ("Chili powder", "Spices, chili powder", 70, 1.24, "Pantry", "great value chili powder", "pantry"),
    "paprika": ("Smoked paprika", "Spices, paprika", 50, 1.98, "Pantry", "smoked paprika", "pantry"),
    "curry_powder": ("Curry powder", "Spices, curry powder", 45, 2.48, "Pantry", "curry powder", "pantry"),
    "italian_seasoning": ("Italian seasoning", None, 22, 1.24, "Pantry", "great value italian seasoning", "pantry"),
    "cinnamon": ("Ground cinnamon", None, 70, 1.24, "Pantry", "great value ground cinnamon", "pantry"),
}

# How amounts read in a recipe: item -> (singular, plural, grams each). Items without one read in oz / lb.
UNITS = {
    "eggs": ("egg", "eggs", 50), "ww_tortillas": ("whole-wheat tortilla", "whole-wheat tortillas", 45), "corn_tortillas": ("corn tortilla", "corn tortillas", 26),
    "ww_bread": ("slice", "slices", 35), "ww_pita": ("whole-wheat pita", "whole-wheat pitas", 64), "bell_pepper": ("bell pepper", "bell peppers", 150),
    "avocado": ("avocado", "avocados", 140), "lime": ("lime", "limes", 30), "lemon": ("lemon", "lemons", 45),
    "banana": ("banana", "bananas", 118), "garlic": ("clove", "cloves", 3), "apple": ("apple", "apples", 182),
    "black_beans": ("can", "cans", 240), "chickpeas": ("can", "cans", 240), "kidney_beans": ("can", "cans", 240),
    "white_beans": ("can", "cans", 240), "tuna": ("can", "cans", 113), "canned_salmon": ("can", "cans", 300),
    "diced_tomatoes": ("can", "cans", 411), "tomato_sauce": ("cup", "cups", 245), "coconut_milk": ("cup", "cups", 240),
    "broth": ("cup", "cups", 240), "marinara": ("cup", "cups", 250), "salsa": ("cup", "cups", 259), "enchilada_sauce": ("cup", "cups", 250),
    "olive_oil": ("tbsp", "tbsp", 13.5), "sesame_oil": ("tsp", "tsp", 4.5), "soy_sauce": ("tbsp", "tbsp", 16), "honey": ("tsp", "tsp", 7),
    "vinegar": ("tsp", "tsp", 5), "mustard": ("tsp", "tsp", 5), "sriracha": ("tsp", "tsp", 6), "cumin": ("tsp", "tsp", 2.1),
    "chili_powder": ("tsp", "tsp", 2.7), "paprika": ("tsp", "tsp", 2.3), "curry_powder": ("tsp", "tsp", 2),
    "italian_seasoning": ("tsp", "tsp", 1), "cinnamon": ("tsp", "tsp", 2.6), "flaxseed": ("tbsp", "tbsp", 7),
    "peanut_butter": ("tbsp", "tbsp", 16), "almonds": ("tbsp chopped", "tbsp chopped", 7), "hummus": ("tbsp", "tbsp", 15),
    "greek_yogurt": ("cup", "cups", 245), "milk": ("cup", "cups", 244), "cottage_cheese": ("cup", "cups", 226),
    "brown_rice": ("cup dry", "cups dry", 185), "quinoa": ("cup dry", "cups dry", 170), "oats": ("cup", "cups", 81),
    "lentils": ("cup dry", "cups dry", 192), "cheddar": ("cup", "cups", 113), "mozzarella": ("cup", "cups", 113),
    "feta": ("cup", "cups", 150), "parmesan": ("tbsp", "tbsp", 5), "spinach": ("cup", "cups", 30), "romaine": ("cup", "cups", 47),
    "cabbage": ("cup shredded", "cups shredded", 89), "cilantro": ("tbsp chopped", "tbsp chopped", 1),
    "green_onion": ("green onion", "green onions", 15), "celery": ("stalk", "stalks", 40), "carrots": ("carrot", "carrots", 61),
    "cucumber": ("cucumber", "cucumbers", 300), "tomato": ("tomato", "tomatoes", 62), "onion": ("onion", "onions", 110),
    "sweet_potato": ("sweet potato", "sweet potatoes", 130), "potatoes": ("potato", "potatoes", 213),
    "zucchini": ("zucchini", "zucchini", 196), "ginger": ("tsp grated", "tsp grated", 2), "broccoli": ("cup", "cups", 91),
    "green_beans": ("cup", "cups", 125), "corn": ("cup", "cups", 165), "peas": ("cup", "cups", 160), "berries": ("cup", "cups", 140),
    "edamame": ("cup", "cups", 155),
}

# How an item reads in a recipe's ingredient list, where the store name doesn't ("Frozen Atlantic salmon fillets" -> "salmon").
LABELS = {
    "salmon": "salmon fillets", "tilapia": "tilapia fillets", "tuna": "tuna", "greek_yogurt": "plain Greek yogurt",
    "cheddar": "shredded cheddar", "feta": "crumbled feta", "mozzarella": "shredded mozzarella", "parmesan": "grated parmesan",
    "romaine": "chopped romaine", "garlic": "garlic", "broccoli": "broccoli florets", "berries": "mixed berries",
    "edamame": "shelled edamame", "oats": "oats", "ww_bread": "whole-wheat bread", "salsa": "salsa", "peanut_butter": "peanut butter",
    "hummus": "hummus", "almonds": "almonds", "soy_sauce": "reduced-sodium soy sauce", "mustard": "Dijon mustard",
    "ground_turkey": "93% lean ground turkey", "ground_beef": "90% lean ground beef", "lentils": "lentils", "celery": "celery", "italian_seasoning": "Italian seasoning",
}

# Recipes: one serving at a standard portion (the app scales your portion to your calorie budget).
# (id, name, meal, cuisine, minutes, protein label, tags, [(item, grams)], [steps], blurb)
# tags: veg = no meat or fish; fish; batch = makes good leftovers for lunch
R = []


def recipe(id, name, meal, cuisine, minutes, protein, tags, ingredients, steps, blurb):
    R.append(dict(id=id, name=name, meal=meal, cuisine=cuisine, minutes=minutes, protein=protein, tags=tags,
                  ingredients=[dict(item=i, g=g) for i, g in ingredients], steps=steps, blurb=blurb))


# ---------------- Dinners ----------------
recipe("shawarma", "Sheet-pan chicken shawarma bowls", "dinner", "Middle Eastern", 35, "chicken", ["batch"],
       [("chicken_thigh", 170), ("brown_rice", 55), ("cucumber", 80), ("tomato", 60), ("onion", 40), ("greek_yogurt", 60),
        ("lemon", 10), ("garlic", 3), ("olive_oil", 7), ("cumin", 1.5), ("paprika", 1.5)],
       ["Start the rice.", "Toss sliced chicken thighs and onion with oil, cumin, paprika, half the garlic and a pinch of salt; roast at 425°F for 20–25 minutes.",
        "Stir the rest of the garlic and the lemon juice into the yogurt for a sauce.", "Chop cucumber and tomato.", "Bowl it up: rice, chicken and onions, vegetables, sauce."],
       "Warm-spiced chicken with a garlicky yogurt sauce.")
recipe("turkey_taco_bowl", "Turkey taco rice bowls", "dinner", "Mexican", 25, "turkey", ["batch"],
       [("ground_turkey", 140), ("brown_rice", 50), ("black_beans", 80), ("corn", 50), ("salsa", 60), ("cheddar", 15),
        ("romaine", 40), ("lime", 10), ("chili_powder", 3), ("cumin", 1)],
       ["Start the rice.", "Brown the turkey with chili powder, cumin and a splash of water.", "Warm the beans and corn.",
        "Bowl it up with shredded romaine, salsa, cheddar and a squeeze of lime."],
       "Taco night in a bowl, heavy on beans for fiber.")
recipe("honey_soy_salmon", "Honey-soy salmon with broccoli and rice", "dinner", "Japanese-inspired", 25, "fish", ["fish"],
       [("salmon", 150), ("brown_rice", 55), ("broccoli", 150), ("soy_sauce", 12), ("honey", 8), ("garlic", 3), ("ginger", 3), ("sesame_oil", 3), ("green_onion", 8)],
       ["Start the rice.", "Whisk soy sauce, honey, grated garlic and ginger.", "Roast salmon and broccoli at 425°F for 12–15 minutes, brushing the salmon with the glaze halfway.",
        "Drizzle sesame oil over the broccoli; top with green onion."],
       "Glazed salmon for omega-3s and vitamin D.")
recipe("lentil_dal", "Red lentil coconut dal with spinach", "dinner", "Indian", 35, "lentils", ["veg", "batch"],
       [("lentils", 85), ("coconut_milk", 60), ("diced_tomatoes", 100), ("spinach", 60), ("onion", 50), ("garlic", 4), ("ginger", 4),
        ("curry_powder", 4), ("brown_rice", 40), ("olive_oil", 5), ("greek_yogurt", 50)],
       ["Start the rice.", "Soften onion in oil; add garlic, ginger and curry powder for a minute.", "Add lentils, tomatoes, coconut milk and 2 cups water per 2 servings; simmer 20 minutes until thick.",
        "Stir in spinach until wilted. Serve over rice with a spoon of yogurt."],
       "Cozy, cheap and loaded with fiber, folate and iron.")
recipe("peanut_chicken", "Peanut chicken stir-fry", "dinner", "Thai-inspired", 25, "chicken", [],
       [("chicken_breast", 160), ("bell_pepper", 80), ("broccoli", 100), ("carrots", 50), ("peanut_butter", 20), ("soy_sauce", 12), ("lime", 10),
        ("honey", 5), ("garlic", 3), ("ginger", 3), ("brown_rice", 55), ("sriracha", 3), ("olive_oil", 5)],
       ["Start the rice.", "Whisk peanut butter, soy sauce, lime, honey, sriracha and a splash of hot water.", "Stir-fry sliced chicken in oil until cooked; set aside.",
        "Stir-fry peppers, carrots, broccoli, garlic and ginger 4 minutes; add chicken and sauce."],
       "Saucy and crunchy, with a peanut-lime sauce.")
recipe("turkey_meatballs", "Turkey meatballs marinara with whole-wheat spaghetti", "dinner", "Italian", 35, "turkey", ["batch"],
       [("ground_turkey", 140), ("eggs", 15), ("oats", 10), ("parmesan", 8), ("garlic", 3), ("ww_pasta", 75), ("marinara", 120), ("spinach", 40),
        ("olive_oil", 3), ("italian_seasoning", 1)],
       ["Mix turkey, egg, oats, parmesan, garlic and Italian seasoning; roll into balls.", "Bake at 400°F for 15–18 minutes.", "Cook the pasta.",
        "Warm the marinara with the spinach, add the meatballs, serve over pasta."],
       "The classic, lighter, with spinach hidden in the sauce.")
recipe("enchiladas", "Black bean and sweet potato enchiladas", "dinner", "Mexican", 45, "beans", ["veg", "batch"],
       [("sweet_potato", 150), ("black_beans", 120), ("corn_tortillas", 78), ("enchilada_sauce", 80), ("cheddar", 30), ("onion", 30),
        ("greek_yogurt", 40), ("cilantro", 4), ("cumin", 1)],
       ["Dice and roast the sweet potato at 425°F for 20 minutes.", "Mash half the beans; mix with the rest, the sweet potato, onion and cumin.",
        "Roll in warmed tortillas, set in a dish, cover with sauce and cheese.", "Bake at 375°F for 15 minutes. Top with yogurt and cilantro."],
       "Sweet, smoky and filling; big on fiber and vitamin A.")
recipe("greek_chicken", "Greek chicken sheet pan with potatoes and feta", "dinner", "Greek", 40, "chicken", [],
       [("chicken_breast", 160), ("potatoes", 180), ("bell_pepper", 80), ("onion", 40), ("zucchini", 100), ("feta", 20), ("olive_oil", 10),
        ("lemon", 15), ("garlic", 3), ("italian_seasoning", 1)],
       ["Cut potatoes small and roast at 425°F for 10 minutes.", "Add chicken pieces, pepper, onion and zucchini tossed with oil, lemon, garlic and herbs.",
        "Roast 20 more minutes. Top with feta."],
       "One pan, bright with lemon and feta.")
recipe("fish_tacos", "Fish tacos with lime cabbage slaw", "dinner", "Mexican", 25, "fish", ["fish"],
       [("tilapia", 160), ("corn_tortillas", 78), ("cabbage", 80), ("greek_yogurt", 30), ("lime", 15), ("avocado", 40), ("cilantro", 4),
        ("chili_powder", 2), ("olive_oil", 5), ("black_beans", 60)],
       ["Season the fish with chili powder and salt; pan-sear in oil 3 minutes a side.", "Toss shredded cabbage with lime juice, yogurt and a pinch of salt.",
        "Warm the tortillas and beans.", "Build tacos with fish, slaw, avocado and cilantro; beans on the side."],
       "Light, crunchy and fresh.")
recipe("turkey_chili", "Turkey and bean chili", "dinner", "Tex-Mex", 45, "turkey", ["batch"],
       [("ground_turkey", 120), ("kidney_beans", 80), ("black_beans", 60), ("diced_tomatoes", 150), ("tomato_sauce", 60), ("onion", 50),
        ("bell_pepper", 50), ("chili_powder", 5), ("cumin", 2), ("cheddar", 15), ("greek_yogurt", 30)],
       ["Brown turkey with onion and pepper.", "Add spices for a minute, then tomatoes, sauce and beans.", "Simmer 25 minutes.", "Top with cheddar and yogurt."],
       "Better the next day: cook once, eat twice.")
recipe("beef_bowls", "Korean-style beef bowls with a fried egg", "dinner", "Korean-inspired", 25, "beef", [],
       [("ground_beef", 120), ("brown_rice", 55), ("carrots", 50), ("cucumber", 60), ("spinach", 50), ("eggs", 50), ("soy_sauce", 12), ("honey", 6),
        ("garlic", 3), ("ginger", 3), ("sesame_oil", 3), ("green_onion", 10), ("sriracha", 3)],
       ["Start the rice.", "Brown the beef; add soy sauce, honey, garlic and ginger and cook until glossy.", "Wilt the spinach; slice cucumber and grate carrot.",
        "Fry the egg. Bowl it up with sesame oil, green onion and sriracha."],
       "Sweet-savory beef with crisp vegetables; plenty of iron, zinc and B12.")
recipe("shakshuka", "Shakshuka with chickpeas and whole-wheat pita", "dinner", "North African", 30, "eggs", ["veg"],
       [("eggs", 100), ("diced_tomatoes", 200), ("chickpeas", 80), ("bell_pepper", 60), ("onion", 40), ("garlic", 3), ("feta", 15), ("olive_oil", 7),
        ("cumin", 1), ("paprika", 1), ("ww_pita", 64), ("spinach", 30)],
       ["Soften onion and pepper in oil; add garlic and spices.", "Add tomatoes and chickpeas; simmer 10 minutes, stir in spinach.",
        "Make wells, crack in the eggs, cover and cook 6–8 minutes.", "Top with feta; scoop up with warm pita."],
       "Eggs poached in spiced tomatoes: a cheap dinner that feels special.")
recipe("pork_tenderloin", "Honey-mustard pork tenderloin with sweet potatoes and green beans", "dinner", "Southern", 40, "pork", [],
       [("pork_tenderloin", 160), ("sweet_potato", 180), ("green_beans", 120), ("olive_oil", 8), ("honey", 5), ("mustard", 5), ("garlic", 2)],
       ["Cube sweet potatoes, toss with half the oil and roast at 425°F.", "Sear the pork on all sides; brush with honey, mustard and garlic.",
        "Roast pork with the potatoes until 145°F inside, about 20 minutes. Rest 5 minutes.", "Steam the green beans; toss with the rest of the oil."],
       "Lean pork with a sweet-tangy glaze.")
recipe("tortilla_soup", "Chicken tortilla soup", "dinner", "Mexican", 40, "chicken", ["batch"],
       [("chicken_breast", 130), ("broth", 300), ("diced_tomatoes", 100), ("black_beans", 70), ("corn", 50), ("onion", 40), ("bell_pepper", 40),
        ("chili_powder", 2), ("cumin", 1), ("lime", 10), ("avocado", 35), ("corn_tortillas", 26), ("cilantro", 3)],
       ["Soften onion and pepper; add spices.", "Add broth, tomatoes and whole chicken breasts; simmer 20 minutes, then shred the chicken.",
        "Add beans and corn for 5 minutes.", "Bake tortilla strips at 400°F until crisp. Serve with avocado, lime and cilantro."],
       "Brothy and bright; freezes well.")
recipe("tofu_fried_rice", "Tofu fried rice with eggs and peas", "dinner", "Chinese-inspired", 25, "tofu", ["veg"],
       [("tofu", 140), ("eggs", 50), ("brown_rice", 55), ("peas", 70), ("carrots", 40), ("green_onion", 15), ("soy_sauce", 12), ("sesame_oil", 4),
        ("garlic", 3), ("ginger", 2), ("olive_oil", 5)],
       ["Cook the rice ahead (cold rice fries best).", "Crisp cubed tofu in oil; push aside and scramble the eggs.", "Add carrots, peas, garlic and ginger, then the rice.",
        "Season with soy sauce and sesame oil; top with green onion."],
       "Takeout flavor, a fraction of the cost, lots of calcium from the tofu.")
recipe("pasta_fagioli", "Pasta e fagioli with turkey sausage", "dinner", "Italian", 35, "beans", ["batch"],
       [("white_beans", 100), ("ww_pasta", 45), ("diced_tomatoes", 120), ("broth", 250), ("carrots", 40), ("celery", 40), ("onion", 40), ("spinach", 40),
        ("turkey_sausage", 50), ("parmesan", 8), ("garlic", 3), ("olive_oil", 5)],
       ["Brown sliced sausage in oil; add onion, carrot and celery for 5 minutes.", "Add garlic, tomatoes, broth and beans; simmer 10 minutes.",
        "Add pasta broken into pieces; cook until tender.", "Stir in spinach; top with parmesan."],
       "Italian bean-and-pasta soup; hearty and cheap.")
recipe("red_beans_rice", "Red beans and rice with turkey sausage", "dinner", "Cajun", 40, "beans", ["batch"],
       [("kidney_beans", 140), ("turkey_sausage", 70), ("brown_rice", 50), ("onion", 40), ("bell_pepper", 50), ("celery", 40), ("diced_tomatoes", 60),
        ("garlic", 3), ("paprika", 2), ("green_onion", 10)],
       ["Start the rice.", "Brown sausage; add onion, pepper and celery until soft.", "Add garlic, paprika, beans, tomatoes and a cup of water; simmer 15 minutes, mashing some beans.",
        "Serve over rice with green onion."],
       "A Louisiana Monday classic.")
recipe("tikka_masala", "Lighter chicken tikka masala", "dinner", "Indian", 40, "chicken", ["batch"],
       [("chicken_breast", 160), ("greek_yogurt", 60), ("tomato_sauce", 120), ("onion", 50), ("garlic", 4), ("ginger", 4), ("curry_powder", 4),
        ("coconut_milk", 30), ("brown_rice", 50), ("spinach", 40)],
       ["Start the rice.", "Coat chicken pieces in half the yogurt and half the curry powder; sear until browned.",
        "Soften onion with garlic, ginger and the rest of the spice; add tomato sauce and coconut milk and simmer 10 minutes.",
        "Add chicken and spinach for 5 minutes; stir in the rest of the yogurt off the heat."],
       "Creamy curry without the cream.")
recipe("salmon_cakes", "Salmon cakes with roasted potatoes and slaw", "dinner", "Southern", 35, "fish", ["fish"],
       [("canned_salmon", 120), ("eggs", 25), ("oats", 15), ("green_onion", 10), ("lemon", 8), ("mustard", 4), ("potatoes", 180), ("olive_oil", 8),
        ("cabbage", 70), ("carrots", 30), ("greek_yogurt", 25), ("vinegar", 5)],
       ["Cut potatoes into wedges, toss with half the oil and roast at 425°F for 25 minutes.", "Mix salmon, egg, oats, green onion, lemon and mustard; shape into patties.",
        "Pan-fry the cakes in the rest of the oil, 3–4 minutes a side.", "Toss shredded cabbage and carrot with yogurt and vinegar."],
       "Canned salmon brings calcium and vitamin D on a budget.")
recipe("stuffed_peppers", "Turkey and rice stuffed peppers", "dinner", "American", 50, "turkey", [],
       [("bell_pepper", 160), ("ground_turkey", 120), ("brown_rice", 35), ("diced_tomatoes", 100), ("onion", 30), ("mozzarella", 25), ("garlic", 2),
        ("italian_seasoning", 1), ("green_beans", 100)],
       ["Cook the rice.", "Brown turkey with onion and garlic; mix with rice, tomatoes and herbs.", "Halve and seed the peppers, fill, top with mozzarella.",
        "Bake covered at 375°F for 25 minutes, uncovered 10 more. Serve with green beans."],
       "Comfort food that does the portioning for you.")

# ---------------- Lunches ----------------
recipe("tuna_chickpea_salad", "Mediterranean tuna and chickpea salad", "lunch", "Mediterranean", 10, "fish", ["fish"],
       [("tuna", 113), ("chickpeas", 80), ("cucumber", 70), ("tomato", 60), ("feta", 15), ("romaine", 60), ("olive_oil", 7), ("lemon", 10), ("ww_pita", 32)],
       ["Chop cucumber, tomato and romaine.", "Toss with drained tuna, chickpeas, feta, oil, lemon, salt and pepper.", "Half a pita on the side."],
       "No-cook and packed with protein.")
recipe("chicken_salad_wrap", "Greek yogurt chicken salad wraps", "lunch", "American", 15, "chicken", [],
       [("chicken_breast", 120), ("greek_yogurt", 50), ("celery", 30), ("apple", 60), ("ww_tortillas", 45), ("spinach", 30), ("mustard", 3)],
       ["Cook the chicken ahead (or use leftover chicken) and chop it.", "Mix with yogurt, mustard, diced celery and apple, salt and pepper.", "Wrap in a tortilla with spinach."],
       "Creamy, crunchy and light.")
recipe("sw_quinoa_salad", "Southwest chicken quinoa salad", "lunch", "Tex-Mex", 25, "chicken", ["batch"],
       [("chicken_breast", 110), ("quinoa", 45), ("black_beans", 60), ("corn", 40), ("bell_pepper", 50), ("cilantro", 3), ("lime", 10), ("olive_oil", 7),
        ("salsa", 30), ("romaine", 40), ("cumin", 1)],
       ["Cook quinoa and chicken (season the chicken with cumin).", "Toss with beans, corn, diced pepper, cilantro, lime and oil.", "Serve over romaine with salsa."],
       "Keeps well in the fridge for a few lunches.")
recipe("hummus_egg_wrap", "Hummus and egg veggie wraps with cottage cheese", "lunch", "Mediterranean", 15, "eggs", ["veg"],
       [("hummus", 40), ("eggs", 100), ("spinach", 30), ("cucumber", 50), ("carrots", 40), ("ww_tortillas", 45), ("feta", 10), ("cottage_cheese", 100)],
       ["Hard-boil the eggs (10 minutes), cool and slice.", "Spread hummus on a tortilla; layer spinach, cucumber, grated carrot, egg and feta; roll up.", "Cottage cheese on the side."],
       "Vegetarian and still well over 30 grams of protein.")
recipe("lentil_soup", "Lentil vegetable soup with toast", "lunch", "Mediterranean", 40, "lentils", ["veg", "batch"],
       [("lentils", 65), ("carrots", 50), ("celery", 40), ("onion", 40), ("diced_tomatoes", 120), ("broth", 250), ("spinach", 40), ("garlic", 3), ("cumin", 1),
        ("olive_oil", 5), ("ww_bread", 40), ("greek_yogurt", 50)],
       ["Soften onion, carrot and celery in oil; add garlic and cumin.", "Add lentils, tomatoes and broth; simmer 25 minutes.", "Stir in spinach. Serve with a spoon of yogurt and toast."],
       "Make a pot on Sunday; it gets better all week.")
recipe("peanut_cabbage_salad", "Peanut chicken cabbage crunch salad", "lunch", "Asian-inspired", 20, "chicken", [],
       [("chicken_breast", 110), ("cabbage", 100), ("carrots", 40), ("edamame", 50), ("green_onion", 10), ("peanut_butter", 15), ("soy_sauce", 8), ("lime", 10),
        ("honey", 4), ("cilantro", 3), ("sesame_oil", 2)],
       ["Cook and slice the chicken.", "Shred cabbage and carrot; add thawed edamame and green onion.", "Whisk peanut butter, soy sauce, lime, honey and sesame oil with a splash of water; toss everything."],
       "Holds its crunch for days.")
recipe("salmon_rice_bowl", "Salmon sushi bowl", "lunch", "Japanese-inspired", 15, "fish", ["fish"],
       [("canned_salmon", 100), ("brown_rice", 50), ("cucumber", 70), ("avocado", 40), ("carrots", 30), ("edamame", 40), ("soy_sauce", 8), ("vinegar", 5),
        ("green_onion", 8), ("greek_yogurt", 15), ("sriracha", 3)],
       ["Cook the rice ahead; season with vinegar.", "Top with flaked salmon, cucumber, avocado, carrot and edamame.", "Drizzle soy sauce and a quick sriracha-yogurt sauce."],
       "Sushi flavors from the pantry.")
recipe("tuna_white_bean", "Tuna and white bean salad with toast", "lunch", "Italian", 10, "fish", ["fish"],
       [("tuna", 113), ("white_beans", 80), ("romaine", 60), ("tomato", 60), ("onion", 15), ("olive_oil", 7), ("lemon", 10), ("ww_bread", 35)],
       ["Toss tuna, beans, thin-sliced onion, tomato, oil and lemon.", "Serve over romaine with toast."],
       "Five minutes, no cooking.")
recipe("cottage_power_bowl", "Savory cottage cheese power bowl", "lunch", "Mediterranean", 10, "dairy", ["veg"],
       [("cottage_cheese", 200), ("cucumber", 60), ("tomato", 60), ("chickpeas", 60), ("olive_oil", 5), ("ww_pita", 32)],
       ["Spoon cottage cheese into a bowl.", "Top with chopped cucumber, tomato and chickpeas; drizzle oil, salt and pepper.", "Half a pita for scooping."],
       "Tastes like a Greek salad, eats like a protein shake.")
recipe("chicken_quesadilla", "Chicken, spinach and feta quesadilla", "lunch", "Tex-Mex", 15, "chicken", [],
       [("chicken_breast", 100), ("ww_tortillas", 90), ("mozzarella", 25), ("spinach", 40), ("feta", 10), ("salsa", 40)],
       ["Cook and chop the chicken (or use leftovers).", "Fill a tortilla with chicken, spinach and cheeses; top with the second tortilla.", "Crisp in a dry pan 2–3 minutes a side. Salsa for dipping."],
       "Crispy, melty and quick.")

# ---------------- Breakfasts ----------------
recipe("overnight_oats", "Berry overnight oats with Greek yogurt", "breakfast", "American", 5, "dairy", ["veg"],
       [("oats", 45), ("greek_yogurt", 150), ("milk", 80), ("berries", 80), ("flaxseed", 8), ("honey", 5), ("cinnamon", 0.5)],
       ["The night before, stir oats, yogurt, milk, flax, honey and cinnamon in a jar.", "Top with frozen berries; they thaw overnight."],
       "Make three jars at once.")
recipe("veggie_scramble", "Spinach and pepper egg scramble with toast", "breakfast", "American", 10, "eggs", ["veg"],
       [("eggs", 150), ("spinach", 40), ("bell_pepper", 50), ("cheddar", 10), ("ww_bread", 35), ("olive_oil", 3)],
       ["Soften diced pepper in oil; add spinach until wilted.", "Add beaten eggs and stir gently until just set; sprinkle cheddar.", "Toast on the side."],
       "Three eggs and a pile of vegetables.")
recipe("pb_banana_oatmeal", "Peanut butter banana oatmeal with yogurt", "breakfast", "American", 10, "dairy", ["veg"],
       [("oats", 45), ("milk", 200), ("banana", 60), ("peanut_butter", 16), ("flaxseed", 5), ("greek_yogurt", 100)],
       ["Simmer oats in milk 5 minutes.", "Top with sliced banana, peanut butter and flax.", "Greek yogurt on the side (or stirred in)."],
       "Warm and filling for cold mornings.")
recipe("breakfast_burritos", "Egg and black bean breakfast burritos", "breakfast", "Tex-Mex", 20, "eggs", ["veg"],
       [("eggs", 100), ("black_beans", 50), ("ww_tortillas", 45), ("cheddar", 15), ("salsa", 30), ("spinach", 20)],
       ["Scramble the eggs with spinach.", "Fill tortillas with eggs, beans, cheddar and salsa; roll up.", "Make a batch: wrap in foil and freeze; reheat 2 minutes."],
       "Make-ahead and grab-and-go.")
recipe("cottage_fruit_bowl", "Cottage cheese, berry and almond bowl", "breakfast", "American", 5, "dairy", ["veg"],
       [("cottage_cheese", 200), ("berries", 100), ("almonds", 14), ("honey", 5), ("flaxseed", 5)],
       ["Top cottage cheese with thawed berries, chopped almonds, flax and a drizzle of honey."],
       "No cooking, 25 grams of protein.")
recipe("egg_muffins", "Spinach-feta egg muffins with an apple", "breakfast", "Mediterranean", 30, "eggs", ["veg"],
       [("eggs", 150), ("spinach", 40), ("bell_pepper", 30), ("feta", 15), ("milk", 30), ("apple", 150)],
       ["Whisk eggs with milk; stir in chopped spinach, pepper and feta.", "Pour into a greased muffin tin; bake at 350°F for 20 minutes.", "Keep in the fridge up to 4 days. An apple on the side."],
       "Bake once on Sunday for the week.")
recipe("protein_pancakes", "Cottage cheese protein pancakes with berries", "breakfast", "American", 20, "dairy", ["veg"],
       [("oats", 40), ("cottage_cheese", 100), ("eggs", 50), ("banana", 60), ("berries", 60), ("honey", 5)],
       ["Blend oats, cottage cheese, egg and banana until smooth.", "Cook small pancakes in a nonstick pan, 2 minutes a side.", "Top with warmed berries and honey."],
       "Weekend pancakes that keep you full.")
recipe("berry_smoothie", "Berry spinach protein smoothie", "breakfast", "American", 5, "dairy", ["veg"],
       [("greek_yogurt", 150), ("milk", 200), ("berries", 120), ("banana", 60), ("spinach", 30), ("flaxseed", 8)],
       ["Blend everything until smooth. You won't taste the spinach."],
       "Breakfast you can drink on the way out.")
recipe("avocado_egg_toast", "Avocado toast with eggs and tomato", "breakfast", "American", 10, "eggs", ["veg"],
       [("ww_bread", 70), ("eggs", 100), ("avocado", 50), ("tomato", 40)],
       ["Toast the bread; mash avocado on top with salt and pepper.", "Top with fried or scrambled eggs and sliced tomato."],
       "A café breakfast at home.")


def load_foods():
    path = os.path.join(ASSETS, "foods.dat")
    keys = None
    foods = {}
    with gzip.open(path, "rt") as f:
        for line in f:
            if line.startswith("#"):
                keys = line.rstrip("\n").split("\t")[4].split(",")
                continue
            c = line.rstrip("\n").split("\t")
            foods[c[2]] = {k: (float(v) if v else 0.0) for k, v in zip(keys, c[4].split(","))}
    return foods


def main():
    foods = load_foods() if os.path.exists(os.path.join(ASSETS, "foods.dat")) else None
    errors = []
    for k in list(UNITS) + list(LABELS):
        if k not in ITEMS:
            errors.append(f"unit for unknown item {k}")
    for k, it in ITEMS.items():
        if it[1] is not None and foods is not None and it[1] not in foods:
            errors.append(f"item {k}: no USDA food named {it[1]!r}")
    ids = set()
    for r in R:
        if r["id"] in ids:
            errors.append(f"duplicate recipe id {r['id']}")
        ids.add(r["id"])
        for ing in r["ingredients"]:
            if ing["item"] not in ITEMS:
                errors.append(f"{r['id']}: unknown item {ing['item']}")
    if errors:
        print("\n".join(errors))
        sys.exit(1)
    if foods is not None and "-q" not in sys.argv:
        for r in R:
            tot = {}
            cost = 0.0
            for ing in r["ingredients"]:
                it = ITEMS[ing["item"]]
                cost += it[3] * ing["g"] / it[2]
                if it[1]:
                    for k, v in foods[it[1]].items():
                        tot[k] = tot.get(k, 0) + v * ing["g"] / 100
            print(f"{r['meal']:9} {r['id']:20} {tot['kcal']:5.0f} kcal {tot['pro']:4.0f} P {tot['fib']:4.1f} fib {tot['na']:5.0f} Na  ${cost:4.2f}/serving")
    out = dict(
        version=1,
        pricesAsOf="2026-12",
        items=[dict(key=k, name=v[0], food=v[1], packG=v[2], price=v[3], section=v[4], query=v[5],
                    pantry="pantry" in v[6], keeps="keeps" in v[6] or "pantry" in v[6], each="each" in v[6],
                    label=LABELS.get(k) or (v[0].split(",")[0][:1].lower() + v[0].split(",")[0][1:]),
                    **({"unit": list(UNITS[k])} if k in UNITS else {})) for k, v in ITEMS.items()],
        recipes=R,
    )
    with open(os.path.join(ASSETS, "planner.json"), "w") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    print(f"{len(R)} recipes, {len(ITEMS)} items -> planner.json")


if __name__ == "__main__":
    main()
