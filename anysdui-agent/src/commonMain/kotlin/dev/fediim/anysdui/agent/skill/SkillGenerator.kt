package dev.fediim.anysdui.agent.skill

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.format.InferenceFormat
import dev.fediim.anysdui.agent.format.InferenceFormatFactory
import dev.fediim.anysdui.agent.format.directjson.DirectJsonPromptGenerator
import dev.fediim.anysdui.agent.format.directjson.protocolReferencedDocuments
import dev.fediim.anysdui.agent.format.structureir.StructureIrPromptGenerator
import dev.fediim.anysdui.agent.format.tsx.TsxPromptGenerator
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.agent.validation.A2uiValidationException
import dev.fediim.anysdui.agent.validation.AgentMessageValidator
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonObject

/**
 * Renders agent skills (`SKILL.md` files) that teach a coding agent to write A2UI Direct JSON for
 * the catalogs: `a2ui-core` with the format's rules and a pre-return lint checklist, and one
 * `a2ui-<name>` per catalog with its components, functions, types and examples, or one `a2ui` skill
 * with everything.
 *
 * A catalog's name is the last segment of its id that is neither `catalog` nor a version (`v1`),
 * without `.json`, reduced to lower-case ASCII letters, digits and `._-` and cut so that the
 * directory has at most 64 characters. An example turn goes to the catalog its first
 * `createSurface` names, else to the first catalog. [Invariant] Every key is `<directory>/SKILL.md`
 * with a directory made by this class; no catalog id can add a path separator or a `..` segment.
 * This class writes nothing: the caller chooses the destination, and on the JVM `exportSkills`
 * writes the result there. [Anti-Pattern] Pass registered catalogs only, never a catalog a renderer
 * sent: `instructions` and descriptions become instructions for a coding agent as they are written
 * (only `a2ui` tags are neutralised). Example turns are the developer's own and are written as they
 * are, tags included. [Recipe] `exportSkills(SkillGenerator(listOf(catalog)).generate(),
 * skillsDir)`
 *
 * @param referencedDocuments as for [DirectJsonPromptGenerator]: the protocol's `common_types.json`
 *   by default, replaced by a map passed.
 * @param monolithic one skill at `a2ui/SKILL.md`; catalog ids then name no directory and none is
 *   refused for its name.
 * @throws A2uiCatalogException without a catalog; for two catalogs with one id; for a catalog whose
 *   `$ref` chain is cyclic or too long; and, unless [monolithic], for an id that leaves no name,
 *   two ids that leave the same name and the name `core`. From `generate` under the conditions of
 *   [DirectJsonPromptGenerator.generate], per catalog.
 * @throws A2uiValidationException for an example a renderer would refuse; each is checked against
 *   no surface.
 * @throws IllegalArgumentException from `generate` for an example the protocol's encoder refuses.
 */
class SkillGenerator(
    catalogs: List<RcCatalog>,
    examples: List<List<A2uiMessage>> = emptyList(),
    referencedDocuments: Map<String, JsonObject> = protocolReferencedDocuments,
    private val monolithic: Boolean = false,
    limits: AgentLimits = AgentLimits(),
) {
    /**
     * Renders agent skills using [inferenceFormatFactory] (such as `StructureIrFormatFactory`) for
     * core syntax and CLI verification guidance.
     *
     * reversible · confirm at the tag gate
     */
    constructor(
        catalogs: List<RcCatalog>,
        examples: List<List<A2uiMessage>> = emptyList(),
        referencedDocuments: Map<String, JsonObject> = protocolReferencedDocuments,
        monolithic: Boolean = false,
        limits: AgentLimits = AgentLimits(),
        inferenceFormatFactory: InferenceFormatFactory,
    ) : this(catalogs, examples, referencedDocuments, monolithic, limits) {
        this.customFormat = inferenceFormatFactory.createFormat(registered, turns, limits)
    }

    private val registered: List<RcCatalog> = catalogs.toList()
    private val turns: List<List<A2uiMessage>> = examples.map { it.toList() }
    private val prompt: DirectJsonPromptGenerator
    private var customFormat: InferenceFormat? = null
    private val directories: List<String>
    private val examplesOf: List<List<List<A2uiMessage>>>

    init {
        // First: the validator runs the reference chain check before anything walks a catalog
        // (RFC-0008 §10.2 row 8).
        val validator = AgentMessageValidator(registered, limits)
        for (turn in turns) {
            val refusal = validator.checked(turn)
            validator.discard()
            if (refusal != null) throw A2uiValidationException(refusal.errors, refusal.readable)
        }
        prompt =
            DirectJsonPromptGenerator(
                registered,
                turns,
                referencedDocuments = referencedDocuments,
                limits = limits,
            )
        directories =
            if (monolithic) emptyList() else directories(registered.map { it.catalogId }, limits)
        val indexOf =
            registered.withIndex().associate { (index, catalog) -> catalog.catalogId to index }
        val byCatalog = turns.groupBy { turn ->
            indexOf[turn.firstNotNullOfOrNull { (it as? CreateSurface)?.catalogId }] ?: 0
        }
        examplesOf = registered.indices.map { byCatalog[it].orEmpty() }
    }

    /** Relative path (`a2ui-core/SKILL.md`) to file content; equal for every call. */
    fun generate(): Map<String, String> {
        val custom = customFormat
        if (monolithic) {
            val body =
                if (custom != null) custom.promptGenerator.generate() + cliGuidanceFor(custom)
                else prompt.generate()
            return mapOf(skill(MONOLITHIC, MONOLITHIC_DESCRIPTION, body))
        }
        val skills = LinkedHashMap<String, String>()
        val coreBody =
            if (custom != null) {
                val rules =
                    when (val gen = custom.promptGenerator) {
                        is StructureIrPromptGenerator -> gen.baseRules()
                        is TsxPromptGenerator -> gen.baseRules()
                        else -> gen.generate()
                    }
                rules + cliGuidanceFor(custom) + CORE_POINTER
            } else {
                prompt.baseRules() + LINT_CHECKLIST + CORE_POINTER
            }
        skills += skill("$PREFIX$CORE", CORE_DESCRIPTION, coreBody)
        directories.forEachIndexed { index, directory ->
            val name = directory.removePrefix(PREFIX)
            skills +=
                skill(
                    directory,
                    "UI component catalog signatures for $name. Use when building $name user interface components.",
                    prompt.catalogText(index) + prompt.examplesText(examplesOf[index]),
                )
        }
        return skills
    }

    private fun skill(directory: String, description: String, body: String): Pair<String, String> =
        "$directory/SKILL.md" to
            "---\nname: ${frontMatterValue(directory)}\n" +
                "description: ${frontMatterValue(description)}\n---\n\n" +
                body

    private companion object {
        const val PREFIX = "a2ui-"
        const val CORE = "core"
        const val MONOLITHIC = "a2ui"
        const val CORE_DESCRIPTION =
            "Core A2UI protocol instructions and syntax rules for UI generation."
        const val MONOLITHIC_DESCRIPTION =
            "Generates interactive user interface components for user requests."
        const val CORE_POINTER =
            "\nThe components, properties and functions of a catalog are in its a2ui-<name> skill.\n"

        private fun cliGuidanceFor(custom: InferenceFormat): String =
            if (custom.promptGenerator is TsxPromptGenerator) TSX_COMPILE_CLI_GUIDANCE
            else COMPILE_CLI_GUIDANCE

        const val COMPILE_CLI_GUIDANCE =
            "\nBefore you return a Structure IR payload, compile and validate it locally with:\n" +
                "`./gradlew :anysdui-agent:compileA2ui --args=\"--format=ir <input.json> <catalog.bundle.json>\"`\n"
        const val TSX_COMPILE_CLI_GUIDANCE =
            "\nBefore you return a TSX payload, typecheck and compile it locally with:\n" +
                "`./gradlew :anysdui-agent:compileA2ui --args=\"--format=tsx --typecheck <input.tsx> <catalog.bundle.json>\"`\n"

        fun directories(catalogIds: List<String>, limits: AgentLimits): List<String> {
            val taken = hashSetOf(CORE)
            return catalogIds.map { id ->
                val echoed = sanitizeEchoed(id, limits.maxEchoedValueChars)
                val segment =
                    skillSegment(id)
                        ?: throw A2uiCatalogException(
                            "The catalog id leaves no skill name: $echoed"
                        )
                if (!taken.add(segment)) {
                    throw A2uiCatalogException(
                        "The skill name '$segment' of catalog $echoed is taken; names must differ."
                    )
                }
                PREFIX + segment
            }
        }
    }
}

/** A directory of 64 characters at most, with the `a2ui-` prefix. */
private const val MAX_SEGMENT_CHARS = 59
private const val MAX_FRONT_MATTER_CHARS = 512
private val YAML_KEYWORDS = setOf("true", "false", "null", "yes", "no", "on", "off", "y", "n")

private fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z'

private fun String.isVersion() =
    length >= 2 && (this[0] == 'v' || this[0] == 'V') && this[1] in '0'..'9'

/**
 * The skill name of [catalogId], or null when nothing is left of it: the blueprint's clean name,
 * then every run of characters outside ASCII `[A-Za-z0-9._-]` as one `-`, lower case, no dot or
 * dash at either end, 59 characters. Characters are reduced before case is folded, so no other
 * letter can become an ASCII one.
 */
internal fun skillSegment(catalogId: String): String? {
    val path = catalogId.replace('\\', '/').removeSuffix(".json")
    val last =
        path
            .split('/')
            .filter { it.isNotEmpty() }
            .dropLastWhile { it.equals("catalog", ignoreCase = true) || it.isVersion() }
            .lastOrNull() ?: return null
    val reduced = StringBuilder()
    var inRun = false
    for (char in last) {
        val kept =
            char.isAsciiLetter() || char in '0'..'9' || char == '.' || char == '_' || char == '-'
        if (kept) reduced.append(if (char in 'A'..'Z') char + ('a' - 'A') else char)
        else if (!inRun) reduced.append('-')
        inRun = !kept
    }
    return reduced
        .trimStart('.', '-')
        .take(MAX_SEGMENT_CHARS)
        .trimEnd('.', '-')
        .toString()
        .ifEmpty { null }
}

/**
 * [raw] as one YAML front-matter value: sanitised and cut to 512 characters, plain when it is
 * unmistakably a plain string (starts with an ASCII letter, holds only ASCII letters, digits,
 * spaces and `._-,`, is no YAML keyword), else double-quoted with `\` and `"` escaped. It holds no
 * line break, so it cannot add a key or end the block.
 */
internal fun frontMatterValue(raw: String): String {
    val value = sanitizeEchoed(raw, MAX_FRONT_MATTER_CHARS)
    val plain =
        value.isNotEmpty() &&
            value[0].isAsciiLetter() &&
            value.lowercase() !in YAML_KEYWORDS &&
            value.all { it.isAsciiLetter() || it in '0'..'9' || it == ' ' || it in "._-," }
    return if (plain) value else "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}

/**
 * The static checks the `a2ui-core` skill asks an agent to run before it returns a payload; the
 * Python skill generator in `tools/catalog-skills` writes the same text, which SkillComparisonTest
 * pins.
 */
internal const val LINT_CHECKLIST: String =
    "\nBefore you return a payload, check it:\n" +
        "- Flat adjacency list: every component is its own entry, and slots hold ids, never component objects.\n" +
        "- No `\"properties\"` wrapper: properties sit next to `id` and `component`.\n" +
        "- Each `{\"@path\": ...}` points at a `dataModel` value of the type the property expects.\n" +
        "- Each form input binds `value` with `@path`, and the submitting event's context lists that path.\n"
