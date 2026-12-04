package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.FunctionScope
import dev.fediim.anysdui.validation.decimalOrNull
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.echoedValue
import dev.fediim.anysdui.validation.fitsFloat32
import kotlinx.serialization.json.*

// Field checks for visual and interaction modifier ops (background, clickable, border,
// clip, shadow, alpha, transforms, zIndex, testTag). Dispatched from validateModifierOpBranch.

internal fun CatalogValidator.validateVisualModifierOp(
    type: String,
    op: JsonObject,
    surfaceId: String,
    opPath: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
) {
    when (type) {
        "background" -> {
            val declaredProps = setOf("type", "color", "brush", "shape")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'background'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val colorElem = op["color"]
            val brushElem = op["brush"]
            val shapeElem = op["shape"]
            if (colorElem == null && brushElem == null) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Modifier op 'background' requires at least one of 'color' or 'brush'",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            }
            if (colorElem != null) {
                validateColorRef(colorElem, surfaceId, opPath, errors)
            }
            if (brushElem != null) {
                validateBrushRef(brushElem, surfaceId, opPath, errors)
            }
            if (shapeElem != null) {
                validateShapeRef(shapeElem, surfaceId, opPath, errors)
            }
        }
        "clickable" -> {
            val declaredProps = setOf("type", "action", "enabled", "role", "indication")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'clickable'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val actionElem = op["action"]
            if (actionElem == null) {
                errors.add(
                    A2uiError.Validation(
                        message = "Modifier op 'clickable' is missing required property 'action'",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            } else {
                validateAction(actionElem, surfaceId, opPath, errors, scope)
            }
            val enabledElem = op["enabled"]
            if (enabledElem != null) {
                val prim = enabledElem as? JsonPrimitive
                if (prim?.booleanOrNull == null) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'clickable.enabled': expected boolean, got: ${echoedValue(enabledElem)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val roleElem = op["role"]
            if (roleElem != null) {
                val prim = roleElem as? JsonPrimitive
                val allowedRoles =
                    setOf(
                        "button",
                        "checkbox",
                        "switch",
                        "radiobutton",
                        "tab",
                        "image",
                        "dropdownlist",
                    )
                if (prim == null || !prim.isString || prim.content.lowercase() !in allowedRoles) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'clickable.role': expected one of $allowedRoles, got: ${echoedValue(roleElem)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val indicationElem = op["indication"]
            if (indicationElem != null) {
                val prim = indicationElem as? JsonPrimitive
                if (prim == null || !prim.isString) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'clickable.indication': expected string, got: ${echoedValue(indicationElem)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
        }
        "border" -> {
            val declaredProps = setOf("type", "width", "color", "brush", "shape")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'border'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val widthVal = op["width"]
            if (widthVal == null) {
                errors.add(
                    A2uiError.Validation(
                        message = "Modifier op 'border' is missing required property 'width'",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            } else {
                val prim = widthVal as? JsonPrimitive
                val num = prim?.decimalOrNull()
                if (prim?.booleanOrNull != null || num == null || num < 0.0 || !num.fitsFloat32()) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'border.width': expected non-negative finite number, got: ${echoedValue(widthVal)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val colorElem = op["color"]
            val brushElem = op["brush"]
            val shapeElem = op["shape"]
            if (colorElem == null && brushElem == null) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Modifier op 'border' requires at least one of 'color' or 'brush'",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            }
            if (colorElem != null) validateColorRef(colorElem, surfaceId, opPath, errors)
            if (brushElem != null) validateBrushRef(brushElem, surfaceId, opPath, errors)
            if (shapeElem != null) validateShapeRef(shapeElem, surfaceId, opPath, errors)
        }
        "clip" -> {
            val declaredProps = setOf("type", "shape")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'clip'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val shapeElem = op["shape"]
            if (shapeElem == null) {
                errors.add(
                    A2uiError.Validation(
                        message = "Modifier op 'clip' is missing required property 'shape'",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            } else {
                validateShapeRef(shapeElem, surfaceId, opPath, errors)
            }
        }
        "shadow" -> {
            val declaredProps =
                setOf("type", "elevation", "shape", "clip", "ambientColor", "spotColor")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'shadow'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val elevationElem = op["elevation"]
            if (elevationElem == null) {
                errors.add(
                    A2uiError.Validation(
                        message = "Modifier op 'shadow' is missing required property 'elevation'",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            } else {
                validateElevationRef(elevationElem, surfaceId, opPath, errors)
            }
            val shapeElem = op["shape"]
            if (shapeElem != null) {
                validateShapeRef(shapeElem, surfaceId, opPath, errors)
            }
            val clipElem = op["clip"]
            if (clipElem != null && (clipElem as? JsonPrimitive)?.booleanOrNull == null) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Invalid value for 'shadow.clip': expected boolean, got: ${echoedValue(clipElem)}",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            }
            val ambientElem = op["ambientColor"]
            if (ambientElem != null) {
                validateColorRef(ambientElem, surfaceId, opPath, errors)
            }
            val spotElem = op["spotColor"]
            if (spotElem != null) {
                validateColorRef(spotElem, surfaceId, opPath, errors)
            }
        }
        "alpha" -> {
            val declaredProps = setOf("type", "alpha")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'alpha'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val alphaVal = op["alpha"]
            if (alphaVal == null) {
                errors.add(
                    A2uiError.Validation(
                        message = "Modifier op 'alpha' is missing required property 'alpha'",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            } else {
                val prim = alphaVal as? JsonPrimitive
                val num = prim?.decimalOrNull()
                if (
                    prim?.booleanOrNull != null ||
                        num == null ||
                        num < 0.0 ||
                        num > 1.0 ||
                        !num.fitsFloat32()
                ) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'alpha.alpha': expected number between 0.0 and 1.0, got: ${echoedValue(alphaVal)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
        }
        "rotate" -> {
            val declaredProps = setOf("type", "degrees")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'rotate'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val degVal = op["degrees"]
            if (degVal == null) {
                errors.add(
                    A2uiError.Validation(
                        message = "Modifier op 'rotate' is missing required property 'degrees'",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            } else {
                val prim = degVal as? JsonPrimitive
                val num = prim?.decimalOrNull()
                if (prim?.booleanOrNull != null || num == null || !num.fitsFloat32()) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'rotate.degrees': expected finite number, got: ${echoedValue(degVal)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
        }
        "scale" -> {
            val declaredProps = setOf("type", "scaleX", "scaleY")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'scale'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            for (s in listOf("scaleX", "scaleY")) {
                val sVal = op[s] ?: continue
                val prim = sVal as? JsonPrimitive
                val num = prim?.decimalOrNull()
                if (prim?.booleanOrNull != null || num == null || !num.fitsFloat32()) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'scale.$s': expected finite number, got: ${echoedValue(sVal)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
        }
        "zIndex" -> {
            val declaredProps = setOf("type", "z")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'zIndex'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val zVal = op["z"]
            if (zVal == null) {
                errors.add(
                    A2uiError.Validation(
                        message = "Modifier op 'zIndex' is missing required property 'z'",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            } else {
                val prim = zVal as? JsonPrimitive
                val num = prim?.decimalOrNull()
                if (prim?.booleanOrNull != null || num == null || !num.fitsFloat32()) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Invalid value for 'zIndex.z': expected finite number, got: ${echoedValue(zVal)}",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
        }
        "testTag" -> {
            val declaredProps = setOf("type", "tag")
            for (key in op.keys) {
                if (key !in declaredProps) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' for modifier op 'testTag'",
                            surfaceId = surfaceId,
                            path = opPath,
                        )
                    )
                }
            }
            val tagVal = op["tag"]
            val prim = tagVal as? JsonPrimitive
            if (prim == null || !prim.isString || prim.content.isEmpty()) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Modifier op 'testTag' requires non-empty string property 'tag', got: ${echoedValue(tagVal)}",
                        surfaceId = surfaceId,
                        path = opPath,
                    )
                )
            }
        }
        "graphicsLayer" -> validateGraphicsLayerOp(op, surfaceId, opPath, errors)
    }
}
