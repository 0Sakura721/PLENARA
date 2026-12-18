# PLENARA

**Personalized Learning & Exploration Native Adaptive Reasoning Agent**

> One learner. Full model. Real mastery.
> 一个人学，模型满血，学到真会。

PLENARA is a personal-learning Android app built around one idea: give a
single learner a full-capability model acting as an adaptive agent, instead
of fixed courseware or a plain chat box. The model diagnoses where you are,
chooses how to teach each concept (explanation, Socratic questioning, worked
example, drill, teach-back, or an interactive widget it generates on the
spot), collects evidence of mastery, and remembers your misconceptions and
review schedule — all stored locally on your device.

## Clean-room note

PLENARA is an original design. It shares only the abstract problem space
with other AI-learning software; no code, UI, or prompts were referenced or
copied from OpenMAIC or any other project. See `PLAN.md` for the design.

## Bring your own key (BYOK)

PLENARA has no backend and no built-in model. In **Settings** you connect
any OpenAI-compatible provider (presets included for DeepSeek, OpenAI,
OpenRouter, and Moonshot, or enter a custom base URL), choose a model, and
paste your API key.

- The key is encrypted with the Android Keystore (AES-256-GCM) and stored
  only on your device.
- It is sent only to the base URL you configured, as a Bearer token.
- Sessions and learner memory live in a local Room database.

Use the strongest model you have access to — PLENARA is designed to let it
plan, adapt, generate interactive HTML/JS widgets (rendered in a
network-blocked sandboxed WebView), and track what you actually know.

## Building

The APK is built by GitHub Actions (`.github/workflows/build.yml`):
JDK 17, Gradle 8.9, `:app:assembleDebug`, APK uploaded as the
`plenara-debug-apk` artifact. No local Android SDK is required to work on
the code.

Toolchain: AGP 8.7.3, Kotlin 2.0.21, Compose BOM 2024.12.01,
compile/target SDK 35, min SDK 26.

## Status

v0.1 skeleton (2026-12-18): settings with encrypted BYOK, streaming
sessions with history, sandboxed interactive widget cards, and local
learner memory with a review queue.

Known limitations:

- Text input only for now (no photo/voice yet).
- Assistant replies render as plain text with styled code blocks;
  no full Markdown/LaTeX rendering yet.
- Widgets render after a reply finishes streaming.
- Debug builds only; no release signing yet.
