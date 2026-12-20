package com.plenara.app.agent

/**
 * Course-player timeline (v0.12.2): turns a deck into a flat list of
 * focus steps the player walks through — spotlight one slide element,
 * speak its narration segment, advance. Pure logic, unit-tested.
 *
 * A slide's elements are its title (index 0, when present) followed by
 * body paragraphs. Slides generated with an element script use it as
 * is (focus clamped to real elements); legacy slides fall back to
 * auto-segmentation: note sentences distributed across elements, or
 * the element text itself when there is no note.
 */
object CoursePlayer {

    /** One playable step: page + focused element + narration. */
    data class Step(
        val page: Int,
        val focus: Int,
        val say: String,
    )

    /** Slide elements: title first (when present), then paragraphs. */
    fun elementsOf(slide: SlideData): List<String> = buildList {
        if (slide.title.isNotBlank()) add(slide.title.trim())
        slide.body.split(Regex("\\n\\s*\\n")).forEach { paragraph ->
            val trimmed = paragraph.trim()
            if (trimmed.isNotEmpty()) add(trimmed)
        }
    }

    /** Steps for one slide, from its script or auto-segmented. */
    fun stepsForSlide(page: Int, slide: SlideData): List<Step> {
        val elements = elementsOf(slide)
        if (elements.isEmpty()) return emptyList()
        val scripted = slide.script
            .filter { it.say.isNotBlank() }
            .map {
                Step(
                    page = page,
                    focus = it.focus.coerceIn(0, elements.lastIndex),
                    say = Classroom.cleanSlideText(it.say).trim(),
                )
            }
        if (scripted.isNotEmpty()) return scripted

        val noteSentences = splitSentences(Classroom.cleanSlideText(slide.note))
        if (noteSentences.isEmpty()) {
            return elements.mapIndexed { index, element ->
                Step(page = page, focus = index, say = speakable(element))
            }.filter { it.say.isNotBlank() }
        }
        // Distribute note sentences across elements proportionally so
        // the spotlight roughly tracks the narration.
        val buckets = Array(elements.size) { mutableListOf<String>() }
        noteSentences.forEachIndexed { i, sentence ->
            val bucket = (i * elements.size / noteSentences.size)
                .coerceIn(0, elements.lastIndex)
            buckets[bucket] += sentence
        }
        return elements.mapIndexedNotNull { index, element ->
            val say = buckets[index].joinToString("")
                .ifBlank { speakable(element) }
            if (say.isBlank()) null
            else Step(page = page, focus = index, say = say)
        }
    }

    /** Whole-deck timeline; blank slides contribute no steps. */
    fun timeline(deck: DeckData): List<Step> =
        deck.slides.flatMapIndexed { page, slide -> stepsForSlide(page, slide) }

    /** Index of the first step of [page] at/after [from], or -1. */
    fun firstStepOfPage(steps: List<Step>, page: Int): Int =
        steps.indexOfFirst { it.page == page }

    /** Index of the step focusing [focus] on [page], nearest after. */
    fun stepForElement(steps: List<Step>, page: Int, focus: Int): Int {
        val exact = steps.indexOfFirst { it.page == page && it.focus == focus }
        if (exact >= 0) return exact
        val after = steps.indexOfFirst { it.page == page && it.focus > focus }
        if (after >= 0) return after
        return steps.indexOfLast { it.page == page }
    }

    /** 0..1 progress for the progress bar (step [index] of [total]). */
    fun progress(index: Int, total: Int): Float =
        if (total <= 0) 0f else ((index + 1).toFloat() / total).coerceIn(0f, 1f)

    private fun splitSentences(text: String): List<String> =
        text.trim()
            .split(Regex("(?<=[。！？!?；;\\n])"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    /** Strips Markdown markers so fallback narration reads cleanly. */
    fun speakable(markdown: String): String = markdown
        .replace(Regex("(?m)^\\s{0,3}#{1,6}\\s+"), "")
        .replace(Regex("(?m)^\\s*(?:[-*+•]|\\d{1,3}[.)])\\s+"), "")
        .replace("**", "")
        .replace("__", "")
        .replace("`", "")
        .replace("$", "")
        .replace("|", " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
