package dev.fediim.anysdui.processor.emit

import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import dev.fediim.anysdui.processor.scan.CatalogModel

// Which RenderScope accessor a generated renderer reads a Color, Dp or Float parameter through
// (RFC-0006 MD-4): the animated one, or the resolved one for a component that animates itself.

internal const val COLOR_TYPE = "androidx.compose.ui.graphics.Color"
internal const val DP_TYPE = "androidx.compose.ui.unit.Dp"
internal const val FLOAT_TYPE = "kotlin.Float"

/**
 * The `anysdui.animatesInternally` and `anysdui.animatedFloats` KSP options of one catalog.
 *
 * [Invariant] [prefix] is `resolved` for a parameter of a component listed in `animatesInternally`
 * (as `Component`, or as `Component.param`), else `animated`. [Invariant] A `Float` parameter takes
 * an accessor only when [listsFloat].
 */
internal class MotionEmission(animatesInternally: List<String>, animatedFloats: List<String>) {
    private val internalComponents = animatesInternally.filter { '.' !in it }.toSet()
    private val internalParams = animatesInternally.filter { '.' in it }.toSet()
    private val floats = animatedFloats.toSet()

    /** `animated` or `resolved`: the start of the accessor's name. */
    fun prefix(component: String, param: String): String =
        if (component in internalComponents || "$component.$param" in internalParams) "resolved"
        else "animated"

    /** Whether the catalog lists `Component.param` in `anysdui.animatedFloats`. */
    fun listsFloat(component: String, param: String): Boolean = "$component.$param" in floats
}

/**
 * Reports a build error for each entry of the two options that names no component or parameter of
 * the catalog, for a listed `Float` that is not a non-null `Float`, and for a listed two-way
 * `value`.
 *
 * [SideEffects] Logs through [environment]; nothing is thrown.
 */
internal fun validateMotionOptions(model: CatalogModel, environment: SymbolProcessorEnvironment) {
    val components = model.validComponents.associateBy { it.name }

    fun check(option: String, entry: String, floatOnly: Boolean) {
        val componentName = entry.substringBefore('.')
        val paramName = if ('.' in entry) entry.substringAfter('.') else null
        val component = components[componentName]
        if (component == null) {
            environment.logger.error(
                "KSP option $option: '$entry' names a component that is not in the catalog."
            )
            return
        }
        if (paramName == null) {
            if (floatOnly) {
                environment.logger.error(
                    "KSP option $option: '$entry' must be written as Component.param."
                )
            }
            return
        }
        val param =
            component.declaration.parameters.firstOrNull { it.name?.asString() == paramName }
        if (param == null) {
            environment.logger.error(
                "KSP option $option: '$entry' names a parameter that '$componentName' does not have."
            )
            return
        }
        if (!floatOnly) return
        val type = param.type.resolve()
        val typeName = type.declaration.qualifiedName?.asString()
        if (typeName != FLOAT_TYPE || type.isMarkedNullable) {
            environment.logger.error(
                "KSP option $option: '$entry' is not a non-null Float; only a non-null Float parameter can animate."
            )
        } else if (component.twoWay != null && paramName == "value") {
            environment.logger.error(
                "KSP option $option: '$entry' is the two-way value of '$componentName'; a value the user writes never animates."
            )
        }
    }

    model.animatesInternally.forEach { check("anysdui.animatesInternally", it, floatOnly = false) }
    model.animatedFloats.forEach { check("anysdui.animatedFloats", it, floatOnly = true) }
}
