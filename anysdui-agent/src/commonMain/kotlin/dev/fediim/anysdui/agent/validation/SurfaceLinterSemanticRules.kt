package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.ontology.OntologyReasoner
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val URL_KEYS = setOf("url", "imageUrl", "src", "iconUrl", "modelUrl")
private val BANNED_HOSTS = listOf("example.com", "example.org", "placeholder.com", "localhost")
private val WEB_SCHEMES = setOf("http", "https")
private val DECORATION_OPS = setOf("shadow", "clip", "background", "border")
private const val MAX_HOST_SCAN = 2048

/**
 * Runs the semantic and UX rules over the components [turn] sends: unbound form inputs, an overlay
 * trigger that sends an event, raw Markdown in a plain text, a placeholder URL, padding on both a
 * card and its only layout child, a `padding` op ahead of a decoration op in a modifier array, and
 * [OntologyReasoner] tree/scope/a11y/layout rules. Work is linear in the size of the components.
 */
internal fun SurfaceLinter.semanticRules(turn: SurfaceTurn, sink: FindingSink) {
    if (turn.incoming.isEmpty()) return
    val merged = turn.merged()
    val maxKey = limits.maxEchoedValueChars
    val anyEvent by lazy { merged.values.any { eventOf(it) != null } }
    val overlayTriggers by lazy { overlayTriggerIds(merged, turn.catalogId) }
    val incomingById = HashMap<String, Incoming>(turn.incoming.size)
    for (incoming in turn.incoming) {
        val component = incoming.component
        val base = incoming.base()
        val name = stringOf(component["component"])
        val id = idOf(component)
        if (id != null) incomingById[id] = incoming
        val compCatalogId = componentCatalogId(component, turn.catalogId)
        if (
            name != null &&
                reasoner.isInput(name, compCatalogId) &&
                hasValueProperty(component, turn.catalogId)
        ) {
            val value = component["value"]
            if ((value == null || !isBinding(value)) && anyEvent) {
                sink.add(
                    SurfaceLinter.UNBOUND_FORM_INPUTS,
                    LintSeverity.WARNING,
                    incoming.messageIndex,
                ) {
                    FindingText(
                        if (value == null) base else "$base/value",
                        "input '${echoed(id.orEmpty())}' is not bound to a data path, so its value cannot reach the event",
                        "bind 'value' to a data path such as {\"@path\":\"/form/<field>\"} and list that path in the event's context",
                    )
                }
            }
        }
        if (id != null && id in overlayTriggers) {
            eventOf(component)?.let { event ->
                sink.add(
                    SurfaceLinter.MODAL_TRIGGER_REDUNDANT_ACTION,
                    LintSeverity.WARNING,
                    incoming.messageIndex,
                ) {
                    FindingText(
                        pointerOf(base, event, maxKey),
                        "'${echoed(id)}' is a Modal trigger and also sends an event",
                        "use a non-interactive trigger such as a Text, or drop the event; the Modal opens when its trigger is tapped",
                    )
                }
            }
        }
        if (name != null && reasoner.isPlainText(name, compCatalogId)) {
            val text = stringOf(component["text"])
            if (text != null && hasRawMarkdown(text)) {
                sink.add(
                    SurfaceLinter.RAW_MARKDOWN_IN_TEXT,
                    LintSeverity.WARNING,
                    incoming.messageIndex,
                ) {
                    FindingText(
                        "$base/text",
                        "the text of '${echoed(id.orEmpty())}' holds raw Markdown, which this component shows as typed",
                        "drop the Markdown markers and use the component's typography or variant property, or a separate text component",
                    )
                }
            }
        }
        placeholderUrls(incoming, base, sink)
        paddingBeforeDecoration(incoming, base, sink)
        if (name != null && reasoner.isCard(name, compCatalogId)) {
            doublePadding(turn, incoming, merged, base, sink)
        }
    }

    val fallbackMessageIndex = turn.incoming.first().messageIndex
    val incomingParentOfChild = HashMap<String, Incoming>()
    for (incoming in turn.incoming) {
        val compCatalogId = componentCatalogId(incoming.component, turn.catalogId)
        for (edge in reasoner.slotEdgesOf(incoming.component, compCatalogId)) {
            incomingParentOfChild.getOrPut(edge.targetId) { incoming }
        }
    }
    for (finding in reasoner.evaluate(merged, turn.catalogId)) {
        val raw = finding.jsonPointer.removePrefix("/")
        val compId = raw.substringBefore('/')
        val suffix = if ('/' in raw) "/" + raw.substringAfter('/') else ""
        val target = incomingById[compId]
        val anchor = target ?: incomingParentOfChild[compId] ?: turn.incoming.first()
        val messageIndex = if (target != null) target.messageIndex else anchor.messageIndex
        val pointer = if (target != null) target.base() + suffix else anchor.base()
        sink.add(finding.code, finding.severity, messageIndex) {
            FindingText(pointer, finding.message, finding.hint)
        }
    }
}

private fun SurfaceLinter.placeholderUrls(incoming: Incoming, base: String, sink: FindingSink) {
    walk(incoming.component) { element, frame ->
        if (element !is JsonObject) return@walk
        for (key in URL_KEYS) {
            val url = stringOf(element[key]) ?: continue
            val host = hostOf(url)
            if (host == null || !isBannedHost(host)) continue
            sink.add(SurfaceLinter.PLACEHOLDER_URL, LintSeverity.WARNING, incoming.messageIndex) {
                FindingText(
                    pointerOf(base, Frame(frame, key), limits.maxEchoedValueChars),
                    "'${echoed(key)}' holds a placeholder host '${echoed(host)}'",
                    "use the real address you were given or bind the property to a data path; never invent an example URL",
                )
            }
        }
    }
}

private fun SurfaceLinter.paddingBeforeDecoration(
    incoming: Incoming,
    base: String,
    sink: FindingSink,
) {
    val ops = incoming.component["modifier"] as? JsonArray ?: return
    val types = ops.map { stringOf((it as? JsonObject)?.get("type")) }
    val lastDecoration = types.indexOfLast { it in DECORATION_OPS }
    if (lastDecoration < 0 || types.drop(lastDecoration + 1).any { it == "padding" }) return
    val padding = types.indexOf("padding")
    if (padding < 0 || padding > lastDecoration) return
    sink.add(
        SurfaceLinter.PADDING_BEFORE_DECORATION,
        LintSeverity.WARNING,
        incoming.messageIndex,
    ) {
        FindingText(
            "$base/modifier/$padding",
            "'${echoed(idOf(incoming.component).orEmpty())}' puts a padding op before a decoration op, so the decoration is drawn inside the padding",
            "order the modifier ops shadow, clip, background, border, padding so the decoration covers the padded area",
        )
    }
}

private fun SurfaceLinter.doublePadding(
    turn: SurfaceTurn,
    incoming: Incoming,
    merged: Map<String, JsonObject>,
    base: String,
    sink: FindingSink,
) {
    if (!isPadded(incoming.component["padding"])) return
    val child = slotTargets(incoming.component, turn.catalogId).singleOrNull() ?: return
    val layout = merged[child] ?: return
    val layoutName = stringOf(layout["component"]) ?: return
    if (
        !reasoner.isLayoutContainer(layoutName, componentCatalogId(layout, turn.catalogId)) ||
            !isPadded(layout["padding"])
    ) {
        return
    }
    sink.add(
        SurfaceLinter.DOUBLE_CONTAINER_PADDING,
        LintSeverity.WARNING,
        incoming.messageIndex,
    ) {
        FindingText(
            "$base/padding",
            "'${echoed(idOf(incoming.component).orEmpty())}' and its only child '${echoed(child)}' both set padding",
            "keep the padding on one of them, usually the inner layout",
        )
    }
}

private fun componentCatalogId(component: JsonObject, defaultCatalogId: String?): String? =
    stringOf(component["@catalogId"] ?: component["catalogId"]) ?: defaultCatalogId

private fun SurfaceLinter.hasValueProperty(component: JsonObject, catalogId: String?): Boolean =
    definitionOf(component, catalogId)?.properties?.containsKey("value") == true

private fun isBinding(value: JsonElement): Boolean =
    value is JsonObject && stringOf(value["@path"]) != null

private fun SurfaceLinter.overlayTriggerIds(
    merged: Map<String, JsonObject>,
    defaultCatalogId: String?,
): Set<String> {
    val ids = HashSet<String>()
    for (component in merged.values) {
        val name = stringOf(component["component"]) ?: continue
        if (!reasoner.isModalOverlay(name, componentCatalogId(component, defaultCatalogId)))
            continue
        for (key in listOf("trigger", "entryPointChild")) {
            when (val slot = component[key]) {
                is JsonPrimitive -> stringOf(slot)?.let { ids += it }
                is JsonArray -> slot.forEach { s -> stringOf(s)?.let { ids += it } }
                else -> Unit
            }
        }
    }
    return ids
}

/** The frame of the first `{"event":{"name":<string>}}` object under [component]; null if none. */
private fun eventOf(component: JsonObject): Frame? {
    var found: Frame? = null
    walk(component) { element, frame ->
        if (found != null || element !is JsonObject) return@walk
        val event = element["event"] as? JsonObject ?: return@walk
        if (stringOf(event["name"]) != null) found = Frame(frame, "event")
    }
    return found
}

private fun isPadded(value: JsonElement?): Boolean =
    when (value) {
        is JsonPrimitive -> !value.isString && (value.content.toDoubleOrNull() ?: 0.0) > 0.0
        is JsonObject ->
            value.values.any {
                it is JsonPrimitive && !it.isString && (it.content.toDoubleOrNull() ?: 0.0) > 0.0
            }
        else -> false
    }

/** The lower-case host of [url]: scheme and `//` optional, userinfo and port dropped. */
private fun hostOf(url: String): String? {
    var rest = url.take(MAX_HOST_SCAN).trimStart().replace('\\', '/')
    val scheme = rest.indexOf(':')
    if (scheme > 0 && rest.take(scheme).all { it.isLetterOrDigit() || it in "+-." }) {
        val after = rest.substring(scheme + 1)
        if (after.startsWith("//")) rest = after.substring(2)
        else if (rest.take(scheme).lowercase() in WEB_SCHEMES) rest = after
    } else if (rest.startsWith("//")) rest = rest.substring(2)
    val end = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
    var authority = if (end < 0) rest else rest.substring(0, end)
    authority = authority.substringAfterLast('@')
    if (!authority.startsWith("[")) authority = authority.substringBefore(':')
    return authority.lowercase().trimEnd('.').takeIf { it.isNotEmpty() }
}

private fun isBannedHost(host: String): Boolean = BANNED_HOSTS.any {
    host == it || host.endsWith(".$it")
}

/** Whether [text] starts with a Markdown heading marker or holds `**bold**` or `[label](url)`. */
private fun hasRawMarkdown(text: String): Boolean =
    isHeading(text) || hasBold(text) || hasLink(text)

private fun isHeading(text: String): Boolean {
    var hashes = 0
    while (hashes < text.length && text[hashes] == '#') hashes++
    return hashes in 1..6 && hashes < text.length && text[hashes].isWhitespace()
}

private fun hasBold(text: String): Boolean {
    var from = 0
    while (true) {
        val open = text.indexOf("**", from)
        if (open < 0) return false
        var end = open + 2
        while (end < text.length && text[end] != '*') end++
        if (end > open + 2 && text.startsWith("**", end)) return true
        from = if (end == open + 2) open + 1 else end
    }
}

private fun hasLink(text: String): Boolean {
    var from = 0
    while (true) {
        val open = text.indexOf('[', from)
        if (open < 0) return false
        val close = text.indexOf(']', open + 1)
        if (close < 0) return false
        if (close > open + 1 && close + 1 < text.length && text[close + 1] == '(') {
            val end = text.indexOf(')', close + 2)
            if (end < 0) return false
            if (end > close + 2) return true
        }
        from = close + 1
    }
}
