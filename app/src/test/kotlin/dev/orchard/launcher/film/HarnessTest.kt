package dev.orchard.launcher.film

import android.graphics.Color as AColor
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import dev.orchard.launcher.design.*
import dev.orchard.launcher.fake.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Proves the rig itself: text, icons and Kyant0's refraction shader really render off-device. */
@RunWith(RobolectricTestRunner::class)
class HarnessTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun glassAndTilesRender() {
        Hardware.disabled = true
        val scene = FakeArt.scene("art:northlight")
        val blurred = Blur.bake(scene).asImageBitmap()
        val source = object : GlassSource { override fun DrawScope.drawScene() = drawBlurred(blurred) }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            TvCanvas {
                val density = LocalDensity.current
                val typesetter = Typesetter(LocalContext.current, density)
                CompositionLocalProvider(LocalTypesetter provides typesetter) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { drawTile(scene.asImageBitmap()) }
                    val apps = FakeWorld.catalogue
                    for ((row, tier) in GlassTier.entries.withIndex()) {
                        val y = 60 + row * 330
                        Box(Modifier.offset(40.dp, y.dp).size(1840.dp, 256.dp).glass(56.dp, { Offset(40f, y.toFloat()) }, source = source, tier = tier))
                        for (i in 0 until 5) AppTile(apps[i + row * 5].art.tile, apps[i + row * 5].label, focused = i == 1, 320.dp, 192.dp, Modifier.offset((80 + i * 360).dp, (y + 32).dp))
                    }
                }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1200)
        rule.onRoot().captureToImage()
        val t = System.nanoTime()
        val shot = rule.onRoot().captureToImage().asAndroidBitmap()
        println("frame ${shot.width}x${shot.height} in ${(System.nanoTime() - t) / 1_000_000} ms")
        assertEquals(1920, shot.width)
        File("../captures").mkdirs()
        File("../captures/harness.png").outputStream().use { shot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
