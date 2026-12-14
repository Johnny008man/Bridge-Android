package io.github.m4hdisa.bridge

/** Ping rules shared by the lists; no Android in here, so unit tests can check them. */
object Pings {
    /** The lowest delay that came back, or DELAY_FAILED when none did. */
    fun best(tries: List<Int>): Int = tries.filter { it > 0 }.minOrNull() ?: DELAY_FAILED

    /**
     * Lowest ping first, then the ones not tested yet (null), then the ones that didn't answer
     * (below zero); otherwise in the order they came. As on Windows (byPing in Servers.tsx).
     */
    fun <T> byPing(list: List<T>, ping: (T) -> Int?): List<T> = list.sortedBy { x ->
        val ms = ping(x)
        when {
            ms == null -> 10_000_000L
            ms < 0 -> 20_000_000L
            else -> ms.toLong()
        }
    }
}
