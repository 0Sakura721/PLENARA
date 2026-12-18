# PLENARA

**Personalized Learning & Exploration Native Adaptive Reasoning Agent**

> One learner. Full model. Real mastery.
> 一个人学，模型满血，学到真会。

Named 2026-12-18. Originally clean-room; on 2026-12-18 the user lifted
that restriction ("可以参考任何东西，但必须是原创，可大改"): ideas from
any product may inspire PLENARA, but code, UI, and prompts must remain
original — nothing copied from OpenMAIC or anywhere else.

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

## v0.3.0 大改（2026-12-18）

方向：从「强力聊天学习应用」升级为下一代个人学习智能体。借鉴思路
（多智能体课堂、资料接地问答、FSRS 间隔重复、游戏化激励、音频讲解），
全部原创实现。新增：

- 多导师圆桌：可自定义名册（主讲/质疑/举例/考官），顺序流式编排，
  @指定、圈数、打断；消息持久化发言者。
- 资料库：文件/粘贴/会话存入，段落分块 + 关键词（拉丁词 + 中文双字）
  检索，摘录注入上下文并要求 [资料名] 引用。
- 讲义（plenara-deck）：全屏翻页、备注、导出 Markdown。
- 错题本：答错自动收集、重做、掌握标记、概念筛选。
- 知识地图：概念关系（plenara-memory 新增 relations）Canvas 可视化。
- 学习目标 + 每日任务（plenara-tasks）：今日勾选、XP。
- 成长系统：XP/等级/连续天数+补签卡/17 枚徽章，本地持久化。
- 白板：组件全屏 + 手写画板发图；音频讲解（plenara-audio）TTS 分段。
- 深度思考 reasoning_effort 开关；联网搜索（用户自备 Tavily 兼容
  Key，加密存储，失败降级并在会话中提示）。
- FSRS 式闪卡排期（稳定性/难度/可提取性），旧卡自动衔接。
- 新手引导四页；Room v3 真实迁移保留 v2 数据；versionCode 3。

## v0.4.0 电报风与自适应（2026-12-18）

用户反馈（附引导页截图）：增强各个设备页面自适应，软件风格参考 Telegram；截图中引导页上一页/下一页按钮被手势导航栏遮挡。

- 设计语言：借鉴 Telegram 的扁平蓝、聊天气泡、头像列表、涂鸦背景、分组设置列表，全部原创实现；风格预设电报风（默认）/经典/自定义，聊天背景涂鸦/渐变/纯色，DIY 叠加不冲突，老用户未改过的默认主题色自动迁移为电报蓝。
- 自适应：自研窗口宽度分级 Compact<600 / Medium 600–840 / Expanded>840dp（无新依赖）；导航底栏→图标轨→常驻侧栏；学习与资料库中大屏双栏；网格列数随宽度；聊天/设置/引导内容限宽居中；横屏短高压缩 chrome；尊重系统字体缩放。
- Insets：根 Scaffold 统一避让系统栏，全屏弹窗（引导/讲义/画板/组件）各自 statusBarsPadding+navigationBarsPadding，输入区 imePadding。

## v0.5.0（2026-12-18）

用户截图反馈三件事：引导页按钮仍被手势条遮挡、底栏改电报新版悬浮胶囊样式、深度适配 DeepSeek 全家桶。

- **引导覆盖层**：Dialog 窗口 insets 在手势导航设备上不可靠，引导改为主窗口全屏覆盖层（safeDrawingPadding + 底部 28dp）；讲义/画板/组件全屏 Dialog 同步加固（safeDrawingPadding + 底部 36dp）。
- **悬浮底栏**：Compact 宽度默认悬浮圆角胶囊（选中胶囊高亮、复习到期徽标、我的头像、半透明 + 软阴影），内容经 LocalBottomBarInset 避让并可在栏下滚动，键盘弹出自动隐藏；DIY 可切经典扁平栏。
- **DeepSeek 深度适配**（API 事实核实于 2026-12-18）：deepseek-flash / deepseek-v4-pro 家族预设与退役模型一键切换；thinking + reasoning_effort 四档思考，reasoning_content 流式折叠卡（持久化、不回传）；思考模式不发送采样参数、max_tokens 抬高；智能路由 Flash/Pro 与「用 Pro 重答」；/user/balance 余额查询；usage/缓存命中统计（消息级、会话级、今日/累计）；HTTP 错误中文指引 + 重试；长上下文历史下限 120 条。结构化生成不走 JSON mode 二次调用（成本/延迟取舍），沿用代码块解析。
- Room v3→v4 真实迁移：messages 新增 reasoning/modelName/usage 列。
