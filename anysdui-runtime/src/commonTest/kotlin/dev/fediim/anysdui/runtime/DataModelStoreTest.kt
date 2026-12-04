package dev.fediim.anysdui.runtime

import androidx.compose.runtime.derivedStateOf
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

class DataModelStoreTest {

    @Test
    fun testJsonPointerResolution() {
        val state = SurfaceState("surf_1", "urn:catalog:1")

        // 1. Initial CreateSurface with nested dataModel
        val initialData = buildJsonObject {
            put(
                "user",
                buildJsonObject {
                    put("name", "Ada")
                    put("email", "ada@example.com")
                    put(
                        "tags",
                        kotlinx.serialization.json.buildJsonArray {
                            add(JsonPrimitive("developer"))
                            add(JsonPrimitive("admin"))
                        },
                    )
                },
            )
            // Key with escape chars
            put("a/b", "slashed")
            put("c~d", "tilded")
        }

        state.apply(
            CreateSurface(
                surfaceId = "surf_1",
                catalogId = "urn:catalog:1",
                dataModel = initialData,
            )
        )

        // Exact match of resolved pointer root path
        assertEquals(initialData["user"], state.resolvePointer("/user"))

        // Traversing nested fields
        assertEquals(JsonPrimitive("Ada"), state.resolvePointer("/user/name"))
        assertEquals(JsonPrimitive("ada@example.com"), state.resolvePointer("/user/email"))

        // Traversing arrays
        assertEquals(JsonPrimitive("developer"), state.resolvePointer("/user/tags/0"))
        assertEquals(JsonPrimitive("admin"), state.resolvePointer("/user/tags/1"))
        assertNull(state.resolvePointer("/user/tags/2"))

        // RFC 6901 Escaping
        // ~1 -> /
        assertEquals(JsonPrimitive("slashed"), state.resolvePointer("/a~1b"))
        // ~0 -> ~
        assertEquals(JsonPrimitive("tilded"), state.resolvePointer("/c~0d"))
    }

    @Test
    fun testUpdateDataModel() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        val initialData = buildJsonObject {
            put(
                "counter",
                buildJsonObject {
                    put("value", 0)
                },
            )
        }
        state.apply(CreateSurface("surf_1", "urn:catalog:1", dataModel = initialData))

        assertEquals(JsonPrimitive(0), state.resolvePointer("/counter/value"))

        // Apply UpdateDataModel change
        state.apply(UpdateDataModel("surf_1", "/counter/value", JsonPrimitive(42)))

        assertEquals(JsonPrimitive(42), state.resolvePointer("/counter/value"))
    }

    @Test
    fun testNullValueDeletesTheKey() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        state.apply(
            CreateSurface(
                "surf_1",
                "urn:catalog:1",
                dataModel =
                    buildJsonObject {
                        put(
                            "user",
                            buildJsonObject {
                                put("name", "Ada")
                                put("email", "ada@example.com")
                            },
                        )
                    },
            )
        )
        assertEquals(JsonPrimitive("ada@example.com"), state.resolvePointer("/user/email"))

        // A2UI deletes by writing an explicit null, and the key must go rather than become null.
        state.apply(UpdateDataModel("surf_1", "/user/email", JsonNull))

        assertNull(state.resolvePointer("/user/email"))
        assertEquals(
            JsonPrimitive("Ada"),
            state.resolvePointer("/user/name"),
            "sibling must survive",
        )
    }

    @Test
    fun testNullValueDeletesAKeyWrittenDirectly() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        state.apply(CreateSurface("surf_1", "urn:catalog:1"))

        state.apply(UpdateDataModel("surf_1", "/draft", JsonPrimitive("hello")))
        assertEquals(JsonPrimitive("hello"), state.resolvePointer("/draft"))

        state.apply(UpdateDataModel("surf_1", "/draft", JsonNull))
        assertNull(state.resolvePointer("/draft"))
    }

    @Test
    fun testRootPathReplacesTheWholeDataModel() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        state.apply(
            CreateSurface(
                "surf_1",
                "urn:catalog:1",
                dataModel = buildJsonObject { put("stale", "gone") },
            )
        )
        assertEquals(JsonPrimitive("gone"), state.resolvePointer("/stale"))

        state.apply(
            UpdateDataModel(
                "surf_1",
                UpdateDataModel.ROOT_PATH,
                buildJsonObject { put("fresh", buildJsonObject { put("value", 7) }) },
            )
        )

        assertNull(state.resolvePointer("/stale"), "a root write replaces, it does not merge")
        assertEquals(JsonPrimitive(7), state.resolvePointer("/fresh/value"))
    }

    @Test
    fun testWriteSupersedesDescendantKeys() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        state.apply(CreateSurface("surf_1", "urn:catalog:1"))

        state.apply(UpdateDataModel("surf_1", "/form/email", JsonPrimitive("stale@example.com")))
        assertEquals(JsonPrimitive("stale@example.com"), state.resolvePointer("/form/email"))

        // Replacing the parent must not leave the old leaf shadowing the new subtree.
        state.apply(
            UpdateDataModel(
                "surf_1",
                "/form",
                buildJsonObject { put("email", "fresh@example.com") },
            )
        )
        assertEquals(JsonPrimitive("fresh@example.com"), state.resolvePointer("/form/email"))
    }

    @Test
    fun testFormatStringInterpolation() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        val initialData = buildJsonObject {
            put(
                "user",
                buildJsonObject {
                    put("name", "Ada")
                },
            )
        }
        state.apply(CreateSurface("surf_1", "urn:catalog:1", dataModel = initialData))

        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:1"
                override val supportedComponentNames: Set<String> = emptySet()

                @androidx.compose.runtime.Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {}
            }

        val scope = RenderScope(state, renderer)

        // Mock a component node utilizing formatString call
        val componentJson = buildJsonObject {
            put("id", "label_1")
            put("component", "DsText")
            put(
                "text",
                buildJsonObject {
                    put("@call", "formatString")
                    put(
                        "args",
                        buildJsonObject {
                            put(
                                "format",
                                "Hello, \${/user/name}! You have \${/unread} unread messages.",
                            )
                        },
                    )
                },
            )
        }
        val node = ComponentNode("label_1", "DsText", componentJson)

        // Before adding /unread pointer, should interpolate to empty string
        assertEquals("Hello, Ada! You have  unread messages.", scope.string(node, "text"))

        // Update /unread path
        state.apply(UpdateDataModel("surf_1", "/unread", JsonPrimitive(5)))
        assertEquals("Hello, Ada! You have 5 unread messages.", scope.string(node, "text"))
    }

    @Test
    fun testStateRecompositionTrigger() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        val initialData = buildJsonObject {
            put("counter", 1)
        }
        state.apply(CreateSurface("surf_1", "urn:catalog:1", dataModel = initialData))

        // Read path reactively inside derivedStateOf
        val reactiveCount = derivedStateOf {
            val resolved = state.resolvePointer("/counter")
            (resolved as? JsonPrimitive)?.content?.toInt() ?: 0
        }

        assertEquals(1, reactiveCount.value)

        // Mutating the store path triggers derivedStateOf update
        state.apply(UpdateDataModel("surf_1", "/counter", JsonPrimitive(5)))
        assertEquals(5, reactiveCount.value)
    }

    @Test
    fun testShadowingRegressionLocalEditThenServerParentUpdate() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        val initialData = buildJsonObject {
            put(
                "form",
                buildJsonObject {
                    put("email", "a@b.c")
                },
            )
        }
        state.apply(CreateSurface("surf_1", "urn:catalog:1", dataModel = initialData))
        assertEquals(JsonPrimitive("a@b.c"), state.resolvePointer("/form/email"))

        // Simulate local two-way binding write
        state.dataModel["/form/email"] = JsonPrimitive("local@edit.com")
        assertEquals(JsonPrimitive("local@edit.com"), state.resolvePointer("/form/email"))

        // Server sends parent object update
        state.apply(
            UpdateDataModel(
                "surf_1",
                "/form",
                buildJsonObject { put("email", "server@update.com") },
            )
        )

        // Must resolve to the server's updated value, not the stale local edit
        assertEquals(JsonPrimitive("server@update.com"), state.resolvePointer("/form/email"))
    }

    @Test
    fun testDeleteRemovesKeyAndGetReturnsNull() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        state.apply(
            CreateSurface(
                "surf_1",
                "urn:catalog:1",
                dataModel =
                    buildJsonObject {
                        put(
                            "form",
                            buildJsonObject {
                                put("email", "a@b.c")
                                put("name", "Ada")
                            },
                        )
                    },
            )
        )

        state.dataModel.delete("/form/email")
        assertNull(state.dataModel["/form/email"])
        assertEquals(JsonPrimitive("Ada"), state.dataModel["/form/name"])
    }

    @Test
    fun testWritingUnrelatedPathPreservesDerivedState() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        state.apply(
            CreateSurface(
                "surf_1",
                "urn:catalog:1",
                dataModel =
                    buildJsonObject {
                        put("a", buildJsonObject { put("b", 1) })
                        put("c", 2)
                    },
            )
        )

        val cDerived = state.dataModel.derived("/c")
        assertEquals(JsonPrimitive(2), cDerived.value)

        // Mutating unrelated path /a/b
        state.dataModel["/a/b"] = JsonPrimitive(42)
        assertEquals(JsonPrimitive(42), state.dataModel["/a/b"])
        assertEquals(JsonPrimitive(2), cDerived.value)
    }

    @Test
    fun testSendDataModelExposesFullTreeMatchingSchema() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        val initialData = buildJsonObject {
            put(
                "user",
                buildJsonObject {
                    put("name", "Ada")
                    put("active", true)
                },
            )
            put("count", 10)
        }
        state.apply(
            CreateSurface(
                "surf_1",
                "urn:catalog:1",
                sendDataModel = true,
                dataModel = initialData,
            )
        )

        assertTrue(state.sendDataModel)
        assertEquals(initialData, state.dataModel.root)
    }

    // #374: malformed pointer writes are refused and leave the tree untouched.

    private fun pointerModel() =
        DataModel(
            Json.parseToJsonElement(
                """{"user":{"name":"Ada","nick":null},"items":["a","b","c"],"rows":[{"n":1}]}"""
            ) as JsonObject
        )

    private fun assertRefused(
        pointer: String,
        reason: String,
        value: JsonElement = JsonPrimitive("x"),
    ) {
        val model = pointerModel()
        val before = model.root
        val thrown =
            assertFailsWith<IllegalArgumentException>("set $pointer") { model[pointer] = value }
        assertTrue(thrown.message!!.contains(reason), "$pointer: ${thrown.message}")
        assertSame(before, model.root, "$pointer left the tree untouched")
        assertEquals(
            thrown.message,
            pointerModel().trySet(pointer, value),
            "trySet gives the same reason without throwing",
        )
    }

    @Test
    fun aWriteThroughAPrimitiveIsRefused() {
        assertRefused("/user/name/first", "Cannot set path")
        assertRefused("/items/0/foo", "Cannot set path")
        assertRefused("/user/name/first/deeper", "Cannot set path")
        assertRefused("/user/name/first", "Cannot set path", JsonNull)
    }

    @Test
    fun aNonCanonicalSegmentUnderAListIsRefused() {
        for (pointer in
            listOf(
                "/items/foo",
                "/items/foo/bar",
                "/items/01",
                "/items/-1",
                "/items/+1",
                "/items/-",
                "/items/1.0",
                "/rows/00/n",
            )) {
            assertRefused(pointer, "non-numeric segment")
        }
        assertRefused("/items/01", "non-numeric segment", JsonNull)
    }

    @Test
    fun aRefusalQuotesABoundedPartOfThePointer() {
        val reason = pointerModel().trySet("/items/" + "z".repeat(5000), JsonPrimitive(1))
        assertNotNull(reason)
        assertTrue(reason.length < 300, "reason is ${reason.length} characters")

        for (pointer in
            listOf("/user/name/x\nAnySDUI: [FORGED] line", "/items/x\r\n\u2028forged")) {
            val forged = assertNotNull(pointerModel().trySet(pointer, JsonPrimitive(1)), pointer)
            assertTrue(
                forged.none { it.isISOControl() || it == '\u2028' || it == '\u2029' },
                forged,
            )
        }
    }

    @Test
    fun anIndexTooLargeToAddressUnderAListIsRefused() {
        assertRefused("/items/99999999999", "Cannot set path")
        assertRefused("/items/99999999999", "Cannot set path", JsonNull)
    }

    /**
     * #476: one write may add at most [DataModel.MAX_LIST_GROWTH] list items, over all the lists on
     * its path. No list index is above [DataModel.MAX_LIST_INDEX], so it takes ten lists.
     */
    @Test
    fun aWriteThatWouldGrowListsPastTheBoundIsRefused() {
        val grow = "would add more than 100000 list items"
        val ten = "/10000".repeat(10)
        assertRefused("/fresh$ten", grow)
        assertRefused("/user/nick$ten", grow)
        assertRefused("/items" + "/10000".repeat(10), grow)
        // One more than the bound: nine lists of 10 001 items and one of 9 992.
        assertRefused("/fresh" + "/10000".repeat(9) + "/9991", grow)
        // Off the tree a segment is an index wherever toIntOrNull reads one, sign and leading zero
        // included.
        assertRefused("/fresh" + "/+10000".repeat(10), grow)
        assertRefused("/fresh" + "/010000".repeat(10), grow)

        val empty = DataModel(buildJsonObject { putJsonArray("empty") {} })
        val before = empty.root
        assertTrue(grow in empty.trySet("/empty$ten", JsonPrimitive("x")).orEmpty())
        assertSame(before, empty.root)
    }

    @Test
    fun aWriteThatGrowsListsUpToTheBoundIsMade() {
        val model = pointerModel()
        // 9 lists of 10 001 items and one of 9 991 add exactly 100 000.
        val atTheBound = "/fresh" + "/10000".repeat(9) + "/9990"
        assertNull(model.trySet(atTheBound, JsonPrimitive("x")))
        assertEquals(JsonPrimitive("x"), model[atTheBound])

        // A null never pads, so it is not judged: far past the end it still changes nothing.
        val before = model.root
        assertNull(model.trySet("/items/2000000000", JsonNull))
        assertSame(before, model.root)
    }

    /** #1205: no write creates a list item above [DataModel.MAX_LIST_INDEX]; upstream's limit. */
    @Test
    fun aWriteThatWouldCreateAListIndexAboveTheBoundIsRefused() {
        val high = "a list index above 10000"
        assertRefused("/items/10001", high)
        assertRefused("/items/999999999", high)
        assertRefused("/items/10001/name", high)
        assertRefused("/fresh/10001", high)
        assertRefused("/fresh/10000000", high)
        assertRefused("/fresh/10000000/field", high)
        assertRefused("/user/nick/10001", high)
        assertRefused("/fresh/+10001", high)
        assertRefused("/rows/0/new/x/10001", high)

        val model = pointerModel()
        assertNull(model.trySet("/items/10000", JsonPrimitive("max")))
        assertEquals(JsonPrimitive("max"), model["/items/10000"])
        assertEquals(10_001, (model["/items"] as JsonArray).size)
        val full = model.root
        assertTrue(high in assertNotNull(model.trySet("/items/10001", JsonPrimitive("x"))))
        assertSame(full, model.root)
        // An item that exists is written at any index; a null is never judged.
        assertNull(model.trySet("/fresh/10000", JsonPrimitive("x")))
        assertNull(model.trySet("/items/10001", JsonNull))
        assertNull(model.trySet("/items/10000", JsonPrimitive("again")))
    }

    /** #711, #724: a write's pointer may have at most [DataModel.MAX_TREE_DEPTH] segments. */
    @Test
    fun aPointerDeeperThanTheBoundIsRefused() {
        val deep = "more than 50 segments"
        assertRefused("/a".repeat(51), deep)
        assertRefused("/a".repeat(51), deep, JsonNull)
        assertRefused("/rows/0" + "/a".repeat(49), deep)
    }

    private fun nested(levels: Int, list: Boolean = false): JsonElement {
        var value: JsonElement = JsonPrimitive(1)
        repeat(levels) {
            value = if (list) JsonArray(listOf(value)) else JsonObject(mapOf("k" to value))
        }
        return value
    }

    /**
     * #724: the segments of the pointer plus the levels the value nests are at most
     * [DataModel.MAX_TREE_DEPTH].
     */
    @Test
    fun aValueThatWouldNestPastTheBoundIsRefusedWithNothingChanged() {
        val deep = "deeper than 50 levels"
        // The deepest accepted pointer holds a value that nests nothing.
        assertRefused("/a".repeat(50), deep, nested(1))
        assertRefused("/a".repeat(50), deep, JsonArray(emptyList()))
        assertRefused("/a".repeat(46), deep, nested(5))
        assertRefused("/a".repeat(46), deep, nested(5, list = true))
        assertRefused("/rows/0/n", deep, nested(48))
        assertRefused("", deep, nested(51))
        assertRefused(
            "/user",
            deep,
            JsonObject(mapOf("shallow" to JsonPrimitive(1), "deep" to nested(50))),
        )
        // A root value that is no object is wrapped in one, and a final index pads empty items
        // before it: one level each.
        assertRefused("", deep, nested(50, list = true))
        assertRefused("/a".repeat(49) + "/5", deep)

        val model = pointerModel()
        assertNull(model.trySet("/a".repeat(46), nested(4)))
        assertNull(model.trySet("/b".repeat(46), nested(4, list = true)))
        assertNull(model.trySet("/rows/0/n", nested(47)))
        assertNull(model.trySet("/c".repeat(49) + "/0", JsonPrimitive("x")), "index 0 pads nothing")
        assertNull(model.trySet("/d".repeat(48) + "/5", JsonPrimitive("x")))
        assertNull(model.trySet("/c".repeat(49) + "/5", JsonNull), "a null pads nothing")
        // At the last level the rule is exact: only a write that pads is refused. Item 1 of
        // an existing list, the item that appends, and a numeric key of an object pad nothing.
        assertNull(
            model.trySet("/e".repeat(49), JsonArray(listOf(JsonPrimitive(1), JsonPrimitive(2))))
        )
        assertNull(model.trySet("/e".repeat(49) + "/0", JsonPrimitive("x")))
        assertNull(model.trySet("/e".repeat(49) + "/1", JsonPrimitive("x")), "item 1 exists")
        assertWithinTheBound(model)
        assertNull(
            model.trySet("/e".repeat(49) + "/2", JsonPrimitive("x")),
            "index == size appends",
        )
        assertWithinTheBound(model)
        assertEquals(3, (model["/e".repeat(49)] as JsonArray).size)
        val before = model.root
        assertTrue(deep in assertNotNull(model.trySet("/e".repeat(49) + "/4", JsonPrimitive("x"))))
        assertSame(before, model.root, "index size + 1 would pad")

        assertNull(model.trySet("/f".repeat(49), JsonObject(mapOf("7" to JsonPrimitive(1)))))
        assertNull(model.trySet("/f".repeat(49) + "/7", JsonPrimitive("x")), "a key, not an index")
        assertNull(model.trySet("/f".repeat(49) + "/8", JsonPrimitive("x")), "a missing key")
        assertEquals(JsonPrimitive("x"), model["/f".repeat(49) + "/8"])
        assertWithinTheBound(model)

        // Under a list the write creates, an index above 0 pads, however it is spelled.
        assertNull(model.trySet("/g".repeat(49) + "/+0", JsonPrimitive("x")))
        assertWithinTheBound(model)
        for (index in listOf("/05", "/+5", "/5")) {
            val unchanged = model.root
            val reason = assertNotNull(model.trySet("/h".repeat(49) + index, JsonPrimitive("x")))
            assertTrue(deep in reason, "$index: $reason")
            assertSame(unchanged, model.root)
        }

        // The last level a JSON null: the write replaces it with a list, padded up to the index.
        fun nullAtTheLastLevel(): DataModel {
            var holder: JsonElement = JsonObject(mapOf("n" to JsonNull))
            repeat(48) { holder = JsonObject(mapOf("k" to holder)) }
            return DataModel(holder as JsonObject)
        }
        val underNull = nullAtTheLastLevel()
        assertNull(underNull.trySet("/k".repeat(48) + "/n/0", JsonPrimitive("x")))
        assertWithinTheBound(underNull)
        val stillNull = nullAtTheLastLevel()
        val held = stillNull.root
        assertTrue(
            deep in assertNotNull(stillNull.trySet("/k".repeat(48) + "/n/5", JsonPrimitive("x")))
        )
        assertSame(held, stillNull.root)
        assertNull(model.trySet("", nested(49, list = true)))
        assertNull(model.trySet("", nested(50)))
    }

    private fun assertWithinTheBound(model: DataModel) {
        assertFalse(DataModel.nestsDeeperThan(model.root, DataModel.MAX_TREE_DEPTH))
    }

    /**
     * #707: a padding check that reads only the pointer refused writes that pad nothing; inside an
     * explicit snapshot and for padding above the last level the rules are the same.
     */
    @Test
    fun theDepthRulesHoldInsideAnExplicitSnapshotAndForIntermediatePadding() {
        val deep = "deeper than 50 levels"
        val model = pointerModel()
        // The padding is at level 2; the value goes on down, so nothing is pushed past the bound.
        assertNull(model.trySet("/p/5" + "/a".repeat(48), JsonPrimitive("x")))
        assertWithinTheBound(model)

        assertNull(
            model.trySet("/e".repeat(49), JsonArray(listOf(JsonPrimitive(1), JsonPrimitive(2))))
        )
        androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
            val before = model.root
            assertTrue(deep in assertNotNull(model.trySet("/a".repeat(50), nested(1))))
            assertSame(before, model.root)
            assertTrue(
                deep in assertNotNull(model.trySet("/a".repeat(49) + "/5", JsonPrimitive(1)))
            )
            assertSame(before, model.root)
            assertNull(model.trySet("/e".repeat(49) + "/1", JsonPrimitive("x")))
            assertWithinTheBound(model)
        }
        assertEquals(JsonPrimitive("x"), model["/e".repeat(49) + "/1"])
    }

    @Test
    fun anUpdateDataModelThatWouldNestPastTheBoundIsReportedAtThePath() {
        val host = SurfaceHost()
        host.apply(CreateSurface("s"))
        val before = host.surfaces.getValue("s").dataModel.root

        host.apply(UpdateDataModel("s", "/a".repeat(50), nested(1)))

        val error = host.emittedErrors.single() as dev.fediim.anysdui.protocol.A2uiError.Validation
        assertEquals(dev.fediim.anysdui.protocol.A2uiError.VALIDATION_FAILED, error.code)
        assertEquals("/path", error.path)
        assertEquals(dev.fediim.anysdui.protocol.A2uiError.INVALID_VALUE, error.detailCode)
        assertSame(before, host.surfaces.getValue("s").dataModel.root)
    }

    /** #707: a `createSurface` data model deeper than the bound is dropped, whoever applies it. */
    @Test
    fun aCreateSurfaceDataModelDeeperThanTheBoundIsDropped() {
        val root = buildJsonObject {
            put("id", "root")
            put("component", "Leaf")
        }
        for (mode in listOf(ValidationMode.STRICT, ValidationMode.LENIENT)) {
            val host = SurfaceHost(validationMode = mode)
            host.apply(
                CreateSurface("s", components = listOf(root), dataModel = nested(51) as JsonObject)
            )
            val surface = host.surfaces.getValue("s")
            assertEquals(setOf("root"), surface.components.keys.toSet(), "$mode")
            assertEquals(JsonObject(emptyMap()), surface.dataModel.root, "$mode")
            val error =
                host.emittedErrors.single() as dev.fediim.anysdui.protocol.A2uiError.Validation
            assertEquals(
                Triple(
                    dev.fediim.anysdui.protocol.A2uiError.VALIDATION_FAILED,
                    "/dataModel",
                    dev.fediim.anysdui.protocol.A2uiError.DATA_WRITE_REJECTED,
                ),
                Triple(error.code, error.path, error.detailCode),
                "$mode",
            )

            val atTheBound = SurfaceHost(validationMode = mode)
            atTheBound.apply(CreateSurface("s", dataModel = nested(50) as JsonObject))
            assertEquals(nested(50), atTheBound.surfaces.getValue("s").dataModel.root, "$mode")
            assertEquals(emptyList(), atTheBound.emittedErrors.toList(), "$mode")
        }

        val state = SurfaceState("s", "urn:catalog:1")
        val diagnostics = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
        try {
            state.apply(
                CreateSurface(
                    "s",
                    catalogId = "urn:catalog:1",
                    dataModel = nested(51) as JsonObject,
                )
            )
        } finally {
            SduiDiagnostics.handler = original
        }
        assertEquals(JsonObject(emptyMap()), state.dataModel.root)
        // A host-less state reports the drop once, in place of the host's error.
        assertEquals(1, diagnostics.size, "$diagnostics")
        assertTrue("nests deeper than 50 levels" in diagnostics.single(), diagnostics.single())
    }

    @Test
    fun aPointerAtTheBoundIsWrittenReadAndDeleted() {
        val model = pointerModel()
        val pointer = "/a".repeat(50)
        assertNull(model.trySet(pointer, JsonPrimitive("x")))
        assertEquals(JsonPrimitive("x"), model[pointer])
        assertNull(
            model.trySet("$pointer/", JsonPrimitive("y")),
            "a trailing slash adds no segment",
        )
        assertEquals(JsonPrimitive("y"), model[pointer])
        model.delete(pointer)
        assertNull(model[pointer])
    }

    @Test
    fun writesTheRulesDoNotCoverAreStillAccepted() {
        val model = pointerModel()
        model["/user/nick/short"] = JsonPrimitive("A")
        assertEquals(
            JsonPrimitive("A"),
            model["/user/nick/short"],
            "an explicit null on the way counts as absent",
        )
        model["/fresh/0"] = JsonPrimitive("first")
        assertEquals(
            Json.parseToJsonElement("""["first"]"""),
            model["/fresh"],
            "a missing key before an index becomes a list",
        )
        model["/items/4"] = JsonPrimitive("e")
        assertEquals(
            5,
            (model["/items"] as kotlinx.serialization.json.JsonArray).size,
            "an index past the end pads",
        )
        model["/user/name"] = buildJsonObject { put("first", "Ada") }
        assertEquals(
            JsonPrimitive("Ada"),
            model["/user/name/first"],
            "a primitive at the final segment is replaced",
        )
        assertNull(model.trySet("/rows/0/n", JsonPrimitive(2)))
    }

    @Test
    fun aTrailingSlashIsTheSamePointer() {
        val model = DataModel()
        model["/foo/"] = JsonPrimitive("bar")
        assertEquals(buildJsonObject { put("foo", "bar") }, model.root)
        assertEquals(JsonPrimitive("bar"), model["/foo/"])
        assertEquals(listOf("foo"), DataModel.decodePointer("/foo/"))
        assertEquals(emptyList(), DataModel.decodePointer("//"))
        assertEquals(listOf("foo"), DataModel.decodePointer("/foo//"))
        assertEquals(listOf("a", "b"), DataModel.decodePointer("//a///b//"))
        assertEquals(emptyList(), DataModel.decodePointer("/"))
    }

    @Test
    fun emptySegmentsCollapseOnReadAndWrite() {
        val model = DataModel()
        model["//a///b//"] = JsonPrimitive("val")
        assertEquals(buildJsonObject { putJsonObject("a") { put("b", "val") } }, model.root)
        assertEquals(JsonPrimitive("val"), model["/a/b"])
        assertEquals(JsonPrimitive("val"), model["//a///b//"])
        assertEquals(model.root, model["///"])
    }

    @Test
    fun aPointerWithAForbiddenSegmentIsRefusedOnWriteAndRead() {
        for (segment in listOf("__proto__", "constructor", "prototype")) {
            val model = pointerModel()
            val before = model.root
            assertTrue("Forbidden path segment" in model.trySet("/user/$segment/x", JsonNull)!!)
            assertSame(before, model.root)
            assertFailsWith<IllegalArgumentException> { model.getOrThrow("/$segment/x") }
            assertNull(model["/user/$segment/x"], "get stays total")
        }
    }

    @Test
    fun aListIndexHasNoLeadingZeroOnRead() {
        val model = pointerModel()
        assertEquals(JsonPrimitive("b"), model["/items/1"])
        assertNull(model["/items/01"])
        assertNull(model["/items/+1"])
        model.delete("/items/01")
        assertEquals(3, (model["/items"] as JsonArray).size)
    }

    @Test
    fun aListIndexPastTheEndPadsWithNull() {
        val model = DataModel()
        model["/data/lists/2/value"] = JsonPrimitive(42)
        assertEquals(
            Json.parseToJsonElement("""[null, null, {"value": 42}]"""),
            model["/data/lists"],
        )
    }

    @Test
    fun aWriteBelowAPrimitiveRootIsRefusedAndTheRootReadsAsThePrimitive() {
        val model = DataModel()
        model["/"] = JsonPrimitive(1)
        assertEquals(JsonPrimitive(1), model["/"])
        assertTrue("Cannot set path" in model.trySet("/a", JsonPrimitive(2))!!)
        assertEquals(JsonPrimitive(1), model["/"])
        model["/"] = JsonPrimitive(false)
        assertEquals(JsonPrimitive(false), model["/"])
        assertTrue("Cannot set path" in model.trySet("/a", JsonPrimitive(2))!!)
        model["/"] = buildJsonObject { put("k", 1) }
        assertNull(model.trySet("/a", JsonPrimitive(2)))
    }

    @Test
    fun nullKeepsAListSlotAndRemovesAnObjectMember() {
        val model = pointerModel()
        model["/items/1"] = JsonNull
        assertEquals(Json.parseToJsonElement("""["a",null,"c"]"""), model["/items"])

        val before = model.root
        model["/items/9"] = JsonNull
        assertSame(before, model.root, "no slot past the end, so nothing to null and no padding")

        model["/user/name"] = JsonNull
        assertFalse((model["/user"] as JsonObject).containsKey("name"))

        model.delete("/items/1")
        assertEquals(
            Json.parseToJsonElement("""["a","c"]"""),
            model["/items"],
            "delete still removes and shifts",
        )
    }

    private fun assertWriteChangesNothing(label: String, model: DataModel, write: () -> Unit) {
        val snapshots = androidx.compose.runtime.snapshots.Snapshot
        snapshots.sendApplyNotifications()
        var stateWrites = 0
        val handle = snapshots.registerGlobalWriteObserver { stateWrites++ }
        val before = model.root
        try {
            write()
        } finally {
            handle.dispose()
        }
        assertSame(before, model.root, label)
        assertEquals(0, stateWrites, "$label notified a reader")
    }

    @Test
    fun anEqualWriteKeepsTheRootAndNotifiesNoReader() {
        val model = pointerModel()
        assertWriteChangesNothing("same value", model) {
            model["/user/name"] = JsonPrimitive("Ada")
        }
        assertWriteChangesNothing("same nested value", model) {
            model["/rows/0"] = Json.parseToJsonElement("""{"n":1}""")
        }
        assertWriteChangesNothing("equal root replacement", model) {
            model[""] = Json.parseToJsonElement(model.root.toString())
        }
        assertWriteChangesNothing("missing nested delete", model) { model.delete("/user/x/y") }
        assertWriteChangesNothing("missing list delete", model) { model.delete("/items/9/y") }
        model["/items/1"] = JsonNull
        assertWriteChangesNothing("null over a null list slot", model) {
            model["/items/1"] = JsonNull
        }
        // reset still invalidates every reader (its documented contract); only the root is kept.
        val beforeReset = model.root
        model.reset(Json.parseToJsonElement(model.root.toString()) as JsonObject)
        assertSame(beforeReset, model.root, "equal reset")
        val wrapped = DataModel()
        wrapped[""] = JsonPrimitive(5)
        assertWriteChangesNothing("equal wrapped primitive root", wrapped) {
            wrapped[""] = JsonPrimitive(5)
        }
        val empty = DataModel()
        assertWriteChangesNothing("clearing an empty root", empty) { empty.delete("") }
        assertWriteChangesNothing("null root on an empty root", empty) { empty[""] = JsonNull }
    }

    @Test
    fun nullRemovesAnObjectMemberThatHoldsNull() {
        val model = pointerModel()
        assertTrue((model["/user"] as JsonObject).containsKey("nick"))
        model["/user/nick"] = JsonNull
        assertFalse((model["/user"] as JsonObject).containsKey("nick"))
    }

    // L2 of #1745: the state's policy is referential, so equal but distinct roots conflict.
    @Test
    fun twoSnapshotsThatWriteTheSameValueConflictOnTheSecondApply() {
        val model = pointerModel()
        val first = androidx.compose.runtime.snapshots.Snapshot.takeMutableSnapshot()
        val second = androidx.compose.runtime.snapshots.Snapshot.takeMutableSnapshot()
        first.enter { model["/user/name"] = JsonPrimitive("Bo") }
        second.enter { model["/user/name"] = JsonPrimitive("Bo") }
        assertTrue(first.apply().succeeded)
        assertFalse(second.apply().succeeded)
        first.dispose()
        second.dispose()
    }
}
