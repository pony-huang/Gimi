package github.ponyhuang.gimi.data.modelcatalog

import github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol
import github.ponyhuang.gimi.domain.modelcatalog.model.EndpointPolicy
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.isRecognition
import github.ponyhuang.gimi.domain.modelcatalog.model.SpeechEndpoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 内置模板清单的集成范围与协议约束。 */
class ModelServiceTemplatesTest {

    @Test
    fun chatOnlyVendorsDeclareTheirProtocolConstraints() {
        val templates = ModelServiceTemplates.all.associateBy { it.id }
        assertEquals(
            listOf(ApiProtocol.OpenaiChatcompletions),
            templates.getValue("openai").connection(ServiceCapability.Conversation)?.protocols,
        )
        assertEquals(
            listOf(ApiProtocol.Anthropic),
            templates.getValue("anthropic").connection(ServiceCapability.Conversation)?.protocols,
        )
        // DeepSeek / MiniMax 对话固定 Messages：Completions 既不可选，也不能通过持久化取值绕过；
        // 旧 OpenAI 兼容地址只作为迁移识别端点保留，不在 protocols 中。
        val lockedMessages = mapOf(
            "deepseek" to ("https://api.deepseek.com/anthropic" to "https://api.deepseek.com"),
            "minimax" to ("https://api.minimaxi.com/anthropic" to "https://api.minimaxi.com/v1"),
        )
        for ((id, endpoints) in lockedMessages) {
            val (messagesEndpoint, legacyEndpoint) = endpoints
            val chat = templates.getValue(id).connection(ServiceCapability.Conversation)!!
            assertEquals(listOf(ApiProtocol.Anthropic), chat.protocols)
            assertFalse(chat.supports(ApiProtocol.OpenaiChatcompletions))
            assertEquals(messagesEndpoint, chat.defaultEndpoint(ApiProtocol.Anthropic))
            assertEquals(legacyEndpoint, chat.defaultEndpoints[ApiProtocol.OpenaiChatcompletions])
        }
        // 仍开放双协议的厂商，其 Anthropic 默认地址是厂商专属路径
        val anthropicEndpoints = mapOf(
            "mimo" to "https://api.xiaomimimo.com/anthropic",
            "kimi" to "https://api.moonshot.cn/anthropic",
            "glm" to "https://open.bigmodel.cn/api/anthropic",
            "qwen" to "https://maas.qianwenaiapi.com/apps/anthropic",
        )
        for ((id, endpoint) in anthropicEndpoints) {
            assertEquals(
                endpoint,
                templates.getValue(id).connection(ServiceCapability.Conversation)
                    ?.defaultEndpoint(ApiProtocol.Anthropic),
            )
        }
    }

    @Test
    fun integratedVendorsCarrySpeechCapabilities() {
        val templates = ModelServiceTemplates.all.associateBy { it.id }
        assertEquals(
            setOf(ServiceCapability.Conversation, ServiceCapability.Recognition, ServiceCapability.Synthesis, ServiceCapability.Realtime),
            templates.getValue("openai").connections.map { it.capability }.toSet(),
        )
        assertEquals(
            setOf(ServiceCapability.Conversation, ServiceCapability.Recognition, ServiceCapability.Synthesis),
            templates.getValue("minimax").connections.map { it.capability }.toSet(),
        )
        // 百炼模板承载对话 + 语音连接
        assertEquals(
            setOf(ServiceCapability.Conversation, ServiceCapability.Recognition, ServiceCapability.Synthesis, ServiceCapability.Realtime),
            templates.getValue("qwen").connections.map { it.capability }.toSet(),
        )
        // DeepSeek 的语音是固定的 /v1/tools 端点，模板同样承载识别/合成连接
        assertEquals(
            setOf(ServiceCapability.Conversation, ServiceCapability.Recognition, ServiceCapability.Synthesis),
            templates.getValue("deepseek").connections.map { it.capability }.toSet(),
        )
    }

    @Test
    fun miniMaxSpeechConnectionsAreUnaffectedByTheChatProtocolLock() {
        val template = ModelServiceTemplates.fromId("minimax")!!
        for (capability in listOf(ServiceCapability.Recognition, ServiceCapability.Synthesis)) {
            val connection = template.connection(capability)!!
            // 语音走厂商自有端点，不参与对话协议切换，收紧对话协议不应误伤它们
            assertEquals(listOf(ApiProtocol.OpenaiChatcompletions), connection.protocols)
            assertEquals(
                "https://api.minimaxi.com/v1",
                connection.defaultEndpoint(connection.protocols.first()),
            )
            assertEquals(EndpointPolicy.VendorManaged, connection.endpointPolicy)
        }
    }

    @Test
    fun vendorManagedSpeechEndpointsComeFromTheTemplate() {
        val qwen = ModelServiceTemplates.fromId("qwen")!!
        val recognition = qwen.connection(ServiceCapability.Recognition)!!
        assertEquals(EndpointPolicy.VendorManaged, recognition.endpointPolicy)
        assertEquals(SpeechEndpoints.QWEN_AUDIO_CN, recognition.defaultEndpoint(recognition.protocols.first()))
        assertTrue(recognition.supportsWorkspace)
        val realtime = qwen.connection(ServiceCapability.Realtime)!!
        assertEquals(SpeechEndpoints.QWEN_AUDIO_REALTIME_CN, realtime.defaultEndpoint(realtime.protocols.first()))
        // 千问 Realtime 走 AOQ HTTPS 建连凭证分配端点；OpenAI Realtime 仍为直连 wss
        assertEquals(setOf("http", "https"), realtime.endpointSchemes)
        assertTrue(realtime.catalog.any { it.id == "qwen3.8-omni-flash-realtime" })
        val openAiRealtime = ModelServiceTemplates.fromId("openai")!!.connection(ServiceCapability.Realtime)!!
        assertEquals(setOf("wss"), openAiRealtime.endpointSchemes)
    }

    @Test
    fun speechCatalogsDeclareVoiceTaskCapabilities() {
        val openAi = ModelServiceTemplates.fromId("openai")!!
        val synthesis = openAi.connection(ServiceCapability.Synthesis)!!.catalog
        assertTrue(synthesis.isNotEmpty())
        assertTrue(synthesis.all { ModelCapability.TTS in it.capabilities })
        val recognition = openAi.connection(ServiceCapability.Recognition)!!.catalog
        assertTrue(recognition.all { it.capabilities.any { capability -> capability.isRecognition } })
        // Realtime 标记不参与级联选择，实时语音入口按该标记分派
        val realtime = openAi.connection(ServiceCapability.Realtime)!!.catalog
        assertTrue(realtime.all { ModelCapability.Realtime in it.capabilities })
    }

    @Test
    fun unknownTemplateIdsResolveToNull() {
        assertFalse(ModelServiceTemplates.all.any { it.id == "qwen-audio" || it.id == "openai-speech" })
        assertEquals(null, ModelServiceTemplates.fromId("openai-speech"))
    }
}
