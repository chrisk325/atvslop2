package dev.orchard.launcher.data

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.ArtworkLoader
import dev.orchard.launcher.model.SceneArt
import dev.orchard.launcher.model.Wallpaper

class CoilArtworkLoader(private val context: Context) : ArtworkLoader {
    override suspend fun thumbnail(uri: String, width: Int, height: Int): ImageBitmap? = null
    override fun cachedThumbnail(uri: String, width: Int, height: Int): ImageBitmap? = null
    override suspend fun scene(uri: String): SceneArt? = null
    override suspend fun appScene(app: AppInfo): SceneArt = TODO()
    override suspend fun wallpaper(id: String): SceneArt = TODO()
    override val wallpapers: List<Wallpaper> = emptyList()
}
