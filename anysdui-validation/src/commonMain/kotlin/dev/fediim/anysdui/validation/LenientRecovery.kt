package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.validation.INVALID_WEIGHT_PREFIX
import dev.fediim.anysdui.validation.validation.UNKNOWN_PROPERTY_PREFIX
import dev.fediim.anysdui.validation.validation.decodePointerSegment
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The one LENIENT recovery path, shared by every [SduiValidator] that reports per-component errors.
 *
 * [Invariant] `CatalogValidator` and `CompositeCatalogValidator` both route through this. Copying
 * the recovery into a third implementation is how a fix nearly shipped that was inert on the
 * multi-catalog path, which is the production shape whenever more than one catalog is registered.
 */
internal object LenientRecovery {

    /**
     * Whether [error] is about a top-level property of the component: an undeclared one
     * ([UNKNOWN_PROPERTY_PREFIX]) or an unusable `weight` ([INVALID_WEIGHT_PREFIX]; optional in the
     * basic catalog, the only one declaring it, so the node draws without it).
     *
     * [Invariant] Decided by the message alone. Both messages have one emitter, the top-level
     * property check in `validation/TreeValidation.kt`, so an error at the escaped path
     * `"$basePath/modifier~10"` with one of them is about a key named `modifier/0`, never about op
     * 0. `PropertyMessageEmittersTest` scans the sources for a second emitter.
     */
    private fun isPropertyError(error: A2uiError.Validation): Boolean =
        error.message.startsWith(UNKNOWN_PROPERTY_PREFIX) ||
            error.message.startsWith(INVALID_WEIGHT_PREFIX)

    /**
     * Whether [error] addresses an op of [component]'s own `modifier`: its path resolves under
     * `"$basePath/modifier/<index>"` and the index is one the list has (0 for the single-object
     * form).
     *
     * [Invariant] A path that merely contains `/modifier/<n>` below another key does not count:
     * error paths are built from agent-chosen keys, so `"note": {"modifier": […]}` or a key
     * `modifier/0` (escaped to `modifier~10` in the path, so it cannot match the prefix at all)
     * would otherwise pass for an op and the component be kept with the rejected content in it.
     * Prefix resolution stays as the second guard. An error with a property message
     * ([isPropertyError]) never counts, whatever its path: [classify] gives it its class before
     * asking here.
     */
    private fun resolvesToOwnModifierOp(
        error: A2uiError.Validation,
        component: JsonObject,
        basePath: String,
    ): Boolean {
        val index = extractModifierOpIndex(error, basePath) ?: return false
        return when (val modifier = component["modifier"]) {
            is JsonArray -> index in modifier.indices
            is JsonObject -> index == 0
            else -> false
        }
    }

    /**
     * Extracts the zero-based check index if [error] targets a check under [basePath].
     *
     * [Invariant] Resolves against the known prefix `"$basePath/@checks/"` rather than splitting on
     * `/`. A key `@checks/0` is escaped to `@checks~10` in the path, so it never matches the
     * prefix.
     */
    private fun extractCheckIndex(error: A2uiError.Validation, basePath: String): Int? {
        val prefix = "$basePath/@checks/"
        if (!error.path.startsWith(prefix)) return null
        return error.path.removePrefix(prefix).toIntOrNull()
    }

    /**
     * The property [error] names, recovered exactly from its path given the component's [basePath].
     *
     * [Invariant] Strips the known prefix and decodes the one remaining RFC 6901 segment, which
     * `validateComponent` wrote with the key's `/` as `~1` and `~` as `~0`. A JSON key may contain
     * `/`, so a suffix split of the path would resolve `a/b` to `b`, leaving the offending property
     * in place and dropping an unrelated declared one instead. A remainder that still holds a `/`
     * is not one segment, so it names no property (null).
     */
    private fun droppedProperty(error: A2uiError.Validation, basePath: String): String? =
        error.path
            .removePrefix("$basePath/")
            .takeIf { it.isNotBlank() && it != error.path && '/' !in it }
            ?.let(::decodePointerSegment)

    /**
     * Extracts the zero-based op index if [error] targets a modifier operation under [basePath].
     *
     * [Invariant] Resolves against the known prefix `"$basePath/modifier/"` rather than splitting
     * on `/`.
     */
    private fun extractModifierOpIndex(error: A2uiError.Validation, basePath: String): Int? {
        val prefix = "$basePath/modifier/"
        if (!error.path.startsWith(prefix)) return null
        val afterPrefix = error.path.removePrefix(prefix)
        return afterPrefix.substringBefore("/").toIntOrNull()
    }

    /** The one thing [recover] removes from the component for one error. */
    private sealed interface Drop {
        data class Property(val key: String) : Drop

        data class ModifierOp(val index: Int) : Drop

        data class Check(val index: Int) : Drop
    }

    /**
     * What [error] lets [recover] remove from [component], or null when it is about anything else:
     * a property the component has, one of its own checks, or one of its own modifier ops.
     *
     * [Invariant] The message picks the class before the path is read, so an error has at most one:
     * a property message can only name a key, an unsafe-regex message only a check under
     * `"$basePath/@checks/"`, and any other message only an own modifier op. An unsafe-regex error
     * on a path under an op is therefore neither.
     */
    private fun classify(
        error: A2uiError.Validation,
        component: JsonObject,
        basePath: String,
    ): Drop? =
        when {
            isPropertyError(error) ->
                droppedProperty(error, basePath)?.takeIf { it in component }?.let(Drop::Property)
            error.message.startsWith(SafeRegex.UNSAFE_CHECK_MESSAGE_PREFIX) -> {
                val checks = (component["@checks"] as? JsonArray)?.indices ?: IntRange.EMPTY
                extractCheckIndex(error, basePath)?.takeIf { it in checks }?.let(Drop::Check)
            }
            else ->
                extractModifierOpIndex(error, basePath)
                    ?.takeIf { resolvesToOwnModifierOp(error, component, basePath) }
                    ?.let(Drop::ModifierOp)
        }

    /**
     * What LENIENT should render in place of [component], given the errors it produced.
     *
     * Returns the component minus its undeclared properties, offending modifier ops and
     * unsafe-regex checks when every error is one of those three kinds **and** resolves to a real
     * key, op or check of [component] itself; a `placeholderComponent` text node otherwise.
     * Whole-component faults (unknown component, missing required property, invalid enum value,
     * whole-modifier bounds) and any error under another key stay fatal. Callers resolve
     * `placeholderComponent` themselves — the two validators discover it differently, and that
     * difference is deliberate — and pass the [basePath] they built the error paths from.
     *
     * [Invariant] Never returns null: LENIENT always yields something renderable. The errors are
     * reported by the caller either way, so a dropped property, op or check is still diagnosed,
     * never silent (past the caller's bound on listed errors, by the error that counts the rest).
     * [Anti-Pattern] Do not call this for STRICT. STRICT rejects the tree; recovering there would
     * hide the failure the mode exists to surface.
     */
    fun recover(
        component: JsonObject,
        errors: List<A2uiError.Validation>,
        placeholderComponent: String,
        basePath: String,
    ): JsonObject {
        val componentId = componentIdOf(component)

        if (errors.isNotEmpty()) {
            val drops = errors.map { classify(it, component, basePath) }
            // Kept only when every error names something to remove.
            if (null !in drops) {
                val droppedProps = drops.filterIsInstance<Drop.Property>().map { it.key }.toSet()
                val droppedOpIndices =
                    drops.filterIsInstance<Drop.ModifierOp>().map { it.index }.toSet()
                val droppedCheckIndices =
                    drops.filterIsInstance<Drop.Check>().map { it.index }.toSet()
                var currentComp = component
                if (droppedProps.isNotEmpty()) {
                    currentComp = JsonObject(currentComp.filterKeys { it !in droppedProps })
                }
                if (droppedOpIndices.isNotEmpty() && currentComp.containsKey("modifier")) {
                    val modifierElem = currentComp["modifier"]
                    val newModifier =
                        when (modifierElem) {
                            is kotlinx.serialization.json.JsonArray -> {
                                val filtered = modifierElem.filterIndexed { idx, _ ->
                                    idx !in droppedOpIndices
                                }
                                kotlinx.serialization.json.JsonArray(filtered)
                            }
                            is JsonObject -> {
                                if (0 in droppedOpIndices) null else modifierElem
                            }
                            else -> modifierElem
                        }
                    currentComp = buildJsonObject {
                        for ((k, v) in currentComp) {
                            if (k == "modifier") {
                                if (newModifier != null) {
                                    put(k, newModifier)
                                }
                            } else {
                                put(k, v)
                            }
                        }
                    }
                }
                if (droppedCheckIndices.isNotEmpty()) {
                    val checks = currentComp["@checks"] as JsonArray
                    val keptChecks =
                        JsonArray(checks.filterIndexed { idx, _ -> idx !in droppedCheckIndices })
                    currentComp =
                        JsonObject(currentComp.toMutableMap().apply { put("@checks", keptChecks) })
                }
                return currentComp
            }
        }

        return buildJsonObject {
            put("id", componentId ?: "invalid")
            put("component", placeholderComponent)
            put("text", "[Error: Invalid component ${componentId ?: "invalid"}]")
        }
    }
}
