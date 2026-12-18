# Wild Shield

Real-time AI-powered scam call detection across an Android app and a FastAPI backend.

## Structure

- `app/` — Kotlin + Jetpack Compose Android client
- `Backend/` — FastAPI WebSocket server and audio inference pipeline
- `models/`, `saved_models/`, `tflite_models/` — Trained models
- `scam_detection/` — Offline feature extraction pipeline

## Quick Start

### Backend

```bash
cd Backend
uv sync
python auth_server.py   # port 3000 (auth & contacts)
python newServer.py     # port 8000 (audio ML WebSocket)
```

For a USB-connected phone using `127.0.0.1`, forward both ports:

```bash
adb reverse tcp:3000 tcp:3000
adb reverse tcp:8000 tcp:8000
```

### Android

Open `WILD-SHIELD-main` in Android Studio, configure `WILD_SHIELD_AUTH_BASE_URL` and `WILD_SHIELD_WS_URL` in `gradle.properties` if needed, sync Gradle, and run `app`.
