# Latency: end of speech to first response

## Measured from a client in India

| Call | First byte | Total |
|---|---|---|
| TTS REST (`bulbul:v4-flash`, 3 s clip), new connection | 0.89 s | 0.98 s (DNS+TCP+TLS alone 0.41 s) |
| TTS REST, reused connection | 0.57 s | 0.84 s |
| **TTS HTTP streaming** `/text-to-speech/stream`, linear16 24 kHz | **0.30 s** | 0.48–0.56 s |
| Chat `sarvam-105b-conversations`, small prompt | 0.18 s | 0.18 s |
| Chat with `stream: true` | 0.14 s | 0.17 s |
| Planner prompt, real commands (555 runs) | — | 219–230 ms median, p90 about 340–350 ms |

All calls negotiated HTTP/2. The streaming TTS endpoint returns raw PCM about 6× faster than real time.

## Changes made

1. **Streaming TTS playback** (`voice/StreamingTts.kt`): playback starts on the first chunk through
   an `AudioTrack`.
   - If the stream fails before the end, the whole phrase is replayed over REST, so a question is
     never half-heard.
   - Finished streams are saved into the phrase cache.
2. **Shared HTTP/2 client and pre-warming** (`SarvamClient.prewarm`): a keyless GET when
   listening starts, at most once every 20 s, so the planner and TTS calls skip the connection
   handshake.
3. **Fixed phrases cached at service start**, one at a time, spaced out.
4. **Work moved off the model:** the instant rules and direct calls handle the most common commands
   with no network call at all.

## Budget (planner path)

| | Before | After |
|---|---|---|
| Silence wait (end of turn) | 0.7–1.0 s | 1.0 s (server) or 1.0–2.2 s (local, longer only after an unfinished sentence) |
| Planner | 0.2–0.6 s | about 0.2 s (warm connection) |
| First audio | 0.85–1.0 s (REST) | about 0.3–0.4 s (stream) or 0 s (cached) |
| **End of speech to first sound** | **about 1.9–2.7 s** | **about 1.3–1.6 s** |

For comparison, the earlier build's real logs show a median of 8.7 s from end of speech to result,
because every task went through the step-by-step screen agent.

## Not done

- **Speculative planning on partial transcripts.** The planner's inputs (contacts, message text)
  are exactly where partial and final transcripts differ, and read-only tools are already handled
  locally. The estimated gain is about 0.2 s, at the cost of extra rate-limited calls.
- **Chat streaming.** It saves only about 40 ms.
