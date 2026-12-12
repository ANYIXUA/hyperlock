package dev.hyperlock.core.mtz

import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import java.text.Normalizer
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Inflater

private const val END_SIGNATURE = 0x06054B50L
private const val CENTRAL_SIGNATURE = 0x02014B50L
private const val LOCAL_SIGNATURE = 0x04034B50L
private const val DESCRIPTOR_SIGNATURE = 0x08074B50L
private const val END_BYTES = 22
private const val CENTRAL_BYTES = 46
private const val LOCAL_BYTES = 30
private const val UINT16_MAX = 0xFFFF
private const val UINT32_MAX = 0xFFFFFFFFL
private const val STORED = 0
private const val DEFLATED = 8
private const val DATA_DESCRIPTOR = 0x0008
private const val UTF8 = 0x0800
private const val MAX_ENTRIES = 2048
private const val MAX_NAME_BYTES = 1024
private const val MAX_PATH_DEPTH = 32
private const val MAX_ENTRY_BYTES = 32L * 1024 * 1024
private const val MAX_TOTAL_BYTES = 128L * 1024 * 1024
private const val MAX_XML_BYTES = 1024L * 1024
private const val MAX_RATIO = 200
private const val RATIO_MIN_COMPRESSED_BYTES = 1024L
private const val CHUNK_BYTES = 8192
private const val METADATA_NAME = "description.xml"

internal data class MtzZip(val entries: List<MtzEntry>, val metadata: ByteArray?)

/** Minimal single-disk ZIP32 reader for stored entries and raw DEFLATE. */
internal class MtzZipReader(private val input: RandomAccessFile, private val fileSize: Long) {
    fun read(): MtzZip {
        val end = findCentralDirectory()
        val entries = readCentralDirectory(end)
        var metadata: ByteArray? = null
        var offset = 0L
        val ordered = entries.sortedBy { it.localOffset }
        val compressedBuffer = ByteArray(CHUNK_BYTES)
        val expandedBuffer = ByteArray(CHUNK_BYTES)
        for ((index, entry) in ordered.withIndex()) {
            checkImportCancellation()
            requireMtz(entry.localOffset == offset)
            val nextOffset = ordered.getOrNull(index + 1)?.localOffset ?: end.start
            val payloadOffset = readLocalHeader(entry, nextOffset)
            val captured = if (entry.path.isMetadata) ByteArrayOutputStream(entry.header.size.toInt()) else null
            verifyPayload(entry.header, payloadOffset, compressedBuffer, expandedBuffer, captured)
            if (captured != null) metadata = captured.toByteArray()
            offset = nextOffset
        }
        requireMtz(offset == end.start && input.length() == fileSize)
        return MtzZip(
            entries.filterNot { it.path.isDirectory }.map {
                MtzEntry(it.path.name, it.header.size, it.path.resourceType)
            },
            metadata,
        )
    }

    private fun findCentralDirectory(): Directory {
        requireMtz(fileSize >= END_BYTES)
        val tailSize = minOf(fileSize, END_BYTES.toLong() + UINT16_MAX).toInt()
        val tailStart = fileSize - tailSize
        val tail = readAt(tailStart, tailSize, fileSize)
        var endOffset: Int? = null
        for (offset in tail.size - END_BYTES downTo 0) {
            if (tail.u32(offset) == END_SIGNATURE && tail.u16(offset + 20) == tail.size - offset - END_BYTES) {
                requireMtz(endOffset == null)
                endOffset = offset
            }
        }
        val end = endOffset ?: throw MtzParseException(MtzParseError.INVALID_ARCHIVE)
        val count = tail.u16(end + 10)
        val start = tail.u32(end + 16)
        val length = tail.u32(end + 12)
        requireMtz(
            tail.u16(end + 4) == 0 && tail.u16(end + 6) == 0 && tail.u16(end + 8) == count &&
                count != UINT16_MAX && start != UINT32_MAX && length != UINT32_MAX,
            MtzParseError.UNSUPPORTED_ARCHIVE,
        )
        requireMtz(count <= MAX_ENTRIES, MtzParseError.LIMIT_EXCEEDED)
        requireMtz(start + length == tailStart + end && length >= count.toLong() * CENTRAL_BYTES)
        return Directory(start, start + length, count)
    }

    private fun readCentralDirectory(directory: Directory): List<CentralEntry> {
        val paths = ArchivePaths()
        var offset = directory.start
        var totalSize = 0L
        var totalCompressed = 0L
        val entries = ArrayList<CentralEntry>(directory.count)
        repeat(directory.count) {
            checkImportCancellation()
            val fixed = readAt(offset, CENTRAL_BYTES, directory.end)
            requireMtz(fixed.u32(0) == CENTRAL_SIGNATURE)
            val header = EntryHeader(fixed, 6)
            val nameLength = fixed.u16(28)
            val extraLength = fixed.u16(30)
            val commentLength = fixed.u16(32)
            val localOffset = fixed.u32(42)
            requireMtz(fixed.u16(34) == 0 && localOffset != UINT32_MAX, MtzParseError.UNSUPPORTED_ARCHIVE)
            requireMtz(nameLength in 1..MAX_NAME_BYTES, MtzParseError.UNSAFE_ENTRY)
            requireMtz(localOffset < directory.start)
            val fields = offset + CENTRAL_BYTES
            offset = fields + nameLength + extraLength + commentLength
            requireMtz(offset <= directory.end)
            val name = readAt(fields, nameLength, directory.end)
            val path = paths.register(decodeMtzUtf8(name, MtzParseError.UNSAFE_ENTRY))
            validateAttributes(fixed.u32(38), path.isDirectory)
            validateExtras(readAt(fields + nameLength, extraLength, directory.end), central = true)
            if (path.isDirectory) requireMtz(header.size == 0L)
            if (path.isMetadata) {
                requireMtz(header.size <= MAX_XML_BYTES, MtzParseError.LIMIT_EXCEEDED)
            }
            totalSize += header.size
            totalCompressed += header.compressedSize
            requireMtz(totalSize <= MAX_TOTAL_BYTES, MtzParseError.LIMIT_EXCEEDED)
            entries += CentralEntry(header, name, path, localOffset)
        }
        requireMtz(offset == directory.end)
        checkRatio(totalSize, totalCompressed)
        return entries
    }

    private fun readLocalHeader(entry: CentralEntry, limit: Long): Long {
        val start = entry.localOffset
        val fixed = readAt(start, LOCAL_BYTES, limit)
        val header = entry.header
        requireMtz(fixed.u32(0) == LOCAL_SIGNATURE)
        requireMtz(
            fixed.u16(4) == header.version && fixed.u16(6) == header.flags &&
                fixed.u16(8) == header.method && fixed.u32(10) == header.timestamp,
        )
        val nameLength = fixed.u16(26)
        val extraLength = fixed.u16(28)
        requireMtz(nameLength == entry.name.size)
        val nameStart = start + LOCAL_BYTES
        val dataStart = nameStart + nameLength + extraLength
        val dataEnd = dataStart + header.compressedSize
        requireMtz(dataEnd <= limit)
        requireMtz(entry.name.contentEquals(readAt(nameStart, nameLength, limit)))
        validateExtras(readAt(nameStart + nameLength, extraLength, limit), central = false)

        val sizeMatches = header.matches(fixed, 14)
        if (header.flags and DATA_DESCRIPTOR == 0) {
            requireMtz(sizeMatches && dataEnd == limit)
        } else {
            val sizesUnset = fixed.u32(14) == 0L && fixed.u32(18) == 0L && fixed.u32(22) == 0L
            requireMtz(sizesUnset || sizeMatches)
            checkDescriptor(header, dataEnd, limit)
        }
        return dataStart
    }

    private fun checkDescriptor(header: EntryHeader, from: Long, limit: Long) {
        when (limit - from) {
            12L -> requireMtz(header.matches(readAt(from, 12, limit), 0))
            16L -> {
                val descriptor = readAt(from, 16, limit)
                requireMtz(descriptor.u32(0) == DESCRIPTOR_SIGNATURE && header.matches(descriptor, 4))
            }
            else -> throw MtzParseException(MtzParseError.INVALID_ARCHIVE)
        }
    }

    private fun verifyPayload(
        header: EntryHeader,
        dataStart: Long,
        compressedBuffer: ByteArray,
        expandedBuffer: ByteArray,
        captured: ByteArrayOutputStream?,
    ) {
        input.seek(dataStart)
        var bytesLeft = header.compressedSize
        var expanded = 0L
        val crc = CRC32()

        fun consume(buffer: ByteArray, count: Int) {
            expanded += count
            requireMtz(expanded <= header.size)
            crc.update(buffer, 0, count)
            captured?.write(buffer, 0, count)
        }

        if (header.method == STORED) {
            while (bytesLeft > 0L) {
                checkImportCancellation()
                val count = minOf(bytesLeft, compressedBuffer.size.toLong()).toInt()
                input.readFully(compressedBuffer, 0, count)
                bytesLeft -= count
                consume(compressedBuffer, count)
            }
        } else {
            val inflater = Inflater(true)
            try {
                while (!inflater.finished()) {
                    checkImportCancellation()
                    if (inflater.needsInput() && bytesLeft > 0L) {
                        val count = minOf(bytesLeft, compressedBuffer.size.toLong()).toInt()
                        input.readFully(compressedBuffer, 0, count)
                        bytesLeft -= count
                        inflater.setInput(compressedBuffer, 0, count)
                    }
                    val count = inflater.inflate(expandedBuffer)
                    if (count > 0) {
                        consume(expandedBuffer, count)
                    } else {
                        requireMtz(inflater.finished() || (inflater.needsInput() && bytesLeft > 0L))
                    }
                }
                requireMtz(inflater.bytesRead == header.compressedSize)
            } catch (_: DataFormatException) {
                throw MtzParseException(MtzParseError.INVALID_ARCHIVE)
            } finally {
                inflater.end()
            }
        }
        requireMtz(expanded == header.size && crc.value == header.crc)
    }

    private fun readAt(offset: Long, count: Int, limit: Long): ByteArray {
        requireMtz(offset >= 0L && offset + count <= limit)
        input.seek(offset)
        return ByteArray(count).also(input::readFully)
    }

    private data class Directory(val start: Long, val end: Long, val count: Int)

    private data class CentralEntry(
        val header: EntryHeader,
        val name: ByteArray,
        val path: ArchivePath,
        val localOffset: Long,
    )

    private class EntryHeader(bytes: ByteArray, offset: Int) {
        val version = bytes.u16(offset)
        val flags = bytes.u16(offset + 2)
        val method = bytes.u16(offset + 4)
        val timestamp = bytes.u32(offset + 6)
        val crc = bytes.u32(offset + 10)
        val compressedSize = bytes.u32(offset + 14)
        val size = bytes.u32(offset + 18)

        init {
            val allowedFlags = UTF8 or DATA_DESCRIPTOR or if (method == DEFLATED) 0x0006 else 0
            requireMtz(
                version in 10..20 && (method == STORED || method == DEFLATED) &&
                    flags and allowedFlags.inv() == 0 && compressedSize != UINT32_MAX && size != UINT32_MAX,
                MtzParseError.UNSUPPORTED_ARCHIVE,
            )
            requireMtz(size <= MAX_ENTRY_BYTES, MtzParseError.LIMIT_EXCEEDED)
            requireMtz(method != STORED || size == compressedSize)
            checkRatio(size, compressedSize)
        }

        fun matches(bytes: ByteArray, offset: Int): Boolean =
            bytes.u32(offset) == crc && bytes.u32(offset + 4) == compressedSize && bytes.u32(offset + 8) == size
    }
}

private fun checkRatio(size: Long, compressedSize: Long) {
    requireMtz(!exceedsMtzCompressionRatio(size, compressedSize), MtzParseError.LIMIT_EXCEEDED)
}

internal fun exceedsMtzCompressionRatio(size: Long, compressedSize: Long) =
    size > maxOf(compressedSize, RATIO_MIN_COMPRESSED_BYTES) * MAX_RATIO

private fun validateAttributes(attributes: Long, directory: Boolean) {
    val unixType = (attributes ushr 16).toInt() and 0xF000
    val dosDirectory = attributes and 0x10L != 0L
    requireMtz(attributes and 0x408L == 0L && (!dosDirectory || directory), MtzParseError.UNSAFE_ENTRY)
    requireMtz(
        unixType == 0 || (unixType == 0x4000 && directory) || (unixType == 0x8000 && !directory),
        MtzParseError.UNSAFE_ENTRY,
    )
}

private fun validateExtras(extra: ByteArray, central: Boolean) {
    val seen = mutableSetOf<Int>()
    var offset = 0
    while (offset < extra.size) {
        requireMtz(offset + 4 <= extra.size)
        val type = extra.u16(offset)
        val length = extra.u16(offset + 2)
        val data = offset + 4
        offset = data + length
        requireMtz(offset <= extra.size && seen.add(type))
        when (type) {
            0x5455 -> { // Extended timestamp
                requireMtz(length >= 1)
                val flags = extra[data].toInt() and 0xFF
                requireMtz(flags and 7 == flags)
                val timestamps = if (central) flags and 1 else flags
                requireMtz(length == 1 + 4 * Integer.bitCount(timestamps))
            }
            0x7875 -> { // Info-ZIP Unix UID/GID, with no link field.
                requireMtz(length >= 5 && extra[data].toInt() == 1)
                val uidBytes = extra[data + 1].toInt() and 0xFF
                val gidSizeAt = data + 2 + uidBytes
                requireMtz(uidBytes in 1..8 && gidSizeAt < offset)
                val gidBytes = extra[gidSizeAt].toInt() and 0xFF
                requireMtz(gidBytes in 1..8 && gidSizeAt + 1 + gidBytes == offset)
            }
            0x000A -> { // Canonical NTFS timestamp record.
                requireMtz(length == 32)
                requireMtz(extra.u32(data) == 0L && extra.u16(data + 4) == 1 && extra.u16(data + 6) == 24)
            }
            else -> throw MtzParseException(MtzParseError.UNSUPPORTED_ARCHIVE)
        }
    }
}

private data class ArchivePath(val name: String, val isDirectory: Boolean, val isMetadata: Boolean) {
    val resourceType: MtzResourceType
        get() {
            if (isMetadata) return MtzResourceType.METADATA
            if (name.startsWith("fonts/")) return MtzResourceType.FONT
            return when (name.substringBefore('/')) {
                "icons" -> MtzResourceType.ICONS
                "lockscreen" -> MtzResourceType.LOCKSCREEN
                "wallpaper", "miwallpaper" -> MtzResourceType.WALLPAPER
                "framework-res", "framework-miui-res" -> MtzResourceType.FRAMEWORK
                "systemui", "com.android.systemui" -> MtzResourceType.SYSTEM_UI
                "com.miui.home" -> MtzResourceType.LAUNCHER
                else -> MtzResourceType.UNKNOWN
            }
        }
}

private class ArchivePaths {
    private class PathNode(val spelling: String, val isDirectory: Boolean, var explicit: Boolean) {
        val children: MutableMap<String, PathNode> by lazy(LazyThreadSafetyMode.NONE) { mutableMapOf() }
    }

    private val root = PathNode("", isDirectory = true, explicit = false)

    fun register(name: String): ArchivePath {
        val isDirectory = name.endsWith('/')
        val segments = name.removeSuffix("/").split('/')
        requireMtz(segments.size <= MAX_PATH_DEPTH, MtzParseError.UNSAFE_ENTRY)
        var parent = root
        var isMetadata = false
        for ((index, segment) in segments.withIndex()) {
            val normalized = Normalizer.normalize(segment, Normalizer.Form.NFKC)
            val canonical = normalized.uppercase(Locale.ROOT).lowercase(Locale.ROOT)
            checkSegment(segment)
            checkSegment(canonical)
            val explicit = index == segments.lastIndex
            val directory = !explicit || isDirectory
            val node = parent.children.getOrPut(canonical) { PathNode(segment, directory, explicit = false) }
            requireMtz(
                node.spelling == segment && node.isDirectory == directory && (!node.explicit || !explicit),
                MtzParseError.UNSAFE_ENTRY,
            )
            if (explicit) node.explicit = true
            if (index == 0 && !directory) isMetadata = canonical == METADATA_NAME
            parent = node
        }
        return ArchivePath(name, isDirectory, isMetadata)
    }

    private fun checkSegment(segment: String) {
        requireMtz(
            segment.isNotBlank() && !segment.endsWith('.') && !segment.endsWith(' ') &&
                segment.none { it.isISOControl() || it in "/\\:<>\"|?*" || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' },
            MtzParseError.UNSAFE_ENTRY,
        )
        val stem = segment.substringBefore('.').trimEnd(' ').uppercase(Locale.ROOT)
        requireMtz(
            stem !in DOS_DEVICE_NAMES && !(stem.length == 4 && stem.last() in '1'..'9' &&
                (stem.startsWith("COM") || stem.startsWith("LPT"))),
            MtzParseError.UNSAFE_ENTRY,
        )
    }

    private companion object {
        val DOS_DEVICE_NAMES = setOf("CON", "PRN", "AUX", "NUL", "CONIN$", "CONOUT$")
    }
}

private fun ByteArray.u16(at: Int): Int = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)

private fun ByteArray.u32(at: Int): Long = u16(at).toLong() or (u16(at + 2).toLong() shl 16)
