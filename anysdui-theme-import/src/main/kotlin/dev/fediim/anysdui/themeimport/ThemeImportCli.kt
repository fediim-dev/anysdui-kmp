package dev.fediim.anysdui.themeimport

import dev.fediim.anysdui.validation.encodeThemeSpec
import java.io.File
import java.io.PrintStream
import kotlin.system.exitProcess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Exit code: the theme was written (or help printed). Unmapped tokens and warnings alone do not
 * change it.
 */
const val EXIT_OK = 0

/**
 * Exit code: the import or its validation reported errors, an input file is missing or not JSON, or
 * `--out` could not be written.
 */
const val EXIT_IMPORT_ERRORS = 1

/** Exit code: the command line was malformed. */
const val EXIT_USAGE = 2

private const val USAGE =
    """Usage:
  theme-import dtcg --light <file> [--dark <file>] [--mapping <file>] --out <file>
  theme-import agenui --in <file> [--mapping <file>] --out <file>

Writes a ThemeSpec JSON file. Unmapped tokens and warnings go to stderr.
Exit codes: 0 written (or help), 1 import/validation errors or an unreadable input (nothing written), 2 usage error."""

private val prettyJson = Json { prettyPrint = true }

fun main(args: Array<String>) {
    exitProcess(runCli(args, System.out, System.err))
}

/**
 * Runs the `theme-import` command with [args], printing the summary to [out] and diagnostics to
 * [err].
 *
 * [SideEffects] Reads the input files and, only when the import has no errors, writes `--out`
 * (creating parent dirs).
 *
 * @return [EXIT_OK], [EXIT_IMPORT_ERRORS] or [EXIT_USAGE].
 */
fun runCli(args: Array<String>, out: PrintStream, err: PrintStream): Int {
    val command = args.firstOrNull()
    if (args.any { it == "--help" || it == "-h" }) {
        out.println(USAGE)
        return EXIT_OK
    }
    if (command == null) {
        err.println(USAGE)
        return EXIT_USAGE
    }
    val options = parseOptions(args.drop(1), err) ?: return EXIT_USAGE
    val required =
        when (command) {
            "dtcg" -> listOf("--light", "--out")
            "agenui" -> listOf("--in", "--out")
            else -> {
                err.println("Unknown command '$command'.\n$USAGE")
                return EXIT_USAGE
            }
        }
    val allowed =
        when (command) {
            "dtcg" -> setOf("--light", "--dark", "--mapping", "--out")
            else -> setOf("--in", "--mapping", "--out")
        }
    val unknown = options.keys - allowed
    val missing = required.filter { it !in options }
    if (unknown.isNotEmpty() || missing.isNotEmpty()) {
        unknown.forEach { err.println("Unknown option $it for '$command'.") }
        missing.forEach { err.println("Missing required option $it.") }
        err.println(USAGE)
        return EXIT_USAGE
    }

    val inputs = mutableMapOf<String, JsonElement>()
    for (flag in allowed - "--out") {
        val path = options[flag] ?: continue
        inputs[flag] = readJson(path, err) ?: return EXIT_IMPORT_ERRORS
    }
    val result =
        when (command) {
            "dtcg" ->
                DtcgImporter.import(
                    inputs.getValue("--light"),
                    inputs["--dark"],
                    inputs["--mapping"],
                )
            else -> AgenuiImporter.import(inputs.getValue("--in"), inputs["--mapping"])
        }

    result.unmapped.forEach { err.println("unmapped: ${it.path}: ${it.reason}") }
    result.warnings.forEach { err.println("warning: $it") }
    result.errors.forEach { err.println("error: $it") }
    if (!result.ok) {
        err.println("${result.errors.size} error(s); nothing written.")
        return EXIT_IMPORT_ERRORS
    }

    val theme = encodeThemeSpec(result.theme)
    val target = File(options.getValue("--out"))
    try {
        target.absoluteFile.parentFile?.mkdirs()
        target.writeText(prettyJson.encodeToString(JsonObject.serializer(), theme) + "\n")
    } catch (e: java.io.IOException) {
        err.println("error: ${target.path}: cannot write (${e.message})")
        return EXIT_IMPORT_ERRORS
    }
    val count =
        listOf("colors", "typography", "fontFamilies", "shapes", "spacing", "elevation").sumOf {
            (theme[it] as? JsonObject)?.size ?: 0
        }
    out.println(
        "Wrote $count tokens to ${target.path} (${result.unmapped.size} unmapped, ${result.warnings.size} warnings)."
    )
    return EXIT_OK
}

/**
 * `--flag value` pairs; null (after printing why) on a dangling or repeated flag or a stray
 * argument.
 */
private fun parseOptions(args: List<String>, err: PrintStream): Map<String, String>? {
    val options = LinkedHashMap<String, String>()
    var i = 0
    while (i < args.size) {
        val flag = args[i]
        val value = args.getOrNull(i + 1)
        when {
            !flag.startsWith("--") -> {
                err.println("Unexpected argument '$flag'.\n$USAGE")
                return null
            }
            value == null || value.startsWith("--") -> {
                err.println("Option $flag needs a value.\n$USAGE")
                return null
            }
            flag in options -> {
                err.println("Option $flag given twice.\n$USAGE")
                return null
            }
        }
        options[flag] = value!!
        i += 2
    }
    return options
}

private fun readJson(path: String, err: PrintStream): JsonElement? {
    val file = File(path)
    if (!file.isFile) {
        err.println("error: $path: file not found")
        return null
    }
    return try {
        Json.parseToJsonElement(file.readText())
    } catch (e: Exception) {
        err.println("error: $path: not valid JSON (${e.message})")
        null
    }
}
