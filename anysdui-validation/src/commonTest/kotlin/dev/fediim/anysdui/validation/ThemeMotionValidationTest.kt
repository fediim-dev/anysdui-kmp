package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

private const val BASE = "/metadata/extensions/anysdui_theme"

/** #1187: every `motion` rule of `validateThemeSpec` rejects, at its own path. */
@OptIn(AnysduiInternalApi::class)
class ThemeMotionValidationTest {
    private fun theme(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun motionErrors(motion: String) =
        validateThemeSpec(theme("""{"motion":$motion}"""), "s")

    /** Every case must produce an error at exactly `$BASE/motion` + the suffix. */
    private fun assertRejected(cases: List<Pair<String, String>>) {
        for ((key, motion) in cases) {
            val suffix = key.substringBefore('#')
            val paths = motionErrors(motion).map { it.path }
            assertTrue("$BASE/motion$suffix" in paths, "$motion -> expected $suffix, got $paths")
        }
    }

    private val goodTransition = """{"duration":"d"}"""

    @Test
    fun rfcExamplesAreValid() {
        val ok =
            """{"durations":{"short2":{"value":100},"alias":{"ref":"short2"}},
              "easings":{"standard":{"cubic":[0.2,0.0,0.0,1.0]}},
              "springs":{"fast":{"dampingRatio":1.0,"stiffness":3800}},
              "defaultTransition":{"duration":"short2","easing":"standard"},
              "components":{"DsButton":{"transition":{"duration":"short2"},
                "states":{"pressed":{"spring":"fast"}}},
                "DsCard":{"enter":{"presets":["fade","expand",{"type":"slide","direction":"up","distance":0.5}],"duration":"short2"},
                          "exit":{"presets":["fade","shrink",{"type":"scale","to":0.8}],"spring":"fast"}}}}"""
        assertEquals(emptyList(), motionErrors(ok))
        assertEquals(emptyList(), validateThemeSpec(theme("""{"motion":null}"""), "s"))
    }

    @Test
    fun structureAndUnknownKeysAreRejected() {
        assertRejected(
            listOf(
                "" to "\"fast\"",
                "/loop" to """{"loop":true}""",
                "/durations/a/delay" to """{"durations":{"a":{"value":1,"delay":2}}}""",
                "/components/X/repeat" to """{"components":{"X":{"repeat":3}}}""",
                "/defaultTransition/delay" to
                    """{"defaultTransition":{"duration":"d","delay":"x"}}""",
                "/components/X/enter/loop" to
                    """{"components":{"X":{"enter":{"presets":["fade"],"duration":"d","loop":1}}}}""",
                "/components/X/enter/presets/0/delay" to
                    """{"components":{"X":{"enter":{"presets":[{"type":"fade","delay":1}],"duration":"d"}}}}""",
            )
        )
    }

    @Test
    fun tokenTablesAreRejected() {
        val many = (0..64).joinToString(",") { "\"t$it\":{\"value\":1}" }
        assertRejected(
            listOf(
                "/durations" to """{"durations":[]}""",
                "/easings" to """{"easings":3}""",
                "/springs" to """{"springs":"x"}""",
                "/durations#many" to """{"durations":{$many}}""",
                "/durations/bad name" to """{"durations":{"bad name":{"value":1}}}""",
                "/durations/a" to """{"durations":{"a":5}}""",
                "/durations/a#mixed" to
                    """{"durations":{"a":{"ref":"b","value":1},"b":{"value":1}}}""",
                "/durations/a/ref" to """{"durations":{"a":{"ref":5}}}""",
                "/durations/a/no good#badref" to """{"durations":{"a":{"ref":"no good"}}}""",
                "/durations/a#cycle" to """{"durations":{"a":{"ref":"b"},"b":{"ref":"a"}}}""",
                "/easings/a#cycle" to """{"easings":{"a":{"ref":"a"}}}""",
                "/springs/a#cycle" to """{"springs":{"a":{"ref":"b"},"b":{"ref":"a"}}}""",
                "/durations/t0#hops" to
                    "{\"durations\":{" +
                        (0..9).joinToString(",") { "\"t$it\":{\"ref\":\"t${it + 1}\"}" } +
                        ",\"t10\":{\"value\":1}}}",
            )
        )
    }

    @Test
    fun tokenValuesAreRejected() {
        assertRejected(
            listOf(
                "/durations/a/value" to """{"durations":{"a":{"value":1001}}}""",
                "/durations/b/value" to """{"durations":{"b":{"value":-1}}}""",
                "/durations/c/value" to """{"durations":{"c":{"value":1.5}}}""",
                "/durations/d/value" to """{"durations":{"d":{"value":"100"}}}""",
                "/durations/e" to """{"durations":{"e":{}}}""",
                "/easings/a/cubic" to """{"easings":{"a":{"cubic":[0,0,1]}}}""",
                "/easings/b/cubic" to """{"easings":{"b":{"cubic":5}}}""",
                "/easings/c/cubic/0" to """{"easings":{"c":{"cubic":[1.1,0,1,1]}}}""",
                "/easings/d/cubic/2" to """{"easings":{"d":{"cubic":[0,0,-0.1,1]}}}""",
                "/easings/e/cubic/1" to """{"easings":{"e":{"cubic":[0,1.6,1,1]}}}""",
                "/easings/f/cubic/3" to """{"easings":{"f":{"cubic":[0,0,1,-0.6]}}}""",
                "/easings/g/cubic/0" to """{"easings":{"g":{"cubic":["a",0,1,1]}}}""",
                "/easings/h" to """{"easings":{"h":{}}}""",
                "/springs/a/dampingRatio" to
                    """{"springs":{"a":{"dampingRatio":0.4,"stiffness":300}}}""",
                "/springs/b/dampingRatio" to """{"springs":{"b":{"stiffness":300}}}""",
                "/springs/c/stiffness" to
                    """{"springs":{"c":{"dampingRatio":1,"stiffness":199}}}""",
                "/springs/d/stiffness" to
                    """{"springs":{"d":{"dampingRatio":1,"stiffness":10001}}}""",
                "/springs/e/stiffness" to """{"springs":{"e":{"dampingRatio":1}}}""",
            )
        )
    }

    @Test
    fun transitionSpecsAreRejected() {
        assertRejected(
            listOf(
                "/defaultTransition" to """{"defaultTransition":5}""",
                "/defaultTransition#neither" to """{"defaultTransition":{"easing":"e"}}""",
                "/defaultTransition#mixed" to
                    """{"defaultTransition":{"spring":"s","duration":"d"}}""",
                "/defaultTransition/duration" to """{"defaultTransition":{"duration":5}}""",
                "/defaultTransition/no good#badname" to
                    """{"defaultTransition":{"duration":"no good"}}""",
                "/components/X/transition" to """{"components":{"X":{"transition":[]}}}""",
                "/components/X/states/pressed" to
                    """{"components":{"X":{"states":{"pressed":{}}}}}""",
            )
        )
    }

    @Test
    fun componentsAreRejected() {
        val many = (0..64).joinToString(",") { "\"C$it\":{}" }
        assertRejected(
            listOf(
                "/components" to """{"components":[]}""",
                "/components#many" to """{"components":{$many}}""",
                "/components/bad name" to """{"components":{"bad name":{}}}""",
                "/components/X" to """{"components":{"X":4}}""",
                "/components/X/states" to """{"components":{"X":{"states":[]}}}""",
                "/components/X/states/checked" to
                    """{"components":{"X":{"states":{"checked":$goodTransition}}}}""",
            )
        )
    }

    private fun enter(presets: String, extra: String = "") =
        """{"components":{"X":{"enter":{"presets":$presets,"duration":"d"$extra}}}}"""

    private fun exit(presets: String) =
        """{"components":{"X":{"exit":{"presets":$presets,"duration":"d"}}}}"""

    @Test
    fun enterAndExitAreRejected() {
        val p = "/components/X"
        assertRejected(
            listOf(
                "$p/enter" to """{"components":{"X":{"enter":"fade"}}}""",
                "$p/enter/presets" to """{"components":{"X":{"enter":{"duration":"d"}}}}""",
                "$p/enter/presets#notarray" to enter("\"fade\""),
                "$p/enter/presets#empty" to enter("[]"),
                "$p/enter/presets#four" to
                    enter(
                        """["fade","expand",{"type":"slide","direction":"up"},{"type":"scale"}]"""
                    ),
                "$p/enter/presets/1" to enter("""["fade","fade"]"""),
                "$p/enter/presets/0" to enter("""["wobble"]"""),
                "$p/enter/presets/0#nonstring" to enter("[5]"),
                "$p/exit/presets/0" to exit("""["expand"]"""),
                "$p/enter/presets/0#shrink" to enter("""["shrink"]"""),
                "$p/enter/presets/0#slidename" to enter("""["slide"]"""),
                "$p/enter/presets/0/direction" to
                    enter("""[{"type":"slide","direction":"left"}]"""),
                "$p/enter/presets/0/direction#missing" to enter("""[{"type":"slide"}]"""),
                "$p/enter/presets/0/distance" to
                    enter("""[{"type":"slide","direction":"up","distance":1.5}]"""),
                "$p/enter/presets/0/from" to enter("""[{"type":"scale","from":0.4}]"""),
                "$p/enter/presets/0/from#high" to enter("""[{"type":"scale","from":1.1}]"""),
                "$p/exit/presets/0/to" to exit("""[{"type":"scale","to":0.4}]"""),
                "$p/exit/presets/0/from" to exit("""[{"type":"scale","from":0.8}]"""),
                "$p/enter" to """{"components":{"X":{"enter":{"presets":["fade"]}}}}""",
            )
        )
    }

    @Test
    fun unknownTopLevelKeysStayIgnored() {
        val t = theme("""{"colors":{"a":"#FF0000"},"futureSection":{"x":1}}""")
        assertEquals(emptyList(), validateThemeSpec(t, "s"))
        assertEquals(
            decodeThemeSpec(theme("""{"colors":{"a":"#FF0000"}}""")).getOrThrow(),
            decodeThemeSpec(t).getOrThrow(),
        )
        for (motion in
            listOf(
                """{"loop":1}""",
                """{"durations":{"a":{"value":1,"delay":2}}}""",
                """{"components":{"X":{"repeat":1}}}""",
            )) {
            val check =
                checkThemeSpec(theme("""{"colors":{"a":"#FF0000"},"motion":$motion}"""), "s")
            assertTrue(
                check.errors.isNotEmpty() && check.errors.all { it.path.startsWith("$BASE/motion") }
            )
            assertTrue(check.motionDropped)
            assertTrue(assertNotNull(check.theme).containsKey("colors"))
            assertNull(check.theme!!["motion"])
        }
    }

    @Test
    fun anOverlongKeyIsCutAndItsSeparatorReplacedInThePath() {
        val key = "k".repeat(70) + Char(0x2028)
        val errors = validateThemeSpec(theme("{\"motion\":{\"$key\":1}}"), "s")
        val cut = "k".repeat(64) + "…"
        assertEquals(listOf("$BASE/motion/$cut"), errors.map { it.path })
    }

    @Test
    fun aKeyWithASlashIsEscapedAsOneSegment() {
        val errors = validateThemeSpec(theme("{\"motion\":{\"a/b\":1}}"), "s")
        assertEquals(listOf("$BASE/motion/a~1b"), errors.map { it.path })
        val check = checkThemeSpec(theme("{\"motion/x\":1,\"mode\":\"bogus\"}"), "s")
        assertNull(check.theme)
    }

    @Test
    fun checkThemeSpecSplitsTheScopes() {
        val clean =
            theme("""{"colors":{"a":"#FF0000"},"motion":{"defaultTransition":{"duration":"d"}}}""")
        val ok = checkThemeSpec(clean, "s")
        assertEquals(clean, ok.theme)
        assertEquals(false, ok.motionDropped)
        val mixed = checkThemeSpec(theme("""{"colors":{"a":"red"},"motion":{"loop":1}}"""), "s")
        assertNull(mixed.theme)
        assertEquals(false, mixed.motionDropped)
        assertTrue(mixed.errors.any { it.path.startsWith("$BASE/colors") })
        assertTrue(mixed.errors.any { it.path.startsWith("$BASE/motion") })
        assertEquals(clean, checkThemeSpec(clean, "s", "/args/theme").theme)
    }

    @Test
    fun scopesHaveSeparateCaps() {
        val colors = (0..119).joinToString(",") { "\"c$it\":\"red\"" }
        val durations = (0..149).joinToString(",") { "\"d$it\":{\"value\":5000}" }
        val errors =
            validateThemeSpec(
                theme("""{"colors":{$colors},"motion":{"durations":{$durations}}}"""),
                "s",
            )
        val motion = errors.filter { it.path.startsWith("$BASE/motion") }
        val rest = errors - motion.toSet()
        assertEquals(101, motion.size)
        assertEquals("$BASE/motion", motion.last().path)
        assertEquals(101, rest.size)
        assertEquals(BASE, rest.last().path)
    }
}
