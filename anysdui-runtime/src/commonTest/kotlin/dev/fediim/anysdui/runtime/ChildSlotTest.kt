package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ComponentOverrideSpec
import dev.fediim.anysdui.validation.ComponentStyleSpec
import dev.fediim.anysdui.validation.EvalContext
import dev.fediim.anysdui.validation.ExpressionEvaluator
import dev.fediim.anysdui.validation.MAX_ECHOED_ID_LENGTH
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #339: `Child` slot validation and the render-time cycle guard in
 * `RenderScope.RenderChildren`; #375: its depth cap; #429: the render budget.
 */
class ChildSlotTest {

    private class UnitApplier : Applier<Unit> {
        override val current: Unit = Unit

        override fun down(node: Unit) {}

        override fun up() {}

        override fun insertTopDown(index: Int, instance: Unit) {}

        override fun insertBottomUp(index: Int, instance: Unit) {}

        override fun remove(index: Int, count: Int) {}

        override fun move(from: Int, to: Int, count: Int) {}

        override fun clear() {}

        override fun onEndChanges() {}
    }

    /**
     * [Invariant] Synchronous and coroutine-free, so it runs in commonTest on JVM, JS and WasmJs.
     */
    private fun composeOnce(block: @Composable () -> Unit) {
        val recomposer = Recomposer(Dispatchers.Unconfined)
        val composition = Composition(applier = UnitApplier(), parent = recomposer)
        try {
            composition.setContent(block)
        } finally {
            composition.dispose()
            recomposer.cancel()
        }
    }

    /**
     * Records each rendered id, renders the `child` and `children` slots through
     * [RenderScope.RenderChildren], and each `tabs[].child` through [RenderScope.RenderChild], as
     * the basic-catalog Tabs does.
     */
    private class SlotRenderer(val events: MutableList<String>) : CatalogRenderer {
        override val catalogId = "urn:test:slots"
        override val supportedComponentNames = setOf("Box")

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            events += node.id
            scope.RenderChildren(node, "child")
            scope.RenderChildren(node, "children")
            (node["tabs"] as? JsonArray)?.forEach { tab ->
                ((tab as? JsonObject)?.get("child") as? JsonPrimitive)?.content?.let {
                    scope.RenderChild(it)
                }
            }
        }
    }

    private fun box(id: String, child: String? = null, children: JsonElement? = null) =
        buildJsonObject {
            put("id", id)
            put("component", "Box")
            child?.let { put("child", it) }
            children?.let { put("children", it) }
        }

    /**
     * Creates the surface through [SurfaceHost], renders it from its root as `SduiSurface` does,
     * and returns the events.
     */
    private fun render(
        vararg components: JsonObject,
        dataModel: JsonObject? = null,
    ): Pair<List<String>, List<String>> {
        val host =
            SurfaceHost(validationMode = ValidationMode.LENIENT, limits = SurfaceHostLimits())
        host.apply(CreateSurface("s1", components = components.toList(), dataModel = dataModel))
        val state =
            assertNotNull(host.getSurface("s1"), "surface must be created: ${host.emittedErrors}")
        return render(state)
    }

    /**
     * A scope that records `error:<id>` for a node placeholder, and for an id that names no
     * component `missing:<id>`, or `error:<id>` when the render budget refused it.
     */
    private fun recordingScope(
        state: SurfaceState,
        events: MutableList<String>,
        renderer: CatalogRenderer = SlotRenderer(events),
    ) =
        RenderScope(
            state,
            renderer,
            errorComponent = { node, _ -> events += "error:${node.id}" },
            missingComponent = { id, message ->
                events += if ("Render budget" in message) "error:$id" else "missing:$id"
            },
        )

    /**
     * Renders [state] from its root as `SduiSurface` does and returns the rendered ids and the
     * diagnostics.
     */
    private fun render(state: SurfaceState): Pair<List<String>, List<String>> {
        val events = mutableListOf<String>()
        val diagnostics = mutableListOf<String>()
        val scope = recordingScope(state, events)
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
        try {
            composeOnce { RenderRoot(scope, state.components.getValue("root")) }
        } finally {
            SduiDiagnostics.handler = original
        }
        return events to diagnostics
    }

    @Test
    fun singleChildAndChildListRenderInOrder() {
        val (events, diagnostics) =
            render(
                box(
                    "root",
                    child = "a",
                    children =
                        buildJsonArray {
                            add(JsonPrimitive("b"))
                            add(JsonPrimitive("c"))
                        },
                ),
                box("a"),
                box("b"),
                box("c"),
            )
        assertEquals(listOf("root", "a", "b", "c"), events)
        assertTrue(diagnostics.none { "cycle" in it }, "no cycle expected: $diagnostics")
    }

    @Test
    fun twoNodeCycleThroughTheRootDrawsThePlaceholderAndReports() {
        val (events, diagnostics) = render(box("root", child = "b"), box("b", child = "root"))
        assertEquals(
            listOf("root", "b", "error:root"),
            events,
            "the root seed must stop the cycle at its first repeat",
        )
        assertTrue(
            diagnostics.any { "cycle" in it && "root → b → root" in it },
            "expected a cycle diagnostic: $diagnostics",
        )
    }

    @Test
    fun selfReferenceIsStopped() {
        val (events, _) = render(box("root", child = "a"), box("a", child = "a"))
        assertEquals(listOf("root", "a", "error:a"), events)
    }

    @Test
    fun cycleBelowTheRootInAChildListIsStopped() {
        val (events, diagnostics) =
            render(
                box("root", child = "a"),
                box("a", children = buildJsonArray { add(JsonPrimitive("b")) }),
                box("b", child = "a"),
            )
        assertEquals(listOf("root", "a", "b", "error:a"), events)
        assertTrue(diagnostics.any { "a → b → a" in it }, "expected the cycle path: $diagnostics")
    }

    @Test
    fun templateRowReferencingItsTemplateIsStoppedPerRow() {
        val (events, _) =
            render(
                box(
                    "root",
                    children =
                        buildJsonObject {
                            put("componentId", "row")
                            put("path", "/items")
                        },
                ),
                box("row", child = "row"),
                dataModel =
                    buildJsonObject {
                        put(
                            "items",
                            buildJsonArray {
                                add(JsonPrimitive(1))
                                add(JsonPrimitive(2))
                            },
                        )
                    },
            )
        assertEquals(listOf("root", "row", "error:row", "row", "error:row"), events)
    }

    @Test
    fun templateReferencingAnAncestorIsStopped() {
        val (events, _) =
            render(
                box(
                    "root",
                    children =
                        buildJsonObject {
                            put("componentId", "root")
                            put("path", "/items")
                        },
                ),
                dataModel =
                    buildJsonObject { put("items", buildJsonArray { add(JsonPrimitive(1)) }) },
            )
        assertEquals(listOf("root", "error:root"), events)
    }

    @Test
    fun tabsChildRenderedThroughRenderChildIsGuarded() {
        val tabs = buildJsonObject {
            put("id", "t")
            put("component", "Box")
            put(
                "tabs",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("title", "x")
                            put("child", "t")
                        }
                    )
                },
            )
        }
        val (events, diagnostics) = render(box("root", child = "t"), tabs)
        assertEquals(listOf("root", "t", "error:t"), events)
        assertTrue(diagnostics.any { "t → t" in it }, "expected the cycle path: $diagnostics")
    }

    @Test
    fun cycleDiagnosticBoundsEchoedIdsAndPathLength() {
        val ids = (0 until 10).map { "n$it".padEnd(200, 'x') }
        val chain = ids.mapIndexed { i, id -> box(id, child = ids[(i + 1) % ids.size]) }
        val (_, diagnostics) = render(box("root", child = ids[0]), *chain.toTypedArray())
        val report = diagnostics.single { "Reference cycle" in it }
        assertTrue(
            report.length < 1_000,
            "the report must stay bounded, got ${report.length} chars",
        )
        assertTrue("(+3)" in report, "11 path ids beyond the first 8 must be counted: $report")
    }

    // --- Depth cap ---

    private val limit = SurfaceHost.MAX_NESTING_DEPTH

    /**
     * Records, for each rendered node, the scope given as an argument and the one
     * [LocalRenderScope] provides.
     */
    private class ScopeRecorder(val seen: MutableList<Triple<String, RenderScope, RenderScope?>>) :
        CatalogRenderer {
        override val catalogId = "urn:test:slots"
        override val supportedComponentNames = setOf("Box")

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            seen += Triple(node.id, scope, LocalRenderScope.current)
            scope.RenderChildren(node, "child")
            scope.RenderChildren(node, "children")
            (node["tabs"] as? JsonArray)?.forEach { tab ->
                ((tab as? JsonObject)?.get("child") as? JsonPrimitive)?.content?.let {
                    scope.RenderChild(it)
                }
            }
        }
    }

    /**
     * #537: a component that reads its scope from the local gets its row's item scope, not the
     * surface's.
     */
    @Test
    fun aTemplateRowProvidesItsItemScopeAsTheLocalRenderScope() {
        val host =
            SurfaceHost(validationMode = ValidationMode.LENIENT, limits = SurfaceHostLimits())
        host.apply(
            CreateSurface(
                "s1",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "Box")
                            put("children", template("row", "/items"))
                            put(
                                "tabs",
                                buildJsonArray { add(buildJsonObject { put("child", "solo") }) },
                            )
                        },
                        box("row", child = "leaf"),
                        box("leaf"),
                        box("solo"),
                    ),
                dataModel =
                    buildJsonObject {
                        put(
                            "items",
                            buildJsonArray {
                                add(buildJsonObject { put("label", "First") })
                                add(buildJsonObject { put("label", "Second") })
                            },
                        )
                    },
            )
        )
        val state = assertNotNull(host.getSurface("s1"))
        val seen = mutableListOf<Triple<String, RenderScope, RenderScope?>>()
        val surfaceScope = recordingScope(state, mutableListOf(), ScopeRecorder(seen))
        // SduiSurface provides the surface scope; the rows must replace it with their own.
        composeOnce {
            CompositionLocalProvider(LocalRenderScope provides surfaceScope) {
                RenderRoot(surfaceScope, state.components.getValue("root"))
            }
        }

        assertEquals(listOf("root", "row", "leaf", "row", "leaf", "solo"), seen.map { it.first })
        for ((id, argument, local) in seen) assertTrue(
            argument === local,
            "$id: the local is not the scope passed to Render",
        )
        // #524: a placement outside a row has a scope of its own, at the surface scope's position
        // and on its budget.
        assertTrue(
            seen.first().second !== seen.last().second,
            "the root and a child outside a row each have a scope of their own",
        )
        for ((id, argument, _) in listOf(seen.first(), seen.last())) {
            assertTrue(
                argument.state === surfaceScope.state &&
                    argument.pathPrefix == null &&
                    argument.index == null &&
                    argument.budget === surfaceScope.budget &&
                    argument.renderer === surfaceScope.renderer &&
                    argument.resourceResolver === surfaceScope.resourceResolver &&
                    argument.actionInterceptors === surfaceScope.actionInterceptors &&
                    argument.unknownComponent === surfaceScope.unknownComponent &&
                    argument.errorComponent === surfaceScope.errorComponent &&
                    argument.missingComponent === surfaceScope.missingComponent &&
                    argument.loadingComponent === surfaceScope.loadingComponent,
                "$id, outside a row, is not rendered at the surface scope's position",
            )
        }
        val labelBinding = buildJsonObject { put("@path", "label") }
        val rows = seen.filter { it.first == "leaf" }.map { it.third!! }
        assertEquals(listOf(0, 1), rows.map { it.index })
        assertEquals(
            listOf(JsonPrimitive("First"), JsonPrimitive("Second")),
            rows.map { it.resolveValue(labelBinding) },
        )
    }

    /**
     * Renders [state] from its root with [ScopeRecorder] and returns, per rendered node, its id and
     * row scope.
     */
    private fun rowScopes(state: SurfaceState): List<Pair<String, RenderScope>> {
        val seen = mutableListOf<Triple<String, RenderScope, RenderScope?>>()
        val surfaceScope = recordingScope(state, mutableListOf(), ScopeRecorder(seen))
        composeOnce { RenderRoot(surfaceScope, state.components.getValue("root")) }
        return seen.map { it.first to it.second }
    }

    private fun labelled(label: String) = buildJsonObject { put("label", label) }

    /**
     * #509: a row nested in a row is scoped to its own item, not to the parent's prefix followed by
     * its own path.
     */
    @Test
    fun aNestedTemplateRowIsScopedToItsOwnItem() {
        val state =
            uncheckedSurface(
                listOf(
                    box("root", children = template("rowA", "/a")),
                    box("rowA", children = template("rowB", "b")),
                    box("rowB"),
                ),
                buildJsonObject {
                    put(
                        "a",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put(
                                        "b",
                                        buildJsonArray {
                                            add(labelled("0-0"))
                                            add(labelled("0-1"))
                                        },
                                    )
                                }
                            )
                            add(
                                buildJsonObject {
                                    put("b", buildJsonArray { add(labelled("1-0")) })
                                }
                            )
                        },
                    )
                },
            )
        val inner = rowScopes(state).filter { it.first == "rowB" }.map { it.second }

        assertEquals(listOf("/a/0/b/0", "/a/0/b/1", "/a/1/b/0"), inner.map { it.pathPrefix })
        assertEquals(listOf(0, 1, 0), inner.map { it.index })
        val label = buildJsonObject { put("@path", "label") }
        assertEquals(
            listOf("0-0", "0-1", "1-0").map(::JsonPrimitive),
            inner.map { it.resolveValue(label) },
        )

        assertTrue(inner[1].writeScoped("note", JsonPrimitive("kept")))
        assertEquals(JsonPrimitive("kept"), state.dataModel["/a/0/b/1/note"])
        assertNull(state.dataModel["/a/0/a"], "nothing may be written under a doubled prefix")
    }

    /**
     * #1722: inside a row, in a row of a row, a relative path is under that row's item and an
     * absolute path, `/global/...` included, is the data model's root; each is read and two-way
     * written where it reads.
     */
    @Test
    fun absoluteRelativeAndGlobalPathsInNestedRows() {
        val state =
            uncheckedSurface(
                listOf(
                    box("root", children = template("rowA", "/a")),
                    box("rowA", children = template("rowB", "b")),
                    box("rowB"),
                ),
                buildJsonObject {
                    put("x", "root-x")
                    put("global", buildJsonObject { put("x", "root-global-x") })
                    put(
                        "a",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("x", "a0-x")
                                    put(
                                        "b",
                                        buildJsonArray {
                                            add(buildJsonObject { put("x", "b00-x") })
                                        },
                                    )
                                }
                            )
                        },
                    )
                },
            )
        val scopes = rowScopes(state)
        val levels =
            listOf(
                scopes.first { it.first == "rowA" }.second to "/a/0",
                scopes.first { it.first == "rowB" }.second to "/a/0/b/0",
            )
        for ((scope, item) in levels) {
            assertEquals(item, scope.pathPrefix)
            assertEquals(JsonPrimitive("root-x"), scope.resolveValue(binding("/x")), item)
            assertEquals(
                JsonPrimitive("root-global-x"),
                scope.resolveValue(binding("/global/x")),
                item,
            )
            assertEquals(state.dataModel["$item/x"], scope.resolveValue(binding("x")), item)
            assertEquals(state.dataModel[item], scope.resolveValue(binding("")), item)
            assertEquals(state.dataModel.root, scope.resolveValue(binding("/")), item)
            assertEquals(state.dataModel.root, scope.resolveValue(binding("//")), item)
        }
        for ((scope, item) in levels) {
            // Two-way: each lands where it reads.
            for ((path, landsAt) in
                listOf("/x" to "/x", "x" to "$item/x", "/global/x" to "/global/x")) {
                composeOnce {
                    val bound = scope.bindValue(binding(path), TwoWayCodec.Text)
                    assertNotNull(bound.update, "$item $path")("w:$item:$path")
                }
                assertEquals(
                    JsonPrimitive("w:$item:$path"),
                    state.dataModel[landsAt],
                    "$item $path",
                )
                assertEquals(JsonPrimitive("w:$item:$path"), scope.resolveValue(binding(path)))
            }
            // The whole item, the root and `//` are not places to store a value.
            val before = state.dataModel.root
            for (path in listOf("", "/", "//")) {
                composeOnce {
                    scope.bindValue(binding(path), TwoWayCodec.Text).update?.invoke("x")
                }
                assertFalse(scope.writeScoped(path, JsonPrimitive("x")), "$item '$path'")
            }
            assertEquals(before, state.dataModel.root)
        }

        // An inner template list with an absolute path iterates the root list, rows scoped by it.
        val listState =
            uncheckedSurface(
                listOf(
                    box("root", children = template("rowA", "/a")),
                    box("rowA", children = template("rowB", "/x")),
                    box("rowB"),
                ),
                buildJsonObject {
                    put("a", buildJsonArray { add(labelled("a0")) })
                    put("x", buildJsonArray { add(labelled("x0")) })
                },
            )
        val inner = rowScopes(listState).filter { it.first == "rowB" }.map { it.second }
        assertEquals(listOf("/x/0"), inner.map { it.pathPrefix })
    }

    /** #509: a third-level list reads its array under the second-level row's item. */
    @Test
    fun aThirdLevelTemplateComposesOneRowPerElementOfItsOwnList() {
        fun leaves(count: Int) = buildJsonArray { repeat(count) { add(labelled("leaf$it")) } }
        val state =
            uncheckedSurface(
                listOf(
                    box("root", children = template("rowA", "/a")),
                    box("rowA", children = template("rowB", "b")),
                    box("rowB", children = template("rowC", "c")),
                    box("rowC"),
                ),
                buildJsonObject {
                    put(
                        "a",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put(
                                        "b",
                                        buildJsonArray {
                                            add(buildJsonObject { put("c", leaves(2)) })
                                            add(buildJsonObject { put("c", leaves(0)) })
                                        },
                                    )
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "b",
                                        buildJsonArray {
                                            add(buildJsonObject { put("c", leaves(3)) })
                                        },
                                    )
                                }
                            )
                        },
                    )
                },
            )
        val third = rowScopes(state).filter { it.first == "rowC" }.map { it.second.pathPrefix }

        assertEquals(
            listOf("/a/0/b/0/c/0", "/a/0/b/0/c/1", "/a/1/b/0/c/0", "/a/1/b/0/c/1", "/a/1/b/0/c/2"),
            third,
        )
    }

    /** #509: a `/global/` list inside a row is not nested under that row. */
    @Test
    fun aGlobalTemplateListInsideARowIsNotNestedUnderTheRow() {
        val state =
            uncheckedSurface(
                listOf(
                    box("root", children = template("rowA", "/a")),
                    box("rowA", children = template("rowG", "/global/tags")),
                    box("rowG"),
                ),
                buildJsonObject {
                    put("a", buildJsonArray { repeat(2) { add(buildJsonObject {}) } })
                    put(
                        "global",
                        buildJsonObject {
                            put(
                                "tags",
                                buildJsonArray {
                                    add(labelled("red"))
                                    add(labelled("blue"))
                                },
                            )
                        },
                    )
                },
            )
        val tags = rowScopes(state).filter { it.first == "rowG" }.map { it.second }

        assertEquals(
            listOf("/global/tags/0", "/global/tags/1", "/global/tags/0", "/global/tags/1"),
            tags.map { it.pathPrefix },
        )
        val label = buildJsonObject { put("@path", "label") }
        assertEquals(
            listOf("red", "blue", "red", "blue").map(::JsonPrimitive),
            tags.map { it.resolveValue(label) },
        )
    }

    /** #537: a scoped write lands where a read of the same path resolves. */
    @Test
    fun writeScopedWritesWhereTheScopeReads() {
        val state =
            uncheckedSurface(
                listOf(box("root")),
                buildJsonObject {
                    put(
                        "items",
                        buildJsonArray {
                            repeat(2) { add(buildJsonObject { put("name", "old") }) }
                        },
                    )
                },
            )
        val surfaceScope = recordingScope(state, mutableListOf())
        val row = surfaceScope.withIndex(1, "/items/1")
        fun binding(path: String) = buildJsonObject { put("@path", path) }

        assertTrue(row.writeScoped("name", JsonPrimitive("Grace")))
        assertEquals(JsonPrimitive("Grace"), state.dataModel["/items/1/name"])
        assertEquals(JsonPrimitive("old"), state.dataModel["/items/0/name"])
        assertEquals(JsonPrimitive("Grace"), row.resolveValue(binding("name")))

        // An absolute path is the root, as it is for a read, /global/ included.
        row.writeScoped("/form/name", JsonPrimitive(true))
        assertEquals(JsonPrimitive(true), state.dataModel["/form/name"])
        assertNull(state.dataModel["/items/1/form/name"])
        assertEquals(JsonPrimitive(true), row.resolveValue(binding("/form/name")))
        row.writeScoped("/global/theme", buildJsonArray { add(JsonPrimitive("a")) })
        assertEquals(buildJsonArray { add(JsonPrimitive("a")) }, state.dataModel["/global/theme"])
        assertEquals(
            buildJsonArray { add(JsonPrimitive("a")) },
            row.resolveValue(binding("/global/theme")),
        )
        // #549: resolveScopedPath names where each of those writes landed.
        assertEquals("/items/1/name", row.resolveScopedPath("name"))
        assertEquals("/form/name", row.resolveScopedPath("/form/name"))
        assertEquals("/global/theme", row.resolveScopedPath("/global/theme"))
        assertEquals("/items/1", row.resolveScopedPath(""))
        assertEquals("/form/seats", surfaceScope.resolveScopedPath("/form/seats"))

        // An agent picks the path: the root, the whole item and the row index are not places to
        // store a value.
        val before = state.dataModel.root
        for (scope in listOf(row, surfaceScope)) {
            for (path in listOf("", "/", "@index", "/@index")) {
                assertFalse(scope.writeScoped(path, JsonPrimitive("x")), "path='$path'")
            }
        }
        assertEquals(before, state.dataModel.root)

        surfaceScope.writeScoped("/form/seats", JsonPrimitive(3.5f))
        assertEquals(JsonPrimitive(3.5f), state.dataModel["/form/seats"])
        assertEquals(JsonPrimitive(3.5f), surfaceScope.resolveValue(binding("/form/seats")))
    }

    /**
     * #669: the refusal is judged on the path as the data model decodes it, on top of the raw
     * spellings.
     */
    @Test
    fun writeScopedRefusesTheRowIndexAsWrittenAndAsDecoded() {
        val state =
            uncheckedSurface(
                listOf(box("root")),
                buildJsonObject {
                    put(
                        "items",
                        buildJsonArray {
                            repeat(2) { add(buildJsonObject { put("name", "old") }) }
                        },
                    )
                },
            )
        val surfaceScope = recordingScope(state, mutableListOf())
        val row = surfaceScope.withIndex(1, "/items/1")
        val before = state.dataModel.root

        for (scope in listOf(row, surfaceScope)) {
            for (path in listOf("@index/", "/@index/", "//@index")) {
                assertFalse(scope.writeScoped(path, JsonPrimitive("x")), "path='$path'")
            }
        }
        assertEquals(before, state.dataModel.root)

        // `//` is the root, as `/` is: refused, and the item is untouched.
        assertFalse(row.writeScoped("//", JsonPrimitive("x")))
        assertEquals(JsonPrimitive("old"), state.dataModel["/items/1/name"])
    }

    /**
     * #669, decided: inside a row `/global/` is the root key `global`, which a component may
     * replace as a whole.
     */
    @Test
    fun aRowWriteToGlobalReplacesTheWholeGlobalKey() {
        val state =
            uncheckedSurface(
                listOf(box("root")),
                buildJsonObject {
                    put(
                        "items",
                        buildJsonArray {
                            repeat(2) { add(buildJsonObject { put("name", "old") }) }
                        },
                    )
                    put(
                        "global",
                        buildJsonObject {
                            put("theme", "dark")
                            put("zoom", 2)
                        },
                    )
                },
            )
        val row = recordingScope(state, mutableListOf()).withIndex(1, "/items/1")
        val items = state.dataModel["/items"]
        val replacement = buildJsonObject { put("theme", "light") }

        assertTrue(row.writeScoped("/global/", replacement))
        assertEquals(replacement, state.dataModel["/global"])
        assertEquals(items, state.dataModel["/items"])
    }

    /** A surface built without [SurfaceHost], so no ingress rule has seen its components. */
    private fun uncheckedSurface(
        components: List<JsonObject>,
        dataModel: JsonObject? = null,
    ): SurfaceState =
        SurfaceState("s1", null).apply {
            apply(CreateSurface("s1", components = components, dataModel = dataModel))
        }

    /**
     * `root → c1 → … → c<length - 1>` through the `child` slot; [last] replaces the final,
     * childless component.
     */
    private fun chain(length: Int, last: JsonObject? = null): List<JsonObject> =
        (0 until length).map { i ->
            val id = if (i == 0) "root" else "c$i"
            if (i == length - 1) last ?: box(id) else box(id, child = "c${i + 1}")
        }

    @Test
    fun aChainRendersUpToTheDepthLimitAndNoDeeper() {
        val (atLimit, quiet) = render(uncheckedSurface(chain(limit + 1)))
        assertEquals(limit + 1, atLimit.size)
        assertTrue(
            atLimit.none { it.startsWith("error:") } && quiet.isEmpty(),
            "a chain at the limit renders whole: $quiet",
        )

        val (events, diagnostics) = render(uncheckedSurface(chain(limit + 10)))
        assertEquals("error:c${limit + 1}", events.last())
        assertEquals(limit + 2, events.size, "nothing below the refused component renders")
        assertTrue(
            diagnostics.single().contains("Nesting limit") &&
                "'c${limit + 1}'" in diagnostics.single(),
            "$diagnostics",
        )
    }

    @Test
    fun aTemplatePastTheDepthLimitIsNotRendered() {
        val template =
            box(
                "c$limit",
                children =
                    buildJsonObject {
                        put("componentId", "row")
                        put("path", "/items")
                    },
            )
        val items = buildJsonObject {
            put(
                "items",
                buildJsonArray {
                    add(JsonPrimitive(1))
                    add(JsonPrimitive(2))
                },
            )
        }
        val (events, diagnostics) =
            render(uncheckedSurface(chain(limit + 1, last = template) + box("row"), items))
        assertEquals("error:row", events.last())
        assertEquals(limit + 2, events.size)
        assertTrue(diagnostics.single().contains("Nesting limit"), "$diagnostics")
    }

    /**
     * Segments `y<i> → [x<i>, w<i>_1]`, `x<i> → y<i>` (a two-node cycle) and `w<i>_1 → … → w<i>_48
     * → x<i + 1>`, sent last segment first. [backEdge] builds `x<i>`. The ingress chain check skips
     * back edges, so it undercounts this shape; the render path `root → w1_* → x2 → y2 → w2_* → …`
     * never repeats a node, so the cycle guard cuts only the `x<i> → y<i>` stubs.
     */
    private fun cycleShortcut(
        segments: Int,
        backEdge: (id: String, target: String) -> JsonObject,
    ): List<JsonObject> =
        (segments downTo 1).flatMap { i ->
            val y = if (i == 1) "root" else "y$i"
            val spine =
                (1..48).map { j ->
                    when {
                        j < 48 -> box("w${i}_$j", child = "w${i}_${j + 1}")
                        i < segments -> box("w${i}_$j", child = "x${i + 1}")
                        else -> box("w${i}_$j")
                    }
                }
            listOf(
                box(
                    y,
                    children =
                        buildJsonArray {
                            add(JsonPrimitive("x$i"))
                            add(JsonPrimitive("w${i}_1"))
                        },
                ),
                backEdge("x$i", y),
            ) + spine
        }

    @Test
    fun aDeepChainThatPassesIngressThroughACycleIsStoppedAtTheDepthLimit() {
        val tabsBackEdge = { id: String, target: String ->
            buildJsonObject {
                put("id", id)
                put("component", "Box")
                put(
                    "tabs",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("title", "x")
                                put("child", target)
                            }
                        )
                    },
                )
            }
        }
        for (backEdge in
            listOf({ id: String, target: String -> box(id, child = target) }, tabsBackEdge)) {
            // Through the host: whether ingress refuses this shape or not, nothing renders deeper
            // than the limit.
            val host =
                SurfaceHost(validationMode = ValidationMode.LENIENT, limits = SurfaceHostLimits())
            host.apply(CreateSurface("s1", components = cycleShortcut(4, backEdge)))
            val state = host.getSurface("s1")
            if (state == null) {
                assertEquals(
                    listOf(dev.fediim.anysdui.protocol.A2uiError.RECURSION_LIMIT_EXCEEDED),
                    host.emittedErrors.map { it.code },
                )
                continue
            }
            val (events, diagnostics) = render(state)
            assertTrue(
                "error:w2_1" in events,
                "the 52nd component on the path must be refused: ${events.takeLast(5)}",
            )
            assertTrue(
                events.none { it.startsWith("w2_") || it.startsWith("y3") },
                "nothing below it renders",
            )
            assertTrue(diagnostics.any { "Nesting limit" in it }, "$diagnostics")
        }
    }

    @Test
    fun aThousandDeepChainStopsAtTheDepthLimit() {
        val (events, diagnostics) = render(uncheckedSurface(chain(1000)))
        assertEquals("error:c${limit + 1}", events.last())
        assertEquals(limit + 2, events.size)
        assertTrue(diagnostics.single().contains("Nesting limit"), "$diagnostics")

        val host =
            SurfaceHost(validationMode = ValidationMode.LENIENT, limits = SurfaceHostLimits())
        host.apply(CreateSurface("s1", components = chain(1000)))
        assertNull(host.getSurface("s1"))
        assertEquals(
            listOf(dev.fediim.anysdui.protocol.A2uiError.RECURSION_LIMIT_EXCEEDED),
            host.emittedErrors.map { it.code },
        )
    }

    // --- Render budget ---

    private val max = SurfaceHost.MAX_RENDERED_COMPONENTS

    private fun ids(vararg ids: String) = buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } }

    private fun template(componentId: String, path: String) = buildJsonObject {
        put("componentId", componentId)
        put("path", path)
    }

    private fun List<String>.placeholders() = filter { it.startsWith("error:") }

    private fun List<String>.budgetReports() = filter { "Render budget" in it }

    /**
     * `root → n1 → … → n20`, each naming the next one twice through [twice]: 2^21 − 1 placements
     * asked, depth 21.
     */
    private fun lattice(twice: (id: String, next: String) -> JsonObject): Array<JsonObject> =
        (0..20)
            .map { i ->
                val id = if (i == 0) "root" else "n$i"
                if (i == 20) box(id) else twice(id, "n${i + 1}")
            }
            .toTypedArray()

    @Test
    fun aSharedChildLatticeStopsAtTheRenderBudget() {
        val (events, diagnostics) =
            render(*lattice { id, next -> box(id, children = ids(next, next)) })
        assertEquals(
            max,
            events.size - events.placeholders().size,
            "every granted placement renders, and no more",
        )
        assertTrue(
            events.placeholders().size in 1..20,
            "one placeholder per open slot: ${events.placeholders()}",
        )
        assertEquals(1, diagnostics.budgetReports().size, "$diagnostics")
        assertTrue(diagnostics.none { "Nesting limit" in it }, "$diagnostics")
    }

    @Test
    fun aLatticeThroughRenderChildStopsAtTheRenderBudget() {
        val (events, diagnostics) =
            render(
                *lattice { id, next ->
                    buildJsonObject {
                        put("id", id)
                        put("component", "Box")
                        put(
                            "tabs",
                            buildJsonArray {
                                repeat(2) {
                                    add(
                                        buildJsonObject {
                                            put("title", "x")
                                            put("child", next)
                                        }
                                    )
                                }
                            },
                        )
                    }
                }
            )
        assertEquals(max, events.size - events.placeholders().size)
        assertEquals(1, diagnostics.budgetReports().size, "$diagnostics")
    }

    /** Three template levels of 50 rows each ask for 127,551 placements. */
    @Test
    fun nestedTemplatesStopAtTheRenderBudget() {
        val leaves = buildJsonArray { repeat(50) { add(JsonPrimitive(it)) } }
        val middle = buildJsonArray { repeat(50) { add(buildJsonObject { put("c", leaves) }) } }
        val outer = buildJsonArray { repeat(50) { add(buildJsonObject { put("b", middle) }) } }
        val (events, diagnostics) =
            render(
                box("root", children = template("rowA", "/a")),
                box("rowA", children = template("rowB", "b")),
                box("rowB", children = template("rowC", "c")),
                box("rowC"),
                dataModel = buildJsonObject { put("a", outer) },
            )
        assertTrue("rowC" in events, "the third level must be reached")
        assertEquals(
            max,
            events.size - events.placeholders().size,
            "127,551 placements are asked for",
        )
        assertTrue(
            events.placeholders().size in 1..3,
            "one placeholder per open list: ${events.placeholders()}",
        )
        assertEquals(1, diagnostics.budgetReports().size, "$diagnostics")
    }

    private fun flat(leaves: Int, declared: Boolean = true): SurfaceState {
        val leafIds = (0 until leaves).map { "l$it" }
        val root = box("root", children = ids(*leafIds.toTypedArray()))
        return uncheckedSurface(
            listOf(root) + if (declared) leafIds.map { box(it) } else emptyList()
        )
    }

    @Test
    fun aFlatSurfaceRendersUpToTheBudgetAndOnePlaceholderPastIt() {
        val (under, quiet) = render(flat(max - 1))
        assertEquals(max, under.size)
        assertTrue(
            under.placeholders().isEmpty() && quiet.isEmpty(),
            "a surface at the budget renders whole: $quiet",
        )

        val (atLimit, report) = render(flat(max))
        assertEquals(max, atLimit.size - atLimit.placeholders().size)
        assertEquals(
            listOf("error:l${max - 1}"),
            atLimit.placeholders(),
            "the root takes the first unit",
        )
        assertTrue("'l${max - 1}'" in report.budgetReports().single(), "$report")

        val (over, _) = render(flat(max + 100))
        assertEquals(
            listOf("error:l${max - 1}"),
            over.placeholders(),
            "the slot stops at its first refused entry",
        )
        assertEquals(max + 1, over.size)
    }

    @Test
    fun missingChildIdsTakeBudgetToo() {
        val (events, diagnostics) = render(flat(max + 100, declared = false))
        assertEquals(max - 1, events.count { it.startsWith("missing:") })
        assertEquals(listOf("error:l${max - 1}"), events.placeholders())
        assertEquals(1, diagnostics.budgetReports().size, "$diagnostics")
    }

    @Test
    fun unitsAreReturnedWhenTheCompositionEnds() {
        val state =
            uncheckedSurface(
                listOf(box("root", children = ids("a", "b", "c")), box("a"), box("b"), box("c"))
            )
        val scope = recordingScope(state, mutableListOf())
        var liveWhileComposed = 0
        composeOnce {
            RenderRoot(scope, state.components.getValue("root"))
            liveWhileComposed = scope.budget.live
        }
        assertEquals(4, liveWhileComposed)
        assertEquals(0, scope.budget.live)
    }

    @Test
    fun unitsAreReturnedWhenARendererThrowsMidPass() {
        val state =
            uncheckedSurface(
                listOf(box("root", children = ids("a", "b", "c")), box("a"), box("b"), box("c"))
            )
        val events = mutableListOf<String>()
        val slots = SlotRenderer(events)
        val throwing =
            object : CatalogRenderer {
                override val catalogId = slots.catalogId
                override val supportedComponentNames = slots.supportedComponentNames

                @Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {
                    check(node.id != "c") { "boom" }
                    slots.Render(node, scope)
                }
            }
        val scope = recordingScope(state, events, throwing)
        assertFailsWith<IllegalStateException> {
            composeOnce { RenderRoot(scope, state.components.getValue("root")) }
        }
        assertEquals(listOf("root", "a", "b"), events)
        assertEquals(0, scope.budget.live)
    }

    @Test
    fun nestedScopesShareTheBudget() {
        val scope = recordingScope(uncheckedSurface(listOf(box("root"))), mutableListOf())
        assertSame(scope.budget, scope.withPrefix("/a").budget)
        assertSame(scope.budget, scope.withIndex(0, "/a/0").budget)
    }

    // --- Child slot validation ---

    /** #476: a component's write is held to the same bound on list growth as an agent's. */
    @Test
    fun writeScopedRefusesAWriteThatWouldGrowAListPastTheBound() {
        val state =
            uncheckedSurface(
                listOf(box("root")),
                buildJsonObject {
                    put("items", buildJsonArray { add(buildJsonObject { put("name", "old") }) })
                },
            )
        val surfaceScope = recordingScope(state, mutableListOf())
        val before = state.dataModel.root

        assertFalse(surfaceScope.writeScoped("/items/100001", JsonPrimitive("x")))
        assertSame(before, state.dataModel.root)
        assertTrue(surfaceScope.writeScoped("/items/5", JsonPrimitive("x")))
    }

    /**
     * #711: a component's write is held to the pointer depth bound, counted on the resolved
     * pointer.
     */
    @Test
    fun writeScopedRefusesAPointerDeeperThanTheBound() {
        val state =
            uncheckedSurface(
                listOf(box("root")),
                buildJsonObject {
                    put("items", buildJsonArray { add(buildJsonObject { put("name", "old") }) })
                },
            )
        val surfaceScope = recordingScope(state, mutableListOf())
        val row = surfaceScope.withIndex(0, "/items/0")
        val before = state.dataModel.root

        assertFalse(surfaceScope.writeScoped("/a".repeat(51), JsonPrimitive("x")))
        assertFalse(
            row.writeScoped("a" + "/a".repeat(48), JsonPrimitive("x")),
            "49 segments in a row resolve to 51",
        )
        assertSame(before, state.dataModel.root)
        assertTrue(surfaceScope.writeScoped("/a".repeat(50), JsonPrimitive("x")))
        assertTrue(
            row.writeScoped("a" + "/a".repeat(47), JsonPrimitive("x")),
            "48 segments in a row resolve to 50",
        )
    }

    /** #374: a scoped write the data model refuses returns false and writes nothing. */
    @Test
    fun writeScopedReturnsFalseForAWriteTheDataModelRefuses() {
        val state =
            uncheckedSurface(
                listOf(box("root")),
                buildJsonObject {
                    put("items", buildJsonArray { add(buildJsonObject { put("name", "old") }) })
                },
            )
        val surfaceScope = recordingScope(state, mutableListOf())
        val row = surfaceScope.withIndex(0, "/items/0")
        val before = state.dataModel.root

        assertFalse(row.writeScoped("name/first", JsonPrimitive("x")), "through a string")
        assertFalse(
            surfaceScope.writeScoped("/items/first", JsonPrimitive("x")),
            "a non-numeric segment under a list",
        )
        assertSame(before, state.dataModel.root)
        assertTrue(row.writeScoped("name", JsonPrimitive("new")))
    }

    /**
     * #512: a root that lists itself 4,999 times draws a placeholder per placement and reports the
     * cycle once.
     */
    @Test
    fun aRootListingItselfManyTimesReportsTheCycleOnce() {
        val (events, diagnostics) =
            render(
                uncheckedSurface(
                    listOf(box("root", children = JsonArray(List(4_999) { JsonPrimitive("root") })))
                )
            )

        assertEquals(
            1,
            diagnostics.count { "Reference cycle" in it },
            "cycle reports: ${diagnostics.size}; first: ${diagnostics.firstOrNull()}",
        )
        assertTrue(
            diagnostics.single { "Reference cycle" in it }.contains("root → root"),
            "$diagnostics",
        )
        assertEquals(4_999, events.placeholders().size, "one placeholder per refused placement")
    }

    /**
     * #512: several children past the depth limit draw a placeholder each and report the limit
     * once, naming the first.
     */
    @Test
    fun severalChildrenPastTheDepthLimitReportItOnce() {
        val limit = SurfaceHost.MAX_NESTING_DEPTH
        val wide = box("c$limit", children = ids("d0", "d1", "d2", "d3", "d4"))
        val components = chain(limit + 1, last = wide) + (0..4).map { box("d$it") }
        val (events, diagnostics) = render(uncheckedSurface(components))

        assertEquals(1, diagnostics.count { "Nesting limit" in it }, "$diagnostics")
        assertTrue("'d0'" in diagnostics.single { "Nesting limit" in it }, "$diagnostics")
        assertEquals(
            5,
            events.placeholders().size,
            "one placeholder per child past the limit: $events",
        )
    }

    // #511: the cost of one placement.

    /**
     * Counts the entries read from it, so a test sees how much of an id array a placement scanned.
     */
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

    private fun binding(path: String) = buildJsonObject { put("@path", path) }

    private fun text(id: String, text: JsonElement) = buildJsonObject {
        put("id", id)
        put("component", "Box")
        put("text", text)
    }

    /** Runs [block] and returns the diagnostics it reported. */
    private fun diagnosticsOf(block: () -> Unit): List<String> {
        val diagnostics = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
        try {
            block()
        } finally {
            SduiDiagnostics.handler = original
        }
        return diagnostics
    }

    @Test
    fun aJunkIdArrayIsNotReadPastTheBudgetByEachPlacement() {
        val junk = CountingList(List(85_000) { JsonObject(emptyMap()) })
        val shared = buildJsonObject {
            put("id", "n1")
            put("component", "Box")
            put("children", JsonArray(junk))
        }
        val placements = 50
        val state =
            uncheckedSurface(
                listOf(
                    box("root", children = JsonArray(List(placements) { JsonPrimitive("n1") })),
                    shared,
                )
            )
        junk.reads = 0

        val (events, diagnostics) = render(state)

        assertEquals(placements + 1, events.size, "the root and each placement of n1 render")
        assertTrue(diagnostics.isEmpty(), "$diagnostics")
        assertEquals(
            placements * (max + 1),
            junk.reads,
            "each placement reads one entry more than the budget, and no more",
        )
    }

    // #806: the costs #511 left documented.

    /**
     * Counts how often its entries are walked, how many entries those walks step over, and how many
     * single keys are looked up.
     */
    private class CountingMap(private val content: Map<String, JsonElement>) :
        AbstractMap<String, JsonElement>() {
        var walks = 0
        var steps = 0
        var lookups = 0
        override val entries: Set<Map.Entry<String, JsonElement>>
            get() {
                walks++
                return object : AbstractSet<Map.Entry<String, JsonElement>>() {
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

        override fun get(key: String): JsonElement? {
            lookups++
            return content[key]
        }

        override fun containsKey(key: String): Boolean {
            lookups++
            return content.containsKey(key)
        }
    }

    /**
     * Renders [state] with a renderer that reads each placement's `text`, and returns the texts
     * read.
     */
    private fun textsOf(state: SurfaceState): List<String?> {
        val texts = mutableListOf<String?>()
        composeOnce {
            RenderRoot(
                recordingScope(state, mutableListOf(), TextRenderer(texts)),
                state.components.getValue("root"),
            )
        }
        return texts
    }

    private fun fiftyPlacementsOf(id: String) =
        box("root", children = JsonArray(List(50) { JsonPrimitive(id) }))

    /**
     * A themed component's properties are layered over the theme's, not copied, by each placement.
     */
    @Test
    fun aThemedNodeOfManyPropertiesIsNotCopiedByEachPlacement() {
        val wide =
            CountingMap(
                (0 until 20_000).associate { "p$it" to JsonPrimitive(it) } +
                    mapOf(
                        "id" to JsonPrimitive("n1"),
                        "component" to JsonPrimitive("Box"),
                        "text" to JsonPrimitive("hi"),
                    )
            )
        val state = uncheckedSurface(listOf(fiftyPlacementsOf("n1"), JsonObject(wide)))
        state.updateTheme(
            ThemeSpec(
                components =
                    mapOf(
                        "Box" to
                            ComponentOverrideSpec(
                                defaults =
                                    ComponentStyleSpec(
                                        properties = buildJsonObject { put("tone", "calm") }
                                    )
                            )
                    )
            )
        )
        wide.walks = 0
        wide.lookups = 0

        val texts = textsOf(state)

        assertEquals(
            List(50) { "hi" },
            texts,
            "each placement reads its own property through the layers",
        )
        assertEquals(0, wide.walks, "no placement walks the node's properties")
        assertTrue(
            wide.lookups <= 50 * 20,
            "a placement looks up a fixed number of keys: ${wide.lookups}",
        )
    }

    /**
     * The layered properties read as the copied ones did: the node's own win, the theme's fill in,
     * `modifier` is the concatenation.
     */
    @Test
    fun layeredPropertiesReadAsTheMergedOnes() {
        val pad = buildJsonObject {
            put("type", "padding")
            put("all", 8)
        }
        val size = buildJsonObject {
            put("type", "size")
            put("width", 4)
        }
        val node = buildJsonObject {
            put("id", "root")
            put("component", "Box")
            put("text", "own")
            put("modifier", buildJsonArray { add(size) })
            put("extra", JsonNull)
            put("last", 1)
        }
        val state = uncheckedSurface(listOf(node))
        state.updateTheme(
            ThemeSpec(
                components =
                    mapOf(
                        "Box" to
                            ComponentOverrideSpec(
                                defaults =
                                    ComponentStyleSpec(
                                        modifier = listOf(pad),
                                        properties =
                                            buildJsonObject {
                                                put("text", "themed")
                                                put("tone", "calm")
                                                put("extra", "themed")
                                            },
                                    )
                            )
                    )
            )
        )
        val scope = recordingScope(state, mutableListOf())

        val effective = scope.resolveEffectiveNode(state.components.getValue("root"))

        assertEquals(JsonPrimitive("own"), effective["text"])
        assertEquals(JsonPrimitive("calm"), effective["tone"])
        assertEquals(
            buildJsonArray {
                add(pad)
                add(size)
            },
            effective["modifier"],
        )
        assertNull(effective["absent"])
        assertEquals(JsonNull, effective["extra"], "the node's null is a value, and wins")

        // A node's `modifier` that is neither an array nor an object is no op: with none from the
        // theme there is no modifier.
        val junk = buildJsonObject {
            put("id", "root")
            put("component", "Box")
            put("modifier", "junk")
        }
        val junkState = uncheckedSurface(listOf(junk))
        junkState.updateTheme(
            ThemeSpec(
                components =
                    mapOf(
                        "Box" to
                            ComponentOverrideSpec(
                                defaults =
                                    ComponentStyleSpec(
                                        properties =
                                            buildJsonObject {
                                                put("tone", "calm")
                                                put("modifier", "themed junk")
                                            }
                                    )
                            )
                    )
            )
        )
        val junkEffective =
            recordingScope(junkState, mutableListOf())
                .resolveEffectiveNode(junkState.components.getValue("root"))
        assertNull(junkEffective["modifier"])
        assertEquals(setOf("tone", "id", "component"), junkEffective.props.keys)
        assertEquals(
            listOf("text", "tone", "extra", "id", "component", "last", "modifier"),
            effective.props.keys.toList(),
            "`modifier` comes last, as in the copy",
        )
        assertEquals(
            buildJsonObject {
                put("text", "own")
                put("tone", "calm")
                put("extra", JsonNull)
                put("id", "root")
                put("component", "Box")
                put("last", 1)
                put(
                    "modifier",
                    buildJsonArray {
                        add(pad)
                        add(size)
                    },
                )
            },
            effective.props as JsonElement,
        )
    }

    /**
     * `formatString` of a bound array far over the string bound stops writing at the bound, in both
     * forms.
     */
    @Test
    fun formatStringOfAHugeBoundArrayStopsAtTheStringBound() {
        val entry = JsonPrimitive("xxxxxxxxxx")
        val perPlacement = MAX_RESOLVED_STRING_CHARS / (entry.toString().length + 1) + 2
        for (value in listOf<JsonElement>(JsonPrimitive("\${/big}"), binding("/big"))) {
            val big = CountingList(List(100_000) { entry })
            val call = buildJsonObject {
                put("@call", "formatString")
                put("args", buildJsonObject { put("value", value) })
            }
            val state =
                uncheckedSurface(
                    listOf(fiftyPlacementsOf("n1"), text("n1", call)),
                    dataModel = buildJsonObject { put("big", JsonArray(big)) },
                )
            big.reads = 0

            val texts = textsOf(state)

            assertEquals(
                List<String?>(50) { null },
                texts,
                "over the bound there is no value: $value",
            )
            assertTrue(
                big.reads in 50..50 * perPlacement,
                "each placement reads up to the bound, not the array: ${big.reads} for $value",
            )
        }
    }

    /**
     * The same for a bound object: its entries are written one by one, and no further past the
     * bound.
     */
    @Test
    fun formatStringOfAHugeBoundObjectStopsAtTheStringBound() {
        val huge =
            CountingMap((0 until 100_000).associate { "k$it" to JsonPrimitive("xxxxxxxxxx") })
        val call = buildJsonObject {
            put("@call", "formatString")
            put("args", buildJsonObject { put("value", binding("/huge")) })
        }
        val state =
            uncheckedSurface(
                listOf(fiftyPlacementsOf("n1"), text("n1", call)),
                dataModel = buildJsonObject { put("huge", JsonObject(huge)) },
            )
        huge.steps = 0

        val texts = textsOf(state)

        assertEquals(List<String?>(50) { null }, texts)
        assertTrue(
            huge.steps in 50..50 * (MAX_RESOLVED_STRING_CHARS / 20 + 2),
            "each placement writes entries up to the bound: ${huge.steps}",
        )
    }

    /** Under the bound the text is what it was: the JSON of the value. */
    @Test
    fun formatStringOfABoundObjectUnderTheBoundIsItsJson() {
        val small = buildJsonObject {
            put("a", 1)
            put(
                "b",
                buildJsonArray {
                    add(JsonPrimitive("x\"y"))
                    add(JsonPrimitive(true))
                    add(buildJsonObject { put("k", 2.5) })
                },
            )
            put("c", "t")
        }
        for (value in listOf<JsonElement>(JsonPrimitive("\${/small}"), binding("/small"))) {
            val call = buildJsonObject {
                put("@call", "formatString")
                put("args", buildJsonObject { put("value", value) })
            }
            val state =
                uncheckedSurface(
                    listOf(fiftyPlacementsOf("n1"), text("n1", call)),
                    dataModel = buildJsonObject { put("small", small) },
                )
            assertEquals(small.toString(), textsOf(state).first(), "$value")
        }
    }

    /**
     * A text cut at the bound never stands in for the value: as an argument or an array entry it
     * stops the evaluation.
     */
    @Test
    fun aFormatStringCutAtTheBoundIsNeverPassedOn() {
        val sent = mutableListOf<Map<String, JsonElement>>()
        fun evaluated(value: JsonElement, big: JsonElement): Pair<JsonElement, Boolean> {
            val ctx =
                EvalContext(
                    resolvePath = { if (it == "/big") big else null },
                    agentCall = { _, _, _, _, args ->
                        sent += args()
                        JsonPrimitive("answered")
                    },
                )
            return ExpressionEvaluator.evaluate(value, ctx) to ctx.stopped
        }
        fun call(name: String, argument: String, value: JsonElement) = buildJsonObject {
            put("@call", name)
            put("args", buildJsonObject { put(argument, value) })
        }
        val format = call("formatString", "value", binding("/big"))
        val huge = JsonArray(List(100_000) { JsonPrimitive("xxxxxxxxxx") })
        val small = buildJsonArray {
            add(JsonPrimitive("a"))
            add(JsonPrimitive(1))
        }

        assertEquals(
            JsonNull to true,
            evaluated(call("not", "value", format), huge),
            "an argument of a local function",
        )
        assertEquals(
            JsonNull to true,
            evaluated(call("lookup", "q", format), huge),
            "an argument of an agent call",
        )
        assertEquals(emptyList(), sent, "the agent is not sent a cut text")
        assertEquals(
            JsonNull to true,
            evaluated(buildJsonArray { add(format) }, huge),
            "an entry of an array",
        )

        val (top, stopped) = evaluated(format, huge)
        assertTrue(
            !stopped && (top as JsonPrimitive).content.length > MAX_RESOLVED_STRING_CHARS,
            "at the top the reader's string bound drops it",
        )

        assertEquals(
            JsonPrimitive("answered") to false,
            evaluated(call("lookup", "q", format), small),
        )
        assertEquals(
            listOf(mapOf<String, JsonElement>("q" to JsonPrimitive(small.toString()))),
            sent,
            "under the bound the argument is the whole text",
        )
    }

    /**
     * One string or key far over the bound is not quoted and copied whole: the text only just
     * passes the bound.
     */
    @Test
    fun formatStringOfOneHugeEntryOrKeyWritesNoMoreThanPassesTheBound() {
        val long = "x\"".repeat(500_000)
        val format = buildJsonObject {
            put("@call", "formatString")
            put("args", buildJsonObject { put("value", binding("/big")) })
        }
        for (big in
            listOf<JsonElement>(
                buildJsonArray { add(JsonPrimitive(long)) },
                JsonObject(mapOf(long to JsonPrimitive(1))),
                JsonObject(mapOf("k" to JsonPrimitive(long))),
            )) {
            val ctx = EvalContext(resolvePath = { big })
            val text = (ExpressionEvaluator.evaluate(format, ctx) as JsonPrimitive).content
            assertTrue(
                text.length in MAX_RESOLVED_STRING_CHARS + 1..MAX_RESOLVED_STRING_CHARS + 16,
                "${text.length} characters for a value of ${long.length}",
            )
        }
    }

    /** The diagnostic of an action function call that cannot be routed cuts the component's id. */
    @Test
    fun theUnroutableActionDiagnosticCutsTheComponentId() {
        val id = "n\n" + "x".repeat(100_000)
        val node = buildJsonObject {
            put("id", id)
            put("component", "Box")
            put(
                "onClick",
                buildJsonObject { put("functionCall", buildJsonObject { put("@call", "ping") }) },
            )
        }
        val state = uncheckedSurface(listOf(box("root"), node))
        val scope = recordingScope(state, mutableListOf())

        val diagnostics = diagnosticsOf {
            scope.action(state.components.getValue(id), "onClick").invoke()
        }

        val line = diagnostics.single()
        assertTrue(line.length < 250 && "\n" !in line, "${line.length} characters")
        assertTrue("on component 'n\uFFFDxxx" in line, line.take(120))
    }

    @Test
    fun anIdPastTheScannedEntriesIsNotPlaced() {
        val entries = List(max + 1) { JsonObject(emptyMap()) } + JsonPrimitive("late")
        val (events, _) =
            render(
                uncheckedSurface(listOf(box("root", children = JsonArray(entries)), box("late")))
            )
        assertEquals(listOf("root"), events)

        val (inside, _) =
            render(
                uncheckedSurface(
                    listOf(box("root", children = JsonArray(entries.drop(1))), box("late"))
                )
            )
        assertEquals(listOf("root", "late"), inside, "the entry at index ${max} is still read")
    }

    /** Records what each placement reads from its `text` property. */
    private class TextRenderer(val texts: MutableList<String?>) : CatalogRenderer {
        override val catalogId = "urn:test:text"
        override val supportedComponentNames = setOf("Box")

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            if (node["text"] != null) texts += scope.string(node, "text")
            scope.RenderChildren(node, "children")
        }
    }

    @Test
    fun aSharedLeafWithATextOverTheBoundReadsNoValueInEveryPlacement() {
        val limit = MAX_RESOLVED_STRING_CHARS
        val big = "x".repeat(230_000)
        val leaves = listOf("literal", "bound", "called", "whole", "wholeBound")
        val state =
            uncheckedSurface(
                listOf(
                    box(
                        "root",
                        children = JsonArray(List(50) { JsonPrimitive(leaves[it % leaves.size]) }),
                    ),
                    text("literal", JsonPrimitive(big)),
                    text("bound", binding("/big")),
                    // `formatString` renders a bound object as text: a string the data model does
                    // not hold.
                    text(
                        "called",
                        buildJsonObject {
                            put("@call", "formatString")
                            put("args", buildJsonObject { put("value", binding("/object")) })
                        },
                    ),
                    text("whole", JsonPrimitive("y".repeat(limit))),
                    text("wholeBound", binding("/atLimit")),
                ),
                buildJsonObject {
                    put("big", big)
                    put("object", buildJsonObject { put("k", big) })
                    put("atLimit", "z".repeat(limit))
                },
            )
        val texts = mutableListOf<String?>()
        val scope = recordingScope(state, mutableListOf(), TextRenderer(texts))

        val diagnostics = diagnosticsOf {
            composeOnce { RenderRoot(scope, state.components.getValue("root")) }
        }

        assertEquals(50, texts.size)
        assertEquals(
            30,
            texts.count { it == null },
            "a string over the bound is no value, literal, bound or computed",
        )
        assertEquals(
            10,
            texts.count { it == "y".repeat(limit) },
            "a literal at the bound reads whole",
        )
        assertEquals(
            10,
            texts.count { it == "z".repeat(limit) },
            "a bound string at the bound reads whole",
        )
        assertEquals(1, diagnostics.size, "$diagnostics")
        assertTrue(
            "$limit characters" in diagnostics.single() && "'s1'" in diagnostics.single(),
            "$diagnostics",
        )
    }

    @Test
    fun aTwoWayBindingToAStringOverTheBoundReadsNoValue() {
        val state =
            uncheckedSurface(
                listOf(box("root")),
                buildJsonObject {
                    put("big", "x".repeat(MAX_RESOLVED_STRING_CHARS + 1))
                    put("ok", "short")
                },
            )
        val scope = recordingScope(state, mutableListOf())
        val read = mutableListOf<String>()
        composeOnce {
            read += scope.bindValue(binding("/big"), TwoWayCodec.Text).value
            read += scope.bindValue(binding("/ok"), TwoWayCodec.Text).value
        }
        assertEquals(listOf("", "short"), read)

        // A path over the bound is read-only, with no value: it is not resolved, so there is
        // nowhere to write.
        val long = "/" + "p".repeat(MAX_READ_PATH_CHARS)
        var writable: Boolean? = null
        composeOnce { writable = scope.bindValue(binding(long), TwoWayCodec.Text).update != null }
        assertEquals(false, writable)
        composeOnce { writable = scope.bindValue(binding("/ok"), TwoWayCodec.Text).update != null }
        assertEquals(true, writable)
        // So is a short path that is over the bound once resolved under a row's item: an edit would
        // be stored where nothing reads it.
        val row = scope.withItem(0, "/" + "r".repeat(MAX_READ_PATH_CHARS - 3))
        composeOnce { writable = row.bindValue(binding("ab"), TwoWayCodec.Text).update != null }
        assertEquals(false, writable)
        composeOnce { writable = row.bindValue(binding("a"), TwoWayCodec.Text).update != null }
        assertEquals(true, writable)

        // An edit that takes the text over the bound is shown and not stored; at the bound it is
        // stored.
        val atLimit = "e".repeat(MAX_RESOLVED_STRING_CHARS)
        composeOnce {
            assertNotNull(scope.bindValue(binding("/ok"), TwoWayCodec.Text).update)(atLimit + "e")
        }
        assertEquals(JsonPrimitive("short"), state.dataModel["/ok"], "the stored text is kept")
        composeOnce {
            assertNotNull(scope.bindValue(binding("/ok"), TwoWayCodec.Text).update)(atLimit)
        }
        assertEquals(JsonPrimitive(atLimit), state.dataModel["/ok"])
    }

    @Test
    fun aChecksArrayOverTheBoundIsNotEvaluatedAndFailsTheComponent() {
        val passing = buildJsonObject { put("valid", true) }
        fun checked(rules: List<JsonElement>) = buildJsonObject {
            put("id", "n1")
            put("component", "Box")
            put("@checks", JsonArray(rules))
        }
        val junk = CountingList(List(85_000) { passing })
        val state =
            uncheckedSurface(
                listOf(
                    box("root", children = JsonArray(List(50) { JsonPrimitive("n1") })),
                    checked(junk),
                )
            )
        junk.reads = 0
        val (events, diagnostics) = render(state)
        assertEquals(51, events.size)
        assertEquals(0, junk.reads, "no placement walks the rules")
        assertEquals(1, diagnostics.size, "$diagnostics")
        assertTrue("$MAX_CHECKS checks" in diagnostics.single(), "$diagnostics")

        val scope = recordingScope(state, mutableListOf())
        fun node(rules: Int) = ComponentNode("c", "Box", checked(List(rules) { passing }))
        assertEquals(
            listOf("Invalid value"),
            scope.evaluateChecks(node(MAX_CHECKS + 1)),
            "over the bound the component is in error",
        )
        assertTrue(scope.isNodeError(node(MAX_CHECKS + 1)))
        assertEquals(
            emptyList(),
            scope.evaluateChecks(node(MAX_CHECKS)),
            "at the bound the rules are evaluated, and pass",
        )
        assertEquals(
            listOf("no"),
            scope.evaluateChecks(
                ComponentNode(
                    "c",
                    "Box",
                    checked(
                        List(MAX_CHECKS - 1) { passing } +
                            buildJsonObject {
                                put("valid", false)
                                put("message", "no")
                            }
                    ),
                )
            ),
        )
    }

    @Test
    fun aCheckMessageOverTheBoundIsNotShown() {
        val limit = MAX_RESOLVED_STRING_CHARS
        val big = "m".repeat(limit + 1)
        fun checked(id: String, rule: JsonObject) = buildJsonObject {
            put("id", id)
            put("component", "Box")
            put("@checks", buildJsonArray { add(rule) })
        }
        fun failing(message: String) = buildJsonObject {
            put("valid", false)
            put("message", message)
        }
        fun result(message: String, ruleMessage: String) = buildJsonObject {
            put(
                "valid",
                buildJsonObject {
                    put("valid", false)
                    put("message", message)
                },
            )
            put("message", ruleMessage)
        }
        val state = uncheckedSurface(listOf(box("root")))
        val scope = recordingScope(state, mutableListOf())
        fun messages(rule: JsonObject) =
            scope.evaluateChecks(ComponentNode("c", "Box", checked("c", rule)))

        val diagnostics = diagnosticsOf {
            assertEquals(listOf("Invalid value"), messages(failing(big)))
            assertEquals(
                listOf("m".repeat(limit)),
                messages(failing("m".repeat(limit))),
                "a message at the bound is shown",
            )
            assertEquals(
                listOf("the rule's"),
                messages(result(big, "the rule's")),
                "the result's message is over the bound",
            )
            assertEquals(listOf("Invalid value"), messages(result(big, big)))
            assertEquals(listOf("short"), messages(result("short", big)))
        }
        assertEquals(1, diagnostics.size, "$diagnostics")
    }

    @Test
    fun aTemplatePathOverTheBoundRendersNoRow() {
        val limit = MAX_READ_PATH_CHARS
        val key = "k".repeat(limit - 1)
        fun surface(path: String) =
            uncheckedSurface(
                listOf(box("root", children = template("row", path)), box("row")),
                buildJsonObject {
                    put(key, buildJsonArray { repeat(3) { add(labelled("item$it")) } })
                },
            )

        val (atLimit, quiet) = render(surface("/$key"))
        assertEquals(
            listOf("root", "row", "row", "row"),
            atLimit,
            "a path of $limit characters is read",
        )
        assertTrue(quiet.isEmpty(), "$quiet")

        val (over, report) = render(surface("/$key/"))
        assertEquals(listOf("root"), over, "one character more and the list has no value")
        assertEquals(1, report.size, "$report")
        assertTrue("$limit characters" in report.single(), "$report")
    }

    @Test
    fun aBoundPathOverTheBoundReadsNoValueAndIsNotResolvedUnderTheRow() {
        val depth = DataModel.MAX_TREE_DEPTH
        val deepest = (1..depth).joinToString("") { "/a" }
        var nested: JsonElement = JsonPrimitive("leaf")
        repeat(depth) { nested = buildJsonObject { put("a", nested) } }
        val state = uncheckedSurface(listOf(box("root")), nested as JsonObject)
        val scope = recordingScope(state, mutableListOf())
        val long = "/" + "p".repeat(MAX_READ_PATH_CHARS)
        val row = scope.withItem(0, "/" + "r".repeat(MAX_READ_PATH_CHARS - 3))

        val diagnostics = diagnosticsOf {
            assertEquals(
                JsonPrimitive("leaf"),
                scope.resolveValue(binding(deepest)),
                "$depth segments are read",
            )
            assertNull(scope.resolveValue(binding("$deepest/a")), "one segment more is not")
            assertNull(scope.resolveValue(binding(long)))
            assertNull(row.readPath(long), "a refused path is not copied under the row's prefix")
            assertNull(
                row.resolveValue(binding("ab")),
                "the resolved path is over the bound, the relative one is not",
            )
            assertNull(row.readPath("ab"))
            assertEquals(
                MAX_READ_PATH_CHARS,
                assertNotNull(row.readPath("a"), "a resolved path at the bound is read").length,
            )
            assertEquals(
                1,
                state.dataModel.trackedPathCount,
                "a refused path is not tracked: only the first read is",
            )
        }
        assertEquals(1, diagnostics.size, "one report for the surface: $diagnostics")
    }

    @Test
    fun theDefaultPlaceholdersCutAnOversizedNameAndId() {
        val node =
            ComponentNode(
                "i".repeat(10_000) + "\nforged",
                "N".repeat(10_000),
                JsonObject(emptyMap()),
            )
        val cutId = "i".repeat(MAX_ECHOED_ID_LENGTH) + "…"
        val cutName = "N".repeat(MAX_ECHOED_ID_LENGTH) + "…"

        assertEquals("Unknown component: $cutName (id: $cutId)", unknownComponentText(node))
        assertEquals(
            "Error rendering component: $cutName (id=$cutId)\nboom",
            errorComponentText(node, IllegalStateException("boom")),
        )
        assertEquals(
            "Unknown component: Box (id: a\uFFFDb)",
            unknownComponentText(ComponentNode("a\nb", "Box", JsonObject(emptyMap()))),
        )
        assertEquals("Error component id=$cutId: gone", missingComponentText(node.id, "gone"))
    }

    @Test
    fun aMissingTemplateIsNamedByItsCutId() {
        val id = "t".repeat(10_000)
        val state = uncheckedSurface(listOf(box("root", children = template(id, "/items"))))
        val messages = mutableListOf<String>()
        val scope =
            RenderScope(
                state,
                SlotRenderer(mutableListOf()),
                missingComponent = { _, message -> messages += message },
            )
        composeOnce { RenderRoot(scope, state.components.getValue("root")) }
        assertEquals(
            listOf(
                "Missing template component reference: " + "t".repeat(MAX_ECHOED_ID_LENGTH) + "…"
            ),
            messages,
        )
    }

    // #806 part 2.

    /**
     * A key over the string bound ends the text before its value is written: the value is not even
     * stepped into.
     */
    @Test
    fun aFormatStringKeyPastTheBoundStopsBeforeItsValue() {
        val key = Char(1).toString().repeat(MAX_RESOLVED_STRING_CHARS)
        val inner = CountingMap(mapOf("v" to JsonPrimitive(1)))
        val call = buildJsonObject {
            put("@call", "formatString")
            put("args", buildJsonObject { put("value", binding("/big")) })
        }
        val state =
            uncheckedSurface(
                listOf(fiftyPlacementsOf("n1"), text("n1", call)),
                dataModel =
                    buildJsonObject { put("big", JsonObject(mapOf(key to JsonObject(inner)))) },
            )
        inner.steps = 0

        val texts = textsOf(state)

        assertEquals(List<String?>(50) { null }, texts, "over the bound there is no value")
        assertEquals(0, inner.steps, "the value of a key past the bound is not stepped into")
    }

    /** Builds the `modifier` chain of each placement, and records it. */
    private class ModifierRenderer(val built: MutableList<Modifier>) : CatalogRenderer {
        override val catalogId = "urn:test:modifier"
        override val supportedComponentNames = setOf("Box")

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            if (node.id != "root") built += scope.modifier(node, "modifier")
            scope.RenderChildren(node, "children")
        }
    }

    private fun sizeOps(count: Int): List<JsonElement> =
        List(count) {
            buildJsonObject {
                put("type", "size")
                put("width", 10)
            }
        }

    private class ModifierRun(
        val reads: Int,
        val chains: List<Modifier>,
        val diagnostics: List<String>,
    )

    /**
     * Fifty placements of one node whose `modifier` is [ops], each building its chain through
     * `scope.modifier(node, "modifier")`; with a theme override of its component when [themed].
     */
    private fun fiftyModifierChains(ops: CountingList, themed: Boolean): ModifierRun {
        val shared = buildJsonObject {
            put("id", "n1")
            put("component", "Box")
            put("modifier", JsonArray(ops))
        }
        val state = uncheckedSurface(listOf(fiftyPlacementsOf("n1"), shared))
        if (themed)
            state.updateTheme(
                ThemeSpec(
                    components =
                        mapOf(
                            "Box" to
                                ComponentOverrideSpec(
                                    defaults =
                                        ComponentStyleSpec(
                                            properties = buildJsonObject { put("tone", "calm") }
                                        )
                                )
                        )
                )
            )
        val built = mutableListOf<Modifier>()
        ops.reads = 0
        val diagnostics = diagnosticsOf {
            composeOnce {
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    RenderRoot(
                        recordingScope(state, mutableListOf(), ModifierRenderer(built)),
                        state.components.getValue("root"),
                    )
                }
            }
        }
        return ModifierRun(ops.reads, built, diagnostics)
    }

    /**
     * A node's `modifier` array is read up to one op past the cap by each placement, whether or not
     * a theme layers over it.
     */
    @Test
    fun aNodeModifierArrayIsDecodedOnlyToTheCap() {
        val cap = CatalogValidator.MAX_MODIFIER_OPS
        val capped = fiftyModifierChains(CountingList(sizeOps(cap)), themed = false)
        assertEquals(emptyList(), capped.diagnostics, "at the cap nothing is reported")
        assertEquals(50, capped.chains.size)

        for (themed in listOf(false, true)) {
            for (count in listOf(cap + 1, 85_000)) {
                val run = fiftyModifierChains(CountingList(sizeOps(count)), themed)

                assertTrue(
                    run.reads <= 50 * 2 * (cap + 1),
                    "$count ops, themed $themed: ${run.reads} reads",
                )
                assertEquals(
                    1,
                    run.diagnostics.count { "more than $cap modifier ops" in it },
                    "${run.diagnostics}",
                )
                assertEquals(
                    capped.chains,
                    run.chains,
                    "the first $cap ops are applied, however many follow",
                )
            }
        }
    }

    /**
     * A theme property named `modifier` is walked with the node's other properties, and the walked
     * keys end with `modifier`, which holds the concatenated ops.
     */
    @Test
    fun aThemeModifierKeyIsWalkedLast() {
        val pad = buildJsonObject {
            put("type", "padding")
            put("all", 8)
        }
        val size = buildJsonObject {
            put("type", "size")
            put("width", 4)
        }
        val node = buildJsonObject {
            put("id", "root")
            put("component", "Box")
            put("modifier", buildJsonArray { add(size) })
        }
        val state = uncheckedSurface(listOf(node))
        state.updateTheme(
            ThemeSpec(
                components =
                    mapOf(
                        "Box" to
                            ComponentOverrideSpec(
                                defaults =
                                    ComponentStyleSpec(
                                        modifier = listOf(pad),
                                        properties =
                                            buildJsonObject {
                                                put("first", 1)
                                                put("modifier", "themed junk")
                                                put("second", 2)
                                            },
                                    )
                            )
                    )
            )
        )

        val effective =
            recordingScope(state, mutableListOf())
                .resolveEffectiveNode(state.components.getValue("root"))

        assertEquals(
            listOf("first", "second", "id", "component", "modifier"),
            effective.props.keys.toList(),
            "`modifier` comes last, wherever the theme holds the key",
        )
        assertEquals(
            buildJsonArray {
                add(pad)
                add(size)
            },
            effective.props["modifier"],
        )
    }
}
