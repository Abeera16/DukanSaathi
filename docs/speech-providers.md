# Speech providers for DukanSaathi (researched 28 Nov 2026)

Constraint: no self-hosted models and no paid subscriptions. Everything below has a free tier
that needs no card, and each one is optional in code (`STT_PROVIDERS` / `TTS_PROVIDERS`).
Re-check limits on each provider's pricing page before the demo, because they change often.

## Speech-to-text

| Provider | Free tier | Urdu | Code-switching (Urdu+English) | Other Pakistani languages | Biasing to shop names |
|---|---|---|---|---|---|
| **ElevenLabs Scribe** (`scribe_v2`) | Free plan; the API includes a few hours of STT per month (third-party sources disagree on the exact figure) | Yes | Good | Punjabi, Sindhi, Pashto | `keyterms` (up to 1000) |
| **Groq Whisper large-v3** | Free, no card; ~20 req/min, ~2000 req/day, ~2 h of audio per hour | Yes (needs `language=ur`, or Whisper may write Hindi in Devanagari) | OK | Punjabi, Sindhi, Pashto | `prompt` (spelling hint) |
| **Gemini Flash audio** (AI Studio key) | Free tier | Yes, via a prompt | Good (instructed to keep English words in Latin script) | Prompted: Punjabi, Saraiki, Pashto … | Names listed in the prompt |

Not used: **Gemini 3.5 Transcribe** (the dedicated model) does **not** list Urdu. **Google Cloud
Chirp 3** supports `ur-PK` but needs billing or GCP credits; add it once the credits arrive.

## Text-to-speech

| Provider | Free tier | Urdu | Other languages | Notes |
|---|---|---|---|---|
| **Uplift AI Orator** | 10 min/month, API included | Yes, natural Pakistani voices | Sindhi, Balochi (Punjabi, Pashto, Saraiki announced) | Best fit; free output has no commercial licence (fine for a hackathon demo) |
| **ElevenLabs** (`eleven_v3`) | ~10 min/month | Yes | Many | No commercial licence on free |
| **Android TextToSpeech** (on the phone) | Free, offline | Depends on the phone | Depends on the phone | Final fallback: when `audio_url` is null, speak `readback_ur_script` |

**Gemini API TTS** does not list Urdu. **Google Cloud Gemini-TTS** lists `ur-PK` (preview), but needs
billing or credits.

Cost control: TTS output is cached by `sha256(lang + text)`, so fixed phrases are paid for once.
The read-back is kept under 15 words.

## Punjabi, Saraiki and others (inclusivity bonus)
- **Understanding** is the easy part: Claude reads Punjabi (Shahmukhi or Gurmukhi), Saraiki, Sindhi
  and Pashto text. Set a shop's `languages` (e.g. `["pa", "roman_ur"]`) and Munshi writes its spoken
  replies in that language.
- **STT:** Punjabi, Sindhi and Pashto work with Scribe and Whisper (`lang` hint per shop or per request).
  Saraiki has **no commercial API**; Gemini's prompted transcription is the best free option. Open
  fine-tunes exist on Hugging Face (e.g. `themohal/saraiki-whisper-medium`, `themohal/saraiki-vits-tts`),
  but they would need hosting, which we can't do for free at useful speed. Pitch them as roadmap.
- **TTS:** Sindhi and Balochi via Uplift today; Punjabi/Saraiki when Uplift ships them. Until then, use
  Android TTS or reply in Urdu.

Sources: ElevenLabs STT/TTS API reference, ElevenLabs and Uplift pricing pages, Groq rate-limit
docs, Google AI Studio transcription and speech-generation docs, Google Cloud Gemini-TTS docs.
