package dev.hyperlock.core.mtz

import java.io.StringReader
import javax.xml.parsers.ParserConfigurationException
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.SAXParseException
import org.xml.sax.helpers.DefaultHandler

private const val MAX_DEPTH = 32
private const val MAX_FIELD_CHARS = 4096

internal object MtzMetadataReader {
    data class Metadata(val title: String?, val author: String?, val version: String?)

    fun read(bytes: ByteArray): Metadata {
        checkImportCancellation()
        // A SAX backend may lack a portable DTD-disabled feature on Android. A strict UTF-8
        // character stream lets us reject the XML DOCTYPE token before handing it to any backend.
        val xml = decodeMtzUtf8(bytes, MtzParseError.INVALID_METADATA).removePrefix("\uFEFF")
        requireMtz("<!DOCTYPE" !in xml, MtzParseError.INVALID_METADATA)
        val fields = Fields()
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = true
            isValidating = false
        }
        try {
            val reader = factory.newSAXParser().xmlReader
            reader.contentHandler = fields
            reader.errorHandler = fields
            reader.entityResolver = fields
            reader.parse(InputSource(InterruptibleReader(xml)))
        } catch (_: SAXException) {
            checkImportCancellation()
            throw MtzParseException(MtzParseError.INVALID_METADATA)
        } catch (_: ParserConfigurationException) {
            throw MtzParseException(MtzParseError.INVALID_METADATA)
        }
        return Metadata(fields.values["title"], fields.values["author"], fields.values["version"])
    }

    private class InterruptibleReader(xml: String) : StringReader(xml) {
        override fun read(): Int {
            checkImportCancellation()
            return super.read()
        }

        override fun read(buffer: CharArray, offset: Int, length: Int): Int {
            checkImportCancellation()
            return super.read(buffer, offset, length)
        }
    }

    private class Fields : DefaultHandler() {
        val values = mutableMapOf<String, String?>()
        private val text = StringBuilder()
        private var depth = 0
        private var field: String? = null

        override fun resolveEntity(publicId: String?, systemId: String?): InputSource = throw SAXException()

        override fun error(error: SAXParseException): Unit = throw error

        override fun fatalError(error: SAXParseException): Unit = throw error

        override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
            checkImportCancellation()
            depth++
            if (depth > MAX_DEPTH || field != null) throw SAXException()
            if (depth == 1 && (uri.isNotEmpty() || localName !in ALLOWED_ROOTS)) throw SAXException()
            if (depth == 2 && uri.isEmpty() && localName in ALLOWED_FIELDS) {
                if (values.containsKey(localName)) throw SAXException()
                field = localName
                text.clear()
            }
        }

        override fun characters(chars: CharArray, start: Int, length: Int) {
            if (field != null) {
                if (text.length + length > MAX_FIELD_CHARS) throw SAXException()
                text.append(chars, start, length)
            }
        }

        override fun endElement(uri: String, localName: String, qName: String) {
            checkImportCancellation()
            if (depth == 2) {
                field?.let { values[it] = text.toString().trim().ifEmpty { null } }
                field = null
            }
            depth--
        }

        private companion object {
            val ALLOWED_ROOTS = setOf("MIUI-Theme", "theme")
            val ALLOWED_FIELDS = setOf("title", "author", "version")
        }
    }
}
