package dev.hyperlock.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import dev.hyperlock.core.mtz.MtzEditor
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream
import java.nio.ByteBuffer

internal fun studioDocument(type: String, filename: String? = null) =
    Intent(if (filename == null) Intent.ACTION_OPEN_DOCUMENT else Intent.ACTION_CREATE_DOCUMENT)
        .setType(type).addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        .apply { if (filename != null) putExtra(Intent.EXTRA_TITLE, filename) }

internal fun readStudioPng(context: Context, uri: Uri, maxEdge: Int? = null): Bitmap {
    require(uri.scheme == "content")
    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= MtzEditor.MAX_PNG_BYTES)
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    } ?: throw IOException("PNG unavailable")
    return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
        val width = info.size.width
        val height = info.size.height
        require(info.mimeType == "image/png" && !info.isAnimated && width > 0 && height > 0 &&
            width.toLong() * height <= MtzEditor.MAX_PNG_PIXELS)
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val longest = maxOf(width, height)
        if (maxEdge != null && longest > maxEdge) {
            decoder.setTargetSize(
                (width.toLong() * maxEdge / longest).toInt().coerceAtLeast(1),
                (height.toLong() * maxEdge / longest).toInt().coerceAtLeast(1),
            )
        }
    }
}

internal fun Bitmap.writeStudioPng(output: OutputStream) {
    if (!compress(Bitmap.CompressFormat.PNG, 100, output)) throw IOException("PNG encoding failed")
}

internal fun Bitmap.encodeThemePng(): ByteArray {
    val output = object : ByteArrayOutputStream() {
        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            require(length <= MtzEditor.MAX_PNG_BYTES - size())
            super.write(bytes, offset, length)
        }

        override fun write(value: Int) {
            require(size() < MtzEditor.MAX_PNG_BYTES)
            super.write(value)
        }
    }
    writeStudioPng(output)
    return output.toByteArray()
}
