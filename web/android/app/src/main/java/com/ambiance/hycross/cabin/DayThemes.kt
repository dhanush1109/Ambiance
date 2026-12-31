package com.ambiance.hycross.cabin

/** "Match the time of day": cooler and brighter by day, warmer and dimmer after dark (web/src/engine/timeOfDay.js). */
enum class DayTheme(val front: Light, val feet: Light) {
    DAWN(Light("#ffb37a", 5), Light("#c9743d", 3)),
    DAY(Light("#cfe4ff", 7), Light("#6f9ecb", 4)),
    DUSK(Light("#ff8a3d", 6), Light("#a34fa8", 4)),
    NIGHT(Light("#c2571f", 3), Light("#5b2f8a", 2)),
    ;

    companion object {
        /** [minute] of the day; first and last light in the same measure ([com.ambiance.hycross.smart.Sun]). */
        fun at(minute: Int, dawn: Int, dusk: Int): DayTheme = when {
            minute < dawn - 30 || minute >= dusk + 30 -> NIGHT
            minute >= dusk - 75 -> DUSK
            minute < dawn + 90 -> DAWN
            else -> DAY
        }
    }
}
