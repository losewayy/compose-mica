package io.github.losewayy.mica

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.Win32Exception
import com.sun.jna.platform.win32.WinError
import com.sun.jna.platform.win32.WinReg
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn

/**
 * System wallpaper access for building a *visual equivalent* of Windows Mica:
 * the desktop wallpaper is laid out across the whole screen, blurred, veiled,
 * and then the window shows the slice it is currently covering.
 *
 * Why paint it instead of asking DWM for real Mica:
 * - Real Mica needs `DwmSetWindowAttribute(DWMWA_SYSTEMBACKDROP_TYPE)` on an HWND
 *   that Compose Desktop does not expose. A per-pixel transparent window would
 *   also leak *other applications'* windows through — that is not Mica's
 *   semantic (Mica samples the wallpaper only, never live windows).
 * - The content here is the actual system wallpaper file
 *   (`HKCU\Control Panel\Desktop\Wallpaper`), so when the user changes their
 *   wallpaper this layer changes with it — same signal source as real Mica.
 *
 * Honesty boundary (stated, not disguised):
 * - Blur radius and veil strength are eyeball-matched empirical constants;
 *   Mica's luminosity blend has no public formula.
 * - The crop offset tracks window position per frame — no blur recomputation
 *   while the window moves.
 */
object SystemWallpaper {

    /** Fill mode (`HKCU\Control Panel\Desktop\WallpaperStyle`). */
    enum class Style { CENTER, TILE, STRETCH, FIT, FILL, SPAN, UNKNOWN }

    data class Info(val path: String, val style: Style)

    internal val isWindows: Boolean
        get() = System.getProperty("os.name", "").startsWith("Windows", ignoreCase = true)

    private const val desktopKey = "Control Panel\\Desktop"

    // Read Unicode values in-process. Polling must not launch a reg.exe every few seconds.
    private fun desktopValue(name: String): String? = try {
        Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, desktopKey, name)
    } catch (e: Win32Exception) {
        if (e.errorCode != WinError.ERROR_FILE_NOT_FOUND) throw e
        null
    }

    internal fun readSelection(): WallpaperSelection<Style>? {
        if (!isWindows) return null
        return try {
            val path = desktopValue("Wallpaper") ?: return null
            if (path.isBlank()) return WallpaperSelection.Empty
            val style = when (desktopValue("WallpaperStyle")?.toIntOrNull()) {
                0 -> if (desktopValue("TileWallpaper") == "1") Style.TILE else Style.CENTER
                1 -> Style.TILE
                2 -> Style.STRETCH
                6 -> Style.FIT
                10, null -> Style.FILL
                22 -> Style.SPAN
                else -> Style.UNKNOWN
            }
            WallpaperSelection.Image(path, style)
        } catch (_: RuntimeException) {
            null // Access denied or an unexpected registry value type. Unavailable is not a request to discard an already visible wallpaper.
        } catch (_: LinkageError) {
            null
        }
    }

    /** Current readable Windows wallpaper, or null when unavailable. Call off the UI thread. */
    fun locate(): Info? = (readSelection() as? WallpaperSelection.Image)?.let { Info(it.path, it.style) }?.takeIf {
        try { File(it.path).isFile } catch (_: SecurityException) { false }
    }

    /**
     * Logical screen size (values are logical pixels — AWT screenSize already
     * accounts for DPI scaling).
     */
    fun screenSizeDp(): Pair<Int, Int> {
        return try {
            val size = java.awt.Toolkit.getDefaultToolkit().screenSize
            size.width to size.height
        } catch (_: Throwable) {
            1280 to 800
        }
    }

    /**
     * A materialized full-screen wallpaper surface: decoded image + fill style +
     * screen size. Moving the window only changes the crop offset.
     */
    data class Surface(
        val image: ImageBitmap,
        val style: Style,
        val screenW: Int,
        val screenH: Int,
    )
}

/**
 * Window-level fake-Mica layer.
 *
 * [windowX]/[windowY] is the window's top-left corner in screen-space logical
 * pixels (for offscreen capture, pass a virtual centered position).
 * [veilAlpha] is the darkening veil strength over the whole layer.
 *
 * This composable owns only the deterministic geometry: the wallpaper is laid
 * out in *screen coordinates* per its fill style, then a negative offset places
 * the window over the slice it should be seeing. Moving the window changes only
 * the offset — the wallpaper stays anchored in screen space, matching how real
 * Mica samples the wallpaper.
 */
@Composable
fun MicaWallpaperLayer(
    surface: SystemWallpaper.Surface,
    windowX: Float,
    windowY: Float,
    blurDp: Float,
    veilAlpha: Float,
    modifier: Modifier = Modifier,
) {
    val imageModifier = if (blurDp > 0f) {
        modifier.fillMaxSize().blur(blurDp.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
    } else {
        modifier.fillMaxSize()
    }
    Canvas(imageModifier) {
        // Resolve the full-screen fill rect in screen coordinates (logical px).
        val sw = surface.screenW.toFloat()
        val sh = surface.screenH.toFloat()
        val iw = surface.image.width.toFloat()
        val ih = surface.image.height.toFloat()
        val (drawW, drawH) = when (surface.style) {
            SystemWallpaper.Style.CENTER -> iw to ih
            SystemWallpaper.Style.STRETCH -> sw to sh
            SystemWallpaper.Style.FIT -> {
                val s = minOf(sw / iw, sh / ih)
                iw * s to ih * s
            }
            // FILL / SPAN / unknown: cover (fill=10 is what Windows reports by default).
            else -> {
                val s = maxOf(sw / iw, sh / ih)
                iw * s to ih * s
            }
        }
        val originX = (sw - drawW) / 2f
        val originY = (sh - drawH) / 2f
        drawImage(
            image = surface.image,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(surface.image.width, surface.image.height),
            dstOffset = IntOffset((originX - windowX).toInt(), (originY - windowY).toInt()),
            dstSize = IntSize(drawW.toInt(), drawH.toInt()),
            filterQuality = FilterQuality.High,
        )
        // Equivalent of Mica's luminosity blend (empirical value).
        if (veilAlpha > 0f) drawRect(Color.Black.copy(alpha = veilAlpha))
    }
}

/**
 * Follows Windows wallpaper changes for as long as this composable is in the tree.
 * Keeps the last good image during a failed read/decode. Null means no image yet,
 * a confirmed empty wallpaper, or a desktop without Windows wallpaper support.
 */
@Composable
fun rememberSystemWallpaperSurface(): SystemWallpaper.Surface? {
    val surface by produceState<SystemWallpaper.Surface?>(null) {
        if (!SystemWallpaper.isWindows) return@produceState
        val watcher = WallpaperWatcher(
            selection = SystemWallpaper::readSelection,
            stamp = ::wallpaperStamp,
            screenSize = SystemWallpaper::screenSizeDp,
            decode = WallpaperImage::load,
        )
        watcher.changes().flowOn(Dispatchers.IO).collect { change ->
            value = change.frame?.let { SystemWallpaper.Surface(it.image, it.style, it.width, it.height) }
        }
    }
    return surface
}
