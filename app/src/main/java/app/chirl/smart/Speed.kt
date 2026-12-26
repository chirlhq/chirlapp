package app.chirl.smart

/** How fast a recording plays. The voice keeps its pitch, so [rate] only changes how long it takes. */
enum class Speed(val rate: Float, val label: String, val says: String) {
    Normal(1f, "1×", "Normal speed"),
    Faster(1.5f, "1.5×", "Faster"),
    Slower(.75f, "0.75×", "Slower");

    /** What the next tap on the button gives. */
    fun next(): Speed = entries[(ordinal + 1) % entries.size]

    companion object {
        /** A saved name that is no longer known plays at normal speed. */
        fun of(name: String): Speed = entries.find { it.name == name } ?: Normal
    }
}
