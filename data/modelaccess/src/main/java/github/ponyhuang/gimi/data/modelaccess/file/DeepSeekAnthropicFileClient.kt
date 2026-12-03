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
import java.time.OffsetDateTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody

/** DeepSeek 的 Anthropic 兼容 Files 客户端，处理 beta 请求头和 after_id 游标。 */
@Singleton
class DeepSeekAnthropicFileClient @Inject constructor() : FileProtocolClient {
    override val protocol = FileProtocol.ANTHROPIC
    override val vendor = "deepseek"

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
        val upload = DeepSeekFilesPolicy.prepare(file, request)
            ?: return VendorFileUploadResult.Failure(
                VendorFileFailureReason.UNSUPPORTED_FORMAT,
                "Unsupported file format or upload purpose for $vendor",
            )
        val url = filesUrl(endpoint)
            ?: return VendorFileUploadResult.Failure(VendorFileFailureReason.VENDOR_ERROR, "invalid endpoint: $endpoint")
        // DeepSeek 文档解析的 purpose 必须排在 file 前。
        val body = MultipartBody.Builder().apply {
            setType(MultipartBody.FORM)
            upload.purpose?.let { addFormDataPart("purpose", it) }
            addFormDataPart(
                "file",
                FileClientSupport.asciiFileName(request.displayName.ifEmpty { file.name }),
                file.asRequestBody(upload.mimeType.toMediaType()),
            )
        }.build()
        val httpRequest = requestBuilder(url, apiKey).post(body).build()
        return execute(httpRequest, { r, m -> VendorFileUploadResult.Failure(r, m) }) { payload ->
            val decoded = runCatching {
                FileClientSupport.json.decodeFromString<DeepSeekAnthropicFileResponse>(payload)
            }.getOrElse { e -> return@execute VendorFileUploadResult.Failure(
                VendorFileFailureReason.VENDOR_ERROR,
                "malformed upload response: ${e.message}",
            ) }
            VendorFileUploadResult.Uploaded(
                fileId = decoded.id,
                resolvedMimeType = upload.resolvedMimeType,
                requiresDocumentReference = upload.requiresDocumentReference,
                bytes = decoded.sizeBytes ?: file.length(),
                createdAtEpochSeconds = decoded.createdAt?.let { deepSeekRfc3339ToEpochSeconds(it) } ?: 0L,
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
        val query = filesUrl(endpoint)?.newBuilder()?.apply {
            limit?.let { addQueryParameter("limit", it.toString()) }
            cursor?.let { addQueryParameter("after_id", it) }
        }?.build() ?: return VendorFileListResult.Failure(VendorFileFailureReason.VENDOR_ERROR, "invalid endpoint: $endpoint")
        return execute(requestBuilder(query, apiKey).build(), { r, m -> VendorFileListResult.Failure(r, m) }) { payload ->
            val decoded = runCatching {
                FileClientSupport.json.decodeFromString<DeepSeekAnthropicListResponse>(payload)
            }.getOrNull() ?: return@execute VendorFileListResult.Failure(
                VendorFileFailureReason.VENDOR_ERROR,
                "malformed list response",
            )
            val nextCursor = decoded.lastId.takeIf { decoded.hasMore }
            if (decoded.hasMore && nextCursor.isNullOrBlank()) {
                return@execute VendorFileListResult.Failure(
                    VendorFileFailureReason.VENDOR_ERROR, "Files list response is missing its next cursor",
                )
            }
            VendorFileListResult.Success(
                files = decoded.data.map { it.toDomain(FileClientSupport.rawObject(payload)) },
                nextCursor = nextCursor,
            )
        }
    }

    override suspend fun getFile(
        vendor: String,
        endpoint: String,
        apiKey: String,
        fileId: String,
    ): VendorFileObjectResult {
        val url = filesUrl(endpoint, fileId)
            ?: return VendorFileObjectResult.Failure(VendorFileFailureReason.VENDOR_ERROR, "invalid endpoint: $endpoint")
        return execute(requestBuilder(url, apiKey).build(), { r, m -> VendorFileObjectResult.Failure(r, m) }) { payload ->
            val decoded = runCatching {
                FileClientSupport.json.decodeFromString<DeepSeekAnthropicFileResponse>(payload)
            }.getOrElse { e -> return@execute VendorFileObjectResult.Failure(
                VendorFileFailureReason.VENDOR_ERROR,
                "malformed file response: ${e.message}",
            ) }
            VendorFileObjectResult.Success(decoded.toDomain(FileClientSupport.rawObject(payload)))
        }
    }

    override suspend fun deleteFile(
        vendor: String,
        endpoint: String,
        apiKey: String,
        fileId: String,
    ): VendorFileDeleteResult {
        val url = filesUrl(endpoint, fileId)
            ?: return VendorFileDeleteResult.Failure(VendorFileFailureReason.VENDOR_ERROR, "invalid endpoint: $endpoint")
        return execute(requestBuilder(url, apiKey).delete().build(), { r, m -> VendorFileDeleteResult.Failure(r, m) }) { payload ->
            val decoded = runCatching {
                FileClientSupport.json.decodeFromString<DeepSeekAnthropicDeleteResponse>(payload)
            }.getOrNull()
            // 响应 {id, type: "file_deleted"}；2xx 但响应体异常时不移除本地注册表记录，
            // 否则会产生远端孤儿且本地失去管理入口。`{}` 能反序列化为全 null 对象，
            // 必须显式校验 type 而不是只判断 decoded 是否为空。
            if (decoded?.type != "file_deleted") {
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
        "DeepSeek has no file content download endpoint",
    )


    /** 统一响应处理：404/非 2xx 归类，2xx 交给 [onSuccess]；传输层随协程取消而中断。 */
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

    /**
     * 拼接 Files 基路径 `{base}[/v1]/files`：endpoint 已以 `/v1` 结尾时不重复补段，
     * 否则先补 `v1`（官方基地址是 `https://api.anthropic.com`，不含 `/v1`）。
     * [extraSegments] 追加在 `files` 之后（如 `{fileId}`、`content`）。
     */
    private fun filesUrl(endpoint: String, vararg extraSegments: String): HttpUrl? {
        val builder = endpoint.trimEnd('/').toHttpUrlOrNull()?.newBuilder() ?: return null
        if (!builder.build().encodedPath.endsWith("/v1")) builder.addPathSegment("v1")
        builder.addPathSegment("files")
        extraSegments.forEach { builder.addPathSegment(it) }
        return builder.build()
    }

    private fun requestBuilder(url: HttpUrl, apiKey: String): Request.Builder = Request.Builder()
        .url(url)
        .header("x-api-key", apiKey)
        .header("anthropic-version", ANTHROPIC_VERSION)
        .header("anthropic-beta", "files-api-2025-04-14")

    private companion object {
        /** Anthropic API 版本头；DeepSeek 的兼容 beta 要求在请求构造处单独处理。 */
        const val ANTHROPIC_VERSION = "2023-06-01"
    }
}

/** RFC 3339 时间串（如 `2025-04-14T12:00:00Z`）转 Unix 秒；不可解析时回退 0。 */
private fun deepSeekRfc3339ToEpochSeconds(value: String): Long =
    runCatching { OffsetDateTime.parse(value).toInstant().epochSecond }.getOrDefault(0L)

/** Anthropic BetaFileMetadata 线格式的最小字段集。 */
@Serializable
private data class DeepSeekAnthropicFileResponse(
    val id: String,
    val filename: String? = null,
    @SerialName("mime_type") val mimeType: String? = null,
    @SerialName("size_bytes") val sizeBytes: Long? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
) {
    // 注意：@Serializable 类不要带自定义 companion —— 运行期 serializer 反射会因
    // 私有可见性抛 IllegalAccessError（Android 单测实测踩坑）。时间转换用文件内
    // 顶层函数 deepSeekRfc3339ToEpochSeconds。
    fun toDomain(raw: JsonObject?): VendorFileObject = VendorFileObject(
        id = id,
        filename = filename,
        sizeBytes = sizeBytes,
        mimeType = mimeType,
        createdAtEpochSeconds = createdAt?.let { deepSeekRfc3339ToEpochSeconds(it) } ?: 0L,
        expiresAtEpochSeconds = expiresAt?.let { deepSeekRfc3339ToEpochSeconds(it) },
        raw = raw,
    )
}

/** DeepSeek Anthropic 兼容文件列表，通过 has_more 与 last_id 翻页。 */
@Serializable
private data class DeepSeekAnthropicListResponse(
    val data: List<DeepSeekAnthropicFileResponse> = emptyList(),
    @SerialName("has_more") val hasMore: Boolean = false,
    @SerialName("last_id") val lastId: String? = null,
)

/** Anthropic 删除响应。 */
@Serializable
private data class DeepSeekAnthropicDeleteResponse(
    val id: String? = null,
    val type: String? = null,
)
