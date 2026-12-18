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
python newServer.py
```

Server runs on `http://localhost:8000` (WebSocket: `/ws/audio`, health check: `/health`).

### Android

Open `WILD-SHIELD-main` in Android Studio, configure `WILD_SHIELD_AUTH_BASE_URL` and `WILD_SHIELD_WS_URL` in `gradle.properties` if needed, sync Gradle, and run `app`.
