@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import java.nio.file.Files
import java.nio.file.Path
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.losewayy.glass.GlassSurface
import io.github.losewayy.glass.GlassTier
import io.github.losewayy.mica.AmbientBackdrop

// Render on Skia without a display server. No OS wallpaper/registry, private paths or GPU needed.
private fun frame(menu: Boolean): IntArray {
    val width = 640
    val height = 400
    val scene = ImageComposeScene(width = width, height = height) {
        val backdrop = rememberLayerBackdrop()
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
                AmbientBackdrop(
                    topColor = Color(0xFF314562), midColor = Color(0xFF305952),
                    bottomColor = Color(0xFF23223E), reducedMotion = true,
                )
                Column(Modifier.padding(30.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    BasicText("COMPOSE  /  DESKTOP", style = TextStyle(
                        color = Color(0xFFAFDBC9), fontSize = 11.sp, fontFamily = FontFamily.Monospace,
                    ))
                    BasicText("Workspace", style = TextStyle(
                        color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Medium,
                    ))
                }
            }
            if (menu) {
                GlassSurface(
                    backdrop = backdrop, tier = GlassTier.MENU,
                    modifier = Modifier.align(Alignment.Center).size(240.dp, 150.dp),
                    cornerRadius = 16.dp,
                    surfaceColor = Color.White.copy(alpha = 0.22f),
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                        BasicText("Appearance", style = TextStyle(
                            color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                        ))
                        for (label in listOf("System theme", "Wallpaper colors", "Reduce motion")) {
                            BasicText(label, style = TextStyle(color = Color(0xFFF1F6FA), fontSize = 13.sp))
                        }
                    }
                }
            }
        }
    }
    try {
        scene.render().close() // Record backdrop first; inspect the settled frame.
        return scene.render().use { image ->
            if (menu) System.getenv("MICA_SMOKE_PNG")?.let { output ->
                image.encodeToData()!!.use { Files.write(Path.of(output), it.bytes) }
            }
            val pixels = image.toComposeImageBitmap().toPixelMap()
            IntArray(width * height) { pixels[it % width, it / width].toArgb() }
        }
    } finally {
        scene.close()
    }
}

fun main() {
    val plain = frame(menu = false)
    val menu = frame(menu = true)
    val center = 200 * 640 + 320
    check((plain[center] ushr 24) == 255 && plain[2] != plain[398 * 640 + 2]) { "Background did not paint" }
    check(plain[2] == menu[2] && plain[center] != menu[center]) { "Glass did not paint over the backdrop" }
    val changed = menu.indices.count { menu[it] != plain[it] }
    check(changed > 100) { "Only $changed pixels changed" }
    println("Published API rendered background and MENU; $changed pixels changed.")
}
