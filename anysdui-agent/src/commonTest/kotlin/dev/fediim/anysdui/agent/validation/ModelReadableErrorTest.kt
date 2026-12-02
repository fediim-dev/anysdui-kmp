package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.guide.generatorFor
import dev.fediim.anysdui.agent.guide.sessionFor
import dev.fediim.anysdui.agent.processor.A2uiGenerator
import dev.fediim.anysdui.agent.processor.CatalogConfig
import dev.fediim.anysdui.agent.skill.SkillGenerator
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val KINDS = "test/kinds"

/** `Badge` (required `label`, enum `tone`, free `data`) and `Column`. */
private val kindsCatalog: RcCatalog =
    RcCatalog.fromJson(
        Json.parseToJsonElement(
            """
        {"catalogId": "test/kinds", "protocolVersion": "1.0", "components": {
          "Badge": {"type": "object", "properties": {"component": {"const": "Badge"},
            "label": {"REF": "common_types.json#/DEFS/DynamicString"},
            "tone": {"type": "string", "enum": ["info", "warn"]},
            "data": {"type": "object"}}, "required": ["component", "label"]},
          "Column": {"type": "object", "properties": {"component": {"const": "Column"},
            "children": {"REF": "common_types.json#/DEFS/ChildList"}}, "required": ["component", "children"]}
        }}
        """
                .replace("REF", "\$ref")
                .replace("DEFS", "\$defs")
        ) as JsonObject
    )

private fun validatorOf(catalog: RcCatalog): CatalogValidator =
    CatalogValidator.fromJsonObject(catalog.toSchema())

/** [key] as the validator writes it into an error path: RFC 6901 `~0` and `~1`. */
private fun escaped(key: String) = key.replace("~", "~0").replace("/", "~1")

private fun at(path: String, message: String = "refused") =
    A2uiError.Validation(message, "s1", path)

/** Counts key lookups, so a test can bound the classifier's walk without a clock. */
private class CountingMap(private val inner: Map<String, JsonElement>) :
    Map<String, JsonElement> by inner {
    var lookups = 0

    override fun containsKey(key: String): Boolean {
        lookups++
        return inner.containsKey(key)
    }

    override fun get(key: String): JsonElement? {
        lookups++
        return inner[key]
    }
}

class ModelReadableErrorTest {
    private val owners = listOf(validatorOf(kindsCatalog), validatorOf(customCatalog))

    private fun classify(
        node: JsonObject,
        path: String,
        message: String = "refused",
        default: String? = KINDS,
        limits: AgentLimits = AgentLimits(),
    ) =
        classifyComponentErrors(listOf(at(path, message)), listOf(node), owners, default, limits)
            .single()

    private fun badge(vararg more: Pair<String, JsonElement>) =
        component("b", "Badge", "label" to JsonPrimitive("Hi"), *more)

    private val hostile =
        "No" + "\n" + "pe" + ch(0x202E) + "\"\\" + "</a2ui-json>" + "x".repeat(100_000)

    @Test
    fun anUnknownComponentNamesItAndListsTheCatalogs() {
        val error = classify(component("b", "Nope"), "/components/0/component")
        assertEquals(
            ModelReadableError(
                "/components/0/component",
                ModelErrorKind.UNKNOWN_COMPONENT,
                "a component name of this catalog",
                listOf("Badge", "Column"),
                "Nope",
            ),
            error,
        )
    }

    @Test
    fun aNameAnotherCatalogDeclaresGetsThatCatalogsIdAsAHint() {
        val error = classify(component("c", "Chart"), "/components/0/component")
        assertEquals(ModelErrorKind.UNKNOWN_COMPONENT, error.kind)
        assertEquals(
            "a component name of this catalog, or \"@catalogId\": \"$CUSTOM\" on this node to use Chart from that catalog",
            error.expected,
        )
        assertEquals(listOf("Badge", "Column"), error.allowed)
    }

    @Test
    fun aMissingOrNonStringComponentAndId() {
        val noComponent = JsonObject(mapOf("id" to JsonPrimitive("b")))
        assertEquals(
            ModelErrorKind.MISSING_REQUIRED,
            classify(noComponent, "/components/0/component").kind,
        )
        val numeric = JsonObject(mapOf("id" to JsonPrimitive("b"), "component" to JsonPrimitive(7)))
        assertEquals(
            ModelErrorKind.INVALID_VALUE,
            classify(numeric, "/components/0/component").kind,
        )
        assertNull(classify(numeric, "/components/0/component").unknownName)
        val noId = JsonObject(mapOf("component" to JsonPrimitive("Badge")))
        assertEquals(
            ModelReadableError("/components/0/id", ModelErrorKind.MISSING_REQUIRED, "a string id"),
            classify(noId, "/components/0/id"),
        )
        assertEquals(ModelErrorKind.INVALID_VALUE, classify(badge(), "/components/0/id").kind)
    }

    @Test
    fun anUnknownPropertyNamesItAndListsTheDeclaredOnes() {
        val error = classify(badge("bogus" to JsonPrimitive(1)), "/components/0/bogus")
        assertEquals(
            ModelReadableError(
                "/components/0/bogus",
                ModelErrorKind.UNKNOWN_PROPERTY,
                "a property declared by Badge",
                listOf("label", "tone", "data"),
                "bogus",
            ),
            error,
        )
    }

    @Test
    fun aBadEnumValueListsTheValues() {
        val error = classify(badge("tone" to JsonPrimitive("loud")), "/components/0/tone")
        assertEquals(
            ModelReadableError(
                "/components/0/tone",
                ModelErrorKind.INVALID_ENUM,
                "one of the allowed values",
                listOf("info", "warn"),
            ),
            error,
        )
    }

    @Test
    fun aMissingRequiredPropertyAndAnyOtherFault() {
        val missing = classify(component("b", "Badge"), "/components/0/label")
        assertEquals(
            ModelReadableError(
                "/components/0/label",
                ModelErrorKind.MISSING_REQUIRED,
                "required property 'label'",
            ),
            missing,
        )
        val wrong =
            classify(badge("data" to JsonPrimitive(5)), "/components/0/data", "expected an object")
        assertEquals(
            ModelReadableError(
                "/components/0/data",
                ModelErrorKind.INVALID_VALUE,
                "expected an object",
            ),
            wrong,
        )
    }

    @Test
    fun aCatalogIdThatIsNotHeldListsTheHeldOnes() {
        val node = badge("catalogId" to JsonPrimitive("other"))
        val error = classify(node, "/components/0/catalogId", "not active")
        assertEquals(
            ModelReadableError(
                "/components/0/catalogId",
                ModelErrorKind.INVALID_VALUE,
                "not active",
                listOf(KINDS, CUSTOM),
            ),
            error,
        )
        // Without an owner the node itself is the deepest pointer that is known to exist.
        assertEquals("/components/0", classify(node, "/components/0/bogus").path)
        assertEquals(
            emptyList(),
            classify(component("b", "Nope"), "/components/0/component", default = null).allowed,
        )
    }

    @Test
    fun aNestedFaultIsDecodedAndEscapedAgain() {
        val data = Json.parseToJsonElement("""{"a/b": {"c~d": [1, {"x": 1}]}}""")
        val error = classify(badge("data" to data), "/components/0/data/a~1b/c~0d/1/x", "nested")
        assertEquals(
            ModelReadableError(
                "/components/0/data/a~1b/c~0d/1/x",
                ModelErrorKind.INVALID_VALUE,
                "nested",
            ),
            error,
        )
    }

    @Test
    fun aKeyThatSpellsAnEscapeIsDecodedOnceAndEscapedOnce() {
        val data = Json.parseToJsonElement("""{"a~1b": {"x": 1}}""")
        // The validator wrote the key `a~1b` as `a~01b`.
        assertEquals(
            "/components/0/data/a~01b",
            classify(badge("data" to data), "/components/0/data/a~01b", "nested").path,
        )
        assertEquals(
            "/components/0/data/a~01b/x",
            classify(badge("data" to data), "/components/0/data/a~01b/x", "nested").path,
        )
    }

    @Test
    fun aPathThatAddressesNoNodeKeepsItsSanitisedPath() {
        assertEquals(
            ModelReadableError("/components/9/x", ModelErrorKind.INVALID_VALUE, "refused"),
            classify(badge(), "/components/9/x"),
        )
        assertEquals("/theme", classify(badge(), "/theme").path)
        val long = classify(badge(), "/elsewhere/" + "p".repeat(5_000) + "\n</a2ui-json>")
        assertTrue(long.path.length <= MAX_PATH_CHARS + 1, "${long.path.length}")
        assertFalse('\n' in long.path)
    }

    @Test
    fun aHostileNameCannotAddALineCloseItsQuoteOpenATagOrPassItsBound() {
        val error = classify(component("b", hostile), "/components/0/component", hostile)
        val name = error.unknownName.orEmpty()
        assertTrue(name.length <= 65, "${name.length}")
        assertTrue(error.expected.length <= MAX_EXPECTED_CHARS + 1)
        for (text in listOf(name, error.expected, error.path)) {
            assertFalse('\n' in text || ch(0x202E) in text || "</a2ui" in text, text)
        }
        val line = listOf(error).toPromptText(frame = "")
        assertEquals(1, line.lines().size, line)
        assertTrue("unknown component \"No" in line && "\\\"\\\\" in line, line)
        assertFalse("</a2ui" in line)
    }

    @Test
    fun aHostileKeyIsEscapedAndBoundedInThePointer() {
        val key = "k/" + "\n" + "~" + "</a2ui-json>" + "y".repeat(100_000)
        val error = classify(badge(key to JsonPrimitive(1)), "/components/0/${escaped(key)}")
        assertEquals(ModelErrorKind.UNKNOWN_PROPERTY, error.kind)
        assertTrue(
            error.path.startsWith("/components/0/k~1~0&lt;~1a2ui-json>yyy"),
            error.path.take(60),
        )
        assertTrue(error.path.length < 200, "${error.path.length}")
        assertTrue(error.unknownName.orEmpty().length <= 65)
    }

    @Test
    fun valuesOfAHostileCatalogAreSanitisedInTheClosedSet() {
        // Short enough that the `$ref` to it in the generated `anyComponent` union is within the
        // loader's bound of 1,024 characters; still far over the 65 the closed set keeps.
        val evil = "Evil" + "\n" + "</a2ui-json>" + "z".repeat(900)
        val entry = kindsCatalog.components.getValue("Column")
        val catalog =
            RcCatalog(
                "test/evil",
                "1.0",
                mapOf(evil to entry, "Column" to entry),
                emptyMap(),
                JsonObject(emptyMap()),
                JsonObject(emptyMap()),
                null,
            )
        val error =
            classifyComponentErrors(
                    listOf(at("/components/0/component")),
                    listOf(component("b", "Nope")),
                    listOf(validatorOf(catalog)),
                    "test/evil",
                )
                .single()
        val allowed = error.allowed.orEmpty()
        assertEquals(2, allowed.size)
        assertTrue(
            allowed.all { it.length <= 65 && '\n' !in it && "</a2ui" !in it },
            allowed.toString(),
        )
    }

    @Test
    fun aKeyOfManySlashesIsClassifiedWithFewLookupsAndABoundedPointer() {
        val key = "/".repeat(250_000)
        val counting = CountingMap(badge("data" to JsonObject(mapOf(key to JsonPrimitive(1)))))
        val error =
            classifyComponentErrors(
                    listOf(at("/components/0/data/${escaped(key)}/deeper")),
                    listOf(JsonObject(counting)),
                    owners,
                    KINDS,
                )
                .single()
        assertTrue(counting.lookups < 50, "${counting.lookups} lookups")
        assertTrue(error.path.length < 400, "${error.path.length}")
        // A tail over the walk bound that is one key of the value is still named, escaped and cut.
        val whole =
            classify(
                badge("data" to JsonObject(mapOf(key to JsonPrimitive(1)))),
                "/components/0/data/${escaped(key)}",
            )
        assertTrue(whole.path.startsWith("/components/0/data/~1~1"), whole.path.take(40))
        assertTrue(whole.path.length < 400, "${whole.path.length}")
    }

    @Test
    fun twoSegmentsCannotSpellATagInThePointer() {
        val data = JsonObject(mapOf("<" to JsonObject(mapOf("a2ui-json>" to JsonPrimitive(1)))))
        val error = classify(badge("data" to data), "/components/0/data/</a2ui-json>")
        assertEquals("/components/0/data/&lt;/a2ui-json>", error.path)
    }

    @Test
    fun closedSetsOfNamesWithSlashesAreNotMixedUp() {
        fun entry(vararg properties: String) =
            JsonObject(
                mapOf(
                    "type" to JsonPrimitive("object"),
                    "properties" to
                        JsonObject(
                            properties.associateWith {
                                JsonObject(mapOf("type" to JsonPrimitive("string")))
                            }
                        ),
                )
            )
        fun catalog(id: String, component: String, property: String) =
            validatorOf(
                RcCatalog(
                    id,
                    "1.0",
                    mapOf(component to entry(property)),
                    emptyMap(),
                    JsonObject(emptyMap()),
                    JsonObject(emptyMap()),
                    null,
                )
            )
        val both = listOf(catalog("x", "y/z", "first"), catalog("x/y", "z", "second"))
        val nodes =
            listOf(
                JsonObject(
                    mapOf(
                        "id" to JsonPrimitive("a"),
                        "component" to JsonPrimitive("y/z"),
                        "bogus" to JsonPrimitive(1),
                    )
                ),
                JsonObject(
                    mapOf(
                        "id" to JsonPrimitive("b"),
                        "component" to JsonPrimitive("z"),
                        "catalogId" to JsonPrimitive("x/y"),
                        "bogus" to JsonPrimitive(1),
                    )
                ),
            )
        val errors =
            classifyComponentErrors(
                listOf(at("/components/0/bogus"), at("/components/1/bogus")),
                nodes,
                both,
                "x",
            )
        assertEquals(listOf(listOf("first"), listOf("second")), errors.map { it.allowed })
    }

    @Test
    fun theTextHoldsItsLineAndCharacterBounds() {
        val one =
            ModelReadableError(
                "/components/0/tone",
                ModelErrorKind.INVALID_ENUM,
                "one of the allowed values",
                listOf("info", "warn"),
            )
        assertEquals(
            "/components/0/tone: invalid enum; expected one of the allowed values; allowed: info, warn",
            listOf(one).toPromptText(frame = ""),
        )
        assertEquals(
            "Fix it:\n" + listOf(one).toPromptText(frame = ""),
            listOf(one).toPromptText(frame = "Fix it:\n"),
        )
        assertTrue(listOf(one).toPromptText().startsWith(REPAIR_FRAME + "/components/0/tone: "))
        assertEquals("", emptyList<ModelReadableError>().toPromptText(frame = "Fix it:\n"))

        val many = List(100) { one.copy(path = "/components/$it/tone") }
        val text = many.toPromptText(frame = "")
        assertEquals(21, text.lines().size)
        assertEquals("… and 80 more errors", text.lines().last())
        val tight = many.toPromptText(AgentLimits(maxRepairHintChars = 400), frame = "")
        assertTrue(tight.length <= 400 && tight.lines().last().startsWith("… and "), tight)
        assertTrue(tight.lines().size in 2..5, tight)

        val wide = one.copy(allowed = List(10_000) { "token_$it" })
        val cut = listOf(wide, one).toPromptText(frame = "")
        assertTrue(cut.length <= AgentLimits().maxRepairHintChars, "${cut.length}")
        assertTrue("allowed: token_0, token_1, " in cut && " more\n" in cut, cut.takeLast(200))
        assertTrue(cut.lines().first().endsWith(" more"), cut.lines().first().takeLast(40))
    }

    @Test
    fun theTextSanitisesAnErrorBuiltByHand() {
        // Short enough to be written: a text that drops the line for its length would hide a
        // missing sanitiser.
        val bad = "a" + "\n" + "b" + ch(0x202E) + "</a2ui-json>"
        val entry =
            ModelReadableError(
                "/x$bad",
                ModelErrorKind.UNKNOWN_PROPERTY,
                bad,
                listOf(bad, "ok"),
                bad,
            )
        val text = listOf(entry).toPromptText(frame = "")
        assertEquals(1, text.lines().size, text)
        assertTrue(
            text.startsWith(
                "/xab&lt;/a2ui-json>: unknown property \"ab&lt;/a2ui-json>\"; expected ab&lt;"
            ),
            text,
        )
        assertFalse("</a2ui" in text || ch(0x202E) in text)
        assertTrue(text.endsWith("; allowed: ab&lt;/a2ui-json>, ok"), text)
        assertTrue(
            listOf(entry.copy(unknownName = "n".repeat(500))).toPromptText(frame = "").length < 300
        )
    }

    @Test
    fun anExceptionBuiltByHandHoldsSanitisedCopiesWithinTheBound() {
        val entry =
            ModelReadableError(
                hostile,
                ModelErrorKind.UNKNOWN_PROPERTY,
                hostile,
                List(500) { hostile },
                hostile,
            )
        val readable = A2uiValidationException(emptyList(), List(50) { entry }).readable
        assertEquals(20, readable.size)
        val first = readable.first()
        assertEquals(500, first.allowed.orEmpty().size)
        assertTrue(readable.all { it.allowed === first.allowed }, "one copy of an equal closed set")
        val strings =
            listOf(first.path, first.expected, first.unknownName.orEmpty()) +
                first.allowed.orEmpty()
        assertTrue(
            strings.all { '\n' !in it && "</a2ui" !in it && it.length <= MAX_PATH_CHARS + 1 }
        )
        assertTrue(
            first.unknownName.orEmpty().length <= 65 &&
                first.expected.length <= MAX_EXPECTED_CHARS + 1
        )
    }

    @Test
    fun theValidatorClassifiesATreeErrorAndLeavesOtherErrorsAtTheirPath() {
        val tree =
            validator().validateReadable(listOf(create("s1", component("root", "Nope")))).single()
        assertEquals(
            ModelReadableError(
                "/components/0/component",
                ModelErrorKind.UNKNOWN_COMPONENT,
                "a component name of this catalog",
                listOf("Text", "Card", "Column"),
                "Nope",
            ),
            tree,
        )
        // An id that is no identifier is a message rule's error: its `/components/<i>/id` path is
        // not reclassified.
        val messages = listOf(create("s1", column("root", "1a"), text("1a")))
        val ids = validator().validateReadable(messages)
        val plain = validator().validate(messages)
        assertEquals(plain.paths(), ids.map { it.path })
        assertEquals(plain.map { it.message }, ids.map { it.expected })
        assertTrue(
            ids.isNotEmpty() &&
                ids.all { it.kind == ModelErrorKind.INVALID_VALUE && it.allowed == null },
            ids.toString(),
        )

        val session = validator()
        session.validate(listOf(create("s1", text("root"))))
        val duplicate = session.validateReadable(listOf(create("s1", text("root")))).single()
        assertEquals("/", duplicate.path)
        assertTrue(duplicate.expected.startsWith("INTEGRITY_ERROR: "), duplicate.expected)
    }

    @Test
    fun theValidatorReturnsAtMostMaxReportedErrorsAndRemembersNothingAfterARefusal() {
        val many = (1..30).map { component("c$it", "Nope$it") }.toTypedArray()
        val session = validator()
        val messages =
            listOf(create("s1", column("root", *(1..30).map { "c$it" }.toTypedArray()), *many))
        assertEquals(21, session.validate(messages).size)
        val readable = session.validateReadable(messages)
        assertEquals(20, readable.size)
        assertTrue(readable.all { it.kind == ModelErrorKind.UNKNOWN_COMPONENT })
        assertEquals(emptyList(), session.validateReadable(listOf(create("s1", text("root")))))
        assertEquals(
            "/",
            session.validateReadable(listOf(create("s1", text("root")))).single().path,
        )
    }

    @Test
    fun everyThrowSiteCarriesTheClassifiedForm() {
        val expected = validator().validateReadable(listOf(create("s1", component("root", "Nope"))))
        val bad = listOf(create("s1", component("root", "Nope")))
        val capabilities = """{"1.0": {"supportedCatalogIds": ["$BASIC"]}}"""

        val session = sessionFor(generatorFor(basicCatalog), capabilities)
        val block =
            """<a2ui-json>{"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"$BASIC",""" +
                """"components":[{"id":"root","component":"Nope"}]}}</a2ui-json>"""
        assertEquals(
            expected,
            assertFailsWith<A2uiValidationException> { session.parseResponse(block) }.readable,
        )

        val withExample =
            A2uiGenerator(catalogs = listOf(CatalogConfig(basicCatalog)), examples = listOf(bad))
        val fromExample =
            assertFailsWith<A2uiValidationException> {
                withExample.createProcessor(
                    dev.fediim.anysdui.agent.processor.A2uiRendererCapabilities.fromJson(
                        capabilities
                    )
                )
            }
        assertEquals(expected, fromExample.readable)
        assertEquals(
            expected,
            assertFailsWith<A2uiValidationException> {
                    SkillGenerator(listOf(basicCatalog), examples = listOf(bad))
                }
                .readable,
        )
    }

    private fun basicHint(node: JsonObject, path: String): String? =
        classifyComponentErrors(
                listOf(at(path)),
                listOf(node),
                listOf(validatorOf(basicCatalog)),
                BASIC,
            )
            .single()
            .hint

    @Test
    fun aNearMissNameGetsADidYouMeanHint() {
        val path = "/components/0/component"
        assertEquals("Did you mean 'Text'?", basicHint(component("a", "Txt"), path))
        assertEquals("Did you mean 'Card'?", basicHint(component("a", "DsCard"), path))
        assertNull(basicHint(component("a", "Nope"), path))
        assertNull(basicHint(component("a", "N".repeat(65)), path))
        val again = basicHint(component("a", "Txt"), path)
        assertEquals(again, basicHint(component("a", "Txt"), path))
    }

    @Test
    fun aNearMissPropertyGetsAHintAndTextOnASlotComponentNamesTheSlot() {
        val misspelt = component("a", "Text", "txt" to JsonPrimitive("x"))
        assertEquals("Did you mean 'text'?", basicHint(misspelt, "/components/0/txt"))
        val slotted =
            component("a", "Card", "child" to JsonPrimitive("b"), "text" to JsonPrimitive("x"))
        assertEquals(
            "create a separate text component with this text and put its id in 'child'",
            basicHint(slotted, "/components/0/text"),
        )
    }

    // --- #1682: the `@`-prefixed envelope keys ---

    @Test
    fun anAtCatalogIdThatIsNotHeldListsTheHeldOnes() {
        val node = badge("@catalogId" to JsonPrimitive("other"))
        assertEquals(
            ModelReadableError(
                "/components/0/@catalogId",
                ModelErrorKind.INVALID_VALUE,
                "not active",
                listOf(KINDS, CUSTOM),
            ),
            classify(node, "/components/0/@catalogId", "not active"),
        )
    }

    @Test
    fun aComponentRoutedByAtCatalogIdIsClassifiedAgainstThatCatalog() {
        val chart =
            component(
                "c",
                "Chart",
                "@catalogId" to JsonPrimitive(CUSTOM),
                "bogus" to JsonPrimitive(1),
            )
        val error = classify(chart, "/components/0/bogus")
        assertEquals(ModelErrorKind.UNKNOWN_PROPERTY, error.kind)
        assertTrue("values" in error.allowed.orEmpty(), error.allowed.toString())
        // Without the route the name is unknown to the default catalog.
        val unrouted = component("c", "Chart", "bogus" to JsonPrimitive(1))
        assertEquals(
            ModelErrorKind.UNKNOWN_COMPONENT,
            classify(unrouted, "/components/0/component").kind,
        )
    }

    @Test
    fun aFaultInsideAtAccessibilityAndAtChecksReportsThePropertyPath() {
        val accessibility = JsonObject(mapOf("live" to JsonPrimitive("loud")))
        val node = badge("@accessibility" to accessibility)
        assertEquals(
            "/components/0/@accessibility/live",
            classify(node, "/components/0/@accessibility/live").path,
        )
        val checks = badge("@checks" to JsonArray(listOf(JsonObject(emptyMap()))))
        assertEquals(
            "/components/0/@checks/0/condition",
            classify(checks, "/components/0/@checks/0/condition").path,
        )
    }
}
