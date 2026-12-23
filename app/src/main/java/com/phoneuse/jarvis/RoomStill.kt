package com.phoneuse.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.view.TextureView
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.abs

/** The last picture of his room, shown the moment the app opens until the room itself is drawn. */
object RoomStill {
    private const val WIDTH = 480

    /** Light in the room moves with the sun, so an old picture would jump. */
    private const val FRESH_HOURS = 2.0

    private fun file(context: Context) = File(context.applicationContext.cacheDir, "room.jpg")

    /** A picture taken at about this time of day, or null. Small enough to read before the first frame. */
    fun load(context: Context): Bitmap? = runCatching {
        val f = file(context)
        if (!f.isFile) return null
        val hours = abs(System.currentTimeMillis() - f.lastModified()) / 3_600_000.0
        val apart = (hours % 24.0).let { minOf(it, 24.0 - it) }
        if (apart > FRESH_HOURS) null else BitmapFactory.decodeFile(f.path)
    }.getOrNull()

    /** Keeps what [view] shows now. On the main thread, like the view. */
    fun keep(context: Context, view: TextureView) {
        if (view.width <= 0 || view.height <= 0) return
        val picture = runCatching { view.getBitmap(WIDTH, WIDTH * view.height / view.width) }.getOrNull() ?: return
        val to = file(context)
        thread(name = "jarvis-still") {
            runCatching {
                val side = File(to.path + ".new")
                side.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 86, it) }
                side.renameTo(to)
            }.onFailure { Log.w("Jarvis", "keeping the picture failed: ${it.message}") }
            picture.recycle()
        }
    }
}
