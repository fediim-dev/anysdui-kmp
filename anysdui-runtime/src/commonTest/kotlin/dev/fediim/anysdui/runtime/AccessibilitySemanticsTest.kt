package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsModifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import dev.fediim.anysdui.validation.ComponentNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

private class UnitApplier : Applier<Unit> {
    override val current: Unit = Unit

    override fun down(node: Unit) {}

    override fun up() {}

    override fun insertTopDown(index: Int, instance: Unit) {}

    override fun insertBottomUp(index: Int, instance: Unit) {}

    override fun remove(index: Int, count: Int) {}

    override fun move(from: Int, to: Int, count: Int) {}

    override fun clear() {}
}

/**
 * The accessibility semantics [RenderScope.modifier] attaches to [node], as `{label?, description?,
 * live?, hidden?}`.
 *
 * Composes the modifier once and folds its semantics, so it reads what a generated renderer passes
 * to its composable. Shared with the conformance harness's `AccessibilityAdapter`.
 *
 * [Invariant] A key is present only when the modifier sets it: `live` is `polite` or `assertive`,
 * `hidden` only `true`. `description` comes from [A2uiAccessibilityDescription], and `label` is the
 * `contentDescription` without the `", <description>"` the modifier joined to it.
 */
internal fun derivedAccessibility(scope: RenderScope, node: ComponentNode): JsonObject =
    buildJsonObject {
        composedModifier(scope, node).foldIn(Unit) { _, element ->
            if (element is SemanticsModifier) {
                semanticsAccessibility(element.semanticsConfiguration).forEach { (key, value) ->
                    put(key, value)
                }
            }
        }
    }

/**
 * The accessibility keys `{label?, description?, live?, hidden?}` one semantics [config] holds; the
 * fold [derivedAccessibility] applies to each modifier, shared with the conformance harness, which
 * reads the same keys from a rendered node.
 *
 * [Invariant] A key is present only when [config] sets it, with the rules of
 * [derivedAccessibility].
 */
internal fun semanticsAccessibility(config: SemanticsConfiguration): JsonObject = buildJsonObject {
    val description = config.getOrNull(A2uiAccessibilityDescription)
    config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()?.let {
        put("label", if (description == null) it else it.removeSuffix(", $description"))
    }
    description?.let { put("description", it) }
    when (config.getOrNull(SemanticsProperties.LiveRegion)) {
        LiveRegionMode.Polite -> put("live", "polite")
        LiveRegionMode.Assertive -> put("live", "assertive")
        else -> Unit
    }
    if (config.getOrNull(SemanticsProperties.HideFromAccessibility) != null) put("hidden", true)
}

/** The modifier [RenderScope.modifier] returns for [node], composed once with no ops. */
internal fun composedModifier(scope: RenderScope, node: ComponentNode): Modifier {
    var modifier: Modifier = Modifier
    val recomposer = Recomposer(Dispatchers.Unconfined)
    val composition = Composition(applier = UnitApplier(), parent = recomposer)
    try {
        composition.setContent { modifier = scope.modifier(node, emptyList()) }
    } finally {
        composition.dispose()
        recomposer.cancel()
    }
    return modifier
}

/** MIG-07: `accessibility.live` and `accessibility.hidden` reach Compose semantics. */
class AccessibilitySemanticsTest {

    private val renderer =
        object : CatalogRenderer {
            override val catalogId: String = "urn:test:catalog:1.0.0"
            override val supportedComponentNames: Set<String> = setOf("Text")

            @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
        }

    private val state = SurfaceState(surfaceId = "s", catalogId = "urn:test:catalog:1.0.0")
    private val scope = RenderScope(state, renderer)

    private fun derived(accessibility: JsonObject) =
        derivedAccessibility(
            scope,
            ComponentNode("n", "Text", buildJsonObject { put("@accessibility", accessibility) }),
        )

    @Test
    fun liveMapsPoliteAndAssertive() {
        assertEquals(
            buildJsonObject { put("live", "polite") },
            derived(buildJsonObject { put("live", "polite") }),
        )
        assertEquals(
            buildJsonObject { put("live", "assertive") },
            derived(buildJsonObject { put("live", "assertive") }),
        )
    }

    @Test
    fun offAbsentAndInvalidLiveSetNoLiveRegion() {
        assertEquals(JsonObject(emptyMap()), derived(buildJsonObject { put("live", "off") }))
        assertEquals(JsonObject(emptyMap()), derived(JsonObject(emptyMap())))
        assertEquals(JsonObject(emptyMap()), derived(buildJsonObject { put("live", "loud") }))
    }

    @Test
    fun hiddenTrueHidesAndFalseDoesNot() {
        assertEquals(
            buildJsonObject { put("hidden", true) },
            derived(buildJsonObject { put("hidden", true) }),
        )
        assertEquals(JsonObject(emptyMap()), derived(buildJsonObject { put("hidden", false) }))
    }

    @Test
    fun hiddenReadsByTheDynamicBooleanTable() {
        assertEquals(
            buildJsonObject { put("hidden", true) },
            derived(buildJsonObject { put("hidden", "true") }),
        )
        assertEquals(JsonObject(emptyMap()), derived(buildJsonObject { put("hidden", "hello") }))
        assertEquals(
            JsonObject(emptyMap()),
            derived(buildJsonObject { putJsonObject("hidden") {} }),
        )
    }

    @Test
    fun boundHiddenFollowsTheDataModel() {
        val bound = buildJsonObject { putJsonObject("hidden") { put("@path", "/isHidden") } }
        state.dataModel["/isHidden"] = JsonPrimitive(true)
        assertEquals(buildJsonObject { put("hidden", true) }, derived(bound))
        state.dataModel["/isHidden"] = JsonPrimitive(false)
        assertEquals(JsonObject(emptyMap()), derived(bound))
    }

    @Test
    fun labelAndDescriptionAreUnchanged() {
        val all = buildJsonObject {
            put("label", "Mute")
            put("description", "Silences notifications")
            put("live", "polite")
        }
        assertEquals(all, derived(all))
    }

    /**
     * #1179: the `ContentDescription` and `StateDescription` the modifier sets for [accessibility].
     */
    private fun spoken(accessibility: JsonObject): Pair<String?, String?> {
        val modifier =
            composedModifier(
                scope,
                ComponentNode(
                    "n",
                    "Text",
                    buildJsonObject { put("@accessibility", accessibility) },
                ),
            )
        var content: String? = null
        var stateText: String? = null
        modifier.foldIn(Unit) { _, element ->
            if (element is SemanticsModifier) {
                val config = element.semanticsConfiguration
                config.getOrNull(SemanticsProperties.ContentDescription)?.let {
                    content = it.single()
                }
                config.getOrNull(SemanticsProperties.StateDescription)?.let { stateText = it }
            }
        }
        return content to stateText
    }

    @Test
    fun aDescriptionWithALabelIsJoinedToTheLabelAndIsNoState() {
        val (content, state) =
            spoken(
                buildJsonObject {
                    put("label", "Mute")
                    put("description", "Silences the call")
                }
            )
        assertEquals("Mute, Silences the call", content)
        assertNull(state)
    }

    @Test
    fun aDescriptionWithoutALabelStaysTheStateDescription() {
        val (content, state) = spoken(buildJsonObject { put("description", "Silences the call") })
        assertNull(content)
        assertEquals("Silences the call", state)
    }

    @Test
    fun aBoundDescriptionFollowsTheDataModelInTheJoinedText() {
        val bound = buildJsonObject {
            put("label", "Mute")
            putJsonObject("description") { put("@path", "/hint") }
        }
        state.dataModel["/hint"] = JsonPrimitive("Silences the call")
        assertEquals("Mute, Silences the call" to null, spoken(bound))
        state.dataModel["/hint"] = JsonPrimitive("Silences everything")
        assertEquals("Mute, Silences everything" to null, spoken(bound))
    }

    @Test
    fun anEmptyLabelOrDescriptionCountsAsAbsent() {
        assertEquals(
            null to "Silences the call",
            spoken(
                buildJsonObject {
                    put("label", "")
                    put("description", "Silences the call")
                }
            ),
        )
        assertEquals(
            "Mute" to null,
            spoken(
                buildJsonObject {
                    put("label", "Mute")
                    put("description", "")
                }
            ),
        )
    }

    @Test
    fun theFoldReportsADescriptionWithoutALabel() {
        val alone = buildJsonObject { put("description", "Silences the call") }
        assertEquals(alone, derived(alone))
    }
}
