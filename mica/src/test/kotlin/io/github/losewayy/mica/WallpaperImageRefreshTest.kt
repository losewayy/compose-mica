package io.github.losewayy.mica

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.runBlocking

class WallpaperImageRefreshTest {
    @Test
    fun `decoder publishes replacement pixels but never an unreadable intermediate image`() = runBlocking {
        val path = Files.createTempFile("mica-slideshow", ".png")
        val red = 0xFFFF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        fun paint(color: Int, modified: Long) {
            val image = BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB)
            for (x in 0..1) for (y in 0..1) image.setRGB(x, y, color)
            assertTrue(ImageIO.write(image, "PNG", path.toFile()))
            Files.setLastModifiedTime(path, FileTime.fromMillis(modified))
        }
        try {
            paint(red, 1000)
            val watcher = WallpaperWatcher(
                selection = { WallpaperSelection.Image(path.toString(), SystemWallpaper.Style.FILL) },
                stamp = ::wallpaperStamp, screenSize = { 2 to 2 }, decode = WallpaperImage::load,
            )
            val colors = mutableListOf<Int?>()
            var tick = 0
            watcher.changes {
                when (++tick) {
                    1 -> Files.writeString(path, "incomplete PNG")
                    2 -> paint(blue, 2000)
                    else -> error("replacement was not published")
                }
            }.take(2).collect { colors += it.frame?.image?.toPixelMap()?.get(0, 0)?.toArgb() }
            assertEquals(listOf<Int?>(red, blue), colors.toList())
            assertEquals(2, tick)
        } finally {
            Files.deleteIfExists(path)
        }
    }
}
