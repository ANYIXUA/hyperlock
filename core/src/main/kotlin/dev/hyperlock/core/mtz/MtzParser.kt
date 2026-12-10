package dev.hyperlock.core.mtz

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.concurrent.CancellationException

/** A resource family suggested by its outer archive path. */
enum class MtzResourceType { ICONS, LOCKSCREEN, WALLPAPER, FRAMEWORK, SYSTEM_UI, LAUNCHER, FONT, METADATA, UNKNOWN }

data class MtzEntry(
    val path: String,
    val sizeBytes: Long,
    val resourceType: MtzResourceType = MtzResourceType.UNKNOWN,
)

data class MtzTheme(
    val title: String?,
    val author: String?,
    val version: String?,
    val entries: List<MtzEntry>,
)

enum class MtzParseError(internal val description: String) {
    INVALID_ARCHIVE("The ZIP archive is malformed or corrupt."),
    LIMIT_EXCEEDED("The archive exceeds the import limits."),
    UNSAFE_ENTRY("The archive contains an unsafe or conflicting entry."),
    UNSUPPORTED_ARCHIVE("The archive uses an unsupported ZIP feature."),
    INVALID_METADATA("The theme metadata XML is malformed or unsupported."),
    IO_ERROR("The archive could not be read."),
}

class MtzParseException(val reason: MtzParseError) : IOException(reason.description)

object MtzParser {
    const val MAX_ARCHIVE_BYTES = 64L * 1024 * 1024

    /** Reads a private, stable file and returns an index only after validating the full outer ZIP. */
    fun parse(file: File): MtzTheme {
        checkImportCancellation()
        try {
            return RandomAccessFile(file, "r").use { input ->
                val size = input.length()
                requireMtz(size <= MAX_ARCHIVE_BYTES, MtzParseError.LIMIT_EXCEEDED)
                val archive = MtzZipReader(input, size).read()
                val metadata = archive.metadata?.let(MtzMetadataReader::read)
                checkImportCancellation()
                MtzTheme(metadata?.title, metadata?.author, metadata?.version, archive.entries)
            }
        } catch (error: MtzParseException) {
            throw error
        } catch (_: EOFException) {
            throw MtzParseException(MtzParseError.INVALID_ARCHIVE)
        } catch (_: IOException) {
            throw MtzParseException(MtzParseError.IO_ERROR)
        } catch (_: SecurityException) {
            throw MtzParseException(MtzParseError.IO_ERROR)
        }
    }
}

internal fun requireMtz(condition: Boolean, reason: MtzParseError = MtzParseError.INVALID_ARCHIVE) {
    if (!condition) throw MtzParseException(reason)
}

internal fun checkImportCancellation() {
    if (Thread.currentThread().isInterrupted) throw CancellationException("MTZ import cancelled.")
}

internal fun decodeMtzUtf8(bytes: ByteArray, reason: MtzParseError): String = try {
    Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
} catch (_: CharacterCodingException) {
    throw MtzParseException(reason)
}
