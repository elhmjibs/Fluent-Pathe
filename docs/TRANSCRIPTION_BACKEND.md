# Self-Hosted Transcription Backend Contract (Whisper / faster-whisper / WhisperX)

FluentPath does **not** include a hardcoded third-party transcription server, mock transcripts, or unauthorized YouTube stream/caption scrapers.

Instead, the app ships a modular Retrofit client (`TranscriptionApiService.kt`) that connects to any **HTTPS** backend you host yourself (for example via FastAPI on a GPU server, Cloud Run, or behind a Caddy/Cloudflare HTTPS tunnel).

## Required Endpoints

All endpoints accept an optional `Authorization: Bearer <token>` header if you configure an access token in **Settings → Transcription Backend**.

### 1. Health Check — `GET /v1/health`
Response (`200 OK`):
```json
{
  "status": "ok",
  "engine": "whisperx",
  "word_alignment_available": true
}
```

### 2. Authorized Captions Lookup — `GET /v1/captions?source_url=...&language=en`
Returns existing authorized captions if available for the media URL. Return `404` if none exist (FluentPath then falls back to `POST /v1/transcribe`).

### 3. Transcribe Authorized Source — `POST /v1/transcribe`
Request JSON:
```json
{
  "source_url": "https://www.youtube.com/watch?v=VIDEO_ID",
  "engine": "whisperx",
  "align_words": true,
  "language": "en"
}
```
> Only process audio/captions that you own or are legally authorized to access. Do not bypass platform DRM or terms of service.

### 4. Transcribe Uploaded Local Audio — `POST /v1/transcribe/audio`
`multipart/form-data`:
- `file`: audio bytes (`.mp3`, `.m4a`, `.wav`, `.ogg`, `.aac`, max 50 MB)
- `engine`: `"whisperx"` | `"faster-whisper"` | `"whisper-large-v3"`
- `align_words`: `"true"` | `"false"`
- `language`: `"en"`

### Transcription Response Schema (`200 OK`)
```json
{
  "engine": "whisperx",
  "language": "en",
  "alignment_status": "ALIGNED",
  "warnings": [],
  "cues": [
    {
      "start_ms": 1000,
      "end_ms": 3400,
      "text": "Quiet resilience builds lasting fluency.",
      "words": [
        { "word": "Quiet", "start_ms": 1000, "end_ms": 1450 },
        { "word": "resilience", "start_ms": 1460, "end_ms": 2120 },
        { "word": "builds", "start_ms": 2140, "end_ms": 2500 },
        { "word": "lasting", "start_ms": 2520, "end_ms": 2920 },
        { "word": "fluency.", "start_ms": 2940, "end_ms": 3400 }
      ]
    }
  ]
}
```

### Alignment Honesty
- If WhisperX (or faster-whisper with `word_timestamps=True`) returns genuine `words` timings, FluentPath stores them in `subtitle_words` and enables **word-level highlighting**.
- If alignment fails (`alignment_status: "FAILED"` or `words: []`), FluentPath stores only the cue timestamps and displays **Sentence sync** without simulating word timings.

## Error Codes Handled by FluentPath
- `401` / `403`: Authentication failed (check Bearer token in Settings).
- `404`: No authorized captions available.
- `422`: Alignment failed.
- `502` / `503` / `504`: Backend temporarily unavailable.

## Recommended Stack
- **Python 3.11+**, **FastAPI**, **uvicorn**
- **`faster-whisper`** (`large-v3` model) for fast transcription
- **`whisperx`** for wav2vec2 phoneme-level forced alignment producing genuine word `start_ms` / `end_ms`
- **HTTPS termination**: Caddy, nginx, or Cloudflare Tunnel (required by Android's default cleartext network security policy)
