package dev.orchard.launcher.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import dev.orchard.launcher.design.Hardware
import dev.orchard.launcher.design.TileBaker
import dev.orchard.launcher.model.TileArt
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** The app list with its baked tiles on disk, so a warm start neither opens APKs nor paints icons. Thread-safe. */
internal class TileCache(private val dir: File) {
    /** [stamp] changes whenever the app's icon or label might have. */
    @Serializable
    class Entry(
        val stamp: String,
        val label: String,
        val packageName: String,
        val isTv: Boolean,
        val removable: Boolean,
        val installedAt: Long,
        val file: String,
        val accent: Int,
        val deep: Int,
    )

    @Serializable
    private class Index(val baker: String, val entries: Map<String, Entry>)

    private val indexFile = File(dir, "index.json")
    private val entries = ConcurrentHashMap<String, Entry>()

    /** System images can change icons without touching version codes. */
    private val baker = "$BAKER_VERSION/${TileBaker.WIDTH}x${TileBaker.HEIGHT}/${Build.FINGERPRINT}"

    @Volatile
    private var dirty = false

    init {
        dir.mkdirs()
        val index = runCatching { Json.decodeFromString<Index>(indexFile.readText()) }.getOrNull()
        if (index?.baker == baker) entries.putAll(index.entries)
    }

    /** The apps as they were last seen, by id. */
    fun all(): Map<String, Entry> = entries.toMap()

    fun find(id: String, stamp: String): Entry? = entries[id]?.takeIf { it.stamp == stamp }

    fun load(entry: Entry): TileArt? {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = if (Hardware.disabled) Bitmap.Config.ARGB_8888 else Bitmap.Config.HARDWARE
        }
        fun read(name: String) = runCatching { BitmapFactory.decodeFile(File(dir, name).path, options) }.getOrNull()
        val tile = read(entry.file) ?: return null
        val plate = read(beside(entry.file, "plate")) ?: return null
        val square = read(beside(entry.file, "square")) ?: return null
        return TileArt(tile.asImageBitmap(), Color(entry.accent), Color(entry.deep), plate.asImageBitmap(), square.asImageBitmap())
    }

    /** The other shapes of an icon lie next to its tile, under names of their own. */
    private fun beside(file: String, shape: String) = file.removeSuffix(".png") + "-$shape.png"

    /** Stores [tile], [plate] and [square] and describes them with [entry], which gets the name of the tile's file. */
    fun save(id: String, stamp: String, tile: Bitmap, plate: Bitmap, square: Bitmap, entry: (file: String) -> Entry) {
        val file = File(dir, "${Integer.toHexString(id.hashCode())}-${Integer.toHexString(stamp.hashCode())}.png")
        try {
            file.outputStream().use { tile.compress(Bitmap.CompressFormat.PNG, 100, it) }
            File(dir, beside(file.name, "plate")).outputStream().use { plate.compress(Bitmap.CompressFormat.PNG, 100, it) }
            File(dir, beside(file.name, "square")).outputStream().use { square.compress(Bitmap.CompressFormat.PNG, 100, it) }
            entries[id] = entry(file.name)
            dirty = true
        } catch (e: Exception) {
            Log.w("Orchard", "Could not cache a tile", e)
            file.delete()
        }
    }

    /** Writes the index, once every file it names is complete, and drops tiles of apps not in [present]. */
    fun commit(present: Set<String>) {
        if (entries.keys.retainAll(present)) dirty = true
        if (!dirty) return
        dirty = false
        try {
            val temp = File(dir, "index.tmp")
            temp.writeText(Json.encodeToString(Index(baker, entries.toMap())))
            temp.renameTo(indexFile)
            val used = entries.values.flatMapTo(HashSet()) { listOf(it.file, beside(it.file, "plate"), beside(it.file, "square")) } + indexFile.name
            dir.listFiles()?.forEach { if (it.name !in used) it.delete() }
        } catch (e: Exception) {
            Log.w("Orchard", "Could not save the tile index", e)
        }
    }

    private companion object {
        /** Raise when tiles are painted differently. */
        const val BAKER_VERSION = 3
    }
}
