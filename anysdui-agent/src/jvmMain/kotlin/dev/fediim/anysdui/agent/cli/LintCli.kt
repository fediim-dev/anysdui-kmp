package dev.fediim.anysdui.agent.cli

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.catalog.InMemoryCatalogProvider
import dev.fediim.anysdui.agent.catalog.checkedValidator
import dev.fediim.anysdui.agent.format.directjson.DirectJsonParser
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.agent.validation.AgentMessageValidator
import dev.fediim.anysdui.agent.validation.AstCanonicalizer
import dev.fediim.anysdui.agent.validation.ModelReadableError
import dev.fediim.anysdui.agent.validation.toModelReadableError
import dev.fediim.anysdui.agent.validation.toPromptText
import dev.fediim.anysdui.validation.catalog.RcCatalog
import java.io.File
import java.io.IOException
import kotlin.system.exitProcess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

private const val USAGE =
    "usage: lintA2ui <candidate.json> <catalog.bundle.json> [<catalog.bundle.json>...]"

/**
 * Lints the A2UI payload in a file against catalog bundles, as `./gradlew :anysdui-agent:lintA2ui
 * --args="<candidate.json> <bundle.json>..."`.
 *
 * The candidate is one A2UI message or a list of them, without `<a2ui-json>` tags. It is
 * canonicalized with [AstCanonicalizer], then validated as [AgentMessageValidator] does.
 *
 * Exit code 0: stdout gets the canonical payload as Direct JSON. Exit code 1: stderr gets the
 * findings, as a repair text. Exit code 2: stderr gets one line for a usage, I/O, parse or catalog
 * error. Exit codes 0 and 1 also write the warnings to stderr, one line each.
 */
fun main(args: Array<String>) {
    exitProcess(runLint(args.toList(), System.out, System.err))
}

/**
 * As [main], writing to [out] and [err] and returning the exit code instead of exiting.
 *
 * [Invariant] [out] is written only on exit code 0. A file over 8 MiB is refused with exit code 2,
 * and any unexpected failure ends as exit code 2 with one fixed line.
 */
internal fun runLint(args: List<String>, out: Appendable, err: Appendable): Int {
    if (args.firstOrNull() == "compile") {
        return runCompile(args.drop(1), out, err)
    }
    if (args.size < 2) {
        err.appendLine(USAGE)
        return 2
    }
    val limits = AgentLimits()
    try {
        val catalogs = args.drop(1).map { loadBundle(it) }
        val parser = DirectJsonParser(emptyList())
        val candidate = parser.compile(readBounded(args[0]))
        val canonical =
            AstCanonicalizer(catalogs.map { checkedValidator(it, limits) }, limits)
                .canonicalize(candidate)
        val validator = AgentMessageValidator(catalogs, limits)
        val refusal = validator.validateReadable(canonical)
        for (warning in validator.advisories) {
            err.appendLine(
                sanitizeEchoed(
                    warning.toModelReadableError().asWarning(),
                    limits.maxRepairHintChars,
                )
            )
        }
        if (refusal.isNotEmpty()) {
            err.appendLine(refusal.toPromptText(limits))
            return 1
        }
        out.appendLine(parser.decompile(canonical))
        return 0
    } catch (failure: IOException) {
        err.appendLine("lintA2ui: a file cannot be read")
    } catch (failure: IllegalArgumentException) {
        // Covers A2uiCatalogException, A2uiParseException and the JSON decoder's exceptions.
        err.appendLine(
            "lintA2ui: " + sanitizeEchoed(failure.message.orEmpty(), limits.maxEchoedValueChars)
        )
    } catch (failure: RuntimeException) {
        err.appendLine("lintA2ui: internal error")
    }
    return 2
}

private const val MAX_FILE_BYTES = 8L * 1024 * 1024

internal fun readBounded(path: String): String {
    val file = File(path)
    if (file.length() > MAX_FILE_BYTES)
        throw IllegalArgumentException("A file is larger than 8 MiB.")
    return file.readText()
}

internal fun loadBundle(path: String): RcCatalog {
    val document = Json.parseToJsonElement(readBounded(path))
    if (document !is JsonObject)
        throw A2uiCatalogException("A catalog bundle must be a JSON object.")
    return InMemoryCatalogProvider(document).load()
}

private fun ModelReadableError.asWarning(): String =
    "warning $path: $expected" + (hint?.let { "; hint: $it" } ?: "")

internal fun Appendable.appendLine(line: String) {
    append(line).append('\n')
}
