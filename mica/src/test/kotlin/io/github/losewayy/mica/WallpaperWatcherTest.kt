package io.github.losewayy.mica

import java.nio.file.Files
import java.nio.file.attribute.FileTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class WallpaperWatcherTest {
    private val fill = "fill"
    private val fit = "fit"
    private fun file(path: String, style: String = fill) =
        WallpaperSelection.Image(path, style)
    private fun stamp(n: Long) = WallpaperStamp(90, FileTime.fromMillis(n), FileTime.fromMillis(1), null)

    @Test
    fun `unchanged files are not decoded and changes never publish a missing image`() = runBlocking {
        var tick = 0
        val reads = mutableListOf<Int>()
        val watcher = WallpaperWatcher(
            selection = { when (tick) {
                3 -> null                  // transient registry failure
                4 -> WallpaperSelection.Empty // transient while switching
                5, 6 -> file("B")
                7, 8 -> file("B", fit)
                else -> file("A")
            } },
            stamp = { if (tick == 5) null else stamp(if (tick < 2) 1 else 2) },
            screenSize = { (if (tick == 8) 1440 else 1280) to 720 },
            decode = { path -> reads += tick; "$path@$tick" },
        )
        val frames = watcher.changes { check(++tick <= 8) }.take(5).toList().map { it.frame }
        assertEquals(listOf(0, 2, 6), reads)
        assertEquals(listOf("A@0", "A@2", "B@6", "B@6", "B@6"), frames.map { it?.image })
        assertEquals(listOf(fill, fill, fill, fit, fit), frames.map { it?.style })
        assertEquals(1440, frames.last()?.width)
    }

    @Test
    fun `failed decode and file changed during decode are retried`() = runBlocking {
        var tick = 0
        var version = 1L
        val reads = mutableListOf<Int>()
        val watcher = WallpaperWatcher(
            selection = { file("same-path") },
            stamp = { stamp(version) },
            screenSize = { 1280 to 720 },
            decode = { reads += tick; when (tick) {
                1 -> null
                2 -> { version++; "stale" }
                else -> "good@$tick"
            } },
        )
        val frames = watcher.changes {
            check(++tick <= 3)
            if (tick == 1) version++
        }.take(2).toList()
        assertEquals(listOf(0, 1, 2, 3), reads)
        assertEquals(listOf("good@0", "good@3"), frames.map { it.frame?.image })
    }

    @Test
    fun `only consecutive explicit empty readings clear a successful wallpaper`() = runBlocking {
        var tick = 0
        val watcher = WallpaperWatcher(
            selection = { when (tick) {
                0, 6 -> file("A")
                2 -> null
                else -> WallpaperSelection.Empty
            } },
            stamp = { stamp(1) },
            screenSize = { 1280 to 720 },
            decode = { "image" },
        )
        val events = mutableListOf<Pair<Int, String?>>()
        watcher.changes { check(++tick <= 6) }.take(3).collect { events += tick to it.frame?.image }
        assertEquals(listOf(0 to "image", 4 to null, 6 to "image"), events)
    }

    @Test
    fun `consumer disposal cancels the waiting poll without probing again`() = runBlocking {
        val sleeping = CompletableDeferred<Unit>()
        var probes = 0
        var stopped = false
        val watcher = WallpaperWatcher<String, String>(
            selection = { probes++; null },
            stamp = { error("no file selected") },
            screenSize = { error("no file selected") },
            decode = { error("no file selected") },
        )
        val job = launch {
            watcher.changes {
                sleeping.complete(Unit)
                try { awaitCancellation() } finally { stopped = true }
            }.collect {}
        }
        sleeping.await()
        job.cancelAndJoin()
        assertEquals(true, stopped)
        assertEquals(1, probes)
    }

    @Test
    fun `stamp detects equal-length rewrites at the same path`() {
        val path = Files.createTempFile("mica-wallpaper", ".fixture")
        try {
            Files.writeString(path, "first")
            Files.setLastModifiedTime(path, FileTime.fromMillis(1000))
            val before = assertNotNull(wallpaperStamp(path.toString()))
            Files.writeString(path, "other")
            Files.setLastModifiedTime(path, FileTime.fromMillis(2000))
            assertNotEquals(before, wallpaperStamp(path.toString()))
        } finally {
            Files.deleteIfExists(path)
        }
        assertNull(wallpaperStamp(path.toString()))
    }
}
