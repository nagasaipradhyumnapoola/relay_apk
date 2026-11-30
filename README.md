<p align="center">
  <img src="design/brand/logo/relay-mark-original.png" alt="Relay logo: two figures in motion, one reaching back to pull the other forward" width="180">
</p>

<h1 align="center">Relay</h1>

<p align="center"><strong>The ability to see a screen should never decide who can use technology.</strong></p>

Relay is an accessibility-first, voice-native intelligence layer for **Android, Windows and macOS**. It listens, perceives what is on screen, understands what you want, notices what changed, and carries out actions you authorize — then checks that they actually worked. It is built first for blind and visually impaired people, and works for anyone who would rather talk to their devices than hunt through them.

## Status

**v0.1.1 available (Android APK, Windows installer, and Web Dashboard).** Android voice control and on-device execution have been tested on a real device (Moto G82 5G). Every feature's real, per-platform status is tracked in [`docs/FEATURE_MATRIX.md`](docs/FEATURE_MATRIX.md), and every claim of progress is backed by evidence in [`docs/PROGRESS.md`](docs/PROGRESS.md).

## Download (Android & Windows)

- **Android APK (direct download):** [`Relay-0.1.1-android-debug.apk`](https://github.com/nagasaipradhyumnapoola/relay_apk/releases/download/v0.1.1/Relay-0.1.1-android-debug.apk)
- **All releases & Windows installer:** [GitHub Releases](https://github.com/nagasaipradhyumnapoola/relay_apk/releases/latest)

To install the Android APK:
1. Download the APK on your Android phone (Android 8.0+).
2. Allow **Install unknown apps** for your browser in **Settings → Apps → Special app access**.
3. Open the downloaded APK and tap **Install** (debug-signed builds show an expected unknown-source warning).
4. Enable **Relay** in **Settings → Accessibility** and press **Volume Up + Volume Down** together to start listening.

## Quickstart (Docker Web Dashboard)

Start the Relay web dashboard (APK/installer download hub + interactive AI command planner) in one command:

```bash
docker compose up --build
```

Then open **http://localhost:3000** in your browser.

- **No secret keys or `.env` file required:** The app starts and displays its main screen immediately without any API keys.
- **Optional environment variables:** Copy `.env.example` to `.env` if you want to add `SARVAM_API_KEY` (to enable live AI command planning) or `GITHUB_TOKEN`. Without `SARVAM_API_KEY`, the demo shows a clear *"Key not set"* message while all other features work normally.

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
