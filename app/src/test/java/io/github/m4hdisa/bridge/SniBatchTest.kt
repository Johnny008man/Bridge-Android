package io.github.m4hdisa.bridge

import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SniBatchTest {
    @Test
    fun `names are read from lines, commas, semicolons and spaces`() {
        val parsed = SniBatch.parse(
            " Torob.com\nhttps://www.chess.com/path, nodejs.org; TOROB.COM. \n\n--config  1.1.1.1\nسایت.com ",
        )
        assertEquals(listOf("torob.com", "www.chess.com", "nodejs.org"), parsed.names)
        assertEquals(listOf("--config", "1.1.1.1", "سایت.com"), parsed.invalid)
        assertEquals(1, parsed.duplicates)
        assertFalse(parsed.tooMany)
    }

    @Test
    fun `blank input has no names and a batch is limited to fifty`() {
        val empty = SniBatch.parse(" \n, ; ")
        assertTrue(empty.names.isEmpty())
        assertTrue(empty.invalid.isEmpty())
        assertEquals(0, empty.duplicates)
        val full = SniBatch.parse((1..SniBatch.MAX).joinToString("\n") { "s$it.example.com" })
        assertEquals(SniBatch.MAX, full.names.size)
        assertFalse(full.tooMany)
        val over = SniBatch.parse((1..SniBatch.MAX + 1).joinToString("\n") { "s$it.example.com" })
        assertEquals(SniBatch.MAX + 1, over.names.size)
        assertTrue(over.tooMany)
    }

    @Test
    fun `a run reports total, finished and working counts`() {
        val run = SniBatch.Run(
            names = listOf("a.com", "b.com", "c.com"),
            results = mapOf("a.com" to WarpRunner.Tried.Cut, "b.com" to WarpRunner.Tried.Works),
            testing = setOf("c.com"),
        )
        assertEquals(3, run.total)
        assertEquals(2, run.done)
        assertEquals(1, run.works)
    }

    @Test
    fun `batch runner checks several names at once and keeps input order`() {
        val both = CountDownLatch(2)
        val release = CountDownLatch(1)
        val paired = AtomicBoolean(false)
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val results = runSniBatch(
            names = listOf("a.com", "b.com", "c.com"),
            parallel = 2,
            stopped = { false },
            test = { name ->
                val now = active.incrementAndGet()
                peak.updateAndGet { maxOf(it, now) }
                both.countDown()
                if (both.await(2, TimeUnit.SECONDS)) {
                    paired.set(true)
                    release.countDown()
                }
                release.await(2, TimeUnit.SECONDS)
                active.decrementAndGet()
                when (name) {
                    "a.com" -> WarpRunner.Tried.Cut
                    "b.com" -> WarpRunner.Tried.Works
                    else -> WarpRunner.Tried.NotServed
                }
            },
        )
        assertTrue(paired.get())
        assertEquals(2, peak.get())
        assertEquals(listOf("a.com", "b.com", "c.com"), results.keys.toList())
        assertEquals(listOf(WarpRunner.Tried.Cut, WarpRunner.Tried.Works, WarpRunner.Tried.NotServed), results.values.toList())
    }

    @Test
    fun `stopping a batch ends queued names and keeps finished results`() {
        val started = CountDownLatch(1)
        val gate = CountDownLatch(1)
        val stop = AtomicBoolean(false)
        val seen = Collections.synchronizedList(mutableListOf<String>())
        val stopper = thread {
            assertTrue(started.await(2, TimeUnit.SECONDS))
            stop.set(true)
            gate.countDown()
        }
        val results = runSniBatch(
            names = listOf("a.com", "b.com", "c.com"),
            parallel = 1,
            stopped = { stop.get() },
            onStart = { seen += it },
            test = { name ->
                started.countDown()
                gate.await(2, TimeUnit.SECONDS)
                if (stop.get()) WarpRunner.Tried.Stopped else WarpRunner.Tried.Works
            },
        )
        stopper.join(2_000)
        assertEquals(listOf("a.com"), seen.toList())
        assertEquals(mapOf("a.com" to WarpRunner.Tried.Stopped), results)
    }

    @Test
    fun `a failed check does not stop the rest of the batch`() {
        val results = runSniBatch(
            names = listOf("bad.com", "good.com"),
            parallel = 1,
            stopped = { false },
            test = { name ->
                if (name == "bad.com") throw IllegalStateException("boom")
                WarpRunner.Tried.Works
            },
        )
        assertEquals(listOf("bad.com", "good.com"), results.keys.toList())
        assertEquals(listOf(WarpRunner.Tried.Stopped, WarpRunner.Tried.Works), results.values.toList())
    }
}
