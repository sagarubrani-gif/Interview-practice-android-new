package com.interviewpractice.app.data.ai

import okhttp3.ResponseBody
import okio.BufferedSource

/**
 * Minimal server-sent event line reader.
 *
 * OkHttp has no built-in SSE client (that is Retrofit/OkHttp-adjacent tooling this project
 * deliberately does not depend on — see ADR-004), so events are parsed directly off the response
 * body's [BufferedSource]. The SSE wire format used by every provider here is the same: lines of
 * `data: {json}` separated by blank lines, terminated by a line whose data is the literal string
 * `[DONE]`.
 *
 * This is intentionally not a general SSE parser — it does not handle `event:`/`id:` fields or
 * multi-line data, because none of OpenAI, Anthropic, or Gemini's streaming APIs use them for chat
 * completions.
 */
object SseReader {

    /**
     * Reads [body] line by line, invoking [onData] with the JSON payload of each `data:` line.
     * Returns normally when the stream ends or a `[DONE]` sentinel is read. Blocks the calling
     * thread, so callers are expected to run this from a background dispatcher.
     */
    fun read(body: ResponseBody, onData: (String) -> Unit) {
        val source: BufferedSource = body.source()
        while (!source.exhausted()) {
            val line = source.readUtf8Line() ?: break
            if (!line.startsWith("data:")) continue

            val payload = line.removePrefix("data:").trim()
            if (payload.isEmpty()) continue
            if (payload == "[DONE]") return

            onData(payload)
        }
    }
}
