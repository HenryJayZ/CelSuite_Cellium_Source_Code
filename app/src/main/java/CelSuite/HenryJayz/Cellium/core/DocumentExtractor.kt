package CelSuite.HenryJayz.Cellium.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/**
 * Unified Document, Archive, .nomedia & Full-HD Image Compression helper for Cel.Cellium:
 * - Detects archives (.7z, .zip, .rar, .tar, .gz, etc.) for Agent Mode prompt gating
 * - Extracts structured text from Microsoft Office (.docx, .xlsx, .pptx, .doc, .xls, .ppt, .mdb, .accdb),
 *   OpenDocument (.odt, .ods, .odp), .rtf, .pdf, and all plain-text / source-code files
 * - Supplies native MIME + Base64 bytes for Gemini/OpenAI native file-capable endpoints
 * - Compresses images to Full HD (max side 1920px, JPEG 90%) cleanly off the UI thread
 * - Ensures .nomedia exists in private/project image folders
 */
object DocumentExtractor {

    private val ARCHIVE_EXTENSIONS = setOf(
        "7z", "zip", "rar", "tar", "gz", "tgz", "bz2", "xz", "lzma", "zst", "cab",
    )

    private val OOXML_EXTENSIONS = setOf("docx", "xlsx", "pptx", "docm", "xlsm", "pptm")
    private val ODF_EXTENSIONS = setOf("odt", "ods", "odp")
    private val LEGACY_OFFICE_EXTENSIONS = setOf("doc", "xls", "ppt", "mdb", "accdb")

    private const val MAX_RAW_UPLOAD_BYTES = 8 * 1024 * 1024 // 8 MB native upload cap
    private const val MAX_EXTRACTED_CHARS = 32_000

    data class ExtractedDocument(
        val fileName: String,
        val extension: String,
        val mimeType: String,
        val extractedText: String,
        val rawBase64: String = "",
        val supportsNativeInlineData: Boolean = false,
        val isArchive: Boolean = false,
        val savedLocalPath: String = "",
    )

    fun isArchiveExtension(ext: String): Boolean =
        ext.lowercase(Locale.US).trimStart('.') in ARCHIVE_EXTENSIONS

    fun ensureNomedia(dir: File): File {
        if (!dir.exists()) runCatching { dir.mkdirs() }
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) {
            runCatching { nomedia.createNewFile() }
        }
        return dir
    }

    fun resolveDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = c.getString(idx).orEmpty().trim()
                        if (name.isNotBlank()) return name
                    }
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "document.txt" } ?: "document.txt"
    }

    fun inspectAndExtract(
        context: Context,
        uri: Uri,
        workspaceDir: File? = null,
    ): ExtractedDocument {
        val name = resolveDisplayName(context, uri)
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        val mime = context.contentResolver.getType(uri)?.takeIf { it.isNotBlank() }
            ?: guessMimeType(ext)

        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16_384)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > 20 * 1024 * 1024) break
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } ?: ByteArray(0)

        val savedPath = if (bytes.isNotEmpty()) {
            runCatching {
                val targetDir = workspaceDir?.let { File(it, "files") }
                    ?: (context.getExternalFilesDir("attachments_files") ?: File(context.filesDir, "attachments_files"))
                if (!targetDir.exists()) targetDir.mkdirs()
                val safeName = name.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_")
                val dest = File(targetDir, "${System.currentTimeMillis()}_$safeName")
                FileOutputStream(dest).use { it.write(bytes) }
                dest.absolutePath
            }.getOrDefault("")
        } else ""

        if (isArchiveExtension(ext)) {
            val listing = if (ext == "zip") listZipEntriesSummary(bytes) else ""
            val summaryText = buildString {
                append("[Archive File: $name (${formatBytes(bytes.size.toLong())})]\n")
                if (savedPath.isNotBlank()) append("Saved Path: $savedPath\n")
                if (listing.isNotBlank()) {
                    append("\nArchive Contents:\n$listing")
                } else {
                    append("Archive format .$ext detected. Inspect or extract inside Agent Mode with shell tools (`7z`, `unzip`, `tar`).")
                }
            }
            return ExtractedDocument(
                fileName = name,
                extension = ext,
                mimeType = mime,
                extractedText = summaryText,
                isArchive = true,
                savedLocalPath = savedPath,
            )
        }

        val extracted = when {
            ext in OOXML_EXTENSIONS -> extractOoxmlText(bytes, ext, name)
            ext in ODF_EXTENSIONS -> extractOdfText(bytes, name)
            ext == "rtf" -> extractRtfText(bytes)
            ext in LEGACY_OFFICE_EXTENSIONS -> extractLegacyOfficeStrings(bytes, name, ext)
            ext == "pdf" -> extractPdfReadableText(bytes, name)
            else -> decodeUtf8OrFallback(bytes)
        }.take(MAX_EXTRACTED_CHARS).trim()

        val canSendNativeInline = bytes.isNotEmpty() &&
            bytes.size <= MAX_RAW_UPLOAD_BYTES &&
            (ext == "pdf" || mime == "application/pdf" || mime.startsWith("text/"))

        val rawB64 = if (canSendNativeInline) {
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        } else ""

        val finalText = extracted.ifBlank {
            "[Attached Document: $name (${formatBytes(bytes.size.toLong())}) — saved at $savedPath]"
        }

        return ExtractedDocument(
            fileName = name,
            extension = ext,
            mimeType = mime,
            extractedText = finalText,
            rawBase64 = rawB64,
            supportsNativeInlineData = canSendNativeInline,
            isArchive = false,
            savedLocalPath = savedPath,
        )
    }

    /**
     * Scales any image cleanly to Full HD (max dimension 1920px, never upscaling tiny images)
     * and encodes via JPEG 90% so photos stay sharp while memory & API payloads remain fast.
     */
    fun compressUriToFullHd(context: Context, uri: Uri, maxDim: Int = 1920): Bitmap? = runCatching {
        val decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longest = maxOf(info.size.width, info.size.height)
                if (longest > maxDim) {
                    val scale = maxDim.toFloat() / longest.toFloat()
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1),
                    )
                }
            }
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
        }
        compressBitmapToFullHd(decoded, maxDim)
    }.getOrNull()

    fun compressBitmapToFullHd(source: Bitmap, maxDim: Int = 1920): Bitmap {
        val w = source.width
        val h = source.height
        val longest = maxOf(w, h)
        val scaled = if (longest > maxDim && longest > 0) {
            val scale = maxDim.toFloat() / longest.toFloat()
            val nw = (w * scale).toInt().coerceAtLeast(1)
            val nh = (h * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(source, nw, nh, true)
        } else {
            source
        }
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 90, baos)
        val jpegBytes = baos.toByteArray()
        val redecoded = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
        if (scaled !== source && redecoded != null) {
            scaled.recycle()
        }
        return redecoded ?: scaled
    }

    private fun extractOoxmlText(bytes: ByteArray, ext: String, name: String): String {
        if (bytes.isEmpty()) return ""
        return runCatching {
            val entries = LinkedHashMap<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                var count = 0
                while (entry != null && count < 180) {
                    if (!entry.isDirectory && entry.name.endsWith(".xml", ignoreCase = true)) {
                        entries[entry.name] = zis.readBytes()
                    }
                    zis.closeEntry()
                    count++
                    entry = zis.nextEntry
                }
            }

            when {
                ext.startsWith("doc") -> buildString {
                    appendLine("[Word Document: $name]")
                    val headerKeys = entries.keys.filter { it.startsWith("word/header") }.sorted()
                    val docKeys = listOfNotNull(entries.keys.firstOrNull { it == "word/document.xml" })
                    val footerKeys = entries.keys.filter { it.startsWith("word/footer") }.sorted()
                    val footnoteKeys = entries.keys.filter { it == "word/footnotes.xml" || it == "word/comments.xml" }.sorted()
                    (headerKeys + docKeys + footerKeys + footnoteKeys).forEach { key ->
                        val text = parseXmlPlainText(entries[key]!!, paragraphTagNames = setOf("p", "tr", "br"))
                        if (text.isNotBlank()) appendLine(text)
                    }
                }
                ext.startsWith("xls") -> buildString {
                    appendLine("[Excel Workbook: $name]")
                    val sharedStrings = entries["xl/sharedStrings.xml"]?.let { parseExcelSharedStrings(it) } ?: emptyList()
                    val sheetKeys = entries.keys.filter { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }
                        .sortedBy { it.replace(Regex("[^0-9]"), "").toIntOrNull() ?: 999 }
                    sheetKeys.forEachIndexed { idx, key ->
                        appendLine("\n--- Sheet ${idx + 1} ---")
                        appendLine(parseExcelSheet(entries[key]!!, sharedStrings))
                    }
                }
                ext.startsWith("ppt") -> buildString {
                    appendLine("[PowerPoint Presentation: $name]")
                    val slideKeys = entries.keys.filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
                        .sortedBy { it.replace(Regex("[^0-9]"), "").toIntOrNull() ?: 999 }
                    slideKeys.forEachIndexed { idx, key ->
                        appendLine("\n--- Slide ${idx + 1} ---")
                        val txt = parseXmlPlainText(entries[key]!!, paragraphTagNames = setOf("p", "br"))
                        if (txt.isNotBlank()) appendLine(txt)
                    }
                    val noteKeys = entries.keys.filter { it.startsWith("ppt/notesSlides/notesSlide") && it.endsWith(".xml") }
                        .sortedBy { it.replace(Regex("[^0-9]"), "").toIntOrNull() ?: 999 }
                    noteKeys.forEachIndexed { idx, key ->
                        val txt = parseXmlPlainText(entries[key]!!, paragraphTagNames = setOf("p", "br"))
                        if (txt.isNotBlank()) {
                            appendLine("\n[Notes ${idx + 1}] $txt")
                        }
                    }
                }
                else -> ""
            }.trim()
        }.getOrElse { "" }
    }

    private fun extractOdfText(bytes: ByteArray, name: String): String {
        if (bytes.isEmpty()) return ""
        return runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name == "content.xml") {
                        val contentXml = zis.readBytes()
                        val body = parseXmlPlainText(contentXml, paragraphTagNames = setOf("p", "h", "table-row", "list-item"))
                        return@runCatching "[OpenDocument: $name]\n$body".trim()
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            ""
        }.getOrDefault("")
    }

    private fun parseXmlPlainText(xmlBytes: ByteArray, paragraphTagNames: Set<String>): String {
        val sb = StringBuilder()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.TEXT -> {
                    val t = parser.text.orEmpty()
                    if (t.isNotEmpty()) sb.append(t)
                }
                XmlPullParser.END_TAG -> {
                    val local = parser.name.substringAfter(':').lowercase(Locale.US)
                    if (local in paragraphTagNames) {
                        if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
                    } else if (local == "tc" || local == "table-cell") {
                        sb.append(" | ")
                    } else if (local == "tab") {
                        sb.append('\t')
                    }
                }
            }
            event = parser.next()
        }
        return sb.toString()
            .replace(Regex(" \\| \\n"), "\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun parseExcelSharedStrings(xmlBytes: ByteArray): List<String> {
        val list = ArrayList<String>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        var inSi = false
        val current = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.substringAfter(':').lowercase(Locale.US)
                    if (tag == "si") {
                        inSi = true
                        current.setLength(0)
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inSi) current.append(parser.text.orEmpty())
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.substringAfter(':').lowercase(Locale.US)
                    if (tag == "si") {
                        list.add(current.toString())
                        inSi = false
                    }
                }
            }
            event = parser.next()
        }
        return list
    }

    private fun parseExcelSheet(xmlBytes: ByteArray, sharedStrings: List<String>): String {
        val sb = StringBuilder()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        var currentRow = ArrayList<String>()
        var cellType = ""
        var cellValue = StringBuilder()
        var inValue = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.substringAfter(':').lowercase(Locale.US)
                    when (tag) {
                        "row" -> currentRow = ArrayList()
                        "c" -> {
                            cellType = parser.getAttributeValue(null, "t").orEmpty()
                            cellValue.setLength(0)
                        }
                        "v", "t" -> inValue = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inValue) cellValue.append(parser.text.orEmpty())
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.substringAfter(':').lowercase(Locale.US)
                    when (tag) {
                        "v", "t" -> inValue = false
                        "c" -> {
                            val raw = cellValue.toString().trim()
                            val resolved = if (cellType == "s") {
                                val idx = raw.toIntOrNull()
                                if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else raw
                            } else raw
                            currentRow.add(resolved)
                        }
                        "row" -> {
                            if (currentRow.any { it.isNotBlank() }) {
                                sb.appendLine(currentRow.joinToString(" | "))
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
        return sb.toString().trim()
    }

    private fun extractRtfText(bytes: ByteArray): String {
        val raw = bytes.toString(Charsets.ISO_8859_1)
        var cleaned = raw
            .replace(Regex("""\\par\b"""), "\n")
            .replace(Regex("""\\line\b"""), "\n")
            .replace(Regex("""\\tab\b"""), "\t")
            .replace(Regex("""\\'[0-9a-fA-F]{2}"""), "")
            .replace(Regex("""\\[a-zA-Z]+-?\d*\s?"""), "")
            .replace("{", "")
            .replace("}", "")
        return cleaned.replace(Regex("\n{3,}"), "\n\n").trim()
    }

    private fun extractLegacyOfficeStrings(bytes: ByteArray, name: String, ext: String): String {
        val label = when (ext) {
            "mdb", "accdb" -> "Microsoft Access Database"
            "xls" -> "Legacy Excel Spreadsheet"
            "ppt" -> "Legacy PowerPoint Deck"
            else -> "Legacy Word Document"
        }
        val runs = LinkedHashSet<String>()
        // Scan ASCII printable runs >= 4 chars
        val asciiRun = StringBuilder()
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 32..126 || c == 9 || c == 10 || c == 13) {
                asciiRun.append(c.toChar())
            } else {
                if (asciiRun.length >= 5) {
                    val s = asciiRun.toString().trim()
                    if (s.any { it.isLetterOrDigit() }) runs.add(s)
                }
                asciiRun.setLength(0)
            }
            if (runs.size >= 400) break
        }
        // Scan UTF-16LE runs (used by Word .doc & Jet/Access .mdb/.accdb)
        if (bytes.size >= 4) {
            val u16Run = StringBuilder()
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            while (bb.remaining() >= 2 && runs.size < 650) {
                val ch = bb.short.toInt() and 0xFFFF
                if (ch in 32..126 || ch == 10 || ch == 13) {
                    u16Run.append(ch.toChar())
                } else {
                    if (u16Run.length >= 5) {
                        val s = u16Run.toString().trim()
                        if (s.any { it.isLetter() }) runs.add(s)
                    }
                    u16Run.setLength(0)
                }
            }
        }
        return buildString {
            appendLine("[$label: $name (${formatBytes(bytes.size.toLong())})]")
            if (runs.isNotEmpty()) {
                appendLine("Extracted readable fields & strings:")
                runs.forEach { appendLine(it) }
            }
        }.trim()
    }

    private fun extractPdfReadableText(bytes: ByteArray, name: String): String {
        val raw = bytes.toString(Charsets.ISO_8859_1)
        val pieces = ArrayList<String>()
        val parenRegex = Regex("""\(([^()\\]{2,200})\)""")
        parenRegex.findAll(raw).forEach { m ->
            val candidate = m.groupValues[1].trim()
            if (candidate.count { it.isLetterOrDigit() || it == ' ' } > candidate.length * 0.6) {
                pieces.add(candidate)
            }
        }
        return buildString {
            appendLine("[PDF Document: $name (${formatBytes(bytes.size.toLong())})]")
            if (pieces.isNotEmpty()) {
                appendLine(pieces.joinToString(" "))
            } else {
                appendLine("Binary/scanned PDF attached cleanly for native multimodal reading.")
            }
        }.trim()
    }

    private fun decodeUtf8OrFallback(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val sample = bytes.copyOf(minOf(bytes.size, 256_000))
        return sample.toString(Charsets.UTF_8)
    }

    private fun listZipEntriesSummary(bytes: ByteArray): String = runCatching {
        val names = ArrayList<String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null && names.size < 120) {
                names.add(if (entry.isDirectory) "${entry.name}" else "${entry.name} (${formatBytes(entry.size.coerceAtLeast(0L))})")
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        names.joinToString("\n")
    }.getOrDefault("")

    private fun guessMimeType(ext: String): String = when (ext) {
        "pdf" -> "application/pdf"
        "txt", "log", "py", "kt", "java", "js", "ts", "tsx", "jsx", "c", "cpp", "h", "rs", "go", "sh", "yaml", "yml" -> "text/plain"
        "md", "markdown" -> "text/markdown"
        "csv" -> "text/csv"
        "json" -> "application/json"
        "html", "htm" -> "text/html"
        "xml" -> "text/xml"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "doc" -> "application/msword"
        "xls" -> "application/vnd.ms-excel"
        "ppt" -> "application/vnd.ms-powerpoint"
        "mdb", "accdb" -> "application/x-msaccess"
        "7z" -> "application/x-7z-compressed"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }

    fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }
}
