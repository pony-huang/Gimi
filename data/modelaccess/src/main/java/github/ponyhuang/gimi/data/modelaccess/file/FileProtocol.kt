package github.ponyhuang.gimi.data.modelaccess.file

import github.ponyhuang.gimi.domain.conversation.repository.VendorFileContentResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileDeleteResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileListResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileObjectResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUpload
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUploadResult

/**
 * 厂商 Files API 的协议族。
 *
 * 专用客户端在所属协议族内实现各厂商的请求和响应规则。
 */
enum class FileProtocol {
    /** OpenAI Files 协议：multipart + purpose 必填，`after` 游标分页，Bearer 认证。 */
    OPENAI_COMPATIBLE,

    /** Anthropic Files 协议：multipart、`x-api-key` 认证；purpose 和分页形态由厂商约定。 */
    ANTHROPIC,
}

/**
 * 单个协议族的 Files API 客户端：实现该协议族的全部五个能力。
 *
 * endpoint 约定与聊天协议一致：调用方传厂商 API 基地址（可含 `/v1` 路径），
 * 客户端负责拼接协议自身的 Files 路径。
 */
interface FileProtocolClient {
    /** 本客户端实现的协议族；网关据此分发。 */
    val protocol: FileProtocol

    /**
     * 本客户端独占的厂商模板 ID；null 表示协议族通用实现。
     *
     * 已注册专用客户端的厂商按 (vendor, protocol) 精确匹配。通用路由服务其余厂商。
     */
    val vendor: String?
        get() = null

    suspend fun upload(
        vendor: String,
        endpoint: String,
        apiKey: String,
        request: VendorFileUpload,
    ): VendorFileUploadResult

    suspend fun listFiles(
        vendor: String,
        endpoint: String,
        apiKey: String,
        limit: Int?,
        cursor: String?,
    ): VendorFileListResult

    suspend fun getFile(
        vendor: String,
        endpoint: String,
        apiKey: String,
        fileId: String,
    ): VendorFileObjectResult

    suspend fun deleteFile(
        vendor: String,
        endpoint: String,
        apiKey: String,
        fileId: String,
    ): VendorFileDeleteResult

    suspend fun getContent(
        vendor: String,
        endpoint: String,
        apiKey: String,
        fileId: String,
    ): VendorFileContentResult
}
