package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.validation.LeafAllowance
import dev.fediim.anysdui.validation.validation.addError
import dev.fediim.anysdui.validation.validation.nodeCount
import kotlinx.serialization.json.JsonElement

/**
 * The catalogs a function call may resolve to (RFC-0004 A.4): its own `catalogId`, else
 * [surfaceDefault], looked up in [byId], which holds every catalog of the validating host. [leaf]
 * is what the leaf checks and the call walk of the message may spend.
 */
internal class FunctionScope(
    val surfaceDefault: String?,
    val byId: Map<String, CatalogValidator>,
    val otherVersions: Map<String, String> = emptyMap(),
    val leaf: LeafAllowance,
)

/** The steps every message's call walk may take, whatever its size. */
internal const val SCHEMA_WALK_BASE_STEPS: Long = 1L shl 16

/** The steps the call walk gains for each JSON node of each value it walks. */
internal const val SCHEMA_WALK_STEPS_PER_NODE: Long = 8

/** The error a spent call walk adds at the property path; it echoes no agent content. */
internal const val SCHEMA_WALK_EXHAUSTED =
    "The catalog's schema for this value takes more steps to check than the message allows"

internal class SchemaWalkExhausted : RuntimeException()

/**
 * What the function-call schema walk of one message may spend, held by its [LeafAllowance]:
 * [SCHEMA_WALK_BASE_STEPS], plus [SCHEMA_WALK_STEPS_PER_NODE] for each JSON node of each value an
 * outermost [guarded] walks.
 *
 * [Invariant] [stepsSpent] never exceeds [stepsCredited]: a [charge] that does not fit throws
 * [SchemaWalkExhausted] and spends nothing. Not safe to share across threads.
 */
internal class SchemaWalkAllowance {
    var stepsCredited: Long = SCHEMA_WALK_BASE_STEPS
        private set

    var stepsSpent: Long = 0
        private set

    private var running = false

    fun charge() {
        if (stepsSpent >= stepsCredited) throw SchemaWalkExhausted()
        stepsSpent++
    }

    /**
     * Runs [walk] over [value]. The outermost guard credits [value]'s nodes first, and when the
     * allowance runs out adds one [SCHEMA_WALK_EXHAUSTED] error at [path] instead of the rest of
     * the walk. A guard inside a running walk only runs [walk], so the outer guard reports.
     */
    fun guarded(
        value: JsonElement,
        surfaceId: String,
        path: String,
        errors: MutableList<A2uiError.Validation>,
        walk: () -> Unit,
    ) {
        if (running) return walk()
        stepsCredited += SCHEMA_WALK_STEPS_PER_NODE * nodeCount(value)
        running = true
        try {
            walk()
        } catch (_: SchemaWalkExhausted) {
            errors.addError {
                A2uiError.Validation(
                    message = SCHEMA_WALK_EXHAUSTED,
                    surfaceId = surfaceId,
                    path = path,
                )
            }
        } finally {
            running = false
        }
    }
}

/**
 * The errors at [path] that judge its value: all but [SCHEMA_WALK_EXHAUSTED], which says only that
 * the call walk stopped, so the leaf checks still run after it.
 */
internal fun List<A2uiError.Validation>.judgedAt(path: String): Int = count {
    it.path == path && it.message != SCHEMA_WALK_EXHAUSTED
}
