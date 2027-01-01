package dev.orchard.launcher.data

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import java.io.File

/**
 * Logos lifted off banners, on disk. Lifting one takes a slow TV a good second of work, and it would come just when the
 * app is highlighted in the Dock. Call off the main thread.
 */
internal class LogoStore(private val context: Context) {
    private val dir = File(context.cacheDir, "logos")

    /** The logo of the app with this id, painted with [paint] unless it has been before. */
    suspend fun logo(id: String, paint: suspend () -> Bitmap?): Bitmap? {
        val start = Integer.toHexString(id.hashCode()) + "-"
        val name = start + Integer.toHexString("$VERSION/${updatedAt(id)}/${Build.FINGERPRINT}".hashCode()) + ".png"
        val file = File(dir, name)
        // Empty: the icon only works as a whole. That took just as long to find out.
        if (file.exists()) {
            if (file.length() == 0L) return null
            BitmapFactory.decodeFile(file.path)?.let { return it }
        }
        val logo = paint()
        try {
            dir.mkdirs()
            dir.listFiles { _, other -> other.startsWith(start) }?.forEach { it.delete() }
            val temp = File(dir, "$name.tmp")
            temp.outputStream().use { logo?.compress(Bitmap.CompressFormat.PNG, 100, it) }
            temp.renameTo(file)
        } catch (e: Exception) {
            Log.w("Orchard", "Could not keep a logo", e)
        }
        return logo
    }

    private fun updatedAt(id: String): Long {
        val name = ComponentName.unflattenFromString(id)?.packageName ?: return 0
        return runCatching { context.packageManager.getPackageInfo(name, 0).lastUpdateTime }.getOrDefault(0)
    }

    private companion object {
        /** Raise when logos are lifted differently. */
        const val VERSION = 1
    }
}
