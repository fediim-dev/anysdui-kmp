package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.ModifierOrder
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.echoedValue
import kotlinx.serialization.json.*

// ThemeSpec components section: per-component style blocks, variants and states.

internal fun validateThemeComponents(
    themeObj: JsonObject,
    surfaceId: String,
    basePath: String,
    errors: MutableList<A2uiError.Validation>,
    tokenNameRegex: Regex,
) {
    // components
    val componentsElem = themeObj["components"]
    if (componentsElem != null) {
        if (componentsElem !is JsonObject) {
            errors.add(
                A2uiError.Validation(
                    message = "components must be an object",
                    surfaceId = surfaceId,
                    path = "$basePath/components",
                )
            )
        } else {
            if (componentsElem.size > 64) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "components overrides exceed 64 entries limit (${componentsElem.size})",
                        surfaceId = surfaceId,
                        path = "$basePath/components",
                    )
                )
            }

            fun validateComponentStyleSpec(
                styleElem: JsonElement,
                stylePath: String,
                allowOrder: Boolean,
            ) {
                if (styleElem !is JsonObject) {
                    errors.add(
                        A2uiError.Validation(
                            message = "Component style block must be an object",
                            surfaceId = surfaceId,
                            path = stylePath,
                        )
                    )
                    return
                }
                val allowedStyleKeys =
                    if (allowOrder) setOf("modifier", "properties", "stateLayer", "modifierOrder")
                    else setOf("modifier", "properties", "stateLayer")
                for (k in styleElem.keys) {
                    if (k !in allowedStyleKeys) {
                        errors.add(
                            A2uiError.Validation(
                                message =
                                    if (allowOrder)
                                        "Unknown field '${echoedId(k)}' in component style block (permitted: modifier, properties, stateLayer, modifierOrder)"
                                    else
                                        "Unknown field '${echoedId(k)}' in component style block (permitted: modifier, properties, stateLayer)",
                                surfaceId = surfaceId,
                                path = "$stylePath/${pointerSegment(echoedId(k)!!)}",
                            )
                        )
                    }
                }
                val modElem = styleElem["modifier"]
                if (modElem != null) {
                    when (modElem) {
                        is JsonArray -> {
                            if (modElem.size > 32) {
                                errors.add(
                                    A2uiError.Validation(
                                        message =
                                            "Modifier ops count (${modElem.size}) exceeds maximum allowed limit (32)",
                                        surfaceId = surfaceId,
                                        path = "$stylePath/modifier",
                                    )
                                )
                            }
                        }
                        is JsonObject -> {
                            // Shorthand single op
                        }
                        else -> {
                            errors.add(
                                A2uiError.Validation(
                                    message =
                                        "Expected ModifierOps (array or object), got: ${echoedValue(modElem)}",
                                    surfaceId = surfaceId,
                                    path = "$stylePath/modifier",
                                )
                            )
                        }
                    }
                }
                val orderElem = styleElem["modifierOrder"]
                if (
                    allowOrder &&
                        orderElem != null &&
                        ModifierOrder.fromWireName((orderElem as? JsonPrimitive)?.contentOrNull) ==
                            null
                ) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "modifierOrder must be one of: append, prepend, outerBeforePadding, got: ${echoedValue(orderElem)}",
                            surfaceId = surfaceId,
                            path = "$stylePath/modifierOrder",
                        )
                    )
                }
                val propsElem = styleElem["properties"]
                if (propsElem != null && propsElem !is JsonObject) {
                    errors.add(
                        A2uiError.Validation(
                            message = "properties must be an object",
                            surfaceId = surfaceId,
                            path = "$stylePath/properties",
                        )
                    )
                }
                val stateLayerElem = styleElem["stateLayer"]
                if (stateLayerElem != null && stateLayerElem !is JsonObject) {
                    errors.add(
                        A2uiError.Validation(
                            message = "stateLayer must be an object",
                            surfaceId = surfaceId,
                            path = "$stylePath/stateLayer",
                        )
                    )
                }
            }

            val allowedComponentKeys = setOf("defaults", "variants", "states")
            for ((compName, compElem) in componentsElem) {
                validateTokenName(
                    compName,
                    "$basePath/components",
                    errors,
                    surfaceId,
                    tokenNameRegex,
                )
                val compPath = "$basePath/components/${pointerSegment(echoedId(compName)!!)}"
                if (compElem !is JsonObject) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Component override for '${echoedId(compName)}' must be an object",
                            surfaceId = surfaceId,
                            path = compPath,
                        )
                    )
                    continue
                }
                for (key in compElem.keys) {
                    if (key !in allowedComponentKeys) {
                        errors.add(
                            A2uiError.Validation(
                                message =
                                    "Unknown field '${echoedId(key)}' in component override for '${echoedId(compName)}' (permitted: defaults, variants, states)",
                                surfaceId = surfaceId,
                                path = "$compPath/${pointerSegment(echoedId(key)!!)}",
                            )
                        )
                    }
                }
                val defaultsElem = compElem["defaults"]
                if (defaultsElem != null) {
                    validateComponentStyleSpec(
                        defaultsElem,
                        "$compPath/defaults",
                        allowOrder = true,
                    )
                }
                val variantsElem = compElem["variants"]
                if (variantsElem != null) {
                    if (variantsElem !is JsonObject) {
                        errors.add(
                            A2uiError.Validation(
                                message = "variants must be an object",
                                surfaceId = surfaceId,
                                path = "$compPath/variants",
                            )
                        )
                    } else {
                        for ((varName, varElem) in variantsElem) {
                            validateTokenName(
                                varName,
                                "$compPath/variants",
                                errors,
                                surfaceId,
                                tokenNameRegex,
                            )
                            validateComponentStyleSpec(
                                varElem,
                                "$compPath/variants/${pointerSegment(echoedId(varName)!!)}",
                                allowOrder = true,
                            )
                        }
                    }
                }
                val statesElem = compElem["states"]
                if (statesElem != null) {
                    if (statesElem !is JsonObject) {
                        errors.add(
                            A2uiError.Validation(
                                message = "states must be an object",
                                surfaceId = surfaceId,
                                path = "$compPath/states",
                            )
                        )
                    } else {
                        val allowedStates = THEME_STATE_NAMES
                        for ((stateName, stateElem) in statesElem) {
                            if (stateName !in allowedStates) {
                                errors.add(
                                    A2uiError.Validation(
                                        message =
                                            "Invalid state name '${echoedId(stateName)}'. Permitted states: ${allowedStates.joinToString()}",
                                        surfaceId = surfaceId,
                                        path =
                                            "$compPath/states/${pointerSegment(echoedId(stateName)!!)}",
                                    )
                                )
                            }
                            validateComponentStyleSpec(
                                stateElem,
                                "$compPath/states/${pointerSegment(echoedId(stateName)!!)}",
                                allowOrder = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The state names `ThemeSpec.components.states` and `motion.components.states` allow. */
internal val THEME_STATE_NAMES: Set<String> =
    setOf("hovered", "focused", "pressed", "dragged", "selected", "error", "disabled")
