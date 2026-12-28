package dev.orchard.launcher.data

import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileNotFoundException

/** One small value kept as JSON. A crash or power cut leaves the previous version; an unreadable file reads as null. */
internal class JsonFile<T : Any>(
    file: File,
    private val serializer: KSerializer<T>,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) {
    private val atomic = AtomicFile(file)
    private var pending: Job? = null

    fun read(): T? = try {
        format.decodeFromString(serializer, atomic.readFully().decodeToString())
    } catch (_: FileNotFoundException) {
        null
    } catch (e: Exception) {
        Log.w("Orchard", "Ignoring damaged ${atomic.baseFile.name}", e)
        null
    }

    /** Saves [value] a moment from now, so a burst of edits is one write. Call from one thread. */
    fun write(value: T) {
        pending?.cancel()
        pending = scope.launch(io) {
            delay(SETTLE_MS)
            save(value)
        }
    }

    @Synchronized
    private fun save(value: T) {
        try {
            val stream = atomic.startWrite()
            try {
                stream.write(format.encodeToString(serializer, value).encodeToByteArray())
                atomic.finishWrite(stream)
            } catch (e: Exception) {
                atomic.failWrite(stream)
                throw e
            }
        } catch (e: Exception) {
            Log.w("Orchard", "Could not save ${atomic.baseFile.name}", e)
        }
    }

    private companion object {
        const val SETTLE_MS = 250L

        val format = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
    }
}
