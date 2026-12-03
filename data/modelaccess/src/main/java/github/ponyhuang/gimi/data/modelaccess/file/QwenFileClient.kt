package github.ponyhuang.gimi.data.modelaccess.file

import github.ponyhuang.gimi.domain.conversation.model.AttachmentCategory
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileContentResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileDeleteResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileFailureReason
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileListResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileObject
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileObjectResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUpload
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUploadResult
import github.ponyhuang.gimi.domain.modelcatalog.model.QWEN_DOCUMENT_UPLOAD_MAX_BYTES
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody

/** 百炼 Files 适配器，独立维护文档用途、分页和下载限制。 */
@Singleton
class QwenFileClient @Inject constructor() : FileProtocolClient {

    override val protocol: FileProtocol = FileProtocol.OPENAI_COMPATIBLE
    override val vendor: String = "qwen"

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
        val mime = request.mimeType.toMediaTypeOrNull()
        if (mime == null ||
            (request.categoryHint ?: AttachmentCategory.from(mime.toString(), request.displayName)) != AttachmentCategory.DOCUMENT
        ) {
            return VendorFileUploadResult.Failure(VendorFileFailureReason.UNSUPPORTED_FORMAT)
        }
        if (file.length() > QWEN_DOCUMENT_UPLOAD_MAX_BYTES) {
            return VendorFileUploadResult.Failure(VendorFileFailureReason.TOO_LARGE, "File exceeds upload limit")
        }
        val url = url(endpoint, "files")
            ?: return VendorFileUploadResult.Failure(VendorFileFailureReason.VENDOR_ERROR, "invalid endpoint: $endpoint")
        val body = MultipartBody.Builder().apply {
            // Files API 按表单解析；Builder 默认的 multipart/mixed 会被厂商拒绝。
            setType(MultipartBody.FORM)
            // purpose 必须先于 file：厂商按字段顺序校验表单。
            addFormDataPart("purpose", DOCUMENT_PURPOSE)
            addFormDataPart(
                "file",
                FileClientSupport.asciiFileName(request.displayName.ifEmpty { file.name }),
                file.asRequestBody(mime),
            )
        }.build()
        val httpRequest = url.requestBuilder(apiKey).post(body).build()
        return execute(httpRequest, { r, m -> VendorFileUploadResult.Failure(r, m) }) { payload ->
            val decoded = runCatching {
                FileClientSupport.json.decodeFromString<QwenUploadResponse>(payload)
            }.getOrNull() ?: return@execute VendorFileUploadResult.Failure(
                VendorFileFailureReason.VENDOR_ERROR,
                "malformed upload response",
            )
            // 上传成功返回的 id 即聊天 file 块引用的 file_id；bytes/created_at 进注册表。
            VendorFileUploadResult.Uploaded(
                fileId = decoded.id,
                bytes = decoded.bytes ?: file.length(),
                createdAtEpochSeconds = decoded.createdAt ?: 0L,
            )
        }
    }

    override suspend fun listFiles(
        vendor: String,
        endpoint: String,
        apiKey: String,
        limit: Int?,
        cursor: String?,
    ): VendorFileListResult {
        val query = url(endpoint, "files")?.newBuilder()?.apply {
            limit?.let { addQueryParameter("limit", it.toString()) }
            cursor?.let { addQueryParameter("after", it) }
            addQueryParameter("purpose", DOCUMENT_PURPOSE)
        }?.build() ?: return VendorFileListResult.Failure(VendorFileFailureReason.VENDOR_ERROR, "invalid endpoint: $endpoint")
        return execute(query.requestBuilder(apiKey).build(), { r, m -> VendorFileListResult.Failure(r, m) }) { payload ->
            val decoded = runCatching {
                FileClientSupport.json.decodeFromString<QwenFileListResponse>(payload)
            }.getOrNull() ?: return@execute VendorFileListResult.Failure(
                VendorFileFailureReason.VENDOR_ERROR,
                "malformed list response",
            )
            val nextCursor = if (decoded.hasMore) {
                decoded.lastId?.takeIf(String::isNotBlank) ?: decoded.data.lastOrNull()?.id?.takeIf(String::isNotBlank)
                    ?: return@execute VendorFileListResult.Failure(
                        VendorFileFailureReason.VENDOR_ERROR, "Qwen list response is missing its next cursor",
                    )
            } else null
            val raw = FileClientSupport.rawObject(payload)
            VendorFileListResult.Success(decoded.data.map { it.toDomain(raw) }, nextCursor)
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
                FileClientSupport.json.decodeFromString<QwenFileResponse>(payload)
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
                FileClientSupport.json.decodeFromString<QwenDeleteResponse>(payload)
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

    override suspend fun getContent(
        vendor: String,
        endpoint: String,
        apiKey: String,
        fileId: String,
    ): VendorFileContentResult = VendorFileContentResult.Failure(
        VendorFileFailureReason.UNSUPPORTED_VENDOR,
        "Qwen has no file content download endpoint",
    )

    /** 统一响应处理：413/404/非 2xx 归类，2xx 交给 [onSuccess]；传输层随协程取消而中断。 */
    private suspend fun <T> execute(
        request: Request,
        failure: (VendorFileFailureReason, String?) -> T,
        onSuccess: (payload: String) -> T,
    ): T = withContext(Dispatchers.IO) {
        try {
            val (code, payload) = client.newCall(request).awaitCancellable { response ->
                response.code to response.body.string()
            }
            when {
                code == 413 -> failure(VendorFileFailureReason.TOO_LARGE, "HTTP 413")
                code == 404 -> failure(VendorFileFailureReason.NOT_FOUND, "HTTP 404")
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

    private fun okhttp3.HttpUrl.requestBuilder(apiKey: String): Request.Builder =
        Request.Builder().url(this).header("Authorization", "Bearer $apiKey")

    /** 拼接 `{base}/{segments...}`；base 可含 `/v1` 路径，段内非法字符由 OkHttp 转义。 */
    private fun url(endpoint: String, vararg segments: String): okhttp3.HttpUrl? =
        endpoint.trimEnd('/').toHttpUrlOrNull()?.newBuilder()?.apply {
            segments.forEach { addPathSegment(it) }
        }?.build()
}

private const val DOCUMENT_PURPOSE = "file-extract"

/** 千问上传响应中的文件 ID、大小和创建时间。 */
@Serializable
private data class QwenUploadResponse(
    val id: String,
    val bytes: Long? = null,
    @SerialName("created_at") val createdAt: Long? = null,
)

/** 千问 Files 的 FileObject 线格式（列表/查询单个共用）。 */
@Serializable
private data class QwenFileResponse(
    val id: String,
    val filename: String? = null,
    val bytes: Long? = null,
    @SerialName("created_at") val createdAt: Long? = null,
    @SerialName("expires_at") val expiresAt: Long? = null,
) {
    fun toDomain(raw: kotlinx.serialization.json.JsonObject?): VendorFileObject = VendorFileObject(
        id = id,
        filename = filename,
        sizeBytes = bytes,
        mimeType = null,
        createdAtEpochSeconds = createdAt ?: 0L,
        expiresAtEpochSeconds = expiresAt,
        raw = raw,
    )
}

/** 千问文件列表响应；有下一页时可使用末条文件 ID。 */
@Serializable
private data class QwenFileListResponse(
    val data: List<QwenFileResponse> = emptyList(),
    @SerialName("has_more") val hasMore: Boolean = false,
    @SerialName("last_id") val lastId: String? = null,
)

/** 千问文件删除响应。 */
@Serializable
private data class QwenDeleteResponse(
    val id: String? = null,
    val deleted: Boolean = false,
)
