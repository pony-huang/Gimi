package github.ponyhuang.gimi.data.modelaccess.file

import github.ponyhuang.gimi.domain.conversation.model.AttachmentCategory
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUpload
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Kimi（Moonshot）文件策略：附件按官方 purpose 集合严格分类，不匹配的格式在上传前拒绝。
 *
 * - 文档走 `file-extract`：Kimi 服务端把文档解析为 Markdown，聊天侧不引用 file_id，
 *   而是通过 content 端点取回抽取文本内联进消息（EXTRACTED_TEXT 模式）；
 * - 视频走 `video`：内容端点对视频不可用，聊天侧以 `ms://<fileId>` 的 video_url 引用，
 *   因此视频上传后远端必须保留（文档则抽完即删，由调用方负责）；
 * - 图片拒绝：Kimi 已不支持图片内容抽取，且本一期图片走 base64 内联，不进文件网关。
 *
 * 白名单按官方文档维护：文档支持集覆盖 pdf/txt/代码等文本类格式（MIME 上等价于
 * "已知文档类型或任意 text/ 前缀"），视频支持集为 mp4/mpeg/mov/avi/flv/mpg/webm/wmv/3gpp。
 * 上游 MIME 为 octet-stream 等歧义值时按扩展名兜底，扩展名也无效再做文件签名探测。
 */
internal object KimiFilesPolicy : VendorFilesPolicy {

    const val PURPOSE_EXTRACT = "file-extract"
    const val PURPOSE_VIDEO = "video"

    /** 官方单文件上限 100 MiB；供客户端上传前预检（Kimi 超限返回 400 而非 413）。 */
    const val MAX_UPLOAD_BYTES: Long = 100L * 1024 * 1024

    private val documents = setOf(
        "application/pdf",
        "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.ms-powerpoint",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "application/vnd.ms-excel",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/epub+zip",
        "application/x-mobipocket-ebook",
        "text/html", "text/markdown", "text/csv",
        "application/json", "application/xml", "application/jsonl",
        "application/javascript", "application/typescript",
        "application/yaml", "application/x-yaml", "application/toml",
        "application/x-sh", "application/python",
    )

    /** 扩展名兜底用：官方文档明示的文档扩展名集合（`等` 之外的确定部分）。 */
    private val documentExtensions = setOf(
        "pdf", "txt", "csv", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "md", "dot",
        "epub", "html", "json", "mobi", "log", "go", "h", "c", "cpp", "cxx", "cc", "cs",
        "java", "js", "css", "jsp", "php", "py", "py3", "asp", "yaml", "yml", "ini",
        "conf", "ts", "tsx", "kt", "rs", "rb", "sh", "sql", "xml",
    )

    private val videoExtensions = setOf("mp4", "mpeg", "mpg", "mov", "avi", "flv", "webm", "wmv", "3gpp", "3gp")

    private val videoMimes = setOf(
        "video/mp4", "video/mpeg", "video/mov", "video/quicktime", "video/avi",
        "video/x-msvideo", "video/x-flv", "video/mpg", "video/webm",
        "video/x-ms-wmv", "video/wmv", "video/3gpp",
    )

    private val genericMimes = setOf("application/octet-stream", "application/x-binary", "")

    override suspend fun prepare(
        file: File,
        request: VendorFileUpload,
    ): PreparedVendorFileUpload? {
        // 图片在本期不进文件网关（base64 内联）；防御性拒绝，能力层已在入口拦截。
        if (request.categoryHint == AttachmentCategory.IMAGE) return null
        val reported = request.mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
        val extension = request.displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return withContext(Dispatchers.IO) {
            try {
                // 判定顺序：显式 MIME → 扩展名兜底（覆盖 octet-stream）→ 文件签名兜底。
                classify(reported, extension, file)
            } catch (_: IOException) {
                null
            }
        }?.let { kind ->
            when (kind) {
                is Kind.Document -> PreparedVendorFileUpload(
                    mimeType = kind.mimeType,
                    purpose = PURPOSE_EXTRACT,
                    resolvedMimeType = kind.mimeType,
                    // 文档以文档语义引用（#document 后缀），与 DeepSeek 文档路径一致。
                    requiresDocumentReference = true,
                )
                is Kind.Video -> PreparedVendorFileUpload(
                    mimeType = kind.mimeType,
                    purpose = PURPOSE_VIDEO,
                    resolvedMimeType = kind.mimeType,
                    // 视频按原生媒体引用，不加 #document 后缀。
                    requiresDocumentReference = false,
                )
            }
        }
    }

    /** 分类结果；null 表示不在 Kimi 支持集内，调用方按 UNSUPPORTED_FORMAT 拒绝。 */
    private sealed interface Kind {
        data class Document(val mimeType: String) : Kind
        data class Video(val mimeType: String) : Kind
    }

    private fun classify(reported: String, extension: String, file: File): Kind? {
        // 视频优先判定：部分视频 MIME（video/quicktime 等）不会与文档集冲突。
        if (reported in videoMimes || (reported.startsWith("video/") && extension in videoExtensions)) {
            return Kind.Video(reported.ifEmpty { "video/mp4" })
        }
        if (reported in documents || reported.startsWith("text/")) {
            return Kind.Document(reported)
        }
        if (extension in documentExtensions) {
            return Kind.Document(reported.ifEmpty { "application/octet-stream" })
        }
        if (extension in videoExtensions) {
            return Kind.Video(videoMimeFor(extension))
        }
        if (reported in genericMimes) {
            // 歧义 MIME 才做签名探测：文档格式直接判定，视频容器按文件头识别。
            return detectBySignature(file)
        }
        return null
    }

    private fun videoMimeFor(extension: String): String = when (extension) {
        "mp4" -> "video/mp4"
        "mpeg", "mpg" -> "video/mpeg"
        "mov" -> "video/quicktime"
        "avi" -> "video/x-msvideo"
        "flv" -> "video/x-flv"
        "webm" -> "video/webm"
        "wmv" -> "video/x-ms-wmv"
        else -> "video/3gpp"
    }

    /** 文件签名探测：仅服务白名单内、上游完全无法识别的格式。 */
    private fun detectBySignature(file: File): Kind? {
        val header = file.inputStream().use { it.readNBytes(512) }
        val signature = header.toString(Charsets.ISO_8859_1)
        return when {
            signature.startsWith("%PDF-") -> Kind.Document("application/pdf")
            signature.startsWith("PK\u0003\u0004") -> detectZip(file)?.let { Kind.Document(it) }
            signature.startsWith("\u00d0\u00cf\u0011\u00e0\u00a1\u00b1\u001a\u00e1") ->
                detectOfficeBinary(file)?.let { Kind.Document(it) }
            signature.startsWith("BOOKMOBI", 60) -> Kind.Document("application/x-mobipocket-ebook")
            signature.startsWith("RIFF") && signature.length >= 12 -> when {
                signature.startsWith("AVI ", 8) -> Kind.Video("video/x-msvideo")
                else -> null
            }
            signature.startsWith("\u001aE\u00df\u00a3") -> Kind.Video("video/webm")
            signature.length >= 12 && signature.startsWith("ftyp", 4) -> Kind.Video("video/mp4")
            else -> null
        }
    }

    /** ZIP 容器细分：OOXML 三件套与 EPUB。 */
    private fun detectZip(file: File): String? = ZipFile(file).use { zip ->
        when {
            zip.getEntry("[Content_Types].xml") != null -> when {
                zip.getEntry("word/document.xml") != null ->
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                zip.getEntry("ppt/presentation.xml") != null ->
                    "application/vnd.openxmlformats-officedocument.presentationml.presentation"
                zip.getEntry("xl/workbook.xml") != null ->
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                else -> null
            }
            zip.getEntry("mimetype")?.let { entry ->
                zip.getInputStream(entry).use { it.readNBytes(20) }.decodeToString()
            }?.startsWith("application/epub+zip") == true -> "application/epub+zip"
            else -> null
        }
    }

    /** OLE 容器细分：旧版 doc/ppt/xls 共用文件头，按流目录项区分。 */
    private fun detectOfficeBinary(file: File): String? = file.inputStream().buffered().use { input ->
        val entry = ByteArray(128)
        while (input.readNBytes(entry, 0, entry.size) == entry.size) {
            if (entry[66] != 2.toByte()) continue
            when (entry.copyOfRange(0, 64).toString(Charsets.UTF_16LE).substringBefore('\u0000')) {
                "WordDocument" -> return@use "application/msword"
                "PowerPoint Document" -> return@use "application/vnd.ms-powerpoint"
                "Workbook", "Book" -> return@use "application/vnd.ms-excel"
            }
        }
        null
    }
}
