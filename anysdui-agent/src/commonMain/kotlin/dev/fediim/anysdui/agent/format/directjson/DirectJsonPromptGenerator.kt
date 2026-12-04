package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.design.DesignGuides
import dev.fediim.anysdui.agent.design.section
import dev.fediim.anysdui.agent.prompt.PromptGenerator
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.AnysduiPlatform
import dev.fediim.anysdui.validation.catalog.RcCatalog
import dev.fediim.anysdui.validation.catalog.publishedCommonTypes
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The documents the A2UI protocol publishes that a catalog's `$ref` names: `common_types.json` at
 * the wire pin (`contract/a2ui/PROVENANCE.md`), under the exact key `common_types.json`.
 *
 * [Invariant] The default `referencedDocuments` of [DirectJsonPromptGenerator],
 * [DirectJsonFormatFactory] and `SkillGenerator`. A map passed in replaces it, never merges with
 * it: `protocolReferencedDocuments + mapOf("x.json" to x)` adds a document and `emptyMap()` leaves
 * the protocol's types external. `CatalogLookup` takes no default.
 */
val protocolReferencedDocuments: Map<String, JsonObject> by lazy {
    mapOf("common_types.json" to publishedCommonTypes)
}

/**
 * Renders the Direct JSON prompt snippet: how to write `<a2ui-json>` blocks, each catalog in the
 * order given (its `instructions`, components, functions), the types they refer to, and the example
 * turns in the order given.
 *
 * A `$ref` resolves in two places only: `#/$defs/<key>` in the document it is written in, and
 * `<name>#/$defs/<key>` when `<name>` is, character for character, a key of `referencedDocuments`
 * (by default [protocolReferencedDocuments]). Any other reference, a `$ref` into another catalog
 * included, is named as an external type; nothing is read or fetched. A type referenced by a
 * property is printed once, under `Types`, as `- "Name": …` with the name quoted and escaped as
 * JSON; a definition a component includes with `allOf` is listed with that component's properties.
 * [Invariant] `generate` is deterministic and costs at most `limits.maxPromptChars` units: one per
 * character of catalog text read or of text written, and one per property, reference and JSON node
 * visited. [Anti-Pattern] Catalog text reaches the model as written, except that it cannot open or
 * close an `a2ui` tag. `instructions` and descriptions of a catalog the renderer sent inline are
 * untrusted; admit such catalogs only where that is acceptable. [Recipe]
 * `DirectJsonPromptGenerator(listOf(catalog), referencedDocuments = mapOf("common_types.json" to
 * commonTypes)).generate()`
 *
 * @param allowedMessages the agent messages the prompt describes; null describes all four.
 * @param referencedDocuments by the exact text a `$ref` writes before `#` (`common_types.json`).
 *   Defaults to [protocolReferencedDocuments]; a map passed replaces it, so `emptyMap()` names the
 *   basic catalog's `checks` as external, not described.
 * @param designGuides guide text added after the schema section; null (the default) adds none.
 *   `<a2ui` and `</a2ui` in guide text lose their `<`.
 * @param platform selects the guide overlay; null adds no guide text.
 * @throws A2uiCatalogException without a catalog; from `generate` past `maxPromptChars`, for a
 *   value nested deeper than `maxJsonDepth`, when a component includes a chain of more than
 *   `maxJsonDepth` definitions that each reference the next.
 * @throws IllegalArgumentException for an `allowedMessages` that is empty or names no A2UI v1.0
 *   agent message; from `generate` for an example the protocol's encoder refuses.
 */
class DirectJsonPromptGenerator(
    catalogs: List<RcCatalog>,
    examples: List<List<A2uiMessage>> = emptyList(),
    allowedMessages: List<String>? = null,
    referencedDocuments: Map<String, JsonObject> = protocolReferencedDocuments,
    private val limits: AgentLimits = AgentLimits(),
    private val designGuides: DesignGuides? = null,
    private val platform: AnysduiPlatform? = null,
) : PromptGenerator {
    private val catalogs = catalogs.toList()
    private val examples = examples.map { it.toList() }
    private val documents = referencedDocuments.toMap()
    private val envelopes: List<String>

    init {
        if (catalogs.isEmpty()) throw A2uiCatalogException("A prompt needs at least one catalog.")
        val allowed = allowedMessages?.toSet()
        if (allowed != null) {
            require(allowed.isNotEmpty()) {
                "allowedMessages names no message; pass null to allow every message."
            }
            val unknown = allowed.firstOrNull { it !in PROMPT_ENVELOPES }
            require(unknown == null) {
                "allowedMessages names no A2UI v1.0 agent message: " +
                    sanitizeEchoed(unknown.orEmpty(), limits.maxEchoedValueChars)
            }
        }
        envelopes = PROMPT_ENVELOPES.keys.filter { allowed == null || it in allowed }
    }

    override fun generate(): String {
        val snippet = PromptSnippet(documents, limits)
        rules(snippet)
        snippet.fixed("\n<a2ui_schema>\n")
        catalogs.forEachIndexed(snippet::catalog)
        snippet.types()
        snippet.fixed("</a2ui_schema>\n")
        designGuides?.section(platform)?.takeIf { it.isNotEmpty() }?.let(snippet::untrusted)
        writeExamples(snippet, examples)
        return snippet.toString()
    }

    /**
     * The part of [generate] that names no catalog: how to write a block and the messages allowed.
     */
    internal fun baseRules(): String = PromptSnippet(documents, limits).also(::rules).toString()

    /**
     * The catalog at [index] as [generate] writes it, with the types it refers to, between the
     * schema tags. Costs up to `maxPromptChars` units of its own, so a caller that renders every
     * catalog spends that per catalog.
     */
    internal fun catalogText(index: Int): String {
        val snippet = PromptSnippet(documents, limits)
        snippet.fixed("<a2ui_schema>\n")
        snippet.catalog(index, catalogs[index])
        snippet.types()
        snippet.fixed("</a2ui_schema>\n")
        return snippet.toString()
    }

    /** [turns] as [generate] writes its examples; empty for no turn. */
    internal fun examplesText(turns: List<List<A2uiMessage>>): String =
        PromptSnippet(documents, limits).also { writeExamples(it, turns) }.toString()

    private fun rules(snippet: PromptSnippet) {
        snippet.fixed(PROMPT_HEAD)
        for (envelope in envelopes) snippet.fixed("- " + PROMPT_ENVELOPES.getValue(envelope) + "\n")
    }

    private fun writeExamples(snippet: PromptSnippet, turns: List<List<A2uiMessage>>) {
        if (turns.isEmpty()) return
        snippet.fixed("\nExamples:\n")
        for (turn in turns) snippet.fixed("$OPEN_TAG>\n" + encoded(turn) + "\n" + CLOSE_TAG + "\n")
    }

    private fun encoded(turn: List<A2uiMessage>): String =
        try {
            A2uiJson.encodeToString(ListSerializer(A2uiMessageSerializer), turn)
        } catch (failure: IllegalArgumentException) {
            throw IllegalArgumentException(
                "An example cannot be written as A2UI JSON: " +
                    sanitizeEchoed(failure.message.orEmpty(), limits.maxEchoedValueChars)
            )
        }
}

/**
 * One snippet being written; the text form of a component is the server's
 * `CatalogFunctions.componentDetail`, generalised to `allOf` parts that are references.
 *
 * A type is a pair of its owner (a catalog's position in the list, or `#` and a referenced
 * document's name) and its key in that owner's `$defs`.
 */
internal class PromptSnippet(documents: Map<String, JsonObject>, private val limits: AgentLimits) {
    private val out = StringBuilder()
    private var spent = 0L
    private val tables = HashMap<String, JsonObject>()
    private val names = HashMap<String, HashMap<String, String>>()
    private val taken = HashSet<String>()
    private val queue = ArrayDeque<Pair<String, String>>()

    init {
        for ((name, document) in documents) (document[DEFS] as? JsonObject)?.let {
            tables[DOCUMENT + name] = it
        }
    }

    override fun toString(): String = out.toString()

    /** Makes [definitions] the `$defs` in which a reference written by [owner] resolves. */
    fun definitions(owner: String, definitions: JsonObject) {
        tables[owner] = definitions
    }

    /** What has been written from position [from] on. */
    fun since(from: Int): String = out.substring(from)

    val length: Int
        get() = out.length

    private fun charge(units: Int) {
        spent += units
        if (spent > limits.maxPromptChars) {
            throw A2uiCatalogException(
                "The catalogs need a prompt longer than maxPromptChars (${limits.maxPromptChars}), " +
                    "or more work than a prompt of that length."
            )
        }
    }

    fun fixed(text: String) {
        charge(text.length)
        out.append(text)
    }

    /** Catalog text on one line: runs of whitespace become one space, none at either end. */
    private fun text(raw: String) = untrusted(collapsed(raw))

    private fun collapsed(raw: String): String {
        charge(raw.length)
        val line = StringBuilder()
        var space = false
        for (char in raw) {
            if (char.isWhitespace()) {
                space = line.isNotEmpty()
            } else {
                if (space) line.append(' ')
                line.append(char)
                space = false
            }
        }
        return line.toString()
    }

    /**
     * Writes catalog text so that it cannot open or close a tag of this prompt: `<a2ui` and
     * `</a2ui` lose their `<`.
     */
    fun untrusted(text: String) {
        charge(text.length)
        for ((index, char) in text.withIndex()) {
            val tag =
                char == '<' &&
                    (text.regionMatches(
                        index + 1,
                        TAG_NAME,
                        0,
                        TAG_NAME.length,
                        ignoreCase = true,
                    ) ||
                        text.regionMatches(
                            index + 1,
                            "/$TAG_NAME",
                            0,
                            TAG_NAME.length + 1,
                            ignoreCase = true,
                        ))
            if (tag) out.append("&lt;") else out.append(char)
        }
    }

    fun catalog(index: Int, catalog: RcCatalog) {
        val owner = index.toString()
        charge(catalog.components.size + catalog.functions.size + catalog.definitions.size)
        tables[owner] = catalog.toSchema()[DEFS] as? JsonObject ?: JsonObject(emptyMap())
        fixed("Catalog ")
        text(catalog.catalogId)
        fixed(" (protocol ")
        text(catalog.protocolVersion)
        fixed(")\n")
        catalog.instructions?.let {
            charge(it.length)
            untrusted(it.trim())
            fixed("\n")
        }
        fixed("\nComponents:\n")
        for ((name, schema) in catalog.components) component(name, schema, owner)
        if (catalog.functions.isNotEmpty()) {
            fixed("Functions:\n")
            for ((name, entry) in catalog.functions) function(name, entry, owner)
            fixed("\n")
        }
    }

    /**
     * A component as it is read: its own declarations and those of every definition it includes.
     */
    private class Parts(var description: String?) {
        val properties = LinkedHashMap<String, Pair<JsonObject, String>>()
        val required = LinkedHashSet<String>()
        val external = ArrayList<String>()
    }

    private fun parts(schema: JsonObject, owner: String): Parts {
        val parts = Parts(schema.string("description"))
        collect(schema, owner, parts.properties, parts.required, parts.external)
        (schema["allOf"] as? JsonArray)?.forEach { part ->
            if (part is JsonObject) {
                collect(part, owner, parts.properties, parts.required, parts.external)
                if (parts.description == null) parts.description = part.string("description")
            } else {
                charge(1)
            }
        }
        return parts
    }

    /** Writes the first line of the component's description, cut after its first sentence. */
    fun summary(schema: JsonObject, owner: String) {
        val description = parts(schema, owner).description.orEmpty()
        charge(description.length)
        val line = description.trim().lineSequence().firstOrNull().orEmpty()
        val end = line.indexOf(". ")
        text(if (end >= 0) line.substring(0, end + 1) else line)
    }

    /** The properties [component] marks as a slot. */
    fun slotProperties(schema: JsonObject, owner: String): Set<String> =
        parts(schema, owner).properties.filterValues { isSlot(it.first) }.keys.toSet()

    private fun isSlot(property: JsonObject): Boolean =
        property.string(REF)?.endsWith("/$CHILD_LIST") == true

    fun component(name: String, schema: JsonObject, owner: String) {
        val parts = parts(schema, owner)
        val properties = parts.properties

        text(name)
        fixed(": ")
        text(parts.description.orEmpty())
        fixed("\n")
        list("Includes: ", parts.external)
        list("Required: ", parts.required)
        if (properties.isNotEmpty()) fixed("Properties:\n")
        for ((propertyName, property) in properties) property(
            propertyName,
            property.first,
            property.second,
        )
        schema["x-example"]?.let {
            fixed("Example: ")
            json(it, owner)
            fixed("\n")
        }
        fixed("\n")
    }

    /** Adds what [part] declares, after what the definition it references declares. */
    private fun collect(
        part: JsonObject,
        owner: String,
        properties: MutableMap<String, Pair<JsonObject, String>>,
        required: MutableSet<String>,
        external: MutableList<String>,
    ) {
        charge(1)
        part.string(REF)?.let { include(it, owner, properties, required, external) }
        collectOwn(part, owner, properties, required)
    }

    /**
     * Adds the definition [ref] names and those it references in turn; the first that does not
     * resolve is external. Where two of them declare one property, the nearer one's is kept.
     */
    private fun include(
        ref: String,
        owner: String,
        properties: MutableMap<String, Pair<JsonObject, String>>,
        required: MutableSet<String>,
        external: MutableList<String>,
    ) {
        val chain = ArrayList<Pair<JsonObject, String>>()
        follow(ref, owner, chain, external)
        for (index in chain.indices.reversed()) collectOwn(
            chain[index].first,
            chain[index].second,
            properties,
            required,
        )
    }

    private fun follow(
        ref: String,
        owner: String,
        chain: MutableList<Pair<JsonObject, String>>,
        external: MutableList<String>,
    ) {
        var next = ref
        var nextOwner = owner
        repeat(limits.maxJsonDepth + 1) {
            charge(1)
            val type = resolve(next, nextOwner)
            if (type == null) {
                external += typeName(next, nextOwner)
                return
            }
            val found = tables.getValue(type.first).getValue(type.second) as JsonObject
            chain += found to type.first
            next = found.string(REF) ?: return
            nextOwner = type.first
        }
        throw A2uiCatalogException(
            "A catalog definition is a chain of more than ${limits.maxJsonDepth} references."
        )
    }

    private fun collectOwn(
        source: JsonObject,
        owner: String,
        properties: MutableMap<String, Pair<JsonObject, String>>,
        required: MutableSet<String>,
    ) {
        (source["properties"] as? JsonObject)?.forEach { (name, property) ->
            charge(1 + name.length)
            if (name != COMPONENT && property is JsonObject) properties[name] = property to owner
        }
        (source["required"] as? JsonArray)?.forEach { entry ->
            val name = (entry as? JsonPrimitive)?.takeIf { it.isString }?.content
            charge(1 + (name?.length ?: 0))
            if (name != null && name != COMPONENT && name != "id") required += name
        }
    }

    private fun list(label: String, items: Collection<String>) {
        if (items.isEmpty()) return
        fixed(label)
        var first = true
        for (item in items) {
            if (!first) fixed(", ")
            first = false
            text(item)
        }
        fixed("\n")
    }

    private fun property(name: String, schema: JsonObject, owner: String) {
        val values = schema["enum"] as? JsonArray
        fixed("- ")
        text(name)
        fixed(" (")
        text(label(schema, owner))
        schema["default"]?.let {
            fixed(", default ")
            json(it, owner)
        }
        fixed("): ")
        text(schema.string("description").orEmpty())
        if (isSlot(schema)) {
            fixed(" Slot: list of child component ids")
            schema.string("x-scope")?.let {
                fixed(", laid out in ")
                text(it)
            }
            fixed(".")
        }
        fixed("\n")
        if (NESTED.any { it in schema }) {
            fixed("    schema: ")
            json(schema, owner, skip = "description")
            fixed("\n")
        }
        val meanings = schema["x-enumDescriptions"] as? JsonObject
        values?.forEach { value ->
            charge(1)
            val content = (value as? JsonPrimitive)?.content ?: return@forEach
            fixed("    - ")
            text(content)
            (meanings?.get(content) as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.let {
                    fixed(": ")
                    text(it.content)
                }
            fixed("\n")
        }
    }

    private fun label(schema: JsonObject?, owner: String): String =
        schema?.string(REF)?.let { typeName(it, owner) }
            ?: schema?.string("type")
            ?: if (schema?.get("enum") is JsonArray) "enum" else "any"

    private fun function(name: String, entry: JsonObject, owner: String) {
        val args = (entry["properties"] as? JsonObject)?.get("args") as? JsonObject
        val required = HashSet<String>()
        (args?.get("required") as? JsonArray)?.forEach {
            charge(1)
            (it as? JsonPrimitive)?.let { argument ->
                charge(argument.content.length)
                required += argument.content
            }
        }
        fixed("- ")
        text(name)
        fixed("(")
        var first = true
        (args?.get("properties") as? JsonObject)?.forEach { (argument, schema) ->
            charge(1)
            if (!first) fixed(", ")
            first = false
            text(argument)
            fixed(if (argument in required) ": " else "?: ")
            text(label(schema as? JsonObject, owner))
        }
        fixed(")")
        entry.string("returnType")?.let {
            fixed(" -> ")
            text(it)
        }
        fixed(": ")
        text(entry.string("description").orEmpty())
        fixed("\n")
    }

    /** [name] with `"` and `\` escaped as JSON escapes them; its length is charged. */
    private fun jsonEscaped(name: String): String {
        charge(name.length)
        val escaped = StringBuilder(name.length)
        for (char in name) {
            if (char == '"' || char == '\\') escaped.append('\\')
            escaped.append(char)
        }
        return escaped.toString()
    }

    /** Prints every type named so far, and those their own JSON names, each once. */
    fun types() {
        if (queue.isEmpty()) return
        fixed("Types:\n")
        while (queue.isNotEmpty()) {
            val type = queue.removeFirst()
            fixed("- \"")
            text(jsonEscaped(names.getValue(type.first).getValue(type.second)))
            fixed("\": ")
            json(tables.getValue(type.first).getValue(type.second), type.first)
            fixed("\n")
        }
    }

    /**
     * The one name of the type [ref] resolves to, queued for [types] on first use; else its last
     * segment, marked.
     */
    private fun typeName(ref: String, owner: String): String {
        val type = resolve(ref, owner)
        if (type == null) {
            val segment = ref.substringAfterLast('/').substringAfterLast('#')
            return sanitizeEchoed(segment, limits.maxEchoedValueChars).ifEmpty { "unnamed" } +
                " (external type)"
        }
        return names.getOrPut(type.first, ::HashMap).getOrPut(type.second) {
            queue += type
            // The name as it is printed, so that two keys that print alike still get two names.
            val key = collapsed(type.second).ifEmpty { "unnamed" }
            var name = key
            var number = 2
            while (!taken.add(name)) {
                charge(1)
                name = key + "#" + number++
            }
            name
        }
    }

    private fun resolve(ref: String, owner: String): Pair<String, String>? {
        charge(ref.length)
        val hash = ref.indexOf('#')
        if (hash < 0 || !ref.startsWith(POINTER, hash + 1)) return null
        val target = if (hash == 0) owner else DOCUMENT + ref.substring(0, hash)
        val key = ref.substring(hash + 1 + POINTER.length)
        return (target to key).takeIf { tables[target]?.get(key) is JsonObject }
    }

    /**
     * The only writer of catalog JSON: counted, depth-bounded, a `$ref` value replaced by the
     * type's name.
     */
    private fun json(value: JsonElement, owner: String, depth: Int = 0, skip: String? = null) {
        charge(1)
        if (depth > limits.maxJsonDepth) {
            throw A2uiCatalogException(
                "A catalog value is nested deeper than maxJsonDepth (${limits.maxJsonDepth})."
            )
        }
        when (value) {
            is JsonObject -> {
                fixed("{")
                var first = true
                for ((key, member) in value) {
                    if (key == skip) continue
                    if (!first) fixed(",")
                    first = false
                    leaf(JsonPrimitive(key))
                    fixed(":")
                    if (key == REF && member is JsonPrimitive && member.isString) {
                        leaf(JsonPrimitive(typeName(member.content, owner)))
                    } else {
                        json(member, owner, depth + 1)
                    }
                }
                fixed("}")
            }
            is JsonArray -> {
                fixed("[")
                value.forEachIndexed { index, item ->
                    if (index > 0) fixed(",")
                    json(item, owner, depth + 1)
                }
                fixed("]")
            }
            is JsonPrimitive -> leaf(value)
        }
    }

    private fun leaf(value: JsonPrimitive) {
        charge(value.content.length + 2)
        // Escapes can make the printed form several times its content.
        untrusted(value.toString())
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private companion object {
        const val DEFS = "\$defs"
        const val REF = "\$ref"
        const val POINTER = "/\$defs/"
        const val DOCUMENT = "#"
        const val COMPONENT = "component"
        const val TAG_NAME = "a2ui"
        const val CHILD_LIST = "ChildList"
        val NESTED = listOf("properties", "items", "oneOf", "anyOf", "allOf")
    }
}
