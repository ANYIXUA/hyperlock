package dev.hyperlock.app.icon

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.util.AtomicFile
import androidx.core.graphics.createBitmap
import dev.hyperlock.app.ui.writeStudioPng
import dev.hyperlock.core.icon.IconShape
import dev.hyperlock.core.icon.IconStyle
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.text.Collator
import org.json.JSONObject

internal data class LaunchableApp(val component: ComponentName, val label: String) {
    val key get() = component.flattenToString()
}

@Suppress("DEPRECATION")
internal fun launchableApps(manager: PackageManager): List<LaunchableApp> {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val labels = Collator.getInstance()
    return manager.queryIntentActivities(intent, 0).map { app ->
        LaunchableApp(ComponentName(app.activityInfo.packageName, app.activityInfo.name), app.loadLabel(manager).toString())
    }.distinctBy { it.key }.sortedWith(compareBy(labels) { it.label })
}

internal class IconFiles(context: Context) {
    private val settings = context.getSharedPreferences("icon_styles", Context.MODE_PRIVATE)
    private val files = File(context.noBackupFilesDir, "icon_artwork")

    fun style(key: String): IconStyle {
        val stored = settings.getString(key, null) ?: return IconStyle()
        val json = JSONObject(stored)
        return IconStyle.fromSettings(json.optString("shape"), json.optInt("background"),
            json.optDouble("zoom", 1.0).toFloat(), json.optDouble("x", 0.0).toFloat(), json.optDouble("y", 0.0).toFloat())
    }

    fun saveStyle(keys: Collection<String>, style: IconStyle) {
        val json = JSONObject().put("shape", style.shape.name).put("background", style.background)
            .put("zoom", style.zoom.toDouble()).put("x", style.x.toDouble()).put("y", style.y.toDouble()).toString()
        val update = settings.edit()
        keys.forEach { update.putString(it, json) }
        if (!update.commit()) throw IOException("Icon settings could not be saved")
    }

    fun artwork(app: LaunchableApp, manager: PackageManager): Bitmap {
        val imported = synchronized(artworkLock) {
            try {
                artworkFile(app).openRead().use(BitmapFactory::decodeStream)
            } catch (_: FileNotFoundException) {
                null
            }
        }
        return imported ?: appIcon(manager, app, 256)
    }

    fun importArtwork(app: LaunchableApp, artwork: Bitmap) = synchronized(artworkLock) {
        val file = artworkFile(app)
        val output = file.startWrite()
        try {
            artwork.writeStudioPng(output)
            file.finishWrite(output)
        } catch (failure: Exception) {
            file.failWrite(output)
            throw failure
        }
    }

    fun clearArtwork(app: LaunchableApp) = synchronized(artworkLock) { artworkFile(app).delete() }

    private fun artworkFile(app: LaunchableApp): AtomicFile {
        val key = java.security.MessageDigest.getInstance("SHA-256").digest(app.key.encodeToByteArray())
            .joinToString("") { "%02x".format(it) }
        return AtomicFile(File(files, "$key.png"))
    }

    private companion object {
        val artworkLock = Any()
    }
}

internal fun appIcon(manager: PackageManager, app: LaunchableApp, pixels: Int): Bitmap {
    val icon = manager.getActivityIcon(app.component)
    return createBitmap(pixels, pixels).also {
        icon.setBounds(0, 0, it.width, it.height)
        icon.draw(Canvas(it))
    }
}

internal fun renderIcon(artwork: Bitmap, style: IconStyle): Bitmap {
    val pixels = 512
    val edge = pixels.toFloat()
    val bitmap = createBitmap(pixels, pixels)
    val canvas = Canvas(bitmap)
    canvas.drawColor(style.background)
    val area = style.artwork(artwork.width, artwork.height, pixels)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    canvas.drawBitmap(artwork, null, RectF(area.left, area.top, area.right, area.bottom), paint)
    if (style.shape != IconShape.SQUARE) {
        val outside = Path().apply {
            if (style.shape == IconShape.CIRCLE) addCircle(edge / 2, edge / 2, edge / 2, Path.Direction.CW)
            else addRoundRect(0f, 0f, edge, edge, edge * 0.2f, edge * 0.2f, Path.Direction.CW)
            fillType = Path.FillType.INVERSE_WINDING
        }
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        canvas.drawPath(outside, paint)
    }
    return bitmap
}
