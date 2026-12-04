package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.SduiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #1072: a modifier-op number sent as a JSON string is read by one grammar on JVM, JS and Wasm, by
 * STRICT and by the decoder alike: the text of a JSON number is that number, any other text is no
 * number. Before, both read the text with the platform's `String.toDoubleOrNull`, so `"8f"` was 8
 * on JVM only and `"0x10"` was 16 on JS only.
 */
class JsonStringNumberTest {

    private val validator =
        CatalogValidator.fromJsonString(
            """
            {
              "catalogId": "urn:test:string-number:1.0.0",
              "components": {
                "Cell": {
                  "type": "object",
                  "properties": {
                    "component": { "const": "Cell" },
                    "modifier": { "${'$'}ref": "anysdui_types.test.json#/${'$'}defs/ModifierOps" }
                  },
                  "required": ["component"]
                }
              }
            }
            """
                .trimIndent()
        )

    private fun strictErrors(op: JsonObject): List<String> {
        val node = buildJsonObject {
            put("id", "root")
            put("component", "Cell")
            put("modifier", buildJsonArray { add(op) })
        }
        return validator
            .validateTree(listOf(node), "s", ValidationMode.STRICT, validator.catalogId)
            .errors
            .map { it.message }
    }

    /** The decoded op, or null when the op does not decode. */
    private fun decoded(op: JsonObject): ModifierOp? =
        decodeModifierOps(buildJsonArray { add(op) }).getOrNull()?.single()

    /**
     * Every number whose STRICT check read a string with the platform parser: the op with the
     * number left out, and its key.
     */
    private val numbers: List<Pair<String, String>> =
        listOf(
            """{"type":"padding"}""" to "all",
            """{"type":"padding"}""" to "start",
            """{"type":"fillMaxWidth"}""" to "fraction",
            """{"type":"size"}""" to "width",
            """{"type":"sizeIn"}""" to "maxHeight",
            """{"type":"aspectRatio"}""" to "ratio",
            """{"type":"offset"}""" to "x",
            """{"type":"border","color":{"type":"color","value":"#FF0000"}}""" to "width",
            """{"type":"alpha"}""" to "alpha",
            """{"type":"rotate"}""" to "degrees",
            """{"type":"scale"}""" to "scaleX",
            """{"type":"graphicsLayer"}""" to "rotationZ",
            """{"type":"zIndex"}""" to "z",
        )

    private fun op(base: String, key: String, value: JsonPrimitive?): JsonObject =
        JsonObject(
            (Json.parseToJsonElement(base) as JsonObject) +
                if (value == null) emptyMap() else mapOf(key to value)
        )

    /** Parsed from text at run time, so that Kotlin/JS judges what a payload holds. */
    private fun number(text: String): JsonPrimitive = Json.parseToJsonElement(text) as JsonPrimitive

    @Test
    fun aStringWrittenAsAJsonNumberIsJudgedAndDecodedAsThatNumber() {
        for ((base, key) in numbers) {
            assertEquals(
                emptyList(),
                strictErrors(op(base, key, number("0.5"))),
                "$base $key: the op is valid with 0.5",
            )
            for (text in listOf("8", "0", "0.5", "8.5", "1e2", "1E2", "-1", "-0.5e-1", "1e39")) {
                val asString = op(base, key, JsonPrimitive(text))
                val asNumber = op(base, key, number(text))
                assertEquals(
                    strictErrors(asNumber).size,
                    strictErrors(asString).size,
                    "$base $key \"$text\": STRICT",
                )
                assertEquals(decoded(asNumber), decoded(asString), "$base $key \"$text\": decoder")
            }
        }
        assertEquals(
            ModifierOp.Padding(all = 8f),
            decoded(op("""{"type":"padding"}""", "all", JsonPrimitive("8"))),
        )
        assertEquals(
            emptyList(),
            strictErrors(op("""{"type":"padding"}""", "all", JsonPrimitive("8"))),
        )
        assertEquals(1, strictErrors(op("""{"type":"padding"}""", "all", JsonPrimitive("-1"))).size)
    }

    @Test
    fun aStringThatIsNotWrittenAsAJsonNumberIsNoNumberOnAnyTarget() {
        val texts =
            listOf(
                "8f",
                "8F",
                "8d",
                "0x1p3",
                "0x10",
                "0X10",
                "0b11",
                "0o17",
                " 8",
                "8 ",
                "\t8",
                "+8",
                ".5",
                "5.",
                "010",
            )
        for ((base, key) in numbers) {
            for (text in texts) {
                val asString = op(base, key, JsonPrimitive(text))
                val errors = strictErrors(asString)
                assertEquals(1, errors.size, "$base $key \"$text\": STRICT refuses it once")
                // By the number's own check, with its message. Where the number is required,
                // STRICT's re-verification
                // through the decoder would refuse the op too, with "failed decoding".
                assertTrue(
                    "failed decoding" !in errors.single(),
                    "$base $key \"$text\": ${errors.single()}",
                )
                // As when the number is left out: null, the op's default, or an op that does not
                // decode.
                assertEquals(
                    decoded(op(base, key, null)),
                    decoded(asString),
                    "$base $key \"$text\": decoder",
                )
            }
        }
        assertEquals(DimenSpec.Token("0x10"), decodeDimenSpec(JsonPrimitive("0x10")))
        assertEquals(DimenSpec.Literal(16f), decodeDimenSpec(JsonPrimitive("16")))
    }

    /**
     * #1075: an unquoted token that is no JSON number is no number either. kotlinx-serialization
     * keeps such a token as a literal that is no string, and until #1075 it was read by the
     * platform parser (`+8` was 8 on every target).
     */
    @Test
    fun anUnquotedTokenThatIsNoJsonNumberIsNoNumber() {
        val token = Json.parseToJsonElement("""{"type":"padding","all":+8}""") as JsonObject
        assertEquals(false, (token.getValue("all") as JsonPrimitive).isString)
        assertEquals(1, strictErrors(token).size)
        assertEquals(ModifierOp.Padding(), decoded(token))
    }

    // ---- #1075: every number read from untrusted JSON goes through the one grammar ----

    private val accepted =
        listOf(
            "8" to 8.0,
            "0" to 0.0,
            "0.5" to 0.5,
            "-1" to -1.0,
            "1e2" to 100.0,
            "1E2" to 100.0,
            "-0.5e-1" to -0.05,
        )

    /**
     * Texts that are not written as a JSON number. The first four were read on JVM only, the next
     * four on JS only.
     */
    private val refused =
        listOf(
            "8f",
            "8F",
            "8d",
            "0x1p3",
            "0x10",
            "0X10",
            "0b11",
            "0o17",
            " 8",
            "8 ",
            "\t8",
            "+8",
            ".5",
            "5.",
            "010",
            "NaN",
            "Infinity",
            "-Infinity",
            "1_000",
            "\uFF18",
            "",
        )

    /** The refused texts a payload can hold without quotes. */
    private val refusedTokens = refused.filter { it.isNotEmpty() && it.trim() == it }

    /** [text] as the parser gives it for an unquoted value. */
    private fun token(text: String): JsonPrimitive =
        (Json.parseToJsonElement("[$text]") as JsonArray)[0] as JsonPrimitive

    @Test
    fun theGrammarReadsAQuotedAndAnUnquotedTextAlike() {
        for ((text, value) in accepted) {
            assertEquals(value, JsonPrimitive(text).decimalOrNull(), "\"$text\"")
            assertEquals(value, token(text).decimalOrNull(), text)
        }
        for (text in refused) assertNull(JsonPrimitive(text).decimalOrNull(), "\"$text\"")
        for (text in refusedTokens) {
            assertEquals(false, token(text).isString, text)
            assertNull(token(text).decimalOrNull(), text)
        }
        assertNull(JsonPrimitive(true).decimalOrNull())
    }

    /**
     * Texts within 0..1, so that they are in range for every number below; the first two were read
     * on every target.
     */
    private val smallTokens = listOf("+0.5", ".5", "0.5f", "00.5")

    private val numberCatalog =
        CatalogValidator.fromJsonString(
            """
            {
              "catalogId": "urn:test:number-property:1.0.0",
              "components": {
                "Cell": {
                  "type": "object",
                  "properties": {
                    "component": { "const": "Cell" },
                    "count": { "${'$'}ref": "common_types.json#/${'$'}defs/DynamicNumber" },
                    "ratio": { "type": "number" },
                    "weight": { "type": "number" }
                  },
                  "required": ["component"]
                }
              }
            }
            """
                .trimIndent()
        )

    private fun propertyErrors(key: String, value: JsonPrimitive): Int {
        val node = buildJsonObject {
            put("id", "root")
            put("component", "Cell")
            put(key, value)
        }
        return numberCatalog
            .validateTree(listOf(node), "s", ValidationMode.STRICT, numberCatalog.catalogId)
            .errors
            .size
    }

    @Test
    fun aComponentsNumberPropertyIsJudgedByTheGrammar() {
        for ((text, _) in accepted) {
            assertEquals(0, propertyErrors("count", JsonPrimitive(text)), "DynamicNumber \"$text\"")
            assertEquals(0, propertyErrors("count", token(text)), "DynamicNumber $text")
        }
        for (text in refused) assertEquals(
            1,
            propertyErrors("count", JsonPrimitive(text)),
            "DynamicNumber \"$text\"",
        )
        for (text in refusedTokens) assertEquals(
            1,
            propertyErrors("count", token(text)),
            "DynamicNumber $text",
        )
        // An inline number and a weight refuse every string already; the unquoted tokens are new.
        for (key in listOf("ratio", "weight")) {
            assertEquals(0, propertyErrors(key, token("0.5")), key)
            for (text in smallTokens) assertEquals(
                1,
                propertyErrors(key, token(text)),
                "$key $text",
            )
        }
        val weightOp =
            JsonObject(mapOf("type" to JsonPrimitive("weight"), "weight" to token("+0.5")))
        assertEquals(1, strictErrors(weightOp).size)
    }

    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject

    @Test
    fun theChecksThatRefuseEveryStringRefuseAnUnquotedTokenThatIsNoNumber() {
        val red = """{"type":"color","value":"#FF0000"}"""
        val colors = """"colors":[$red,$red]"""
        // Each check with the token in place of `N`; with 0.5 it has no error.
        val checks: List<Pair<String, (JsonPrimitive) -> Int>> =
            listOf(
                "colour alpha" to
                    { n ->
                        validator.validateColorRef(JsonObject(obj(red) + ("alpha" to n))).size
                    },
                "dimension" to { n -> validator.validateDimenRef(n).size },
                "elevation" to { n -> validator.validateElevationRef(n).size },
                "corner" to
                    { n ->
                        validator
                            .validateShapeRef(
                                JsonObject(obj("""{"type":"roundedCorner"}""") + ("topStart" to n))
                            )
                            .size
                    },
                "linear gradient coordinate" to
                    { n ->
                        validator
                            .validateBrushRef(
                                JsonObject(
                                    obj("""{"type":"linearGradient",$colors}""") + ("startX" to n)
                                )
                            )
                            .size
                    },
                "radial gradient radius" to
                    { n ->
                        validator
                            .validateBrushRef(
                                JsonObject(
                                    obj("""{"type":"radialGradient",$colors}""") + ("radius" to n)
                                )
                            )
                            .size
                    },
                "radial gradient centre" to
                    { n ->
                        validator
                            .validateBrushRef(
                                JsonObject(
                                    obj("""{"type":"radialGradient",$colors}""") + ("centerX" to n)
                                )
                            )
                            .size
                    },
                "sweep gradient centre" to
                    { n ->
                        validator
                            .validateBrushRef(
                                JsonObject(
                                    obj("""{"type":"sweepGradient",$colors}""") + ("centerY" to n)
                                )
                            )
                            .size
                    },
                "shader speed" to
                    { n ->
                        validator
                            .validateBrushRef(
                                JsonObject(
                                    obj("""{"type":"shader","preset":"aurora",$colors}""") +
                                        ("speed" to n)
                                )
                            )
                            .size
                    },
                "shader uniform" to
                    { n ->
                        validator
                            .validateBrushRef(
                                JsonObject(
                                    obj("""{"type":"shader","preset":"aurora",$colors}""") +
                                        ("uniforms" to JsonObject(mapOf("scale" to n)))
                                )
                            )
                            .size
                    },
                "mesh rows" to
                    { n ->
                        // 0.5 is no row count, so it stands for a valid one.
                        val rows = if (n == token("0.5")) JsonPrimitive(1) else n
                        validator
                            .validateBrushRef(
                                JsonObject(
                                    obj(
                                        """{"type":"meshGradient","columns":1,"colors":[$red,$red,$red,$red]}"""
                                    ) + ("rows" to rows)
                                )
                            )
                            .size
                    },
                "mesh position" to
                    { n ->
                        val origin = buildJsonArray {
                            add(JsonPrimitive(0))
                            add(JsonPrimitive(0))
                        }
                        validator
                            .validateBrushRef(
                                JsonObject(
                                    obj(
                                        """{"type":"meshGradient","rows":1,"columns":1,"colors":[$red,$red,$red,$red]}"""
                                    ) +
                                        ("positions" to
                                            buildJsonArray {
                                                add(
                                                    buildJsonArray {
                                                        add(n)
                                                        add(JsonPrimitive(0))
                                                    }
                                                )
                                                add(origin)
                                                add(origin)
                                                add(origin)
                                            })
                                )
                            )
                            .size
                    },
                "gradient stop" to
                    { n ->
                        validator
                            .validateBrushRef(
                                JsonObject(
                                    obj("""{"type":"linearGradient",$colors}""") +
                                        ("stops" to
                                            buildJsonArray {
                                                add(n)
                                                add(JsonPrimitive(1))
                                            })
                                )
                            )
                            .size
                    },
                "fontSize" to
                    { n ->
                        validator.validateTextStyleOverride(JsonObject(mapOf("fontSize" to n))).size
                    },
                "letterSpacing" to
                    { n ->
                        validator
                            .validateTextStyleOverride(JsonObject(mapOf("letterSpacing" to n)))
                            .size
                    },
                "lineHeight" to
                    { n ->
                        validator
                            .validateTextStyleOverride(JsonObject(mapOf("lineHeight" to n)))
                            .size
                    },
            )
        for ((name, errors) in checks) {
            assertEquals(0, errors(token("0.5")), "$name 0.5")
            for (text in smallTokens) assertEquals(1, errors(token(text)), "$name $text")
        }
    }

    @Test
    fun aColourAlphaIsDecodedByTheGrammar() {
        fun color(alpha: JsonPrimitive?) =
            decodeColorSpec(
                JsonObject(
                    obj("""{"value":"#FF0000"}""") +
                        if (alpha == null) emptyMap() else mapOf("alpha" to alpha)
                )
            )
        assertEquals(color(token("0.5")), color(JsonPrimitive("0.5")))
        assertTrue(color(token("0.5")) != color(null))
        for (text in listOf("+0.5", ".5", "0.5f", "0x0", " 0.5")) assertEquals(
            color(null),
            color(JsonPrimitive(text)),
            "\"$text\"",
        )
        for (text in smallTokens) assertEquals(color(null), color(token(text)), text)
    }

    /**
     * The font weight has a reader before the changed one: `intOrNull`, kotlinx-serialization's own
     * lexer.
     */
    @Test
    fun aTextStylesFontWeightIsReadByTheIntegerLexerAndThenByTheGrammar() {
        fun weight(text: String) =
            decodeTextStyleSpec(JsonObject(mapOf("fontWeight" to JsonPrimitive(text)))).fontWeight
        for (text in listOf("400", " 400", "400 ", "0400", "4e2")) assertEquals(
            400,
            weight(text),
            "\"$text\"",
        )
        assertEquals(399, weight("399.9"))
        for (text in listOf("400.", "400f", "0x190", "+400")) assertNull(weight(text), "\"$text\"")
    }

    // ---- themes ----

    /**
     * Quoted texts that are no JSON number, within 0..1 so that each is in range where a target
     * parsed it.
     */
    private val smallTexts = listOf("+0.5", ".5", "0.5f", "0x0", " 0.5", "00.5")

    /**
     * [slot] with [n] in place of `N`. An unquoted token goes in as its text: encoding it would
     * write `+0.5` as `0.5`.
     */
    private fun theme(slot: String, n: JsonPrimitive): JsonObject =
        obj(
            slot.replace(
                "N",
                if (n.isString) Json.encodeToString(JsonPrimitive.serializer(), n) else n.content,
            )
        )

    private fun themeErrors(slot: String, n: JsonPrimitive): Int =
        validateThemeSpec(theme(slot, n), "s").size

    /** Every quoted and unquoted text that is no number, with a label. */
    private fun noNumbers(): List<Pair<String, JsonPrimitive>> =
        smallTexts.map { "\"$it\"" to JsonPrimitive(it) } + smallTokens.map { it to token(it) }

    @Test
    fun aThemeNumberThatMustBeANumberIsRefusedWhenItIsNotWrittenAsOne() {
        val slots =
            listOf(
                """{"shapes":{"a":N}}""",
                """{"spacing":{"a":N}}""",
                """{"spacing":{"a":{"value":N}}}""",
                """{"elevation":{"a":N}}""",
                """{"elevation":{"a":{"value":N}}}""",
            ) +
                listOf(
                        "hovered",
                        "focused",
                        "pressed",
                        "dragged",
                        "disabledContent",
                        "disabledContainer",
                    )
                    .map { """{"stateLayers":{"$it":N}}""" }
        for (slot in slots) {
            assertEquals(0, themeErrors(slot, token("0.5")), "$slot 0.5")
            assertEquals(0, themeErrors(slot, JsonPrimitive("0.5")), "$slot \"0.5\"")
            for ((label, n) in noNumbers()) assertEquals(1, themeErrors(slot, n), "$slot $label")
        }
    }

    /**
     * Operator decision on PR #1078: no STRICT verdict loosens. On main these were judged only when
     * the platform parser read a number, so `"NaN"`, `"Infinity"`, `"-.5"` and `" -5"` were refused
     * on every target and `"-5f"` on JVM. A value that is there and is not written as a JSON number
     * is refused, on every target; the decoder reads it as absent.
     */
    @Test
    fun aThemeCornerOrTypographySizeThatIsNotWrittenAsANumberIsRefused() {
        val slots =
            listOf("all", "topStart", "topEnd", "bottomEnd", "bottomStart").map {
                """{"shapes":{"a":{"$it":N}}}"""
            } +
                listOf(
                    """{"typography":{"a":{"fontSize":N}}}""",
                    """{"typography":{"a":{"lineHeight":N}}}""",
                )
        for (slot in slots) {
            assertEquals(0, themeErrors(slot, token("0.5")), "$slot 0.5")
            assertEquals(0, themeErrors(slot, JsonPrimitive("0.5")), "$slot \"0.5\"")
            assertEquals(0, themeErrors(slot, JsonNull), "$slot null")
            assertEquals(1, themeErrors(slot, token("-5")), "$slot -5")
            assertEquals(1, themeErrors(slot, JsonPrimitive("-5")), "$slot \"-5\"")
            for ((label, n) in noNumbers()) assertEquals(1, themeErrors(slot, n), "$slot $label")
            // What main refused on every target, then on JVM only, then what no target read as a
            // number.
            for (text in
                listOf(
                    "NaN",
                    "Infinity",
                    "-Infinity",
                    "-.5",
                    " -5",
                    "-5 ",
                    "-05",
                    "-5.",
                    "-5f",
                    "-5d",
                    "1e39f",
                    "+-5",
                    "abc",
                    "",
                )) {
                assertEquals(1, themeErrors(slot, JsonPrimitive(text)), "$slot \"$text\"")
            }
            for (text in listOf("NaN", "Infinity", "-.5", "-05", "-5f")) assertEquals(
                1,
                themeErrors(slot, token(text)),
                "$slot $text",
            )
        }
    }

    /**
     * #1083: an object or an array in one of those seven optional slots is refused as every other
     * value that is there and is no number. Before, the check cast the value to a primitive and
     * judged nothing else.
     */
    @Test
    fun aThemeCornerOrTypographySizeThatIsAnObjectOrAnArrayIsRefused() {
        val slots =
            listOf("all", "topStart", "topEnd", "bottomEnd", "bottomStart").map {
                """{"shapes":{"a":{"$it":N}}}"""
            } +
                listOf(
                    """{"typography":{"a":{"fontSize":N}}}""",
                    """{"typography":{"a":{"lineHeight":N}}}""",
                )
        for (slot in slots) {
            for (value in
                listOf(
                    "{}",
                    "[]",
                    """{"value":8}""",
                    "[8]",
                    """{"ref":"b"}""",
                    "[[]]",
                    "true",
                    "false",
                )) {
                assertEquals(
                    1,
                    validateThemeSpec(obj(slot.replace("N", value)), "s").size,
                    "$slot $value",
                )
            }
            for (value in listOf("null", "8", "0.5", "\"8\"")) assertEquals(
                0,
                validateThemeSpec(obj(slot.replace("N", value)), "s").size,
                "$slot $value",
            )
            // The decoder reads the slot as absent, as it does for a text that is no number.
            for (value in listOf("{}", "[]", "[8]")) assertTrue(
                decodeThemeSpec(obj(slot.replace("N", value))).isSuccess,
                "$slot $value decodes",
            )
        }
        assertEquals(
            ShapeToken(),
            decodeThemeSpec(obj("""{"shapes":{"a":{"all":[8],"topStart":{"value":8}}}}"""))
                .getOrThrow()
                .shapes["a"],
        )
        assertEquals(
            TypographyToken(),
            decodeThemeSpec(obj("""{"typography":{"a":{"fontSize":[8],"lineHeight":{}}}}"""))
                .getOrThrow()
                .typography["a"],
        )
    }

    /**
     * #1083: a `DynamicNumber` that is written as a JSON number and is out of a Double's range is
     * refused, quoted or not, on every target: read, it is an infinity. Before, it passed.
     */
    @Test
    fun aDynamicNumberThatIsNotFiniteOnceReadIsRefused() {
        for (text in listOf("1e999", "-1e999", "1E+400", "123456789e400", "1.8e308")) {
            assertEquals(1, propertyErrors("count", token(text)), text)
            assertEquals(1, propertyErrors("count", JsonPrimitive(text)), "\"$text\"")
        }
        for (text in
            listOf("1.7976931348623157e308", "-1.7976931348623157e308", "1e39", "1e-999", "0")) {
            assertEquals(0, propertyErrors("count", token(text)), text)
            assertEquals(0, propertyErrors("count", JsonPrimitive(text)), "\"$text\"")
        }
    }

    @Test
    fun aThemeIsDecodedByTheGrammar() {
        fun decodedTheme(slot: String, n: JsonPrimitive) = decodeThemeSpec(theme(slot, n))
        for (quoted in listOf(JsonPrimitive("0.5"), token("0.5"))) {
            assertEquals(
                ShapeToken(all = 0.5f),
                decodedTheme("""{"shapes":{"a":N}}""", quoted).getOrThrow().shapes["a"],
            )
            assertEquals(
                ShapeToken(
                    all = 0.5f,
                    topStart = 0.5f,
                    topEnd = 0.5f,
                    bottomEnd = 0.5f,
                    bottomStart = 0.5f,
                ),
                decodedTheme(
                        """{"shapes":{"a":{"all":N,"topStart":N,"topEnd":N,"bottomEnd":N,"bottomStart":N}}}""",
                        quoted,
                    )
                    .getOrThrow()
                    .shapes["a"],
            )
            assertEquals(
                DimenToken(value = 0.5f),
                decodedTheme("""{"spacing":{"a":N}}""", quoted).getOrThrow().spacing["a"],
            )
            assertEquals(
                DimenToken(value = 0.5f),
                decodedTheme("""{"spacing":{"a":{"value":N}}}""", quoted).getOrThrow().spacing["a"],
            )
            assertEquals(
                ElevationToken(value = 0.5f),
                decodedTheme("""{"elevation":{"a":N}}""", quoted).getOrThrow().elevation["a"],
            )
            assertEquals(
                ElevationToken(value = 0.5f),
                decodedTheme("""{"elevation":{"a":{"value":N}}}""", quoted)
                    .getOrThrow()
                    .elevation["a"],
            )
            assertEquals(
                0.5f,
                decodedTheme("""{"typography":{"a":{"fontSize":N}}}""", quoted)
                    .getOrThrow()
                    .typography["a"]
                    ?.fontSize,
            )
            assertEquals(
                0.5f,
                decodedTheme("""{"typography":{"a":{"lineHeight":N}}}""", quoted)
                    .getOrThrow()
                    .typography["a"]
                    ?.lineHeight,
            )
            assertEquals(
                0.5f,
                decodedTheme("""{"typography":{"a":{"letterSpacing":N}}}""", quoted)
                    .getOrThrow()
                    .typography["a"]
                    ?.letterSpacing,
            )
            assertEquals(
                0.5f,
                decodedTheme("""{"stateLayers":{"pressed":N}}""", quoted)
                    .getOrThrow()
                    .stateLayers
                    .pressed,
            )
        }
        for ((label, n) in noNumbers()) {
            // A bare token must be a number: the theme does not decode.
            for (slot in
                listOf(
                    """{"shapes":{"a":N}}""",
                    """{"spacing":{"a":N}}""",
                    """{"elevation":{"a":N}}""",
                )) {
                assertTrue(decodedTheme(slot, n).isFailure, "$slot $label")
            }
            // Each key alone: a read that is left on the platform parser shows as its own field.
            for (key in listOf("all", "topStart", "topEnd", "bottomEnd", "bottomStart")) {
                assertEquals(
                    ShapeToken(),
                    decodedTheme("""{"shapes":{"a":{"$key":N}}}""", n).getOrThrow().shapes["a"],
                    "$key $label",
                )
            }
            assertEquals(
                DimenToken(),
                decodedTheme("""{"spacing":{"a":{"value":N}}}""", n).getOrThrow().spacing["a"],
                label,
            )
            assertEquals(
                ElevationToken(),
                decodedTheme("""{"elevation":{"a":{"value":N}}}""", n).getOrThrow().elevation["a"],
                label,
            )
            assertEquals(
                TypographyToken(),
                decodedTheme(
                        """{"typography":{"a":{"fontSize":N,"lineHeight":N,"letterSpacing":N}}}""",
                        n,
                    )
                    .getOrThrow()
                    .typography["a"],
                label,
            )
            assertEquals(
                StateLayers(),
                decodedTheme(
                        """{"stateLayers":{"hovered":N,"focused":N,"pressed":N,"dragged":N,"disabledContent":N,"disabledContainer":N}}""",
                        n,
                    )
                    .getOrThrow()
                    .stateLayers,
                label,
            )
        }
    }

    @Test
    fun aStateLayersOpacityIsReadByTheGrammar() {
        fun alpha(n: JsonPrimitive?) =
            resolveStateLayerBackgroundOp(
                SduiState.HOVERED,
                JsonObject(
                    obj("""{"color":"#FF0000"}""") +
                        if (n == null) emptyMap() else mapOf("opacity" to n)
                ),
            )
        assertEquals(alpha(token("0.5")), alpha(JsonPrimitive("0.5")))
        assertTrue(alpha(token("0.5")) != alpha(null))
        for ((label, n) in noNumbers()) assertEquals(alpha(null), alpha(n), label)
    }
}
