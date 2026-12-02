package dev.fediim.anysdui.themeimport

import dev.fediim.anysdui.validation.ColorToken
import dev.fediim.anysdui.validation.DimenToken
import dev.fediim.anysdui.validation.ElevationToken
import dev.fediim.anysdui.validation.MotionComponentSpec
import dev.fediim.anysdui.validation.MotionDurationToken
import dev.fediim.anysdui.validation.MotionEasingToken
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.ShapeToken
import dev.fediim.anysdui.validation.ThemeMotion
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.TypographyToken
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Imports W3C Design Tokens (DTCG Format Module 2025.10), modes as two documents (light, dark),
 * into a [ThemeSpec] (RFC-0002 §9 Seq 14). Section routing, naming and the mapping file are
 * described in `docs/guides/catalog/design-tokens.md`. [Invariant] Default names are the path
 * joined with `-` and sanitised; one over 64 characters is reported unmapped. [Invariant] A
 * whole-token alias becomes `{"ref": …}` when its target lands in the same section and every
 * document holding the token aliases the same target (a document without the token does not count);
 * `fontFamilies` and `transitions`, which have no ref form, and every other alias are resolved to
 * values. [Invariant] A `transition` lands in `motion.defaultTransition` (path ending in `default`)
 * or `motion.components.<name>.transition` (mapped to `transitions.<name>`); it names tokens, so
 * each literal `duration` or `timingFunction` becomes a synthesized `<name>-duration` or
 * `<name>-easing` token. [Recipe] Import a light/dark pair
 *
 * ```kotlin
 * val result = DtcgImporter.import(Json.parseToJsonElement(lightJson), Json.parseToJsonElement(darkJson))
 * if (result.ok) println(encodeThemeSpec(result.theme)) else result.errors.forEach(::println)
 * ```
 */
object DtcgImporter {
    internal const val DEFAULT_TRANSITION = "default"
    private val SHAPE_GROUPS = setOf("radius", "radii", "shape", "shapes", "corner", "borderRadius")

    /** Imports [light] and the optional [dark] document, applying the optional [mapping] object. */
    fun import(
        light: JsonElement,
        dark: JsonElement? = null,
        mapping: JsonElement? = null,
    ): ThemeImportResult {
        val report = ImportReport()
        val lightDoc = DtcgDocument.parse(light, "light", report)
        val darkDoc = dark?.let { DtcgDocument.parse(it, "dark", report) }
        return DtcgRun(lightDoc, darkDoc, TokenMapping.parse(mapping, report), report).build()
    }

    /**
     * Sections a token of DTCG [type] may be mapped to; empty when the type has no ThemeSpec kind.
     */
    internal fun allowedSections(type: String): Set<ThemeSection> =
        when (type) {
            "color" -> setOf(ThemeSection.COLORS)
            "typography" -> setOf(ThemeSection.TYPOGRAPHY)
            "fontFamily" -> setOf(ThemeSection.FONT_FAMILIES)
            "dimension" -> setOf(ThemeSection.SHAPES, ThemeSection.SPACING, ThemeSection.ELEVATION)
            "duration" -> setOf(ThemeSection.DURATIONS)
            "cubicBezier" -> setOf(ThemeSection.EASINGS)
            "transition" -> setOf(ThemeSection.TRANSITIONS)
            else -> emptySet()
        }

    internal fun defaultSection(type: String, path: String): ThemeSection? =
        when (type) {
            "color" -> ThemeSection.COLORS
            "typography" -> ThemeSection.TYPOGRAPHY
            "fontFamily" -> ThemeSection.FONT_FAMILIES
            "dimension" ->
                when (path.substringBefore('.')) {
                    in SHAPE_GROUPS -> ThemeSection.SHAPES
                    "elevation" -> ThemeSection.ELEVATION
                    else -> ThemeSection.SPACING
                }
            "duration" -> ThemeSection.DURATIONS
            "cubicBezier" -> ThemeSection.EASINGS
            "transition" ->
                if (path.substringAfterLast('.') == DEFAULT_TRANSITION) ThemeSection.TRANSITIONS
                else null
            else -> null
        }

    internal fun noKindReason(type: String): String =
        when (type) {
            "fontWeight",
            "number" ->
                "\$type '$type' is not a ThemeSpec kind; typography tokens still use it through aliases"
            "shadow" -> "ThemeSpec elevation is a single dp value, not a shadow"
            "transition" -> "map it to transitions.<ComponentType> with --mapping"
            else -> "\$type '$type' has no ThemeSpec kind"
        }
}

/** One import pass over a light/dark pair; see [DtcgImporter]. */
private class DtcgRun(
    private val light: DtcgDocument,
    private val dark: DtcgDocument?,
    private val mapping: TokenMapping,
    private val report: ImportReport,
) {
    private companion object {
        val NO_REF_SECTIONS = setOf(ThemeSection.FONT_FAMILIES, ThemeSection.TRANSITIONS)
    }

    private val docs = listOfNotNull(light, dark)
    private val registry = NameRegistry(report)
    private val placements = LinkedHashMap<String, MappingTarget>()
    private val converted = HashMap<String, Any>()

    fun build(): ThemeImportResult {
        place()
        val deferredRefs = LinkedHashMap<String, String>()
        // Font families first: a typography token may only point at a fontFamilies key that was
        // actually emitted.
        val ordered = placements.entries.sortedBy { it.value.section != ThemeSection.FONT_FAMILIES }
        for ((path, target) in ordered) {
            // fontFamilies values are plain strings and a transition has no ref form in ThemeSpec,
            // so an alias there is always inlined.
            val refTarget =
                if (target.section in NO_REF_SECTIONS) null
                else sameSectionAliasTarget(path, target.section)
            if (refTarget != null) {
                deferredRefs[path] = refTarget
            } else if (target.section != ThemeSection.TRANSITIONS) {
                convertByValue(path, target.section)?.let { converted[path] = it }
            }
        }
        resolveRefs(deferredRefs)
        // After resolveRefs, so an aliased duration or easing name already exists. A snapshot:
        // converting a transition adds its synthesized tokens to placements.
        for ((path, target) in placements.toList()) {
            if (target.section == ThemeSection.TRANSITIONS) {
                convertByValue(path, target.section)?.let { converted[path] = it }
            }
        }
        for (key in mapping.unusedKeys()) {
            report.warnings += "mapping: '$key' matches no token"
        }
        return report.finish(assemble())
    }

    /**
     * Decides each token's section and output name, reporting unmapped tokens, mapping mismatches
     * and collisions.
     */
    private fun place() {
        val paths = LinkedHashSet(light.tokens.keys).apply { dark?.let { addAll(it.tokens.keys) } }
        for (path in paths) {
            val holders = docs.filter { path in it.tokens }
            if (holders.any { it.isBroken(path) }) continue
            val types = holders.mapNotNull { it.typeOf(path) }.distinct()
            if (types.size > 1) {
                report.errors +=
                    "$path: \$type differs between light and dark (${types.joinToString()})"
                continue
            }
            val type = types.firstOrNull()
            if (type == null) {
                report.unmapped(path, "no \$type on the token, its alias target or its groups")
                continue
            }
            val mapped = mapping.targetFor(path)
            val target =
                if (mapped != null) {
                    if (mapped.section !in DtcgImporter.allowedSections(type)) {
                        report.errors +=
                            "$path: mapping target '${mapped.section.key}.${mapped.name}' is incompatible " +
                                "with \$type '$type'"
                        continue
                    }
                    mapped
                } else {
                    val section = DtcgImporter.defaultSection(type, path)
                    if (section == null) {
                        report.unmapped(path, DtcgImporter.noKindReason(type))
                        continue
                    }
                    val name =
                        if (section == ThemeSection.TRANSITIONS) DtcgImporter.DEFAULT_TRANSITION
                        else OutputNames.fromDtcgPath(path)
                    if (!OutputNames.isValid(name)) {
                        report.unmapped(
                            path,
                            "name '$name' exceeds ${OutputNames.MAX_LENGTH} chars; map it with --mapping",
                        )
                        continue
                    }
                    MappingTarget(section, name)
                }
            if (registry.claim(target.section, target.name, path)) {
                placements[path] = target
            }
        }
    }

    /**
     * The path every document holding [path] aliases, when that is one path placed in [section];
     * otherwise null. A document that lacks the token (or a missing dark document) does not
     * disagree.
     */
    private fun sameSectionAliasTarget(path: String, section: ThemeSection): String? {
        val aliases = docs.mapNotNull { it.tokens[path] }.map { it.aliasOf }
        if (aliases.isEmpty() || aliases.any { it == null }) return null
        val target = aliases.distinct().singleOrNull() ?: return null
        return target.takeIf { placements[it]?.section == section }
    }

    /**
     * Emits refs whose target was emitted; repeats for ref chains, then inlines the value of any
     * ref left dangling.
     */
    private fun resolveRefs(deferred: MutableMap<String, String>) {
        var progress = true
        while (progress && deferred.isNotEmpty()) {
            progress = false
            val iterator = deferred.entries.iterator()
            while (iterator.hasNext()) {
                val (path, target) = iterator.next()
                if (target in converted) {
                    converted[path] =
                        refToken(
                            placements.getValue(path).section,
                            placements.getValue(target).name,
                        )
                    iterator.remove()
                    progress = true
                }
            }
        }
        for ((path, target) in deferred) {
            val inlined = convertByValue(path, placements.getValue(path).section) ?: continue
            converted[path] = inlined
            report.warnings +=
                "$path: alias target '$target' was not imported; its value is inlined"
        }
    }

    private fun refToken(section: ThemeSection, name: String): Any =
        when (section) {
            ThemeSection.COLORS -> ColorToken(ref = name)
            ThemeSection.TYPOGRAPHY -> TypographyToken(ref = name)
            ThemeSection.SHAPES -> ShapeToken(ref = name)
            ThemeSection.SPACING -> DimenToken(ref = name)
            ThemeSection.ELEVATION -> ElevationToken(ref = name)
            ThemeSection.DURATIONS -> MotionDurationToken(ref = name)
            ThemeSection.EASINGS -> MotionEasingToken(ref = name)
            ThemeSection.FONT_FAMILIES,
            ThemeSection.TRANSITIONS -> error("${section.key} has no refs")
        }

    /**
     * Converts [path]'s resolved value for [section]; reports and returns null when it cannot be
     * converted.
     */
    private fun convertByValue(path: String, section: ThemeSection): Any? =
        when (section) {
            ThemeSection.COLORS -> convertColor(path)
            ThemeSection.FONT_FAMILIES ->
                singleValue(path) { doc, token, _ ->
                    DtcgValues.genericFamily(doc.resolveValue(token.value))
                }
            ThemeSection.SHAPES -> singleValue(path, ::dimensionOf)?.let { ShapeToken(all = it) }
            ThemeSection.SPACING -> singleValue(path, ::dimensionOf)?.let { DimenToken(value = it) }
            ThemeSection.ELEVATION ->
                singleValue(path, ::dimensionOf)?.let { ElevationToken(value = it) }
            ThemeSection.TYPOGRAPHY -> singleValue(path, ::typographyOf)
            ThemeSection.DURATIONS ->
                singleValue(path) { doc, token, _ ->
                        DtcgValues.duration(doc.resolveValue(token.value))
                    }
                    ?.let { MotionDurationToken(millis = it) }
            ThemeSection.EASINGS ->
                singleValue(path) { doc, token, _ ->
                        DtcgValues.cubicBezier(doc.resolveValue(token.value))
                    }
                    ?.let { MotionEasingToken(cubic = it) }
            ThemeSection.TRANSITIONS ->
                singleValue(path, ::transitionOf)?.let { emitTransition(path, it) }
        }

    private fun convertColor(path: String): ColorToken? {
        fun modeValue(doc: DtcgDocument?): Converted<String>? {
            val token = doc?.resolve(path) ?: return null
            return DtcgValues.color(token.value)
        }
        val lightValue = modeValue(light)
        val darkValue = modeValue(dark)
        for (value in listOfNotNull(lightValue, darkValue)) {
            if (value.reason != null) {
                report.unmapped(path, value.reason)
                return null
            }
            value.warning?.let { report.warnings += "$path: $it" }
        }
        return ColorToken(light = lightValue?.value, dark = darkValue?.value)
    }

    /**
     * Converts a non-colour token, which ThemeSpec holds once for both modes: the light document's
     * value when it has the token, else the dark one's. A differing dark value is dropped with a
     * warning.
     */
    private fun <T : Any> singleValue(
        path: String,
        convert: (DtcgDocument, DtcgToken, (String) -> Unit) -> Converted<T>,
    ): T? {
        val holders = docs.filter { path in it.tokens }
        val primary = holders.first()
        val primaryToken = primary.resolve(path) ?: return null
        val result = convert(primary, primaryToken) { report.warnings += "$path: $it" }
        if (result.reason != null) {
            report.unmapped(path, result.reason)
            return null
        }
        result.warning?.let { report.warnings += "$path: $it" }
        val other = holders.drop(1).firstOrNull()
        if (other != null) {
            val otherToken = other.resolve(path)
            val otherValue = otherToken?.let { convert(other, it) {}.value }
            if (otherValue != null && otherValue != result.value) {
                report.warnings +=
                    "$path: dark value differs and was dropped; only colours carry modes in ThemeSpec"
            }
        }
        return result.value
    }

    private fun dimensionOf(
        doc: DtcgDocument,
        token: DtcgToken,
        @Suppress("UNUSED_PARAMETER") warn: (String) -> Unit,
    ): Converted<Float> = DtcgValues.dimension(doc.resolveValue(token.value))

    /**
     * A DTCG typography composite as a [TypographyToken]; only `fontSize` is required, other bad
     * fields are dropped.
     */
    private fun typographyOf(
        doc: DtcgDocument,
        token: DtcgToken,
        warn: (String) -> Unit,
    ): Converted<TypographyToken> {
        val value =
            token.value as? JsonObject
                ?: return Converted.fail("typography value must be an object")
        val fontSize = DtcgValues.dimension(doc.resolveValue(value["fontSize"]))
        if (fontSize.value == null) return Converted.fail("fontSize: ${fontSize.reason}")
        fontSize.warning?.let { warn("fontSize: $it") }

        fun <T> optional(field: String, convert: (JsonElement?) -> Converted<T>): T? {
            val raw = value[field] ?: return null
            val result = convert(doc.resolveValue(raw))
            if (result.value == null) warn("$field dropped: ${result.reason}")
            result.warning?.let { warn("$field: $it") }
            return result.value
        }
        val fontWeight = optional("fontWeight", DtcgValues::fontWeight)
        val letterSpacing = optional("letterSpacing", DtcgValues::dimension)
        val lineHeight =
            optional("lineHeight", DtcgValues::number)?.let { multiplier ->
                DtcgValues.finiteOrNull(multiplier * fontSize.value).also {
                    if (it == null) warn("lineHeight dropped: out of range")
                }
            }
        return Converted.ok(
            TypographyToken(
                fontFamily = typographyFamily(doc, value["fontFamily"], warn),
                fontSize = fontSize.value,
                fontWeight = fontWeight,
                lineHeight = lineHeight,
                letterSpacing = letterSpacing,
            )
        )
    }

    /**
     * A typography `fontFamily`: the output key of an aliased `fontFamily` token that was imported,
     * else the first generic family in the value, else null with a warning (the rest of the
     * typography token is kept).
     */
    private fun typographyFamily(
        doc: DtcgDocument,
        raw: JsonElement?,
        warn: (String) -> Unit,
    ): String? {
        if (raw == null) return null
        val alias = DtcgDocument.aliasPath(raw)
        val aliasPlacement = alias?.let { placements[it] }
        if (aliasPlacement?.section == ThemeSection.FONT_FAMILIES && converted[alias] is String)
            return aliasPlacement.name
        val generic = DtcgValues.genericFamily(doc.resolveValue(raw))
        if (generic.value == null) warn("fontFamily dropped: ${generic.reason}")
        return generic.value
    }

    /**
     * What a transition's fields resolved to: per pair, exactly one of the name and the literal.
     */
    private data class TransitionParts(
        val durationName: String?,
        val durationMillis: Int?,
        val easingName: String?,
        val cubic: List<Float>?,
    )

    /**
     * A DTCG transition composite as [TransitionParts]; `duration` and `timingFunction` are
     * required, an absent or bad `delay` counts as 0. Pure: it claims and writes nothing, as
     * [singleValue] may call it twice.
     */
    private fun transitionOf(
        doc: DtcgDocument,
        token: DtcgToken,
        warn: (String) -> Unit,
    ): Converted<TransitionParts> {
        val value =
            token.value as? JsonObject
                ?: return Converted.fail("transition value must be an object")

        fun <T : Any> field(
            name: String,
            section: ThemeSection,
            convert: (JsonElement?) -> Converted<T>,
        ): Converted<Pair<String?, T?>> {
            val raw = value[name] ?: return Converted.fail("$name is required")
            val alias = DtcgDocument.aliasPath(raw)
            val placement = alias?.let { placements[it] }
            if (placement?.section == section && alias in converted)
                return Converted.ok(placement.name to null)
            val result = convert(doc.resolveValue(raw))
            if (result.value == null) return Converted.fail("$name: ${result.reason}")
            result.warning?.let { warn("$name: $it") }
            return Converted.ok(null to result.value)
        }
        val duration = field("duration", ThemeSection.DURATIONS, DtcgValues::duration)
        if (duration.value == null) return Converted.fail(duration.reason ?: "duration is required")
        val easing = field("timingFunction", ThemeSection.EASINGS, DtcgValues::cubicBezier)
        if (easing.value == null)
            return Converted.fail(easing.reason ?: "timingFunction is required")
        value["delay"]?.let { raw ->
            val delay = DtcgValues.duration(doc.resolveValue(raw))
            when {
                delay.value == null -> warn("delay dropped: ${delay.reason}")
                delay.value != 0 || delay.warning != null ->
                    warn(
                        "delay ${delay.warning ?: "${delay.value} ms"} dropped; RFC-0006 has no delay"
                    )
            }
        }
        return Converted.ok(
            TransitionParts(
                durationName = duration.value.first,
                durationMillis = duration.value.second,
                easingName = easing.value.first,
                cubic = easing.value.second,
            )
        )
    }

    /**
     * The [MotionTransition] for [parts], writing a synthesized `<name>-duration` and
     * `<name>-easing` token for each literal. Both names are validated and claimed before either is
     * written; on a failure nothing is written (a claim collision is already an error).
     */
    private fun emitTransition(path: String, parts: TransitionParts): MotionTransition? {
        val name = placements.getValue(path).name
        val durationName = parts.durationName ?: "$name-duration"
        val easingName = parts.easingName ?: "$name-easing"
        val synthesized =
            listOfNotNull(
                durationName.takeIf { parts.durationName == null },
                easingName.takeIf { parts.easingName == null },
            )
        val invalid = synthesized.firstOrNull { !OutputNames.isValid(it) }
        if (invalid != null) {
            report.unmapped(
                path,
                "synthesized token name '$invalid' is invalid; map it with --mapping",
            )
            return null
        }
        val durationClaimed =
            parts.durationName != null ||
                registry.claim(ThemeSection.DURATIONS, durationName, "$path.duration")
        val easingClaimed =
            parts.easingName != null ||
                registry.claim(ThemeSection.EASINGS, easingName, "$path.timingFunction")
        if (!durationClaimed || !easingClaimed) return null
        if (parts.durationName == null) {
            placements["$path.duration"] = MappingTarget(ThemeSection.DURATIONS, durationName)
            converted["$path.duration"] = MotionDurationToken(millis = parts.durationMillis)
        }
        if (parts.easingName == null) {
            placements["$path.timingFunction"] = MappingTarget(ThemeSection.EASINGS, easingName)
            converted["$path.timingFunction"] = MotionEasingToken(cubic = parts.cubic)
        }
        return MotionTransition(duration = durationName, easing = easingName)
    }

    private fun assemble(): ThemeSpec {
        val colors = LinkedHashMap<String, ColorToken>()
        val typography = LinkedHashMap<String, TypographyToken>()
        val fontFamilies = LinkedHashMap<String, String>()
        val shapes = LinkedHashMap<String, ShapeToken>()
        val spacing = LinkedHashMap<String, DimenToken>()
        val elevation = LinkedHashMap<String, ElevationToken>()
        val durations = LinkedHashMap<String, MotionDurationToken>()
        val easings = LinkedHashMap<String, MotionEasingToken>()
        val components = LinkedHashMap<String, MotionComponentSpec>()
        var defaultTransition: MotionTransition? = null
        for ((path, target) in placements) {
            when (val token = converted[path] ?: continue) {
                is ColorToken -> colors[target.name] = token
                is TypographyToken -> typography[target.name] = token
                is String -> fontFamilies[target.name] = token
                is ShapeToken -> shapes[target.name] = token
                is DimenToken -> spacing[target.name] = token
                is ElevationToken -> elevation[target.name] = token
                is MotionDurationToken -> durations[target.name] = token
                is MotionEasingToken -> easings[target.name] = token
                is MotionTransition ->
                    if (target.name == DtcgImporter.DEFAULT_TRANSITION) defaultTransition = token
                    else components[target.name] = MotionComponentSpec(transition = token)
            }
        }
        return ThemeSpec(
            colors = colors,
            typography = typography,
            fontFamilies = fontFamilies,
            shapes = shapes,
            spacing = spacing,
            elevation = elevation,
            motion =
                if (
                    durations.isEmpty() &&
                        easings.isEmpty() &&
                        components.isEmpty() &&
                        defaultTransition == null
                ) {
                    null
                } else {
                    ThemeMotion(
                        durations = durations,
                        easings = easings,
                        defaultTransition = defaultTransition,
                        components = components,
                    )
                },
        )
    }
}
