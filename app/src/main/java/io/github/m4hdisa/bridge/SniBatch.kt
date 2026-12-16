package io.github.m4hdisa.bridge

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** A list of names typed or pasted by the user, tested together in real tunnels. */
object SniBatch {
    const val MAX = 50

    private val SEPARATORS = Regex("[\\s,;]+")

    data class Parsed(val names: List<String>, val invalid: List<String>, val duplicates: Int) {
        val tooMany get() = names.size > MAX
    }

    /** Reads names separated by new lines, commas, semicolons or spaces, in the order typed. */
    fun parse(text: String): Parsed {
        val seen = LinkedHashSet<String>()
        val invalid = mutableListOf<String>()
        var duplicates = 0
        for (token in text.split(SEPARATORS)) {
            if (token.isBlank()) continue
            val name = Warp.typedName(token)
            when {
                name == null -> invalid += token
                !seen.add(name) -> duplicates++
            }
        }
        return Parsed(seen.toList(), invalid, duplicates)
    }

    /** One run of the user's own names, kept after it ends so the results stay on the page. */
    data class Run(
        val names: List<String>,
        val results: Map<String, WarpRunner.Tried> = emptyMap(),
        val testing: Set<String> = emptySet(),
        val running: Boolean = true,
        val stopping: Boolean = false,
        val stopped: Boolean = false,
        val failed: Boolean = false,
    ) {
        val total get() = names.size
        val done get() = results.size
        val works get() = results.values.count { it == WarpRunner.Tried.Works }
    }
}

/** Runs [test] over [names] on a few threads at once, keeping the order of the input in the result. */
internal fun runSniBatch(
    names: List<String>,
    parallel: Int,
    stopped: () -> Boolean,
    onStart: (String) -> Unit = {},
    onResult: (String, WarpRunner.Tried) -> Unit = { _, _ -> },
    test: (String) -> WarpRunner.Tried,
): Map<String, WarpRunner.Tried> {
    val unique = names.distinct()
    if (unique.isEmpty()) return emptyMap()
    val results = ConcurrentHashMap<String, WarpRunner.Tried>()
    val next = AtomicInteger()
    val threads = List(parallel.coerceIn(1, unique.size)) {
        Thread {
            while (!stopped()) {
                val index = next.getAndIncrement()
                if (index >= unique.size) break
                val name = unique[index]
                onStart(name)
                val result = runCatching { test(name) }.getOrDefault(WarpRunner.Tried.Stopped)
                results[name] = result
                onResult(name, result)
            }
        }.apply {
            isDaemon = true
            start()
        }
    }
    try {
        threads.forEach { it.join() }
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
    }
    return unique.mapNotNull { name -> results[name]?.let { name to it } }.toMap(LinkedHashMap())
}
