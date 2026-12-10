package dev.yummyglass.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI

internal fun safePosterUrl(raw: String?): String? = safePublicHttpsUrl(raw)

private object PosterLoader {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val locks = Array(32) { Mutex() }
    private val permits = Semaphore(3)
    private var diskCache: PosterDiskCache? = null

    @Synchronized
    private fun storage(context: Context): PosterDiskCache =
        diskCache ?: PosterDiskCache(File(context.applicationContext.cacheDir, "posters-v1")).also { diskCache = it }

    suspend fun load(context: Context, url: String): Bitmap? = withContext(Dispatchers.IO) {
        if (safePosterUrl(url) != url) return@withContext null
        cache.get(url)?.let { return@withContext it }
        locks[Math.floorMod(url.hashCode(), locks.size)].withLock {
            cache.get(url) ?: permits.withPermit {
                cache.get(url) ?: loadUncached(context, url)?.also { cache.put(url, it) }
            }
        }
    }

    private fun loadUncached(context: Context, url: String): Bitmap? {
        val disk = storage(context)
        val saved = runCatching { disk.get(url) }.getOrNull()
        if (saved != null) {
            decode(saved)?.let { return it }
            runCatching { disk.remove(url) }
        }
        try {
            val uri = URI(url)
            val addresses = InetAddress.getAllByName(uri.host)
            if (addresses.isEmpty() || addresses.any {
                    it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress ||
                        it.isSiteLocalAddress || it.isMulticastAddress ||
                        (it.address.size == 16 && (it.address[0].toInt() and 0xfe) == 0xfc)
                }) return null
            val connection = uri.toURL().openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                connection.setRequestProperty("Accept", "image/webp,image/jpeg,image/png")
                if (connection.responseCode != 200 ||
                    connection.contentType?.startsWith("image/") != true) return null
                val bytes = connection.inputStream.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > 6 * 1024 * 1024) return null
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                val bitmap = decode(bytes) ?: return null
                runCatching { disk.put(url, bytes) }
                return bitmap
            } finally { connection.disconnect() }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { return null }
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth !in 1..16384 || options.outHeight !in 1..16384) return null
            var sample = 1
            while ((maxOf(options.outWidth, options.outHeight) + sample - 1) / sample > 1024) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (_: Exception) { null }
    }
}

@Composable
internal fun Poster(anime: Anime, modifier: Modifier) {
    val context = LocalContext.current.applicationContext
    val url = remember(anime.posterUrl) { safePosterUrl(anime.posterUrl) }
    val bitmap by produceState<Bitmap?>(null, url) {
        value = null
        if (url != null) value = PosterLoader.load(context, url)
    }
    val shape = RoundedCornerShape(14.dp)
    Box(modifier.clip(shape)) {
        val image = bitmap
        if (image != null) {
            Image(image.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop)
        } else {
            DemoArtwork(anime.id, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun DemoArtwork(id: String, modifier: Modifier) {
    val palettes = listOf(
        listOf(Color(0xFF20234D), Color(0xFF696BA5), Color(0xFFF9CFBD)),
        listOf(Color(0xFF0D283B), Color(0xFF397E96), Color(0xFFB7EDF0)),
        listOf(Color(0xFF382746), Color(0xFF98677F), Color(0xFFFFDFB0)),
        listOf(Color(0xFF182A3A), Color(0xFF547B87), Color(0xFFF4D8A4))
    )
    val variant = Math.floorMod(id.hashCode(), palettes.size)
    val colors = palettes[variant]
    Canvas(modifier.background(Brush.verticalGradient(colors))) {
        val w = size.width; val h = size.height
        drawCircle(colors[2], radius = w * .16f, center = Offset(w * .66f, h * .30f))
        for (i in 0..2) {
            val base = h * (.56f + i * .12f)
            val path = Path().apply {
                moveTo(0f, base); lineTo(w * .22f, base - h * .19f)
                lineTo(w * .43f, base - h * .07f); lineTo(w * .68f, base - h * .23f)
                lineTo(w, base - h * .10f); lineTo(w, h); lineTo(0f, h); close()
            }
            drawPath(path, Color(0xFF101A29).copy(alpha = .28f + i * .23f))
        }
        for (i in 0..6) {
            val x = w * (.08f + ((i * 13 + variant * 7) % 80) / 100f)
            val y = h * (.07f + ((i * 17 + 3) % 29) / 100f)
            drawCircle(Color.White.copy(alpha = .5f), w * .005f, Offset(x, y))
        }
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .22f)), startY = h * .65f))
    }
}
