package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.compose.cupertino.anysdui.generated.ComposeCupertinoRenderer
import dev.fediim.anysdui.protocol.CallRendererFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.FunctionInvocation
import dev.fediim.anysdui.runtime.LocalThemeMode
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ColorToken
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.ValidationMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.jetbrains.skia.Bitmap

/**
 * #1471: the six Cupertino controls draw the surface theme's colours, or the iOS colours of the
 * surface's mode. Frames are drawn off screen at 3x with the page behind the surface, under STRICT
 * validation.
 *
 * [Invariant] L16: the red of a destructive confirm in light mode over a white page blends to the
 * dark red (`FF3B30` at about 95% coverage over white is `FF453A`), so the other mode's red is
 * asserted absent in the dark frame only.
 */
class CupertinoThemeRenderTest {

    private fun contract(path: String): File =
        listOf(File("../contract/catalogs/$path"), File("contract/catalogs/$path")).first {
            it.exists()
        }

    private fun strictHost(): SurfaceHost =
        SurfaceHost(
            listOf(
                CatalogRegistration(
                    ComposeCupertinoRenderer,
                    CatalogValidator.fromJsonString(
                        contract("compose-cupertino-catalog.json").readText()
                    ),
                )
            ),
            validationMode = ValidationMode.STRICT,
        )

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    /** One surface of [components] over [data] in a 3x scene, with a page behind it. */
    private inner class Rig(
        components: List<String>,
        data: String = "{}",
        wrap: @Composable (@Composable () -> Unit) -> Unit = { it() },
    ) {
        val host = strictHost()
        var page by mutableStateOf(Color.White)
        private var nanos = 0L

        init {
            host.apply(
                CreateSurface(
                    SURFACE,
                    ComposeCupertinoRenderer.catalogId,
                    components = components.map(::json),
                    dataModel = json(data),
                )
            )
        }

        val scene =
            ImageComposeScene(W, H, Density(3f), Dispatchers.Unconfined) {
                Box(Modifier.fillMaxSize().background(page)) {
                    wrap { SduiSurface(host, SURFACE, ComposeCupertinoRenderer) }
                }
            }

        val state
            get() = host.getSurface(SURFACE)!!

        /** Sets the surface's mode and the page that goes with it. */
        fun mode(mode: ThemeMode) {
            state.updateMode(mode)
            page = if (mode == ThemeMode.DARK) Color.Black else Color.White
        }

        fun frame(): IntArray {
            // 600 ms in six steps: the dialog fades in over this time.
            repeat(5) {
                nanos += 100_000_000
                scene.render(nanos)
            }
            nanos += 100_000_000
            val bitmap = Bitmap.makeFromImage(scene.render(nanos))
            return IntArray(W * H) { bitmap.getColor(it % W, it / W) }
        }

        /** A pointer press and release at [at]. */
        fun tap(at: Offset) {
            scene.render(nanos)
            scene.sendPointerEvent(PointerEventType.Move, at)
            scene.sendPointerEvent(PointerEventType.Press, at)
            scene.render(nanos + 1_000_000)
            scene.sendPointerEvent(PointerEventType.Release, at)
            nanos += 2_000_000
            scene.render(nanos)
        }

        fun call(name: String, args: JsonObject) {
            host.apply(
                CallRendererFunction(
                    "f1",
                    FunctionInvocation(name, ComposeCupertinoRenderer.catalogId, args),
                    SURFACE,
                )
            )
        }

        /** Waits for a `call`, which the host runs on another thread, to reach the surface. */
        fun awaitApplied(applied: () -> Boolean) {
            val deadline = TimeSource.Monotonic.markNow() + 10.seconds
            while (!applied() && deadline.hasNotPassedNow()) Thread.sleep(5)
            assertTrue(applied(), "the call was not applied within 10 s")
        }

        fun close() {
            assertEquals(emptyList(), host.emittedErrors.toList())
            scene.close()
        }
    }

    // --- pixels --------------------------------------------------------------------------------

    private fun IntArray.count(
        color: Color,
        tol: Int = 2,
        xs: IntRange = 0 until W,
        ys: IntRange = 0 until H,
    ): Int {
        val want = color.toArgb()
        var found = 0
        for (y in ys) for (x in xs) {
            val got = this[y * W + x]
            if (
                (0..2).all { shift ->
                    val s = shift * 8
                    kotlin.math.abs(((got shr s) and 0xFF) - ((want shr s) and 0xFF)) <= tol
                }
            ) {
                found++
            }
        }
        return found
    }

    private fun IntArray.has(
        color: Color,
        min: Int = 3,
        xs: IntRange = 0 until W,
        ys: IntRange = 0 until H,
    ) = count(color, xs = xs, ys = ys) >= min

    /** The box around every pixel of [color]; fails when there is none. */
    private fun IntArray.box(color: Color, min: Int = 20): Pair<IntRange, IntRange> {
        val want = color.toArgb()
        val xs = mutableListOf<Int>()
        val ys = mutableListOf<Int>()
        for (y in 0 until H) for (x in 0 until W) {
            if (this[y * W + x] == want) {
                xs += x
                ys += y
            }
        }
        assertTrue(xs.size >= min, "no ${color.toArgb().toUInt().toString(16)} region")
        return (xs.min()..xs.max()) to (ys.min()..ys.max())
    }

    private fun CupertinoColor.of(dark: Boolean) = if (dark) this.dark else light

    private fun CupertinoColor.otherThan(dark: Boolean) = if (dark) light else this.dark

    // --- components ----------------------------------------------------------------------------

    private val switchOn =
        """{"id":"root","component":"CupertinoSwitch","label":"Wi-Fi","value":{"@path":"/s/on"}}"""
    private val switchData = """{"s":{"on":true}}"""
    private val segments =
        """{"id":"root","component":"CupertinoSegmentedControl","options":[{"label":"Day","value":"day"},{"label":"Week","value":"week"},{"label":"Month","value":"month"}],"value":{"@path":"/s/range"}}"""
    private val segmentData = """{"s":{"range":"week"}}"""

    private fun button(filled: Boolean, extra: String = "") =
        """{"id":"root","component":"CupertinoButton","label":"Continue","filled":$filled$extra,"onClick":{"event":{"name":"go"}}}"""

    private val slider =
        """{"id":"root","component":"CupertinoSlider","value":{"@path":"/s/volume"},"min":0,"max":100}"""
    private val sliderData = """{"s":{"volume":40}}"""
    private val indicator = """{"id":"root","component":"CupertinoActivityIndicator"}"""
    private val alert =
        """{"id":"root","component":"CupertinoAlertDialog","trigger":"open","title":"Delete note?","message":"This cannot be undone.","confirmLabel":"Delete","cancelLabel":"Cancel","destructive":true,"onConfirm":{"event":{"name":"confirmed"}}}"""
    private val alertTrigger =
        """{"id":"open","component":"CupertinoButton","label":"Open","onClick":{"event":{"name":"opened"}}}"""
    private val openAt = Offset(90f, 60f)

    private fun alertRig(wrap: @Composable (@Composable () -> Unit) -> Unit = { it() }) =
        Rig(listOf(alert, alertTrigger), wrap = wrap)

    // --- T2 ------------------------------------------------------------------------------------

    @Test
    fun allSixControlsDrawTheModesColoursInLightAndDark() {
        val frames = mutableMapOf<String, MutableList<IntArray>>()
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            fun frameOf(name: String, rig: Rig, open: Boolean = false): IntArray {
                rig.frame()
                rig.mode(mode)
                if (open) rig.tap(openAt)
                val frame = rig.frame()
                rig.close()
                frames.getOrPut(name) { mutableListOf() } += frame
                return frame
            }

            // Switch: label, on-track, off-track.
            val on = frameOf("switch", Rig(listOf(switchOn), switchData))
            assertTrue(on.has(CupertinoColor.Success.of(dark), 200), "$mode switch on-track")
            assertTrue(
                on.has(CupertinoColor.Label.of(dark), 3, xs = 0 until 90),
                "$mode switch label",
            )
            assertTrue(!on.has(CupertinoColor.Success.otherThan(dark)), "$mode other success")
            val off = frameOf("switchOff", Rig(listOf(switchOn), """{"s":{"on":false}}"""))
            assertTrue(off.has(CupertinoColor.Track.of(dark), 200), "$mode switch off-track")

            // Segments: capsule, pill and label inside the capsule.
            val seg = frameOf("segments", Rig(listOf(segments), segmentData))
            val (cx, cy) = seg.box(CupertinoColor.Track.of(dark))
            assertTrue(seg.has(CupertinoColor.SegmentPill.of(dark), 100, cx, cy), "$mode pill")
            assertTrue(seg.has(CupertinoColor.Label.of(dark), 3, cx, cy), "$mode segment label")

            // Button: filled label against its fill; plain label against the page.
            val filled = frameOf("filled", Rig(listOf(button(true))))
            val (fx, fy) = filled.box(CupertinoColor.Tint.of(dark))
            assertTrue(filled.has(CupertinoColor.OnTint.of(dark), 3, fx, fy), "$mode filled label")
            assertTrue(!filled.has(CupertinoColor.Tint.otherThan(dark)), "$mode other tint")
            val plain = frameOf("plain", Rig(listOf(button(false))))
            assertTrue(plain.has(CupertinoColor.Tint.of(dark)), "$mode plain label")

            // Slider: fill, track, thumb (white, so visible only against the dark page).
            val sl = frameOf("slider", Rig(listOf(slider), sliderData))
            assertTrue(sl.has(CupertinoColor.Tint.of(dark), 100), "$mode slider fill")
            assertTrue(sl.has(CupertinoColor.Track.of(dark), 100), "$mode slider track")
            if (dark) assertTrue(sl.has(CupertinoColor.Thumb.of(dark), 100), "slider thumb")

            // Indicator: the head spoke is always fully opaque.
            val spin = frameOf("indicator", Rig(listOf(indicator)))
            assertTrue(spin.has(CupertinoColor.SecondaryLabel.of(dark)), "$mode spoke")

            // Alert: opened by a press and release on the trigger.
            val shown = frameOf("alert", alertRig(), open = true)
            assertTrue(shown.has(CupertinoColor.Label.of(dark)), "$mode title and message")
            assertTrue(shown.has(CupertinoColor.Separator.of(dark), 100), "$mode separator")
            assertTrue(shown.has(CupertinoColor.Destructive.of(dark)), "$mode confirm")
            assertTrue(shown.has(CupertinoColor.Tint.of(dark)), "$mode cancel")
            if (dark) {
                assertTrue(shown.has(CupertinoColor.AlertSurface.of(dark), 1000), "alert surface")
                assertTrue(!shown.has(CupertinoColor.Destructive.otherThan(dark)), "other red")
            }
        }
        for ((name, pair) in frames) {
            assertNotEquals(pair[0].toList(), pair[1].toList(), "$name light and dark differ")
        }
    }

    // --- T3 ------------------------------------------------------------------------------------

    private fun modeArgs(mode: String) = buildJsonObject {
        put("mode", mode)
        put("surfaceId", SURFACE)
    }

    @Test
    fun setThemeModeOnALiveSurfaceRecoloursASwitchBothWays() {
        val rig = Rig(listOf(switchOn), switchData)
        val surface = rig.state
        rig.frame()
        rig.mode(ThemeMode.LIGHT)
        assertTrue(rig.frame().has(CupertinoColor.Success.light, 200))
        rig.call("setThemeMode", modeArgs("dark"))
        rig.awaitApplied { rig.state.modeOverride == ThemeMode.DARK }
        rig.page = Color.Black
        assertTrue(rig.frame().has(CupertinoColor.Success.dark, 200), "dark after call")
        rig.call("setThemeMode", modeArgs("light"))
        rig.awaitApplied { rig.state.modeOverride == ThemeMode.LIGHT }
        rig.page = Color.White
        assertTrue(rig.frame().has(CupertinoColor.Success.light, 200), "light after call")
        assertSame(surface, rig.host.getSurface(SURFACE))
        rig.close()
    }

    @Test
    fun setThemeOnALiveSurfaceRecoloursAControlThatReadsTheToken() {
        val rig = Rig(listOf(button(true)), "{}")
        val surface = rig.state
        rig.frame()
        rig.mode(ThemeMode.LIGHT)
        assertTrue(rig.frame().has(CupertinoColor.Tint.light, 200), "default before the call")
        rig.call(
            "setTheme",
            buildJsonObject {
                put("surfaceId", SURFACE)
                put(
                    "theme",
                    buildJsonObject {
                        put("colors", buildJsonObject { put("primary", "#FF112233") })
                    },
                )
            },
        )
        rig.awaitApplied { rig.state.theme != null }
        assertTrue(rig.frame().has(Color(0xFF112233), 200), "token after the call")
        assertSame(surface, rig.host.getSurface(SURFACE))
        rig.close()
    }

    @Test
    fun anOpenAlertStaysOpenAndRecoloursWhenTheModeChanges() {
        val rig = alertRig()
        val surface = rig.state
        rig.frame()
        rig.mode(ThemeMode.LIGHT)
        rig.tap(openAt)
        assertTrue(rig.frame().has(CupertinoColor.Separator.light, 100), "open in light")
        rig.call("setThemeMode", modeArgs("dark"))
        rig.awaitApplied { rig.state.modeOverride == ThemeMode.DARK }
        rig.page = Color.Black
        val dark = rig.frame()
        assertTrue(dark.has(CupertinoColor.AlertSurface.dark, 1000), "still open, dark")
        assertTrue(dark.has(CupertinoColor.Separator.dark, 100))
        rig.call("setThemeMode", modeArgs("light"))
        rig.awaitApplied { rig.state.modeOverride == ThemeMode.LIGHT }
        rig.page = Color.White
        assertTrue(rig.frame().has(CupertinoColor.Separator.light, 100), "still open, light")
        assertSame(surface, rig.host.getSurface(SURFACE))
        rig.close()
    }

    // --- T4 ------------------------------------------------------------------------------------

    private val tokenLight = Color(0xFF00AA55)
    private val tokenDark = Color(0xFFAA0055)

    private fun pair(light: String? = "#00AA55", dark: String? = "#AA0055", ref: String? = null) =
        ColorToken(light = light, dark = dark, ref = ref)

    private fun themed(
        colors: Map<String, ColorToken>,
        mode: ThemeMode,
        components: List<String>,
        data: String = "{}",
        open: Boolean = false,
    ): IntArray {
        val rig = Rig(components, data)
        rig.state.updateTheme(ThemeSpec(colors = colors))
        rig.frame()
        rig.mode(mode)
        if (open) rig.tap(openAt)
        val frame = rig.frame()
        rig.close()
        return frame
    }

    @Test
    fun eachOfTheNineTokensChangesOneControlThatReadsIt() {
        val cases =
            listOf(
                Triple("primary", listOf(button(true)), "{}"),
                Triple("onPrimary", listOf(button(true)), "{}"),
                Triple("success", listOf(switchOn), switchData),
                Triple("onSurface", listOf(switchOn), switchData),
                Triple("onSurfaceVariant", listOf(indicator), "{}"),
                Triple("surfaceVariant", listOf(slider), sliderData),
                Triple("error", listOf(alert, alertTrigger), "{}"),
                Triple("outlineVariant", listOf(alert, alertTrigger), "{}"),
                Triple("surface", listOf(alert, alertTrigger), "{}"),
            )
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val want = if (mode == ThemeMode.DARK) tokenDark else tokenLight
            for ((token, components, data) in cases) {
                val frame =
                    themed(
                        mapOf(token to pair()),
                        mode,
                        components,
                        data,
                        open = components.size == 2,
                    )
                assertTrue(frame.has(want, 3), "$mode $token")
            }
        }
    }

    @Test
    fun aThemeWithOnlyAnUnrelatedTokenGivesTheModesIosDefault() {
        val unrelated = mapOf("tertiary" to pair())
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val frame = themed(unrelated, mode, listOf(button(true)))
            assertTrue(frame.has(CupertinoColor.Tint.of(dark), 100), "$mode")
            assertTrue(
                !frame.has(tokenLight) && !frame.has(tokenDark),
                "$mode unrelated token used",
            )
        }
    }

    @Test
    fun anAliasResolvesACycleGivesTheDefaultAndALightOnlyTokenServesDark() {
        val aliased = mapOf("primary" to pair(null, null, ref = "brand"), "brand" to pair())
        assertTrue(
            themed(aliased, ThemeMode.DARK, listOf(button(true))).has(tokenDark, 100),
            "alias",
        )
        val cycle =
            mapOf(
                "primary" to pair(null, null, ref = "a"),
                "a" to pair(null, null, ref = "primary"),
            )
        assertTrue(
            themed(cycle, ThemeMode.DARK, listOf(button(true))).has(CupertinoColor.Tint.dark, 100),
            "cycle",
        )
        val lightOnly = mapOf("primary" to pair(light = "#00AA55", dark = null))
        assertTrue(
            themed(lightOnly, ThemeMode.DARK, listOf(button(true))).has(tokenLight, 100),
            "light-only in dark",
        )
        val badHex = mapOf("primary" to pair(light = "not-a-colour", dark = "not-a-colour"))
        assertTrue(
            themed(badHex, ThemeMode.DARK, listOf(button(true))).has(CupertinoColor.Tint.dark, 100),
            "bad hex",
        )
    }

    @Test
    fun aThemeSentToALiveSurfaceChangesAControl() {
        val rig = Rig(listOf(button(true)))
        rig.frame()
        rig.mode(ThemeMode.LIGHT)
        assertTrue(rig.frame().has(CupertinoColor.Tint.light, 100))
        rig.state.updateTheme(ThemeSpec(colors = mapOf("primary" to pair())))
        assertTrue(rig.frame().has(tokenLight, 100), "after the theme")
        rig.close()
    }

    // --- T5 ------------------------------------------------------------------------------------

    @Test
    fun theModeComesFromTheHostThenTheSurfaceThenThePlatform() {
        val host =
            @Composable { content: @Composable () -> Unit ->
                CompositionLocalProvider(LocalThemeMode provides ThemeMode.DARK) { content() }
            }
        val dark = Rig(listOf(button(true)), wrap = host)
        assertTrue(dark.frame().has(CupertinoColor.Tint.dark, 100), "host dark on a SYSTEM surface")
        dark.close()

        val light = Rig(listOf(button(true)), wrap = host)
        light.state.updateMode(ThemeMode.LIGHT)
        assertTrue(light.frame().has(CupertinoColor.Tint.light, 100), "explicit LIGHT wins")
        light.close()

        var system = false
        val neither =
            Rig(listOf(button(true))) { content ->
                system = isSystemInDarkTheme()
                content()
            }
        assertTrue(
            neither.frame().has(CupertinoColor.Tint.of(system), 100),
            "platform setting ($system)",
        )
        neither.close()
    }

    // --- T6 ------------------------------------------------------------------------------------

    // Plain sRGB: Compose's `lerp` blends in Oklab.
    private fun halfOverPage(color: Color) =
        Color((1f + color.red) / 2f, (1f + color.green) / 2f, (1f + color.blue) / 2f)

    @Test
    fun aDisabledControlDrawsItsColourAtHalfOpacity() {
        fun lit(components: List<String>, data: String = "{}"): IntArray {
            val rig = Rig(components, data)
            rig.mode(ThemeMode.LIGHT)
            val frame = rig.frame()
            rig.close()
            return frame
        }
        val off = """{"s":{"on":false,"range":"week","volume":40}}"""
        val cases =
            listOf(
                Triple("button", CupertinoColor.Tint, listOf(button(true, ""","enabled":false"""))),
                Triple(
                    "switch",
                    CupertinoColor.Track,
                    listOf(switchOn.replace("}}", """},"enabled":false}""")),
                ),
                Triple(
                    "segments",
                    CupertinoColor.Track,
                    listOf(segments.replace("}}", """},"enabled":false}""")),
                ),
                Triple(
                    "slider",
                    CupertinoColor.Tint,
                    listOf(slider.replace("\"max\":100", "\"max\":100,\"enabled\":false")),
                ),
            )
        for ((name, role, components) in cases) {
            val frame = lit(components, off)
            assertTrue(frame.has(halfOverPage(role.light), 100), "$name half colour")
            assertTrue(frame.count(role.light, tol = 0) < 100, "$name full colour")
        }
        // A literal value with enabled true looks the same.
        val literalSwitch =
            """{"id":"root","component":"CupertinoSwitch","label":"Wi-Fi","value":false,"enabled":true}"""
        val literal = lit(listOf(literalSwitch))
        assertTrue(literal.has(halfOverPage(CupertinoColor.Track.light), 100), "literal switch")
    }

    private companion object {
        const val SURFACE = "s"
        const val W = 1000
        const val H = 600
    }
}
