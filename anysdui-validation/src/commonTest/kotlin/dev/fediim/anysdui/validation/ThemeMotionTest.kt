package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.SduiState
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** #1187: `ThemeSpec.motion` decodes with clamping, round-trips, merges and resolves. */
@OptIn(AnysduiInternalApi::class)
class ThemeMotionTest {
    private val reports = mutableListOf<String>()
    private val savedHandler = SduiDiagnostics.handler

    init {
        SduiDiagnostics.handler = { reports += it }
    }

    @AfterTest
    fun restore() {
        SduiDiagnostics.handler = savedHandler
    }

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun decode(text: String): ThemeMotion? = decodeThemeMotion(json(text))

    private val rfcMotion =
        """
        {"durations":{"short2":{"value":100},"medium2":{"value":300},"stateChange":{"ref":"short2"}},
         "easings":{"standard":{"cubic":[0.2,0.0,0.0,1.0]},"linear":{"cubic":[0.0,0.0,1.0,1.0]}},
         "springs":{"fastEffects":{"dampingRatio":1.0,"stiffness":3800}},
         "defaultTransition":{"duration":"short2","easing":"standard"},
         "components":{
           "DsButton":{"transition":{"duration":"short2","easing":"standard"},
             "states":{"pressed":{"spring":"fastEffects"},"disabled":{"duration":"short2","easing":"linear"}}},
           "DsCard":{"enter":{"presets":["fade","expand"],"duration":"medium2","easing":"standard"},
             "exit":{"presets":["fade",{"type":"scale","to":0.8}],"duration":"short2","easing":"standard"}}}}
        """
            .trimIndent()

    @Test
    fun rfcExamplesDecodeToTheModel() {
        val m = assertNotNull(decode(rfcMotion))
        assertEquals(100, m.durations.getValue("short2").millis)
        assertEquals("short2", m.durations.getValue("stateChange").ref)
        assertEquals(listOf(0.2f, 0f, 0f, 1f), m.easings.getValue("standard").cubic)
        assertEquals(3800f, m.springs.getValue("fastEffects").stiffness)
        assertEquals(MotionTransition("short2", "standard"), m.defaultTransition)
        val button = m.components.getValue("DsButton")
        assertEquals(MotionTransition(spring = "fastEffects"), button.states[SduiState.PRESSED])
        val card = m.components.getValue("DsCard")
        assertEquals(listOf(MotionPreset.Fade, MotionPreset.Expand), card.enter?.presets)
        assertEquals(listOf(MotionPreset.Fade, MotionPreset.Scale(0.8f)), card.exit?.presets)
        assertTrue(reports.isEmpty())
    }

    @Test
    fun encodeThenDecodeRoundTrips() {
        val m = assertNotNull(decode(rfcMotion))
        assertEquals(m, decodeThemeMotion(encodeThemeMotion(m)))
        val slide =
            ThemeMotion(
                components =
                    mapOf(
                        "A" to
                            MotionComponentSpec(
                                enter =
                                    MotionEnterExit(
                                        listOf(MotionPreset.Slide(SlideDirection.UP, 0.25f)),
                                        MotionTransition(spring = "s"),
                                    )
                            )
                    )
            )
        assertEquals(slide, decodeThemeMotion(encodeThemeMotion(slide)))
        val theme = ThemeSpec(motion = m)
        assertEquals(m, decodeThemeSpec(encodeThemeSpec(theme)).getOrThrow().motion)
    }

    @Test
    fun durationsAreClampedBeforeNarrowing() {
        val m =
            assertNotNull(
                decode(
                    """{"durations":{"a":{"value":5000},"b":{"value":-1},"c":{"value":1e12},"d":{"value":"fast"},"e":{"value":12.7}}}"""
                )
            )
        assertEquals(
            listOf(1000, 0, 1000, 0, 12),
            listOf("a", "b", "c", "d", "e").map { m.durations.getValue(it).millis },
        )
    }

    @Test
    fun easingsAndSpringsAreClamped() {
        val m =
            assertNotNull(
                decode(
                    """{"easings":{"a":{"cubic":[-1,2,3,-1]},"b":{"cubic":[0,0,1]}},
                       "springs":{"a":{"dampingRatio":0.1,"stiffness":0},"b":{}}}"""
                )
            )
        assertEquals(listOf(0f, 1.5f, 1f, -0.5f), m.easings.getValue("a").cubic)
        assertEquals(listOf(0f, 0f, 1f, 1f), m.easings.getValue("b").cubic)
        assertEquals(MotionSpringToken(0.5f, 200f), m.springs.getValue("a"))
        assertEquals(MotionSpringToken(1.0f, 1500f), m.springs.getValue("b"))
    }

    @Test
    fun presetsAreClampedAndBounded() {
        val m =
            assertNotNull(
                decode(
                    """{"components":{"A":{
                      "enter":{"presets":[{"type":"slide","direction":"up","distance":2},{"type":"scale","from":0.1},"bogus","fade","fade","expand"],"duration":"d"},
                      "exit":{"presets":["fade","shrink","expand",{"type":"scale","to":0.9},"fade"],"duration":"d"}}}}"""
                )
            )
        val a = m.components.getValue("A")
        assertEquals(
            listOf(
                MotionPreset.Slide(SlideDirection.UP, 1f),
                MotionPreset.Scale(0.5f),
                MotionPreset.Fade,
            ),
            a.enter?.presets,
        )
        assertEquals(
            listOf(MotionPreset.Fade, MotionPreset.Shrink, MotionPreset.Scale(0.9f)),
            a.exit?.presets,
        )
    }

    @Test
    fun badNamesStatesAndOverCapsAreSkipped() {
        val tokens = (0..70).joinToString(",") { "\"t$it\":{\"value\":1}" }
        val m =
            assertNotNull(
                decode(
                    """{"durations":{"bad name":{"value":1},$tokens},
                       "components":{"A":{"states":{"pressed":{"duration":"d"},"checked":{"duration":"d"}}}}}"""
                )
            )
        assertEquals(64, m.durations.size)
        assertFalse("bad name" in m.durations)
        assertEquals(setOf(SduiState.PRESSED), m.components.getValue("A").states.keys)
    }

    @Test
    fun nonObjectMotionIsNullAndDecodeNeverFails() {
        assertNull(decodeThemeMotion(null))
        val theme =
            decodeThemeSpec(json("""{"colors":{"a":"#FF0000"},"motion":"fast"}""")).getOrThrow()
        assertNull(theme.motion)
        assertEquals(1, theme.colors.size)
        assertEquals(1, reports.size)
    }

    @Test
    fun aClampedPresetFieldIsReportedOnce() {
        decode(
            """{"components":{"A":{"enter":{"presets":[{"type":"slide","direction":"up","distance":2}],"duration":"d"}}}}"""
        )
        assertEquals(1, reports.size)
    }

    @Test
    fun hugeNumbersDecodeWithinBounds() {
        val m =
            assertNotNull(
                decode(
                    """{"durations":{"a":{"value":1e999}},"easings":{"a":{"cubic":[1e999,0,1,1]}},
                       "components":{"A":{"enter":{"presets":[{"type":"slide","direction":"up","distance":1e999},{"type":"scale","from":1e999}],"duration":"d"}}}}"""
                )
            )
        assertEquals(1000, m.durations.getValue("a").millis)
        assertTrue(m.easings.getValue("a").cubic!!.all { it in -0.5f..1.5f })
        assertEquals(
            listOf(MotionPreset.Slide(SlideDirection.UP, 1f), MotionPreset.Scale(1f)),
            m.components.getValue("A").enter?.presets,
        )
    }

    @Test
    fun oneReportPerDecodeWithoutValues() {
        decode(
            """{"durations":{"a":{"value":987654},"b":{"value":-77777}},"springs":{"a":{"stiffness":123456789}}}"""
        )
        assertEquals(1, reports.size)
        assertTrue("3 value(s)" in reports.single())
        assertTrue("/motion/durations/a" in reports.single())
        assertFalse(
            "987654" in reports.single() ||
                "77777" in reports.single() ||
                "123456789" in reports.single()
        )
    }

    private fun chain(hops: Int): ThemeMotion =
        ThemeMotion(
            durations =
                (0 until hops).associate { "t$it" to MotionDurationToken(ref = "t${it + 1}") } +
                    ("t$hops" to MotionDurationToken(millis = 50))
        )

    @Test
    fun resolversFollowEightHopsAndRefuseMore() {
        assertEquals(50, chain(8).resolveDurationToken("t0", 0, mutableSetOf())?.millis)
        assertNull(chain(9).resolveDurationToken("t0", 0, mutableSetOf()))
        assertNull(chain(1).resolveDurationToken("nope", 0, mutableSetOf()))
    }

    @Test
    fun resolversStopAtCyclesAcrossHostAndAgent() {
        val host =
            ThemeMotion(
                durations =
                    mapOf(
                        "a" to MotionDurationToken(ref = "b"),
                        "b" to MotionDurationToken(millis = 5),
                    )
            )
        val agent = ThemeMotion(durations = mapOf("b" to MotionDurationToken(ref = "a")))
        val merged = host.mergeWith(agent)
        assertNull(merged.resolveDurationToken("a", 0, mutableSetOf()))
    }

    @Test
    fun resolversClampKotlinBuiltTokens() {
        val m =
            ThemeMotion(
                durations = mapOf("d" to MotionDurationToken(millis = 99999)),
                easings = mapOf("e" to MotionEasingToken(cubic = listOf(5f, 5f, -5f, -5f))),
                springs =
                    mapOf("s" to MotionSpringToken(dampingRatio = -3f, stiffness = Float.NaN)),
            )
        assertEquals(1000, m.resolveDurationToken("d", 0, mutableSetOf())?.millis)
        assertEquals(
            listOf(1f, 1.5f, 0f, -0.5f),
            m.resolveEasingToken("e", 0, mutableSetOf())?.cubic,
        )
        assertEquals(MotionSpringToken(0.5f, 1500f), m.resolveSpringToken("s", 0, mutableSetOf()))
    }

    @Test
    fun mergeFollowsPolicyRules() {
        val host =
            ThemeMotion(
                durations =
                    mapOf(
                        "a" to MotionDurationToken(millis = 1),
                        "b" to MotionDurationToken(millis = 2),
                    ),
                defaultTransition = MotionTransition("a"),
                components =
                    mapOf(
                        "C" to
                            MotionComponentSpec(
                                transition = MotionTransition("a"),
                                states =
                                    mapOf(
                                        SduiState.PRESSED to MotionTransition("a"),
                                        SduiState.HOVERED to MotionTransition("a"),
                                    ),
                                enter =
                                    MotionEnterExit(
                                        listOf(MotionPreset.Fade),
                                        MotionTransition("a"),
                                    ),
                            )
                    ),
            )
        val agent =
            ThemeMotion(
                durations = mapOf("b" to MotionDurationToken(millis = 20)),
                components =
                    mapOf(
                        "C" to
                            MotionComponentSpec(
                                transition = MotionTransition("b"),
                                states = mapOf(SduiState.PRESSED to MotionTransition("b")),
                                exit =
                                    MotionEnterExit(
                                        listOf(MotionPreset.Fade),
                                        MotionTransition("b"),
                                    ),
                            )
                    ),
            )
        val merged = host.mergeWith(agent)
        assertEquals(1, merged.durations.getValue("a").millis)
        assertEquals(20, merged.durations.getValue("b").millis)
        assertEquals(MotionTransition("a"), merged.defaultTransition)
        val c = merged.components.getValue("C")
        assertEquals(MotionTransition("b"), c.transition)
        assertEquals(MotionTransition("b"), c.states[SduiState.PRESSED])
        assertEquals(MotionTransition("a"), c.states[SduiState.HOVERED])
        assertNotNull(c.enter)
        assertNotNull(c.exit)
        assertEquals(
            MotionTransition("z"),
            host
                .mergeWith(ThemeMotion(defaultTransition = MotionTransition("z")))
                .defaultTransition,
        )
        assertEquals(host, host.mergeWith(null))
        assertEquals(agent, ThemeSpec(motion = null).mergeWith(ThemeSpec(motion = agent)).motion)
        assertEquals(host, ThemeSpec(motion = host).mergeWith(ThemeSpec()).motion)
        assertEquals(merged, ThemeSpec(motion = host).mergeWith(ThemeSpec(motion = agent)).motion)
    }
}
