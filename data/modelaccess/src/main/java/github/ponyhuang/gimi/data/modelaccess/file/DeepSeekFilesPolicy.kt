package github.ponyhuang.gimi.data.modelaccess.file

import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUpload
import java.io.File
import java.io.IOException
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** DeepSeek 文件类型识别、用途校验与后续引用规则。 */
internal object DeepSeekFilesPolicy : VendorFilesPolicy {
    override val supportsContentDownload = false
    override val anthropicBetaHeader = "files-api-2025-04-14"
    override val anthropicCursorParameter = "after_id"

    override fun nextAnthropicCursor(page: String?, hasMore: Boolean, lastId: String?): String? =
        lastId.takeIf { hasMore }

    private const val USER_DATA = "user_data"
    private const val TEXT = "text_recognition"
    private const val LAYOUT = "rich_layout_recognition"
    private const val PDF = "application/pdf"
    private const val DOC = "application/msword"
    private const val PPT = "application/vnd.ms-powerpoint"
    private const val XLS = "application/vnd.ms-excel"
    private const val DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    private const val PPTX = "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    private const val EPUB = "application/epub+zip"
    private const val MOBI = "application/x-mobipocket-ebook"
    private const val BMP = "image/bmp"
    private const val TIFF = "image/tiff"
    private val images = setOf("image/jpeg", "image/png", "image/gif", "image/webp")
    fun supportsDirectImageReference(mimeType: String): Boolean = mimeType in images

    private val recognition = setOf(PDF, DOC, DOCX, PPT, PPTX, BMP, "image/x-ms-bmp", TIFF)
    private val documents = setOf(
        XLS, XLSX, EPUB, MOBI, "application/csv", "application/json", "application/jsonl",
        "application/xml", "application/javascript", "application/typescript",
        "application/yaml", "application/x-yaml", "application/toml",
    )

    private fun isUserData(mime: String): Boolean =
        mime in images || mime in documents || mime.startsWith("text/")

    override suspend fun prepare(
        file: File,
        request: VendorFileUpload,
        protocol: FileProtocol,
    ): PreparedVendorFileUpload? {
        val reported = request.mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
        val mime = reported.takeIf { isUserData(it) || it in recognition }
            ?: withContext(Dispatchers.IO) {
                try {
                    detectMime(file)
                } catch (_: IOException) {
                    null
                }
            }
            ?: return null
        val purpose = request.purposeHint?.takeIf(String::isNotBlank) ?: if (mime in recognition) LAYOUT else USER_DATA
        val allowed = when (purpose) {
            USER_DATA -> isUserData(mime)
            TEXT, LAYOUT -> mime in recognition || mime in images
            else -> false
        }
        if (!allowed) return null
        return PreparedVendorFileUpload(
            mimeType = mime,
            purpose = purpose,
            resolvedMimeType = mime,
            requiresDocumentReference = purpose != USER_DATA || mime !in images,
        )
    }

    private fun detectMime(file: File): String? {
        val header = file.inputStream().use { it.readNBytes(512) }
        val signature = header.toString(Charsets.ISO_8859_1)
        return when {
            signature.startsWith("%PDF-") -> PDF
            signature.startsWith("\u00ff\u00d8\u00ff") -> "image/jpeg"
            signature.startsWith("\u0089PNG\r\n\u001a\n") -> "image/png"
            signature.startsWith("GIF87a") || signature.startsWith("GIF89a") -> "image/gif"
            signature.startsWith("RIFF") && signature.startsWith("WEBP", 8) -> "image/webp"
            signature.startsWith("BM") && header.size >= 14 && header[6] == 0.toByte() &&
                header[7] == 0.toByte() && header[8] == 0.toByte() && header[9] == 0.toByte() -> BMP
            signature.startsWith("II*\u0000") || signature.startsWith("MM\u0000*") -> TIFF
            signature.startsWith("BOOKMOBI", 60) -> MOBI
            signature.startsWith("PK\u0003\u0004") -> detectZip(file)
            signature.startsWith("\u00d0\u00cf\u0011\u00e0\u00a1\u00b1\u001a\u00e1") -> detectOfficeBinary(file)
            isPlainText(file) -> "text/plain"
            else -> null
        }
    }

    private fun detectZip(file: File): String? = ZipFile(file).use { zip ->
        when {
            zip.getEntry("[Content_Types].xml") != null -> when {
                zip.getEntry("word/document.xml") != null -> DOCX
                zip.getEntry("ppt/presentation.xml") != null -> PPTX
                zip.getEntry("xl/workbook.xml") != null -> XLSX
                else -> null
            }
            zip.getEntry("mimetype")?.let { entry ->
                zip.getInputStream(entry).use { it.readNBytes(EPUB.length + 1) }.decodeToString()
            } == EPUB -> EPUB
            else -> null
        }
    }

    private fun detectOfficeBinary(file: File): String? = file.inputStream().buffered().use { input ->
        // 旧版 Office 共用 OLE 文件头，通过对齐的流目录项区分文档格式。
        val entry = ByteArray(128)
        while (input.readNBytes(entry, 0, entry.size) == entry.size) {
            if (entry[66] != 2.toByte()) continue
            when (entry.copyOfRange(0, 64).toString(Charsets.UTF_16LE).substringBefore('\u0000')) {
                "WordDocument" -> return@use DOC
                "PowerPoint Document" -> return@use PPT
                "Workbook", "Book" -> return@use XLS
            }
        }
        null
    }

    private fun isPlainText(file: File): Boolean {
        val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        return java.io.InputStreamReader(file.inputStream(), decoder).use { reader ->
            val chars = CharArray(4096)
            var hasText = false
            while (true) {
                val count = reader.read(chars)
                if (count < 0) break
                if ((0 until count).any { chars[it].isISOControl() && chars[it] !in "\t\r\n\u000c" }) {
                    return@use false
                }
                hasText = true
            }
            hasText
        }
    }
}
