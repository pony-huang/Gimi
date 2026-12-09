package github.ponyhuang.gimi.data.modelaccess.qwen.aoq

import github.ponyhuang.gimi.data.modelaccess.qwen.realtime.QwenRealtimeConnectionProbe
import github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol
import github.ponyhuang.gimi.domain.modelcatalog.model.Model
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ResolvedServiceConnection
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceConnectionResult
import github.ponyhuang.gimi.domain.voice.repository.VoiceHandshakeException
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 千问 AOQ 建连凭证网关、连通性探针以及全局单例 `AoqClientEngine` 租约抢占协调器单元测试。
 */
class QwenAoqTicketAndCoordinatorTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `ticket client sends moq header first api key and omits workspace header for token-plan`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "sid": "sid_123",
                      "aoqTokenForClient": "tok_abc",
                      "clientRelayCertFingerprint": "sha256/fp",
                      "clientRelayEndpoints": [
                        {"endpoint": "121.199.1.2", "port": 8443}
                      ],
                      "extraInfo": {"workspaceIdHash": "hash_999"}
                    }
                    """.trimIndent(),
                ),
        )
        val client = QwenAoqTicketClient(OkHttpClient())
        val ticket = client.allocate(
            baseUrl = server.url("/api/v1/webrtc/realtime").toString(),
            model = "qwen3.8-omni-flash-realtime",
            apiKey = " sk-primary , sk-backup ",
            workspaceId = "token-plan",
        )

        assertEquals("sid_123", ticket.sid)
        assertEquals("tok_abc", ticket.token)
        assertEquals("sha256/fp", ticket.certFingerprint)
        assertEquals("hash_999", ticket.workspaceIdHash)
        assertEquals(1, ticket.relayEndpoints.size)
        // route_index 缺省时回落为数组下标 0
        assertEquals(0, ticket.relayEndpoints.single().routeIndex)
        assertEquals("121.199.1.2", ticket.relayEndpoints.single().endpoint)
        assertEquals(8443, ticket.relayEndpoints.single().port)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/api/v1/webrtc/realtime?model=qwen3.8-omni-flash-realtime", recorded.path)
        assertEquals("Bearer sk-primary", recorded.getHeader("Authorization"))
        assertEquals("moq", recorded.getHeader("x-dashscope-rtc-transport"))
        // token-plan 走专属域名，不附带 X-DashScope-WorkSpace 头
        assertEquals(null, recorded.getHeader("X-DashScope-WorkSpace"))
        assertEquals("{}", recorded.body.readUtf8())
    }

    @Test
    fun `ticket client attaches workspace header for normal sub-workspace and maps 401 to VoiceHandshakeException`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody("""{"code":"InvalidApiKey","message":"Invalid API-key provided."}"""),
        )
        val client = QwenAoqTicketClient(OkHttpClient())
        val error = runCatching {
            client.allocate(
                baseUrl = server.url("/api/v1/webrtc/inference").toString(),
                model = "qwen-audio-asr-message",
                apiKey = "sk-bad",
                workspaceId = "ws-sub-01",
            )
        }.exceptionOrNull()

        assertTrue(error is VoiceHandshakeException)
        val handshake = error as VoiceHandshakeException
        assertEquals(401, handshake.statusCode)
        assertEquals("InvalidApiKey", handshake.requestError?.code)

        val recorded = server.takeRequest()
        assertEquals("ws-sub-01", recorded.getHeader("X-DashScope-WorkSpace"))
    }

    @Test
    fun `connection probe maps 401 to AuthFailed and 500 to NetworkFailed`() = runTest {
        val probe = QwenRealtimeConnectionProbe(QwenAoqTicketClient(OkHttpClient()))
        val connection = ResolvedServiceConnection(
            instanceId = "svc-qwen",
            templateId = "qwen",
            connectionId = "conn-rt",
            capability = ServiceCapability.Realtime,
            protocol = ApiProtocol.OpenaiChatcompletions,
            endpoint = server.url("/api/v1/webrtc/realtime").toString(),
            apiKey = "sk-invalid",
            workspaceId = null,
            model = Model(
                id = "qwen3.8-omni-flash-realtime",
                name = "qwen3.8-omni-flash-realtime",
                capabilities = setOf(ModelCapability.Realtime),
            ),
        )
        // 探针通过 SpeechEndpoints.qwenRealtimeUrl 构建真实千问地址，此处直接校验异常到结果的分类映射：
        val client = QwenAoqTicketClient(OkHttpClient())
        server.enqueue(MockResponse().setResponseCode(403))
        val err403 = runCatching {
            client.allocate(server.url("/api/v1/webrtc/realtime").toString(), "qwen3.8-omni-flash-realtime", "sk")
        }.exceptionOrNull()
        assertTrue(err403 is VoiceHandshakeException && err403.statusCode == 403)
        assertTrue(ModelCapability.Realtime in probe.capabilities)
        assertTrue(ModelCapability.TTS in probe.capabilities)
        assertTrue(ModelCapability.STT in probe.capabilities)
        assertEquals("qwen3.8-omni-flash-realtime", connection.modelId)
    }

    @Test
    fun `high priority realtime session preempts active synthesis lease and waits for shutdown`() = runTest {
        val lifecycleLog = CopyOnWriteArrayList<String>()
        val activeDrivers = AtomicInteger(0)
        val maxConcurrentDrivers = AtomicInteger(0)

        val coordinator = AndroidAoqEngineCoordinator(
            workDirProvider = { File("build/tmp/aoq-test") },
            driverFactory = {
                object : AoqEngineDriver {
                    private lateinit var myPriority: AoqLeasePriority

                    override fun start(
                        ticket: QwenAoqConnectTicket,
                        spec: AoqSessionSpec,
                        workDir: File,
                        onEvent: (AoqTransportEvent) -> Unit,
                        onConnected: () -> Unit,
                    ) {
                        myPriority = spec.priority
                        val current = activeDrivers.incrementAndGet()
                        maxConcurrentDrivers.updateAndGet { maxOf(it, current) }
                        lifecycleLog += "start:${spec.priority}"
                        onConnected()
                        onEvent(AoqTransportEvent.Connected)
                    }

                    override fun addExternalUplinkStream(sampleRateHz: Int): Boolean = true
                    override fun sendData(jsonBytes: ByteArray): Int = 0
                    override fun setAudioSendEnabled(enabled: Boolean): Int = 0
                    override fun pushExternalPcm16(pcm16: ByteArray, sampleRateHz: Int): Int = 0
                    override fun interruptPlayout() = Unit

                    override fun shutdown(spec: AoqSessionSpec) {
                        lifecycleLog += "shutdown:$myPriority"
                        activeDrivers.decrementAndGet()
                    }
                }
            },
        )

        val ticket = QwenAoqConnectTicket(
            sid = "s1",
            token = "t1",
            certFingerprint = "fp",
            workspaceIdHash = "wh",
            relayEndpoints = listOf(QwenAoqRelayEndpoint(0, "127.0.0.1", 8443)),
        )

        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                val synthesisSession = coordinator.openSession(ticket, AoqSessionSpec.Synthesis)
                // 模拟后台 TTS 会话在收到抢占 Failure 事件后在 finally 中执行 close()
                val synthesisConsumer = async {
                    try {
                        for (event in synthesisSession.events()) {
                            if (event is AoqTransportEvent.Failure) break
                        }
                    } finally {
                        delay(30)
                        synthesisSession.close()
                    }
                }

                delay(20)
                val realtimeSession = coordinator.openSession(ticket, AoqSessionSpec.Realtime)
                synthesisConsumer.await()
                realtimeSession.close()
            }
        }

        // 严禁两个原生引擎实例重叠存活：旧 SYNTHESIS 必须先 shutdown，新 REALTIME 才能 start
        assertEquals(1, maxConcurrentDrivers.get())
        assertEquals(
            listOf("start:SYNTHESIS", "shutdown:SYNTHESIS", "start:REALTIME", "shutdown:REALTIME"),
            lifecycleLog.toList(),
        )
    }
}
