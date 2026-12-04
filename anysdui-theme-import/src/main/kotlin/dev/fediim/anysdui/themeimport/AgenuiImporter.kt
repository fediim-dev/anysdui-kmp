package dev.fediim.anysdui.themeimport

import dev.fediim.anysdui.validation.ColorToken
import dev.fediim.anysdui.validation.ThemeSpec
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Imports AGenUI `designTokens` (the JSON a host passes to AGenUI 1.5.0's `registerDefaultTheme`)
 * into [ThemeSpec] colours.
 *
 * Input shape: `{"designTokens": {"<name>": {"type": "color", "light": "#…", "dark": "#…"}}}`.
 * [Invariant] Colours are CSS-order hex (`#RGB`, `#RGBA`, `#RRGGBB`, `#RRGGBBAA`) and come out as
 * ThemeSpec hex (`#RRGGBB`, or `#AARRGGBB` with alpha first). [Invariant] `type`, `light` and
 * `dark` are read only when they are JSON strings; a token whose `light` and `dark` are both empty
 * is skipped, as AGenUI does. A `type` other than `color` is reported unmapped: AGenUI 1.5.0
 * defines only colours. [Invariant] Names are sanitised to `[A-Za-z0-9_-]` (a rename is a warning)
 * unless a mapping (`{"<agenui name>": "colors.<name>"}`) names them; collisions are errors, the
 * first token in document order wins.
 */
object AgenuiImporter {
    /** Imports [root], applying the optional [mapping] object. */
    fun import(root: JsonElement, mapping: JsonElement? = null): ThemeImportResult {
        val report = ImportReport()
        val tokenMapping = TokenMapping.parse(mapping, report)
        val tokens = ((root as? JsonObject)?.get("designTokens")) as? JsonObject
        if (tokens == null) {
            report.errors += "agenui: expected a JSON object with a \"designTokens\" object"
            return report.finish(ThemeSpec())
        }
        val registry = NameRegistry(report)
        val colors = LinkedHashMap<String, ColorToken>()
        for ((name, element) in tokens) {
            if (element !is JsonObject) {
                report.errors += "$name: an AGenUI token must be an object {type, light, dark}"
                continue
            }
            val type = element.stringField("type")
            val light = element.stringField("light")?.takeIf { it.isNotEmpty() }
            val dark = element.stringField("dark")?.takeIf { it.isNotEmpty() }
            if (light == null && dark == null) continue
            if (type != null && type != "color") {
                report.unmapped(
                    name,
                    "type '$type' is not imported; AGenUI 1.5.0 defines only colors",
                )
                continue
            }
            val outputName = outputName(name, tokenMapping, report) ?: continue
            val lightHex = light?.let { DtcgValues.cssHexToThemeHex(it) }
            val darkHex = dark?.let { DtcgValues.cssHexToThemeHex(it) }
            if ((light != null && lightHex == null) || (dark != null && darkHex == null)) {
                val bad = if (light != null && lightHex == null) light else dark
                report.unmapped(name, "value '$bad' is not a hex color")
                continue
            }
            if (registry.claim(ThemeSection.COLORS, outputName, name)) {
                colors[outputName] = ColorToken(light = lightHex, dark = darkHex)
            }
        }
        for (key in tokenMapping.unusedKeys()) {
            report.warnings += "mapping: '$key' matches no token"
        }
        return report.finish(ThemeSpec(colors = colors))
    }

    private fun outputName(name: String, mapping: TokenMapping, report: ImportReport): String? {
        val mapped = mapping.targetFor(name)
        if (mapped != null) {
            if (mapped.section != ThemeSection.COLORS) {
                report.errors +=
                    "$name: mapping target '${mapped.section.key}.${mapped.name}' must be in colors"
                return null
            }
            return mapped.name
        }
        val sanitised = OutputNames.sanitize(name)
        if (!OutputNames.isValid(sanitised)) {
            report.unmapped(
                name,
                "name '$sanitised' exceeds ${OutputNames.MAX_LENGTH} chars; map it with --mapping",
            )
            return null
        }
        if (sanitised != name) {
            report.warnings +=
                "$name: renamed to '$sanitised' (ThemeSpec names allow only [A-Za-z0-9_-])"
        }
        return sanitised
    }

    private fun JsonObject.stringField(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
