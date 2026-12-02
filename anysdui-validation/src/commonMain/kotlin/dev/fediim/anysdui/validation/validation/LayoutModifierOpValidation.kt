package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.decimalOrNull
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.echoedValue
import dev.fediim.anysdui.validation.fitsFloat32
import dev.fediim.anysdui.validation.isUsableWeight
import dev.fediim.anysdui.validation.narrowToFloat32
import kotlinx.serialization.json.*

// Field checks for layout modifier ops (padding, sizing, weight, alignment, offset,
// wrapContent*). Dispatched from validateModifierOpBranch; unknown types are ignored here.

internal fun CatalogValidator.validateLayoutModifierOp(
    type: String,
    op: JsonObject,
    surfaceId: String,
    opPath: String,
    errors: MutableList<A2uiError.Validation>,
) {
    when (type) {
        "padding" -> {
            val declaredProps =
                setOf("type", "all", "horizontal", "vertical", "top", "bottom", "start", "end")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'padding'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            for (key in declaredProps) {
                if (key == "type") continue
                val propVal = op[key] ?: continue
                val prim = propVal as? JsonPrimitive
                val num = prim?.decimalOrNull()
                if (prim?.booleanOrNull != null || num == null || num < 0.0 || !num.fitsFloat32()) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'padding.$key': expected non-negative number, got: ${echoedValue(propVal)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
        }
        "fillMaxWidth",
        "fillMaxHeight",
        "fillMaxSize" -> {
            val declaredProps = setOf("type", "fraction")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op '${echoedId(type)}'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val fractionVal = op["fraction"]
            if (fractionVal != null) {
                val prim = fractionVal as? JsonPrimitive
                val num = prim?.decimalOrNull()
                if (prim?.booleanOrNull != null || num == null || num < 0.0 || !num.fitsFloat32()) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for '$type.fraction': expected non-negative finite number, got: ${echoedValue(fractionVal)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
        }
        "size" -> {
            val declaredProps = setOf("type", "width", "height")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'size'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            for (key in listOf("width", "height")) {
                val propVal = op[key] ?: continue
                val prim = propVal as? JsonPrimitive
                if (prim?.booleanOrNull != null || prim?.decimalOrNull()?.fitsFloat32() != true) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'size.$key': expected number, got: ${echoedValue(propVal)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
        }
        "weight" -> {
            val declaredProps = setOf("type", "weight", "fill")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'weight'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val weightVal = op["weight"]
            if (weightVal == null) {
                errors.add(
                    A2uiError.Validation(
                        message = "Modifier op 'weight' is missing required property 'weight'",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            } else {
                // Compose's weight() throws on anything else (#542).
                val number = jsonNumberOrNull(weightVal)
                if (number == null || !isUsableWeight(number.toFloat())) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'weight.weight': expected a number above zero, got: ${echoedValue(weightVal)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val fillVal = op["fill"]
            if (fillVal != null) {
                val prim = fillVal as? JsonPrimitive
                if (prim?.booleanOrNull == null) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'weight.fill': expected boolean, got: ${echoedValue(fillVal)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
        }
        "alignHorizontally" -> {
            val declaredProps = setOf("type", "alignment")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'alignHorizontally'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val allowed = setOf("Start", "CenterHorizontally", "End")
            val alignment = (op["alignment"] as? JsonPrimitive)?.content
            if (alignment == null || alignment !in allowed) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Invalid value for 'alignHorizontally.alignment': expected one of $allowed, got: ${echoedValue(op["alignment"])}",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            }
        }
        "alignVertically" -> {
            val declaredProps = setOf("type", "alignment")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'alignVertically'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val allowed = setOf("Top", "CenterVertically", "Bottom")
            val alignment = (op["alignment"] as? JsonPrimitive)?.content
            if (alignment == null || alignment !in allowed) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Invalid value for 'alignVertically.alignment': expected one of $allowed, got: ${echoedValue(op["alignment"])}",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            }
        }
        "align" -> {
            val declaredProps = setOf("type", "alignment")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'align'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val allowed =
                setOf(
                    "TopStart",
                    "TopCenter",
                    "TopEnd",
                    "CenterStart",
                    "Center",
                    "CenterEnd",
                    "BottomStart",
                    "BottomCenter",
                    "BottomEnd",
                )
            val alignment = (op["alignment"] as? JsonPrimitive)?.content
            if (alignment == null || alignment !in allowed) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Invalid value for 'align.alignment': expected one of $allowed, got: ${echoedValue(op["alignment"])}",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            }
        }
        "sizeIn" -> {
            val declaredProps = setOf("type", "minWidth", "maxWidth", "minHeight", "maxHeight")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'sizeIn'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            for (dim in listOf("minWidth", "maxWidth", "minHeight", "maxHeight")) {
                val dimVal = op[dim] ?: continue
                val prim = dimVal as? JsonPrimitive
                val num = prim?.decimalOrNull()
                if (prim?.booleanOrNull != null || num == null || num < 0.0 || !num.fitsFloat32()) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'sizeIn.$dim': expected non-negative number, got: ${echoedValue(dimVal)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
        }
        "aspectRatio" -> {
            val declaredProps = setOf("type", "ratio", "matchHeightConstraintsFirst")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'aspectRatio'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val ratioVal = op["ratio"]
            if (ratioVal == null) {
                errors.add(
                    A2uiError.Validation(
                        message = "Modifier op 'aspectRatio' is missing required property 'ratio'",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            } else {
                val prim = ratioVal as? JsonPrimitive
                val num = prim?.decimalOrNull()
                if (
                    prim?.booleanOrNull != null ||
                        num == null ||
                        !num.fitsFloat32() ||
                        narrowToFloat32(num.toFloat()) <= 0f
                ) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'aspectRatio.ratio': expected positive number (> 0), got: ${echoedValue(ratioVal)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val matchVal = op["matchHeightConstraintsFirst"]
            if (matchVal != null && (matchVal as? JsonPrimitive)?.booleanOrNull == null) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Invalid value for 'aspectRatio.matchHeightConstraintsFirst': expected boolean, got: ${echoedValue(matchVal)}",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            }
        }
        "offset" -> {
            val declaredProps = setOf("type", "x", "y")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'offset'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            for (coord in listOf("x", "y")) {
                val coordVal = op[coord] ?: continue
                val prim = coordVal as? JsonPrimitive
                val num = prim?.decimalOrNull()
                if (prim?.booleanOrNull != null || num == null || !num.fitsFloat32()) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'offset.$coord': expected finite number, got: ${echoedValue(coordVal)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
        }
        "wrapContentWidth" -> {
            val declaredProps = setOf("type", "align", "unbounded")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'wrapContentWidth'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val allowed = setOf("Start", "CenterHorizontally", "End")
            val alignElem = op["align"]
            if (alignElem != null) {
                val prim = alignElem as? JsonPrimitive
                if (prim == null || !prim.isString || prim.content !in allowed) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'wrapContentWidth.align': expected one of $allowed, got: ${echoedValue(alignElem)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val unboundedElem = op["unbounded"]
            if (unboundedElem != null && (unboundedElem as? JsonPrimitive)?.booleanOrNull == null) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Invalid value for 'wrapContentWidth.unbounded': expected boolean, got: ${echoedValue(unboundedElem)}",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            }
        }
        "wrapContentHeight" -> {
            val declaredProps = setOf("type", "align", "unbounded")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'wrapContentHeight'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val allowed = setOf("Top", "CenterVertically", "Bottom")
            val alignElem = op["align"]
            if (alignElem != null) {
                val prim = alignElem as? JsonPrimitive
                if (prim == null || !prim.isString || prim.content !in allowed) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'wrapContentHeight.align': expected one of $allowed, got: ${echoedValue(alignElem)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val unboundedElem = op["unbounded"]
            if (unboundedElem != null && (unboundedElem as? JsonPrimitive)?.booleanOrNull == null) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Invalid value for 'wrapContentHeight.unbounded': expected boolean, got: ${echoedValue(unboundedElem)}",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            }
        }
        "wrapContentSize" -> {
            val declaredProps = setOf("type", "align", "unbounded")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'wrapContentSize'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val allowed =
                setOf(
                    "TopStart",
                    "TopCenter",
                    "TopEnd",
                    "CenterStart",
                    "Center",
                    "CenterEnd",
                    "BottomStart",
                    "BottomCenter",
                    "BottomEnd",
                )
            val alignElem = op["align"]
            if (alignElem != null) {
                val prim = alignElem as? JsonPrimitive
                if (prim == null || !prim.isString || prim.content !in allowed) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'wrapContentSize.align': expected one of $allowed, got: ${echoedValue(alignElem)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val unboundedElem = op["unbounded"]
            if (unboundedElem != null && (unboundedElem as? JsonPrimitive)?.booleanOrNull == null) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Invalid value for 'wrapContentSize.unbounded': expected boolean, got: ${echoedValue(unboundedElem)}",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            }
        }
    }
}
