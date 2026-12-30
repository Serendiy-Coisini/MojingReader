package io.legado.app.help.readaloud.playback

import io.legado.app.exception.NoStackTraceException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 微软 Edge ReadAloud 神经网络语音合成客户端（直连国内可达的 `api.msedgeservices.com`，免密钥）。
 *
 * 支持 URL 形态：`edge://<VoiceName>`（可选参数 `?rate=+0%&pitch=+0Hz`），例如：
 * - `edge://zh-CN-XiaoxiaoNeural`
 * - `edge://zh-CN-YunyangNeural`
 */
object EdgeNeuralTtsClient {

    private const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
    private const val SEC_MS_GEC_VERSION = "1-143.0.3650.75"
    private const val WIN_EPOCH_OFFSET_SECONDS = 11644473600L
    private const val SYNTHESIS_TIMEOUT_MS = 30_000L

    private val wsClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun isEdgeUrl(url: String): Boolean = url.startsWith("edge://", ignoreCase = true)

    suspend fun synthesize(edgeUrl: String, text: String, speed: Int? = null): InputStream {
        val cleanedText = sanitizeSsmlText(text)
        if (cleanedText.isBlank()) {
            throw NoStackTraceException("朗读文本为空")
        }
        val parsed = parseEdgeSpec(edgeUrl, speed)
        val audioBytes = withTimeout(SYNTHESIS_TIMEOUT_MS) {
            synthesizeBytes(parsed, cleanedText)
        }
        if (audioBytes.isEmpty()) {
            throw NoStackTraceException("微软语音合成未返回音频数据")
        }
        return ByteArrayInputStream(audioBytes)
    }

    internal data class EdgeSpec(
        val voiceName: String,
        val xmlLang: String,
        val rate: String,
        val pitch: String,
    )

    internal fun parseEdgeSpec(edgeUrl: String, speed: Int?): EdgeSpec {
        val uri = runCatching { URI(edgeUrl.trim()) }.getOrNull()
        val voice = (uri?.host?.takeIf { it.isNotBlank() }
            ?: edgeUrl.removePrefix("edge://").substringBefore('?').substringBefore('/').trim())
            .ifBlank { "zh-CN-XiaoxiaoNeural" }
        val queryParams = uri?.rawQuery.orEmpty()
            .split('&')
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null else pair.substring(0, idx) to pair.substring(idx + 1)
            }
            .toMap()
        val defaultRate = if (speed != null && speed != 5) {
            val delta = ((speed - 5) * 8).coerceIn(-50, 100)
            if (delta >= 0) "+$delta%" else "$delta%"
        } else {
            "+0%"
        }
        val rate = queryParams["rate"]?.takeIf { it.isNotBlank() } ?: defaultRate
        val pitch = queryParams["pitch"]?.takeIf { it.isNotBlank() } ?: "+0Hz"
        val langParts = voice.split('-')
        val xmlLang = if (langParts.size >= 2) "${langParts[0]}-${langParts[1]}" else "zh-CN"
        return EdgeSpec(voiceName = voice, xmlLang = xmlLang, rate = rate, pitch = pitch)
    }

    internal fun generateSecMsGec(epochSeconds: Long = System.currentTimeMillis() / 1000L): String {
        var ticks = epochSeconds + WIN_EPOCH_OFFSET_SECONDS
        ticks -= ticks % 300L
        val hundredNanoTicks = ticks * 10_000_000L
        val input = "$hundredNanoTicks$TRUSTED_CLIENT_TOKEN"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.US_ASCII))
        return buildString(digest.size * 2) {
            for (b in digest) {
                append(String.format(Locale.ROOT, "%02X", b.toInt() and 0xFF))
            }
        }
    }

    internal fun sanitizeSsmlText(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        for (ch in raw) {
            val code = ch.code
            if (code < 0x20 && ch != '\t' && ch != '\n' && ch != '\r') continue
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(ch)
            }
        }
        return sb.toString().trim()
    }

    private suspend fun synthesizeBytes(spec: EdgeSpec, escapedText: String): ByteArray =
        suspendCancellableCoroutine { cont ->
            val connectionId = UUID.randomUUID().toString().replace("-", "")
            val muid = UUID.randomUUID().toString().replace("-", "").uppercase(Locale.ROOT)
            val secMsGec = generateSecMsGec()
            val url = "wss://api.msedgeservices.com/tts/cognitiveservices/websocket/v1" +
                "?Ocp-Apim-Subscription-Key=$TRUSTED_CLIENT_TOKEN" +
                "&Sec-MS-GEC=$secMsGec" +
                "&Sec-MS-GEC-Version=$SEC_MS_GEC_VERSION" +
                "&ConnectionId=$connectionId"
            val request = Request.Builder()
                .url(url)
                .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0"
                )
                .header("Cookie", "MUID=$muid;")
                .build()

            val buffer = ByteArrayOutputStream(32 * 1024)
            val completed = AtomicBoolean(false)

            val ws = wsClient.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val configFrame = "Content-Type:application/json; charset=utf-8\r\n" +
                        "Path:speech.config\r\n\r\n" +
                        "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"},\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}"
                    webSocket.send(configFrame)

                    val reqId = UUID.randomUUID().toString().replace("-", "")
                    val ssmlFrame = "X-RequestId:$reqId\r\n" +
                        "Content-Type:application/ssml+xml\r\n" +
                        "Path:ssml\r\n\r\n" +
                        "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='${spec.xmlLang}'>" +
                        "<voice name='${spec.voiceName}'>" +
                        "<prosody pitch='${spec.pitch}' rate='${spec.rate}' volume='+0%'>$escapedText</prosody>" +
                        "</voice></speak>"
                    webSocket.send(ssmlFrame)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    if (bytes.size < 2) return
                    val headerLen = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
                    val audioStart = 2 + headerLen
                    if (audioStart > bytes.size) return
                    val headerText = bytes.substring(2, audioStart).utf8()
                    if (headerText.contains("Path:audio") && audioStart < bytes.size) {
                        synchronized(buffer) {
                            buffer.write(bytes.toByteArray(), audioStart, bytes.size - audioStart)
                        }
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (text.contains("Path:turn.end")) {
                        if (completed.compareAndSet(false, true)) {
                            webSocket.close(1000, "done")
                            val out = synchronized(buffer) { buffer.toByteArray() }
                            if (cont.isActive) cont.resume(out)
                        }
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(code, reason)
                    if (completed.compareAndSet(false, true) && cont.isActive) {
                        val out = synchronized(buffer) { buffer.toByteArray() }
                        if (out.isNotEmpty()) {
                            cont.resume(out)
                        } else {
                            cont.resumeWithException(
                                NoStackTraceException("微软语音连接关闭 ($code): $reason")
                            )
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (completed.compareAndSet(false, true) && cont.isActive) {
                        val out = synchronized(buffer) { buffer.toByteArray() }
                        if (out.isNotEmpty()) {
                            cont.resume(out)
                        } else {
                            val codeInfo = response?.code?.let { " (HTTP $it)" }.orEmpty()
                            cont.resumeWithException(
                                NoStackTraceException("微软语音连接失败$codeInfo: ${t.localizedMessage}").initCause(t)
                            )
                        }
                    }
                }
            })

            cont.invokeOnCancellation {
                completed.set(true)
                ws.cancel()
            }
        }
}
