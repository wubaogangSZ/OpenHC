package io.github.gcbond.openhc.projection

internal object DaylightBrightness {
    fun shouldBoost(hour: Int, night: Boolean): Boolean = !night && hour in 7 until 18
}
