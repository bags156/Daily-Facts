package io.github.bags156.dailyfacts.ai

/** Debug builds only: canned answers so emulator screenshots can show the AI screens. Never used in releases. */
object DemoAi {
    fun answer(prompt: String): String = when {
        "Write 3 short suggestions" in prompt ->
            "• Add a cup of lentil soup or black beans at dinner: about 15 g of fiber toward your 38 g.\n" +
                "• Swap tonight's chips for a cup of plain Greek yogurt with berries for protein, calcium and potassium.\n" +
                "• Take a 10-minute walk after lunch and dinner to close the step gap."
        "Question:" in prompt ->
            "Yes. You have about 900 calories left today, so two slices of cheese pizza (about 570) fit. Add a side salad and " +
                "skip the second soda to keep sodium near your limit."
        else -> "{}"
    }
}
