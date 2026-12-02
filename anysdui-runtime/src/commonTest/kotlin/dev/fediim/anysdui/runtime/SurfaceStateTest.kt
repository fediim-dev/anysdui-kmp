package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ThemeMode
import kotlin.test.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class SurfaceStateTest {

    @Test
    fun testCreateSurface() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        assertNull(state.rootComponentId)
        assertTrue(state.components.isEmpty())

        val componentsList =
            listOf(
                buildJsonObject {
                    put("id", "root")
                    put("component", "DsRow")
                    put("content", "child_1")
                },
                buildJsonObject {
                    put("id", "child_1")
                    put("component", "DsText")
                    put("text", "Hello")
                },
            )

        state.apply(CreateSurface("surf_1", "urn:catalog:1", components = componentsList))

        assertEquals("root", state.rootComponentId)
        assertEquals(2, state.components.size)
        val rootNode = state.components["root"]
        assertNotNull(rootNode)
        assertEquals("DsRow", rootNode.component)
        assertEquals(
            "child_1",
            rootNode["content"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content },
        )
    }

    @Test
    fun testUpdateComponents() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        val initialComponents =
            listOf(
                buildJsonObject {
                    put("id", "root")
                    put("component", "DsRow")
                }
            )
        state.apply(CreateSurface("surf_1", "urn:catalog:1", components = initialComponents))

        val updatedComponents =
            listOf(
                buildJsonObject {
                    put("id", "root")
                    put("component", "DsColumn")
                },
                buildJsonObject {
                    put("id", "child")
                    put("component", "DsText")
                },
            )
        state.apply(UpdateComponents("surf_1", components = updatedComponents))

        assertEquals("root", state.rootComponentId)
        assertEquals(2, state.components.size)
        assertEquals("DsColumn", state.components["root"]?.component)
        assertEquals("DsText", state.components["child"]?.component)
    }

    @Test
    fun testDeleteSurface() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        val componentsList =
            listOf(
                buildJsonObject {
                    put("id", "root")
                    put("component", "DsRow")
                }
            )
        state.apply(CreateSurface("surf_1", "urn:catalog:1", components = componentsList))
        assertNotNull(state.rootComponentId)

        state.apply(DeleteSurface("surf_1"))

        assertNull(state.rootComponentId)
        assertTrue(state.components.isEmpty())
    }

    @Test
    fun testCatalogIdFollowsAReappliedCreateSurface() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        state.apply(CreateSurface("surf_1", "urn:catalog:2"))
        assertEquals("urn:catalog:2", state.catalogId)
        state.apply(CreateSurface("surf_1", null))
        assertNull(state.catalogId)
        state.apply(CreateSurface("other_surface", "urn:catalog:3"))
        assertNull(state.catalogId, "a createSurface for another surface is ignored")
    }

    // #462: a state fed without a host runs the host's agent-theme checks itself.

    private fun themed(theme: JsonElement) =
        CreateSurface(
            "surf_1",
            "urn:catalog:1",
            metadata =
                A2uiMetadata(
                    extensions = buildJsonObject { put(CreateSurface.ANYSDUI_THEME, theme) }
                ),
        )

    /**
     * Applies [message] to a state with no host and returns it with the diagnostics the call
     * reported.
     */
    private fun applied(
        message: CreateSurface,
        state: SurfaceState = SurfaceState("surf_1", "urn:catalog:1"),
    ): Pair<SurfaceState, List<String>> {
        val diagnostics = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
        try {
            state.apply(message)
        } finally {
            SduiDiagnostics.handler = original
        }
        return state to diagnostics
    }

    @Test
    fun testAStateWithoutAHostAppliesAThemeAtItsCapAndDropsOneOverIt() {
        val theme = buildJsonObject { put("mode", "dark") }
        val cap = theme.toString().length

        val (atCap, quiet) =
            applied(themed(theme), SurfaceState("surf_1", "urn:catalog:1", maxThemeChars = cap))
        assertEquals(ThemeMode.DARK, atCap.theme?.mode)
        assertTrue(quiet.isEmpty(), "$quiet")

        val (overCap, report) =
            applied(themed(theme), SurfaceState("surf_1", "urn:catalog:1", maxThemeChars = cap - 1))
        assertNull(overCap.theme, "one character over the cap drops the theme, not the surface")
        assertEquals(1, report.size, "$report")
        assertTrue(
            "agent theme is dropped" in report.single() && "'surf_1'" in report.single(),
            "$report",
        )
    }

    @Test
    fun testAStateWithoutAHostDropsAThemeOverTheDefaultCap() {
        val secret = "s3cr3t-" + "x".repeat(SurfaceHost.DEFAULT_MAX_THEME_CHARS)
        val (state, report) =
            applied(
                themed(
                    buildJsonObject {
                        put("mode", "dark")
                        put("blob", secret)
                    }
                )
            )
        assertNull(state.theme)
        assertTrue(
            report.single().length < 300 && "s3cr3t" !in report.single(),
            "the report is bounded and carries no theme content",
        )
    }

    @Test
    fun testAStateWithoutAHostDropsAThemeThatFailsValidation() {
        val bad = buildJsonObject {
            put("mode", "dark")
            put("colors", buildJsonObject { put("badColor", "not_a_hex_color") })
        }
        val (state, report) = applied(themed(bad))
        assertNull(state.theme, "an invalid agent theme is not applied")
        assertTrue("/metadata/extensions/anysdui_theme/" in report.single(), "$report")
        assertTrue(
            "not_a_hex_color" !in report.single(),
            "the report names where, never the value: $report",
        )

        val (notAnObject, second) = applied(themed(JsonPrimitive("dark")))
        assertNull(notAnObject.theme)
        assertEquals(1, second.size, "$second")

        val (plain, none) = applied(CreateSurface("surf_1", "urn:catalog:1"))
        assertNull(plain.theme)
        assertTrue(none.isEmpty(), "no theme, no report: $none")
    }

    @Test
    fun testAStateItsHostCreatesTakesTheHostsCap() {
        val host = SurfaceHost(maxThemeChars = 1_000_000)
        host.apply(themed(buildJsonObject { put("mode", "dark") }))
        val surface = assertNotNull(host.getSurface("surf_1"), "${host.emittedErrors}")
        assertEquals(ThemeMode.DARK, surface.theme?.mode)
        assertEquals(
            1_000_000,
            surface.maxThemeChars,
            "the state must not drop, under its default cap, a theme its host accepted",
        )
        assertEquals(
            SurfaceHost.DEFAULT_MAX_THEME_CHARS,
            SurfaceState("surf_1", "urn:catalog:1").maxThemeChars,
        )
    }

    // --- #1579: the surface and component metadata accessors --------------------------------

    private fun md(vararg entries: Pair<String, JsonElement>) =
        A2uiMetadata(JsonObject(mapOf(*entries)))

    private fun one(value: Int) = JsonPrimitive(value)

    private fun comp(id: String, text: String = "t", metadata: A2uiMetadata? = null) =
        buildJsonObject {
            put("id", id)
            put("component", "DsText")
            put("text", text)
            if (metadata != null)
                put(
                    "@metadata",
                    buildJsonObject {
                        put("extensions", metadata.extensions!!)
                    },
                )
        }

    private fun SurfaceState.changes(): MutableList<Pair<String?, A2uiMetadata?>> {
        val seen = mutableListOf<Pair<String?, A2uiMetadata?>>()
        onMetadataChanged { id, value -> seen.add(id to value) }
        return seen
    }

    private fun created(vararg components: JsonObject) =
        SurfaceState("s", "urn:c").also {
            it.apply(CreateSurface("s", "urn:c", components = components.toList()))
        }

    private fun nested(levels: Int): JsonElement {
        var value: JsonElement = JsonPrimitive("leaf")
        repeat(levels) { value = buildJsonObject { put("k", value) } }
        return value
    }

    @Test
    fun surfaceMetadataIsCopiedComparedAndNotifiedOnce() {
        val state = SurfaceState("s", "urn:c")
        val seen = state.changes()
        val inner = mutableMapOf<String, JsonElement>("n" to one(1))
        val outer = mutableMapOf<String, JsonElement>("com_example" to JsonObject(inner))

        state.setMetadata(A2uiMetadata(JsonObject(outer)))
        inner["n"] = one(2)
        outer["other"] = one(3)

        assertEquals(md("com_example" to buildJsonObject { put("n", 1) }), state.metadata)
        assertEquals(1, seen.size)
        state.setMetadata(md("com_example" to buildJsonObject { put("n", 1) }))
        state.setExtension("com_example", buildJsonObject { put("n", 1) })
        assertEquals(1, seen.size, "an equal value notifies no one")
        assertNull(seen.single().first)
    }

    @Test
    fun surfaceMetadataRefusalsThrowKeepTheValueAndEchoTheKey() {
        val state = SurfaceState("s", "urn:c")
        state.setExtension("com_example", one(1))
        val seen = state.changes()
        val tooMany = JsonObject((0..16).associate { "k$it" to one(it) })
        val oversized = JsonPrimitive("a".repeat(MAX_SURFACE_EXTENSION_CHARS + 1))
        val faults =
            mapOf(
                "com-example" to md("com-example" to one(1)),
                "@x" to md("@x" to one(1)),
                "k16" to A2uiMetadata(tooMany),
                "big" to md("big" to oversized),
                "deep" to md("deep" to nested(MAX_JSON_DEPTH + 1)),
            )
        for ((key, fault) in faults) {
            val thrown = assertFailsWith<IllegalArgumentException>(key) { state.setMetadata(fault) }
            if (key != "k16") assertTrue(key in thrown.message.orEmpty(), "$key: ${thrown.message}")
        }
        assertFailsWith<IllegalArgumentException> { state.setExtension("com-example", one(1)) }
        assertEquals(md("com_example" to one(1)), state.metadata)
        assertEquals(0, seen.size)
        state.setMetadata(md("deep" to nested(MAX_JSON_DEPTH)))
        assertEquals(1, seen.size)
    }

    @Test
    fun theLastExtensionRemovedLeavesNullAndJsonNullIsAValue() {
        val state = SurfaceState("s", "urn:c")
        state.setExtension("com_example", JsonNull)
        assertEquals(JsonNull, state.metadata?.extensions?.get("com_example"))
        state.removeExtension("absent_key")
        state.removeExtension("com_example")
        assertNull(state.metadata)
        state.setMetadata(A2uiMetadata(JsonObject(emptyMap())))
        assertNull(state.metadata)
    }

    @Test
    fun aThemedSurfaceStillAcceptsFurtherEditsOfWhatItReceived() {
        val host = SurfaceHost()
        val colors = buildJsonObject {
            repeat(200) {
                put(
                    "colour_token_with_a_long_name_$it",
                    buildJsonObject { put("light", "#FF000000") },
                )
            }
        }
        val theme = buildJsonObject { put("colors", colors) }
        assertTrue(theme.toString().length > 9_000)
        val vendor = JsonObject((1..16).associate { "ext_$it" to JsonPrimitive("a".repeat(4_050)) })
        host.apply(
            CreateSurface(
                "s",
                "urn:c",
                metadata =
                    A2uiMetadata(JsonObject(vendor + (CreateSurface.ANYSDUI_THEME to theme))),
            )
        )
        val state = assertNotNull(host.getSurface("s"), "${host.emittedErrors}")
        assertNotNull(state.theme, "${host.emittedErrors}")
        assertEquals(17, state.metadata?.extensions?.size)

        state.setExtension("ext_1", JsonPrimitive("b"))
        state.removeExtension("ext_2")
        state.setExtension("ext_2", JsonPrimitive("c"))
        assertFailsWith<IllegalArgumentException> { state.setExtension("ext_17", one(1)) }
        assertEquals(17, state.metadata?.extensions?.size)
    }

    @Test
    fun aListenerMayCloseItselfAndASetterInsideItIsDeliveredAfterTheCurrentCall() {
        val state = SurfaceState("s", "urn:c")
        val log = mutableListOf<String>()
        var handle: AutoCloseable? = null
        var depth = 0
        handle = state.onMetadataChanged { _, value ->
            depth++
            log.add("start ${value?.extensions?.keys}")
            if (value?.extensions?.keys == setOf("first")) {
                state.setExtension("second", one(2))
                assertEquals(1, depth, "the nested write waits for this call to return")
            }
            log.add("end ${value?.extensions?.keys}")
            depth--
            if (value?.extensions?.keys == setOf("first", "second")) handle?.close()
        }
        val other = state.changes()

        state.setExtension("first", one(1))
        assertEquals(
            listOf(
                "start [first]",
                "end [first]",
                "start [first, second]",
                "end [first, second]",
            ),
            log,
        )
        state.setExtension("third", one(3))
        assertEquals(4, log.size, "a closed listener is not called again")
        assertEquals(3, other.size)
    }

    @Test
    fun anUnknownComponentIdThrowsAndComponentSettersWork() {
        val state = created(comp("root"))
        val seen = state.changes()
        assertFailsWith<IllegalArgumentException> {
            state.setComponentExtension("nope", "k", one(1))
        }
        assertFailsWith<IllegalArgumentException> { state.setComponentMetadata("nope", null) }
        assertFailsWith<IllegalArgumentException> { state.removeComponentExtension("nope", "k") }
        assertFailsWith<IllegalArgumentException> {
            state.setComponentExtension("root", "com-bad", one(1))
        }
        assertNull(state.componentMetadata("root"))

        state.setComponentExtension("root", "com_example", one(1))
        assertEquals(md("com_example" to one(1)), state.componentMetadata("root"))
        // The surface theme exemption does not apply to a component.
        assertFailsWith<IllegalArgumentException> {
            state.setComponentMetadata(
                "root",
                A2uiMetadata(
                    JsonObject(
                        (0..15).associate { "k$it" to one(it) } +
                            (CreateSurface.ANYSDUI_THEME to one(0))
                    )
                ),
            )
        }
        state.removeComponentExtension("root", "com_example")
        assertNull(state.componentMetadata("root"))
        assertEquals(
            listOf<Pair<String?, A2uiMetadata?>>(
                "root" to md("com_example" to one(1)),
                "root" to null,
            ),
            seen,
        )
    }

    @Test
    fun aMetadataOnlyUpdateKeepsTheNodeAndNotifiesOnce() {
        val state = created(comp("root", metadata = md("com_example" to one(1))))
        val node = state.components.getValue("root")
        assertNull(node.props["@metadata"])
        assertEquals(md("com_example" to one(1)), state.componentMetadata("root"))
        val seen = state.changes()

        state.apply(
            UpdateComponents("s", listOf(comp("root", metadata = md("com_example" to one(2)))))
        )
        assertSame(node, state.components.getValue("root"))
        assertEquals(1, seen.size)

        state.apply(UpdateComponents("s", listOf(comp("root"))))
        assertSame(node, state.components.getValue("root"))
        assertNull(state.componentMetadata("root"))
        assertEquals(2, seen.size)
        assertNull(seen.last().second)

        state.apply(UpdateComponents("s", listOf(comp("root"))))
        assertEquals(2, seen.size, "a repeat notifies no one")

        state.apply(UpdateComponents("s", listOf(comp("root", "new", md("com_example" to one(3))))))
        assertNotSame(node, state.components.getValue("root"))
        assertEquals(3, seen.size)
        assertEquals("root", seen.last().first)
    }

    @Test
    fun aRecreateAndADeleteClearAndNotifyEveryHolder() {
        val state =
            created(
                comp("root", metadata = md("com_example" to one(1))),
                comp("b", metadata = md("com_b" to one(2))),
            )
        state.setExtension("surface_key", one(1))
        val seen = state.changes()

        state.apply(
            CreateSurface(
                "s",
                "urn:c",
                components = listOf(comp("root", metadata = md("com_example" to one(1)))),
            )
        )
        assertEquals(setOf<String?>("b", null), seen.map { it.first }.toSet())
        assertTrue(seen.all { it.second == null })
        assertNull(state.componentMetadata("b"))
        assertEquals(md("com_example" to one(1)), state.componentMetadata("root"))
        assertEquals(2, seen.size, "root's metadata is unchanged")

        seen.clear()
        state.apply(DeleteSurface("s"))
        assertEquals(listOf<String?>("root"), seen.map { it.first })
        assertNull(state.componentMetadata("root"))
        assertNull(state.metadata)
    }

    @Test
    fun aRecreatedSurfaceKeepsTheReceivedNonObjectEntriesAndTheTheme() {
        val state = SurfaceState("s", "urn:c")
        state.apply(
            CreateSurface(
                "s",
                "urn:c",
                metadata =
                    md(
                        "prim_vendor_flag" to one(1),
                        "arr_flag" to JsonArray(listOf(one(1))),
                        CreateSurface.ANYSDUI_THEME to buildJsonObject { put("mode", "dark") },
                    ),
            )
        )
        assertEquals(
            setOf("prim_vendor_flag", "arr_flag", CreateSurface.ANYSDUI_THEME),
            state.metadata?.extensions?.keys,
        )
        assertEquals(emptySet(), state.extensions.keys - CreateSurface.ANYSDUI_THEME)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aThrottledHostPublishesStagedMetadataWithItsWindowAndASetterWins() = runTest {
        val host =
            SurfaceHost(
                coroutineScope = backgroundScope,
                limits = SurfaceHostLimits(maxRepaintsPerSecond = 10),
            )
        host.apply(CreateSurface("s", "urn:c", components = listOf(comp("root"))))
        val state = host.surfaces.getValue("s")
        val lockStates = mutableListOf<Boolean>()
        val seen = mutableListOf<A2uiMetadata?>()
        state.onMetadataChanged { id, value ->
            lockStates.add(state.stageLockHeld)
            if (id == "root") seen.add(value)
        }

        host.apply(
            UpdateComponents("s", listOf(comp("root", metadata = md("com_example" to one(1)))))
        )
        assertNull(state.componentMetadata("root"), "staged, not yet published")
        advanceTimeBy(100)
        runCurrent()
        assertEquals(md("com_example" to one(1)), state.componentMetadata("root"))
        assertEquals(listOf<A2uiMetadata?>(md("com_example" to one(1))), seen)
        assertEquals(listOf(false), lockStates)

        // A staged value the setter overrides is never published.
        host.apply(
            UpdateComponents("s", listOf(comp("root", metadata = md("com_example" to one(2)))))
        )
        state.setComponentExtension("root", "com_example", one(9))
        advanceTimeBy(100)
        runCurrent()
        assertEquals(md("com_example" to one(9)), state.componentMetadata("root"))
        assertEquals(md("com_example" to one(9)), seen.last())
        assertEquals(
            listOf<A2uiMetadata?>(md("com_example" to one(1)), md("com_example" to one(9))),
            seen,
        )
    }

    @Test
    fun aListenerThatThrowsCancellationOrAnythingElseLosesNeitherTheBatchNorTheMessage() {
        val state = SurfaceState("s", "urn:c")
        state.applyThrottled(UpdateComponents("s", listOf(comp("a"))))
        val ran = mutableListOf<String>()
        state.onMetadataChanged { _, _ ->
            ran.add("cancel")
            throw kotlinx.coroutines.CancellationException("cancelled")
        }
        state.onMetadataChanged { _, _ ->
            ran.add("state")
            throw IllegalStateException("boom")
        }
        state.onMetadataChanged { _, value -> ran.add("last ${value?.extensions?.keys}") }

        state.applyThrottled(
            UpdateComponents("s", listOf(comp("a", metadata = md("com_example" to one(1)))))
        )
        // The staged change is published by the next message, which must still be applied.
        state.apply(UpdateComponents("s", listOf(comp("b"))))
        state.setExtension("k", one(1))

        assertNotNull(state.components["b"], "the message after the throwing listener is applied")
        assertEquals(
            listOf("cancel", "state", "last [com_example]", "cancel", "state", "last [k]"),
            ran,
        )
    }

    @Test
    fun aCallerMapThatChangesAfterItsFirstReadStoresOnlyWhatWasChecked() {
        // The map turns bad at read `flip`; whichever read falls between a check and a copy,
        // nothing unchecked may be stored.
        for (flip in 2..10) {
            var reads = 0
            val shifting =
                object : AbstractMap<String, JsonElement>() {
                    override val size = 1
                    override val entries: Set<Map.Entry<String, JsonElement>>
                        get() =
                            setOf(
                                object : Map.Entry<String, JsonElement> {
                                    override val key = if (++reads < flip) "ok_key" else "bad-key"
                                    override val value: JsonElement = one(1)
                                }
                            )
                }
            val state = SurfaceState("s", "urn:c")
            runCatching { state.setMetadata(A2uiMetadata(JsonObject(shifting))) }
            val keys = state.metadata?.extensions?.keys.orEmpty()
            assertTrue(keys.all { it == "ok_key" }, "flip at read $flip, stored keys: $keys")
        }
    }
}
