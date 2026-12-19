package dev.fediim.anysdui.agent.cli

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.StructureCompileException
import dev.fediim.anysdui.agent.compile.StructureCompileMode
import dev.fediim.anysdui.agent.compile.StructureCompileOptions
import dev.fediim.anysdui.agent.compile.StructureCompiler
import dev.fediim.anysdui.agent.compile.TsxToIrCompiler
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.composite.loadCompositeFile
import dev.fediim.anysdui.agent.composite.loadCompositesDirectory
import dev.fediim.anysdui.agent.format.directjson.DirectJsonParser
import dev.fediim.anysdui.agent.format.tsx.TsxDtsRenderer
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.agent.validation.toPromptText
import dev.fediim.anysdui.validation.catalog.RcCatalog
import dev.fediim.anysdui.validation.exceedsJsonDepth
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

private const val COMPILE_USAGE =
    "usage: compileA2ui [--format=ir|tsx] [--typecheck] [--composites <path>] [--base <base.json>] <input.{json,tsx}> <catalog.bundle.json> [<catalog.bundle.json>...]"

/**
 * Compiles Structure IR JSON or static TSX into `STRICT`-validated A2UI v1.0 wire JSON against
 * catalog bundles, as `./gradlew :anysdui-agent:compileA2ui --args="<input.{json,tsx}>
 * <bundle.json>..."`.
 *
 * Exit code 0: stdout gets canonical Direct JSON messages. Exit code 1: stderr gets sanitized
 * validation/compile or `tsc --noEmit` diagnostics. Exit code 2: stderr gets one line for usage,
 * missing `tsc`, I/O, JSON syntax, catalog/composite, or unsupported `--format` errors.
 */
fun main(args: Array<String>) {
    exitProcess(runCompile(args.toList(), System.out, System.err))
}

/**
 * As [main], writing output to [out] and diagnostics to [err] and returning the exit code.
 *
 * [Invariant] [out] is written only on exit code 0. Unsupported formats fail closed with exit code
 * 2, and `--typecheck` cleans up all temporary `.d.ts`/`.tsx` files in `finally`.
 */
internal fun runCompile(args: List<String>, out: Appendable, err: Appendable): Int {
    val limits = AgentLimits()
    val parsed = parseCompileArgs(args, limits)
    if (parsed is CompileArgsResult.Error) {
        err.appendLine(parsed.message)
        return 2
    }
    val opts = (parsed as CompileArgsResult.Ok)
    val effectiveFormat =
        opts.format ?: if (opts.inputPath.lowercase().endsWith(".tsx")) "tsx" else "ir"
    if (effectiveFormat != "ir" && effectiveFormat != "tsx") {
        val safeFmt = sanitizeEchoed(effectiveFormat, limits.maxEchoedValueChars)
        err.appendLine("compileA2ui: unsupported format '$safeFmt'; expected 'ir' or 'tsx'")
        return 2
    }
    if (opts.typecheck && effectiveFormat != "tsx") {
        err.appendLine("compileA2ui: --typecheck requires --format=tsx or a .tsx input file")
        return 2
    }

    try {
        val catalogs = opts.bundlePaths.map { loadBundle(it) }
        val composites = loadComposites(opts.compositesPath, limits)
        val baseMessages =
            opts.basePath?.let {
                DirectJsonParser(emptyList(), limits = limits).compile(readBounded(it))
            } ?: emptyList()

        val rawInput = readBounded(opts.inputPath)
        if (rawInput.length > limits.maxBlockChars) {
            err.appendLine("compileA2ui: input exceeds maxBlockChars (${limits.maxBlockChars})")
            return 2
        }

        val mode =
            if (opts.basePath != null) StructureCompileMode.EDIT else StructureCompileMode.CREATE

        val result =
            if (effectiveFormat == "tsx") {
                if (opts.typecheck) {
                    val tcExit =
                        runTscTypecheck(
                            rawInput,
                            opts.bundlePaths,
                            catalogs,
                            composites,
                            limits,
                            err,
                        )
                    if (tcExit != 0) return tcExit
                }
                TsxToIrCompiler(catalogs, composites, limits)
                    .compile(
                        rawInput,
                        StructureCompileOptions(mode = mode, baseMessages = baseMessages),
                    )
            } else {
                if (exceedsJsonDepth(rawInput, limits.maxJsonDepth)) {
                    err.appendLine(
                        "compileA2ui: input exceeds maxJsonDepth (${limits.maxJsonDepth})"
                    )
                    return 2
                }
                val inputJson =
                    Json.parseToJsonElement(rawInput) as? JsonObject
                        ?: run {
                            err.appendLine("compileA2ui: input must be a JSON object")
                            return 2
                        }
                StructureCompiler(catalogs, composites, limits)
                    .compile(
                        inputJson,
                        StructureCompileOptions(mode = mode, baseMessages = baseMessages),
                    )
            }

        out.appendLine(DirectJsonParser(emptyList(), limits = limits).decompile(result.messages))
        return 0
    } catch (failure: StructureCompileException) {
        err.appendLine(failure.errors.toPromptText(limits))
        return 1
    } catch (_: IOException) {
        err.appendLine("compileA2ui: a file cannot be read")
    } catch (_: SerializationException) {
        err.appendLine("compileA2ui: input is not valid JSON")
    } catch (failure: IllegalArgumentException) {
        err.appendLine(
            "compileA2ui: " + sanitizeEchoed(failure.message.orEmpty(), limits.maxEchoedValueChars)
        )
    } catch (_: RuntimeException) {
        err.appendLine("compileA2ui: internal error")
    }
    return 2
}

private fun runTscTypecheck(
    tsxSource: String,
    bundlePaths: List<String>,
    catalogs: List<RcCatalog>,
    composites: CompositeRegistry,
    limits: AgentLimits,
    err: Appendable,
): Int {
    val tempFiles = ArrayList<File>()
    try {
        val dtsArgs = ArrayList<String>()
        val fallbackCatalogs = ArrayList<RcCatalog>()
        for (i in bundlePaths.indices) {
            val sibling = resolveSiblingDts(bundlePaths[i])
            if (sibling != null && sibling.isFile) {
                dtsArgs += sibling.absolutePath
            } else {
                fallbackCatalogs += catalogs[i]
            }
        }
        if (fallbackCatalogs.isNotEmpty() || composites.definitions.isNotEmpty()) {
            val genFile = File.createTempFile("a2ui-tc-cat-", ".d.ts")
            tempFiles += genFile
            genFile.writeText(TsxDtsRenderer.render(fallbackCatalogs, composites))
            dtsArgs += genFile.absolutePath
        }
        val tsxFile = File.createTempFile("a2ui-tc-input-", ".tsx")
        tempFiles += tsxFile
        tsxFile.writeText(tsxSource)

        val cmd =
            listOf("tsc", "--noEmit", "--jsx", "react", "--target", "ES2022") +
                dtsArgs +
                tsxFile.absolutePath
        val proc =
            try {
                ProcessBuilder(cmd).redirectErrorStream(true).start()
            } catch (_: IOException) {
                err.appendLine(
                    "compileA2ui: 'tsc' executable was not found on PATH for --typecheck"
                )
                return 2
            }
        val outputBuf = StringBuilder()
        val readerThread =
            Thread(
                    {
                        proc.inputStream.bufferedReader().use { r ->
                            val buf = CharArray(4096)
                            while (true) {
                                val read = r.read(buf)
                                if (read < 0) break
                                if (outputBuf.length < 16_384) outputBuf.append(buf, 0, read)
                            }
                        }
                    },
                    "tsc-output-drain",
                )
                .apply {
                    isDaemon = true
                    start()
                }
        if (!proc.waitFor(30, TimeUnit.SECONDS)) {
            proc.destroyForcibly()
            readerThread.join(500)
            err.appendLine("compileA2ui: tsc --noEmit timed out")
            return 2
        }
        readerThread.join(2_000)
        val output = outputBuf.toString()
        val exitCode = proc.exitValue()
        if (exitCode != 0) {
            err.appendLine(
                "compileA2ui: tsc --noEmit failed: " +
                    sanitizeEchoed(output, limits.maxRepairHintChars)
            )
            return 1
        }
        return 0
    } finally {
        tempFiles.forEach { it.delete() }
    }
}

private fun resolveSiblingDts(bundlePath: String): File? =
    listOf("-catalog.bundle.json", "-catalog.json", ".bundle.json", ".json")
        .firstOrNull { bundlePath.endsWith(it) }
        ?.let { File(bundlePath.removeSuffix(it) + ".d.ts").takeIf(File::isFile) }

private sealed interface CompileArgsResult {
    class Ok(
        val format: String?,
        val typecheck: Boolean,
        val compositesPath: String?,
        val basePath: String?,
        val inputPath: String,
        val bundlePaths: List<String>,
    ) : CompileArgsResult

    class Error(val message: String) : CompileArgsResult
}

private fun parseCompileArgs(args: List<String>, limits: AgentLimits): CompileArgsResult {
    var format: String? = null
    var typecheck = false
    var compositesPath: String? = null
    var basePath: String? = null
    val positional = ArrayList<String>()
    var i = 0
    while (i < args.size) {
        val arg = args[i]
        when {
            arg.startsWith("--format=") -> format = arg.removePrefix("--format=")
            arg == "--format" && i + 1 < args.size -> format = args[++i]
            arg == "--typecheck" -> typecheck = true
            arg.startsWith("--composites=") -> compositesPath = arg.removePrefix("--composites=")
            arg == "--composites" && i + 1 < args.size -> compositesPath = args[++i]
            arg.startsWith("--base=") -> basePath = arg.removePrefix("--base=")
            arg == "--base" && i + 1 < args.size -> basePath = args[++i]
            arg == "--format" || arg == "--composites" || arg == "--base" ->
                return CompileArgsResult.Error(COMPILE_USAGE)
            arg.startsWith("--") ->
                return CompileArgsResult.Error(
                    "compileA2ui: unknown option '${sanitizeEchoed(arg, limits.maxEchoedValueChars)}'"
                )
            else -> positional += arg
        }
        i++
    }
    if (positional.size < 2) return CompileArgsResult.Error(COMPILE_USAGE)
    return CompileArgsResult.Ok(
        format,
        typecheck,
        compositesPath,
        basePath,
        positional[0],
        positional.drop(1),
    )
}

private fun loadComposites(path: String?, limits: AgentLimits): CompositeRegistry =
    when {
        path == null -> CompositeRegistry.EMPTY
        File(path).isDirectory -> loadCompositesDirectory(File(path), limits)
        else -> loadCompositeFile(File(path), limits)
    }
