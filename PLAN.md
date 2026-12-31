# COGNARA

**Cognitive Orchestrated Guidance, Navigation & Adaptive Reasoning Agent**

> One learner. Full model. Real mastery.
> 一个人学，模型满血，学到真会。

COGNARA branch (`cognara`, from PLENARA v0.18, becoming v0.19.0):
user-visible name is COGNARA; package `com.plenara.app`, internal
`plenara-*` protocol blocks and `PLENARA_*` signing secrets are kept
for compatibility. Historical entries below keep the PLENARA name.

Named 2026-12-18. Originally clean-room; on 2026-12-18 the user lifted
that restriction ("可以参考任何东西，但必须是原创，可大改"): ideas from
any product may inspire COGNARA, but code, UI, and prompts must remain
original — nothing copied from OpenMAIC or anywhere else.

## v0.12.0（2026-12-19）：四题型 + 讲义库 + PBL + 后台任务

四组并行（题型/讲义资产/PBL+后台/导出槽位文件夹）后统筹接线：QuizData 四题型（single/multiple/fill/short），简答走出题槽位模型批改、超时降级自评，证据 outcome=scoreRatio（AI 权重 0.9/自评 0.5/本地 1.0），错题本复用现表（题干加题型前缀，填空/简答无选项不可原题重做、可看解析与变式），已判定结果存 prefs 快照防进程死亡丢失。整课改为大纲先行：大纲槽位出大纲、用户增删改确认后内容槽位逐节生成、每节即时落 decks（Room v9，sessionId 仅来源无 FK），出题槽位配混合测验，单节失败占位可单页重生成；对话 deck 块自动落库（同会话标题+页去重）。指着问引用进输入框不自动发；追问 chips 模型 plenara-followups 块优先、本地兜底；@资料/@文件夹 显式提及注入（可突破 sendSources 关）；圆桌 AI 同学默认关。PBL 状态机（讨论/计划/动手/复盘）存 prefs JSON，runCode 走 JsSandbox；后台任务前台服务接整课/长生成/单页重生成，VM collect states 取消真实协程，冷启动 reconcile 提示中断。DeckCard 导出 PPTX/HTML（CreateDocument/分享）；模型槽位大纲/内容/出题真实生效，TTS 槽位仅配置预留（系统 TTS 未切换，界面明示）。导出 v9 含 live decks、导入不信任 deletedAt，回收站讲义分区，密钥/token 剥离不变。

## v0.11.5（2026-12-19）：模型全实力审计

审计结论：工具面 30 内置+MCP+自定义+子代理已全，短板在执行可靠性与上下文工程。修复 >8 tool call 崩溃、MCP allowlist 绕过、同轮读写竞态；上下文注入日期、资料标题、过滤系统发言、图片 mime/超限、追问检索、历史块折叠与旧图降级；length 自动续写、路由难度信号、压缩分段不丢中段。表达层借鉴 OpenMAIC 类理念（原创实现）：讲义朗读同步、PDF/.md 导出、一键整课编排、导出可读渲染。仍缺：后台长任务保活、多选/填空题型、讲义库、PPTX 导出、工具 schema 按需加载。

## v0.11.4（2026-12-19）：MCP 浏览器 OAuth 授权登录

MCP Authorization 规范流程：受保护资源元数据（RFC9728）与授权服务器元数据发现、动态客户端注册（RFC7591）、PKCE S256 + state 校验、浏览器 ACTION_VIEW 打开授权页、plenara://mcp-oauth 深链回调、code 换 token、过期自动 refresh、401 提示重新授权。token 与 PKCE verifier 经 KeystoreCrypto 加密存储，导出/备份整体省略 oauth 字段；发现/注册/token/授权端点全部 SSRF 校验（非内网强制 https）。手动 Authorization 请求头保留为二选一（手动优先）；不支持发现/注册时明确降级提示改用令牌。Notion 预设默认引导浏览器授权。

## v0.11.3（2026-12-19）：MCP 预设 + 界面扁平化

MCP 添加服务器改预设选择：Notion 官方托管（https://mcp.notion.com/mcp）与 GitHub 官方远程预填名称/地址，空白自定义保留；预设只播种编辑草稿，保存前可改，已有服务器数据不动。托管授权走请求头 Authorization: Bearer 令牌（Notion 令牌经 OAuth 获得，应用不代跑 OAuth 流程，预设与编辑页均明示，无令牌测试连接返回未授权）。
视觉扁平化（用户：不要显立体的）：全站去阴影（.shadow 清零、卡片 elevation 0）、强渐变收敛为纯色（Hero/主按钮/气泡/发送/头像/底栏/图表/卡片头）、去光晕（aurora 光池、状态点/头像高光/等级环发光层/语音核心径向渐变）；今日 Hero 纯色块 + 去装饰 Canvas，层级靠色块、细描边、留白。亮色防洗白数值保留，深色色阶不变；零点击延迟、键盘、功能、设置分类不变。

## v0.11.2（2026-12-18）：对话主页 + 视觉精修

主页改为对话页（默认 tab 学习、顺序 学习/今日/复习/我的，深链不变）；全应用视觉精修一轮：对话页（顶栏/气泡/头像/时间戳/输入栏/空状态/chips/工具时间线/流式指示）、设计系统（卡片描边阴影、按钮 chip、底栏选中态、aurora 亮色治理、亮色色板对比度）、今日/复习/我的统一风格。只改视觉数值，功能零删减；零点击延迟、键盘稳定、单字图标禁令不变。

## v0.11.1（2026-12-18）：数据制度

Telegram 式保存/删除制度：会话草稿按会话持久化（防抖写、切会话/切后台 flush、未建会话本地暂存不串话，生成中断/进程恢复给轻提示可重试）；删会话/资料/错题/闪卡软删进回收站（保留 7/30/90 天或永不自动清理，删消息保持硬删并明示不可恢复）；会话自动过期（关/1/7/30 天无活动，新会话继承全局默认，过期进回收站或直接永久删除可配，列表倒计时徽标 + 到期前一天警示）；自动备份（关/每日/每周、SAF 目录、可加密、历史可查）与 WebDAV 同步备份（密钥/PIN 哈希不进导出备份）；应用锁（PIN + 系统凭据兜底、后台超时重锁、防截屏 FLAG_SECURE、冷启动防内容闪现）。Room v7→v8 加法迁移（deletedAt/autoDeleteDays/draft）。

## v0.11.0（2026-12-18）：闭环

三包全都要 + 图标 + 键盘根治 + 全面修 bug。学习闭环（诊断/证据校准/变式四状态/周报，Room v6→v7 加法迁移）；打磨补漏（权限申请、请求头加密、搜索定位高亮、分享预填、小部件聚焦）；MCP Streamable HTTP 客户端 + 应用内更新检查；单字色块全换线条图标；键盘闪烁根治（见性能红线第 8 条）；系统性审计修复（工具 allowlist、生成防重入、导入校验/导出补齐、路径白名单、XP 锁、提醒回写、小部件直查、溢出/下标/备份等）。

## v0.10.2（2026-12-18）：亮色状态栏修复 + 视觉增彩

- 状态栏根因：裸 enableEdgeToEdge() 按系统 uiMode 定图标色，应用内亮色主题在深色系统上仍白图标。改为 PlenaraTheme SideEffect 用 WindowInsetsControllerCompat 按应用内 dark 实时设置 isAppearanceLightStatusBars/NavigationBars + 透明栏 + decorView 背景同步；values/values-night 启动背景与 windowLight 标志按系统主题匹配（应用内主题与系统不一致时首帧可能闪一下，进入 Compose 后立即纠正）。
- 视觉：暖瓷背景 + auroraBackdrop 径向光晕、白色分层卡片 + 彩色投影/顶条、语义色（review/wrong/growth/sources）、Hero 高饱和深渐变 + Canvas 轨道环/星点/波形、发光等级环、PProgressBar 渐变圆头（去 Material 端点黑点）、话题 chip 彩色填充、主按钮渐变、气泡用户侧饱和渐变白字、闪卡堆叠语义色、设置分类语义色。DIY accent/风格预设/动态取色继续派生生效；深色同步加深色调阶梯。
- 底部遮挡：今日页底部 spacer 加大到 28dp + 底栏 inset；底栏近不透明 + 选中态对比加强。
- 构建附件改为滚动 latest Release 直链 PLENARA.apk（workflow 已改，上传须包含 .github/workflows/build.yml）。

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

## v0.6.0 模型配置预设（2026-12-18）

用户先提出 Operit 式大幅自定义预设，随后叫停宽泛方案，明确收窄为
「只针对模型的预设」：照 Operit 模型配置页的结构，只做模型配置系统，
不做预设包/角色卡/提示词库/工作流/主题 DIY。借鉴其配置组织思路，
全部原创实现。

- **模型配置页**（我的 → 模型配置，分组卡片 + 可折叠分区）：选择模型
  配置（新建/重命名/复制/删除/设为默认/测试连接含延迟）；API 设置
  （提供商模板：深度求索/OpenAI/Anthropic Claude/Google Gemini/
  OpenRouter/Moonshot/硅基流动/自定义，Claude/Gemini 走 OpenAI 兼容
  端点；端点历史与规范化、实际请求 URL 提示；密钥掩码；逗号分隔多
  模型 + 拉取模型列表 + DeepSeek 家族 chips；能力开关：识图/音频/
  视频/DeepSeek 网络搜索/ToolCall）。
- **上下文设置**：最大消息数、Token 预算（估算）、截断策略
  （最近 N 条/按预算/总结压缩）、是否发送系统提示词/学习者记忆/资料。
- **总结设置**：自动总结阈值（条数/Token）、保留最近条数、总结模型
  可指定另一配置、总结提示词可编辑；总结持久化在会话上并注入上下文，
  会话内可查看/编辑/重新生成/立即总结。
- **思考配置**：有序规则（模型名包含/regex: 正则匹配 → 思考档位 +
  max_tokens 地板），首条命中生效；无规则时回退既有全局思考设置。
- **模型参数**：temperature/top_p/max_tokens/presence/frequency
  penalty/seed/stop，每项独立开关、只发送启用项；DeepSeek 思考模式
  下采样参数置灰不发送（沿用 v0.5 行为）。
- **自定义请求头**与 **Extra Body JSON**（核心字段优先合并）。
- **高级设置**：请求队列控制（全局并发 1–5 + 最小间隔，超限排队
  等待并在会话页显示排队状态，圆桌受益）；API 密钥池（多密钥加密
  存储、故障切换/轮询、批量测试、逐密钥计数与状态）；超时与重试
  （429/5xx/网络退避重试，未流出内容才重试）。
- **行为接线**：能力门控真实拦截图片/音频/视频附件（可改为文件名
  备注发送）；DeepSeek 网络搜索走 Responses 端点服务端搜索，失败
  降级普通生成；原生 ToolCall（出题/闪卡/计划/记忆/讲义/音频六个
  学习工具，工具结果回喂、最多 3 轮，服务商拒绝时自动回退内置块
  解析并记住）；多模型故障切换/轮询；会话可绑定专属模型配置；
  配置导入/导出 JSON（默认不含密钥，含密钥需二次确认）。
- 迁移：旧服务商档案无损转换为新配置（参数从全局偏好播种、提供商
  按端点推断）；Room v4→v5 真实迁移（会话总结/绑定配置、消息工具
  调用与附件列）。

## v0.7.0 性能/动效/简化/视觉（2026-12-18）

页签保活 + 流式合批 + 解析缓存 + 主线程审计 + R8；动效系统
（motionLevel 关/轻/标准）；学习页控制收纳、密钥三步向导、今日
仪表盘与全页视觉重设计。无 DB schema 变更。详见 README v0.7.0 节。

## v0.9.0 外观重做 + 设置分类（2026-12-18）

原创设计系统「墨与极光」（ui/Theme.kt + ui/Design.kt）：墨蓝/瓷白五级色调、语义色、字阶、间距圆角令牌、统一组件（卡片/导航行/分段控件/开关行/按钮/顶栏）与 Canvas 线条图标；设置改为五大分类导航 + 搜索直达 + 宽屏双栏，全部设置项无丢失映射。功能/数据/逻辑不动。

## v0.8.0 模型满血包（2026-12-18）

- 只读工具 ×6（学习状态/错题/资料检索/资料列表/复习队列/历史会话），结果结构化 JSON 且限长，错误以工具结果返回不崩溃。
- Agent 循环 3→8 轮（可调 1–12），只读并行、写串行，末轮撤工具强制收尾，停止可取消；工具时间线落库（toolCallsJson 扩展字段）并可展开查看。
- web_search 工具（复用 Tavily 配置）+ fetch_url（OkHttp 手动重定向、SSRF 内网拦截、正文提取、限长）。
- run_js：隐藏 WebView 沙箱（无桥、无网络/文件、CSP、3s 超时销毁），console 与返回值捕获。
- 答案复核（关/难题自动/总是，默认关）：主回答先显示，Pro 复核后修正卡跟随，用量记录在复核消息上。
- 上下文检视器（VM 快照，不落库）；结构化块修复重试一次。
- 设置：我的 → Agent 工具（轮次/抓取/主动搜索/JS/复核模式）。无 DB schema 变更，无新依赖。


## v0.10.0 全实力（2026-12-18）

感知（PDF/Office/EPUB 摄入、embedding 混合检索、网页深读）、行动（写工具扩容、ask_user、delegate 子代理、自定义 HTTP 工具、文件生成、生图）、表达（原生公式、图表 DSL、语音对话）、自治（任务计划、长期记忆分层、证据链、分享/小部件/提醒）。DB v6 真实迁移；新功能默认保守（生图/embedding/自定义工具/提醒默认关或需配置）。

## v0.10.1 零点击延迟（2026-12-18）

入场动画去 stagger delay、首帧即大部分可见；转场/展开全部显式
≤160ms（轻 ≤110ms、关 0）；设置详情 LazyColumn 化、模型配置
折叠区以下卡片延迟一帧组合；偏好乐观更新 + DataStore 写入合并；
文件导入/导出/附件复制移 IO 线程；空闲预热设置页；派生列表
remember 缓存。无 DB/Preferences 变更。

## v0.14.0 学习舱优先（2026-12-20 用户选定 v1）

冷启动默认落点由对话改为学习舱，底栏为学习舱 / 课程 / 复习 /
我的；对话降为「问老师」隐藏页。旧「主页即对话」决策作废。
学习舱与课程页必须用真实数据（最近讲义/会话、到期复习、错题、
概念掌握度），无数据时给空状态引导，不放假数据充数。

## 性能红线（以后每个版本都必须守）

1. 点击反馈 ≤1 帧：按下即有 ripple/缩放，松手立即响应；禁止用
   delay、长动画或等待 IO 才能更新的 UI 状态。
2. 转场无 delay，时长标准 ≤180ms / 轻 ≤120ms / 关 0；新页面在
   转场中立即可交互，旧页不得吃点击。
3. 入场动画总延迟封顶 ≤120ms 且内容首帧大部分可见、可点击；
   禁止 index * N 的 stagger 累积延迟；已访问页不重播。
4. 长页面必须 Lazy 化（LazyColumn/LazyRow，key + contentType
   齐全）；折叠区未展开不组合内容；超长表单折叠区以下延迟组合。
5. 点击路径无同步 IO / JSON 解析 / 加解密 / 大列表排序过滤；
   一律 IO/Default 线程或 remember 缓存；偏好写入乐观更新先行。
6. 高频状态（流式、输入、滚动、动画值）不得牵连整页重组；
   不可见页的无限动画必须停（LocalPageVisible 门控）。
7. 新页面/新组件合并前自查：跑 scripts/perf-check.sh，逐项核对
   上面 1–6；发现反模式先修再合。
8. 键盘稳定性（v0.11.0，录屏 bug 根治）：输入框所在 Lazy item
   稳定 key、输入状态 hoist 到 item 外或 rememberSaveable、条件
   分支不增删含焦点 item；ime insets 只消费一处（禁止多层
   imePadding 叠加、禁止 Scaffold 与 adjustResize 双重计算）；
   底栏隐藏用位移/透明常驻组合，不增删组合、不改变内容高度，
   经典底栏冻结 windowInsets 高度；文本字段本地状态为源，
   写 prefs/DataStore 防抖，回流不覆盖编辑中状态；隐藏保活页
   不得抢焦点/弹键盘。

## 测试制度（以后每个版本都必须守）

1. CI 门禁：`.github/workflows/test.yml` 每次 push 必跑
   perf-check、quality-check、lintDebug、testDebugUnitTest、
   assembleDebug；任一步失败 workflow 失败（报告/截图 artifact
   与 job summary 始终产出）。发布 APK 仍走 build.yml，不因
   test.yml 失败自动拦截发布，但红灯必须修或明确豁免后才发版。
2. 新纯逻辑须带单测：解析、评分、排期、格式化、状态机等不依赖
   Android 框架的新逻辑，合并时同时在 app/src/test/ 加 JUnit
   单测；修 bug 时先补能复现的回归单测（能写纯单测就不只靠手测）。
3. 依赖 Android 框架/org.json 的逻辑用 Robolectric（4.14.1，
   @Config(sdk=[35]) 固定）；记住 isReturnDefaultValues 下
   org.json 仍是 stub，不能真解析，别写假绿的 JSON 单测。
4. 守卫红线：scripts/perf-check.sh 与 scripts/quality-check.sh
   不得为过 CI 而删规则/放宽阈值；quality 白名单
   （scripts/quality-allowlist.txt）每条必须写明理由（有意重载、
   已评审的 invokeOnCancellation 等），能改代码就不加白名单。
   新增一类踩过的坑（编译错误/运行时误用）优先沉淀为守卫规则。
5. lint：error 阻断、warning 不阻断；存量问题用
   updateLintBaseline 生成 app/lint-baseline.xml 入库后只盯新增，
   baseline 只减不增（修掉的条目随手删）。
6. 截图测试：Compose ui-test-junit4 + Robolectric 原生图形模式，
   PNG 写 app/build/screenshots/ 由 CI 上传人工查看；Robolectric
   字体与真机有差异，不做像素级断言。像素基线对比为 TODO，
   接入前截图只作布局回归参考。
