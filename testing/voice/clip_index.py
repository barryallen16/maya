"""Reference for the Sarvam mock (offline CI replay of realtime STT): tells which clip Maya is
streaming, and when a server with silence_duration_ms=1000 would send each final.

The debug voice input streams each clip's exact PCM bytes (after lead silence, before any
normalization), so the mock can recognise a clip by an exact byte window, with no app change and
no transcript in the logs. Self-test: python3 clip_index.py
"""
import json, os, struct, sys, wave

HERE = os.path.dirname(os.path.abspath(__file__))
CLIPS = os.path.join(HERE, "clips")
VOICED = 500          # same amplitude threshold as the debug VoiceInput
WINDOW = 1024         # bytes (32 ms) taken from the clip's first voiced sample
SERVER_SILENCE_MS = 1000
SERVER_LATENCY_MS = 280  # measured on the emulator: final median 1280 ms after speech end


def pcm_of(path):
    with wave.open(path) as w:
        assert (w.getnchannels(), w.getsampwidth(), w.getframerate()) == (1, 2, 16000), path
        return w.readframes(w.getnframes())


def voiced_spans(pcm, min_gap_ms=SERVER_SILENCE_MS):
    """Speech spans in ms, split where the silence is at least min_gap_ms (a server sentence break)."""
    s = struct.unpack("<%dh" % (len(pcm) // 2), pcm)
    voiced = [i for i, v in enumerate(s) if abs(v) > VOICED]
    if not voiced:
        return []
    spans, start, prev = [], voiced[0], voiced[0]
    for i in voiced[1:]:
        if (i - prev) / 16 >= min_gap_ms:
            spans.append((start / 16, prev / 16))
            start = i
        prev = i
    spans.append((start / 16, prev / 16))
    return spans


def load_index(clips_dir=CLIPS):
    index = {}
    for name in sorted(os.listdir(clips_dir)):
        if name.endswith(".wav") and not name.startswith("part_"):
            pcm = pcm_of(os.path.join(clips_dir, name))
            first = next(i for i in range(0, len(pcm) - 1, 2) if abs(struct.unpack_from("<h", pcm, i)[0]) > VOICED)
            index[name] = {"pcm": pcm, "window": pcm[first:first + WINDOW], "first_voiced_byte": first}
    return index


def identify(stream, index):
    """The clip whose first voiced window appears in the streamed bytes, or None (yet)."""
    hits = [name for name, c in index.items() if stream.find(c["window"]) >= 0]
    return hits[0] if len(hits) == 1 else None


def finals_timeline(name, index, stream_offset_ms):
    """Times (ms from stream start) at which the mock should send transcript.final, one per sentence."""
    c = index[name]
    return [round(stream_offset_ms + end + SERVER_SILENCE_MS + SERVER_LATENCY_MS) for _, end in voiced_spans(c["pcm"])]


def self_test():
    index = load_index()
    lead = b"\x00\x00" * 16 * 400  # 400 ms, as the debug input's default lead_ms
    ok = True
    for name, c in index.items():
        stream = lead + c["pcm"] + b"\x00\x00" * 16 * 1500
        found, upto = None, 0
        for upto in range(4096, len(stream) + 4096, 4096):  # the recorder's 128 ms chunks
            found = identify(stream[:upto], index)
            if found:
                break
        offset_ms = len(lead) / 32
        finals = finals_timeline(name, index, offset_ms)
        good = found == name
        ok &= good
        print(f"{'ok ' if good else 'BAD'} {name:<28} identified after {upto / 32:.0f} ms of stream, "
              f"sentences={len(finals)} finals_at_ms={finals}")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(self_test())
