package dev.fediim.anysdui.agent.format.express

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.format.InferenceFormat
import dev.fediim.anysdui.agent.format.InferenceFormatFactory
import dev.fediim.anysdui.agent.format.directjson.CatalogLookup
import dev.fediim.anysdui.agent.parser.Parser
import dev.fediim.anysdui.agent.prompt.PromptGenerator
import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Builds the opt-in A2UI Express compact DSL [InferenceFormat]: prompts teaching line-per-component
 * assignment syntax (`root = Column(children=[head, btn])`, `$/path = value`) paired with a bounded
 * iterative [ExpressParser] with automatic Flat-JSON fallback.
 *
 * [Invariant] Opt-in format leaving `DirectJsonFormatFactory` as `A2uiGenerator`'s default.
 *
 * reversible · confirm at the tag gate
 */
class ExpressFormatFactory : InferenceFormatFactory {
    /**
     * Creates an [ExpressFormat] bound to [catalogs], [examples], and [limits].
     *
     * @throws A2uiCatalogException when [catalogs] is empty.
     *
     * reversible · confirm at the tag gate
     */
    override fun createFormat(
        catalogs: List<RcCatalog>,
        examples: List<List<A2uiMessage>>,
        limits: AgentLimits,
    ): InferenceFormat =
        ExpressFormat(
            catalogs = catalogs.toList(),
            examples = examples.map { it.toList() },
            limits = limits,
        )
}

/**
 * A2UI Express [PromptGenerator] and non-streaming [ExpressParser] for one set of catalogs.
 *
 * reversible · confirm at the tag gate
 */
class ExpressFormat
internal constructor(
    private val catalogs: List<RcCatalog>,
    examples: List<List<A2uiMessage>>,
    private val limits: AgentLimits,
) : InferenceFormat {
    override val promptGenerator: PromptGenerator =
        ExpressPromptGenerator(catalogs, examples, limits)

    /** Returns a new non-streaming [ExpressParser] for one model response. */
    override fun createParser(): Parser = ExpressParser(catalogs = catalogs, limits = limits)
}

/**
 * Generates deterministic prompts teaching A2UI Express compact syntax inside `<a2ui-express>`
 * blocks alongside compact component signatures from [catalogs].
 *
 * [Invariant] Enforces [AgentLimits.maxPromptChars] and neutralizes `a2ui` tags in untrusted
 * catalog text.
 *
 * reversible · confirm at the tag gate
 */
class ExpressPromptGenerator(
    catalogs: List<RcCatalog>,
    examples: List<List<A2uiMessage>> = emptyList(),
    private val limits: AgentLimits = AgentLimits(),
) : PromptGenerator {
    private val catalogList = catalogs.toList()
    private val exampleTurns = examples.map { it.toList() }

    init {
        if (catalogList.isEmpty()) {
            throw A2uiCatalogException("An Express format prompt needs at least one catalog.")
        }
    }

    /** Generates the complete A2UI Express prompt snippet for active catalogs and examples. */
    override fun generate(): String {
        val sb = StringBuilder()
        appendWithinLimit(sb, baseRules())
        for (catalog in catalogList) {
            val lookup = CatalogLookup(catalog, limits = limits)
            val safeId = sanitizeForPrompt(catalog.catalogId, limits.maxEchoedValueChars)
            appendWithinLimit(sb, "\n### Catalog: $safeId\n")
            val sigs = lookup.compactSignatures(catalog.components.keys)
            if (sigs.isNotEmpty()) {
                appendWithinLimit(sb, sigs.values.joinToString("\n"))
                appendWithinLimit(sb, "\n")
            }
        }
        if (exampleTurns.isNotEmpty()) {
            val parser = ExpressParser(catalogList, limits)
            appendWithinLimit(sb, "\n### Examples\n")
            for (turn in exampleTurns) {
                val rendered = parser.decompile(turn)
                if (rendered.isNotEmpty()) {
                    appendWithinLimit(sb, "$EXPRESS_OPEN_TAG\n$rendered\n$EXPRESS_CLOSE_TAG\n")
                }
            }
        }
        return sb.toString()
    }

    private fun baseRules(): String = buildString {
        appendLine(
            "Write UI responses as A2UI Express inside $EXPRESS_OPEN_TAG...$EXPRESS_CLOSE_TAG tags."
        )
        appendLine("Syntax:")
        appendLine("- Directives: @surface <id> (optional, default main), @catalog <catalogId>")
        appendLine(
            "- Components: <id> = <Component>(key=value, ...) — first positional arg fills the primary prop"
        )
        appendLine("- Child references: children=[id1, id2], child=id1")
        appendLine(
            "- Data bindings: \$/path/to/key (in component args) and \$/path/to/key = value (initial data)"
        )
        appendLine("- Actions: @event(action_name) or @event(action_name, key=value)")
    }

    private fun appendWithinLimit(sb: StringBuilder, chunk: String) {
        if (sb.length + chunk.length > limits.maxPromptChars) {
            throw A2uiCatalogException(
                "Express prompt exceeds maxPromptChars (${limits.maxPromptChars})"
            )
        }
        sb.append(chunk)
    }

    companion object {
        const val EXPRESS_OPEN_TAG: String = "<a2ui-express>"
        const val EXPRESS_CLOSE_TAG: String = "</a2ui-express>"
    }
}

internal object ExpressDecompiler {
    const val DEFAULT_SURFACE_ID: String = "main"

    fun decompile(a2uiPayload: List<A2uiMessage>, primaryCatalogId: String): String {
        val sb = StringBuilder()
        var wroteHeader = false
        for (msg in a2uiPayload) {
            when (msg) {
                is CreateSurface -> {
                    if (msg.surfaceId != DEFAULT_SURFACE_ID)
                        sb.appendLine("@surface ${msg.surfaceId}")
                    val cid = msg.catalogId
                    if (cid != null && cid != primaryCatalogId) sb.appendLine("@catalog $cid")
                    wroteHeader = true
                    msg.components?.forEach { sb.appendLine(decompileComponent(it)) }
                    msg.dataModel?.entries?.forEach { (k, v) ->
                        val escaped = k.replace("~", "~0").replace("/", "~1")
                        sb.appendLine("\$/$escaped = ${formatValue(v)}")
                    }
                }
                is UpdateComponents -> {
                    if (!wroteHeader && msg.surfaceId != DEFAULT_SURFACE_ID) {
                        sb.appendLine("@surface ${msg.surfaceId}")
                        wroteHeader = true
                    }
                    msg.components.forEach { sb.appendLine(decompileComponent(it)) }
                }
                is UpdateDataModel -> {
                    if (!wroteHeader && msg.surfaceId != DEFAULT_SURFACE_ID) {
                        sb.appendLine("@surface ${msg.surfaceId}")
                        wroteHeader = true
                    }
                    sb.appendLine("\$${msg.path} = ${formatValue(msg.value)}")
                }
                else -> Unit
            }
        }
        return sb.toString().trimEnd()
    }

    private fun decompileComponent(comp: JsonObject): String {
        val id = (comp["id"] as? JsonPrimitive)?.content ?: "node"
        val type = (comp["component"] as? JsonPrimitive)?.content ?: "Unknown"
        val args =
            comp.entries
                .filter { (k, _) -> k != "id" && k != "component" }
                .joinToString(", ") { (k, v) -> "$k=${formatValue(v)}" }
        return "$id = $type($args)"
    }

    private fun formatValue(element: JsonElement): String {
        val out = StringBuilder()
        val stack = ArrayDeque<Any>().apply { addLast(element) }
        while (stack.isNotEmpty()) {
            when (val item = stack.removeLast()) {
                is String -> out.append(item)
                is JsonNull -> out.append("null")
                is JsonPrimitive -> out.append(if (item.isString) encodeStr(item) else item.content)
                is JsonArray -> {
                    stack.addLast("]")
                    for (i in item.lastIndex downTo 0) {
                        stack.addLast(item[i])
                        if (i > 0) stack.addLast(", ")
                    }
                    stack.addLast("[")
                }
                is JsonObject -> pushObjectForFormat(item, out, stack)
            }
        }
        return out.toString()
    }

    private fun pushObjectForFormat(item: JsonObject, out: StringBuilder, stack: ArrayDeque<Any>) {
        val path =
            if (item.size == 1) (item["@path"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            else null
        if (path != null && ExpressValueParser.canEmitAsBarePointer(path)) {
            out.append('$').append(path)
            return
        }
        val ev = if (item.size == 1) item["event"] as? JsonObject else null
        val evName = (ev?.get("name") as? JsonPrimitive)?.takeIf { it.isString }?.content
        val ctxObj = ev?.get("context") as? JsonObject
        val canEmitEvent =
            ev != null &&
                evName != null &&
                evName.isNotBlank() &&
                ev.keys.all { it == "name" || it == "context" } &&
                (ev["context"] == null || (ctxObj != null && ctxObj.keys.all(::isSimpleIdent)))
        if (canEmitEvent) {
            stack.addLast(")")
            val ctx = ctxObj?.entries?.toList().orEmpty()
            for (i in ctx.lastIndex downTo 0) {
                stack.addLast(ctx[i].value)
                stack.addLast("${ctx[i].key}=")
                stack.addLast(", ")
            }
            val renderedName =
                if (isSimpleIdent(evName)) evName else encodeStr(JsonPrimitive(evName))
            stack.addLast("@event($renderedName")
            return
        }
        stack.addLast("}")
        val entries = item.entries.toList()
        for (i in entries.lastIndex downTo 0) {
            stack.addLast(entries[i].value)
            stack.addLast("${encodeStr(JsonPrimitive(entries[i].key))}: ")
            if (i > 0) stack.addLast(", ")
        }
        stack.addLast("{")
    }

    private fun encodeStr(p: JsonPrimitive): String =
        Json.encodeToString(JsonPrimitive.serializer(), p)

    internal fun isSimpleIdent(s: String): Boolean =
        s.isNotEmpty() &&
            ExpressValueParser.isIdentStart(s[0]) &&
            s.all(ExpressValueParser::isIdentPart)
}
