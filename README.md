# CAT-QUEST (MaoCAT): Multimodal Adaptive Mandarin Learning Platform

CAT-QUEST (in-app name **MaoCAT**) is an offline-capable gamified Mandarin learning RPG for HSK 1 through HSK 9 preparation. It pairs a native Android Kotlin client (`com.faldo.hsk_quest`), an asynchronous Python FastAPI + PostgreSQL backend, Google Gemini AI evaluation and translation services, and three on-device LiteRT (TensorFlow Lite) machine learning models.

## Key Features

- **RPG Combat & Multimodal Challenges:** Turn-based battles powered by vocabulary Reading flashcards, Chinese TTS Listening, on-device Mandarin tone/speech evaluation, Tianzige handwriting recognition, level-locked Cloze sentences for HSK 1-9, **Boss Listening Story Comprehension** (`315` HSK-style stories), and **Boss Full-Sentence Speaking** (`126` curated prompts graded via Gemini API with deterministic on-server/offline fallback).
- **AI Bidirectional Translator:** Built-in text-to-text and turn-taking voice-to-text translator supporting auto-detection across Mandarin, Indonesian, English, Japanese, and Korean with tone-colored Pinyin and TTS playback.
- **Tianzige Writing Lab, HSK 1-9 Dictionary & Live OCR:** Searchable 11,000+ word dictionary supporting Hanzi, tone-marked Pinyin, ASCII Pinyin, English meanings, stroke tracing practice, and live camera Chinese OCR (CameraX + ML Kit).
- **Tamagotchi Sanctuary, Gacha & Progression:** Collect 16 spirit beasts with passive battle buffs (`affection >= 25`), play Blackjack and Dragon's Treasure Dive, summon at the Celestial Altar (online-verified with tiered duplicate rewards), complete rotating Daily Quests, climb Bronze to Radiant weekly damage leagues, and allocate multiple stat points atomically in a single step (`/api/player/allocate-stats-batch`).
- **Dual Theme UI & Code-Based Visuals:** Ships with the Modern dark obsidian theme as default (animated pixel-art Home card backdrops, gentle top-down snowfall with a Settings toggle, native circular profile photo cropping, and active-pet avatar fallback), while keeping the classic pixel theme selectable in Settings.
- **Local-First Synchronization (Room `v7`):** Battles and action queues save instantaneously in local SQLite (`pending_battle_sync`, `pending_sync_actions`, `cached_pets`, `cached_daily_quests`) and flush sequentially to PostgreSQL with race-guarded profile refresh and manual **Sync Now** controls.

## On-Device Machine Learning Pipeline

1. **Hanzi Handwriting Classifier (`MobileNetV2`, α = 0.75)**
   - Trained on CASIA-HWDB filtered to **3,087** Simplified Hanzi classes (`96x96` grayscale input).
   - **Evaluation:** **92.67% Top-1** and **98.53% Top-5** held-out accuracy.

2. **Mandarin Pronunciation & 5-Tone Classifier (`Dual-Head ToneNet`)**
   - Architecture: `SeparableConv1D` + `BiGRU` + `CTC` phoneme/tone heads paired with a Kotlin DSP front-end (`80`-bin Log-Mel + `8`-dim `YIN-CMNDF` pitch, energy, and spectral-tilt features at `16 kHz`).
   - **Evaluation:** **90.85%** unseen-speaker 5-tone accuracy (**89.01%** zero-shot on BZNSYP), **13.4 ms** INT8 inference latency (**29.2 ms** FP16), and **99.8%** foil-word rejection in 3-tier battle grading (`EXACT_MATCH` / `TONE_LENIENT_MATCH` / `NO_MATCH`).

3. **Computerized Adaptive Testing (CAT) Scheduler (`Multi-Task MLP`)**
   - Compact **3.4K-parameter** (`16 KB` TFLite) model predicting recall probability and memory half-life to target the **70-75% Flow Zone**.
   - **Evaluation:** **ROC-AUC 0.7418**, outperforming the rule-based Shuffle-Bag baseline across `1,000` paired simulations (**+15.09%** Flow Zone time, **+4.78%** 72-hour retention).

## Tech Stack

| Layer | Technologies |
|---|---|
| **Mobile Client** | Kotlin, Java 17, MVVM, ViewBinding, Coroutines, Room `v7` (KSP), Retrofit 3 + Gson, DataStore, Glide, CameraX, ML Kit Chinese OCR, LiteRT |
| **Backend API & AI** | Python 3.11, FastAPI `0.115.12`, Uvicorn, Async SQLAlchemy `2.0`, `asyncpg`, Pydantic, JWT (`python-jose` + `bcrypt`), Google Gemini API (`google-genai`) |
| **Database & Hosting** | PostgreSQL (`postgres:16-alpine`), Caddy 2 (Auto-HTTPS), Docker Compose (GCP `e2-micro` ready + optional `DATABASE_SSL_MODE=require` for external SSL) |

## Quick Start

- **Production VM (Docker Compose + Caddy Auto-HTTPS):**
  ```bash
  cd hsk_python_backend
  cp .env.example .env   # Fill secrets & strong alphanumeric POSTGRES_PASSWORD
  docker compose up -d --build
  ```
- **Local Python Backend (`hsk_python_backend/`):**
  ```powershell
  Set-Location "hsk_python_backend"
  pip install -r requirements.txt
  python -m uvicorn main:app --reload --host 0.0.0.0 --port 8000
  python -m unittest discover -s tests -v
  ```
- **Android Client (`hsk_android_app/`):**
  ```powershell
  Set-Location "hsk_android_app"; .\gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest
  ```
  By default, Android connects to `https://catquest.duckdns.org/`. For local laptop/ngrok debugging without editing tracked files, add `CATQUEST_DEBUG_BASE_URL=https://your-local-tunnel/` in `hsk_android_app/local.properties` or use the in-app Dev Mode server override.

## Repository Structure

Legacy repository and package directory names are kept intact in code:

```text
HSK_Quest/
├── docs/                 # Companion spirit buff reference (PET_BUFFS.md)
├── hsk_android_app/      # Kotlin Android client (com.faldo.hsk_quest), ML engines, Room v7
└── hsk_python_backend/   # FastAPI routers, async SQLAlchemy models, AI/combat services,
                          # Dockerfile, docker-compose.yml, Caddyfile, and .env.example
```
