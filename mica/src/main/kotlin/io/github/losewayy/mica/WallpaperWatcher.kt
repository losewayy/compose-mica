package io.github.losewayy.mica

import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive

/** Null selections and stamps are transient; only an explicit Empty means no wallpaper. */
internal sealed interface WallpaperSelection<out S> {
    data object Empty : WallpaperSelection<Nothing>
    data class Image<S>(val path: String, val style: S) : WallpaperSelection<S>
}

internal data class WallpaperStamp(val size: Long, val modified: FileTime, val created: FileTime, val key: Any?)

internal fun wallpaperStamp(path: String): WallpaperStamp? = try {
    Files.readAttributes(Path.of(path), BasicFileAttributes::class.java).let {
        if (it.isRegularFile) WallpaperStamp(it.size(), it.lastModifiedTime(), it.creationTime(), it.fileKey()) else null
    }
} catch (_: IOException) {
    null
} catch (_: InvalidPathException) {
    null
} catch (_: SecurityException) {
    null
}

internal data class WallpaperFrame<T, S>(val image: T, val style: S, val width: Int, val height: Int)
internal data class WallpaperChange<T, S>(val frame: WallpaperFrame<T, S>?)

/** One watcher per collection. Only metadata is inspected until the underlying file changes. */
internal class WallpaperWatcher<T : Any, S>(
    private val selection: () -> WallpaperSelection<S>?,
    private val stamp: (String) -> WallpaperStamp?,
    private val screenSize: () -> Pair<Int, Int>,
    private val decode: (String) -> T?,
) {
    fun changes(waitForNextPoll: suspend () -> Unit = { delay(5_000) }) = flow {
        var lastInfo: WallpaperSelection.Image<S>? = null
        var lastStamp: WallpaperStamp? = null
        var frame: WallpaperFrame<T, S>? = null
        var sawEmpty = false

        while (currentCoroutineContext().isActive) {
            when (val selected = selection()) {
                null -> sawEmpty = false
                WallpaperSelection.Empty -> {
                    if (sawEmpty && frame != null) {
                        frame = null
                        lastInfo = null
                        lastStamp = null
                        emit(WallpaperChange<T, S>(null))
                    }
                    sawEmpty = true
                }
                is WallpaperSelection.Image -> {
                    sawEmpty = false
                    val info = selected
                    val file = stamp(info.path)
                    if (file != null) {
                        val (w, h) = screenSize()
                        val reload = lastInfo?.path != info.path || lastStamp != file
                        if (reload || lastInfo != info || frame == null || frame.width != w || frame.height != h) {
                            val image = if (reload) decode(info.path) else frame?.image
                            // A slideshow may overwrite the file during a decode. Retry next poll.
                            if (image != null && (!reload || stamp(info.path) == file)) {
                                frame = WallpaperFrame(image, info.style, w, h)
                                lastInfo = info
                                lastStamp = file
                                emit(WallpaperChange(frame))
                            }
                        }
                    }
                }
            }
            waitForNextPoll()
        }
    }
}
