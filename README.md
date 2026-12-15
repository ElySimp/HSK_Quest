<div align="center">

<img src="docs/media/maocat_banner.svg" alt="MaoCAT (CAT-QUEST) Banner" width="100%" />

<br />
<br />

**A free, offline-first Android RPG that turns HSK 1-9 Mandarin mastery into monster battles — powered by 3 on-device LiteRT neural models, live Camera OCR, and hybrid AI speaking feedback.**

<br />

[![Latest Release](https://img.shields.io/github/v/release/ElySimp/HSK_Quest?color=2DD4BF&label=release&style=flat-square)](https://github.com/ElySimp/HSK_Quest/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/ElySimp/HSK_Quest/total?color=E5BE70&style=flat-square)](https://github.com/ElySimp/HSK_Quest/releases)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/ElySimp/HSK_Quest/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-94A3B8?style=flat-square)](LICENSE)
[![Kotlin](https://img.shields.io/badge/Kotlin-Android-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](#tech-stack)
[![FastAPI](https://img.shields.io/badge/FastAPI-Backend-009688?style=flat-square&logo=fastapi&logoColor=white)](#tech-stack)
[![LiteRT](https://img.shields.io/badge/LiteRT-On--Device%20AI-FF6F00?style=flat-square&logo=tensorflow&logoColor=white)](#on-device-ai)

<br />

<a href="https://github.com/ElySimp/HSK_Quest/releases/latest">
  <img src="https://img.shields.io/badge/DOWNLOAD_ANDROID_APK_(FREE)-v1.0.1-2DD4BF?style=for-the-badge&logo=android&logoColor=0B0E14&labelColor=E5BE70" alt="Download MaoCAT APK" />
</a>

<br />
<br />

[Screenshots](#screenshots) · [Why MaoCAT?](#why-maocat) · [Features](#features) · [On-Device AI](#on-device-ai) · [Architecture](#architecture) · [Install](#install) · [Self-Hosting](#self-hosting)

</div>

---

<h2 id="screenshots">Screenshots</h2>

<p>Real in-app captures running the Obsidian Glass (Modern) theme on Android (switchable to Classic Pixel RPG in Settings):</p>

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/media/01_home.jpg" width="230" alt="MaoCAT Home Sanctuary" /><br />
      <b>Home Sanctuary</b><br />
      <sub>Active spirit companion, vitality, and Study Studio shortcuts</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/media/02_realms.jpg" width="230" alt="9 HSK Realms World Map" /><br />
      <b>9 HSK Realms (81 Stages)</b><br />
      <sub>Sequential encounters with Gatekeeper Boss skip &amp; cloud sync</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/media/03_battle_writing.jpg" width="230" alt="Tianzige Handwriting Battle" /><br />
      <b>Handwriting Combat</b><br />
      <sub>On-device MobileNetV2 recognizes 3,087 Hanzi offline</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/media/04_boss_speaking.jpg" width="230" alt="Boss Full-Sentence Speaking Trial" /><br />
      <b>Boss Speaking Trial</b><br />
      <sub>126 full-sentence prompts graded via Gemini + offline fallback</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/media/05_study_studio.jpg" width="230" alt="HSK 1-9 Study Studio & Tone AI" /><br />
      <b>Study Studio &amp; Tone AI</b><br />
      <sub>11,000+ words, weak-word tracker, TTS &amp; Tianzige tracing</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/media/06_celestial_summon.jpg" width="230" alt="Celestial Shrine Gacha" /><br />
      <b>Celestial Shrine</b><br />
      <sub>16 spirit beasts with passive battle buffs at 25+ affection</sub>
    </td>
  </tr>
</table>

---

<h2 id="why-maocat">Why MaoCAT?</h2>

Most Mandarin apps lock HSK 4-9 content, handwriting, or speaking evaluation behind monthly subscriptions. **MaoCAT (`CAT-QUEST`)** puts the entire HSK 1-9 curriculum and its core AI evaluators directly on your phone:

| What You Usually Get Elsewhere | What MaoCAT Gives You |
|---|---|
| HSK 1-2 free, then **$10-$20/mo paywall** | **Full HSK 1-9 free**, zero ads, no energy timers |
| Cloud-only speech/writing checks that break offline | **3 on-device LiteRT models** (handwriting, 5-tone pronunciation, CAT scheduler) |
| Passive multiple-choice drills | **RPG Boss trials**: 126 full-sentence Speaking prompts + 315 HSK-style Listening stories |
| Separate apps for dictionary, flashcards & OCR | **All-in-one Study Studio**: 11,000+ words, Weak Words tracker, Live Camera OCR & 5-language AI Translator |
| Lose progress when switching devices | **Offline-first Room `v7`** with sequential outbox sync & permanent cloud World Map progress |
| Closed-source & proprietary | **MIT Open Source** — self-hostable FastAPI + PostgreSQL backend included |

---

<h2 id="features">Core Features</h2>

### 01 · RPG Combat & Multimodal Trials
- **9 Realms × 9 Encounters (81 Stages):** Each HSK level features 4 Normal battles, 4 Elite trials, and an Organic Gatekeeper Boss.
- **4 Challenge Modalities:** Reading flashcards, Mandarin TTS Listening, **Tianzige Handwriting**, and **On-Device Speaking**.
- **Boss & Elite Depth:** Level-locked HSK 1-9 Cloze sentences, **315 Boss Listening Dialogue Stories**, and **126 Full-Sentence Speaking Prompts** graded by Gemini API with instant deterministic offline fallback.
- **Tactical Controls:** Crit answer time windows, mute/skip speaking cooldowns when in public, and in-battle potion/food satchel.

### 02 · Smart Study Studio
- **11,000+ HSK 1-9 Dictionary:** Search by Hanzi, tone-marked Pinyin, ASCII Pinyin, or English meaning; inspect weak words automatically surfaced from battle mistakes.
- **Standalone Writing & Tone Lab:** Trace characters on a Tianzige grid or test 5-tone pronunciation anytime without entering combat.
- **Hanzi Lens (Live Camera OCR):** Point your camera at signs, books, or screens (CameraX + ML Kit Chinese OCR) and tap any character to look up meanings and tones.
- **AI Bidirectional Translator:** Text-to-text and turn-taking voice translation across Mandarin, Indonesian, English, Japanese, and Korean with tone-colored Pinyin and TTS playback.

### 03 · Sanctuary, Progression & Mini-Games
- **16 Spirit Companions:** Summon at the Celestial Shrine (diamond gacha with tiered duplicate rewards); reach `affection >= 25` to unlock passive combat buffs (`+ATK`, `Shield`, `Crit Window Extender`, `Heal on Crit`, `Revive`).
- **Companion Mini-Games:** Bond and earn coins playing **Lucky Blackjack 21** and **Dragon's Treasure Dive**.
- **RPG Economy & Leagues:** Spend coins at the Merchant Market, claim rotating Daily Quests, climb **Bronze -> Radiant** weekly damage leagues, and allocate multiple stat points atomically (`STR`, `DEX`, `DEF`, `VIT`).

### 04 · Local-First Architecture & Dual Theme
- **Zero-Loss Offline Play:** Battles, XP, coins, quests, and pet actions write to local Room SQLite (`pending_battle_sync`, `pending_sync_actions`) and flush cleanly in order once back online, including **permanent cloud World Map unlock sync**.
- **Two Complete UI Themes + Built-in Updater:** Ships with **Obsidian Glass (Modern)** (gentle snowfall toggle, circular avatar cropper, ambient realm palettes) while keeping **Legacy Imperial RPG** selectable in Settings, plus an automatic **GitHub Releases updater** (`Install Here` or `Open GitHub`).

---

<h2 id="on-device-ai">On-Device Machine Learning Pipeline</h2>

All three core AI engines run natively inside the Android app via **LiteRT (`com.google.ai.edge.litert`)** for zero cloud latency during drills:

| Model | Architecture | Role in App | Verified Benchmark |
|---|---|---|---|
| **Hanzi Classifier** | `MobileNetV2` (`α = 0.75`, `96×96` gray) | Grades freehand Tianzige strokes across **3,087** Simplified Hanzi | **92.67%** Top-1 · **98.53%** Top-5 accuracy (CASIA-HWDB) |
| **Pronunciation & 5-Tone** | `Dual-Head ToneNet` (`SeparableConv1D` + `BiGRU` + `CTC`) + `80`-Mel & `YIN` DSP | Evaluates spoken Mandarin tones & rejects wrong syllables (`EXACT` / `LENIENT` / `NO_MATCH`) | **90.85%** unseen-speaker accuracy (**89.01%** BZNSYP) · **13.4 ms** INT8 · **99.8%** foil rejection |
| **CAT Adaptive Scheduler** | `Multi-Task MLP` (`3.4K` params, `16 KB` TFLite) | Predicts recall probability & memory half-life to keep questions in the **70-75% Flow Zone** | **0.7418** ROC-AUC · **+15.09%** Flow Zone time · **+4.78%** 72h retention (`1,000` sims vs Shuffle-Bag) |

---

<h2 id="architecture">Architecture</h2>

```mermaid
flowchart LR
    subgraph Android["Android Client (Kotlin · MVVM)"]
        UI["Obsidian & Legacy UI<br/>Battle · Studio · Sanctuary"]
        ML["3 On-Device LiteRT Models<br/>Handwriting · ToneNet · CAT<br/>+ CameraX / ML Kit OCR"]
        DBLocal["Room v7 SQLite<br/>Local-First Outbox & Stage Cache"]
        Updater["In-App Updater<br/>GitHub Releases API"]
        UI --> ML
        UI --> DBLocal
    end

    subgraph Cloud["Self-Hosted Backend (GCP e2-micro · Docker Compose)"]
        Caddy["Caddy 2<br/>Auto-HTTPS (TLS)"]
        API["FastAPI (Async Python 3.11)<br/>Auth · Combat · Gacha · Quests"]
        PG[("PostgreSQL 16<br/>Stats · Pets · user_stage_progress")]
        Caddy --> API
        API --> PG
    end

    Gemini["Google Gemini API<br/>Boss Speaking Eval & AI Translator"]
    GH["GitHub Releases CDN<br/>Signed APK Hosting"]

    DBLocal <-->|"HTTPS JSON Sync"| Caddy
    API <-->|"Text & Voice Prompts"| Gemini
    Updater -.->|"Zero-Backend APK Download"| GH
```

---

<h2 id="install">Install on Android</h2>

1. Download the latest **`MaoCAT-v1.0.1-android-release.apk`** from [**GitHub Releases**](https://github.com/ElySimp/HSK_Quest/releases/latest) (~49.5 MB single APK — works on both 64-bit `arm64-v8a` and 32-bit `armeabi-v7a` Android 8.0+ devices).
2. Tap the downloaded APK and allow **"Install unknown apps"** when Android prompts (standard for apps distributed outside the Play Store).
3. Launch **MaoCAT**, create an account (or play offline-first), and future updates will appear automatically under **Settings -> App Updates** with **Install Here** and **Open GitHub** options.

---

<details>
<summary id="tech-stack"><strong>Tech Stack</strong></summary>

| Layer | Technologies |
|---|---|
| **Mobile Client** | Kotlin, Java 17, MVVM, ViewBinding, Coroutines, Room `v7` (KSP), Retrofit 3 + Gson, OkHttp, DataStore, Glide, CameraX, ML Kit Chinese OCR, LiteRT |
| **Backend API & AI** | Python 3.11, FastAPI `0.115.12`, Uvicorn (`--workers 1`), Async SQLAlchemy `2.0`, `asyncpg`, Pydantic, JWT (`python-jose` + `bcrypt`), Google Gemini API (`google-genai`) |
| **Database & Hosting** | PostgreSQL (`postgres:16-alpine`), Caddy 2 (`caddy:2-alpine` Auto-HTTPS), Docker Compose (1 GB RAM tuned + optional `DATABASE_SSL_MODE=require` for external SSL) |

</details>

<details>
<summary id="self-hosting"><strong>Self-Hosting &amp; Local Development</strong></summary>

### 1. Production VM Deployment (Docker Compose + Caddy Auto-HTTPS)

Runs comfortably inside a **1 GB RAM + 2 GB Swap** Linux VM (`e2-micro` tested):

```bash
cd hsk_python_backend
cp .env.example .env   # Fill secrets & strong alphanumeric POSTGRES_PASSWORD
docker compose up -d --build
```

### 2. Local Python Backend &amp; Tests

```powershell
Set-Location "hsk_python_backend"
pip install -r requirements.txt
python -m uvicorn main:app --reload --host 0.0.0.0 --port 8000
python -m unittest discover -s tests -v
```

### 3. Android Build &amp; Signing

```powershell
Set-Location "hsk_android_app"
.\gradlew.bat --no-daemon :app:compileDebugKotlin :app:testDebugUnitTest
```

- By default, Android points to `https://catquest.duckdns.org/`. For local/ngrok testing without modifying tracked files, add `CATQUEST_DEBUG_BASE_URL=https://your-local-url/` in `hsk_android_app/local.properties` or use Settings Dev Mode.
- For signed release builds (`:app:assembleRelease`), add `CATQUEST_STORE_FILE`, `CATQUEST_STORE_PASSWORD`, `CATQUEST_KEY_ALIAS`, and `CATQUEST_KEY_PASSWORD` to `hsk_android_app/local.properties`.

</details>

<details>
<summary><strong>Repository Structure</strong></summary>

```text
HSK_Quest/
├── docs/
│   ├── PET_BUFFS.md          # Canonical 16 spirit beast buff specifications
│   └── media/                # README SVG banner and curated app screenshots
├── hsk_android_app/          # Kotlin Android client (com.faldo.hsk_quest), LiteRT models, Room v7
└── hsk_python_backend/       # FastAPI server, async SQLAlchemy models, AI services,
                              # Dockerfile, docker-compose.yml, Caddyfile, and .env.example
```

</details>
