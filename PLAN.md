# PLENARA

**Personalized Learning & Exploration Native Adaptive Reasoning Agent**

> One learner. Full model. Real mastery.
> 一个人学，模型满血，学到真会。

Named 2026-12-18. Clean-room original design: no reference to or copying of
OpenMAIC's code, UI, or prompts. Only the abstract problem is shared —
how AI helps one person actually learn.

## Thesis

PLENARA is not a courseware player and not a chat box. A learning session is
an evolving workspace where the model acts as a full-capability agent:

1. Understand the learner's goal and current state (diagnose, don't assume).
2. Choose the best modality per concept — explanation, Socratic questioning,
   interactive simulation, diagram, code lab, drill, or teach-back.
3. Collect evidence of mastery, not just exposure.
4. Remember misconceptions and schedule review.

## Design principles (model at full capability)

- **No fixed lesson template.** The agent plans and adapts each session;
  structure emerges from the learner, not from pre-baked courseware.
- **Generative interactive artifacts.** The model can create small
  HTML/JS simulations, graphs, and manipulables on the fly, rendered in a
  sandboxed WebView (no network, strict CSP).
- **Multimodal in and out.** Text, photo of a problem, voice, files;
  replies with Markdown + LaTeX, diagrams, widgets, quiz cards.
- **Learner model.** Local concept graph with mastery evidence,
  misconception log, and spaced-review queue. Data stays on device.
- **Any model, full strength.** BYOK with OpenAI-compatible endpoints;
  the user picks provider/model. Optional routing: strong reasoning model
  for planning/diagnosis, fast model for drills, vision model for photos.
- **Long context, used well.** Session history + retrieved learner memory,
  not a truncated chat transcript.

## MVP v0.1 (smallest useful version)

- Settings: base URL, API key (encrypted on device), model name; presets
  for common OpenAI-compatible providers.
- Session screen: goal/question/photo input, streaming agent replies,
  Markdown + LaTeX rendering.
- Interactive widget cards: model-generated HTML/JS in sandboxed WebView.
- Quiz / teach-back cards with grading and feedback.
- Learner memory: concepts, mastery state, misconceptions, review queue
  (local database).
- Session history.

Non-goals for v0.1: accounts, cloud sync, social/multi-learner features,
course marketplace, built-in content library.

## Recommended platform & build route

- **Android native** (Kotlin + Jetpack Compose, Room, OkHttp SSE,
  sandboxed WebView for widgets) — matches the user's existing stack,
  gives camera/voice/notifications and true local-first storage.
- **Build route: code + light checks locally, APK via GitHub Actions.**
  No local Android SDK/Gradle heavy builds; Actions produces the APK
  artifact, same proven workflow as the user's other projects.
- Repository creation (private/public) needs the user's go-ahead.

## Decisions & open questions

- **Platform: Android native — chosen by the user 2026-12-18.**
  Initial skeleton scaffolded the same day in this directory
  (single module, `com.plenara.app`, Kotlin + Compose Material3,
  Room, DataStore, OkHttp SSE; APK via GitHub Actions).
- Open: repo on GitHub (private or public) vs local-only for now.
  Ask before creating.
- Open: first model provider to test with (BYOK key supplied by user at
  runtime in-app, never in chat).
