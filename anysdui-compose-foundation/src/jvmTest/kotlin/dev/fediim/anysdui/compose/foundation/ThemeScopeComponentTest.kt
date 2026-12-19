package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.CompositeCatalogRenderer
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.LocalThemeMode
import dev.fediim.anysdui.runtime.LocalThemeSpec
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SduiTransport
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.SurfaceState
import dev.fediim.anysdui.runtime.resolveThemeColorOrNull
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemePolicy
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.decodeThemeSpec
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

internal const val PROBE_CATALOG = "urn:test:probe-themescope:1.0.0"

/** What one composition of a `Probe` saw. */
internal class ProbeSeen(
    val id: String,
    val text: String?,
    val tone: Color?,
    val mode: ThemeMode,
    val scopeState: SurfaceState?,
    val scope: RenderScope,
    val spec: ThemeSpec?,
)

internal class ProbeLog {
    val seen = mutableListOf<ProbeSeen>()

    fun last(id: String): ProbeSeen = seen.last { it.id == id }
}

/** `Probe` records the theme it is drawn under and sends its `onClick` action when pressed. */
internal class ThemeProbeRenderer(private val log: ProbeLog) : CatalogRenderer {
    override val catalogId: String = PROBE_CATALOG
    override val supportedComponentNames = setOf("Probe")

    override fun canRender(componentName: String) = true

    @Composable
    override fun Render(node: ComponentNode, scope: RenderScope) {
        val text = scope.string(node, "text")
        val tone = resolveThemeColorOrNull("tone")
        val mode = LocalThemeMode.current
        val press = scope.action(node, "onClick")
        log.seen +=
            ProbeSeen(
                node.id,
                text,
                tone,
                mode,
                LocalRenderScope.current?.state,
                scope,
                LocalThemeSpec.current,
            )
        Box(Modifier.testTag(node.id).size(20.dp, 10.dp).clickable { press() }) {
            BasicText(text.orEmpty())
        }
    }
}

internal class SentTransport : SduiTransport {
    val sent = mutableListOf<A2uiMessage>()
    override val incoming: Flow<A2uiMessage> = emptyFlow()

    override fun send(message: A2uiMessage) {
        sent += message
    }

    val actions: List<Action>
        get() = sent.filterIsInstance<Action>()
}

internal fun obj(json: String): JsonObject = Json.parseToJsonElement(json) as JsonObject

/** A node of the probe catalog. */
internal fun probe(id: String, extra: String = ""): JsonObject =
    obj("""{"id":"$id","component":"Probe","@catalogId":"$PROBE_CATALOG"$extra}""")

internal fun column(id: String, vararg children: String): JsonObject =
    obj("""{"id":"$id","component":"Column","children":[${children.joinToString { "\"$it\"" }}]}""")

internal fun themeScope(id: String, theme: String, child: String): JsonObject =
    obj("""{"id":"$id","component":"ThemeScope","theme":$theme,"children":["$child"]}""")

/** A theme whose `Probe` default text is [text]. */
internal fun textTheme(text: String, extra: String = ""): String =
    """{"components":{"Probe":{"defaults":{"properties":{"text":"$text"}}}}$extra}"""

internal const val LIGHT = ""","mode":"light""""
internal const val DARK = ""","mode":"dark""""

internal const val TONE = ""","colors":{"tone":{"light":"#FF0000FF","dark":"#FFFF0000"}}"""

/** Runs [block] with `SduiDiagnostics` captured, and returns what it reported. */
internal fun <T> capturingDiagnostics(block: () -> T): Pair<T, List<String>> {
    val previous = SduiDiagnostics.handler
    val lines = mutableListOf<String>()
    SduiDiagnostics.handler = { synchronized(lines) { lines += it } }
    try {
        return block() to lines.toList()
    } finally {
        SduiDiagnostics.handler = previous
    }
}

private val probeValidator: CatalogValidator =
    CatalogValidator.fromJsonString(
        """{"catalogId":"$PROBE_CATALOG","components":{"Probe":{"type":"object","properties":{"component":{"const":"Probe"}},"required":["component"]}}}"""
    )

/**
 * A surface "s" of the foundation catalog beside the probe catalog (and [extra] renderers), on a
 * host when [useHost], else on a bare [SurfaceState].
 */
internal class ScopeFixture(
    components: List<JsonObject>,
    surfaceTheme: String? = null,
    useHost: Boolean = false,
    policy: ThemePolicy = ThemePolicy.MERGE,
    maxThemeChars: Int = SurfaceHost.DEFAULT_MAX_THEME_CHARS,
    extra: List<CatalogRenderer> = emptyList(),
    validator: CatalogValidator? = null,
    registered: Boolean = false,
    mode: ValidationMode? = null,
    val data: JsonObject = JsonObject(emptyMap()),
) {
    val log = ProbeLog()
    val transport = SentTransport()
    val renderer: CatalogRenderer =
        CompositeCatalogRenderer(listOf(ComposeFoundationRenderer, ThemeProbeRenderer(log)) + extra)
    val host: SurfaceHost?
    val state: SurfaceState

    init {
        val theme: ThemeSpec? = surfaceTheme?.let { decodeThemeSpec(obj(it)).getOrThrow() }
        val create =
            CreateSurface(
                "s",
                ComposeFoundationRenderer.catalogId,
                components = components,
                dataModel = data,
            )
        if (registered) {
            host =
                SurfaceHost(
                    listOf(
                        CatalogRegistration(ComposeFoundationRenderer, strictFoundationValidator()),
                        CatalogRegistration(ThemeProbeRenderer(log), probeValidator),
                    ),
                    transport = transport,
                    validationMode = mode ?: ValidationMode.LENIENT,
                    maxThemeChars = maxThemeChars,
                    hostTheme = theme,
                    themePolicy = policy,
                )
            host.apply(create)
            state = host.surfaces.getValue("s")
        } else if (useHost) {
            host =
                SurfaceHost(
                    transport = transport,
                    validator = validator,
                    validationMode =
                        mode
                            ?: if (validator != null) ValidationMode.STRICT
                            else ValidationMode.LENIENT,
                    maxThemeChars = maxThemeChars,
                    hostTheme = theme,
                    themePolicy = policy,
                )
            host.apply(create)
            state = host.surfaces.getValue("s")
        } else {
            host = null
            state = SurfaceState("s", ComposeFoundationRenderer.catalogId, transport)
            state.apply(create)
            if (theme != null) state.updateTheme(theme)
        }
    }

    fun update(vararg components: JsonObject) {
        val message = UpdateComponents("s", components.toList())
        host?.apply(message) ?: state.apply(message)
    }
}

@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.show(fx: ScopeFixture) {
    setContent {
        SduiSurface(
            fx.state,
            fx.renderer,
            errorComponent = { n, e -> throw AssertionError("render error in ${n.id}", e) },
        )
    }
    waitForIdle()
}

/** Gradle runs this module's tests from its directory; an IDE may run them from the root. */
internal fun vendoredCatalog(name: String): String =
    listOf(File("../contract/catalogs/$name"), File("contract/catalogs/$name"))
        .first { it.exists() }
        .readText()

internal fun strictFoundationValidator(): CatalogValidator =
    CatalogValidator.fromJsonString(
        vendoredCatalog("compose-foundation-catalog.json"),
        vendoredCatalog("anysdui_types.compose-foundation.json"),
    )

/** The nodes of the surface's tree: one `Probe` outside the scope, one inside. */
private fun outsideAndInside(scopeTheme: String, vararg extra: JsonObject) =
    listOf(
        column("root", "out", "ts"),
        probe("out"),
        themeScope("ts", scopeTheme, "in"),
        probe("in"),
        *extra,
    )

@OptIn(ExperimentalTestApi::class)
class ThemeScopeComponentTest {

    @Test
    fun aThemeScopeComponentOverrideAppliesInsideOnly() = runComposeUiTest {
        val fx = ScopeFixture(outsideAndInside(textTheme("inner")), textTheme("surface"))
        show(fx)
        assertEquals("inner", fx.log.last("in").text)
        assertEquals("surface", fx.log.last("out").text)
    }

    @Test
    fun aDarkThemeScopeOnALightSurfaceResolvesDarkTokens() = runComposeUiTest {
        val fx =
            ScopeFixture(
                outsideAndInside("""{"mode":"dark"}"""),
                textTheme("surface", LIGHT + TONE),
            )
        show(fx)
        val inside = fx.log.last("in")
        assertEquals(Color(0xFFFF0000), inside.tone)
        assertEquals(ThemeMode.DARK, inside.mode)
        val outside = fx.log.last("out")
        assertEquals(Color(0xFF0000FF), outside.tone)
        assertEquals(ThemeMode.LIGHT, outside.mode)
    }

    private fun ComposeUiTest.refusedThemeKeepsTheEnclosingTheme(fx: ScopeFixture) {
        val (_, diagnostics) = capturingDiagnostics { show(fx) }
        val inside = fx.log.last("in")
        assertEquals("surface", inside.text)
        assertEquals(ThemeMode.LIGHT, inside.mode)
        assertEquals(1, diagnostics.count { "ThemeScope" in it }, "$diagnostics")
    }

    private val surfaceTheme = textTheme("surface", LIGHT)

    @Test
    fun anOverSizeThemeRendersUnderTheEnclosingTheme() = runComposeUiTest {
        val fx =
            ScopeFixture(
                outsideAndInside(textTheme("inner")),
                surfaceTheme,
                registered = true,
                maxThemeChars = 64,
            )
        refusedThemeKeepsTheEnclosingTheme(fx)
        assertEquals(emptyList(), fx.host!!.emittedErrors.toList())
    }

    @Test
    fun aTooDeepThemeRendersUnderTheEnclosingTheme() = runComposeUiTest {
        var deep: JsonElement = JsonObject(emptyMap())
        repeat(70) { deep = JsonObject(mapOf("a" to deep)) }
        val nodes =
            listOf(
                column("root", "out", "ts"),
                probe("out"),
                JsonObject(
                    obj("""{"id":"ts","component":"ThemeScope","children":["in"]}""") +
                        ("theme" to deep)
                ),
                probe("in"),
            )
        refusedThemeKeepsTheEnclosingTheme(ScopeFixture(nodes, surfaceTheme))
    }

    @Test
    fun aThemeCheckThemeSpecRefusesRendersUnderTheEnclosingTheme() = runComposeUiTest {
        val bad = """{"colors":{"tone":"not-a-colour"}}"""
        val fx = ScopeFixture(outsideAndInside(bad), surfaceTheme, registered = true)
        refusedThemeKeepsTheEnclosingTheme(fx)
        assertEquals(emptyList(), fx.host!!.emittedErrors.toList())
    }

    @Test
    fun hostOnlyPolicyIgnoresAValidTheme() = runComposeUiTest {
        val fx =
            ScopeFixture(
                outsideAndInside(textTheme("inner", DARK)),
                textTheme("host", LIGHT),
                useHost = true,
                policy = ThemePolicy.HOST_ONLY,
            )
        show(fx)
        assertEquals("host", fx.log.last("in").text)
        assertEquals(ThemeMode.LIGHT, fx.log.last("in").mode)
    }

    /** A scope of a composed surface: `RenderScope` cannot be constructed outside the runtime. */
    private fun ComposeUiTest.capturedScope(): RenderScope {
        var captured: RenderScope? = null
        val capture =
            object : CatalogRenderer {
                override val catalogId = PROBE_CATALOG
                override val supportedComponentNames = setOf("Probe")

                @Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {
                    captured = scope
                }
            }
        val state = SurfaceState("s", PROBE_CATALOG)
        state.apply(CreateSurface("s", PROBE_CATALOG, components = listOf(probe("root"))))
        setContent { SduiSurface(state, capture) }
        waitForIdle()
        return assertNotNull(captured)
    }

    private fun ComposeUiTest.passesWith(theme: JsonObject): List<ThemeSpec?> {
        val scope = capturedScope()
        val counter = mutableIntStateOf(0)
        val specs = mutableListOf<ThemeSpec?>()
        setContent {
            CompositionLocalProvider(LocalRenderScope provides scope) {
                val n = counter.intValue
                ThemeScope(theme) {
                    specs += LocalThemeSpec.current
                    n
                }
            }
        }
        waitForIdle()
        repeat(2) {
            counter.intValue++
            waitForIdle()
        }
        return specs
    }

    @Test
    fun recomposingWithTheSameThemeInstanceDoesNotCheckAgain() = runComposeUiTest {
        val specs = passesWith(obj("""{"mode":"dark"}"""))
        assertTrue(specs.size >= 3, "${specs.size} passes")
        specs.forEach { assertSame(specs.first(), it) }
        assertNotNull(specs.first())
    }

    @Test
    fun recomposingAnInvalidThemeReportsOnce() = runComposeUiTest {
        val (specs, diagnostics) =
            capturingDiagnostics { passesWith(obj("""{"colors":{"tone":"nope"}}""")) }
        assertTrue(specs.size >= 3, "${specs.size} passes")
        assertEquals(1, diagnostics.count { "ThemeScope" in it }, "$diagnostics")
    }

    @Test
    fun theThemeScopeExampleValidatesInStrictAndRenders() = runComposeUiTest {
        val host =
            SurfaceHost(
                listOf(CatalogRegistration(ComposeFoundationRenderer, strictFoundationValidator())),
                transport = SentTransport(),
                validationMode = ValidationMode.STRICT,
            )
        val messages = Json.parseToJsonElement(example("theme-scope-card")) as JsonArray
        val (_, diagnostics) =
            capturingDiagnostics {
                messages.forEach {
                    host.apply(
                        dev.fediim.anysdui.protocol.A2uiJson.decodeFromJsonElement(
                            dev.fediim.anysdui.protocol.A2uiMessageSerializer,
                            it,
                        )
                    )
                }
                setContent {
                    SduiSurface(
                        host.surfaces.getValue("themed"),
                        ComposeFoundationRenderer,
                        errorComponent = { n, e ->
                            throw AssertionError("render error in ${n.id}", e)
                        },
                    )
                }
                waitForIdle()
            }
        assertEquals(emptyList(), host.emittedErrors.toList())
        assertEquals(emptyList(), diagnostics)
        onNodeWithText("Dark inside the scope").assertExists()
    }

    private fun example(name: String): String =
        vendoredCatalog("compose-foundation/examples/$name.json")

    @Test
    fun anInnerThemeScopeWinsOverTheOuter() = runComposeUiTest {
        val nodes =
            listOf(
                column("root", "to"),
                themeScope("to", textTheme("outer"), "mid"),
                column("mid", "p_outer", "ti"),
                probe("p_outer"),
                themeScope("ti", textTheme("inner"), "p_inner"),
                probe("p_inner"),
            )
        val fx = ScopeFixture(nodes, textTheme("surface"))
        show(fx)
        assertEquals("inner", fx.log.last("p_inner").text)
        assertEquals("outer", fx.log.last("p_outer").text)
    }

    private fun themeWithDecoyChild(extra: String = "") =
        """{"components":{"ThemeScope":{"defaults":{"properties":{"children":["decoy"]}}}}$extra}"""

    @Test
    fun aThemeScopesOwnThemeNeverReplacesItsChild() = runComposeUiTest {
        val nodes =
            listOf(
                themeScope("root", themeWithDecoyChild(), "kid"),
                obj("""{"id":"kid","component":"Text","text":"kid"}"""),
                obj("""{"id":"decoy","component":"Text","text":"decoy"}"""),
            )
        val fx = ScopeFixture(nodes)
        show(fx)
        onNodeWithText("kid").assertExists()
        onNodeWithText("decoy").assertDoesNotExist()
    }

    @Test
    fun aThemeScopesOwnThemeNeverReplacesAChildItInheritedFromTheSurfaceTheme() = runComposeUiTest {
        val nodes =
            listOf(
                obj("""{"id":"root","component":"ThemeScope","theme":${themeWithDecoyChild()}}"""),
                obj("""{"id":"kid","component":"Text","text":"kid"}"""),
                obj("""{"id":"decoy","component":"Text","text":"decoy"}"""),
            )
        val fx =
            ScopeFixture(
                nodes,
                """{"components":{"ThemeScope":{"defaults":{"properties":{"children":["kid"]}}}}}""",
            )
        show(fx)
        onNodeWithText("kid").assertExists()
        onNodeWithText("decoy").assertDoesNotExist()
    }

    @Test
    fun reSendingTheThemeScopeWithANewThemeChecksAndAppliesIt() = runComposeUiTest {
        val fx = ScopeFixture(outsideAndInside(textTheme("one")), textTheme("surface"))
        show(fx)
        assertEquals("one", fx.log.last("in").text)
        fx.update(themeScope("ts", textTheme("two"), "in"))
        waitForIdle()
        assertEquals("two", fx.log.last("in").text)
    }

    @Test
    fun twoDifferentInvalidThemesInTurnReportTwice() = runComposeUiTest {
        val fx =
            ScopeFixture(
                outsideAndInside("""{"colors":{"tone":"bad-one"}}"""),
                textTheme("surface"),
            )
        val (_, diagnostics) =
            capturingDiagnostics {
                show(fx)
                fx.update(themeScope("ts", """{"colors":{"tone":"bad-two"}}""", "in"))
                waitForIdle()
            }
        assertEquals(2, diagnostics.count { "ThemeScope" in it }, "$diagnostics")
        assertEquals("surface", fx.log.last("in").text)
    }

    @Test
    fun strictIngressRefusesASchemaInvalidTheme() = runComposeUiTest {
        val fx =
            ScopeFixture(
                listOf(obj("""{"id":"root","component":"Text","text":"hello"}""")),
                useHost = true,
                validator = strictFoundationValidator(),
            )
        fx.update(
            obj("""{"id":"root","component":"Column","children":["ts"]}"""),
            themeScope("ts", """{"mode":"purple"}""", "root_text"),
            obj("""{"id":"root_text","component":"Text","text":"kid"}"""),
        )
        val errors = fx.host!!.emittedErrors.filterIsInstance<A2uiError.Validation>()
        assertTrue(
            errors.any { it.path.contains("/theme") },
            "no theme error in ${fx.host.emittedErrors.toList()}",
        )
        assertNull(fx.state.components["ts"])
    }

    @Test
    fun aCompositeStrictHostRefusesASchemaInvalidThemeAndAcceptsAValidOne() = runComposeUiTest {
        val fx =
            ScopeFixture(
                listOf(
                    column("root", "ts"),
                    themeScope("ts", """{"mode":"dark"}""", "p"),
                    probe("p"),
                ),
                registered = true,
                mode = ValidationMode.STRICT,
            )
        assertEquals(emptyList(), fx.host!!.emittedErrors.toList())
        assertNotNull(fx.state.components["ts"])
        fx.update(themeScope("ts", """{"mode":"purple"}""", "p"))
        val errors = fx.host.emittedErrors.filterIsInstance<A2uiError.Validation>()
        assertTrue(
            errors.any {
                it.path == "/components/0/theme" || it.path.startsWith("/components/0/theme/")
            },
            "$errors",
        )
        assertEquals(1, errors.size, "$errors")
    }

    @Test
    fun aSingleValidatorLenientHostRendersARefusedThemeUnderTheEnclosingTheme() = runComposeUiTest {
        val nodes =
            listOf(
                themeScope("root", """{"colors":{"tone":"not-a-colour"}}""", "kid"),
                obj("""{"id":"kid","component":"Text","text":"kid"}"""),
            )
        val fx =
            ScopeFixture(
                nodes,
                useHost = true,
                validator = strictFoundationValidator(),
                mode = ValidationMode.LENIENT,
            )
        val (_, diagnostics) = capturingDiagnostics { show(fx) }
        onNodeWithText("kid").assertExists()
        assertEquals(1, diagnostics.count { "ThemeScope" in it }, "$diagnostics")
        assertEquals(emptyList(), fx.host!!.emittedErrors.toList())
    }

    private fun templateOfThemeScopes(theme: String, rows: Int): ScopeFixture =
        ScopeFixture(
            listOf(
                obj(
                    """{"id":"root","component":"Column","children":{"componentId":"ts","path":"/items"}}"""
                ),
                themeScope("ts", theme, "p"),
                probe("p"),
            ),
            textTheme("surface"),
            data = obj("""{"items":[${(1..rows).joinToString(",")}]}"""),
        )

    @Test
    fun theRowsOfATemplateShareOneCheckAndOneThemeSpec() = runComposeUiTest {
        val bad = templateOfThemeScopes("""{"colors":{"tone":"nope"}}""", 20)
        val (_, diagnostics) = capturingDiagnostics { show(bad) }
        onAllNodesWithTag("p").assertCountEquals(20)
        assertEquals(1, diagnostics.count { "ThemeScope" in it }, "$diagnostics")

        val good = templateOfThemeScopes(textTheme("inner"), 20)
        show(good)
        onAllNodesWithTag("p").assertCountEquals(20)
        val seen = good.log.seen.filter { it.id == "p" }
        assertTrue(seen.all { it.text == "inner" })
        seen.forEach { assertSame(seen.first().spec, it.spec) }
    }

    @Test
    fun aThemeScopeInsideEightOthersIsRefused() = runComposeUiTest {
        val nodes = mutableListOf(column("root", "ts1"))
        for (i in 1..9) {
            val child = if (i < 9) "ts${i + 1}" else "p"
            nodes += themeScope("ts$i", textTheme("level$i"), child)
        }
        nodes += probe("p")
        val fx = ScopeFixture(nodes, textTheme("surface"))
        val (_, diagnostics) = capturingDiagnostics { show(fx) }
        assertEquals("level8", fx.log.last("p").text)
        assertEquals(1, diagnostics.count { "ThemeScope 'ts9'" in it }, "$diagnostics")
    }

    @Test
    fun aSharedChildFanOutBuildsNoMoreThanTheLayerCapPerSurface() = runComposeUiTest {
        val levels = 5
        val width = 4
        val nodes = mutableListOf<JsonObject>()
        for (k in 1..levels) {
            val members = (0 until width).map { "ts${k}_$it" } + "p$k"
            nodes += column("col$k", *members.toTypedArray())
            nodes += probe("p$k")
            for (i in 0 until width) {
                val child = if (k < levels) "col${k + 1}" else "leaf"
                nodes += themeScope("ts${k}_$i", textTheme("level$k"), child)
            }
        }
        nodes += probe("leaf")
        val fx = ScopeFixture(listOf(column("root", "col1")) + nodes, textTheme("surface"))
        val (_, diagnostics) = capturingDiagnostics { show(fx) }
        val specs =
            (1..levels).flatMap { k -> fx.log.seen.filter { it.id == "p$k" } }.map { it.spec }
        assertTrue(specs.distinctBy { System.identityHashCode(it) }.size <= 64 + 1, "layers built")
        assertTrue(fx.log.seen.any { it.id == "leaf" && it.text != "level$levels" }, "none refused")
        assertEquals(1, diagnostics.count { "ThemeScope layers" in it }, "$diagnostics")
    }
}
