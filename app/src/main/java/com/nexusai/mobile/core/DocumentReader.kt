package com.nexusai.mobile.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.Inflater
import java.util.zip.ZipInputStream

/**
 * Dependency-free on-device document text reader for Chat assignments & exam prep.
 * Supports: TXT, MD, CSV, RTF, source code files, DOCX, PPTX, and standard text PDFs.
 */
object DocumentReader {
    private const val MAX_CHARS = 14_000
    private const val MAX_BYTES = 20L * 1024L * 1024L

    private val CODE_EXTS = setOf(
        ".py", ".js", ".mjs", ".cjs", ".ts", ".jsx", ".tsx", ".java", ".kt", ".c", ".cpp",
        ".h", ".hpp", ".cs", ".go", ".rs", ".php", ".rb", ".swift", ".html", ".htm", ".css",
        ".scss", ".sql", ".json", ".xml", ".yaml", ".yml", ".sh", ".ps1", ".bat", ".ini", ".log"
    )
    private val IMAGE_EXTS = setOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".bmp")

    data class ReadResult(
        val name: String,
        val sizeBytes: Long,
        val label: String,
        val text: String?,
        val error: String?
    )

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1_048_576L -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
        bytes >= 1024L -> "${bytes / 1024L} KB"
        else -> "$bytes B"
    }

    private fun labelFor(ext: String): String = when (ext) {
        ".pdf" -> "PDF"
        ".docx", ".doc" -> "DOCX"
        ".pptx", ".ppt" -> "PPTX"
        ".xlsx", ".xls", ".csv" -> "SHEET"
        in CODE_EXTS -> "CODE"
        in IMAGE_EXTS -> "IMAGE"
        else -> ext.removePrefix(".").uppercase(Locale.US).ifBlank { "FILE" }
    }

    fun read(context: Context, uri: Uri): ReadResult {
        var name = "document"
        var size = 0L
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                if (nIdx >= 0 && !c.isNull(nIdx)) name = c.getString(nIdx)
                if (sIdx >= 0 && !c.isNull(sIdx)) size = c.getLong(sIdx)
            }
        }
        val dot = name.lastIndexOf('.')
        val ext = if (dot >= 0) name.substring(dot).lowercase(Locale.US) else ""
        val label = labelFor(ext)

        if (size > MAX_BYTES) {
            return ReadResult(name, size, label, null, "File is larger than 20 MB. Please attach a smaller document.")
        }
        if (ext in IMAGE_EXTS) {
            return ReadResult(name, size, label, null, "Image selected. Scanned image OCR is supported in Windows Nexus AI — attach a PDF, DOCX, PPTX, TXT, or code file here.")
        }

        return try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_BYTES) throw IllegalStateException("File is larger than 20 MB.")
                    out.write(buf, 0, n)
                }
                if (size <= 0L) size = total
                out.toByteArray()
            } ?: return ReadResult(name, size, label, null, "Could not open file.")

            val text = when {
                ext == ".docx" -> extractDocx(bytes)
                ext == ".pptx" -> extractPptx(bytes)
                ext == ".pdf" -> extractPdfText(bytes)
                ext == ".rtf" -> bytes.toString(Charsets.UTF_8)
                    .replace(Regex("\\\\[a-z]+\\d*\\s?|[{}]"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                ext in CODE_EXTS || ext in setOf(".txt", ".md", ".csv", "") ->
                    bytes.toString(Charsets.UTF_8).trim()
                else -> {
                    val probe = bytes.toString(Charsets.UTF_8)
                    val printable = probe.count { it == '\n' || it == '\r' || it == '\t' || it.code in 32..126 }
                    if (probe.isNotEmpty() && printable.toFloat() / probe.length > 0.85f) probe.trim()
                    else return ReadResult(
                        name, size, label, null,
                        "Unsupported binary format ($label). Supported text extraction: PDF, DOCX, PPTX, TXT, MD, CSV, RTF & code files."
                    )
                }
            }

            if (text.isBlank()) {
                val hint = if (ext == ".pdf") {
                    "This PDF appears scanned or uses an unsupported font encoding. Try Windows Nexus AI OCR or share the text/DOCX."
                } else {
                    "No readable text found inside $name."
                }
                ReadResult(name, size, label, null, hint)
            } else {
                ReadResult(name, size, label, text.take(MAX_CHARS), null)
            }
        } catch (e: Exception) {
            ReadResult(name, size, label, null, e.message ?: "Could not read $name.")
        }
    }

    private fun extractDocx(bytes: ByteArray): String {
        val sb = StringBuilder()
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == "word/document.xml") {
                    val xmlBytes = zip.readBytes()
                    parseXmlText(xmlBytes, breakOnTag = "p", out = sb)
                    break
                }
            }
        }
        return sb.toString().trim()
    }

    private fun extractPptx(bytes: ByteArray): String {
        val slideRegex = Regex("^ppt/slides/slide(\\d+)\\.xml$")
        val slides = mutableListOf<Pair<Int, String>>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val m = slideRegex.matchEntire(entry.name) ?: continue
                val num = m.groupValues[1].toIntOrNull() ?: continue
                val sb = StringBuilder()
                parseXmlText(zip.readBytes(), breakOnTag = "p", out = sb)
                val t = sb.toString().trim()
                if (t.isNotEmpty()) slides.add(num to t)
            }
        }
        return slides.sortedBy { it.first }
            .joinToString("\n\n") { (num, t) -> "[Slide $num]\n$t" }
            .take(MAX_CHARS)
            .trim()
    }

    private fun parseXmlText(xmlBytes: ByteArray, breakOnTag: String, out: StringBuilder) {
        val parser = Xml.newPullParser()
        parser.setInput(xmlBytes.inputStream(), "UTF-8")
        var inText = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && out.length < MAX_CHARS) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val local = parser.name?.substringAfter(':') ?: ""
                    if (local == "t") inText = true
                    else if (local == "tab") out.append(' ')
                }
                XmlPullParser.TEXT -> if (inText) out.append(parser.text ?: "")
                XmlPullParser.END_TAG -> {
                    val local = parser.name?.substringAfter(':') ?: ""
                    if (local == "t") inText = false
                    else if (local == breakOnTag && out.isNotEmpty() && out.last() != '\n') out.append('\n')
                }
            }
            event = parser.next()
        }
    }

    /**
     * Lightweight pure-Kotlin PDF text extractor for standard FlateDecode & uncompressed text streams.
     */
    private fun extractPdfText(bytes: ByteArray): String {
        val latin = String(bytes, Charset.forName("ISO-8859-1"))
        val sb = StringBuilder()
        var pos = 0
        while (pos < latin.length && sb.length < MAX_CHARS) {
            val sStart = latin.indexOf("stream", pos)
            if (sStart < 0) break
            var dataStart = sStart + 6
            if (dataStart < latin.length && latin[dataStart] == '\r') dataStart++
            if (dataStart < latin.length && latin[dataStart] == '\n') dataStart++
            val sEnd = latin.indexOf("endstream", dataStart)
            if (sEnd < 0) break
            val headerStart = (sStart - 256).coerceAtLeast(0)
            val header = latin.substring(headerStart, sStart)
            val rawSlice = bytes.copyOfRange(dataStart, sEnd.coerceAtMost(bytes.size))
            val decoded = if (header.contains("/FlateDecode")) {
                inflateQuiet(rawSlice)
            } else {
                rawSlice
            }
            if (decoded != null) {
                val chunk = String(decoded, Charset.forName("ISO-8859-1"))
                if (chunk.contains("BT") && (chunk.contains("Tj") || chunk.contains("TJ"))) {
                    appendPdfStrings(chunk, sb)
                }
            }
            pos = sEnd + 9
        }
        return sb.toString()
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
            .take(MAX_CHARS)
    }

    private fun inflateQuiet(input: ByteArray): ByteArray? = try {
        val inflater = Inflater()
        inflater.setInput(input)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var guard = 0
        while (!inflater.finished() && guard++ < 400 && out.size() < 512_000) {
            val count = inflater.inflate(buf)
            if (count == 0) break
            out.write(buf, 0, count)
        }
        inflater.end()
        if (out.size() > 0) out.toByteArray() else null
    } catch (_: Exception) {
        null
    }

    private fun appendPdfStrings(stream: String, out: StringBuilder) {
        var i = 0
        while (i < stream.length && out.length < MAX_CHARS) {
            val ch = stream[i]
            if (ch == '(') {
                i++
                val part = StringBuilder()
                var depth = 1
                while (i < stream.length && depth > 0) {
                    val c = stream[i++]
                    if (c == '\\' && i < stream.length) {
                        when (val esc = stream[i++]) {
                            'n' -> part.append('\n')
                            'r' -> part.append(' ')
                            't' -> part.append('\t')
                            else -> part.append(esc)
                        }
                    } else if (c == '(') {
                        depth++
                        part.append(c)
                    } else if (c == ')') {
                        depth--
                        if (depth > 0) part.append(c)
                    } else {
                        part.append(c)
                    }
                }
                val clean = part.toString().filter { it == '\n' || it == '\t' || it.code in 32..126 }
                if (clean.isNotBlank()) {
                    out.append(clean).append(' ')
                }
            } else if (ch == 'T' && i + 1 < stream.length && stream[i + 1] == 'd') {
                if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
                i += 2
            } else {
                i++
            }
        }
    }
}
