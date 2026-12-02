package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.text.font.FontWeight
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.SduiDecodeException
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * #1075: the renderer reads a number by the one grammar of `decimalOrNull`, so JVM, JS and Wasm
 * read one payload alike. Before, `RenderScope.number` (every generated renderer's number
 * property), the direct `weight`, a font weight and the number codec read the text with the
 * platform's `String.toDoubleOrNull`: `"8f"` was 8 on JVM only, `"0x10"` 16 on JS only, and `"+8"`,
 * `".5"` and `"5."` numbers on all three.
 */
class NumberReadTest {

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

    private object NoRenderer : CatalogRenderer {
        override val catalogId = "urn:anysdui:test:numbers"
        override val supportedComponentNames = setOf("Box")

        @Composable override fun Render(node: ComponentNode, scope: RenderScope) = Unit
    }

    /** Texts that are not written as a JSON number; the last three were numbers on every target. */
    private val refused = listOf("8f", "0x10", " 8", "+8", ".5", "5.", "010", "NaN", "Infinity")

    /**
     * A scope over a surface whose root holds [value] as `n` and as `weight`, quoted or as the
     * parser gives the token.
     */
    private fun rooted(value: String, quoted: Boolean): Pair<RenderScope, ComponentNode> {
        val json =
            if (quoted) Json.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(value))
            else value
        val state = SurfaceState("s", NoRenderer.catalogId)
        state.apply(
            CreateSurface(
                "s",
                NoRenderer.catalogId,
                components =
                    listOf(
                        Json.parseToJsonElement(
                            """{"id":"root","component":"Box","n":$json,"weight":$json}"""
                        ) as JsonObject
                    ),
            )
        )
        return RenderScope(state, NoRenderer) to state.components.getValue("root")
    }

    @Test
    fun aComponentsNumberPropertyIsReadByTheGrammar() {
        for (quoted in listOf(true, false)) {
            val (scope, node) = rooted("8", quoted)
            assertEquals(8.0, scope.number(node, "n"), "8 quoted=$quoted")
        }
        for (text in refused) {
            val (scope, node) = rooted(text, quoted = true)
            assertNull(scope.number(node, "n"), "\"$text\"")
        }
        for (text in refused.filter { it.trim() == it }) {
            val (scope, node) = rooted(text, quoted = false)
            assertNull(scope.number(node, "n"), text)
        }
    }

    /**
     * What the renderer reports for the direct `weight` of [value], composed outside a Row or
     * Column.
     */
    private fun weightReports(value: String, quoted: Boolean): List<String> {
        val (scope, node) = rooted(value, quoted)
        val reported = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { reported += it }
        val recomposer = Recomposer(Dispatchers.Unconfined)
        val composition = Composition(applier = UnitApplier(), parent = recomposer)
        try {
            composition.setContent { scope.modifier(node, emptyList()) }
        } finally {
            composition.dispose()
            recomposer.cancel()
            SduiDiagnostics.handler = original
        }
        return reported
    }

    @Test
    fun theDirectWeightIsReadByTheGrammar() {
        val outside =
            listOf("AnySDUI: surface 's': a 'weight' outside a ColumnScope or RowScope is ignored")
        assertEquals(outside, weightReports("2", quoted = false))
        assertEquals(outside, weightReports("2", quoted = true))
        // No number is read: the weight is reported as any unusable weight is, and never
        // reaches a Row or Column.
        val unusable =
            listOf(
                "AnySDUI: surface 's': a 'weight' that is not a finite number above zero is ignored"
            )
        for (text in refused) assertEquals(
            unusable,
            weightReports(text, quoted = true),
            "\"$text\"",
        )
        for (text in refused.filter { it.trim() == it }) assertEquals(
            unusable,
            weightReports(text, quoted = false),
            text,
        )
        assertEquals(
            emptyList(),
            weightReports("null", quoted = false),
            "a null weight is no weight",
        )
    }

    /**
     * `intOrNull` (kotlinx-serialization's own lexer) reads first, the grammar second, the weight
     * names last. #1083: nothing else is a weight. Kotlin's `toIntOrNull` read `"+400"` and digits
     * that are not ASCII as 400.
     */
    @Test
    fun aFontWeightIsReadByTheIntegerLexerThenTheGrammarThenByName() {
        for (text in listOf("400", " 400", "400 ", "0400", "4e2")) assertEquals(
            FontWeight(400),
            decodeFontWeight(JsonPrimitive(text)),
            "\"$text\"",
        )
        assertEquals(FontWeight(399), decodeFontWeight(JsonPrimitive("399.9")))
        assertEquals(FontWeight.W700, decodeFontWeight(JsonPrimitive("bold")))
        for (text in listOf("400.", "400f", "0x190")) assertFailsWith<SduiDecodeException>(
            "\"$text\""
        ) {
            decodeFontWeight(JsonPrimitive(text))
        }
        // Arabic-Indic, full-width and Devanagari digits, with and without a sign, and ASCII digits
        // with a plus.
        val notAscii =
            listOf(
                    listOf(0x664, 0x660, 0x660),
                    listOf(0xFF14, 0xFF10, 0xFF10),
                    listOf(0x96A, 0x966, 0x966),
                )
                .map { digits -> digits.joinToString("") { Char(it).toString() } }
                .flatMap { listOf(it, "-$it", "+$it") } + ("4" + Char(0x660) + Char(0x660))
        for (text in notAscii + "+400") {
            assertFailsWith<SduiDecodeException>(text.map { it.code.toString(16) }.toString()) {
                decodeFontWeight(JsonPrimitive(text))
            }
            // Unquoted, as a lenient parser hands the token on.
            if (text != "+400") continue
            assertFailsWith<SduiDecodeException>(text) {
                decodeFontWeight((Json.parseToJsonElement("[$text]") as JsonArray)[0])
            }
        }
    }

    /**
     * #1083: a number that is out of a Double's range is no number to a component, quoted or not,
     * literal or bound.
     */
    @Test
    fun aNumberPropertyThatIsNotFiniteIsReadAsAbsent() {
        for (text in listOf("1e999", "-1e999", "1E+400", "123456789e400")) {
            for (quoted in listOf(true, false)) {
                val (scope, node) = rooted(text, quoted)
                assertNull(scope.number(node, "n"), "$text quoted=$quoted")
            }
            val state = SurfaceState("s", NoRenderer.catalogId)
            state.apply(
                CreateSurface(
                    "s",
                    NoRenderer.catalogId,
                    components =
                        listOf(
                            Json.parseToJsonElement(
                                """{"id":"root","component":"Box","n":{"@path":"/n"}}"""
                            ) as JsonObject
                        ),
                    dataModel = Json.parseToJsonElement("""{"n":$text}""") as JsonObject,
                )
            )
            assertNull(
                RenderScope(state, NoRenderer).number(state.components.getValue("root"), "n"),
                "$text from the data model",
            )
        }
        // The largest finite Double is a number still.
        val (scope, node) = rooted("1.7976931348623157e308", quoted = false)
        assertEquals(Double.MAX_VALUE, scope.number(node, "n"))
    }

    /**
     * #1083: the weight diagnostics are one fixed line per surface, said once, with no component id
     * and no value in them.
     */
    @Test
    fun aWeightDiagnosticIsSaidOncePerSurfaceAndNamesNoComponent() {
        val longId = "w".repeat(5000)
        val reported = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { reported += it }
        try {
            for (surface in listOf("s1", "s2")) {
                val state = SurfaceState(surface, NoRenderer.catalogId)
                val scope = RenderScope(state, NoRenderer)
                val nodes =
                    listOf(
                        ComponentNode(
                            longId,
                            "Box",
                            Json.parseToJsonElement("""{"weight":-1}""") as JsonObject,
                        ),
                        ComponentNode(
                            "other",
                            "Box",
                            Json.parseToJsonElement("""{"weight":-0.5}""") as JsonObject,
                        ),
                        ComponentNode(
                            "x$longId",
                            "Box",
                            Json.parseToJsonElement("""{"weight":2}""") as JsonObject,
                        ),
                        ComponentNode(
                            "y",
                            "Box",
                            Json.parseToJsonElement("""{"weight":3}""") as JsonObject,
                        ),
                    )
                val ops =
                    listOf(
                        ModifierOp.Weight(Float.NaN, fill = true),
                        ModifierOp.Weight(-2f, fill = true),
                        ModifierOp.Weight(2f, fill = true),
                    )
                repeat(2) {
                    val recomposer = Recomposer(Dispatchers.Unconfined)
                    val composition = Composition(applier = UnitApplier(), parent = recomposer)
                    try {
                        composition.setContent {
                            for (node in nodes) scope.modifier(node, emptyList())
                            for (op in ops) scope.modifier(
                                ComponentNode("z$longId", "Box", JsonObject(emptyMap())),
                                listOf(op),
                            )
                        }
                    } finally {
                        composition.dispose()
                        recomposer.cancel()
                    }
                }
            }
        } finally {
            SduiDiagnostics.handler = original
        }
        assertEquals(
            listOf("s1", "s2").flatMap {
                listOf(
                    "AnySDUI: surface '$it': a 'weight' that is not a finite number above zero is ignored",
                    "AnySDUI: surface '$it': a 'weight' outside a ColumnScope or RowScope is ignored",
                )
            },
            reported,
        )
        // A surface id is echoed bounded.
        val state = SurfaceState("s".repeat(5000), NoRenderer.catalogId)
        val lines = mutableListOf<String>()
        SduiDiagnostics.handler = { lines += it }
        try {
            val recomposer = Recomposer(Dispatchers.Unconfined)
            val composition = Composition(applier = UnitApplier(), parent = recomposer)
            try {
                composition.setContent {
                    RenderScope(state, NoRenderer)
                        .modifier(
                            ComponentNode(
                                "a",
                                "Box",
                                Json.parseToJsonElement("""{"weight":-1}""") as JsonObject,
                            ),
                            emptyList(),
                        )
                }
            } finally {
                composition.dispose()
                recomposer.cancel()
            }
        } finally {
            SduiDiagnostics.handler = original
        }
        assertEquals(1, lines.size)
        assertEquals(true, lines.single().length < 200, lines.single().length.toString())
    }

    @Test
    fun theNumberCodecReadsAJsonNumberAndNoOtherToken() {
        fun token(text: String) = (Json.parseToJsonElement("[$text]") as JsonArray)[0]
        assertEquals(0.5, TwoWayCodec.Number.decode(token("0.5")))
        assertEquals(100.0, TwoWayCodec.Number.decode(token("1e2")))
        assertNull(
            TwoWayCodec.Number.decode(JsonPrimitive("0.5")),
            "a string is no number, as before",
        )
        for (text in listOf("+8", ".5", "5.", "010", "8f", "0x10", "NaN")) assertNull(
            TwoWayCodec.Number.decode(token(text)),
            text,
        )
    }
}
