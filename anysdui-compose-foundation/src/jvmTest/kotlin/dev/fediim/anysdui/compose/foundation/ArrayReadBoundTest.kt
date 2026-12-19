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
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
 * #806: the basic `Tabs` reads at most 200 entries of its array on every pass and says so once; the
 * basic `ChoicePicker` already did. A container reads at most the entries it can place from a slot,
 * and walks at most 65,536 values of a subtree.
 */
class ArrayReadBoundTest {

    /** The most `tabs` drawn, and the most `options`. */
    private val bound = 200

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

    /** Counts the entries stepped over by walks of it. */
    private class CountingMap(private val content: Map<String, JsonElement>) :
        AbstractMap<String, JsonElement>() {
        var steps = 0
        override val entries: Set<Map.Entry<String, JsonElement>>
            get() =
                object : AbstractSet<Map.Entry<String, JsonElement>>() {
                    override val size: Int
                        get() = content.size

                    override fun iterator(): Iterator<Map.Entry<String, JsonElement>> {
                        val inner = content.entries.iterator()
                        return object : Iterator<Map.Entry<String, JsonElement>> {
                            override fun hasNext() = inner.hasNext()

                            override fun next(): Map.Entry<String, JsonElement> {
                                steps++
                                return inner.next()
                            }
                        }
                    }
                }
    }

    private val sel = buildJsonObject { put("@path", "/sel") }

    private fun node(id: String, component: String, vararg props: Pair<String, JsonElement>) =
        buildJsonObject {
            put("id", id)
            put("component", component)
            props.forEach { (key, value) -> put(key, value) }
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

    private fun ids(vararg ids: Pair<String, Int>) = buildJsonArray {
        for ((id, count) in ids) repeat(count) { add(JsonPrimitive(id)) }
    }

    private fun startColumn(children: JsonElement) =
        node("root", "Column", "align" to JsonPrimitive("start"), "children" to children)

    private fun leaf() = node("leaf", "Text", "text" to JsonPrimitive("leaf"))

    private fun surface(components: List<JsonObject>): SurfaceHost {
        val host = SurfaceHost()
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
    fun aThousandEntriesAreReadNoMoreThanTheBoundByEachPlacementOnEveryPass() {
        val tabs =
            CountingList(List(1_000) { tab(it, if (it == 0) sel else JsonPrimitive("t$it")) })
        val options = CountingList(List(1_000) { option(it) })
        val host =
            surface(
                listOf(
                    startColumn(ids("tabs" to PLACEMENTS, "pick" to PLACEMENTS)),
                    node("tabs", "Tabs", "tabs" to JsonArray(tabs)),
                    node("pick", "ChoicePicker", "options" to JsonArray(options), "value" to sel),
                    leaf(),
                )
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

            assertTrue("second" in scene.texts(), "the write reached tab 0 or the picker")
            // Tabs is what #806 bounds; the picker is a pin, since it has always drawn 200.
            val tabsBound = PLACEMENTS * (bound + 1)
            val pickerBound = PLACEMENTS * bound
            assertTrue(
                first.first <= tabsBound &&
                    second.first <= tabsBound &&
                    first.second <= pickerBound &&
                    second.second <= pickerBound,
                "reads (Tabs, ChoicePicker) of $PLACEMENTS placements: first pass $first, " +
                    "after a write $second; at most $tabsBound and $pickerBound",
            )
        } finally {
            scene.close()
        }
    }

    private fun drawn(component: String, entries: Int, prefix: String): Pair<Int, List<String>> {
        val tabs = node("tabs", "Tabs", "tabs" to JsonArray(List(entries) { tab(it) }))
        val picker =
            node(
                "pick",
                "ChoicePicker",
                "options" to JsonArray(List(entries) { option(it) }),
                "value" to sel,
            )
        val host =
            surface(
                listOf(
                    startColumn(ids((if (component == "Tabs") "tabs" else "pick") to 1)),
                    tabs,
                    picker,
                    leaf(),
                )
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

    @Test
    fun exactlyTheBoundOfEntriesAreAllDrawnWithoutADiagnostic() {
        val (tabs, tabsDiagnostics) = drawn("Tabs", bound, "tab-")
        assertEquals(bound, tabs)
        assertEquals(emptyList(), tabsDiagnostics)
        val (options, optionsDiagnostics) = drawn("ChoicePicker", bound, "opt-")
        assertEquals(bound, options)
        assertEquals(emptyList(), optionsDiagnostics)
    }

    @Test
    fun oneEntryPastTheBoundIsLeftOutWithOneDiagnostic() {
        val (tabs, tabsDiagnostics) = drawn("Tabs", bound + 1, "tab-")
        assertEquals(bound, tabs)
        assertEquals(1, tabsDiagnostics.count { "Tabs draws the first" in it }, "$tabsDiagnostics")
        val (options, optionsDiagnostics) = drawn("ChoicePicker", bound + 1, "opt-")
        assertEquals(bound, options)
        assertEquals(
            1,
            optionsDiagnostics.count { "ChoicePicker draws the first" in it },
            "$optionsDiagnostics",
        )
    }

    /**
     * A stretching root with 85,000 entries that are no ids: its slot is read for the stretch
     * request and for the placements, each up to the entries that can be placed.
     */
    @Test
    fun aStretchingRootWithJunkChildrenReadsTheSlotOnlyToTheBudget() {
        val junk = CountingList(List(85_000) { JsonObject(emptyMap()) })
        val host = surface(listOf(node("root", "Column", "children" to JsonArray(junk))))
        // The scene composes the surface when it is made.
        junk.reads = 0
        val scene = scene(host)
        try {
            val max = 5_000
            assertTrue(
                junk.reads <= 2 * (max + 1),
                "the stretch walk, the slot ids and the placements read ${junk.reads} entries",
            )
        } finally {
            scene.close()
        }
    }

    private val noComponents: (String) -> Boolean = { false }

    /** The depth walk visits at most 65,536 values, and counts a subtree past them as deep. */
    @Test
    fun theDepthWalkStopsAtItsBudgetAndCountsTheSubtreeAsDeep() {
        val wide = CountingMap((0 until 100_000).associate { "k$it" to JsonPrimitive("x") })
        val wideDeep = hasDeepSubtree("root", 8, noComponents) { listOf(JsonObject(wide)) }
        assertTrue(
            wideDeep && wide.steps <= 65_536,
            "one property object: $wideDeep, ${wide.steps}",
        )

        val arrays = List(100) { CountingList(List(1_000) { JsonPrimitive("x") }) }
        val nested = JsonObject(arrays.withIndex().associate { (i, a) -> "a$i" to JsonArray(a) })
        val nestedDeep = hasDeepSubtree("root", 8, noComponents) { listOf(nested) }
        val reads = arrays.sumOf { it.reads }
        assertTrue(nestedDeep && reads <= 65_536, "100 arrays: $nestedDeep, $reads entries read")
    }

    /**
     * Empty property objects, such as about 8,000 empty theme variants of one component type, each
     * cost a visit, so a hub of 30,000 children cannot multiply them uncharged.
     */
    @Test
    fun emptyPropertyObjectsAreChargedToTheDepthWalk() {
        val children = List(30_000) { "c$it" }
        val hub = JsonObject(mapOf("children" to JsonArray(children.map { JsonPrimitive(it) })))
        val emptyVariants = List(8_000) { JsonObject(emptyMap()) }
        var sourcesIterated = 0L
        val deep =
            hasDeepSubtree("root", 8, { it.startsWith("c") }) { id ->
                val sources =
                    if (id == "root") listOf(hub)
                    else listOf(JsonObject(emptyMap())) + emptyVariants
                sourcesIterated += sources.size
                sources
            }
        assertTrue(
            deep && sourcesIterated <= 65_536 + 8_001,
            "empty sources: $deep, $sourcesIterated property objects handed to the walk",
        )
    }

    /** An honest subtree of 200 components is nowhere near the budget. */
    @Test
    fun theDepthAnswerForAHonestTreeIsUnchanged() {
        fun tree(levels: Int): Map<String, JsonObject> =
            (0 until levels * 20).associate { i ->
                "c$i" to
                    buildJsonObject {
                        put("id", "c$i")
                        put("component", "Column")
                        val next = (i / 20 + 1) * 20
                        if (next < levels * 20)
                            put(
                                "children",
                                buildJsonArray {
                                    (next until next + 20).forEach { add(JsonPrimitive("c$it")) }
                                },
                            )
                    }
            }

        val nineBelow = tree(10)
        assertTrue(
            hasDeepSubtree("c0", 8, nineBelow::containsKey) { listOfNotNull(nineBelow[it]) },
            "nine levels below the root are deep",
        )
        val eightBelow = tree(9)
        assertFalse(
            hasDeepSubtree("c0", 8, eightBelow::containsKey) { listOfNotNull(eightBelow[it]) },
            "eight levels below the root are not",
        )
    }
}
