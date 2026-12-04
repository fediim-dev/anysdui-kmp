package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CatalogValidator.Companion.DECLARED_MODIFIER_OPS
import dev.fediim.anysdui.validation.CatalogValidator.Companion.MAX_MODIFIER_OPS
import dev.fediim.anysdui.validation.FunctionScope
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.decodeModifierOps
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.echoedValue
import kotlinx.serialization.json.*

// ModifierOps validation: array/object shape, the op-count cap, op type membership,
// per-op field checks and decoder parity.

internal fun CatalogValidator.validateModifierOps(
    value: JsonElement,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
) {
    if (value !is JsonArray && value !is JsonObject) {
        errors.add(
            A2uiError.Validation(
                message = "Expected ModifierOps (array or object), got: ${echoedValue(value)}",
                surfaceId = surfaceId,
                path = path,
            )
        )
        return
    }

    val ops =
        when (value) {
            is JsonArray -> value
            is JsonObject -> listOf(value)
        }

    // Bounded per Issue #204 Task 4 (cap: 32)
    if (ops.size > MAX_MODIFIER_OPS) {
        errors.add(
            A2uiError.Validation(
                message =
                    "Modifier ops count (${ops.size}) exceeds maximum allowed limit ($MAX_MODIFIER_OPS)",
                surfaceId = surfaceId,
                path = path,
            )
        )
    }

    for ((i, opElem) in ops.take(MAX_MODIFIER_OPS).withIndex()) {
        val opPath = "$path/$i"
        if (opElem !is JsonObject) {
            errors.add(
                A2uiError.Validation(
                    message = "Expected modifier op to be an object, got: ${echoedValue(opElem)}",
                    surfaceId = surfaceId,
                    path = opPath,
                )
            )
            continue
        }

        val typeElem = opElem["type"]
        val type = (typeElem as? JsonPrimitive)?.content
        if (type == null) {
            errors.add(
                A2uiError.Validation(
                    message = "Modifier op missing required string property 'type'",
                    surfaceId = surfaceId,
                    path = opPath,
                )
            )
            continue
        }

        if (type !in DECLARED_MODIFIER_OPS) {
            errors.add(
                A2uiError.Validation(
                    message = "Unknown modifier op type: '${echoedId(type)}'",
                    surfaceId = surfaceId,
                    path = opPath,
                )
            )
            continue
        }

        // Op branch validation
        val errorsBefore = errors.addedCount()
        validateModifierOpBranch(type, opElem, surfaceId, opPath, errors, scope)

        // Re-verify through decodeModifierOps from #200 to guarantee decoder/validator parity
        // only if op branch validation didn't already record an error for this op.
        if (errors.addedCount() == errorsBefore) {
            try {
                val decoded = decodeModifierOps(opElem).getOrThrow()
                if (decoded.any { it is ModifierOp.Unknown }) {
                    errors.add(
                        A2uiError.Validation(
                            message = "Modifier op '${echoedId(type)}' could not be decoded",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            } catch (e: Throwable) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Modifier op '${echoedId(type)}' failed decoding: ${echoedId(e.message ?: "")}",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            }
        }
    }
}

private val LAYOUT_MODIFIER_OPS: Set<String> =
    setOf(
        "padding",
        "fillMaxWidth",
        "fillMaxHeight",
        "fillMaxSize",
        "size",
        "weight",
        "alignHorizontally",
        "alignVertically",
        "align",
        "sizeIn",
        "aspectRatio",
        "offset",
        "wrapContentWidth",
        "wrapContentHeight",
        "wrapContentSize",
    )

private val VISUAL_MODIFIER_OPS: Set<String> =
    setOf(
        "background",
        "clickable",
        "border",
        "clip",
        "shadow",
        "alpha",
        "rotate",
        "scale",
        "zIndex",
        "testTag",
        "graphicsLayer",
    )

internal fun CatalogValidator.validateModifierOpBranch(
    type: String,
    op: JsonObject,
    surfaceId: String,
    opPath: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
) {
    when (type) {
        in LAYOUT_MODIFIER_OPS -> validateLayoutModifierOp(type, op, surfaceId, opPath, errors)
        in VISUAL_MODIFIER_OPS ->
            validateVisualModifierOp(type, op, surfaceId, opPath, errors, scope)
    }
}
