package dev.echo.app

/** Candidates are ordered favourites first. Never mix fallback songs into a usable set. */
internal class IdleRotation(count: Int, private val favoriteCount: Int) {
    private val favorites = ArrayDeque((0 until favoriteCount).toList())
    private val fallback = ArrayDeque((favoriteCount until count).toList())

    private val retries = ArrayDeque<Pair<Int, Long>>()
    private var lastFailed = false
    val retryAt: Long? get() = retries.firstOrNull()?.second

    fun next(now: Long = 0L): Int? {
        // A run of slow failures must advance through both queues even as retries expire.
        val allowRetry = !lastFailed || (favorites.isEmpty() && fallback.isEmpty())
        if (allowRetry && retries.isNotEmpty() && retries.first().second <= now) {
            val index = retries.removeFirst().first
            if (index < favoriteCount) favorites.addFirst(index) else fallback.addFirst(index)
        }
        val queue = favorites.ifEmpty { fallback }
        val index = queue.removeFirstOrNull() ?: return null
        lastFailed = false
        queue.addLast(index)
        return index
    }

    fun failed(index: Int, now: Long = 0L) {
        // The most recently selected item is always at the tail.
        val queue = favorites.ifEmpty { fallback }
        check(queue.removeLast() == index)
        lastFailed = true
        retries.addLast(index to (now + 60_000L))
    }
}
