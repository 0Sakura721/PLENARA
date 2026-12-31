package com.plenara.app.ui

import com.plenara.app.agent.BlockParser
import com.plenara.app.agent.QuizData
import com.plenara.app.agent.QuizType
import org.json.JSONObject

/**
 * Renders plenara-* structured blocks inside an exported session Markdown
 * document as readable text, so an export never contains raw block JSON.
 * Ordinary Markdown and non-plenara code fences pass through untouched.
 * A block that fails to parse degrades to a one-line placeholder instead
 * of leaking its payload. plenara-memory is dropped entirely (it is
 * internal learner state, already stripped before export in the
 * ViewModel; this is belt and braces).
 */
internal fun renderPlenaraBlocksForExport(markdown: String): String {
    if (!markdown.contains("```plenara-")) return markdown
    val lines = markdown.replace("\r\n", "\n").split('\n')
    val out = StringBuilder()
    var i = 0
    while (i < lines.size) {
        val trimmed = lines[i].trim()
        val language = if (trimmed.startsWith("```")) {
            trimmed.removePrefix("```").trim().lowercase()
        } else {
            ""
        }
        if (!language.startsWith("plenara-")) {
            out.appendLine(lines[i])
            i++
            continue
        }
        // Collect the fenced body; an unclosed fence runs to the end and
        // is still rendered (or placeholdered), never copied raw.
        val body = StringBuilder()
        i++
        while (i < lines.size && !lines[i].trim().startsWith("```")) {
            body.appendLine(lines[i])
            i++
        }
        if (i < lines.size) i++ // closing fence, if present
        val rendered = renderPlenaraBlock(language, body.toString().trim())
        if (rendered.isNotEmpty()) {
            out.appendLine(rendered)
            out.appendLine()
        }
    }
    return out.toString().trimEnd() + "\n"
}

private fun renderPlenaraBlock(language: String, body: String): String =
    when (language) {
        "plenara-memory" -> ""
        "plenara-deck" -> BlockParser.parseDeck(body)?.let { deck ->
            buildString {
                appendLine(
                    "### 讲义：${deck.title.takeIf { it.isNotBlank() } ?: "未命名讲义"}",
                )
                deck.slides.forEachIndexed { slideIndex, slide ->
                    appendLine()
                    appendLine(
                        "#### ${slideIndex + 1}. " +
                            (slide.title.takeIf { it.isNotBlank() } ?: "未命名页面"),
                    )
                    if (slide.body.isNotBlank()) {
                        appendLine()
                        appendLine(slide.body.trim())
                    }
                    if (slide.note.isNotBlank()) {
                        appendLine()
                        slide.note.trim().lines().forEachIndexed { lineIndex, line ->
                            appendLine(if (lineIndex == 0) "> 备注：$line" else "> $line")
                        }
                    }
                }
            }.trimEnd()
        } ?: unreadableBlock("讲义")

        // v0.19 multi-question: export EVERY question in the block
        // (single object / {"questions":[...]} / bare array), not
        // just the first parseQuiz would return.
        "plenara-quiz" -> BlockParser.parseQuizzes(body)
            .takeIf { it.isNotEmpty() }?.let { quizzes ->
                buildString {
                    appendLine(
                        if (quizzes.size > 1) {
                            "### 测验（共 ${quizzes.size} 题）"
                        } else {
                            "### 测验"
                        },
                    )
                    quizzes.forEachIndexed { index, quiz ->
                        appendLine()
                        if (quizzes.size > 1) {
                            appendLine("#### 第 ${index + 1} 题")
                            appendLine()
                        }
                        appendLine(renderQuizForExport(quiz))
                    }
                }.trimEnd()
            } ?: unreadableBlock("测验")

        "plenara-cards" -> BlockParser.parseCards(body)
            .takeIf { it.isNotEmpty() }?.let { cards ->
                buildString {
                    appendLine("### 闪卡（共 ${cards.size} 张）")
                    cards.forEachIndexed { cardIndex, card ->
                        appendLine()
                        appendLine("${cardIndex + 1}. 正面：${card.front}")
                        appendLine("   背面：${card.back}")
                        card.concept?.let { appendLine("   概念：$it") }
                    }
                }.trimEnd()
            } ?: unreadableBlock("闪卡")

        "plenara-audio" -> BlockParser.parseAudio(body)?.let { audio ->
            buildString {
                appendLine(
                    "### 音频讲解：" +
                        (audio.title.takeIf { it.isNotBlank() } ?: "未命名讲解"),
                )
                audio.segments.forEach { segment ->
                    appendLine()
                    appendLine("**${segment.speaker}**：${segment.text}")
                }
            }.trimEnd()
        } ?: unreadableBlock("音频讲解")

        "plenara-plan" -> BlockParser.parsePlan(body)?.let { plan ->
            buildString {
                appendLine(
                    "### 学习计划：" +
                        (plan.title.takeIf { it.isNotBlank() } ?: "未命名计划"),
                )
                plan.steps.forEachIndexed { stepIndex, step ->
                    appendLine("${stepIndex + 1}. $step")
                }
            }.trimEnd()
        } ?: unreadableBlock("学习计划")

        "plenara-tasks" -> BlockParser.parseTasks(body)?.let { tasks ->
            buildString {
                appendLine(
                    "### 每日任务：" +
                        (tasks.goal.takeIf { it.isNotBlank() } ?: "未命名目标"),
                )
                tasks.tasks.forEach { task ->
                    val whenLabel = when {
                        task.daysFromNow <= 0 -> "今天"
                        task.daysFromNow == 1 -> "明天"
                        else -> "${task.daysFromNow} 天后"
                    }
                    appendLine("- [$whenLabel] ${task.title}")
                }
            }.trimEnd()
        } ?: unreadableBlock("每日任务")

        // Diagram bodies are plain-text graph notation, already readable.
        "plenara-diagram" -> if (body.isBlank()) {
            unreadableBlock("图表")
        } else {
            "### 图表\n\n" + body.lines().joinToString("\n") { "> $it" }
        }

        "plenara-file" -> {
            val name = jsonStringField(body, "name")
            if (name.isNullOrBlank()) {
                unreadableBlock("生成文件")
            } else {
                "> 生成文件：$name（文件本身不在导出文本内）"
            }
        }

        "plenara-image" -> {
            val prompt = jsonStringField(body, "prompt")
            if (prompt.isNullOrBlank()) {
                "> 生成图片（图片本身不在导出文本内）"
            } else {
                "> 生成图片：$prompt（图片本身不在导出文本内）"
            }
        }

        "plenara-ask" -> {
            val question = jsonStringField(body, "question")
            if (question.isNullOrBlank()) {
                unreadableBlock("提问")
            } else {
                "### 提问\n\n$question"
            }
        }

        else -> unreadableBlock("结构化内容")
    }

/** One quiz question as readable Markdown, all four types. */
private fun renderQuizForExport(quiz: QuizData): String = buildString {
    quiz.concept?.let { appendLine("概念：$it") }
    if (quiz.type != QuizType.SINGLE) {
        appendLine("题型：${quiz.type.label}")
    }
    appendLine()
    appendLine(quiz.question)
    if (quiz.options.isNotEmpty()) {
        appendLine()
        quiz.options.forEachIndexed { optionIndex, option ->
            appendLine("${'A' + optionIndex}. $option")
        }
    }
    appendLine()
    when (quiz.type) {
        QuizType.SINGLE, QuizType.MULTIPLE -> {
            val letters = quiz.effectiveAnswerIndices
                .joinToString("") { ('A' + it).toString() }
            val texts = quiz.effectiveAnswerIndices
                .mapNotNull { quiz.options.getOrNull(it) }
                .joinToString("；")
            appendLine(
                "答案：" + listOf(letters, texts)
                    .filter { it.isNotBlank() }.joinToString(". "),
            )
        }
        QuizType.FILL -> appendLine(
            "答案：" + quiz.acceptedAnswers.joinToString(" / "),
        )
        QuizType.SHORT -> {
            if (quiz.referenceAnswer.isNotBlank()) {
                appendLine("参考答案：${quiz.referenceAnswer}")
            }
            if (quiz.rubric.isNotBlank()) {
                appendLine("评分要点：${quiz.rubric}")
            }
        }
    }
    if (quiz.explanation.isNotBlank()) {
        appendLine()
        appendLine("解析：${quiz.explanation}")
    }
}.trimEnd()

private fun unreadableBlock(label: String): String =
    "> [$label 内容无法解析，导出时已省略原始数据]"

/** One string field from a JSON object body; null on any parse failure. */
private fun jsonStringField(body: String, field: String): String? =
    runCatching {
        JSONObject(body).optString(field).trim().takeIf { it.isNotEmpty() }
    }.getOrNull()
