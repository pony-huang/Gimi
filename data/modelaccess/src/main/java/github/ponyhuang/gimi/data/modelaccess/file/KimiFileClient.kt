package github.ponyhuang.gimi.data.modelaccess.file

import github.ponyhuang.gimi.domain.conversation.repository.VendorFileContentResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileDeleteResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileFailureReason
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileListResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileObject
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileObjectResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUpload
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUploadResult
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody

/**
 * Kimi（Moonshot）Files 协议客户端：OpenAI 兼容线格式的厂商独立实现。
 *
 * 不复用 [OpenAiProtocolFileClient] 的原因：Kimi 在同一 OpenAI 兼容协议族内存在多处
 * 无法参数化的差异，独立客户端让官方客户端保持零改动——
 * - 上传超限返回 **400**（错误体指向文件大小）而非 413，须在客户端识别为 TOO_LARGE；
 * - 列表为兼容格式的**全量 `data`**（无 `has_more`/`last_id` 游标）；
 * - content 端点对 `file-extract` 返回 **Markdown 文本**（落盘供 EXTRACTED_TEXT 管线
 *   读取），对 image/video 用途不可用；
 * - purpose 取值是 Kimi 私有集合（file-extract/video），由 [KimiFilesPolicy] 映射。
 *
 * 协议要点与 OpenAI 兼容族一致：multipart 中 purpose 先于 file；ASCII 文件名；
 * 上传 150 秒超时；Bearer 认证。
 *
 * @property downloadDir 下载内容的落盘目录（DI 注入应用 cache 子目录）。
 */
@Singleton
class KimiFileClient @Inject constructor(
    private val downloadDir: File,
) : FileProtocolClient {

    override val protocol: FileProtocol = FileProtocol.OPENAI_COMPATIBLE

    /** vendor 精确分发键：网关优先按 (vendor, protocol) 选中本客户端。 */
    override val vendor: String? = "kimi"

    private val client: OkHttpClient = FileClientSupport.newClient()

    override suspend fun upload(
        vendor: String,
        endpoint: String,
        apiKey: String,
        request: VendorFileUpload,
    ): VendorFileUploadResult {
        val file = File(request.filePath)
        if (!file.isFile) {
            return VendorFileUploadResult.Failure(
                VendorFileFailureReason.NETWORK,
                "draft file is gone: ${request.filePath}",
            )
        }
        // Kimi 超限返回 400 而非 413，等服务端拒绝再归类会丢失语义；先做本地预检。
        if (file.length() > KimiFilesPolicy.MAX_UPLOAD_BYTES) {
            return VendorFileUploadResult.Failure(
                VendorFileFailureReason.TOO_LARGE,
                "file exceeds Kimi 100 MiB upload limit",
            )
        }
        val upload = KimiFilesPolicy.prepare(file, request)
            ?: return VendorFileUploadResult.Failure(
                VendorFileFailureReason.UNSUPPORTED_FORMAT,
                "Unsupported file format or upload purpose for $vendor",
            )
        val url = url(endpoint, "files")
            ?: return VendorFileUploadResult.Failure(VendorFileFailureReason.VENDOR_ERROR, "invalid endpoint: $endpoint")
        val body = MultipartBody.Builder().apply {
            // Files API 按表单解析；Builder 默认的 multipart/mixed 会被厂商拒绝。
            setType(MultipartBody.FORM)
            // purpose 必须先于 file：厂商按字段顺序校验表单。
            upload.purpose?.let { addFormDataPart("purpose", it) }
            addFormDataPart(
                "file",
                FileClientSupport.asciiFileName(request.displayName.ifEmpty { file.name }),
                file.asRequestBody(upload.mimeType.toMediaType()),
            )
        }.build()
        val httpRequest = authorized(url, apiKey).post(body).build()
        return execute(httpRequest, { r, m -> VendorFileUploadResult.Failure(r, m) }) { payload ->
            val decoded = runCatching {
                FileClientSupport.json.decodeFromString<KimiUploadResponse>(payload)
            }.getOrNull() ?: return@execute VendorFileUploadResult.Failure(
                VendorFileFailureReason.VENDOR_ERROR,
                "malformed upload response",
            )
            // 上传成功返回的 id 即聊天侧引用（文档经 content 端点、视频经 ms://）的 file_id。
            VendorFileUploadResult.Uploaded(
                fileId = decoded.id,
                resolvedMimeType = upload.resolvedMimeType,
                requiresDocumentReference = upload.requiresDocumentReference,
                bytes = decoded.bytes ?: file.length(),
                createdAtEpochSeconds = decoded.createdAt ?: 0L,
            )
        }
    }

    /**
     * 列出文件。兼容格式返回全量 `data` 数组，没有游标分页——[limit]/[cursor] 仅被
     * 忽略（统一接口保留参数位），`nextCursor` 恒为 null 表示一次取完。
     */
    override suspend fun listFiles(
        vendor: String,
        endpoint: String,
        apiKey: String,
        limit: Int?,
        cursor: String?,
    ): VendorFileListResult {
        val url = url(endpoint, "files")
            ?: return VendorFileListResult.Failure(VendorFileFailureReason.VENDOR_ERROR, "invalid endpoint: $endpoint")
        return execute(url.requestBuilder(apiKey).build(), { r, m -> VendorFileListResult.Failure(r, m) }) { payload ->
            val decoded = runCatching {
                FileClientSupport.json.decodeFromString<KimiFileListResponse>(payload)
            }.getOrNull() ?: return@execute VendorFileListResult.Failure(
                VendorFileFailureReason.VENDOR_ERROR,
                "malformed list response",
            )
            VendorFileListResult.Success(
                files = decoded.data.map { it.toDomain(FileClientSupport.rawObject(payload)) },
                nextCursor = null,
            )
        }
    }

    override suspend fun getFile(
        vendor: String,
        endpoint: String,
        apiKey: String,
        fileId: String,
    ): VendorFileObjectResult {
        val url = url(endpoint, "files", fileId)
            ?: return VendorFileObjectResult.Failure(VendorFileFailureReason.VENDOR_ERROR, "invalid endpoint: $endpoint")
        return execute(url.requestBuilder(apiKey).build(), { r, m -> VendorFileObjectResult.Failure(r, m) }) { payload ->
            val decoded = runCatching {
                FileClientSupport.json.decodeFromString<KimiFileResponse>(payload)
            }.getOrNull() ?: return@execute VendorFileObjectResult.Failure(
                VendorFileFailureReason.VENDOR_ERROR,
                "malformed file response",
            )
            VendorFileObjectResult.Success(decoded.toDomain(FileClientSupport.rawObject(payload)))
        }
    }

    override suspend fun deleteFile(
        vendor: String,
        endpoint: String,
        apiKey: String,
        fileId: String,
    ): VendorFileDeleteResult {
        val url = url(endpoint, "files", fileId)
            ?: return VendorFileDeleteResult.Failure(VendorFileFailureReason.VENDOR_ERROR, "invalid endpoint: $endpoint")
        return execute(url.requestBuilder(apiKey).delete().build(), { r, m -> VendorFileDeleteResult.Failure(r, m) }) { payload ->
            val decoded = runCatching {
                FileClientSupport.json.decodeFromString<KimiDeleteResponse>(payload)
            }.getOrNull()
            // 必须确认厂商明确 reported deleted 才算成功：2xx 但响应体异常时不移除本地
            // 注册表记录，否则会产生远端孤儿且本地失去管理入口。
            if (decoded?.deleted != true) {
                VendorFileDeleteResult.Failure(VendorFileFailureReason.VENDOR_ERROR, "malformed delete response")
            } else {
                VendorFileDeleteResult.Success(fileId = decoded.id ?: fileId, deleted = true)
            }
        }
    }

    /**
     * 取回文件内容。`file-extract` 文件的响应体是 Markdown 文本，直接落盘为临时文件
     * （统一契约 `Success.localPath`，EXTRACTED_TEXT 管线读文本后负责释放）；
     * image/video 用途的文件内容端点不可用，厂商会返回错误并按常规归类。
     */
    override suspend fun getContent(
        vendor: String,
        endpoint: String,
        apiKey: String,
        fileId: String,
    ): VendorFileContentResult {
        val url = url(endpoint, "files", fileId, "content")
            ?: return VendorFileContentResult.Failure(VendorFileFailureReason.VENDOR_ERROR, "invalid endpoint: $endpoint")
        return withContext(Dispatchers.IO) {
            try {
                client.newCall(url.requestBuilder(apiKey).build()).awaitCancellable { response ->
                    when {
                        response.code == 404 -> VendorFileContentResult.Failure(VendorFileFailureReason.NOT_FOUND, "HTTP 404")
                        !response.isSuccessful -> VendorFileContentResult.Failure(
                            VendorFileFailureReason.VENDOR_ERROR,
                            "HTTP ${response.code}: ${FileClientSupport.errorDetail(response.body?.string().orEmpty())}",
                        )
                        else -> {
                            val source = response.body
                                ?: return@awaitCancellable VendorFileContentResult.Failure(
                                    VendorFileFailureReason.VENDOR_ERROR, "empty body",
                                )
                            downloadDir.mkdirs()
                            val target = File.createTempFile("kimi-file-", null, downloadDir)
                            try {
                                source.byteStream().use { input ->
                                    target.outputStream().use { output -> input.copyTo(output) }
                                }
                            } catch (e: IOException) {
                                // 拷贝中断不留半写临时文件：取消（连接被 cancel）与读写失败都走这里。
                                target.delete()
                                throw e
                            }
                            VendorFileContentResult.Success(
                                fileId = fileId,
                                localPath = target.absolutePath,
                                mimeType = response.header("Content-Type")?.substringBefore(';'),
                                bytes = target.length(),
                            )
                        }
                    }
                }
            } catch (e: IOException) {
                VendorFileContentResult.Failure(VendorFileFailureReason.NETWORK, e.message)
            }
        }
    }

    /**
     * 统一响应处理：404 归 NOT_FOUND；**400 且错误体指向文件大小/超限**归 TOO_LARGE
     * （Kimi 不用 413 表达超限）；其余非 2xx 归 VENDOR_ERROR；2xx 交给 [onSuccess]；
     * 传输层随协程取消而中断。
     */
    private suspend fun <T> execute(
        request: Request,
        failure: (VendorFileFailureReason, String?) -> T,
        onSuccess: (payload: String) -> T,
    ): T = withContext(Dispatchers.IO) {
        try {
            val (code, payload) = client.newCall(request).awaitCancellable { response ->
                response.code to response.body?.string().orEmpty()
            }
            when {
                code == 404 -> failure(VendorFileFailureReason.NOT_FOUND, "HTTP 404")
                code == 400 && isSizeRejection(payload) ->
                    failure(VendorFileFailureReason.TOO_LARGE, "HTTP 400: ${FileClientSupport.errorDetail(payload)}")
                code !in 200..299 -> failure(
                    VendorFileFailureReason.VENDOR_ERROR,
                    "HTTP $code: ${FileClientSupport.errorDetail(payload)}",
                )
                else -> onSuccess(payload)
            }
        } catch (e: IOException) {
            failure(VendorFileFailureReason.NETWORK, e.message)
        }
    }

    /** 识别 Kimi 400 错误体中的"文件过大/超限"语义（官方错误 message/param 提示大小或 limit）。 */
    private fun isSizeRejection(payload: String): Boolean {
        val detail = FileClientSupport.errorDetail(payload).lowercase()
        return detail.contains("too large") ||
            detail.contains("file size") ||
            detail.contains("exceeds") ||
            detail.contains("100 mib") ||
            detail.contains("max size")
    }

    private fun authorized(url: okhttp3.HttpUrl, apiKey: String): Request.Builder =
        Request.Builder().url(url).header("Authorization", "Bearer $apiKey")

    private fun okhttp3.HttpUrl.requestBuilder(apiKey: String): Request.Builder =
        Request.Builder().url(this).header("Authorization", "Bearer $apiKey")

    /** 拼接 `{base}/{segments...}`；base 可含 `/v1` 路径，段内非法字符由 OkHttp 转义。 */
    private fun url(endpoint: String, vararg segments: String): okhttp3.HttpUrl? =
        endpoint.trimEnd('/').toHttpUrlOrNull()?.newBuilder()?.apply {
            segments.forEach { addPathSegment(it) }
        }?.build()
}

/** Kimi Files 兼容格式上传响应的最小字段集（`status`/`status_details` 不进统一模型）。 */
@Serializable
private data class KimiUploadResponse(
    val id: String,
    val bytes: Long? = null,
    @SerialName("created_at") val createdAt: Long? = null,
)

/** Kimi Files 兼容格式的 FileObject 线格式（列表/查询单个共用）。 */
@Serializable
private data class KimiFileResponse(
    val id: String,
    val filename: String? = null,
    val bytes: Long? = null,
    @SerialName("created_at") val createdAt: Long? = null,
    // 兼容格式没有 mime_type/expires_at；purpose/status 留在 raw 兜底里。
) {
    fun toDomain(raw: kotlinx.serialization.json.JsonObject?): VendorFileObject = VendorFileObject(
        id = id,
        filename = filename,
        sizeBytes = bytes,
        mimeType = null,
        createdAtEpochSeconds = createdAt ?: 0L,
        expiresAtEpochSeconds = null,
        raw = raw,
    )
}

/** Kimi Files 兼容格式列表响应：全量 `data`，无游标字段。 */
@Serializable
private data class KimiFileListResponse(
    val data: List<KimiFileResponse> = emptyList(),
)

/** Kimi Files 兼容格式删除响应。 */
@Serializable
private data class KimiDeleteResponse(
    val id: String? = null,
    val deleted: Boolean = false,
)
