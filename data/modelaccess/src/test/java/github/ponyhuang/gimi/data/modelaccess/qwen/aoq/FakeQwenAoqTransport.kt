package github.ponyhuang.gimi.data.modelaccess.qwen.aoq

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import okhttp3.mockwebserver.MockResponse

/**
 * 纯 JVM 单元测试专用的内存 AOQ 传输替身，不触发任何 JNI 或 Android 原生调用。
 */
internal open class FakeQwenAoqTransport(
    private val autoConnect: Boolean = true,
    private val onClientData: suspend (FakeQwenAoqSession, JsonObject) -> Unit = { _, _ -> },
) : QwenAoqTransport {

    val openedSpecs = CopyOnWriteArrayList<AoqSessionSpec>()
    val openedTickets = CopyOnWriteArrayList<QwenAoqConnectTicket>()
    val sessions = CopyOnWriteArrayList<FakeQwenAoqSession>()

    val latestSession: FakeQwenAoqSession
        get() = sessions.last()

    override suspend fun openSession(
        ticket: QwenAoqConnectTicket,
        spec: AoqSessionSpec,
    ): QwenAoqSession {
        openedTickets += ticket
        openedSpecs += spec
        val session = FakeQwenAoqSession(onClientData = onClientData)
        sessions += session
        if (autoConnect) {
            session.emitConnected()
        }
        return session
    }

    companion object {
        fun validTicketResponseJson(
            sid: String = "sid_test_001",
            token: String = "aoq_token_test_001",
            workspaceIdHash: String = "ws_hash_001",
        ): String = """
            {
              "sid": "$sid",
              "aoqTokenForClient": "$token",
              "clientRelayCertFingerprint": "sha256/testfingerprint",
              "clientRelayEndpoints": [
                {"endpoint": "127.0.0.1", "port": 8443, "route_index": 0}
              ],
              "extraInfo": {
                "workspaceIdHash": "$workspaceIdHash"
              }
            }
        """.trimIndent()

        fun mockTicketResponse(
            sid: String = "sid_test_001",
            token: String = "aoq_token_test_001",
        ): MockResponse = MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/json")
            .setBody(validTicketResponseJson(sid = sid, token = token))
    }
}

internal open class FakeQwenAoqSession(
    private val onClientData: suspend (FakeQwenAoqSession, JsonObject) -> Unit = { _, _ -> },
) : QwenAoqSession {
    private val channel = Channel<AoqTransportEvent>(Channel.UNLIMITED)

    val sentData = CopyOnWriteArrayList<JsonObject>()
    val pushedPcmFrames = CopyOnWriteArrayList<ByteArray>()
    val audioSendStates = CopyOnWriteArrayList<Boolean>()
    val interruptPlayoutCount = AtomicInteger(0)
    val closed = AtomicBoolean(false)

    override fun events(): ReceiveChannel<AoqTransportEvent> = channel

    override suspend fun sendData(payload: JsonObject) {
        sentData += payload
        onClientData(this, payload)
    }

    override suspend fun setAudioSendEnabled(enabled: Boolean) {
        audioSendStates += enabled
    }

    override suspend fun pushExternalPcm16(pcm16: ByteArray) {
        pushedPcmFrames += pcm16.copyOf()
    }

    override suspend fun interruptPlayout() {
        interruptPlayoutCount.incrementAndGet()
    }

    override suspend fun close() {
        if (closed.compareAndSet(false, true)) {
            channel.close()
        }
    }

    fun emitConnected() {
        channel.trySend(AoqTransportEvent.Connected)
    }

    fun emitServerJson(json: String) {
        channel.trySend(AoqTransportEvent.DataMessage(JsonParser.parseString(json).asJsonObject))
    }

    fun emitDownlinkAudio(pcm16: ByteArray) {
        channel.trySend(AoqTransportEvent.DownlinkAudio(pcm16))
    }

    fun emitFailure(error: Throwable) {
        channel.trySend(AoqTransportEvent.Failure(error))
        channel.close()
    }

    fun emitClosed() {
        channel.trySend(AoqTransportEvent.Closed)
        channel.close()
    }
}
