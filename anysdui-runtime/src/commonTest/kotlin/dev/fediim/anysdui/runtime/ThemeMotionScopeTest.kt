package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.protocol.CallRendererFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.FunctionInvocation
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.protocol.RendererFunctionResponse
import dev.fediim.anysdui.validation.MotionDurationToken
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ThemeMotion
import dev.fediim.anysdui.validation.ThemePolicy
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val MOTION_PATH = "/metadata/extensions/anysdui_theme/motion"

/** #1187: an invalid `motion` is dropped alone, on `createSurface`, `setTheme` and a bare state. */
class ThemeMotionScopeTest {
    private class RecordingTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()
        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) {
            sent.add(message)
        }

        fun validationErrors() = sent.filterIsInstance<A2uiError.Validation>()
    }

    private val reports = mutableListOf<String>()
    private val savedHandler = SduiDiagnostics.handler

    init {
        SduiDiagnostics.handler = { reports += it }
    }

    @AfterTest
    fun restore() {
        SduiDiagnostics.handler = savedHandler
    }

    private fun theme(motion: String?, colors: Boolean = true): JsonObject =
        kotlinx.serialization.json.Json.parseToJsonElement(
                buildString {
                    append("{")
                    if (colors) append("\"colors\":{\"primary\":\"#FF112233\"}")
                    if (motion != null) append(if (colors) "," else "").append("\"motion\":$motion")
                    append("}")
                }
            )
            .let { it as JsonObject }

    private val validMotion =
        """{"durations":{"d":{"value":100}},"defaultTransition":{"duration":"d"}}"""
    private val invalidMotion = """{"durations":{"d":{"value":5000}},"loop":true}"""

    private fun create(theme: JsonObject, surfaceId: String = "s") =
        CreateSurface(
            surfaceId = surfaceId,
            catalogId = "urn:anysdui:sample:1.0.0",
            metadata =
                A2uiMetadata(
                    extensions = buildJsonObject { put(CreateSurface.ANYSDUI_THEME, theme) }
                ),
        )

    private fun host(
        mode: ValidationMode = ValidationMode.STRICT,
        hostTheme: ThemeSpec? = null,
        policy: ThemePolicy = ThemePolicy.MERGE,
        transport: RecordingTransport = RecordingTransport(),
    ) =
        SurfaceHost(
            transport = transport,
            coroutineScope = CoroutineScope(Dispatchers.Unconfined),
            validationMode = mode,
            hostTheme = hostTheme,
            themePolicy = policy,
        )

    private fun SurfaceHost.surfaceTheme(id: String = "s") = assertNotNull(getSurface(id)).theme

    private fun SurfaceHost.themeOf(id: String = "s") = assertNotNull(surfaceTheme(id))

    @Test
    fun strictCreateSurfaceDropsOnlyTheMotion() {
        for (mode in ValidationMode.entries) {
            val transport = RecordingTransport()
            val host = host(mode, transport = transport)
            host.apply(create(theme(invalidMotion)))
            val applied =
                assertNotNull(host.surfaceTheme(), "the surface and its theme stay ($mode)")
            assertEquals(1, applied.colors.size)
            assertNull(applied.motion)
            val errors = transport.validationErrors()
            assertTrue(
                errors.isNotEmpty() && errors.all { it.path.startsWith(MOTION_PATH) },
                "$errors",
            )
            assertTrue(errors.all { it.code == A2uiError.VALIDATION_FAILED })
        }
    }

    @Test
    fun validMotionIsHeld() {
        val transport = RecordingTransport()
        val host = host(transport = transport)
        host.apply(create(theme(validMotion)))
        assertEquals(100, host.themeOf().motion?.durations?.get("d")?.millis)
        assertEquals(emptyList(), transport.validationErrors())
    }

    @Test
    fun errorOutsideMotionStillDropsTheWholeTheme() {
        val host = host()
        host.apply(create(buildJsonObject { put("mode", "bogus") }))
        assertNull(host.surfaceTheme())
    }

    private fun setTheme(host: SurfaceHost, theme: JsonObject): FunctionResult =
        host
            .apply(
                CallRendererFunction(
                    "c1",
                    FunctionInvocation(
                        call = "setTheme",
                        catalogId = "urn:anysdui:sample:1.0.0",
                        args =
                            buildJsonObject {
                                put("surfaceId", "s")
                                put("theme", theme)
                            },
                    ),
                )
            )
            .let {
                assertIs<RendererFunctionResponse>(
                        (host.transport as RecordingTransport).sent.last()
                    )
                    .result
            }

    @Test
    fun setThemeWithInvalidMotionAnswersOkAndDropsMotion() {
        val host = host()
        host.apply(CreateSurface(surfaceId = "s", catalogId = "urn:anysdui:sample:1.0.0"))
        assertIs<FunctionResult.Value>(setTheme(host, theme(invalidMotion)))
        val applied = assertNotNull(host.surfaceTheme())
        assertEquals(1, applied.colors.size)
        assertNull(applied.motion)
        assertEquals(1, reports.count { "motion is dropped" in it })
    }

    @Test
    fun setThemeWithAnInvalidColourAndInvalidMotionStillFails() {
        val host = host()
        host.apply(CreateSurface(surfaceId = "s", catalogId = "urn:anysdui:sample:1.0.0"))
        val bad =
            kotlinx.serialization.json.Json.parseToJsonElement(
                """{"colors":{"primary":"red"},"motion":$invalidMotion}"""
            ) as JsonObject
        assertIs<FunctionResult.Failure>(setTheme(host, bad))
        assertNull(host.surfaceTheme())
    }

    @Test
    fun aHostlessSurfaceStateDropsMotionAndReports() {
        val state = SurfaceState(surfaceId = "s", catalogId = null)
        state.apply(create(theme(invalidMotion)))
        assertNull(state.theme?.motion)
        assertEquals(1, state.theme?.colors?.size)
        assertEquals(1, reports.count { "motion is dropped" in it })
    }

    private val hostTheme =
        ThemeSpec(
            motion =
                ThemeMotion(
                    durations = mapOf("h" to MotionDurationToken(millis = 1)),
                    defaultTransition = MotionTransition("h"),
                )
        )

    @Test
    fun policiesTreatMotionLikeTheOtherSections() {
        val agent = theme(validMotion)
        val merged = host(hostTheme = hostTheme, policy = ThemePolicy.MERGE)
        merged.apply(create(agent))
        val motion = assertNotNull(merged.themeOf().motion)
        assertEquals(setOf("h", "d"), motion.durations.keys)
        assertEquals(MotionTransition("d"), motion.defaultTransition)

        val hostOnly = host(hostTheme = hostTheme, policy = ThemePolicy.HOST_ONLY)
        hostOnly.apply(create(agent))
        assertEquals(hostTheme.motion, hostOnly.themeOf().motion)

        val agentWins = host(hostTheme = hostTheme, policy = ThemePolicy.AGENT_WINS)
        agentWins.apply(create(agent))
        assertEquals(setOf("d"), agentWins.themeOf().motion?.durations?.keys)
    }
}
