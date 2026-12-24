package com.example.data.updater

/**
 * Shared structured representation of a LyricBar release's notes.
 *
 * Serves as the single source of truth for:
 * - Compact update-available notification summaries (F3).
 * - Full in-app changelog display (`fullMarkdown`).
 * - Future post-update changelog presentation (F4).
 */
data class StructuredReleaseNotes(
    val versionTag: String,
    val newItems: List<String>,
    val fixedItems: List<String>,
    val otherItems: List<String> = emptyList(),
    val fullMarkdown: String
) {
    val cleanVersionName: String
        get() = versionTag.trim().removePrefix("v").removePrefix("V")

    val hasAnyItems: Boolean
        get() = newItems.isNotEmpty() || fixedItems.isNotEmpty() || otherItems.isNotEmpty()
}

/**
 * Parses GitHub release Markdown into concise, user-facing [StructuredReleaseNotes]
 * while keeping the original detailed markdown intact.
 */
object ReleaseNotesParser {

    const val MAX_SUMMARY_CHARS: Int = 58

    private val HEADING_REGEX = Regex("^#{1,6}\\s+(.+?)\\s*$")
    private val BULLET_REGEX = Regex("^[-*+]\\s+(.+?)\\s*$")
    private val BOLD_PREFIX_REGEX = Regex("^\\*\\*([^*]+)\\*\\*\\s*[:\\-–—]\\s*")
    private val MARKDOWN_LINK_REGEX = Regex("\\[([^\\]]+)]\\([^)]+\\)")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private enum class Section {
        NONE,
        NEW,
        FIXED,
        OTHER
    }

    fun parse(release: ReleaseInfo): StructuredReleaseNotes {
        return parse(versionTag = release.tagName, markdown = release.body)
    }

    fun parse(versionTag: String, markdown: String): StructuredReleaseNotes {
        val raw = markdown.trim()
        if (raw.isEmpty()) {
            return StructuredReleaseNotes(
                versionTag = versionTag,
                newItems = emptyList(),
                fixedItems = emptyList(),
                otherItems = emptyList(),
                fullMarkdown = ""
            )
        }

        val newItems = mutableListOf<String>()
        val fixedItems = mutableListOf<String>()
        val otherItems = mutableListOf<String>()
        var currentSection = Section.NONE

        for (line in raw.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            val headingMatch = HEADING_REGEX.matchEntire(trimmed)
            if (headingMatch != null) {
                currentSection = classifyHeading(headingMatch.groupValues[1])
                continue
            }

            val bulletMatch = BULLET_REGEX.matchEntire(trimmed) ?: continue
            val summary = toSummaryItem(bulletMatch.groupValues[1])
            if (summary.isBlank()) continue

            when (currentSection) {
                Section.NEW -> newItems.add(summary)
                Section.FIXED -> fixedItems.add(summary)
                Section.OTHER, Section.NONE -> otherItems.add(summary)
            }
        }

        return StructuredReleaseNotes(
            versionTag = versionTag,
            newItems = newItems,
            fixedItems = fixedItems,
            otherItems = otherItems,
            fullMarkdown = raw
        )
    }

    private fun classifyHeading(heading: String): Section {
        val normalized = heading.lowercase().trim()
        return when {
            normalized.contains("fixed") ||
                normalized.contains("bug fix") ||
                normalized.contains("bugfix") ||
                normalized == "fixes" -> Section.FIXED

            normalized.contains("added") ||
                normalized.contains("new") ||
                normalized.contains("feature") ||
                normalized.contains("improved") ||
                normalized.contains("enhancement") -> Section.NEW

            else -> Section.OTHER
        }
    }

    /**
     * Converts a single Markdown bullet into a concise, single-line user-facing summary.
     */
    internal fun toSummaryItem(rawLine: String, maxChars: Int = MAX_SUMMARY_CHARS): String {
        val noLinks = MARKDOWN_LINK_REGEX.replace(rawLine) { it.groupValues[1] }

        // If the bullet begins with "**Title**: Detailed description...", prefer the concise title.
        val boldMatch = BOLD_PREFIX_REGEX.find(noLinks)
        val candidate = if (boldMatch != null) {
            boldMatch.groupValues[1]
        } else {
            noLinks
        }

        val cleaned = candidate
            .replace("**", "")
            .replace("__", "")
            .replace("`", "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .trimEnd('.', ';', ',')

        if (cleaned.length <= maxChars) return cleaned

        val limit = (maxChars - 1).coerceAtLeast(1)
        val cut = cleaned.take(limit)
        val lastSpace = cut.lastIndexOf(' ')
        val trimmed = if (lastSpace > limit / 2) cut.substring(0, lastSpace) else cut
        return trimmed.trimEnd('.', ',', ';', ':', '-', ' ') + "…"
    }
}
