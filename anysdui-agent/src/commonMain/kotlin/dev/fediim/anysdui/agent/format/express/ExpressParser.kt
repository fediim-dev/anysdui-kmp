package dev.fediim.anysdui.agent.format.express

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.format.directjson.DirectJsonParser
import dev.fediim.anysdui.agent.format.directjson.stripFence
import dev.fediim.anysdui.agent.format.express.ExpressPromptGenerator.Companion.EXPRESS_CLOSE_TAG
import dev.fediim.anysdui.agent.format.express.ExpressPromptGenerator.Companion.EXPRESS_OPEN_TAG
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.Parser
import dev.fediim.anysdui.agent.parser.RawA2uiPart
import dev.fediim.anysdui.agent.parser.RawResponsePart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Non-streaming [Parser] reading `<a2ui-express>` compact DSL blocks and compiling them
 * deterministically into A2UI 1.0 [A2uiMessage]s, with automatic Flat-JSON fallback when the block
 * begins with `{` or `[`.
 *
 * [Invariant] Zero recursion, bounded by [AgentLimits] (`maxResponseChars`, `maxBlockChars`,
 * `maxComponentsPerSurface`, `maxMessagesPerResponse`, `maxJsonDepth`), and fails with a cause-free
 * [A2uiParseException] carrying sanitized diagnostics.
 *
 * reversible · confirm at the tag gate
 */
class ExpressParser(
    catalogs: List<RcCatalog>,
    private val limits: AgentLimits = AgentLimits(),
) : Parser {
    private val catalogList = catalogs.toList()
    private val primaryCatalogId: String
    private val componentSchemas: Map<String, JsonObject>
    private val valueParser = ExpressValueParser(limits)
    private val jsonFallback: DirectJsonParser by lazy {
        DirectJsonParser(catalogList, limits = limits)
    }

    init {
        if (catalogList.isEmpty()) {
            throw A2uiCatalogException("ExpressParser requires at least one catalog.")
        }
        primaryCatalogId = catalogList.first().catalogId
        val schemas = LinkedHashMap<String, JsonObject>()
        for (cat in catalogList) {
            for ((name, schema) in cat.components) {
                if (name !in schemas) schemas[name] = schema
            }
        }
        componentSchemas = schemas
    }

    override val supportsStreaming: Boolean
        get() = false

    override fun hasFormatContent(content: String, complete: Boolean): Boolean {
        val openIdx = content.indexOf(EXPRESS_OPEN_TAG)
        if (openIdx < 0) return false
        return if (complete)
            findCloseTagOutsideString(content, openIdx + EXPRESS_OPEN_TAG.length) >= 0
        else true
    }

    override fun wrap(blocks: List<RawResponsePart>): String =
        blocks.joinToString("\n") { raw ->
            when (val part = raw.part) {
                is TextPart -> part.text
                is RawA2uiPart -> "$EXPRESS_OPEN_TAG\n${part.a2uiRaw}\n$EXPRESS_CLOSE_TAG"
            }
        }

    override fun unwrap(content: String): List<RawResponsePart> {
        if (content.length > limits.maxResponseChars) {
            throw A2uiParseException(
                "Response exceeds maxResponseChars (${limits.maxResponseChars})"
            )
        }
        val parts = ArrayList<RawResponsePart>()
        var cursor = 0
        while (cursor < content.length) {
            val openIdx = content.indexOf(EXPRESS_OPEN_TAG, cursor)
            if (openIdx < 0) {
                val tail = content.substring(cursor).trim()
                if (tail.isNotEmpty()) parts += RawResponsePart(TextPart(tail))
                break
            }
            val before = content.substring(cursor, openIdx).trim()
            if (before.isNotEmpty()) parts += RawResponsePart(TextPart(before))
            val bodyStart = openIdx + EXPRESS_OPEN_TAG.length
            val closeIdx = findCloseTagOutsideString(content, bodyStart)
            if (closeIdx < 0) throw A2uiParseException("Unclosed $EXPRESS_OPEN_TAG block")
            val rawBody = content.substring(bodyStart, closeIdx)
            if (rawBody.length > limits.maxBlockChars) {
                throw A2uiParseException(
                    "Express block exceeds maxBlockChars (${limits.maxBlockChars})"
                )
            }
            parts += RawResponsePart(RawA2uiPart(stripFence(rawBody)), isFinal = true)
            cursor = closeIdx + EXPRESS_CLOSE_TAG.length
        }
        return parts
    }

    override fun parseResponse(content: String, wrapped: Boolean): List<ResponsePart> {
        if (!wrapped) {
            if (content.length > limits.maxResponseChars) {
                throw A2uiParseException(
                    "Response exceeds maxResponseChars (${limits.maxResponseChars})"
                )
            }
            return listOf(A2uiPart(compile(content)))
        }
        var totalMessages = 0
        return unwrap(content).map { raw ->
            when (val part = raw.part) {
                is TextPart -> part
                is RawA2uiPart -> {
                    val compiled = compile(part.a2uiRaw)
                    totalMessages += compiled.size
                    if (totalMessages > limits.maxMessagesPerResponse) {
                        throw A2uiParseException(
                            "Response exceeds maxMessagesPerResponse (${limits.maxMessagesPerResponse})"
                        )
                    }
                    A2uiPart(compiled)
                }
            }
        }
    }

    override fun compile(formatContent: String): List<A2uiMessage> {
        if (formatContent.length > limits.maxBlockChars) {
            throw A2uiParseException(
                "Express block exceeds maxBlockChars (${limits.maxBlockChars})"
            )
        }
        val trimmed = stripFence(formatContent).trim()
        if (trimmed.isEmpty()) throw A2uiParseException("Express block is empty")
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return jsonFallback.compile(trimmed)
        }

        var surfaceId = DEFAULT_SURFACE_ID
        var catalogId = primaryCatalogId
        val components = ArrayList<JsonObject>()
        val seenIds = HashSet<String>()
        val dataUpdates = ArrayList<Pair<String, JsonElement>>()

        for ((lineNum, stmt) in splitLogicalStatements(trimmed)) {
            when {
                isDirective(stmt, "@surface") -> {
                    val value = stmt.removePrefix("@surface").trim()
                    if (value.isEmpty() || value.any { it.isWhitespace() }) {
                        parseError(lineNum, "Directive @surface requires a single non-blank id")
                    }
                    surfaceId = value
                }
                isDirective(stmt, "@catalog") -> {
                    val value = stmt.removePrefix("@catalog").trim()
                    if (value.isEmpty() || value.any { it.isWhitespace() }) {
                        parseError(lineNum, "Directive @catalog requires a single non-blank id")
                    }
                    catalogId = value
                }
                stmt.startsWith("\$/") -> {
                    val eqIdx = stmt.indexOf('=')
                    if (eqIdx <= 1)
                        parseError(lineNum, "Data assignment must follow '\$/path = value'")
                    val pointer = stmt.substring(1, eqIdx).trim()
                    if (!ExpressValueParser.isValidJsonPointer(pointer)) {
                        parseError(lineNum, "Invalid JSON Pointer '$pointer'")
                    }
                    val rhs = stmt.substring(eqIdx + 1).trim()
                    if (rhs.isEmpty()) parseError(lineNum, "Missing value for data path '$pointer'")
                    dataUpdates.add(pointer to valueParser.parseSingleValue(rhs, lineNum))
                }
                else -> {
                    val comp = parseComponentStatement(stmt, lineNum, seenIds)
                    if (components.size + 1 > limits.maxComponentsPerSurface) {
                        throw A2uiParseException(
                            "Express block exceeds maxComponentsPerSurface (${limits.maxComponentsPerSurface})"
                        )
                    }
                    components.add(comp)
                }
            }
        }

        if (components.isEmpty() && dataUpdates.isEmpty()) {
            throw A2uiParseException("Express block defines no components or data entries")
        }

        val totalMessages = 1 + (if (components.isNotEmpty()) 1 else 0) + dataUpdates.size
        if (totalMessages > limits.maxMessagesPerResponse) {
            throw A2uiParseException(
                "Express block exceeds maxMessagesPerResponse (${limits.maxMessagesPerResponse})"
            )
        }

        val messages = ArrayList<A2uiMessage>(totalMessages)
        messages.add(CreateSurface(surfaceId = surfaceId, catalogId = catalogId))
        if (components.isNotEmpty()) {
            messages.add(UpdateComponents(surfaceId = surfaceId, components = components))
        }
        for ((path, value) in dataUpdates) {
            messages.add(UpdateDataModel(surfaceId = surfaceId, path = path, value = value))
        }
        return messages
    }

    override fun decompile(a2uiPayload: List<A2uiMessage>): String =
        ExpressDecompiler.decompile(a2uiPayload, primaryCatalogId)

    private fun parseComponentStatement(
        stmt: String,
        lineNum: Int,
        seenIds: MutableSet<String>,
    ): JsonObject {
        val eqIdx = findTopLevelEquals(stmt)
        if (eqIdx <= 0) parseError(lineNum, "Expected '<id> = <Component>(...)' statement")
        val id = stmt.substring(0, eqIdx).trim()
        if (!isSimpleIdent(id)) parseError(lineNum, "Invalid component id '$id'")
        if (!seenIds.add(id)) parseError(lineNum, "Duplicate component id '$id'")
        val rhs = stmt.substring(eqIdx + 1).trim()
        val openParen = rhs.indexOf('(')
        if (openParen <= 0 || !rhs.endsWith(')')) {
            parseError(lineNum, "Component '$id' must use '<Component>(...)' call syntax")
        }
        val compName = rhs.substring(0, openParen).trim()
        val schema =
            componentSchemas[compName]
                ?: parseError(lineNum, "Unknown component '$compName' for node '$id'")
        val parsedArgs =
            valueParser.parseCallArgs(rhs.substring(openParen + 1, rhs.length - 1), lineNum)
        if (parsedArgs.positional.size > 1) {
            parseError(lineNum, "Component '$compName' accepts at most 1 positional argument")
        }

        val props = LinkedHashMap<String, JsonElement>()
        props["id"] = JsonPrimitive(id)
        props["component"] = JsonPrimitive(compName)
        if (parsedArgs.positional.size == 1) {
            val primaryKey =
                primaryPropertyFor(compName, schema)
                    ?: parseError(
                        lineNum,
                        "Component '$compName' has no single primary property; pass keyword arguments",
                    )
            if (primaryKey in parsedArgs.keyword) {
                parseError(
                    lineNum,
                    "Property '$primaryKey' specified both positionally and by name",
                )
            }
            props[primaryKey] = parsedArgs.positional[0]
        }
        for ((k, v) in parsedArgs.keyword) {
            if (k == "id" || k == "component") {
                parseError(lineNum, "Reserved property '$k' cannot be set inside '$compName(...)'")
            }
            props[k] = v
        }
        return JsonObject(props)
    }

    private fun primaryPropertyFor(compName: String, schema: JsonObject): String? {
        PRIMARY_PROP_OVERRIDES[compName]?.let {
            return it
        }
        val required = LinkedHashSet<String>()
        (schema["required"] as? JsonArray)?.forEach { el ->
            (el as? JsonPrimitive)?.takeIf { it.isString }?.content?.let(required::add)
        }
        (schema["allOf"] as? JsonArray)?.forEach { part ->
            ((part as? JsonObject)?.get("required") as? JsonArray)?.forEach { el ->
                (el as? JsonPrimitive)?.takeIf { it.isString }?.content?.let(required::add)
            }
        }
        required.remove("component")
        required.remove("id")
        return required.singleOrNull()
    }

    private fun splitLogicalStatements(text: String): List<Pair<Int, String>> {
        val result = ArrayList<Pair<Int, String>>()
        val buf = StringBuilder()
        var startLine = 1
        var depth = 0
        var inQuote: Char? = null
        var escape = false

        for ((idx, rawLine) in text.lines().withIndex()) {
            val lineNo = idx + 1
            val trimmed = rawLine.trim()
            if (
                inQuote == null &&
                    depth == 0 &&
                    (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("//"))
            ) {
                continue
            }
            if (buf.isEmpty()) startLine = lineNo
            else buf.append(if (inQuote != null) '\n' else ' ')
            val segment = if (inQuote != null) rawLine else trimmed
            buf.append(segment)
            for (c in segment) {
                if (escape) {
                    escape = false
                    continue
                }
                if (inQuote != null) {
                    if (c == '\\') escape = true else if (c == inQuote) inQuote = null
                    continue
                }
                when (c) {
                    '"',
                    '\'' -> inQuote = c
                    '(',
                    '[',
                    '{' -> depth++
                    ')',
                    ']',
                    '}' -> depth = (depth - 1).coerceAtLeast(0)
                }
            }
            if (inQuote == null && depth == 0) {
                result.add(startLine to buf.toString().trim())
                buf.clear()
            }
        }
        if (buf.isNotEmpty()) {
            if (inQuote != null || depth != 0) {
                parseError(startLine, "Unclosed string or delimiter in Express statement")
            }
            result.add(startLine to buf.toString().trim())
        }
        return result
    }

    private fun findCloseTagOutsideString(content: String, start: Int): Int {
        var inQuote: Char? = null
        var escape = false
        var i = start
        while (i < content.length) {
            val c = content[i]
            if (escape) {
                escape = false
                i++
                continue
            }
            if (inQuote != null) {
                if (c == '\\') escape = true else if (c == inQuote) inQuote = null
                i++
                continue
            }
            if (c == '"' || c == '\'') {
                inQuote = c
                i++
                continue
            }
            if (c == '<' && content.startsWith(EXPRESS_CLOSE_TAG, i)) return i
            i++
        }
        return -1
    }

    private fun isDirective(stmt: String, keyword: String): Boolean =
        stmt == keyword || (stmt.startsWith(keyword) && stmt[keyword.length].isWhitespace())

    private fun findTopLevelEquals(stmt: String): Int {
        var inQuote: Char? = null
        var escape = false
        for (i in stmt.indices) {
            val c = stmt[i]
            if (escape) {
                escape = false
                continue
            }
            if (inQuote != null) {
                if (c == '\\') escape = true else if (c == inQuote) inQuote = null
                continue
            }
            when (c) {
                '"',
                '\'' -> inQuote = c
                '(',
                '[',
                '{' -> return -1
                '=' -> return i
            }
        }
        return -1
    }

    private fun isSimpleIdent(s: String): Boolean = ExpressDecompiler.isSimpleIdent(s)

    private fun parseError(lineNum: Int, message: String): Nothing =
        throw A2uiParseException(
            "Line $lineNum: ${sanitizeEchoed(message, limits.maxEchoedValueChars)}"
        )

    private companion object {
        const val DEFAULT_SURFACE_ID = "main"
        val PRIMARY_PROP_OVERRIDES =
            mapOf(
                "Text" to "text",
                "Icon" to "name",
                "Image" to "url",
                "AudioPlayer" to "url",
                "Video" to "url",
                "Card" to "child",
                "Button" to "child",
                "Column" to "children",
                "Row" to "children",
                "Box" to "children",
                "List" to "children",
            )
    }
}
