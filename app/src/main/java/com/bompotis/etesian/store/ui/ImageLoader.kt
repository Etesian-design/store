package com.bompotis.etesian.store.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.widget.ImageView
import com.bompotis.etesian.store.R
import com.bompotis.etesian.store.data.Http
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Icons and screenshots: memory LRU + disk cache in cacheDir, fetched on 4 threads. */
class ImageLoader(private val context: Context) {
    companion object {
        /** Before the number of one of the Store's own pictures. */
        const val OWN = "res://"

        /**
         * An app's icon as the whole square of its artwork, [size] across: Android draws it already cut to the phone's
         * own shape (a circle on many), and the Store cuts it to the N9 squircle itself ([Ui.squircle]).
         */
        fun square(icon: Drawable, size: Int): Bitmap {
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            if (icon is AdaptiveIconDrawable) {
                // the layers are larger than what is seen of them, by this much on each side
                val more = (size * AdaptiveIconDrawable.getExtraInsetFraction()).toInt()
                for (layer in listOfNotNull(icon.background, icon.foreground)) {
                    layer.setBounds(-more, -more, size + more, size + more)
                    layer.draw(canvas)
                }
            } else {
                icon.setBounds(0, 0, size, size)
                icon.draw(canvas)
            }
            return bmp
        }

        /**
         * An icon as a full square, so that cut to the squircle it is one. One that is a full square stays as it is.
         * A round one, or one with its own corners, gets its own rim's colour out to the edges; one without a plain
         * rim is put on a white tile.
         */
        fun tile(icon: Bitmap): Bitmap {
            val w = icon.width
            val h = icon.height
            if (w < 16 || h < 16) return icon
            val rim = ArrayList<Int>()
            var full = true
            var far = true
            val rays = 32
            for (i in 0 until rays) {
                val a = 2 * Math.PI * i / rays
                val dx = Math.cos(a)
                val dy = Math.sin(a)
                val edge = 0.5 / maxOf(Math.abs(dx), Math.abs(dy))
                // From the edge inwards to the first solid point of the picture.
                var t = edge - 0.02
                fun at(d: Double) = icon.getPixel(((0.5 + dx * d) * w).toInt().coerceIn(0, w - 1), ((0.5 + dy * d) * h).toInt().coerceIn(0, h - 1))
                if (at(t) ushr 24 < 200) full = false
                while (t > 0.2 && at(t) ushr 24 < 230) t -= 0.01
                if (t < 0.36) far = false
                rim += at(t - 0.03)
            }
            if (full) return icon
            fun mid(shift: Int) = rim.map { it shr shift and 0xFF }.sorted()[rays / 2]
            val r = mid(16)
            val g = mid(8)
            val b = mid(0)
            val same = rim.count {
                Math.abs((it shr 16 and 0xFF) - r) + Math.abs((it shr 8 and 0xFF) - g) + Math.abs((it and 0xFF) - b) < 60 && it ushr 24 > 200
            }
            val plain = far && same >= rays * 0.85
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(if (plain) android.graphics.Color.rgb(r, g, b) else android.graphics.Color.WHITE)
            val inset = if (plain) 0f else 0.14f
            canvas.drawBitmap(icon, null, android.graphics.RectF(w * inset, h * inset, w * (1 - inset), h * (1 - inset)),
                android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            return out
        }
    }

    private val disk = File(context.cacheDir, "images").apply { mkdirs() }
    private val io = Executors.newFixedThreadPool(4).asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val memory = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
    ) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    init {
        scope.launch(io) { trimDisk(60L * 1024 * 1024) }
    }

    fun load(view: ImageView, url: String?, sizePx: Int, icon: Boolean = false, placeholder: Int = R.drawable.icon_placeholder) {
        (view.getTag(R.id.image_job) as? Job)?.cancel()
        view.setTag(R.id.image_url, url)
        if (url == null) {
            view.setImageResource(placeholder)
            return
        }
        val key = "$url@$sizePx"
        memory.get(key)?.let {
            view.setImageBitmap(it)
            return
        }
        view.setImageResource(placeholder)
        val job = scope.launch {
            val bmp = withContext(io) { when {
                    url.startsWith("file://") -> local(url, key)
                    url.startsWith(OWN) -> own(url, sizePx, key)
                    else -> fetch(url, sizePx, key, icon)
                }
            }
            if (bmp != null && view.getTag(R.id.image_url) == url) view.setImageBitmap(bmp)
        }
        view.setTag(R.id.image_job, job)
    }

    /** An icon read from an APK, kept by the Store itself: shown as it is, never fetched or deleted here. */
    private fun local(url: String, key: String): Bitmap? =
        BitmapFactory.decodeFile(url.removePrefix("file://").substringBefore('#'))?.let(::tile)?.also { memory.put(key, it) }

    private fun own(url: String, sizePx: Int, key: String): Bitmap? =
        context.getDrawable(url.removePrefix(OWN).toInt())?.let { tile(square(it, sizePx)) }?.also { memory.put(key, it) }

    private suspend fun fetch(url: String, sizePx: Int, key: String, icon: Boolean): Bitmap? = try {
        val f = File(disk, Http.sha256(url.toByteArray()))
        if (!f.exists()) {
            val ctx = kotlin.coroutines.coroutineContext
            Http.download(url, f, expectedSize = 8L * 1024 * 1024, cancelled = { !ctx.isActive })
        } else {
            f.setLastModified(System.currentTimeMillis())
        }
        decode(f, sizePx)?.let { if (icon) tile(it) else it }?.also { memory.put(key, it) }
    } catch (e: Exception) {
        null
    }

    private fun decode(f: File, sizePx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            f.delete()
            return null
        }
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= sizePx) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun trimDisk(maxBytes: Long) {
        val files = disk.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        for (f in files) {
            total += f.length()
            if (total > maxBytes) f.delete()
        }
    }
}
