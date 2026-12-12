package dev.hyperlock.app.wallpaper

import android.Manifest
import android.app.WallpaperManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.util.AtomicFile
import dev.hyperlock.core.wallpaper.WallpaperAccess
import dev.hyperlock.core.wallpaper.WallpaperAdapter
import dev.hyperlock.core.wallpaper.WallpaperIds
import dev.hyperlock.core.wallpaper.WallpaperJournal
import dev.hyperlock.core.wallpaper.WallpaperKind
import dev.hyperlock.core.wallpaper.WallpaperPermissionGateway
import dev.hyperlock.core.wallpaper.WallpaperRecord
import dev.hyperlock.core.wallpaper.WallpaperResult
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.security.MessageDigest
import org.json.JSONObject

internal data class WallpaperImage(val bitmap: Bitmap, val crop: Rect? = null)
internal data class SelectedImage(val bitmap: Bitmap, val fingerprint: String)

internal object WallpaperRuntime {
    private var gateway: WallpaperPermissionGateway<WallpaperImage>? = null

    @Synchronized
    fun gateway(context: Context): WallpaperPermissionGateway<WallpaperImage> = gateway ?: run {
        val app = context.applicationContext
        WallpaperPermissionGateway(SystemWallpaper(app), LocalWallpaperJournal(app)).also { gateway = it }
    }
}

private class SystemWallpaper(private val context: Context) : WallpaperAdapter<WallpaperImage> {
    private val manager = WallpaperManager.getInstance(context)

    override fun access() = when {
        !manager.isWallpaperSupported -> WallpaperAccess.UNSUPPORTED
        !manager.isSetWallpaperAllowed -> WallpaperAccess.POLICY_DENIED
        context.checkSelfPermission(Manifest.permission.SET_WALLPAPER) != PackageManager.PERMISSION_GRANTED ->
            WallpaperAccess.PERMISSION_MISSING
        else -> WallpaperAccess.ALLOWED
    }

    override fun readIds() = WallpaperIds(
        readId(WallpaperManager.FLAG_SYSTEM), readId(WallpaperManager.FLAG_LOCK),
    )

    override fun originalFingerprint(image: WallpaperImage): String? =
        if (image.crop == null) image.bitmap.wallpaperFingerprint() else null

    private fun readId(which: Int): Int? = runCatching { manager.getWallpaperId(which) }.getOrNull()?.let {
        when {
            it < 0 -> -1
            it > 0 -> it
            else -> null
        }
    }

    override fun setSystem(image: WallpaperImage): Int {
        val cropped = image.crop?.let { Bitmap.createBitmap(image.bitmap, it.left, it.top, it.width(), it.height()) }
            ?: image.bitmap
        return try {
            manager.setBitmap(cropped, null, false, WallpaperManager.FLAG_SYSTEM)
        } finally {
            if (cropped !== image.bitmap) cropped.recycle()
        }
    }
}

private class LocalWallpaperJournal(context: Context) : WallpaperJournal {
    private val file = AtomicFile(File(context.noBackupFilesDir, "wallpaper_operation_v1.json"))

    override fun load(): WallpaperRecord? {
        val raw = try {
            file.readFully().decodeToString()
        } catch (error: FileNotFoundException) {
            if (file.baseFile.exists()) throw error
            return null
        }
        val json = JSONObject(raw)
        if (json.length() == 0) return null
        return WallpaperRecord(
            json.getString("id"), WallpaperKind.valueOf(json.getString("kind")),
            json.getJSONObject("before").toIds(), json.getString("original"),
            WallpaperResult.valueOf(json.getString("result")), json.optJSONObject("after")?.toIds(),
            json.optionalInt("returnedId"), json.optBoolean("manuallyReviewed"),
        )
    }

    override fun save(record: WallpaperRecord?) {
        val json = JSONObject()
        if (record != null) {
            json.put("id", record.id).put("kind", record.kind.name).put("result", record.result.name)
                .put("original", record.originalFingerprint).put("before", record.before.toJson())
                .put("after", record.after?.toJson()).put("returnedId", record.returnedId)
                .put("manuallyReviewed", record.manuallyReviewed)
        }
        val stream = file.startWrite()
        try {
            stream.write(json.toString().encodeToByteArray())
            stream.fd.sync()
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
        check(file.readFully().decodeToString() == json.toString())
    }

    private fun JSONObject.optionalInt(key: String) = if (isNull(key)) null else getInt(key)
    private fun JSONObject.toIds() = WallpaperIds(optionalInt("system"), optionalInt("lock"))
    private fun WallpaperIds.toJson() = JSONObject().put("system", system).put("lock", lock)
}

internal fun decodeWallpaper(context: Context, uri: Uri): SelectedImage {
    require(uri.scheme == "content")
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        val (width, height) = info.size.let { it.width to it.height }
        require(!info.isAnimated && width > 0 && height > 0 && width.toLong() * height <= 100_000_000)
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        val longest = maxOf(width, height)
        if (longest > 3072) decoder.setTargetSize(
            (width.toLong() * 3072 / longest).toInt().coerceAtLeast(1),
            (height.toLong() * 3072 / longest).toInt().coerceAtLeast(1),
        )
    }
    return SelectedImage(bitmap, bitmap.wallpaperFingerprint())
}

private fun Bitmap.wallpaperFingerprint(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(ByteBuffer.allocate(8).putInt(width).putInt(height).array())
    val pixels = IntArray(width)
    val row = ByteBuffer.allocate(width * Int.SIZE_BYTES)
    val colors = row.asIntBuffer()
    for (y in 0 until height) {
        getPixels(pixels, 0, width, 0, y, width, 1)
        colors.rewind()
        colors.put(pixels)
        digest.update(row.array())
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
