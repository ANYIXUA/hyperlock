package dev.hyperlock.core.mtz

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class MtzParserTest {
    @Test
    fun acceptsTheObservedLegacyFontMetadataRootAndStillRejectsNamespaces() {
        val legacy = """
            <theme><version>1.0</version><uiVersion>12</uiVersion>
            <title>Legacy sample</title><author>Fixture</author>
            <titles><en>Localized only</en></titles></theme>
        """.trimIndent().toByteArray()
        val theme = parse(zip(Sample("description.xml", legacy), Sample("fonts/sample.ttf", byteArrayOf(1))))
        assertEquals("Legacy sample", theme.title)
        assertEquals("Fixture", theme.author)
        assertEquals("1.0", theme.version)
        assertEquals(MtzResourceType.FONT, theme.entries.single { it.path.endsWith(".ttf") }.resourceType)
        val namespaced = """<theme xmlns="urn:unverified"><title>Wrong scope</title></theme>""".toByteArray()
        assertEquals(
            MtzParseError.INVALID_METADATA,
            assertThrows(MtzParseException::class.java) { parse(zip(Sample("description.xml", namespaced))) }.reason,
        )
    }

    @Test
    fun readsRootMetadataAndIndexesFilesFromAnExtensionlessZip() {
        val metadata = """
            <MIUI-Theme>
                <title>  冬日 &amp; 星光  </title>
                <author><![CDATA[Maker]]></author>
                <version>1.2</version>
            </MIUI-Theme>
        """.trimIndent().toByteArray()

        val result = parse(
            zip(
                Sample("preview/", byteArrayOf(), stored = true),
                Sample("preview/thumb.png", byteArrayOf(1, 2, 3), stored = true),
                Sample("description.xml", metadata),
            ),
        )

        assertEquals("冬日 & 星光", result.title)
        assertEquals("Maker", result.author)
        assertEquals("1.2", result.version)
        assertEquals(
            listOf(
                MtzEntry("preview/thumb.png", 3),
                MtzEntry("description.xml", metadata.size.toLong(), MtzResourceType.METADATA),
            ),
            result.entries,
        )
    }

    @Test
    fun nestedThemeArchiveIsAnOpaqueFile() {
        val innerZip = zip(Sample("../inside", byteArrayOf(7)))

        val result = parse(zip(Sample("lockscreen", innerZip)))

        assertEquals(listOf(MtzEntry("lockscreen", innerZip.size.toLong(), MtzResourceType.LOCKSCREEN)), result.entries)
        assertNull(result.title)
    }

    @Test
    fun labelsKnownRootModulesInPackedAndDirectoryForm() {
        val expected = listOf(
            "icons" to MtzResourceType.ICONS,
            "lockscreen/advance/manifest.xml" to MtzResourceType.LOCKSCREEN,
            "miwallpaper/manifest.xml" to MtzResourceType.WALLPAPER,
            "wallpaper/default_wallpaper.jpg" to MtzResourceType.WALLPAPER,
            "framework-res" to MtzResourceType.FRAMEWORK,
            "framework-miui-res" to MtzResourceType.FRAMEWORK,
            "systemui/res/drawable-xxhdpi/status.png" to MtzResourceType.SYSTEM_UI,
            "com.android.systemui" to MtzResourceType.SYSTEM_UI,
            "com.miui.home" to MtzResourceType.LAUNCHER,
        )
        val files = expected.map { (path, _) -> Sample(path, byteArrayOf(7)) }

        val result = parse(zip(*files.toTypedArray()))

        assertEquals(expected.map { (path, type) -> MtzEntry(path, 1, type) }, result.entries)
    }

    @Test
    fun leavesUnrecognizedNamesAndNestedLookalikesUnknown() {
        val paths = listOf(
            "preview/icon.png", "other/icons", "other/description.xml", "Icons", "icons.zip",
            "lockscreen-old/file.xml", "wallpaper.jpg", "assets/font.ttf", "com.android.settings", "fonts",
        )
        val files = paths.map { Sample(it, byteArrayOf(7)) }

        val result = parse(zip(*files.toTypedArray()))

        assertEquals(paths.map { MtzEntry(it, 1, MtzResourceType.UNKNOWN) }, result.entries)
    }

    @Test
    fun labelsFilesInTheRootFontsDirectory() {
        val result = parse(zip(Sample("fonts/Roboto-Regular.ttf", byteArrayOf(7))))

        assertEquals(listOf(MtzEntry("fonts/Roboto-Regular.ttf", 1, MtzResourceType.FONT)), result.entries)
    }

    @Test
    fun labelsTheRootMetadataFileRecognizedByTheParser() {
        val metadata = "<MIUI-Theme><title>Sample</title></MIUI-Theme>".toByteArray()

        val result = parse(zip(Sample("Description.XML", metadata)))

        assertEquals("Sample", result.title)
        assertEquals(MtzResourceType.METADATA, result.entries.single().resourceType)
    }

    @Test
    fun rejectsTraversalAbsoluteAndAmbiguousWindowsPaths() {
        val unsafePaths = listOf(
            "../file", "images/../file", "/inside", "C:inside", "images\\file",
            "images//file", "images/./file", "image\u0000.png", "images/name. ",
            "COM1.png", "images/name:stream",
        )
        for (path in unsafePaths) {
            rejected(MtzParseError.UNSAFE_ENTRY, zip(Sample(path, byteArrayOf(1))))
        }
    }

    @Test
    fun rejectsDuplicateCaseNormalizationAndParentConflicts() {
        val collisions = listOf(
            "sameA" to "sameB",
            "Preview.png" to "preview.png",
            "Caf\u00e9.png" to "Cafe\u0301.png",
            "asset" to "asset/icon.png",
            "asset/name.png" to "Asset/icon.png",
        )
        for ((first, second) in collisions) {
            val bytes = zip(Sample(first, byteArrayOf(1)), Sample(second, byteArrayOf(2)))
            if (first == "sameA") {
                bytes[bytes.central(1) + 46 + 4] = 'A'.code.toByte()
                bytes[bytes.local(1) + 30 + 4] = 'A'.code.toByte()
            }
            rejected(MtzParseError.UNSAFE_ENTRY, bytes)
        }
    }

    @Test
    fun rejectsUnixLinksSpecialFilesAndWindowsReparsePoints() {
        val unsupportedAttributes = listOf(0xA1FF0000, 0x21B60000, 0x00000400)
        for (attributes in unsupportedAttributes) {
            val bytes = zip(Sample("item", "target".toByteArray(), stored = true))
            bytes.littleEndian().putShort(bytes.central() + 4, 0x0314)
            bytes.littleEndian().putInt(bytes.central() + 38, attributes.toInt())
            rejected(MtzParseError.UNSAFE_ENTRY, bytes)
        }
    }

    @Test
    fun rejectsLocalAndCentralHeaderDisagreements() {
        val nameMismatch = zip(Sample("asset.txt", byteArrayOf(1)))
        nameMismatch[nameMismatch.local() + 30] = 'x'.code.toByte()
        rejected(MtzParseError.INVALID_ARCHIVE, nameMismatch)

        val sizeMismatch = zip(Sample("asset.txt", byteArrayOf(1), stored = true))
        sizeMismatch.littleEndian().putInt(sizeMismatch.local() + 22, 2)
        rejected(MtzParseError.INVALID_ARCHIVE, sizeMismatch)

        val descriptorMismatch = zip(Sample("asset.txt", byteArrayOf(1)))
        descriptorMismatch.littleEndian().putInt(descriptorMismatch.central() - 4, 2)
        rejected(MtzParseError.INVALID_ARCHIVE, descriptorMismatch)
    }

    @Test
    fun rejectsCorruptionEvenOnAnUnopenedAssetAndTruncatedZip() {
        val bytes = zip(Sample("asset.txt", byteArrayOf(1), stored = true))
        rejected(MtzParseError.INVALID_ARCHIVE, bytes.copyOf(bytes.size - 1))

        bytes[bytes.central() - 1] = 2
        rejected(MtzParseError.INVALID_ARCHIVE, bytes)
    }

    @Test
    fun rejectsEncryptionUnsupportedCompressionZip64AndMultipleDisks() {
        val forbiddenHeaders = listOf<(ByteArray) -> Unit>(
            { bytes ->
                bytes.littleEndian().putShort(bytes.central() + 8, 1)
                bytes.littleEndian().putShort(bytes.local() + 6, 1)
            },
            { bytes ->
                bytes.littleEndian().putShort(bytes.central() + 10, 99)
                bytes.littleEndian().putShort(bytes.local() + 8, 99)
            },
            { bytes -> bytes.littleEndian().putInt(bytes.size - 6, -1) },
            { bytes -> bytes.littleEndian().putShort(bytes.size - 18, 1) },
        )
        for (mutate in forbiddenHeaders) {
            val bytes = zip(Sample("asset.txt", byteArrayOf(1), stored = true))
            mutate(bytes)
            rejected(MtzParseError.UNSUPPORTED_ARCHIVE, bytes)
        }
    }

    @Test
    fun rejectsHighCompressionRatioAndTooManyEntries() {
        rejected(MtzParseError.LIMIT_EXCEEDED, zip(Sample("zeros.bin", ByteArray(1024 * 1024))))
        val files = Array(2049) { index -> Sample("small-$index", byteArrayOf(), stored = true) }
        rejected(MtzParseError.LIMIT_EXCEEDED, zip(*files))
    }

    @Test
    fun appliesAnIndependentArchiveWideCompressionRatio() {
        val first = Sample("first", ByteArray(160 * 1024))
        val second = Sample("second", ByteArray(160 * 1024))
        assertEquals(1, parse(zip(first)).entries.size)
        assertEquals(1, parse(zip(second)).entries.size)

        rejected(MtzParseError.LIMIT_EXCEEDED, zip(first, second))
    }

    @Test
    fun rejectsBytesAfterRawDeflateEvenWhenHeadersAgreeOnTheSize() {
        val original = zip(Sample("asset.txt", byteArrayOf(1)))
        val at = original.central()
        val descriptorAt = at - 16
        val modified = original.copyOf(original.size + 1)
        original.copyInto(modified, descriptorAt + 1, descriptorAt)
        modified[descriptorAt] = 0
        val view = modified.littleEndian()
        val newCentral = at + 1
        val compressedSize = view.getInt(newCentral + 20) + 1
        view.putInt(newCentral + 20, compressedSize)
        view.putInt(descriptorAt + 1 + 8, compressedSize)
        view.putInt(modified.size - 6, newCentral)

        rejected(MtzParseError.INVALID_ARCHIVE, modified)
    }

    @Test
    fun acceptsAnExplicitDirectoryAfterItsChildren() {
        val result = parse(
            zip(
                Sample("images/icon.png", byteArrayOf(1)),
                Sample("images/", byteArrayOf(), stored = true),
                Sample("images/banner.png", byteArrayOf(2)),
            ),
        )

        assertEquals(listOf(MtzEntry("images/icon.png", 1), MtzEntry("images/banner.png", 1)), result.entries)
    }

    @Test
    fun rejectsDoctypeIncludingExternalEntitiesAndDeepMetadata() {
        val external = """
            <!DOCTYPE MIUI-Theme [<!ENTITY secret SYSTEM "file:///no-external-resource">]>
            <MIUI-Theme><title>&secret;</title></MIUI-Theme>
        """.trimIndent()
        rejected(MtzParseError.INVALID_METADATA, zip(Sample("description.xml", external.toByteArray())))

        val deep = "<MIUI-Theme>" + "<x>".repeat(32) + "</x>".repeat(32) + "</MIUI-Theme>"
        rejected(MtzParseError.INVALID_METADATA, zip(Sample("description.xml", deep.toByteArray())))
    }

    @Test
    fun rejectsOversizeMetadataBeforeParsingItsXml() {
        val raw = ByteArray(1024 * 1024 + 1) { 'x'.code.toByte() }

        rejected(MtzParseError.LIMIT_EXCEEDED, zip(Sample("description.xml", raw, stored = true)))
    }

    @Test
    fun stopsAnInterruptedImport() {
        val bytes = zip(Sample("asset.txt", byteArrayOf(1)))
        try {
            Thread.currentThread().interrupt()
            assertThrows(CancellationException::class.java) { parse(bytes) }
        } finally {
            Thread.interrupted()
        }
        assertFalse(Thread.currentThread().isInterrupted)
    }

    private fun parse(bytes: ByteArray): MtzTheme {
        val input = File.createTempFile("mtz-test-", "")
        try {
            input.writeBytes(bytes)
            return MtzParser.parse(input)
        } finally {
            input.delete()
        }
    }

    private fun rejected(reason: MtzParseError, bytes: ByteArray) {
        val error = assertThrows(MtzParseException::class.java) { parse(bytes) }
        assertEquals(reason, error.reason)
    }

    private fun zip(vararg files: Sample): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            for (file in files) {
                val entry = ZipEntry(file.path)
                if (file.stored) {
                    entry.method = ZipEntry.STORED
                    entry.size = file.content.size.toLong()
                    entry.crc = CRC32().apply { update(file.content) }.value
                }
                zip.putNextEntry(entry)
                zip.write(file.content)
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    private fun ByteArray.central(index: Int = 0): Int {
        val view = littleEndian()
        var at = view.getInt(size - 6)
        repeat(index) {
            val nameLength = view.getShort(at + 28).toInt() and 0xFFFF
            val extraLength = view.getShort(at + 30).toInt() and 0xFFFF
            val commentLength = view.getShort(at + 32).toInt() and 0xFFFF
            at += 46 + nameLength + extraLength + commentLength
        }
        return at
    }

    private fun ByteArray.local(index: Int = 0): Int = littleEndian().getInt(central(index) + 42)

    private fun ByteArray.littleEndian(): ByteBuffer = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)

    private data class Sample(val path: String, val content: ByteArray, val stored: Boolean = false)
}
