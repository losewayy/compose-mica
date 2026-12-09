@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package io.github.losewayy.mica

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.win32.StdCallLibrary
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

/** Changes a real HKCU wallpaper, so normal developer test runs must never execute it. */
class WindowsWallpaperIntegrationTest {
    private interface User32 : StdCallLibrary {
        fun SystemParametersInfoW(action: Int, count: Int, value: Pointer, flags: Int): Boolean
    }

    @Test
    fun sameMountedSceneTracksTwoNativeWallpapers() {
        assumeTrue(SystemWallpaper.isWindows && System.getenv("MICA_NATIVE_WALLPAPER_TEST") == "1" &&
            System.getenv("RUNNER_ENVIRONMENT") == "github-hosted" && System.getenv("GITHUB_ACTIONS") == "true")

        val user = Native.load("user32", User32::class.java)
        fun activate(path: String) {
            Memory((path.length + 1L) * Native.WCHAR_SIZE).use { buffer ->
                buffer.setWideString(0, path)
                // SPI_SETDESKWALLPAPER, SPIF_UPDATEINIFILE | SPIF_SENDCHANGE
                assertTrue(user.SystemParametersInfoW(20, 0, buffer, 3), "SPI_SETDESKWALLPAPER: ${Native.getLastError()}")
            }
        }
        val previous = Memory(32_768L * Native.WCHAR_SIZE).use { buffer ->
            buffer.clear()
            assertTrue(user.SystemParametersInfoW(115, 32768, buffer, 0), "SPI_GETDESKWALLPAPER")
            buffer.getWideString(0)
        }
        val evidence = Files.createDirectories(Path.of(System.getenv("MICA_WALLPAPER_EVIDENCE")))
        val tmp = Files.createTempDirectory("mica-native-fixtures-")
        val scene = ImageComposeScene(width = 64, height = 64) {
            rememberSystemWallpaperSurface()?.let { surface ->
                // Center our virtual viewport even for CENTER / FIT wallpaper styles.
                MicaWallpaperLayer(surface, (surface.screenW - 64) / 2f, (surface.screenH - 64) / 2f, 0f, 0f)
            }
        }
        try {
            for ((label, rgb) in listOf("red" to 0xCC2222, "blue" to 0x2244CC)) {
                val fixture = tmp.resolve("$label.bmp")
                val image = BufferedImage(96, 96, BufferedImage.TYPE_INT_RGB)
                image.setRGB(0, 0, 96, 96, IntArray(96 * 96) { rgb }, 0, 96)
                check(ImageIO.write(image, "bmp", fixture.toFile()))
                activate(fixture.toString())
                val deadline = System.nanoTime() + 45_000_000_000L
                var pixel = 0
                var matched = false
                while (!matched && System.nanoTime() < deadline) {
                    scene.render().use { frame ->
                        pixel = frame.toComposeImageBitmap().toPixelMap()[32, 32].toArgb()
                        // Windows may use a transcoded copy, so do not require identical filenames.
                        matched = SystemWallpaper.locate() != null && (pixel ushr 24) == 255 &&
                            listOf(0, 8, 16).all { shift ->
                                kotlin.math.abs(((pixel ushr shift) and 255) - ((rgb ushr shift) and 255)) <= 6
                            }
                        if (matched) frame.encodeToData()!!.use { Files.write(evidence.resolve("$label.png"), it.bytes) }
                    }
                    if (!matched) Thread.sleep(150)
                }
                assertTrue(matched, "$label: last pixel=${pixel.toUInt().toString(16)}, registry=${SystemWallpaper.locate()}")
            }
        } finally {
            try { scene.close() } finally {
                try { activate(previous) } finally { tmp.toFile().deleteRecursively() }
            }
        }
    }
}
