package dev.fediim.anysdui.compose.foundation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.MotionComponentSpec
import dev.fediim.anysdui.validation.MotionDurationToken
import dev.fediim.anysdui.validation.MotionEnterExit
import dev.fediim.anysdui.validation.MotionPreset
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeMotion
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.ValidationMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #806: the foundation `Tabs` and `ChoicePicker` read at most 200 entries of the array a placement
 * gives them, on every pass, and say so once when they leave entries out.
 */
class ArrayReadBoundTest {

    /** The most entries of `tabs` or `options` that are drawn. */
    private val BOUND = 200

    private val PLACEMENTS = 10

    /** Counts the entries read from it. */
    private class CountingList(private val entries: List<JsonElement>) :
        AbstractList<JsonElement>() {
        var reads = 0
        override val size: Int
            get() = entries.size

        override fun get(index: Int): JsonElement {
            reads++
            return entries[index]
        }
    }

    private fun tab(index: Int, title: JsonElement = JsonPrimitive("tab-$index")) =
        buildJsonObject {
            put("title", title)
            put("child", "leaf")
        }

    private fun option(index: Int) = buildJsonObject {
        put("label", "opt-$index")
        put("value", "v$index")
    }

    private fun node(id: String, component: String, vararg props: Pair<String, JsonElement>) =
        buildJsonObject {
            put("id", id)
            put("component", component)
            props.forEach { (key, value) -> put(key, value) }
        }

    private val sel = buildJsonObject { put("@path", "/sel") }

    private fun tabsNode(entries: List<JsonElement>) =
        node("tabs", "Tabs", "tabs" to JsonArray(entries))

    private fun pickerNode(entries: List<JsonElement>) =
        node("pick", "ChoicePicker", "options" to JsonArray(entries), "value" to sel)

    private fun leaf() = node("leaf", "BasicText", "text" to JsonPrimitive("leaf"))

    private fun ids(vararg ids: Pair<String, Int>) = buildJsonArray {
        for ((id, count) in ids) repeat(count) { add(JsonPrimitive(id)) }
    }

    /**
     * A theme that declares an enter and an exit for the two components, so a Column of them plays
     * the keyed child list instead of the plain loop.
     */
    private val motionTheme =
        ThemeSpec(
            mode = ThemeMode.LIGHT,
            motion =
                ThemeMotion(
                    durations = mapOf("d" to MotionDurationToken(millis = 300)),
                    components =
                        listOf("Tabs", "ChoicePicker").associateWith {
                            val fade =
                                MotionEnterExit(
                                    listOf(MotionPreset.Fade),
                                    MotionTransition(duration = "d", easing = "linear"),
                                )
                            MotionComponentSpec(enter = fade, exit = fade)
                        },
                ),
        )

    private fun surface(components: List<JsonObject>, theme: ThemeSpec? = null): SurfaceHost {
        val host = SurfaceHost(hostTheme = theme)
        host.apply(
            CreateSurface(
                "s",
                components = components,
                dataModel = buildJsonObject { put("sel", "first") },
            )
        )
        assertEquals(emptyList(), host.emittedErrors.toList())
        return host
    }

    private fun scene(host: SurfaceHost) =
        ImageComposeScene(400, 600, Density(1f), Dispatchers.Unconfined) {
            MaterialTheme {
                SduiSurface(host = host, surfaceId = "s", renderer = ComposeFoundationRenderer)
            }
        }

    private fun ImageComposeScene.texts(): List<String> =
        semanticsOwners
            .flatMap { it.getAllSemanticsNodes(mergingEnabled = false) }
            .flatMap { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            }

    /** The diagnostics reported while [block] runs. */
    private fun diagnosticsOf(block: () -> Unit): List<String> {
        val diagnostics = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { synchronized(diagnostics) { diagnostics += it } }
        try {
            block()
        } finally {
            SduiDiagnostics.handler = original
        }
        return synchronized(diagnostics) { diagnostics.toList() }
    }

    @Test
    fun aThousandEntriesAreReadNoMoreThanTheBoundByEachPlacementOnEveryPass() =
        readsAreBounded("Box", null)

    @Test
    fun aThousandEntriesAreReadNoMoreThanTheBoundUnderEnterAndExitToo() =
        readsAreBounded("Column", motionTheme)

    private fun readsAreBounded(root: String, theme: ThemeSpec?) {
        val tabs =
            CountingList(List(1_000) { tab(it, if (it == 0) sel else JsonPrimitive("t$it")) })
        val options = CountingList(List(1_000) { option(it) })
        val host =
            surface(
                listOf(
                    node(
                        "root",
                        root,
                        "content" to ids("tabs" to PLACEMENTS, "pick" to PLACEMENTS),
                    ),
                    tabsNode(tabs),
                    pickerNode(options),
                    leaf(),
                ),
                theme,
            )
        // The scene composes the surface when it is made.
        tabs.reads = 0
        options.reads = 0
        val scene = scene(host)
        try {
            val first = tabs.reads to options.reads
            host.apply(UpdateDataModel("s", "/sel", JsonPrimitive("second")))
            tabs.reads = 0
            options.reads = 0
            scene.render(16_000_000)
            scene.render(2_000_000_000)
            val second = tabs.reads to options.reads

            assertTrue("second" in scene.texts(), "the write reached tab 0 and the picker")
            val bound = PLACEMENTS * (BOUND + 1)
            assertTrue(
                listOf(first.first, first.second, second.first, second.second).all { it <= bound },
                "reads (Tabs, ChoicePicker) of $PLACEMENTS placements: first pass $first, " +
                    "after a write $second; at most $bound each",
            )
        } finally {
            scene.close()
        }
    }

    private fun drawn(
        component: String,
        entries: Int,
        prefix: String,
        root: String = "Box",
        theme: ThemeSpec? = null,
    ): Pair<Int, List<String>> {
        val list =
            when (component) {
                "Tabs" -> List(entries) { tab(it) }
                else -> List(entries) { option(it) }
            }
        val host =
            surface(
                listOf(
                    node(
                        "root",
                        root,
                        "content" to ids((if (component == "Tabs") "tabs" else "pick") to 1),
                    ),
                    tabsNode(list),
                    pickerNode(list),
                    leaf(),
                ),
                theme,
            )
        lateinit var scene: ImageComposeScene
        // The scene composes the surface when it is made.
        val diagnostics = diagnosticsOf {
            scene = scene(host)
            scene.render(0)
            scene.render(16_000_000)
        }
        try {
            return scene.texts().count { it.startsWith(prefix) } to diagnostics
        } finally {
            scene.close()
        }
    }

    @Test fun exactlyTheBoundOfEntriesAreAllDrawnWithoutADiagnostic() = exactlyTheBound("Box", null)

    @Test
    fun exactlyTheBoundOfEntriesAreAllDrawnUnderEnterAndExitToo() =
        exactlyTheBound("Column", motionTheme)

    private fun exactlyTheBound(root: String, theme: ThemeSpec?) {
        val (tabs, tabsDiagnostics) = drawn("Tabs", BOUND, "tab-", root, theme)
        assertEquals(BOUND, tabs)
        assertEquals(emptyList(), tabsDiagnostics)
        val (options, optionsDiagnostics) = drawn("ChoicePicker", BOUND, "opt-", root, theme)
        assertEquals(BOUND, options)
        assertEquals(emptyList(), optionsDiagnostics)
    }

    @Test fun oneEntryPastTheBoundIsLeftOutWithOneDiagnostic() = oneEntryPastTheBound("Box", null)

    @Test
    fun oneEntryPastTheBoundIsLeftOutWithOneDiagnosticUnderEnterAndExitToo() =
        oneEntryPastTheBound("Column", motionTheme)

    private fun oneEntryPastTheBound(root: String, theme: ThemeSpec?) {
        val (tabs, tabsDiagnostics) = drawn("Tabs", BOUND + 1, "tab-", root, theme)
        assertEquals(BOUND, tabs)
        assertEquals(1, tabsDiagnostics.count { "Tabs draws the first" in it }, "$tabsDiagnostics")
        val (options, optionsDiagnostics) = drawn("ChoicePicker", BOUND + 1, "opt-", root, theme)
        assertEquals(BOUND, options)
        assertEquals(
            1,
            optionsDiagnostics.count { "ChoicePicker draws the first" in it },
            "$optionsDiagnostics",
        )
    }

    // Gradle runs this module's tests from its directory; an IDE may run them from the root.
    private fun catalog(name: String): String =
        listOf(File("../contract/catalogs/$name"), File("contract/catalogs/$name"))
            .first { it.exists() }
            .readText()

    /** L8: the bound is at the read, so a STRICT host with the validator refuses nothing. */
    @Test
    fun aStrictHostAcceptsAThousandTabsAndOptions() {
        val host =
            SurfaceHost(
                listOf(
                    CatalogRegistration(
                        ComposeFoundationRenderer,
                        CatalogValidator.fromJsonString(catalog("compose-foundation-catalog.json")),
                    )
                ),
                validationMode = ValidationMode.STRICT,
            )
        host.apply(
            CreateSurface(
                "s",
                ComposeFoundationRenderer.catalogId,
                components =
                    listOf(
                        node("root", "Box", "content" to ids("tabs" to 1, "pick" to 1)),
                        tabsNode(List(1_000) { tab(it) }),
                        pickerNode(List(1_000) { option(it) }),
                        leaf(),
                    ),
            )
        )

        assertEquals(emptyList(), host.emittedErrors.toList())
        assertNotNull(host.getSurface("s"))
    }
}
