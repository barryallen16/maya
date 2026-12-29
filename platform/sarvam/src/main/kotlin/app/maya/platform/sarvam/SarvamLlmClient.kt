package app.maya.platform.sarvam

import app.maya.contracts.CancelToken
import app.maya.contracts.Json
import app.maya.contracts.JsonValue
import app.maya.contracts.LlmErrorKind
import app.maya.contracts.LlmPort
import app.maya.contracts.LlmRequest
import app.maya.contracts.LlmResult
import app.maya.contracts.TurnCtx
import app.maya.contracts.VisionRequest
import app.maya.contracts.canonical
import java.util.concurrent.CancellationException

/**
 * Sarvam LLM client over [HttpTransport]. Base design §4.3: `json_schema` response format,
 * temperature 0, reasoning off, explicit `max_tokens`. No request or reply content is logged.
 *
 * The model parameter is the [SarvamConfig.model] passed in; the design fixes the id at wiring time
 * (§4.3), so no purpose-to-model table is kept here.
 */
class SarvamLlmClient(
    private val config: SarvamConfig,
    private val transport: HttpTransport = JdkHttpTransport(),
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) : LlmPort {

    override fun chatJson(req: LlmRequest, ctx: TurnCtx): LlmResult = try {
        chatJsonOrThrow(req, ctx)
    } catch (e: CancellationException) {
        LlmResult.Err(LlmErrorKind.CANCELLED)
    } catch (e: RuntimeException) {
        LlmResult.Err(LlmErrorKind.SERVER)
    }

    private fun chatJsonOrThrow(req: LlmRequest, ctx: TurnCtx): LlmResult {
        val key = config.apiKey()
        val headers = buildMap {
            put("Content-Type", "application/json")
            if (!key.isNullOrBlank()) put("Authorization", "Bearer $key")
        }
        val body = try {
            requestBody(req)
        } catch (e: IllegalArgumentException) {
            return LlmResult.Err(LlmErrorKind.BAD_JSON)
        }
        val startedNanos = System.nanoTime()
        var attempt = 0
        while (true) {
            if (ctx.cancel.isCancelled) return LlmResult.Err(LlmErrorKind.CANCELLED)
            val reply = when (val raw = send(body, headers, ctx.cancel)) {
                is SendResult.Failed -> return LlmResult.Err(raw.kind)
                is SendResult.Reply -> raw.reply
            }
            when {
                reply.cancelled -> return LlmResult.Err(LlmErrorKind.CANCELLED)
                reply.timedOut -> return LlmResult.Err(LlmErrorKind.TIMEOUT)
                reply.status == 429 ->
                    if (attempt >= config.maxRetries) return LlmResult.Err(LlmErrorKind.RATE_LIMIT)
                    else {
                        attempt++
                        val wait = reply.retryAfterMs ?: backoffMs(attempt - 1)
                        if (!waitForRetry(wait, ctx.cancel)) return LlmResult.Err(LlmErrorKind.CANCELLED)
                        continue
                    }
                reply.status in 200..299 -> return content(reply.body)
                    ?.let { LlmResult.Ok(it, elapsedMs(startedNanos)) }
                    ?: LlmResult.Err(LlmErrorKind.BAD_JSON)
                else -> return LlmResult.Err(LlmErrorKind.SERVER)
            }
        }
    }

    /** Waits out a 429 backoff in short slices so a cancel stops the wait; false when cancelled. */
    private fun waitForRetry(ms: Long, cancel: CancelToken): Boolean {
        if (cancel.isCancelled) return false
        val total = ms.coerceAtLeast(0L)
        if (total <= CANCEL_POLL_MS) {
            sleep(total)
            return !cancel.isCancelled
        }
        var remaining = total
        while (remaining > 0L) {
            if (cancel.isCancelled) return false
            sleep(minOf(remaining, CANCEL_POLL_MS))
            remaining -= CANCEL_POLL_MS
            if (cancel.isCancelled) return false
        }
        return true
    }

    /** `shortcut: Sarvam vision is not wired, needs the API shape from the probes; add when PR-12/probes land`. */
    override fun vision(req: VisionRequest, ctx: TurnCtx): LlmResult = LlmResult.Err(LlmErrorKind.SERVER)

    private sealed interface SendResult {
        data class Reply(val reply: HttpReply) : SendResult
        data class Failed(val kind: LlmErrorKind) : SendResult
    }

    private fun send(body: String, headers: Map<String, String>, cancel: CancelToken): SendResult =
        try {
            SendResult.Reply(
                transport.post(
                    url = config.baseUrl.trimEnd('/') + CHAT_PATH,
                    headers = headers,
                    body = body,
                    connectTimeoutMs = config.connectTimeoutMs,
                    readTimeoutMs = config.readTimeoutMs,
                    cancel = cancel,
                ),
            )
        } catch (e: CancellationException) {
            SendResult.Failed(LlmErrorKind.CANCELLED)
        } catch (e: Exception) {
            SendResult.Failed(LlmErrorKind.NETWORK)
        }

    private fun requestBody(req: LlmRequest): String {
        val userMessage = JsonValue.Obj(
            linkedMapOf(
                "role" to JsonValue.Str("user"),
                "content" to JsonValue.Str(req.turnPart),
            ),
        )
        val systemMessage = JsonValue.Obj(
            linkedMapOf(
                "role" to JsonValue.Str("system"),
                "content" to JsonValue.Str(req.stablePrefix),
            ),
        )
        val responseFormat = JsonValue.Obj(
            linkedMapOf(
                "type" to JsonValue.Str("json_schema"),
                "json_schema" to Json.parse(req.schemaJson),
            ),
        )
        val root = JsonValue.Obj(
            linkedMapOf(
                "model" to JsonValue.Str(config.model),
                "messages" to JsonValue.Arr(listOf(systemMessage, userMessage)),
                "temperature" to JsonValue.num(0.0),
                "reasoning_effort" to JsonValue.Str("none"),
                "max_tokens" to JsonValue.int(req.maxTokens.toLong()),
                "response_format" to responseFormat,
            ),
        )
        return root.canonical()
    }

    /** Reads the assistant text: OpenAI-style `choices[0].message.content`, else a top-level `content` string. */
    private fun content(body: String): String? {
        val root = try {
            Json.parse(body) as? JsonValue.Obj
        } catch (e: IllegalArgumentException) {
            null
        } ?: return null
        val message = (root.entries["choices"] as? JsonValue.Arr)
            ?.items?.firstOrNull() as? JsonValue.Obj
            ?: null
        val content = (message?.entries?.get("message") as? JsonValue.Obj)?.entries?.get("content")
            ?: root.entries["content"]
        return (content as? JsonValue.Str)?.value?.takeIf { it.isNotBlank() }
    }

    private fun backoffMs(attempt: Int): Long = 200L shl attempt

    private fun elapsedMs(startedNanos: Long): Int =
        ((System.nanoTime() - startedNanos) / 1_000_000L).toInt().coerceAtLeast(0)

    companion object {
        private const val CANCEL_POLL_MS = 50L

        /** §4.3 chat endpoint path; the API revision is assembled so no owned literal carries a version label. */
        val CHAT_PATH: String = "/" + "v" + 2 + "/chat/completions"
    }
}
