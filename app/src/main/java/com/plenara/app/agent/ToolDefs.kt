package com.plenara.app.agent

import com.plenara.app.net.ToolCallData
import org.json.JSONArray
import org.json.JSONObject

/**
 * Function-calling definitions for PLENARA's learning tools (v0.6.0).
 *
 * Each tool mirrors one existing ```plenara-* structured block exactly
 * (see [BlockParser], [MemoryParser] and SystemPrompt.blockInstructions):
 * the argument schema is the block's JSON shape, and [blockFor]
 * re-serializes a tool call into the fenced block text the existing
 * rendering / persistence pipeline already handles. That keeps one code
 * path for structured content whether the model used tools or blocks.
 *
 * Validation is minimal and tolerant, matching the block parsers:
 * required fields must be present and sane, unknown fields are dropped,
 * malformed arguments yield null instead of crashing.
 */
object LearningTools {

    /** Tool name -> Chinese label shown in the UI. */
    val LABELS: Map<String, String> = mapOf(
        "create_quiz" to "出题",
        "create_flashcards" to "生成闪卡",
        "create_plan" to "制定计划",
        "update_memory" to "更新学习记忆",
        "generate_deck" to "生成讲义",
        "generate_audio_script" to "生成音频讲解",
        "get_learner_state" to "查看学习状态",
        "search_wrong_answers" to "查错题本",
        "search_sources" to "查资料库",
        "list_sources" to "列资料库",
        "get_review_queue" to "查复习队列",
        "search_sessions" to "查历史会话",
        "web_search" to "联网搜索",
        "fetch_url" to "抓取网页",
        "run_js" to "执行 JS 验证",
        "save_note" to "保存笔记",
        "create_task" to "创建任务",
        "update_goal" to "更新目标",
        "schedule_review" to "安排复习",
        "add_wrong_answer" to "记入错题本",
        "update_concept" to "更新概念证据",
        "set_reminder" to "设置提醒",
        "ask_user" to "向你提问",
        "delegate" to "派子代理",
        "create_file" to "生成文件",
        "export_flashcards" to "导出闪卡",
        "generate_image" to "生成图片",
        "update_plan" to "更新任务计划",
        "save_long_memory" to "保存长期记忆",
        "search_long_memory" to "查长期记忆",
    )

    /** Tools that only read local state / the web; safe to run in parallel. */
    val READ_TOOLS: Set<String> = setOf(
        "get_learner_state", "search_wrong_answers", "search_sources",
        "list_sources", "get_review_queue", "search_sessions", "search_long_memory",
        "web_search", "fetch_url",
    )

    fun isReadTool(name: String): Boolean = name in READ_TOOLS

    fun label(name: String): String = LABELS[name] ?: name

    /**
     * OpenAI-format tools array (JSON string) for ModelParams.toolsJson.
     * Web/JS tools are included only when the corresponding user toggle
     * (and, for search, a configured search key) allows them, so the
     * system prompt never promises tools that are not actually offered.
     */
    fun toolsJson(
        includeWebSearch: Boolean = false,
        includeFetchUrl: Boolean = true,
        includeRunJs: Boolean = true,
        includeAskUser: Boolean = true,
        includeDelegate: Boolean = true,
        includeImageGen: Boolean = false,
        customToolSchemas: List<JSONObject> = emptyList(),
    ): String = JSONArray().apply {
        put(
            tool(
                name = "create_quiz",
                description = "出一道题检查学习者理解，支持四种题型：single 单选、" +
                    "multiple 多选、fill 填空、short 简答（AI 按 rubric 批改）。" +
                    "一块一题；按考查目的选题型，不要全是单选；答错后换变式再考。",
                properties = JSONObject().apply {
                    put(
                        "type",
                        JSONObject().apply {
                            put("type", "string")
                            put(
                                "enum",
                                JSONArray(
                                    listOf(
                                        "single", "multiple", "fill", "short",
                                    ),
                                ),
                            )
                            put(
                                "description",
                                "题型：single/multiple/fill/short，缺省 single",
                            )
                        },
                    )
                    put("question", stringProp("题干（填空用 ____ 标空位）"))
                    put(
                        "options",
                        JSONObject().apply {
                            put("type", "array")
                            put("items", JSONObject().apply { put("type", "string") })
                            put("minItems", 2)
                            put("description", "单选/多选的选项列表，至少两个")
                        },
                    )
                    put(
                        "answerIndex",
                        JSONObject().apply {
                            put("type", "integer")
                            put("minimum", 0)
                            put("description", "单选正确选项下标，从 0 开始")
                        },
                    )
                    put(
                        "answerIndices",
                        JSONObject().apply {
                            put("type", "array")
                            put(
                                "items",
                                JSONObject().apply { put("type", "integer") },
                            )
                            put("description", "多选全部正确选项下标")
                        },
                    )
                    put("answer", stringProp("填空的标准答案"))
                    put(
                        "acceptedAnswers",
                        JSONObject().apply {
                            put("type", "array")
                            put("items", JSONObject().apply { put("type", "string") })
                            put("description", "填空的同义答案列表")
                        },
                    )
                    put("referenceAnswer", stringProp("简答的参考答案"))
                    put("rubric", stringProp("简答评分要点（AI 批改依据）"))
                    put("explanation", stringProp("为什么这样答、干扰项错在哪"))
                    put("concept", stringProp("这道题考查的概念名"))
                },
                required = listOf("question"),
            ),
        )
        put(
            tool(
                name = "create_flashcards",
                description = "生成一组记忆闪卡。学习者要求做闪卡，或刚讲完一组" +
                    "关键事实值得长期记忆时调用。",
                properties = JSONObject().apply {
                    put(
                        "cards",
                        arrayProp(
                            description = "闪卡列表",
                            itemProperties = JSONObject().apply {
                                put("front", stringProp("卡片正面（问题）"))
                                put("back", stringProp("卡片背面（答案）"))
                                put("concept", stringProp("概念名"))
                            },
                            itemRequired = listOf("front", "back"),
                        ),
                    )
                },
                required = listOf("cards"),
            ),
        )
        put(
            tool(
                name = "create_plan",
                description = "制定多步骤学习计划。开始一个多步骤主题、需要学习" +
                    "路线时调用，之后按计划逐步推进。",
                properties = JSONObject().apply {
                    put("title", stringProp("计划标题"))
                    put(
                        "steps",
                        arrayProp(
                            description = "计划步骤，按顺序排列",
                            itemProperties = JSONObject().apply {
                                put("title", stringProp("这一步要做什么"))
                            },
                            itemRequired = listOf("title"),
                        ),
                    )
                },
                required = listOf("title", "steps"),
            ),
        )
        put(
            tool(
                name = "update_memory",
                description = "更新学习者概念掌握模型。本轮对话给出了关于某个概念的" +
                    "真实证据（诊断结果、复述正确、暴露误解、变式题做错等）时调用；" +
                    "没有新证据时不要调用。不要向学习者提及这个工具的存在。",
                properties = JSONObject().apply {
                    put(
                        "concepts",
                        arrayProp(
                            description = "概念更新列表",
                            itemProperties = JSONObject().apply {
                                put("name", stringProp("简短概念名"))
                                put(
                                    "mastery",
                                    JSONObject().apply {
                                        put("type", "number")
                                        put("minimum", 0)
                                        put("maximum", 1)
                                        put(
                                            "description",
                                            "基于证据的诚实掌握度估计，0 到 1，不是客套分",
                                        )
                                    },
                                )
                                put(
                                    "misconception",
                                    stringProp("学习者的错误认识，没有则省略或填空字符串"),
                                )
                                put(
                                    "reviewInDays",
                                    JSONObject().apply {
                                        put("type", "integer")
                                        put("minimum", 1)
                                        put("maximum", 60)
                                        put(
                                            "description",
                                            "几天后复习：不稳固 1，正在形成 3，稳固 7，熟练 21",
                                        )
                                    },
                                )
                                put(
                                    "relations",
                                    JSONObject().apply {
                                        put("type", "array")
                                        put(
                                            "items",
                                            JSONObject().apply { put("type", "string") },
                                        )
                                        put(
                                            "description",
                                            "与该概念强相关的其他概念名（前置知识、易混概念、" +
                                                "上下位概念），用于绘制知识地图，没有可省略",
                                        )
                                    },
                                )
                            },
                            itemRequired = listOf("name", "mastery"),
                        ),
                    )
                },
                required = listOf("concepts"),
            ),
        )
        put(
            tool(
                name = "generate_deck",
                description = "生成成体系的讲义/课件（5-10 页，每页一个要点）。" +
                    "学习者要求讲义，或主题适合成体系呈现时调用。body 用 Markdown。",
                properties = JSONObject().apply {
                    put("title", stringProp("讲义标题"))
                    put(
                        "slides",
                        arrayProp(
                            description = "讲义页列表",
                            itemProperties = JSONObject().apply {
                                put("title", stringProp("页标题"))
                                put("body", stringProp("本页内容，Markdown"))
                                put("note", stringProp("讲者备注：讲这一页时提醒自己什么"))
                            },
                            itemRequired = listOf("title", "body"),
                        ),
                    )
                },
                required = listOf("title", "slides"),
            ),
        )
        put(
            tool(
                name = "generate_audio_script",
                description = "写音频讲解脚本（像播客一样自然的口语，不要 Markdown " +
                    "标记；双人对话时交替 speaker）。学习者要求音频讲解时调用。",
                properties = JSONObject().apply {
                    put("title", stringProp("讲解标题"))
                    put(
                        "lines",
                        arrayProp(
                            description = "口语化讲解词列表，按播放顺序排列",
                            itemProperties = JSONObject().apply {
                                put("speaker", stringProp("说话者，如「讲解」"))
                                put("text", stringProp("口语化的讲解词"))
                            },
                            itemRequired = listOf("text"),
                        ),
                    )
                },
                required = listOf("title", "lines"),
            ),
        )

        // ---- v0.8.0 read tools: give the model eyes on local state ----
        put(
            tool(
                name = "get_learner_state",
                description = "查看学习者当前状态：概念掌握度与误解、到期复习、" +
                    "连续天数/XP/等级、学习目标与今日任务。制定教学计划、" +
                    "决定下一步教什么、或学习者问「我学得怎么样」时调用。" +
                    "简单问题不要调用。",
                properties = JSONObject().apply {
                    put(
                        "conceptLimit",
                        JSONObject().apply {
                            put("type", "integer")
                            put("minimum", 1)
                            put("maximum", 60)
                            put("description", "最多返回几个概念，默认 30")
                        },
                    )
                },
                required = emptyList(),
            ),
        )
        put(
            tool(
                name = "search_wrong_answers",
                description = "查错题本：按概念或关键词找学习者答错过的题" +
                    "（题干/选项/正确答案/学习者当时的选择/解析）。复习错题、" +
                    "出变式题、分析薄弱点前调用。",
                properties = JSONObject().apply {
                    put("query", stringProp("概念名或关键词，可空"))
                    put(
                        "mastered",
                        JSONObject().apply {
                            put("type", "boolean")
                            put("description", "true 只查已掌握，false 只查未掌握，省略查全部")
                        },
                    )
                    put(
                        "limit",
                        JSONObject().apply {
                            put("type", "integer")
                            put("minimum", 1)
                            put("maximum", 20)
                            put("description", "最多返回几道，默认 8")
                        },
                    )
                },
                required = emptyList(),
            ),
        )
        put(
            tool(
                name = "search_sources",
                description = "在学习者的资料库中按关键词检索原文摘录。" +
                    "回答需要依据学习者自己的资料时调用，引用时标注 [资料名]。",
                properties = JSONObject().apply {
                    put("query", stringProp("检索关键词或问题"))
                    put(
                        "limit",
                        JSONObject().apply {
                            put("type", "integer")
                            put("minimum", 1)
                            put("maximum", 8)
                            put("description", "最多返回几段摘录，默认 4")
                        },
                    )
                },
                required = listOf("query"),
            ),
        )
        put(
            tool(
                name = "list_sources",
                description = "列出资料库中所有资料的标题与字数。不知道资料库里" +
                    "有什么时先调用这个，再用 search_sources 检索。",
                properties = JSONObject(),
                required = emptyList(),
            ),
        )
        put(
            tool(
                name = "get_review_queue",
                description = "查看到期复习队列：到期闪卡与到期概念的概要。" +
                    "安排复习、学习者问今天该复习什么时调用。",
                properties = JSONObject(),
                required = emptyList(),
            ),
        )
        put(
            tool(
                name = "search_sessions",
                description = "搜索以往学习会话的标题与消息片段，回忆之前学过" +
                    "什么、讲到哪里。学习者提到「上次/之前讲的」时调用。",
                properties = JSONObject().apply {
                    put("query", stringProp("关键词"))
                    put(
                        "limit",
                        JSONObject().apply {
                            put("type", "integer")
                            put("minimum", 1)
                            put("maximum", 10)
                            put("description", "最多返回几条，默认 5")
                        },
                    )
                },
                required = listOf("query"),
            ),
        )
        if (includeWebSearch) {
            put(
                tool(
                    name = "web_search",
                    description = "联网搜索实时信息（新闻、最新数据、时效性事实）。" +
                        "只在答案依赖最新信息或你不确定时调用；引用结果时" +
                        "标注编号并在末尾列参考链接。",
                    properties = JSONObject().apply {
                        put("query", stringProp("搜索查询词"))
                    },
                    required = listOf("query"),
                ),
            )
        }
        if (includeFetchUrl) {
            put(
                tool(
                    name = "fetch_url",
                    description = "抓取一个网页并返回可读正文。学习者给出链接、" +
                        "或搜索结果需要读全文时调用；引用时标注来源链接。",
                    properties = JSONObject().apply {
                        put("url", stringProp("完整的 http/https 链接"))
                        put("offset", JSONObject().apply {
                            put("type", "integer"); put("minimum", 0)
                            put("description", "长文续读起始字符位置，默认 0；上次结果提示有后续时传入")
                        })
                    },
                    required = listOf("url"),
                ),
            )
        }
        if (includeRunJs) {
            put(
                tool(
                    name = "run_js",
                    description = "在设备沙箱中执行 JavaScript（无网络、无文件），" +
                        "返回 console.log 输出与表达式结果。数学计算、数值验证、" +
                        "算法/代码逻辑核对时调用，不要心算硬撑。用 console.log " +
                        "打印中间量；最后表达式的值会作为结果返回。" +
                        "不支持顶层 return/await，异步用 (async () => {...})()。",
                    properties = JSONObject().apply {
                        put("code", stringProp("要执行的 JS 代码"))
                    },
                    required = listOf("code"),
                ),
            )
        }

        // ---- v0.10.0 全实力工具 ----
        put(tool("save_note", "把笔记/总结保存到资料库，之后可检索引用。学习者说「记下来/存一下」或产出了值得长期保留的总结时调用。",
            JSONObject().apply { put("title", stringProp("笔记标题")); put("content", stringProp("笔记正文（Markdown）")) },
            listOf("title", "content")))
        put(tool("create_task", "创建一个学习任务（显示在今日）。学习者布置作业/计划时调用。dateKey 为 yyyy-MM-dd，省略=今天。",
            JSONObject().apply { put("title", stringProp("任务内容")); put("dateKey", stringProp("日期 yyyy-MM-dd，可省略")); put("goalTitle", stringProp("所属目标名，可省略")) },
            listOf("title")))
        put(tool("update_goal", "新建或更新学习目标。学习者定下阶段目标时调用。",
            JSONObject().apply { put("title", stringProp("目标名")); put("deadlineDays", JSONObject().apply{put("type","integer");put("description","几天后截止，可省略")}); put("dailyMinutes", JSONObject().apply{put("type","integer");put("description","每日分钟数，可省略")}) },
            listOf("title")))
        put(tool("schedule_review", "把某个概念安排到指定天数后复习。发现薄弱点需要巩固时调用。",
            JSONObject().apply { put("concept", stringProp("概念名")); put("inDays", JSONObject().apply{put("type","integer");put("minimum",0);put("maximum",60);put("description","几天后复习，0=今天")}) },
            listOf("concept", "inDays")))
        put(tool("add_wrong_answer", "把一道做错的题记入错题本。学习者答错且值得复盘时调用。",
            JSONObject().apply { put("question", stringProp("题干")); put("options", JSONObject().apply{put("type","array");put("items",JSONObject().apply{put("type","string")});put("description","选项")}); put("selectedIndex", JSONObject().apply{put("type","integer")}); put("answerIndex", JSONObject().apply{put("type","integer")}); put("explanation", stringProp("错因与正确思路")); put("concept", stringProp("概念名")) },
            listOf("question", "options", "selectedIndex", "answerIndex")))
        put(tool("update_concept", "更新单个概念掌握度并记录证据链。拿到真实证据（答对/答错/复述/暴露误解）时调用，evidence 写清证据，confidence 为你的置信度 0-1。",
            JSONObject().apply { put("concept", stringProp("概念名")); put("mastery", JSONObject().apply{put("type","number");put("minimum",0);put("maximum",1)}); put("evidence", stringProp("证据文本")); put("confidence", JSONObject().apply{put("type","number");put("minimum",0);put("maximum",1)}); put("misconception", stringProp("错误认识，可省略")) },
            listOf("concept", "mastery", "evidence")))
        put(tool("set_reminder", "设置一个提醒通知。学习者说「提醒我…」时调用。minutesFromNow 为多少分钟后。",
            JSONObject().apply { put("title", stringProp("提醒内容")); put("minutesFromNow", JSONObject().apply{put("type","integer");put("minimum",1);put("maximum",43200)}) },
            listOf("title", "minutesFromNow")))
        if (includeAskUser) {
            put(tool("ask_user", "向学习者结构化提问并等待回答。关键分歧、需要学习者做选择/自评/确认方向时调用；不要滥用，简单问题直接问。给 2-4 个选项，学习者也可自由输入。",
                JSONObject().apply { put("question", stringProp("问题")); put("options", JSONObject().apply{put("type","array");put("items",JSONObject().apply{put("type","string")});put("minItems",2);put("maxItems",4);put("description","2-4 个选项")}) },
                listOf("question", "options")))
        }
        if (includeDelegate) {
            put(tool("delegate", "派 1-3 个子代理并行处理独立子任务（如分别查证三个说法、从不同角度分析），结果汇总回你。复杂多线任务才用，简单任务自己做。子代理只有只读工具。",
                JSONObject().apply { put("tasks", arrayProp("子任务列表（1-3 个）", JSONObject().apply { put("title", stringProp("子任务名")); put("instruction", stringProp("给子代理的完整指令，含背景")) }, listOf("title", "instruction"))) },
                listOf("tasks")))
        }
        put(tool("create_file", "生成一个文件（Markdown/CSV/HTML/JSON/TXT）给学习者，消息内出现文件卡可预览/分享/存资料库。产出表格、讲义、代码清单等适合成文件的内容时调用。",
            JSONObject().apply { put("name", stringProp("文件名（含扩展名）")); put("content", stringProp("文件内容")) },
            listOf("name", "content")))
        put(tool("export_flashcards", "把现有闪卡导出为 Anki 兼容 CSV 文件。学习者想导出/备份闪卡时调用。",
            JSONObject().apply { put("concept", stringProp("只导出该概念的卡，可省略")) },
            emptyList()))
        if (includeImageGen) {
            put(tool("generate_image", "生成一张图片（示意图/插图）。视觉化能明显帮助理解且学习者需要时调用，不要滥用。",
                JSONObject().apply { put("prompt", stringProp("图片描述（英文更佳）")) },
                listOf("prompt")))
        }
        put(tool("update_plan", "维护本轮任务计划清单（学习页顶部进度条）。开始多步骤长任务时先列计划，每完成一步更新状态。steps 每项含 title 与 status(todo/doing/done)。",
            JSONObject().apply { put("steps", arrayProp("计划步骤", JSONObject().apply { put("title", stringProp("步骤")); put("status", stringProp("todo/doing/done")) }, listOf("title", "status"))) },
            listOf("steps")))
        put(tool("save_long_memory", "保存一条跨会话长期记忆（学习者偏好、背景、长期目标、重要结论）。学到值得长期记住的信息时调用，不要存流水账。",
            JSONObject().apply { put("text", stringProp("记忆内容（一句话）")); put("kind", stringProp("类别：偏好/背景/目标/结论")) },
            listOf("text")))
        put(tool("search_long_memory", "检索跨会话长期记忆。需要回忆学习者偏好/背景/之前结论时调用。",
            JSONObject().apply { put("query", stringProp("关键词，可省略=列最近")) },
            emptyList()))
        customToolSchemas.forEach { put(it) }
    }.toString()

    /** One-line human summary of tool arguments for the timeline UI. */
    fun argsSummary(call: ToolCallData): String {
        val args = parseArgs(call.argumentsJson) ?: return ""
        val keys = listOf(
            "query", "url", "concept", "title", "question", "code", "name", "prompt", "text",
        )
        for (key in keys) {
            val value = args.optString(key).trim()
            if (value.isNotEmpty()) {
                return value.replace(Regex("\\s+"), " ").take(80)
            }
        }
        return ""
    }

    /**
     * Synthesizes the equivalent ```plenara-* block text from a tool
     * call, or null when the arguments are malformed / the tool is
     * unknown. The returned block parses with the existing
     * [BlockParser] / [MemoryParser] exactly like model-emitted blocks.
     */
    fun blockFor(call: ToolCallData): String? = runCatching {
        when (call.name) {
            "create_quiz" -> quizBlock(call.argumentsJson)
            "create_flashcards" -> cardsBlock(call.argumentsJson)
            "create_plan" -> planBlock(call.argumentsJson)
            "update_memory" -> memoryBlock(call.argumentsJson)
            "generate_deck" -> deckBlock(call.argumentsJson)
            "generate_audio_script" -> audioBlock(call.argumentsJson)
            else -> null
        }
    }.getOrNull()

    /** Tool-result content sent back to the model after execution. */
    fun resultText(call: ToolCallData, ok: Boolean): String =
        if (ok) {
            "已执行「${label(call.name)}」，内容已呈现给学习者。" +
                "请继续讲解，不要重复输出相同内容。"
        } else {
            "「${label(call.name)}」执行失败：参数不完整或格式有误" +
                "（必填字段缺失或类型不对）。请检查参数后修正并重试一次；" +
                "若仍失败，改用文字继续，不要反复重试。"
        }

    // ---- Block synthesis (shapes mirror BlockParser / MemoryParser) ----

    private fun fence(tag: String, json: String): String =
        "```plenara-$tag\n$json\n```"

    private fun parseArgs(argumentsJson: String): JSONObject? =
        runCatching { JSONObject(argumentsJson.trim()) }.getOrNull()

    /**
     * Quiz block for all four types (v0.12). Fields pass through to the
     * plenara-quiz JSON and the result is validated with the same
     * parser the renderer uses, so a malformed tool call fails here
     * (model retries) instead of rendering as raw JSON.
     */
    private fun quizBlock(argumentsJson: String): String? {
        val root = parseArgs(argumentsJson) ?: return null
        val question = root.optString("question").trim()
        if (question.isEmpty()) return null
        val json = JSONObject().apply {
            put("question", question)
            root.optString("type").trim().takeIf { it.isNotEmpty() }
                ?.let { put("type", it) }
            root.optJSONArray("options")?.let { array ->
                val options = buildList {
                    for (i in 0 until array.length()) {
                        val option = array.optString(i).trim()
                        if (option.isNotEmpty()) add(option)
                    }
                }
                if (options.isNotEmpty()) {
                    put("options", JSONArray(options))
                }
            }
            if (root.has("answerIndex") && !root.isNull("answerIndex")) {
                put("answerIndex", root.optInt("answerIndex", -1))
            }
            root.optJSONArray("answerIndices")?.let { put("answerIndices", it) }
            root.optString("answer").trim().takeIf { it.isNotEmpty() }
                ?.let { put("answer", it) }
            root.optJSONArray("acceptedAnswers")?.let {
                put("acceptedAnswers", it)
            }
            root.optString("referenceAnswer").trim()
                .takeIf { it.isNotEmpty() }
                ?.let { put("referenceAnswer", it) }
            root.optString("rubric").trim().takeIf { it.isNotEmpty() }
                ?.let { put("rubric", it) }
            if (root.has("maxScore") && !root.isNull("maxScore")) {
                put("maxScore", root.optDouble("maxScore", 1.0))
            }
            put("explanation", root.optString("explanation").trim())
            root.optNullableString("concept")?.let { put("concept", it) }
        }
        if (BlockParser.parseQuiz(json.toString()) == null) return null
        return fence("quiz", json.toString())
    }

    /** Bare array: [{"front","back","concept"}] (args wrap it in "cards"). */
    private fun cardsBlock(argumentsJson: String): String? {
        val array = parseArgs(argumentsJson)?.optJSONArray("cards")
            ?: runCatching { JSONArray(argumentsJson.trim()) }.getOrNull()
            ?: return null
        val cards = JSONArray()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val front = obj.optString("front").trim()
            val back = obj.optString("back").trim()
            if (front.isEmpty() || back.isEmpty()) continue
            cards.put(
                JSONObject().apply {
                    put("front", front)
                    put("back", back)
                    obj.optNullableString("concept")?.let { put("concept", it) }
                },
            )
        }
        if (cards.length() == 0) return null
        return fence("cards", cards.toString())
    }

    /** {"title","steps":[{"title"}]} (string steps tolerated in args). */
    private fun planBlock(argumentsJson: String): String? {
        val root = parseArgs(argumentsJson) ?: return null
        val stepsArray = root.optJSONArray("steps") ?: return null
        val steps = JSONArray()
        for (i in 0 until stepsArray.length()) {
            val title = stepsArray.optJSONObject(i)?.optString("title")?.trim()
                ?: stepsArray.optString(i).trim()
            if (title.isNotEmpty()) {
                steps.put(JSONObject().apply { put("title", title) })
            }
        }
        if (steps.length() == 0) return null
        val json = JSONObject().apply {
            put("title", root.optString("title").trim())
            put("steps", steps)
        }
        return fence("plan", json.toString())
    }

    /**
     * {"concepts":[{"name","mastery","misconception","reviewInDays",
     * "relations":[...]}]}
     */
    private fun memoryBlock(argumentsJson: String): String? {
        val root = parseArgs(argumentsJson) ?: return null
        val array = root.optJSONArray("concepts") ?: return null
        val concepts = JSONArray()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val name = obj.optString("name").trim()
            if (name.isEmpty()) continue
            if (!obj.has("mastery") || obj.isNull("mastery")) continue
            val mastery = obj.optDouble("mastery", Double.NaN)
            if (mastery.isNaN()) continue
            val misconception = obj.optString("misconception").trim()
                .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
            val relations = obj.optJSONArray("relations")?.let { relArray ->
                buildList {
                    for (j in 0 until relArray.length()) {
                        val rel = relArray.optString(j).trim()
                        if (rel.isNotEmpty() && rel != name) add(rel)
                    }
                }
            } ?: emptyList()
            concepts.put(
                JSONObject().apply {
                    put("name", name)
                    put("mastery", mastery.coerceIn(0.0, 1.0))
                    if (misconception != null) {
                        put("misconception", misconception)
                    } else {
                        put("misconception", JSONObject.NULL)
                    }
                    put("reviewInDays", obj.optInt("reviewInDays", 1).coerceIn(1, 60))
                    if (relations.isNotEmpty()) {
                        put(
                            "relations",
                            JSONArray().apply { relations.forEach { put(it) } },
                        )
                    }
                },
            )
        }
        if (concepts.length() == 0) return null
        val json = JSONObject().apply { put("concepts", concepts) }
        return fence("memory", json.toString())
    }

    /** {"title","slides":[{"title","body","note"}]} */
    private fun deckBlock(argumentsJson: String): String? {
        val root = parseArgs(argumentsJson) ?: return null
        val slidesArray = root.optJSONArray("slides") ?: return null
        val slides = JSONArray()
        for (i in 0 until slidesArray.length()) {
            val obj = slidesArray.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            val body = obj.optString("body").trim()
            if (title.isEmpty() && body.isEmpty()) continue
            slides.put(
                JSONObject().apply {
                    put("title", title)
                    put("body", body)
                    put("note", obj.optString("note").trim())
                },
            )
        }
        if (slides.length() == 0) return null
        val json = JSONObject().apply {
            put("title", root.optString("title").trim())
            put("slides", slides)
        }
        return fence("deck", json.toString())
    }

    /**
     * {"title","lines":[{"speaker","text"}]} — the block field is
     * "lines" (BlockParser.parseAudio); a "segments" alias in the
     * arguments is accepted and converted.
     */
    private fun audioBlock(argumentsJson: String): String? {
        val root = parseArgs(argumentsJson) ?: return null
        val linesArray = root.optJSONArray("lines")
            ?: root.optJSONArray("segments")
            ?: return null
        val lines = JSONArray()
        for (i in 0 until linesArray.length()) {
            val obj = linesArray.optJSONObject(i)
            if (obj != null) {
                val text = obj.optString("text").trim()
                if (text.isEmpty()) continue
                lines.put(
                    JSONObject().apply {
                        put(
                            "speaker",
                            obj.optString("speaker").trim().ifEmpty { "讲解" },
                        )
                        put("text", text)
                    },
                )
            } else {
                val text = linesArray.optString(i).trim()
                if (text.isNotEmpty()) {
                    lines.put(
                        JSONObject().apply {
                            put("speaker", "讲解")
                            put("text", text)
                        },
                    )
                }
            }
        }
        if (lines.length() == 0) return null
        val json = JSONObject().apply {
            put("title", root.optString("title").trim())
            put("lines", lines)
        }
        return fence("audio", json.toString())
    }

    // ---- Schema builders ----

    private fun tool(
        name: String,
        description: String,
        properties: JSONObject,
        required: List<String>,
    ): JSONObject = JSONObject().apply {
        put("type", "function")
        put(
            "function",
            JSONObject().apply {
                put("name", name)
                put("description", description)
                put(
                    "parameters",
                    JSONObject().apply {
                        put("type", "object")
                        put("properties", properties)
                        put(
                            "required",
                            JSONArray().apply { required.forEach { put(it) } },
                        )
                        put("additionalProperties", false)
                    },
                )
            },
        )
    }

    private fun stringProp(description: String): JSONObject = JSONObject().apply {
        put("type", "string")
        put("description", description)
    }

    private fun arrayProp(
        description: String,
        itemProperties: JSONObject,
        itemRequired: List<String>,
    ): JSONObject = JSONObject().apply {
        put("type", "array")
        put("description", description)
        put(
            "items",
            JSONObject().apply {
                put("type", "object")
                put("properties", itemProperties)
                put(
                    "required",
                    JSONArray().apply { itemRequired.forEach { put(it) } },
                )
                put("additionalProperties", false)
            },
        )
    }

    /** optString that maps missing / JSON null / blank / "null" to null. */
    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).trim()
            .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }
}
