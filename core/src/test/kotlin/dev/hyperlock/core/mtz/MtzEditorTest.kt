package dev.hyperlock.core.mtz

import java.io.File
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MtzEditorTest {
    @get:Rule val temp = TemporaryFolder()
    private val preview = "preview/cover.png"
    private val png = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a0x0AAAAASUVORK5CYII=",
    )

    @Test fun replacesOnePreviewAndPreservesAllOtherPayloadsAndSource() {
        val source = createTheme()
        val original = source.readBytes()
        val target = output()
        val result = MtzEditor.replacePng(source, target, preview, png)
        assertEquals("Example", result.title)
        ZipFile(target).use { edited ->
            assertArrayEquals(png, edited.payload(preview))
            ZipFile(source).use { old ->
                assertEquals(old.entries().toList().map { it.name }, edited.entries().toList().map { it.name })
                for (entry in old.entries().toList().filter { it.name != preview }) {
                    assertArrayEquals(old.payload(entry.name), edited.payload(entry.name))
                }
            }
        }
        assertArrayEquals(original, source.readBytes())
    }

    @Test fun rejectsUnknownMissingNestedNinePatchAndNonPngReplacements() {
        val source = createTheme()
        val target = output()
        for (path in listOf("icons", "preview/missing.png", "preview/nested/item.png", "wallpaper/menu.9.png", "misc/unknown.png")) {
            assertThrows(IllegalArgumentException::class.java) { MtzEditor.replacePng(source, target, path, png) }
            assertFalse(target.exists())
        }
        assertThrows(IllegalArgumentException::class.java) {
            MtzEditor.replacePng(source, target, preview, "text".encodeToByteArray())
        }
        assertFalse(target.exists())
    }

    @Test fun rejectsExistingDestinationAndInvalidSourceWithoutTouchingEither() {
        val source = createTheme()
        val original = source.readBytes()
        assertThrows(java.io.IOException::class.java) { MtzEditor.replacePng(source, source, preview, png) }
        assertArrayEquals(original, source.readBytes())
        val invalid = temp.newFile("invalid.mtz").apply { writeText("not a ZIP") }
        val target = output()
        assertThrows(MtzParseException::class.java) { MtzEditor.replacePng(invalid, target, preview, png) }
        assertFalse(target.exists())
    }

    @Test fun keepsHighlyCompressibleOpaqueEntryFromAValidSource() {
        val source = temp.newFile("less-compressed.mtz")
        val opaque = ByteArray(1024 * 1024)
        ZipOutputStream(source.outputStream()).use { zip ->
            zip.setLevel(Deflater.NO_COMPRESSION)
            zip.putNextEntry(ZipEntry(preview))
            zip.write(png)
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("opaque"))
            zip.write(opaque)
            zip.closeEntry()
        }
        assertEquals(2, MtzParser.parse(source).entries.size)
        val target = output()
        MtzEditor.replacePng(source, target, preview, png)
        ZipFile(target).use { assertArrayEquals(opaque, it.payload("opaque")) }
    }

    private fun output() = File(temp.root, "edited.mtz")

    private fun createTheme() = temp.newFile("original.mtz").also { file ->
        val entries = linkedMapOf(
            "description.xml" to "<MIUI-Theme><title>Example</title></MIUI-Theme>",
            "preview/" to "",
            preview to "old",
            "preview/nested/item.png" to "nested",
            "wallpaper/menu.9.png" to "stretchable",
            "icons" to "opaque component",
            "misc/unknown.png" to "keep me",
        )
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, contents) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(contents.encodeToByteArray())
                zip.closeEntry()
            }
        }
    }

    private fun ZipFile.payload(name: String) = getInputStream(getEntry(name)).use { it.readBytes() }
}
