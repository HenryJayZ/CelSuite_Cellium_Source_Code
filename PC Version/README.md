<div align="center">

<img src="icon.webp" alt="CelSuite Logo" width="130" height="130" />

# CelSuite - Cellium

**Offline Local LLM Studio, Desktop Voice Companion & Multi-Model Orchestrator with 1,520 Procedural Dot-Matrix Expressions.**

[![Release](https://img.shields.io/github/v/release/HenryJayZ/CelSuite_Cellium?style=for-the-badge&color=9333ea)](https://github.com/HenryJayZ/CelSuite_Cellium/releases/latest)
[![Platform](https://img.shields.io/badge/Platform-Android%20%7C%20Windows%20%7C%20Linux-blue?style=for-the-badge)](#-downloads--releases)
[![GUI](https://img.shields.io/badge/GUI-PySide6%20LGPL-success?style=for-the-badge)](https://www.qt.io/qt-for-python)
[![Android](https://img.shields.io/badge/Android-Kotlin%20Native-orange?style=for-the-badge)](https://developer.android.com/kotlin)
[![License](https://img.shields.io/badge/License-MIT-purple?style=for-the-badge)](LICENSE)

<br/><br/>

<img src="banner.webp" alt="CelSuite Cellium Banner" width="100%" style="border-radius: 14px; max-width: 820px;" />

<br/>

</div>

---

## 🌟 Overview

**CelSuite - Cellium** is an offline-first, private AI assistant and desktop companion that combines the power of modern Large Language Models with a living, expressive procedural dot-matrix avatar. Engineered for both high-end workstations and low-power laptops, Cellium seamlessly bridges cloud intelligence (Gemini, Groq, DeepSeek, Cerebras, OpenRouter) and local offline inference (`llama.cpp` GGUF) with zero telemetry and zero cloud lock-in.

---

## 📦 Downloads & Releases

All desktop packages and mobile clients are built automatically in the cloud via GitHub Actions.

👉 **[Download the Latest Release](https://github.com/HenryJayZ/CelSuite_Cellium/releases/latest)**

| Platform | Edition | Format | Compression | Description |
| :--- | :--- | :--- | :--- | :--- |
| 📱 **Android** | Native Kotlin Client | `.apk` | Universal APK | Full mobile chat, Live Call, 1,520 expression avatar studio |
| 🪟 **Windows** | Standalone Folder | `.7z` | Ultra LZMA2 | Maximum compression archive for Windows 10/11 |
| 🪟 **Windows** | Standalone Folder | `.zip` | Standard Deflate | Instant extraction folder with native MSVC runtime |
| 🪟 **Windows** | Portable Single-File | `.exe` | Portable Onefile | Zero-install standalone executable |
| 🐧 **Linux PC** | Portable AppImage | `.AppImage` | Single File | Native PySide6 desktop build with bundled Qt, Python & avatar archive (`chmod +x` and launch) |
| 🐧 **Linux** | Standalone Folder | `.7z` | Ultra LZMA2 | Linux distribution with all bundled Qt and ONNX shared libraries |
| 🐧 **Linux** | Standalone Folder | `.zip` | Standard Deflate | Standard portable distribution folder |
| 🐧 **Linux** | Portable Single-File | `.bin` | Portable Onefile | `chmod +x` and launch directly |

---

## ✨ Key Features

- ☁ **Kolab / KCT Embedded:** Launch and drive a private Kaggle box with a real OpenCode TUI, files, git, chats, quota, live box vitals, draggable floating Fullscreen/Fill controls, and persistent box-side checkpoints - right inside Cellium. New KCT tunnel stack: Cloudflare Quick Tunnel with end-to-end SSH probing, rootless userspace Tailscale with browser account sign-in, plus sshx and Pinggy fallbacks.
- 🎭 **Arena Multi-AI Group Chat:** 2-8 AIs debate/brainstorm with pause/resume, mid-conversation injection, persona switching, saved arenas and JSON/Markdown export.
- 🎨 **Illume Studio:** Multi-provider image studio (Kaggle GPU, Pollinations, AI Horde, HuggingFace, OpenAI, Custom) with prompt enhancement, batch/seed, sticky styles and a local gallery.
- 🌐 **255-Provider Catalog:** Key-first live model fetching plus keyless Pollinations/AI Horde/local endpoints, AI-native `/web` search (Exa, Tavily, Parallel, Firecrawl, TinyFish + news/Bing/DDG), URL reader, custom prompt templates and full JSON backup/restore.
- 🌀 **1,520 Procedural Dot-Matrix Expressions:** 760 Female + 760 Male animations with real-time synchronized blinking, eye tracking, and emotional reactions across 10 modifier styles.
- 📞 **CelAS Live Voice Companion:** Full-screen voice calls with real-time mic-energy metering (VAD), live transcripts, and animated avatar mouth synchronization.
- 🧠 **Collapsible Reasoning Accordions:** Dynamic `<think>` token extraction with interactive 1-click folding cards that keep chat histories neat and readable.
- 🌐 **Unified Multi-Provider Cloud Hub:** First-class support for 11 providers (Google Gemini, Groq, DeepSeek, Cerebras, OpenRouter, SambaNova, Mistral, Together AI, Fireworks AI, SiliconFlow, and Custom OpenAI endpoints).
- 📁 **Offline GGUF Beast Mode:** Run local language models completely offline with zero internet access, customizable GPU layers, context windows, and thread allocation.
- 🐾 **Floating Desktop Companion (Pet Mode):** Always-on-top, frameless desktop avatar that stays on your screen, reacts to your typing, and displays speech bubbles.
- 🎨 **Liquid Glass Aesthetics:** Production-grade glassmorphism, dynamic wallpaper tinting, neon glow dividers, and custom typography.
- 🛡️ **LGPL Compliance:** Built on PySide6 (The Qt Company official LGPL framework).

---

## 🚀 Architecture

```
User Voice / Text Input                       Cellium Core Engine
       │                                                 │
       ├──── Mic-Energy VAD / Speech-to-Text ───────────>│  (Whisper / Web STT)
       │                                                 │
       │<─── Model Dispatch & Stream Handler ────────────┤  (Cloud API / Local GGUF)
       │                                                 │
       ├──── First-Line Mood Contract Extraction ───────>│  (Avatar Reacts Instantly)
       │                                                 │
       ├──── Thought Tag Parser (<think>...</think>) ───>│  (Collapsible Cards)
       │                                                 │
       └──── Text-to-Speech & Phoneme Sync ─────────────>│  (Kokoro / Neural TTS)
```

---

## 🛠️ Quick Setup

### 📱 Android Setup:
1. Download `Cel.Cellium-v2612.22.1-arm64-v8a-release.apk` from the Releases page.
2. Install the APK on your device (grant microphone and overlay permissions).
3. Enter your API key in **Model Hub** or message `/key <gemini_api_key>` in chat.

### 💻 PC Setup (Windows / Linux):
1. Download `CelSuite.Cellium-v2612.22.1-Linux-x86_64.AppImage` from the Releases page (or the standalone archive when available).
2. Make it executable and launch: `chmod +x CelSuite.Cellium-v2612.22.1-Linux-x86_64.AppImage && ./CelSuite.Cellium-v2612.22.1-Linux-x86_64.AppImage`.
3. Chat, customize your avatar, or switch to Live Call mode.

---

## 📜 Changelog

See [CHANGELOG.md](CHANGELOG.md) for full version history and release notes.

---

## 📄 License

Distributed under the MIT License. See `LICENSE` for more information.

---

<div align="center">

<img src="banner_footer.webp" alt="CelSuite Cellium Footer" width="100%" style="border-radius: 14px; max-width: 820px;" />

<sub>Part of the <b>CelSuite</b> ecosystem - programs you didn't know you needed. Built with ❤️ by HenryJayz.</sub>

</div>
