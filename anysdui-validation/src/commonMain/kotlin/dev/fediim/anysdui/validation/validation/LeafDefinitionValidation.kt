package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.A2uiRegex
import dev.fediim.anysdui.validation.RegexStepBudget
import dev.fediim.anysdui.validation.RegexStepLimitException
import dev.fediim.anysdui.validation.SafeRegex
import dev.fediim.anysdui.validation.SchemaWalkAllowance
import dev.fediim.anysdui.validation.echoedId
import kotlin.concurrent.Volatile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** The schema units a validated message starts with; each leaf-checked property value adds more. */
internal const val LEAF_BASE_UNITS = 1 shl 16

/**
 * The schema units one JSON node of a leaf-checked property value adds to its message's allowance.
 * 8 keeps a 256 KB message under the 1 s (JVM) and 2 s (JS, Wasm) bound.
 */
internal const val LEAF_UNITS_PER_NODE = 8

/**
 * The regex steps all leaf `pattern` work of one validated message may be charged: a pattern
 * analysis, a code-point scan and a run's step bound.
 */
internal const val MAX_LEAF_PATTERN_STEPS = 1L shl 25

private const val MAX_HASHED_ENUMS = 16
private const val HASHED_ENUM_MIN_MEMBERS = 17

internal class LeafBudgetExceeded : RuntimeException()

/** An enum's primitive members in canonical form, and the members that are objects or arrays. */
internal class HashedEnum(val primitives: Set<String>, val composites: List<JsonElement>)

/**
 * What the leaf `$defs` checks and the call [walk] of one validated message may spend: one per
 * `validateTree`, or per lone `validateComponent`, shared by all its components.
 *
 * Schema units are credited before a value is evaluated ([credit]: [LEAF_BASE_UNITS], then
 * [LEAF_UNITS_PER_NODE] per JSON node and Σ key.length/64). Regex steps are capped at
 * [MAX_LEAF_PATTERN_STEPS]; with a [hostBudget] each also needs the host's bucket to hold it.
 *
 * [Invariant] [unitsSpent] never exceeds [unitsCredited] and [regexCharged] never exceeds
 * [MAX_LEAF_PATTERN_STEPS]: a charge that does not fit throws [LeafBudgetExceeded] and spends
 * nothing; a regex charge the host bucket cannot hold also calls `reportExhausted()` on it. Not
 * safe to share across threads.
 */
internal class LeafAllowance(private val hostBudget: RegexStepBudget?) {
    var unitsCredited: Long = LEAF_BASE_UNITS.toLong()
        private set

    var unitsSpent: Long = 0
        private set

    var regexCharged: Long = 0
        private set

    val walk = SchemaWalkAllowance()

    /** Hashed enums of this message, found by identity of their array; at most 16. */
    val hashedEnums: MutableList<Pair<JsonArray, HashedEnum>> = ArrayList()

    fun credit(nodes: Long) {
        unitsCredited += nodes * LEAF_UNITS_PER_NODE
    }

    /** Credits [units] more, for work proportional to a value's key lengths. */
    fun creditUnits(units: Long) {
        unitsCredited += units
    }

    fun chargeUnits(units: Long) {
        if (units > unitsCredited - unitsSpent) throw LeafBudgetExceeded()
        unitsSpent += units
    }

    fun chargeRegex(steps: Long) {
        if (steps > MAX_LEAF_PATTERN_STEPS - regexCharged) throw LeafBudgetExceeded()
        hostBudget?.let {
            if (it.available() < steps) {
                it.reportExhausted()
                throw LeafBudgetExceeded()
            }
        }
        regexCharged += steps
    }

    fun spendHost(steps: Int) {
        hostBudget?.spend(steps)
    }
}

/**
 * The error for [value], the value of property [propName], when it breaks a leaf `$defs` definition
 * of [defs] that [schema] (the property's own schema) reaches; null when it matches, or when no
 * leaf is reached.
 *
 * A leaf is a local `#/$defs/<Name>` object definition that is not `anyComponent`, `anyFunction` or
 * one the validator has a shape rule for. Outside a leaf only `items` and `properties` are
 * followed. Inside one, the keywords `type`, `enum`, `const`, `pattern`, `minimum`, `maximum`,
 * `exclusiveMinimum`, `exclusiveMaximum`, `required`, `properties`, `items`, `allOf`, `anyOf`,
 * `oneOf`, `additionalProperties: false`, `unevaluatedProperties: false` and `$ref` are judged;
 * others are ignored. A `$ref` to a non-leaf, a missing definition or another document matches and
 * evaluates no property names. A position holding an object with a string `@call` or `@path` is not
 * judged. Numbers are equal when their canonical decimal forms are (`1` equals `1.0`).
 *
 * [Invariant] Work is charged to [allowance] before it is done: [value]'s nodes credit units first
 * (one uncharged pass bounded by the value), then every schema visit, value key or element visited,
 * name unioned and node pair compared spends one; a number read costs `1 + length`, a name lookup
 * `1 + length/64`, and an equal-length text compare its length. Names are found by looking the
 * value's keys up in `properties`, never by walking the schema's keys. A charge that does not fit,
 * or a schema deeper than [MAX_SCHEMA_WALK_DEPTH], fails this value closed with the one error; what
 * is left stays for later values.
 */
internal fun leafDefinitionError(
    propName: String,
    schema: JsonObject,
    value: JsonElement,
    defs: JsonObject,
    surfaceId: String,
    path: String,
    allowance: LeafAllowance,
): A2uiError.Validation? {
    if ("\$ref" !in schema && "properties" !in schema && "items" !in schema) return null
    allowance.credit(nodeCount(value))
    allowance.creditUnits(keyLengthUnits(value))
    val matches =
        try {
            LeafRun(defs, allowance).outside(schema, value, 0, 0)
        } catch (_: LeafBudgetExceeded) {
            false
        }
    if (matches) return null
    return A2uiError.Validation(
        message =
            "Invalid value for property '${echoedId(propName)}': does not match its catalog definition",
        surfaceId = surfaceId,
        path = path,
        detailCode = A2uiError.INVALID_VALUE,
    )
}

/** The extra units a lookup of each object key of [value] is charged: `key.length / 64`. */
private fun keyLengthUnits(value: JsonElement): Long {
    var units = 0L
    val pending = ArrayList<JsonElement>()
    pending.add(value)
    while (pending.isNotEmpty()) {
        when (val next = pending.removeAt(pending.size - 1)) {
            is JsonObject -> {
                for (key in next.keys) units += key.length / 64
                pending.addAll(next.values)
            }
            is JsonArray -> pending.addAll(next)
            else -> {}
        }
    }
    return units
}

/** The JSON nodes of [value], counted iteratively. */
internal fun nodeCount(value: JsonElement): Long {
    var count = 0L
    val pending = ArrayList<JsonElement>()
    pending.add(value)
    while (pending.isNotEmpty()) {
        val next = pending.removeAt(pending.size - 1)
        count++
        when (next) {
            is JsonObject -> pending.addAll(next.values)
            is JsonArray -> pending.addAll(next)
            else -> {}
        }
    }
    return count
}

private const val LOCAL_DEFS_PREFIX = "#/\$defs/"

/** Definitions the validator or the walks own; a `$ref` to one is never judged here. */
internal val NOT_A_LEAF =
    setOf(
        "anyComponent",
        "anyFunction",
        "DynamicString",
        "DynamicNumber",
        "DynamicBoolean",
        "DynamicValue",
        "ChildList",
        "Child",
        "ComponentId",
        "Action",
        "ColorRef",
        "TypographyRef",
        "IconRef",
        "DimenRef",
        "ElevationRef",
        "ShapeRef",
        "BrushRef",
        "TextStyleOverride",
        "ModifierOps",
        "Checkable",
        "CheckRule",
        "AccessibilityAttributes",
        "DynamicStringList",
        "DataBinding",
        "FunctionCall",
    )

private const val MAX_CACHED_LEAF_PATTERNS = 64

/**
 * Compiled or rejected `pattern` verdicts, keyed by pattern text. Copy-on-write: a concurrent miss
 * may drop an entry but never corrupts the cache.
 */
private object LeafPatternCache {
    @Volatile private var cache: Map<String, SafeRegex.Verdict> = emptyMap()

    fun cached(pattern: String): SafeRegex.Verdict? = cache[pattern]

    fun compile(pattern: String): SafeRegex.Verdict {
        val verdict = SafeRegex.compile(pattern)
        val next = LinkedHashMap(cache)
        next[pattern] = verdict
        while (next.size > MAX_CACHED_LEAF_PATTERNS) next.remove(next.keys.first())
        cache = next
        return verdict
    }
}

private val BOUND_KEYWORDS = listOf("minimum", "maximum", "exclusiveMinimum", "exclusiveMaximum")

private val NO_NAMES: Set<String> = emptySet()

private class LeafRun(private val defs: JsonObject, private val allowance: LeafAllowance) {
    private val refMemo = HashMap<Pair<String, Int>, Set<String>?>()
    private val patternMemo = HashMap<Pair<String, Int>, Boolean>()
    private val positions = HashMap<Long, Int>()

    private fun charge(units: Long) = allowance.chargeUnits(units)

    /** One lookup of [text] (a key, `$ref` or pattern) in a hash: JS recomputes its hash. */
    private fun chargeLookup(text: String, base: Long = 1) = charge(base + text.length / 64)

    /** A number read: charged `1 + length` before the literal is parsed. */
    private fun number(element: JsonElement?): Double? {
        if (element is JsonPrimitive && !element.isString) charge(1L + element.content.length)
        return jsonNumberOrNull(element)
    }

    /** A stable id for the child [index] of the value position [pos]. */
    private fun child(pos: Int, index: Int): Int =
        positions.getOrPut((pos.toLong() shl 32) or index.toLong()) { positions.size + 1 }

    private fun isCallOrPath(value: JsonElement): Boolean =
        value is JsonObject &&
            ((value["@call"] as? JsonPrimitive)?.isString == true ||
                (value["@path"] as? JsonPrimitive)?.isString == true)

    private fun localLeaf(ref: String): Pair<String, JsonObject>? {
        if (!ref.startsWith(LOCAL_DEFS_PREFIX)) return null
        chargeLookup(ref)
        val name = ref.substring(LOCAL_DEFS_PREFIX.length)
        if (name in NOT_A_LEAF) return null
        val definition = defs[name] as? JsonObject ?: return null
        return name to definition
    }

    private fun refOf(schema: JsonObject): String? =
        (schema["\$ref"] as? JsonPrimitive)?.takeIf { it.isString }?.content

    /** Outside a leaf: follows `items` and `properties`, judges at a leaf `$ref`. */
    fun outside(schema: JsonObject, value: JsonElement, pos: Int, depth: Int): Boolean {
        charge(1)
        if (depth > MAX_SCHEMA_WALK_DEPTH) throw LeafBudgetExceeded()
        if (isCallOrPath(value)) return true
        refOf(schema)?.let { ref ->
            localLeaf(ref)?.let { (name, definition) ->
                if (leaf(name, definition, value, pos, depth + 1) == null) return false
            }
        }
        when (value) {
            is JsonObject -> {
                val properties = schema["properties"] as? JsonObject ?: return true
                var index = 0
                for ((key, member) in value) {
                    chargeLookup(key)
                    val sub = properties[key] as? JsonObject
                    if (sub != null && !outside(sub, member, child(pos, index), depth + 1))
                        return false
                    index++
                }
            }
            is JsonArray -> {
                val items = schema["items"] as? JsonObject ?: return true
                for ((index, member) in value.withIndex()) {
                    charge(1)
                    if (!outside(items, member, child(pos, index), depth + 1)) return false
                }
            }
            else -> {}
        }
        return true
    }

    private fun leaf(
        name: String,
        definition: JsonObject,
        value: JsonElement,
        pos: Int,
        depth: Int,
    ): Set<String>? {
        val key = name to pos
        chargeLookup(name)
        if (refMemo.containsKey(key)) return refMemo[key]
        val result = eval(definition, value, pos, depth)
        refMemo[key] = result
        return result
    }

    private fun union(into: MutableSet<String>?, names: Set<String>) {
        if (into == null || names.isEmpty()) return
        charge(names.size.toLong())
        into.addAll(names)
    }

    /** The value keys [schema] evaluated when [value] matches it; null when it does not match. */
    private fun eval(schema: JsonElement, value: JsonElement, pos: Int, depth: Int): Set<String>? {
        charge(1)
        if (depth > MAX_SCHEMA_WALK_DEPTH) throw LeafBudgetExceeded()
        if (schema is JsonPrimitive) {
            return if (!schema.isString && schema.booleanOrNull == false) null else NO_NAMES
        }
        if (schema !is JsonObject || isCallOrPath(value)) return NO_NAMES
        val names: MutableSet<String>? = if (value is JsonObject) HashSet() else null

        schema["type"]?.let { if (!typeMatches(it, value)) return null }
        schema["const"]?.let { if (!equal(value, it, 0)) return null }
        (schema["enum"] as? JsonArray)?.let { members -> if (!inEnum(value, members)) return null }
        val pattern = (schema["pattern"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (pattern != null && value is JsonPrimitive && value.isString) {
            if (!patternMatches(pattern, value.content, pos)) return null
        }
        if (!numberBoundsHold(schema, value)) return null

        if (value is JsonObject) {
            (schema["required"] as? JsonArray)?.let { required ->
                for (item in required) {
                    val name = (item as? JsonPrimitive)?.takeIf { it.isString }?.content
                    if (name == null) {
                        charge(1)
                        continue
                    }
                    // A lookup hashes the whole name on JS, so its length is charged.
                    chargeLookup(name)
                    if (!value.containsKey(name)) return null
                }
            }
            val properties = schema["properties"] as? JsonObject
            val closedObject = closed(schema["additionalProperties"])
            if (properties != null || closedObject) {
                var index = 0
                for ((key, member) in value) {
                    chargeLookup(key)
                    val sub = properties?.get(key)
                    if (sub != null) {
                        eval(sub, member, child(pos, index), depth + 1) ?: return null
                        names?.add(key)
                    } else if (closedObject) {
                        return null
                    }
                    index++
                }
            }
        }
        if (value is JsonArray) {
            val items = schema["items"]
            if (items is JsonObject || items is JsonPrimitive) {
                for ((index, member) in value.withIndex()) {
                    charge(1)
                    eval(items, member, child(pos, index), depth + 1) ?: return null
                }
            }
        }

        refOf(schema)?.let { ref ->
            localLeaf(ref)?.let { (name, definition) ->
                union(names, leaf(name, definition, value, pos, depth + 1) ?: return null)
            }
        }
        (schema["allOf"] as? JsonArray)?.let { members ->
            for (member in members) {
                charge(1)
                union(names, eval(member, value, pos, depth + 1) ?: return null)
            }
        }
        (schema["anyOf"] as? JsonArray)?.let { members ->
            var matched = false
            for (member in members) {
                charge(1)
                val result = eval(member, value, pos, depth + 1) ?: continue
                matched = true
                union(names, result)
            }
            if (!matched) return null
        }
        (schema["oneOf"] as? JsonArray)?.let { members ->
            var matched = 0
            for (member in members) {
                charge(1)
                val result = eval(member, value, pos, depth + 1) ?: continue
                matched++
                union(names, result)
            }
            if (matched != 1) return null
        }
        if (value is JsonObject && closed(schema["unevaluatedProperties"])) {
            for (key in value.keys) {
                chargeLookup(key)
                if (names == null || key !in names) return null
            }
        }
        return names ?: NO_NAMES
    }

    private fun closed(keyword: JsonElement?): Boolean =
        keyword is JsonPrimitive && !keyword.isString && keyword.booleanOrNull == false

    private fun typeMatches(type: JsonElement, value: JsonElement): Boolean {
        if (type is JsonArray) {
            for (member in type) {
                charge(1)
                if (member is JsonPrimitive && member.isString && typeIs(member.content, value))
                    return true
            }
            return false
        }
        if (type is JsonPrimitive && type.isString) return typeIs(type.content, value)
        return true
    }

    private fun typeIs(type: String, value: JsonElement): Boolean {
        return when (type) {
            "string" -> value is JsonPrimitive && value.isString
            "number" -> number(value) != null
            "integer" -> number(value)?.let { it % 1.0 == 0.0 } == true
            "boolean" -> value is JsonPrimitive && !value.isString && value.booleanOrNull != null
            "null" -> value is JsonNull
            "object" -> value is JsonObject
            "array" -> value is JsonArray
            else -> true
        }
    }

    private fun numberBoundsHold(schema: JsonObject, value: JsonElement): Boolean {
        if (BOUND_KEYWORDS.none { it in schema }) return true
        val number = number(value) ?: return true
        number(schema["minimum"])?.let { if (number < it) return false }
        number(schema["maximum"])?.let { if (number > it) return false }
        number(schema["exclusiveMinimum"])?.let { if (number <= it) return false }
        number(schema["exclusiveMaximum"])?.let { if (number >= it) return false }
        return true
    }

    /** Whether [value] equals a member of [members]; a large enum looks primitives up in a set. */
    private fun inEnum(value: JsonElement, members: JsonArray): Boolean {
        if (members.size >= HASHED_ENUM_MIN_MEMBERS) {
            val hashed = hashedEnum(members)
            if (hashed != null) {
                if (value is JsonPrimitive) {
                    charge(1L + value.content.length)
                    return primitiveKey(value) in hashed.primitives
                }
                for (member in hashed.composites) {
                    charge(1)
                    if (equal(value, member, 0)) return true
                }
                return false
            }
        }
        for (member in members) {
            charge(1)
            if (equal(value, member, 0)) return true
        }
        return false
    }

    /** The set of [members], built once per message; null when 16 other enums already hold one. */
    private fun hashedEnum(members: JsonArray): HashedEnum? {
        for ((array, hashed) in allowance.hashedEnums) if (array === members) return hashed
        if (allowance.hashedEnums.size >= MAX_HASHED_ENUMS) return null
        val primitives = HashSet<String>()
        val composites = ArrayList<JsonElement>()
        for (member in members) {
            if (member is JsonPrimitive) {
                charge(1L + member.content.length)
                primitives.add(primitiveKey(member))
            } else {
                charge(1)
                composites.add(member)
            }
        }
        val hashed = HashedEnum(primitives, composites)
        allowance.hashedEnums.add(members to hashed)
        return hashed
    }

    /** JSON equality, charged per node pair and per equal-length text compared. */
    private fun equal(a: JsonElement, b: JsonElement, depth: Int): Boolean {
        charge(1)
        if (depth > MAX_SCHEMA_WALK_DEPTH) throw LeafBudgetExceeded()
        if (a is JsonPrimitive && b is JsonPrimitive) {
            if (a is JsonNull || b is JsonNull) return a === b
            if (a.isString != b.isString) return false
            val left = a.content
            val right = b.content
            if (left.length == right.length) {
                charge(left.length.toLong())
                if (left == right) return true
            }
            if (a.isString || isBoolean(a) || isBoolean(b)) return false
            charge(left.length.toLong() + right.length)
            val x = canonicalNumber(left)
            return x != null && x == canonicalNumber(right)
        }
        if (a is JsonArray && b is JsonArray) {
            if (a.size != b.size) return false
            for (index in a.indices) if (!equal(a[index], b[index], depth + 1)) return false
            return true
        }
        if (a is JsonObject && b is JsonObject) {
            if (a.size != b.size) return false
            for ((key, member) in a) {
                chargeLookup(key)
                val other = b[key] ?: return false
                if (!equal(member, other, depth + 1)) return false
            }
            return true
        }
        return false
    }

    /**
     * Whether the pattern matches somewhere in [text]. A pattern the engine rejects, or a text over
     * the engine's cap, does not match.
     */
    private fun patternMatches(pattern: String, text: String, pos: Int): Boolean {
        if (pattern.length > 2 * SafeRegex.MAX_PATTERN_CODE_POINTS) return false
        val key = pattern to pos
        chargeLookup(pattern, 0)
        patternMemo[key]?.let {
            return it
        }
        val result = runPattern(pattern, text)
        patternMemo[key] = result
        return result
    }

    /**
     * Charges before the work: the analysis of an uncached pattern, the code-point scan of the
     * value, then the run's step bound; the host bucket spends the first two as charged and a run's
     * steps as taken.
     */
    private fun runPattern(pattern: String, text: String): Boolean {
        chargeLookup(pattern, 0)
        var verdict = LeafPatternCache.cached(pattern)
        if (verdict == null) {
            val analysis = SafeRegex.analysisSteps(pattern)
            allowance.chargeRegex(analysis.toLong())
            allowance.spendHost(analysis)
            verdict = LeafPatternCache.compile(pattern)
        }
        val regex: A2uiRegex = (verdict as? SafeRegex.Verdict.Accepted)?.regex ?: return false
        val scan = minOf(text.length, 2 * SafeRegex.MAX_INPUT_CODE_POINTS + 1)
        allowance.chargeRegex(scan.toLong())
        allowance.spendHost(scan)
        if (SafeRegex.exceedsValueCap(text)) return false
        val charged = regex.requiredSteps(text)
        allowance.chargeRegex(charged)
        val used = IntArray(1)
        return try {
            regex.containsMatchIn(text, charged, used)
        } catch (_: RegexStepLimitException) {
            throw LeafBudgetExceeded()
        } finally {
            allowance.spendHost(used[0])
        }
    }
}

private fun isBoolean(value: JsonPrimitive): Boolean =
    !value.isString && value !is JsonNull && value.booleanOrNull != null

/** A primitive in canonical form: one key per value, so `1` and `1.0` share one. */
private fun primitiveKey(value: JsonPrimitive): String =
    when {
        value is JsonNull -> "z"
        value.isString -> "s${value.content}"
        isBoolean(value) -> "b${value.content}"
        else -> canonicalNumber(value.content)?.let { "n$it" } ?: "t${value.content}"
    }

/**
 * The canonical decimal form of the JSON number [text] (sign, digits without leading and trailing
 * zeros, exponent), so equal values have equal forms; null when [text] is not a number or its
 * exponent has more than 17 digits.
 */
private fun canonicalNumber(text: String): String? {
    var i = 0
    val negative = text.startsWith("-")
    if (negative) i++
    val digits = StringBuilder()
    while (i < text.length && text[i] in '0'..'9') digits.append(text[i++])
    var fraction = 0
    if (i < text.length && text[i] == '.') {
        i++
        while (i < text.length && text[i] in '0'..'9') {
            digits.append(text[i++])
            fraction++
        }
    }
    var exponent = 0L
    if (i < text.length && (text[i] == 'e' || text[i] == 'E')) {
        i++
        val expNegative = i < text.length && text[i] == '-'
        if (i < text.length && (text[i] == '-' || text[i] == '+')) i++
        val start = i
        while (i < text.length && text[i] in '0'..'9') i++
        if (i - start !in 1..17) return null
        exponent = text.substring(start, i).toLong()
        if (expNegative) exponent = -exponent
    }
    if (i != text.length || digits.isEmpty()) return null
    val significant = digits.toString().trimStart('0')
    if (significant.isEmpty()) return "0"
    val trimmed = significant.trimEnd('0')
    val scale = exponent - fraction + (significant.length - trimmed.length)
    return (if (negative) "-" else "") + trimmed + "e" + scale
}
