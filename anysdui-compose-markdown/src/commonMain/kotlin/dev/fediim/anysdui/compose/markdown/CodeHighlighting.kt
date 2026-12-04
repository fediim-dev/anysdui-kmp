package dev.fediim.anysdui.compose.markdown

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.PhraseLocation
import dev.snipme.highlights.model.SyntaxLanguage
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Longest code, as shown, that is highlighted; longer code stays plain. */
internal const val MAX_HIGHLIGHT_CHARS = 20_000

/**
 * Total [highlightCost] a document may spend; later blocks that do not fit stay plain. About 50 ms
 * of analysis on the JVM.
 */
internal const val HIGHLIGHT_BUDGET = 25_000_000L

/** Most tokens [analyzeCode] returns; a block with more stays plain. */
internal const val MAX_HIGHLIGHT_TOKENS = 5_000

/** How long a block's text must stay unchanged before it is analysed, so streaming text is not. */
internal val HIGHLIGHT_DEBOUNCE: Duration = 150.milliseconds

private const val COST_SCAN = 1L
private const val COST_PER_CHAR = 100L
private const val COST_INSERT = 60L
private const val COST_AT_WORD = 1L
private const val COST_EOL = 10L

/** Characters that split a word in the library's annotation locator. */
private const val WORD_DELIMITERS = " ,.:;(){}<>\r\n="

/**
 * The library language to analyse with. [keywords] is false when the language's keywords would
 * colour words of another language (YAML, which is analysed as shell).
 */
internal data class HighlightLanguage(val syntax: SyntaxLanguage, val keywords: Boolean)

private fun languages(): Map<String, HighlightLanguage> {
    val map = HashMap<String, HighlightLanguage>()

    fun add(syntax: SyntaxLanguage, vararg names: String, keywords: Boolean = true) {
        for (name in names) map[name] = HighlightLanguage(syntax, keywords)
    }
    add(SyntaxLanguage.KOTLIN, "kotlin", "kt", "kts")
    add(SyntaxLanguage.JAVA, "java")
    add(SyntaxLanguage.JAVASCRIPT, "javascript", "js", "jsx", "mjs", "cjs")
    add(SyntaxLanguage.TYPESCRIPT, "typescript", "ts", "tsx")
    add(SyntaxLanguage.PYTHON, "python", "py")
    add(SyntaxLanguage.SHELL, "shell", "sh", "bash", "zsh")
    add(SyntaxLanguage.SHELL, "yml", "yaml", keywords = false)
    add(SyntaxLanguage.SWIFT, "swift")
    add(SyntaxLanguage.RUST, "rust", "rs")
    add(SyntaxLanguage.GO, "go", "golang")
    add(SyntaxLanguage.C, "c", "h")
    add(SyntaxLanguage.CPP, "cpp", "c++", "cc", "cxx", "hpp")
    add(SyntaxLanguage.CSHARP, "csharp", "cs")
    add(SyntaxLanguage.DART, "dart")
    add(SyntaxLanguage.RUBY, "ruby", "rb")
    add(SyntaxLanguage.PHP, "php")
    add(SyntaxLanguage.PERL, "perl", "pl")
    add(SyntaxLanguage.COFFEESCRIPT, "coffeescript", "coffee")
    return map
}

private val LANGUAGES: Map<String, HighlightLanguage> = languages()

/**
 * The highlighter language for a fence's first info word, matched case-insensitively against the
 * names and aliases of the supported languages, or null for an unknown, empty or missing one
 * (including `mermaid`), which stays plain.
 */
internal fun highlightLanguage(language: String?): HighlightLanguage? = language?.let {
    LANGUAGES[it.lowercase()]
}

/**
 * A static upper bound on the analyzer's work for [code], in units of about 2 ns on the JVM. The
 * library has quadratic paths (one rescan of the code per symbol, per `@` word, per quote), so the
 * bound is `n*s + 100*n + 60*sum(k^2) + n*sum(|w|) + 10*L*q`: n is the length, k the count of each
 * character that is neither a letter nor whitespace, s the sum of all k, w each word containing `@`
 * when split at the annotation locator's delimiters, L the longest line, and q the count of `#`,
 * `/`, `"` and `'` (each makes the library scan to the end of its line, at about 11-15 ns a
 * character).
 *
 * Runs in one linear pass and never throws.
 */
internal fun highlightCost(code: String): Long {
    val n = code.length.toLong()
    val counts = HashMap<Char, Int>()
    var atWordChars = 0L
    var wordLength = 0L
    var wordHasAt = false
    var lineLength = 0L
    var longestLine = 0L
    for (c in code) {
        if (c == '\n' || c == '\r') {
            lineLength = 0
        } else if (++lineLength > longestLine) {
            longestLine = lineLength
        }
        if (!c.isLetter() && !c.isWhitespace()) counts[c] = (counts[c] ?: 0) + 1
        if (c in WORD_DELIMITERS) {
            if (wordHasAt) atWordChars += wordLength
            wordLength = 0
            wordHasAt = false
        } else {
            wordLength++
            if (c == '@') wordHasAt = true
        }
    }
    if (wordHasAt) atWordChars += wordLength
    var symbols = 0L
    var squares = 0L
    for (k in counts.values) {
        symbols += k
        squares += k.toLong() * k
    }
    val lineScans =
        (counts['#'] ?: 0).toLong() + (counts['/'] ?: 0) + (counts['"'] ?: 0) + (counts['\''] ?: 0)
    return COST_SCAN * n * symbols +
        COST_PER_CHAR * n +
        COST_INSERT * squares +
        COST_AT_WORD * n * atWordChars +
        COST_EOL * longestLine * lineScans
}

/**
 * Decides which code blocks of one document are highlighted, spending [left] units of
 * [highlightCost] greedily in document order.
 */
internal class HighlightBudget(private var left: Long = HIGHLIGHT_BUDGET) {
    /**
     * True, and the cost is spent, only when [language] is supported, [code] (as shown) is at most
     * [MAX_HIGHLIGHT_CHARS] long and its cost fits what is left. A block that is refused spends
     * nothing.
     */
    fun admit(language: String?, code: String): Boolean {
        if (highlightLanguage(language) == null || code.length > MAX_HIGHLIGHT_CHARS) return false
        val cost = highlightCost(code)
        if (cost > left) return false
        left -= cost
        return true
    }
}

/** What a [CodeToken] is; each kind has one colour in [CodeColors]. */
internal enum class TokenKind {
    Keyword,
    Str,
    Comment,
    Number,
    Annotation,
    Punctuation,
}

/** A run of code of one [kind]: [start] inclusive, [end] exclusive, in UTF-16 units. */
@Immutable internal data class CodeToken(val start: Int, val end: Int, val kind: TokenKind)

/**
 * The colour of each token kind, taken from the Material 3 scheme: keyword and annotation
 * `primary`, string `tertiary`, number `secondary`, comment `outline`, punctuation (library marks
 * and punctuations) `onSurfaceVariant`. Plain text keeps the content colour.
 */
@Immutable
internal data class CodeColors(
    val keyword: Color,
    val string: Color,
    val comment: Color,
    val number: Color,
    val annotation: Color,
    val punctuation: Color,
)

/**
 * Test-only seam: when set, it is called once per [analyzeCode] run that [rememberHighlightedCode]
 * starts, on the analysis thread.
 */
internal val LocalCodeAnalysisObserver = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * Tokens of [code] in [language], or null when the analysis fails or finds more than
 * [MAX_HIGHLIGHT_TOKENS] tokens (the code then stays plain).
 *
 * [Invariant] Never throws; any Throwable gives null. Comments and multi-line comments are
 * [TokenKind.Comment]; keyword tokens are dropped when `language.keywords` is false. The caller
 * must have bounded [code] with [HighlightBudget]: the analysis cannot be cancelled.
 */
internal fun analyzeCode(language: HighlightLanguage, code: String): List<CodeToken>? =
    try {
        val found =
            Highlights.Builder().code(code).language(language.syntax).build().getCodeStructure()
        val tokens = ArrayList<CodeToken>()

        fun add(locations: Set<PhraseLocation>, kind: TokenKind) {
            for (l in locations) tokens.add(CodeToken(l.start, l.end, kind))
        }
        add(found.marks, TokenKind.Punctuation)
        add(found.punctuations, TokenKind.Punctuation)
        add(found.literals, TokenKind.Number)
        add(found.annotations, TokenKind.Annotation)
        if (language.keywords) add(found.keywords, TokenKind.Keyword)
        add(found.strings, TokenKind.Str)
        add(found.comments, TokenKind.Comment)
        add(found.multilineComments, TokenKind.Comment)
        if (tokens.size > MAX_HIGHLIGHT_TOKENS) null else tokens
    } catch (e: Throwable) {
        null
    }

private val STYLE_ORDER =
    listOf(
        TokenKind.Punctuation,
        TokenKind.Number,
        TokenKind.Annotation,
        TokenKind.Keyword,
        TokenKind.Str,
        TokenKind.Comment,
    )

/**
 * [code] with each token coloured. Later kinds win where tokens overlap (punctuation, number,
 * annotation, keyword, string, comment); a token outside the text is skipped.
 */
internal fun highlightedCode(
    code: String,
    tokens: List<CodeToken>,
    colors: CodeColors,
): AnnotatedString = buildAnnotatedString {
    append(code)
    for (kind in STYLE_ORDER) {
        val color =
            when (kind) {
                TokenKind.Keyword -> colors.keyword
                TokenKind.Str -> colors.string
                TokenKind.Comment -> colors.comment
                TokenKind.Number -> colors.number
                TokenKind.Annotation -> colors.annotation
                TokenKind.Punctuation -> colors.punctuation
            }
        for (t in tokens) {
            if (t.kind == kind && t.start >= 0 && t.start < t.end && t.end <= code.length) {
                addStyle(SpanStyle(color = color), t.start, t.end)
            }
        }
    }
}

/**
 * [code] for display: plain until its analysis finishes, and always plain when [highlighted] is
 * false or [language] is unsupported.
 *
 * The analysis runs on `Dispatchers.Default` after [HIGHLIGHT_DEBOUNCE], so text that changes
 * faster than that is never analysed; a theme change re-colours the same tokens and does not
 * analyse again. A run that has started cannot be cancelled.
 */
@Composable
internal fun rememberHighlightedCode(
    language: String?,
    code: String,
    highlighted: Boolean,
): AnnotatedString {
    val tokens = remember(language, code) { mutableStateOf<List<CodeToken>?>(null) }
    val observer = LocalCodeAnalysisObserver.current
    LaunchedEffect(language, code, highlighted) {
        val target = if (highlighted) highlightLanguage(language) else null
        if (target != null) {
            delay(HIGHLIGHT_DEBOUNCE)
            tokens.value =
                withContext(Dispatchers.Default) {
                    observer?.invoke()
                    analyzeCode(target, code)
                }
        }
    }
    val scheme = MaterialTheme.colorScheme
    val colors =
        CodeColors(
            keyword = scheme.primary,
            string = scheme.tertiary,
            comment = scheme.outline,
            number = scheme.secondary,
            annotation = scheme.primary,
            punctuation = scheme.onSurfaceVariant,
        )
    val found = tokens.value
    return remember(found, code, colors, highlighted) {
        if (found == null || !highlighted) AnnotatedString(code)
        else highlightedCode(code, found, colors)
    }
}
