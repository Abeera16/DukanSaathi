# DukanSaathi (Android, Kotlin + Jetpack Compose)

Offline-first assistant for Pakistani kiryana shopkeepers. The app works fully on-device (Room);
a backend is optional and plugs in through a separate API layer.

## Open and run
1. Install Android Studio (Ladybug or newer) with JDK 17.
2. Open this folder. Let Gradle sync (Android Studio creates `gradlew` if missing; otherwise run `gradle wrapper`).
3. Copy `local.properties.example` to `local.properties`, set `sdk.dir`. Backend settings are optional:
   ```
   dukansaathi.apiBaseUrl=https://your-backend.example.com/
   dukansaathi.apiKey=your-key
   ```
   (or env vars `DUKANSAATHI_API_BASE_URL`, `DUKANSAATHI_API_KEY`). Left empty = offline mode.
   `local.properties` is git-ignored; no credentials live in the source.
4. Run the `app` configuration on a device/emulator (API 26+). First launch: Welcome -> Setup, or "Load demo shop" in Settings.

## Tests
```
./gradlew testDebugUnitTest          # unit tests (parser, ledger, money, validator, WhatsApp text)
./gradlew connectedDebugAndroidTest  # instrumented tests (device/emulator)
```

## Release APK
1. Create a keystore: `keytool -genkey -v -keystore dukansaathi.jks -keyalg RSA -keysize 2048 -validity 10000 -alias dukansaathi`
2. Copy `keystore.properties.example` to `keystore.properties` and fill in path/passwords/alias (git-ignored).
3. `./gradlew assembleRelease` -> `app/build/outputs/apk/release/app-release.apk`
   (Build > Generate Signed Bundle / APK also works.)

## Demo controls (Settings > Demo)
- **Run Agents Now** - reruns Restock / Collection / Lost-demand advisors.
- **Demo Date +1 Day** - moves the app clock forward a day, reruns agents, fires reminder checks.
- **Replay Audio File** - feeds a recorded audio file through the voice flow (file recognition needs Android 13+, or the backend transcribe endpoint).

## Backend contract (for your partner)
Base URL from config; header `X-Api-Key`. JSON snake_case.
- `POST v1/transactions/batch` - upload unsynced transactions (idempotent by `client_id`)
- `GET v1/insights` - server-side insights
- `POST v1/agents/run` - trigger agents
- `POST v1/speech/transcribe` - multipart audio -> transcript (optional)
See `data/remote/Dtos.kt` for exact fields. Sync runs via WorkManager (`SyncWorker`).

## Notes
- Urdu speech recognition and TTS need the Google speech/TTS Urdu voice installed.
- Notification permission is requested on Android 13+.
- The code was written without a build in the authoring environment; if Gradle reports a compile error, send it back and it will be fixed.
