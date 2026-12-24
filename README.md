<p align="center">
  <img src="design/brand/logo/relay-mark-original.png" alt="Relay logo: two figures in motion, one reaching back to pull the other forward" width="180">
</p>

<h1 align="center">Relay</h1>

<p align="center"><strong>The ability to see a screen should never decide who can use technology.</strong></p>

Relay is a voice-first accessibility assistant designed for Android, Windows and macOS. It helps blind and visually impaired users interact with their devices through speech, understand what is on the screen, and request actions without relying on visual controls.

It checks what changed after an action and asks for approval before consequential actions. See the release status below for what has been tested on each platform.

## Status

**v0.1.1 available (Android APK, Windows installer, and Web Dashboard).** Android voice control and on-device execution have been tested on a real device (Moto G82 5G). Every feature's real, per-platform status is tracked in [`docs/FEATURE_MATRIX.md`](docs/FEATURE_MATRIX.md), and every claim of progress is backed by evidence in [`docs/PROGRESS.md`](docs/PROGRESS.md).

## 🚀 Try Relay Now (Phone or Laptop)

| Platform | How to try | Link |
|---|---|---|
| **📱 Android Phone (8.0+)** | Tap on your phone to download & install the APK | [**Download Relay v0.1.1 APK**](https://github.com/nagasaipradhyumnapoola/relay_apk/releases/download/v0.1.1/Relay-0.1.1-android-debug.apk) |
| **📦 All Releases & Windows** | View release notes, APK, Windows `.exe`, and SHA-256 checksums | [**GitHub Releases (v0.1.1)**](https://github.com/nagasaipradhyumnapoola/relay_apk/releases/tag/v0.1.1) |
| **💻 Laptop (Docker Web App)** | Run `docker compose up --build` and open `http://localhost:3000` | See [Docker Quickstart](#-on-your-laptop-one-command-docker) below |

---

### 📱 On Your Android Phone (8.0+)

> **Opening this page on your phone?** Tap here to download directly:
> 👉 [**Relay-0.1.1-android-debug.apk**](https://github.com/nagasaipradhyumnapoola/relay_apk/releases/download/v0.1.1/Relay-0.1.1-android-debug.apk)

1. **Download the APK** from the link above (or from the [v0.1.1 Release page](https://github.com/nagasaipradhyumnapoola/relay_apk/releases/tag/v0.1.1)).
2. Allow **Install unknown apps** for your browser in **Settings → Apps → Special app access**.
3. Open the downloaded APK and tap **Install** *(debug-signed builds show an expected unknown-source warning — tap Install anyway)*.
4. Enable **Relay** in **Settings → Accessibility**.
5. Press **Volume Up + Volume Down** together to start talking!

---

### 💻 On Your Laptop (One-Command Docker)

Start the Relay Web Dashboard (download hub + interactive AI command planner) with a single command:

```bash
git clone https://github.com/nagasaipradhyumnapoola/relay_apk.git
cd relay_apk
docker compose up --build
```

Then open **http://localhost:3000** in your browser.

- **No API keys or `.env` file needed:** The app starts and displays its main screen immediately out of the box.
- **Optional keys:** Copy `.env.example` to `.env` if you want to add `SARVAM_API_KEY` (for live AI command planning) or `GITHUB_TOKEN`. Without `SARVAM_API_KEY`, the live demo cleanly displays a *"Key not set"* message while every other feature works normally.

## Principles

- **Standalone and offline-first.** Each app is complete on its own device and useful with no internet, no account and no API key. Pairing devices and cloud providers only add to it.
- **You stay in control.** The AI proposes; a deterministic policy on your device decides. Anything consequential — sending, paying, deleting — is read back and confirmed first.
- **Bring your own intelligence.** Mix local models with providers you choose (Sarvam, OpenAI, Anthropic, Gemini, ElevenLabs, Wispr Flow and more), using your own keys kept in your OS's secure storage.
- **Built for India's languages.** English, Hindi, Telugu, Tamil, Kannada, Malayalam, Marathi, Bengali, Gujarati, Punjabi and Odia — including mixed speech like Hinglish.
- **Never fakes it.** No pretend features, no invented results, no bypassing your OS's security.

## Repository

| Path | What lives there |
|---|---|
| [`apps/`](apps) | Native apps: Android (Kotlin/Compose), Windows (C#/WinUI 3), macOS (Swift/SwiftUI) |
| [`core/`](core) | `relay-core`, the shared deterministic Rust core |
| [`shared/contracts/`](shared/contracts) | Versioned JSON Schemas shared by every language |
| [`design/`](design) | Design tokens, logo and fonts |
| [`providers/`](providers), [`inference/`](inference) | Cloud provider adapters and local inference |
| [`backend/`](backend) | Relay Web Dashboard (Node/Express UI, release hub, and live AI command demo) |
| [`docker-compose.yml`](docker-compose.yml) | One-command Docker setup exposing the web dashboard on port `3000` |
| [`docs/`](docs) | Spec, architecture, matrices, security model, ADRs |

## Documentation

- [Product directive](docs/PRODUCT_SPEC.md) · [Architecture](docs/ARCHITECTURE.md) · [Implementation plan](docs/IMPLEMENTATION_PLAN.md)
- [Feature matrix](docs/FEATURE_MATRIX.md) · [Platform matrix](docs/PLATFORM_MATRIX.md) · [Test matrix](docs/TEST_MATRIX.md)
- [Security model](docs/SECURITY_MODEL.md) · [Accessibility spec](docs/ACCESSIBILITY_SPEC.md) · [Design system](docs/DESIGN_SYSTEM.md)
- [Providers](docs/PROVIDER_MATRIX.md) · [Languages](docs/LANGUAGE_MATRIX.md) · [Device mesh](docs/DEVICE_MESH_SPEC.md) · [Contracts](docs/API_CONTRACTS.md)
- [Known limitations](docs/KNOWN_LIMITATIONS.md) · [Release checklist](docs/RELEASE_CHECKLIST.md) · [Decisions](docs/adr)

## Building

Build instructions are added per platform as each one is verified to build — see [`docs/PROGRESS.md`](docs/PROGRESS.md).

## Licence

No licence has been chosen yet. Until one is, all rights are reserved by the author.
