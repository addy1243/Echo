package dev.echo.app

// Dimensions in hundredths of the short edge, constrained on square windows.
internal class IdleLayout(width: Int, height: Int) {
    val wide = width > height
    val panelSide = minOf(height.toFloat(), width / 2f)
    val panelLeft = width - panelSide
    val infoX = panelLeft / 2f
    val infoWidth = minOf(panelLeft * .80f, panelSide * 1.15f)
    val unit = if (wide) minOf(height / 100f, width / 165f) else minOf(width / 100f, height / 154f)
    val cover = (if (wide) 60 else 71) * unit
    val clockX = width / 2f - if (wide) 37.5f * unit else 0f
    val clockTop = height / 2f - (if (wide) 19.5f else 72f) * unit
    val sleeveLeft = width / 2f + if (wide) 17.5f * unit else -cover / 2
    val sleeveTop = if (wide) height / 2f - 42 * unit else clockTop + 49 * unit
}
// Each frame owns both its artwork reference and the corresponding caption.
internal class IdleLayers<T : Any> {
    var current: T? = null
        private set
    var outgoing: T? = null
        private set

    fun show(clockOnly: Boolean, frame: T?) {
        val next = if (clockOnly) null else frame
        outgoing = if (next == null) null else current
        current = next
    }

    fun finishFade() { outgoing = null }
}
internal fun idleDrift(epochMinute: Long): Pair<Int, Int> {
    val slot = Math.floorMod(epochMinute, 25L).toInt()
    return slot % 5 - 2 to (slot / 5 + slot * 2) % 5 - 2
}
