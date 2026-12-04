package dev.fediim.anysdui.validation

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #961: the functions of [FunctionRegistry.default] on a [FunctionHost] that is not the runtime's
 * `SurfaceHost`.
 */
class FunctionHostTest {

    private class Camera : Model3dCameraController {
        val calls = mutableListOf<String>()

        override fun resetCamera() {
            calls += "reset"
        }

        override fun frameContent() {
            calls += "frame"
        }

        override fun setCamera(distance: Float?, azimuth: Float?, elevation: Float?) {
            calls += "set $distance $azimuth $elevation"
        }
    }

    private class FakeHost(
        override val themePolicy: ThemePolicy = ThemePolicy.MERGE,
        var themeResult: AgentThemeResult = AgentThemeResult.APPLIED,
        var handOffResult: UrlHandOffResult = UrlHandOffResult.OFFERED,
    ) : FunctionHost {
        override val maxThemeChars: Int = 1_000
        val camera = Camera()
        val modes = mutableListOf<Pair<String?, ThemeMode>>()
        val themes = mutableListOf<Pair<String?, ThemeSpec>>()
        val offered = mutableListOf<String>()
        var open: (() -> Unit)? = null

        override fun getModel3dController(componentId: String): Model3dCameraController? =
            camera.takeIf {
                componentId == "model"
            }

        override fun applyAgentTheme(surfaceId: String?, theme: ThemeSpec): AgentThemeResult {
            themes += surfaceId to theme
            return themeResult
        }

        override fun applyAgentMode(surfaceId: String?, mode: ThemeMode): AgentThemeResult {
            modes += surfaceId to mode
            return themeResult
        }

        override suspend fun offerUrlHandOff(
            destination: String,
            open: () -> Unit,
        ): UrlHandOffResult {
            offered += destination
            this.open = open
            return handOffResult
        }
    }

    private val opened = mutableListOf<String>()
    private val registry = FunctionRegistry.default<FakeHost>(urlOpener = { opened += it })

    /** Runs a handler that never suspends, as these do on a [FakeHost]. */
    private fun call(
        name: String,
        host: FakeHost,
        args: JsonObject = buildJsonObject {},
    ): JsonElement {
        val handler = registry.get(name)!!.handler
        var result: Result<JsonElement>? = null
        val block: suspend () -> JsonElement = { handler.invoke(args, host) }
        block.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
        return result!!.getOrThrow()
    }

    private val ok = buildJsonObject { put("status", "ok") }

    @Test
    fun theDefaultRegistryHoldsTheSevenFunctionsForAnyFunctionHost() {
        assertEquals(
            setOf(
                "openUrl",
                "formatString",
                "model3d_resetCamera",
                "model3d_frameContent",
                "model3d_setCamera",
                "setTheme",
                "setThemeMode",
            ),
            registry.registeredNames(),
        )
        // `formatString` is evaluated in interpolation; its registry entry exists to declare the
        // name and throws when run.
        assertFailsWith<UnsupportedOperationException> { call("formatString", FakeHost()) }
    }

    @Test
    fun setThemeModeAsksTheHostAndReportsItsThreeAnswers() {
        val args = buildJsonObject {
            put("mode", "DARK")
            put("surfaceId", "s1")
        }

        val host = FakeHost()
        assertEquals(ok, call("setThemeMode", host, args))
        assertEquals(listOf<Pair<String?, ThemeMode>>("s1" to ThemeMode.DARK), host.modes)

        val missing =
            assertFailsWith<IllegalArgumentException> {
                call("setThemeMode", FakeHost(themeResult = AgentThemeResult.NO_SUCH_SURFACE), args)
            }
        assertEquals("Surface not found: s1", missing.message)

        val refused =
            assertFailsWith<IllegalArgumentException> {
                call(
                    "setThemeMode",
                    FakeHost(themeResult = AgentThemeResult.REFUSED_BY_POLICY),
                    args,
                )
            }
        assertEquals(
            "Theme changes are disabled by the host's themePolicy (HOST_ONLY)",
            refused.message,
        )
    }

    @Test
    fun aLockedHostIsNotAskedAndAnOversizedThemeIsRefusedBeforeItIsDecoded() {
        val locked = FakeHost(themePolicy = ThemePolicy.HOST_ONLY)
        assertFailsWith<IllegalArgumentException> {
            call("setThemeMode", locked, buildJsonObject { put("mode", "dark") })
        }
        assertFailsWith<IllegalArgumentException> {
            call("setTheme", locked, buildJsonObject { put("theme", buildJsonObject {}) })
        }
        assertTrue(locked.modes.isEmpty() && locked.themes.isEmpty())

        val host = FakeHost()
        val big = buildJsonObject {
            put("theme", buildJsonObject { put("schemaVersion", "x".repeat(1_000)) })
        }
        assertTrue(
            assertFailsWith<IllegalArgumentException> { call("setTheme", host, big) }
                .message!!
                .endsWith("over the 1000 limit")
        )
        assertTrue(host.themes.isEmpty())

        assertEquals(
            ok,
            call(
                "setTheme",
                host,
                buildJsonObject { put("theme", buildJsonObject { put("mode", "dark") }) },
            ),
        )
        assertEquals(ThemeMode.DARK, host.themes.single().second.mode)
    }

    @Test
    fun openUrlHandsTheHostTheCheckedDestinationAndReportsItsThreeAnswers() {
        val args = buildJsonObject { put("url", "https://A.example:8443/path?q") }

        val host = FakeHost()
        assertEquals(JsonPrimitive(true), call("openUrl", host, args))
        assertEquals(listOf("a.example:8443"), host.offered)
        assertTrue(opened.isEmpty(), "nothing opens until the host runs the callback")
        host.open!!.invoke()
        assertEquals(listOf("https://A.example:8443/path?q"), opened)

        val waiting =
            assertFailsWith<IllegalStateException> {
                call("openUrl", FakeHost(handOffResult = UrlHandOffResult.ANOTHER_WAITING), args)
            }
        assertEquals("another link is waiting for confirmation", waiting.message)

        val notActivated =
            assertFailsWith<IllegalStateException> {
                call("openUrl", FakeHost(handOffResult = UrlHandOffResult.NO_USER_ACTIVATION), args)
            }
        assertEquals("openUrl runs only from a user-activated action", notActivated.message)

        val refused = FakeHost()
        assertFailsWith<IllegalArgumentException> {
            call("openUrl", refused, buildJsonObject { put("url", "javascript:alert(1)") })
        }
        assertTrue(refused.offered.isEmpty(), "a refused URL never reaches the host")
    }

    @Test
    fun openUrlHandsTheOpenerTheUrlWithALowerCaseScheme() {
        val cases =
            listOf(
                "HTTPS://Example.com/Path?Q=1" to "https://Example.com/Path?Q=1",
                "HTTPS://Example.com/Path?Q=1#Frag" to "https://Example.com/Path?Q=1#Frag",
                "HtTp://Example.com:8080/A?B=2#C" to "http://Example.com:8080/A?B=2#C",
                "https://Example.com/X?Y=1#Z" to "https://Example.com/X?Y=1#Z",
            )
        for ((sent, expected) in cases) {
            opened.clear()
            val host = FakeHost()
            call("openUrl", host, buildJsonObject { put("url", sent) })
            assertTrue(opened.isEmpty(), "nothing opens before confirmation: $sent")
            host.open!!.invoke()
            assertEquals(listOf(expected), opened, "only the scheme of $sent is lower-cased")
        }
    }

    @Test
    fun theCameraFunctionsReachTheHostsController() {
        val host = FakeHost()
        assertEquals(
            ok,
            call("model3d_resetCamera", host, buildJsonObject { put("componentId", "model") }),
        )
        assertEquals(
            ok,
            call(
                "model3d_setCamera",
                host,
                buildJsonObject {
                    put("componentId", "model")
                    put("distance", 2.5)
                },
            ),
        )
        assertEquals(listOf("reset", "set 2.5 null null"), host.camera.calls)
        assertSame(host.camera, host.getModel3dController("model"))

        val missing =
            assertFailsWith<IllegalArgumentException> {
                call("model3d_frameContent", host, buildJsonObject { put("componentId", "other") })
            }
        assertEquals("No Model3D component found with id 'other'", missing.message)
    }

    /**
     * #1075: a camera argument is a number when it is written as a JSON number, on every target;
     * before, `"+2"` and `".5"` were read everywhere and `"2f"` on JVM.
     */
    @Test
    fun aCameraArgumentIsReadByTheNumberGrammar() {
        fun set(distance: JsonPrimitive): String {
            val host = FakeHost()
            call(
                "model3d_setCamera",
                host,
                JsonObject(
                    mapOf(
                        "componentId" to JsonPrimitive("model"),
                        "distance" to distance,
                        "cameraAzimuth" to distance,
                    )
                ),
            )
            return host.camera.calls.single()
        }
        assertEquals("set 2.5 2.5 null", set(JsonPrimitive(2.5)))
        assertEquals("set 2.5 2.5 null", set(JsonPrimitive("2.5")))
        for (text in listOf("+2", ".5", "2.", "02", " 2", "2f", "0x2", "NaN")) assertEquals(
            "set null null null",
            set(JsonPrimitive(text)),
            "\"$text\"",
        ) // Each of the six argument names alone.
        for (name in
            listOf(
                "distance",
                "cameraDistance",
                "azimuth",
                "cameraAzimuth",
                "elevation",
                "cameraElevation",
            )) {
            for (text in listOf("+2", ".5")) {
                val host = FakeHost()
                call(
                    "model3d_setCamera",
                    host,
                    JsonObject(
                        mapOf("componentId" to JsonPrimitive("model"), name to JsonPrimitive(text))
                    ),
                )
                assertEquals("set null null null", host.camera.calls.single(), "$name \"$text\"")
            }
        }
    }
}
