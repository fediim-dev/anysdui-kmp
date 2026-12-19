package dev.fediim.anysdui.compose.foundation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * #577: a basic input stores edits only when its `value` is bound to a path. A literal or missing
 * value is shown and takes no input, so nothing is typed into a field that stores nothing.
 */
class InputReadOnlyTest {

    private fun ImageComposeScene.nodes(): List<SemanticsNode> = semanticsOwners.flatMap {
        it.getAllSemanticsNodes(mergingEnabled = false)
    }

    private fun SemanticsNode.editable(): String? =
        config.getOrNull(SemanticsProperties.EditableText)?.text

    private fun SemanticsNode.type(text: String) {
        config.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(text))
    }

    @Test
    fun aLiteralOrMissingValueIsShownAndTakesNoInput() {
        val host = SurfaceHost()
        host.apply(
            CreateSurface(
                "s",
                dataModel =
                    buildJsonObject {
                        putJsonObject("form") {
                            put("name", "Grace")
                            put("agree", false)
                        }
                    },
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "Column")
                            put(
                                "children",
                                buildJsonArray {
                                    listOf("literal", "missing", "bound", "literalBox", "boundBox")
                                        .forEach { add(JsonPrimitive(it)) }
                                },
                            )
                        },
                        buildJsonObject {
                            put("id", "literal")
                            put("component", "TextField")
                            put("label", "Literal")
                            put("value", "Ada")
                        },
                        buildJsonObject {
                            put("id", "missing")
                            put("component", "TextField")
                            put("label", "Missing")
                        },
                        buildJsonObject {
                            put("id", "bound")
                            put("component", "TextField")
                            put("label", "Bound")
                            putJsonObject("value") { put("@path", "/form/name") }
                        },
                        buildJsonObject {
                            put("id", "literalBox")
                            put("component", "CheckBox")
                            put("label", "Literal box")
                            put("value", true)
                        },
                        buildJsonObject {
                            put("id", "boundBox")
                            put("component", "CheckBox")
                            put("label", "Bound box")
                            putJsonObject("value") { put("@path", "/form/agree") }
                        },
                    ),
            )
        )
        assertEquals(emptyList(), host.emittedErrors.toList())
        val state = assertNotNull(host.surfaces["s"])
        val before = state.dataModel.root

        val scene =
            ImageComposeScene(400, 600, Density(1f), Dispatchers.Unconfined) {
                MaterialTheme {
                    SduiSurface(host = host, surfaceId = "s", renderer = ComposeFoundationRenderer)
                }
            }
        try {
            scene.render(0)
            fun fields() = scene.nodes().filter { it.editable() != null }
            assertEquals(listOf("Ada", "", "Grace"), fields().map { it.editable() })

            // Typing into the literal and the missing field changes neither the screen nor the data
            // model.
            fields()[0].type("typed")
            fields()[1].type("typed")
            scene.render(16_000_000)
            assertEquals(listOf("Ada", "", "Grace"), fields().map { it.editable() })
            assertEquals(before, state.dataModel.root)

            // The bound field is the control: the same action stores the text at its path.
            fields()[2].type("Hopper")
            scene.render(32_000_000)
            assertEquals(listOf("Ada", "", "Hopper"), fields().map { it.editable() })
            assertEquals(JsonPrimitive("Hopper"), state.dataModel["/form/name"])

            val boxes =
                scene.nodes().filter {
                    it.config.getOrNull(SemanticsProperties.ToggleableState) != null
                }
            assertEquals(
                listOf(ToggleableState.On, ToggleableState.Off),
                boxes.map { it.config[SemanticsProperties.ToggleableState] },
            )
            assertTrue(
                SemanticsProperties.Disabled in boxes[0].config,
                "the literal box is disabled",
            )
            assertTrue(SemanticsProperties.Disabled !in boxes[1].config, "the bound box is enabled")
            assertNotNull(boxes[1].config.getOrNull(SemanticsActions.OnClick)?.action).invoke()
            scene.render(48_000_000)
            assertEquals(JsonPrimitive(true), state.dataModel["/form/agree"])
        } finally {
            scene.close()
            host.coroutineScope.cancel()
        }
    }

    // #613: the same rule for the inputs #577 left without a test.

    private fun withSurface(
        dataModel: JsonObject,
        components: List<JsonObject>,
        block: (ImageComposeScene, SurfaceHost) -> Unit,
    ) {
        val host = SurfaceHost()
        host.apply(CreateSurface("s", dataModel = dataModel, components = components))
        assertEquals(emptyList(), host.emittedErrors.toList())
        val scene =
            ImageComposeScene(400, 900, Density(1f), Dispatchers.Unconfined) {
                MaterialTheme {
                    SduiSurface(host = host, surfaceId = "s", renderer = ComposeFoundationRenderer)
                }
            }
        try {
            scene.render(0)
            block(scene, host)
        } finally {
            scene.close()
            host.coroutineScope.cancel()
        }
    }

    private fun column(vararg ids: String) = buildJsonObject {
        put("id", "root")
        put("component", "Column")
        put("children", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
    }

    private fun SemanticsNode.disabled() = SemanticsProperties.Disabled in config

    private fun SemanticsNode.texts(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    /** #1583 L9: an edit to a bound input creates a path the data model lacks (spec :994). */
    @Test
    fun aBoundEditCreatesAMissingPath() {
        withSurface(
            buildJsonObject {},
            listOf(
                column("name"),
                buildJsonObject {
                    put("id", "name")
                    put("component", "TextField")
                    put("label", "Name")
                    putJsonObject("value") { put("@path", "/form/name") }
                },
            ),
        ) { scene, host ->
            scene.nodes().first { it.editable() != null }.type("Ada")
            scene.render(16_000_000)
            assertEquals(JsonPrimitive("Ada"), host.surfaces.getValue("s").dataModel["/form/name"])
        }
    }

    @Test
    fun aSliderWithALiteralValueIsDisabled() {
        val data = buildJsonObject { put("vol", 2) }
        withSurface(
            data,
            listOf(
                column("literal", "bound"),
                buildJsonObject {
                    put("id", "literal")
                    put("component", "Slider")
                    put("value", 3)
                    put("max", 10)
                },
                buildJsonObject {
                    put("id", "bound")
                    put("component", "Slider")
                    put("max", 10)
                    putJsonObject("value") { put("@path", "/vol") }
                },
            ),
        ) { scene, host ->
            val state = assertNotNull(host.surfaces["s"])
            fun sliders() =
                scene.nodes().filter {
                    it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) != null
                }
            assertEquals(
                listOf(3f, 2f),
                sliders().map { it.config[SemanticsProperties.ProgressBarRangeInfo].current },
            )
            assertEquals(
                listOf(true, false),
                sliders().map { it.disabled() },
                "only the literal slider is disabled",
            )

            sliders()[0].config.getOrNull(SemanticsActions.SetProgress)?.action?.invoke(7f)
            scene.render(16_000_000)
            assertEquals(data, state.dataModel.root)

            // The bound slider is the control: the same action stores the number at its path.
            assertNotNull(sliders()[1].config.getOrNull(SemanticsActions.SetProgress)?.action)
                .invoke(7f)
            scene.render(32_000_000)
            assertEquals(7f, (state.dataModel["/vol"] as JsonPrimitive).content.toFloat())
        }
    }

    private fun picker(id: String, build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) =
        buildJsonObject {
            put("id", id)
            put("component", "ChoicePicker")
            put(
                "options",
                buildJsonArray {
                    for ((label, stored) in listOf("Alpha" to "a", "Beta" to "b")) add(
                        buildJsonObject {
                            put("label", label)
                            put("value", stored)
                        }
                    )
                },
            )
            build()
        }

    private fun literalSelection() = buildJsonArray { add(JsonPrimitive("a")) }

    @Test
    fun aChoicePickerWithALiteralValueIsDisabledInEveryShapeAndItsFilterStillWorks() {
        val shapes: List<kotlinx.serialization.json.JsonObjectBuilder.() -> Unit> =
            listOf(
                {
                    put("displayStyle", "chips")
                    put("variant", "multipleSelection")
                },
                {
                    put("displayStyle", "checkbox")
                    put("variant", "multipleSelection")
                },
                {
                    put("displayStyle", "checkbox")
                    put("variant", "mutuallyExclusive")
                },
            )
        for ((index, shape) in shapes.withIndex()) {
            val data = buildJsonObject { put("sel", buildJsonArray {}) }
            withSurface(
                data,
                listOf(
                    column("p"),
                    picker("p") {
                        put("value", literalSelection())
                        put("filterable", true)
                        shape()
                    },
                ),
            ) { scene, host ->
                val state = assertNotNull(host.surfaces["s"])
                fun options() =
                    scene.nodes().filter {
                        it.config.getOrNull(SemanticsProperties.Selected) != null ||
                            it.config.getOrNull(SemanticsProperties.ToggleableState) != null
                    }
                assertEquals(2, options().size, "shape $index draws both options")
                assertTrue(
                    options().all { it.disabled() },
                    "shape $index: every option is disabled",
                )
                options().forEach {
                    it.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
                }
                scene.render(16_000_000)
                assertEquals(data, state.dataModel.root)

                // The filter field is local state, so it still takes text and narrows the list.
                val filter = scene.nodes().single { it.editable() != null }
                filter.type("Be")
                scene.render(32_000_000)
                assertEquals("Be", scene.nodes().single { it.editable() != null }.editable())
                assertEquals(1, options().size, "shape $index: the filter narrows the options")
            }
        }
    }

    @Test
    fun aChoicePickerBoundToAPathStoresAClick() {
        withSurface(
            buildJsonObject { put("sel", buildJsonArray {}) },
            listOf(
                column("p"),
                picker("p") {
                    putJsonObject("value") { put("@path", "/sel") }
                    put("variant", "multipleSelection")
                },
            ),
        ) { scene, host ->
            val state = assertNotNull(host.surfaces["s"])
            val options =
                scene.nodes().filter {
                    it.config.getOrNull(SemanticsProperties.ToggleableState) != null
                }
            assertEquals(2, options.size)
            assertTrue(options.none { it.disabled() })
            assertNotNull(options[0].config.getOrNull(SemanticsActions.OnClick)?.action).invoke()
            scene.render(16_000_000)
            assertEquals(literalSelection(), state.dataModel["/sel"])
        }
    }

    @Test
    fun aDateTimeInputWithALiteralValueHasNoPickerButton() {
        fun pickButtons(scene: ImageComposeScene) =
            scene.nodes().filter {
                "Pick" in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            }
        withSurface(
            buildJsonObject { put("day", "2026-01-02") },
            listOf(
                column("d"),
                buildJsonObject {
                    put("id", "d")
                    put("component", "DateTimeInput")
                    put("enableDate", true)
                    put("value", "2026-03-04")
                },
            ),
        ) { scene, _ ->
            assertEquals(
                listOf("2026-03-04"),
                scene.nodes().mapNotNull { it.editable() },
                "the value is shown in a field",
            )
            assertEquals(emptyList(), pickButtons(scene))
        }
        // Bound to a path, the same input has the button.
        withSurface(
            buildJsonObject { put("day", "2026-01-02") },
            listOf(
                column("d"),
                buildJsonObject {
                    put("id", "d")
                    put("component", "DateTimeInput")
                    put("enableDate", true)
                    putJsonObject("value") { put("@path", "/day") }
                },
            ),
        ) { scene, _ ->
            assertEquals(1, pickButtons(scene).size)
        }
    }

    @Test
    fun aFunctionCallValueIsShownAndTakesNoInput() {
        val data = buildJsonObject { put("agree", false) }
        withSurface(
            data,
            listOf(
                column("box"),
                buildJsonObject {
                    put("id", "box")
                    put("component", "CheckBox")
                    put("label", "Call")
                    putJsonObject("value") {
                        put("@call", "not")
                        putJsonObject("args") { put("value", false) }
                    }
                },
            ),
        ) { scene, host ->
            val box =
                scene.nodes().single {
                    it.config.getOrNull(SemanticsProperties.ToggleableState) != null
                }
            // On is the call's result: left unevaluated it would read as unchecked.
            assertEquals(ToggleableState.On, box.config[SemanticsProperties.ToggleableState])
            assertTrue(box.disabled(), "a function-call value is read-only")
            box.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
            scene.render(16_000_000)
            assertEquals(data, assertNotNull(host.surfaces["s"]).dataModel.root)
        }
    }

    // docs/guides/catalog/annotate-components.md: an input bound to `@index` shows the data-model
    // member at that path, not the row index.
    @Test
    fun anInputBoundToIndexShowsTheDataMemberNotTheRowIndex() {
        val data = buildJsonObject {
            put(
                "items",
                buildJsonArray {
                    add(buildJsonObject { put("n", "a") })
                    add(
                        buildJsonObject {
                            put("n", "b")
                            put("@index", "member")
                        }
                    )
                },
            )
        }
        withSurface(
            data,
            listOf(
                column("list"),
                buildJsonObject {
                    put("id", "list")
                    put("component", "List")
                    putJsonObject("children") {
                        put("componentId", "row")
                        put("path", "/items")
                    }
                },
                buildJsonObject {
                    put("id", "row")
                    put("component", "Column")
                    put(
                        "children",
                        buildJsonArray {
                            add(JsonPrimitive("idx"))
                            add(JsonPrimitive("fld"))
                        },
                    )
                },
                buildJsonObject {
                    put("id", "idx")
                    put("component", "Text")
                    putJsonObject("text") { put("@path", "@index") }
                },
                buildJsonObject {
                    put("id", "fld")
                    put("component", "TextField")
                    put("label", "F")
                    putJsonObject("value") { put("@path", "@index") }
                },
            ),
        ) { scene, host ->
            val state = assertNotNull(host.surfaces["s"])
            fun fields() = scene.nodes().filter { it.editable() != null }
            assertEquals(
                listOf("0", "1"),
                scene.nodes().flatMap { it.texts() }.filter { it == "0" || it == "1" },
                "Text shows the row index",
            )
            assertEquals(
                listOf("", "member"),
                fields().map { it.editable() },
                "the field shows the row item's member named @index",
            )

            fields()[0].type("typed")
            scene.render(16_000_000)
            assertEquals(
                listOf("typed", "member"),
                fields().map { it.editable() },
                "typed text stays on screen",
            )
            assertEquals(data, state.dataModel.root)
        }
    }
}
