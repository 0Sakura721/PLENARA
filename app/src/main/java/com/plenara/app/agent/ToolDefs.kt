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
    )

    fun label(name: String): String = LABELS[name] ?: name

    /** OpenAI-format tools array (JSON string) for ModelParams.toolsJson. */
    fun toolsJson(): String = JSONArray().apply {
        put(
            tool(
                name = "create_quiz",
                description = "出一道选择题检查学习者理解。一块一题；讲解中需要" +
                    "验证掌握程度时调用，答错后换变式再考。",
                properties = JSONObject().apply {
                    put("question", stringProp("题干"))
                    put(
                        "options",
                        JSONObject().apply {
                            put("type", "array")
                            put("items", JSONObject().apply { put("type", "string") })
                            put("minItems", 2)
                            put("description", "选项列表，至少两个")
                        },
                    )
                    put(
                        "answerIndex",
                        JSONObject().apply {
                            put("type", "integer")
                            put("minimum", 0)
                            put("description", "正确选项在 options 中的下标，从 0 开始")
                        },
                    )
                    put("explanation", stringProp("为什么选这个、其他选项错在哪"))
                    put("concept", stringProp("这道题考查的概念名"))
                },
                required = listOf("question", "options", "answerIndex"),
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
    }.toString()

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
            "「${label(call.name)}」执行失败：参数不完整或格式有误。" +
                "请改用文字继续，或修正参数后重试一次。"
        }

    // ---- Block synthesis (shapes mirror BlockParser / MemoryParser) ----

    private fun fence(tag: String, json: String): String =
        "```plenara-$tag\n$json\n```"

    private fun parseArgs(argumentsJson: String): JSONObject? =
        runCatching { JSONObject(argumentsJson.trim()) }.getOrNull()

    /** {"question","options":[...],"answerIndex","explanation","concept"} */
    private fun quizBlock(argumentsJson: String): String? {
        val root = parseArgs(argumentsJson) ?: return null
        val question = root.optString("question").trim()
        if (question.isEmpty()) return null
        val optionsArray = root.optJSONArray("options") ?: return null
        val options = buildList {
            for (i in 0 until optionsArray.length()) {
                val option = optionsArray.optString(i).trim()
                if (option.isNotEmpty()) add(option)
            }
        }
        if (options.size < 2) return null
        if (!root.has("answerIndex") || root.isNull("answerIndex")) return null
        val answerIndex = root.optInt("answerIndex", -1)
        if (answerIndex !in options.indices) return null
        val json = JSONObject().apply {
            put("question", question)
            put("options", JSONArray().apply { options.forEach { put(it) } })
            put("answerIndex", answerIndex)
            put("explanation", root.optString("explanation").trim())
            root.optNullableString("concept")?.let { put("concept", it) }
        }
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
