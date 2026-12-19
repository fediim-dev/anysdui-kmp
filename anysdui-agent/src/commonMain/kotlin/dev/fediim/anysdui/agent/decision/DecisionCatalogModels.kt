package dev.fediim.anysdui.agent.decision

import dev.fediim.anysdui.agent.catalog.ComponentPruningTransformer
import dev.fediim.anysdui.agent.sanitizeForPrompt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Typed System-1 decision question specification compatible with Jev/Clef/Gemini decision models.
 *
 * [instructions] may be a string primitive or structured JSON object whose fields the question text
 * references by name.
 *
 * reversible · confirm at the tag gate
 */
sealed interface DecisionQuestionSpec {
    /** Prompt or structured JSON instructions evaluated by the decision model. */
    val instructions: JsonElement

    /**
     * Yes/no decision question returning a probability in `[0.0, 1.0]`.
     *
     * reversible · confirm at the tag gate
     */
    data class Noul(
        override val instructions: JsonElement,
        val whenTrue: JsonElement? = null,
        val whenFalse: JsonElement? = null,
    ) : DecisionQuestionSpec {
        constructor(instructions: String) : this(JsonPrimitive(instructions))

        constructor(
            instructions: String,
            whenTrue: String?,
            whenFalse: String?,
        ) : this(
            JsonPrimitive(instructions),
            whenTrue?.let(::JsonPrimitive),
            whenFalse?.let(::JsonPrimitive),
        )
    }

    /**
     * Single-choice classification over 1..[MAX_CHOICE_OPTIONS] named options.
     *
     * @throws IllegalArgumentException when [options] is empty or exceeds [MAX_CHOICE_OPTIONS].
     *
     * reversible · confirm at the tag gate
     */
    data class Choice(
        override val instructions: JsonElement,
        val options: Map<String, JsonElement?>,
    ) : DecisionQuestionSpec {
        init {
            require(options.size in 1..MAX_CHOICE_OPTIONS) {
                "Choice needs 1..$MAX_CHOICE_OPTIONS options, got ${options.size}"
            }
        }

        constructor(
            instructions: String,
            options: Map<String, String?>,
        ) : this(
            JsonPrimitive(instructions),
            options.mapValues { (_, d) -> d?.let(::JsonPrimitive) },
        )
    }

    /**
     * Ordered rubric rating across [MIN_SCORE_LEVELS]..[MAX_SCORE_LEVELS] levels (lowest first).
     *
     * @throws IllegalArgumentException when [levels] size is outside
     *   [MIN_SCORE_LEVELS]..[MAX_SCORE_LEVELS].
     *
     * reversible · confirm at the tag gate
     */
    data class Score(
        override val instructions: JsonElement,
        val levels: List<JsonElement>,
    ) : DecisionQuestionSpec {
        init {
            require(levels.size in MIN_SCORE_LEVELS..MAX_SCORE_LEVELS) {
                "Score needs $MIN_SCORE_LEVELS..$MAX_SCORE_LEVELS levels, got ${levels.size}"
            }
        }

        constructor(
            instructions: String,
            levels: List<String>,
        ) : this(JsonPrimitive(instructions), levels.map(::JsonPrimitive))
    }

    companion object {
        const val MAX_CHOICE_OPTIONS: Int = 255
        const val MIN_SCORE_LEVELS: Int = 2
        const val MAX_SCORE_LEVELS: Int = 10
    }
}

/**
 * A single batched System-1 decision payload with shared [state] and non-empty [questions].
 *
 * @throws IllegalArgumentException when [questions] is empty.
 *
 * reversible · confirm at the tag gate
 */
data class DecisionBatchSpec(
    val state: JsonElement,
    val questions: Map<String, DecisionQuestionSpec>,
) {
    init {
        require(questions.isNotEmpty()) { "At least one question is required" }
    }
}

/**
 * Deterministic shortlist selection outcome with separate component and composite allowlists and a
 * [ComponentPruningTransformer] over [components].
 *
 * reversible · confirm at the tag gate
 */
data class ShortlistResult(
    val components: List<String>,
    val composites: List<String>,
    val transformer: ComponentPruningTransformer,
)

/**
 * Ranked component repair suggestion with probability in `[0.0, 1.0]`.
 *
 * reversible · confirm at the tag gate
 */
data class RepairCandidate(val name: String, val probability: Double)

/**
 * Interpreted `findComponent` decision outcome; [noFit] is true and [bestMatch] is null when fit
 * probability is below threshold or no live catalog component matches.
 *
 * reversible · confirm at the tag gate
 */
data class FindComponentResult(
    val bestMatch: String?,
    val probability: Double,
    val noFit: Boolean,
    val candidates: List<RepairCandidate> = emptyList(),
)

private sealed interface SanitizeJsonFrame {
    class Obj(
        val entries: Iterator<Map.Entry<String, JsonElement>>,
        val out: LinkedHashMap<String, JsonElement>,
        var pendingKey: String? = null,
    ) : SanitizeJsonFrame

    class Arr(val items: Iterator<JsonElement>, val out: ArrayList<JsonElement>) : SanitizeJsonFrame
}

internal fun sanitizePromptJsonObject(
    root: JsonObject,
    maxTextChars: Int,
    maxKeyChars: Int,
): JsonObject {
    val rawStr = root.toString()
    if (rawStr.length > maxTextChars) {
        return buildJsonObject { put("_truncated", sanitizeForPrompt(rawStr, maxTextChars)) }
    }
    fun deliver(parent: SanitizeJsonFrame, value: JsonElement) {
        when (parent) {
            is SanitizeJsonFrame.Obj -> {
                parent.out[parent.pendingKey!!] = value
                parent.pendingKey = null
            }
            is SanitizeJsonFrame.Arr -> parent.out.add(value)
        }
    }
    fun cleanPrim(p: JsonPrimitive) =
        if (p.isString) JsonPrimitive(sanitizeForPrompt(p.content, maxTextChars.coerceAtLeast(1)))
        else p

    val stack = ArrayDeque<SanitizeJsonFrame>()
    stack.addLast(SanitizeJsonFrame.Obj(root.entries.iterator(), LinkedHashMap()))
    var result: JsonElement = JsonNull
    while (stack.isNotEmpty()) {
        when (val top = stack.last()) {
            is SanitizeJsonFrame.Obj ->
                if (!top.entries.hasNext()) {
                    val built = JsonObject(top.out)
                    stack.removeLast()
                    if (stack.isEmpty()) result = built else deliver(stack.last(), built)
                } else {
                    val (k, v) = top.entries.next()
                    val ck = sanitizeForPrompt(k, maxKeyChars)
                    when (v) {
                        is JsonPrimitive -> top.out[ck] = cleanPrim(v)
                        is JsonObject -> {
                            top.pendingKey = ck
                            stack.addLast(
                                SanitizeJsonFrame.Obj(v.entries.iterator(), LinkedHashMap())
                            )
                        }
                        is JsonArray -> {
                            top.pendingKey = ck
                            stack.addLast(SanitizeJsonFrame.Arr(v.iterator(), ArrayList()))
                        }
                    }
                }
            is SanitizeJsonFrame.Arr ->
                if (!top.items.hasNext()) {
                    val built = JsonArray(top.out)
                    stack.removeLast()
                    if (stack.isEmpty()) result = built else deliver(stack.last(), built)
                } else {
                    when (val v = top.items.next()) {
                        is JsonPrimitive -> top.out.add(cleanPrim(v))
                        is JsonObject ->
                            stack.addLast(
                                SanitizeJsonFrame.Obj(v.entries.iterator(), LinkedHashMap())
                            )
                        is JsonArray ->
                            stack.addLast(SanitizeJsonFrame.Arr(v.iterator(), ArrayList()))
                    }
                }
        }
    }
    return result as JsonObject
}
