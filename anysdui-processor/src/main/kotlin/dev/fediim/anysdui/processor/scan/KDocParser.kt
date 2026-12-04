package dev.fediim.anysdui.processor.scan

// KDoc parsing for component and parameter descriptions in the generated catalog.

internal object KDocParser {
    data class ParsedKDoc(
        val summary: String?,
        val params: Map<String, String>,
        val invariants: List<String>,
        val antiPatterns: List<String>,
    )

    private enum class Section {
        NONE,
        INVARIANT,
        ANTI_PATTERN,
        RECIPE,
        PARAM,
        OTHER_TAG,
    }

    private val PARAM_REGEX = Regex("""^@param\s+([a-zA-Z0-9_]+)\s*(.*)""")
    private val OTHER_TAG_REGEX = Regex("""^@[a-zA-Z]+.*""")
    private val MD_LINK_URL_REGEX = Regex("""\[([^\]]+)\]\([^\)]+\)""")
    private val MD_LINK_REF_REGEX = Regex("""\[([^\]]+)\]\[[^\]]*\]""")
    private val KDOC_LINK_REGEX = Regex("""\[([^\]]+)\]""")
    private val CODE_BLOCK_REGEX = Regex("""```[\s\S]*?```""")
    private val CODE_FENCE_REGEX = Regex("""```[a-zA-Z0-9_-]*\n?|```""")

    fun cleanText(text: String): String {
        var result = text
        result = CODE_BLOCK_REGEX.replace(result, "")
        result = CODE_FENCE_REGEX.replace(result, "")
        result = MD_LINK_URL_REGEX.replace(result, "$1")
        result = MD_LINK_REF_REGEX.replace(result, "$1")
        result = KDOC_LINK_REGEX.replace(result, "$1")
        return result.trim()
    }

    fun parse(docString: String?): ParsedKDoc {
        if (docString.isNullOrBlank()) {
            return ParsedKDoc(null, emptyMap(), emptyList(), emptyList())
        }

        val preprocessed = CODE_BLOCK_REGEX.replace(docString, "")

        val summaryParagraphs = mutableListOf<StringBuilder>()
        var currentSummaryParagraph: StringBuilder? = null
        val invariants = mutableListOf<StringBuilder>()
        val antiPatterns = mutableListOf<StringBuilder>()
        val params = mutableMapOf<String, StringBuilder>()

        var currentSection = Section.NONE
        var currentParamName: String? = null

        val lines = preprocessed.lines()
        for (rawLine in lines) {
            val line = rawLine.trim()

            when {
                line.startsWith("[Invariant]") -> {
                    currentSection = Section.INVARIANT
                    currentSummaryParagraph = null
                    val content = line.removePrefix("[Invariant]").trim()
                    invariants.add(StringBuilder(content))
                }
                line.startsWith("[Anti-Pattern]") -> {
                    currentSection = Section.ANTI_PATTERN
                    currentSummaryParagraph = null
                    val content = line.removePrefix("[Anti-Pattern]").trim()
                    antiPatterns.add(StringBuilder(content))
                }
                line.startsWith("[Banned]") -> {
                    currentSection = Section.ANTI_PATTERN
                    currentSummaryParagraph = null
                    val content = line.removePrefix("[Banned]").trim()
                    antiPatterns.add(StringBuilder(content))
                }
                line.startsWith("[Recipe]") -> {
                    currentSection = Section.RECIPE
                    currentSummaryParagraph = null
                }
                PARAM_REGEX.matches(line) -> {
                    val match = PARAM_REGEX.find(line)!!
                    val name = match.groupValues[1]
                    val content = match.groupValues[2].trim()
                    currentSection = Section.PARAM
                    currentParamName = name
                    currentSummaryParagraph = null
                    params[name] = StringBuilder(content)
                }
                OTHER_TAG_REGEX.matches(line) -> {
                    currentSection = Section.OTHER_TAG
                    currentSummaryParagraph = null
                }
                line.isEmpty() -> {
                    currentSummaryParagraph = null
                    if (currentSection != Section.NONE) {
                        currentSection = Section.NONE
                    }
                }
                else -> {
                    when (currentSection) {
                        Section.NONE -> {
                            if (currentSummaryParagraph == null) {
                                currentSummaryParagraph = StringBuilder(line)
                                summaryParagraphs.add(currentSummaryParagraph)
                            } else {
                                currentSummaryParagraph.append(" ").append(line)
                            }
                        }
                        Section.INVARIANT -> {
                            if (invariants.isNotEmpty()) {
                                if (invariants.last().isNotEmpty()) invariants.last().append(" ")
                                invariants.last().append(line)
                            }
                        }
                        Section.ANTI_PATTERN -> {
                            if (antiPatterns.isNotEmpty()) {
                                if (antiPatterns.last().isNotEmpty())
                                    antiPatterns.last().append(" ")
                                antiPatterns.last().append(line)
                            }
                        }
                        Section.PARAM -> {
                            currentParamName?.let { pName ->
                                params[pName]?.let { sb ->
                                    if (sb.isNotEmpty()) sb.append(" ")
                                    sb.append(line)
                                }
                            }
                        }
                        Section.RECIPE,
                        Section.OTHER_TAG -> {
                            // Ignored
                        }
                    }
                }
            }
        }

        val cleanedSummary =
            summaryParagraphs
                .map { cleanText(it.toString()) }
                .filter { it.isNotBlank() }
                .joinToString("\n\n")
                .ifBlank { null }

        val cleanedParams =
            params
                .mapNotNull { (k, v) ->
                    val cleaned = cleanText(v.toString())
                    if (cleaned.isNotBlank()) k to cleaned else null
                }
                .toMap()

        val cleanedInvariants =
            invariants.map { cleanText(it.toString()) }.filter { it.isNotBlank() }

        val cleanedAntiPatterns =
            antiPatterns.map { cleanText(it.toString()) }.filter { it.isNotBlank() }

        return ParsedKDoc(
            summary = cleanedSummary,
            params = cleanedParams,
            invariants = cleanedInvariants,
            antiPatterns = cleanedAntiPatterns,
        )
    }
}
