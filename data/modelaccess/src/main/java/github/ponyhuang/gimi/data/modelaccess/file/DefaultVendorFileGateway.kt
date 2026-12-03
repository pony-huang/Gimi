package github.ponyhuang.gimi.data.modelaccess.file

import github.ponyhuang.gimi.domain.conversation.repository.UploadedFileRegistry
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileContentResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileDeleteResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileFailureReason
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileGateway
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileListResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileObjectResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUpload
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUploadResult
import github.ponyhuang.gimi.domain.conversation.repository.uploadedFileScope
import github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [VendorFileGateway] 的默认实现：按连接显式声明的协议选择 [FileProtocolClient]。
 *
 * - 协议 → 客户端来自 Hilt 多绑定的客户端集合，新增协议族只需新增实现类 + 一处绑定；
 * - 未实现的协议统一返回 UNSUPPORTED_VENDOR，不发网络请求；
 * - 删除成功后同步移除本地注册表记录，避免抽屉出现指向已删厂商文件的幽灵条目。
 */
@Singleton
class DefaultVendorFileGateway @Inject constructor(
    clients: Set<@JvmSuppressWildcards FileProtocolClient>,
    private val registry: UploadedFileRegistry,
) : VendorFileGateway {

    private val clientsByProtocol: Map<FileProtocol, FileProtocolClient> =
        clients.filter { it.vendor == null }.associateBy { it.protocol }.also {
            require(it.size == clients.count { client -> client.vendor == null }) {
                "Duplicate Files protocol client"
            }
        }

    /** 厂商独占客户端：同协议族内需要独立线格式实现的厂商（如 Kimi）走精确匹配。 */
    private val clientsByVendorProtocol: Map<Pair<String, FileProtocol>, FileProtocolClient> =
        clients.filter { it.vendor != null }.associateBy { requireNotNull(it.vendor) to it.protocol }.also {
            require(it.size == clients.count { client -> client.vendor != null }) {
                "Duplicate vendor Files client"
            }
        }

    private val vendorsWithDedicatedClients = clients.mapNotNull(FileProtocolClient::vendor).toSet()

    override suspend fun upload(
        vendor: String,
        protocol: ApiProtocol,
        endpoint: String,
        apiKey: String,
        request: VendorFileUpload,
    ): VendorFileUploadResult {
        val client = resolve(vendor, protocol)
            ?: return VendorFileUploadResult.Failure(VendorFileFailureReason.UNSUPPORTED_VENDOR, "protocol=$protocol")
        return client.upload(vendor, endpoint, apiKey, request)
    }

    override suspend fun listFiles(
        vendor: String,
        protocol: ApiProtocol,
        endpoint: String,
        apiKey: String,
        limit: Int?,
        cursor: String?,
    ): VendorFileListResult {
        val client = resolve(vendor, protocol)
            ?: return VendorFileListResult.Failure(VendorFileFailureReason.UNSUPPORTED_VENDOR, "protocol=$protocol")
        return client.listFiles(vendor, endpoint, apiKey, limit, cursor)
    }

    override suspend fun getFile(
        vendor: String,
        protocol: ApiProtocol,
        endpoint: String,
        apiKey: String,
        fileId: String,
    ): VendorFileObjectResult {
        val client = resolve(vendor, protocol)
            ?: return VendorFileObjectResult.Failure(VendorFileFailureReason.UNSUPPORTED_VENDOR, "protocol=$protocol")
        return client.getFile(vendor, endpoint, apiKey, fileId)
    }

    override suspend fun deleteFile(
        vendor: String,
        protocol: ApiProtocol,
        endpoint: String,
        apiKey: String,
        fileId: String,
    ): VendorFileDeleteResult {
        val client = resolve(vendor, protocol)
            ?: return VendorFileDeleteResult.Failure(VendorFileFailureReason.UNSUPPORTED_VENDOR, "protocol=$protocol")
        val result = client.deleteFile(vendor, endpoint, apiKey, fileId)
        if (result is VendorFileDeleteResult.Success && result.deleted) {
            registry.remove(vendor, fileId, uploadedFileScope(protocol, endpoint, apiKey))
        }
        return result
    }

    override suspend fun getContent(
        vendor: String,
        protocol: ApiProtocol,
        endpoint: String,
        apiKey: String,
        fileId: String,
    ): VendorFileContentResult {
        val client = resolve(vendor, protocol)
            ?: return VendorFileContentResult.Failure(VendorFileFailureReason.UNSUPPORTED_VENDOR, "protocol=$protocol")
        return client.getContent(vendor, endpoint, apiKey, fileId)
    }

    /**
     * 专用客户端按厂商与协议匹配。没有专用注册的厂商使用现有通用协议客户端。
     */
    private fun resolve(vendor: String, protocol: ApiProtocol): FileProtocolClient? {
        val fileProtocol = when (protocol) {
            ApiProtocol.OpenaiChatcompletions -> FileProtocol.OPENAI_COMPATIBLE
            ApiProtocol.Anthropic -> FileProtocol.ANTHROPIC
            ApiProtocol.Gemini -> return null
        }
        return if (vendor in vendorsWithDedicatedClients) {
            clientsByVendorProtocol[vendor to fileProtocol]
        } else {
            clientsByProtocol[fileProtocol]
        }
    }
}
