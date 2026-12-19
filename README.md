# PLENARA

**Personalized Learning & Exploration Native Adaptive Reasoning Agent**

> 一个人学，模型满血，学到真会。

PLENARA 是为一个人自学而做的 Android 应用：不模拟课堂、不套固定课件，而是让一个满血模型当你的专属学习智能体——先诊断你会什么、卡在哪，再自己决定这一步该讲解、反问、出题、生成可交互演示，还是让你复述验证；同时在本地记住你的概念掌握度、易错点和复习排期。

[![Test](https://github.com/0Sakura721/PLENARA/actions/workflows/test.yml/badge.svg)](https://github.com/0Sakura721/PLENARA/actions/workflows/test.yml)

<!-- 截图占位：CI 截图 artifact（screenshots）选图后放 docs/screenshots/ 并在此引用 -->

## 下载

最新构建 APK 直接下载（无需解压）：https://github.com/0Sakura721/PLENARA/releases/download/latest/PLENARA.apk

版本历史见 [CHANGELOG.md](CHANGELOG.md)。

## 功能概览

- **对话即主页**：打开就是学习对话；模型可出单选/多选/填空/简答（简答 AI 批改）、闪卡/讲义/音频/图解/交互演示；整课先出大纲确认再逐节生成落讲义库。
- **讲义库与项目式学习**：讲义逐页重生成/重排、导出 PPTX/HTML；PBL 走讨论→计划→动手→复盘，代码沙箱运行。指着讲义元素追问、@资料/@文件夹 注入、回复后追问建议、圆桌可选 AI 同学。
- **学习闭环**：入门诊断、掌握度证据校准、错题变式重练、FSRS 复习排期、每周学习报告、知识地图、成长系统。
- **模型满血**：30+ 内置工具（查学习状态/资料/错题、联网、JS 沙箱、子代理、ask_user）、MCP 客户端（Notion/GitHub 预设、浏览器 OAuth 授权）、自定义 HTTP 工具。
- **资料接地**：导入 PDF/Office/EPUB/图片 OCR，关键词 + embedding 混合检索，回答带引用。
- **DeepSeek 深度适配**：Flash/Pro 预设、思考档位、智能路由、余额与用量统计；也可接任意 OpenAI 兼容服务商。
- **重度 DIY**：Operit 式模型配置 + 大纲/内容/出题模型槽位、多导师圆桌、人格、主题/气泡/背景、快捷指令，设置五分类带搜索。
- **数据在本地**：草稿自动保存、回收站、自动备份/WebDAV、应用锁；密钥 Keystore 加密，永不进导出。

## 快速开始

1. 下载安装 APK（Android 8.0+）。
2. 打开应用，按向导填入你的 API Key（推荐 DeepSeek，也可自定义 OpenAI 兼容端点）。
3. 直接开聊，或在今日页点「先测测我」做入门诊断。

PLENARA 没有后端、不内置模型（BYOK）：Key 只存本机加密存储，只发送到你配置的地址；会话、记忆、闪卡都在本地数据库，不上传。建议用你能拿到的最强模型。

## 架构简述

- Android 原生单模块：Kotlin + Jetpack Compose（Material 3），Room + DataStore 本地存储，OkHttp 流式请求。
- 无第三方 UI/Markdown 库：Markdown、公式排版、图表、图标、MCP 客户端等均为自研。
- 工具链：AGP 8.7.3、Kotlin 2.0.21、Compose BOM 2024.12.01、compile/target SDK 35、min SDK 26、JDK 17、Gradle 8.9。
- CI：`build.yml` 构建并发布直链 APK；`test.yml` 跑性能/质量守卫、lint、单元 + Robolectric 测试与页面截图。本地改代码不需要装 Android SDK。

设计与红线见 [PLAN.md](PLAN.md)，版本历史见 [CHANGELOG.md](CHANGELOG.md)。

## 原创声明

PLENARA 为原创设计与实现：可以借鉴公开产品的思路（如多智能体讨论、资料接地、间隔重复、游戏化），但代码、界面与提示词全部自研，不复制 OpenMAIC 或任何其他项目的内容。

## 已知限制

- 仅 debug 签名构建，暂无正式签名包。
- 交互组件在回复流式结束后渲染；MCP 仅支持 Streamable HTTP（stdio 手机不支持）。
