package dev.hyperlock.core.mtz

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

object MtzEditor {
    const val MAX_PNG_BYTES = 16 * 1024 * 1024
    const val MAX_PNG_PIXELS = 4096L * 4096
    private val pngSignature = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)

    fun canReplace(entry: MtzEntry): Boolean {
        val folder = entry.path.substringBefore('/')
        val name = entry.path.substringAfter('/', "")
        return folder in setOf("preview", "wallpaper") && '/' !in name &&
            name.endsWith(".png", ignoreCase = true) && !name.endsWith(".9.png", ignoreCase = true)
    }

    /** Input and destination must be private files inaccessible to a document provider. */
    fun replacePng(source: File, destination: File, path: String, png: ByteArray): MtzTheme {
        val theme = MtzParser.parse(source)
        require(theme.entries.any { it.path == path && canReplace(it) })
        require(png.size in 33..MAX_PNG_BYTES && png.copyOf(8).contentEquals(pngSignature))
        val header = ByteBuffer.wrap(png, 8, 16)
        require(header.int == 13 && header.int == 0x49484452) // IHDR
        val width = header.int
        val height = header.int
        require(width > 0 && height > 0 && width.toLong() * height <= MAX_PNG_PIXELS)
        if (!destination.createNewFile()) throw IOException("Export destination already exists")
        var verified = false
        try {
            ZipFile(source).use { original ->
                ZipOutputStream(destination.outputStream().buffered()).use { output ->
                    output.setComment(original.comment)
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    for (entry in original.entries()) {
                        checkImportCancellation()
                        val replacement = png.takeIf { entry.name == path }
                        output.putNextEntry(ZipEntry(entry.name).apply {
                            comment = entry.comment
                            if (entry.time >= 0) time = entry.time
                            method = if (replacement != null) ZipEntry.STORED else entry.method
                            if (method == ZipEntry.STORED) {
                                size = replacement?.size?.toLong() ?: entry.size
                                crc = replacement?.let { CRC32().apply { update(it) }.value } ?: entry.crc
                            }
                        })
                        if (replacement != null) {
                            output.write(replacement)
                        } else {
                            original.getInputStream(entry).use { input ->
                                while (true) {
                                    checkImportCancellation()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    output.write(buffer, 0, count)
                                }
                            }
                        }
                        output.closeEntry()
                    }
                }
            }
            return MtzParser.parse(destination).also { verified = true }
        } finally {
            if (!verified) destination.delete()
        }
    }
}
