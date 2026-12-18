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

## v0.2.0 完整版（2026-12-18）

用户反馈：要中文页面、做完全体、加大 DIY。v0.2.0 已实现：

- 全中文四页签：今日 / 学习 / 复习 / 我的。
- 学习：自研 Markdown 渲染、交互测验卡、闪卡生成、学习计划清单、
  六种学习模式 + 五档深度、图片/文件/语音输入、停止/重生成/编辑重发、
  消息朗读与导出、会话搜索/置顶/重命名、自定义快捷指令。
- 复习：闪卡 SRS 四档评分、概念管理、学习统计图表。
- DIY：多服务商档案（测试连接/拉模型列表）、主题与 RGB 自定义色、
  字体/气泡/圆角、导师人格 + 自定义系统提示词、模型参数真实下发、
  功能开关、数据导入导出。
- 工程：versionCode 2 / 0.2.0；Room v2 破坏性迁移（旧会话清空，
  设置与 Key 迁移保留）；无新依赖，Markdown/图表/取色均为自研。
