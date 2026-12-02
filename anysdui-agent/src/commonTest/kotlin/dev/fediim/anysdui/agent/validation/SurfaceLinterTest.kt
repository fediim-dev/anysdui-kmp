package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ErrorPart
import dev.fediim.anysdui.agent.parser.ReadPart
import dev.fediim.anysdui.agent.parser.StreamPart
import dev.fediim.anysdui.agent.processor.A2uiRequestProcessor
import dev.fediim.anysdui.agent.processor.block
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** `Flag` with one property of each dynamic type, `Tabs` with a nested slot, `Text`, `Column`. */
private val lintCatalog: RcCatalog =
    RcCatalog.fromJson(
        Json.parseToJsonElement(
            """
        {"catalogId": "test/basic", "protocolVersion": "1.0", "components": {
          "Text": {"type": "object", "properties": {"component": {"const": "Text"},
            "text": {"REF": "common_types.json#/DEFS/DynamicString"}}, "required": ["component", "text"]},
          "Column": {"type": "object", "properties": {"component": {"const": "Column"},
            "children": {"REF": "common_types.json#/DEFS/ChildList"}}, "required": ["component", "children"]},
          "Tabs": {"type": "object", "properties": {"component": {"const": "Tabs"},
            "tabs": {"type": "array", "items": {"type": "object", "properties": {
              "child": {"REF": "common_types.json#/DEFS/ComponentId"}}}}}, "required": ["component"]},
          "Flag": {"type": "object", "properties": {"component": {"const": "Flag"},
            "on": {"REF": "common_types.json#/DEFS/DynamicBoolean"},
            "count": {"REF": "common_types.json#/DEFS/DynamicNumber"},
            "label": {"REF": "common_types.json#/DEFS/DynamicString"},
            "tags": {"REF": "common_types.json#/DEFS/DynamicStringList"}}, "required": ["component"]}
        }}
        """
                .replace("REF", "\$ref")
                .replace("DEFS", "\$defs")
        ) as JsonObject
    )

private fun json(text: String): JsonElement = Json.parseToJsonElement(text)

private fun obj(text: String): JsonObject = json(text) as JsonObject

private fun lintValidator(limits: AgentLimits = AgentLimits()) =
    AgentMessageValidator(listOf(lintCatalog), limits)

private fun linter(limits: AgentLimits = AgentLimits()) =
    SurfaceLinter(listOf(CatalogValidator.fromJsonObject(lintCatalog.toSchema())), limits)

private fun bound(path: String) = JsonObject(mapOf("@path" to JsonPrimitive(path)))

private fun flag(id: String, key: String, value: JsonElement) = component(id, "Flag", key to value)

private fun root(vararg children: String) = column("root", *children)

private fun data(path: String, value: JsonElement, surfaceId: String = "s1") =
    UpdateDataModel(surfaceId, path, value)

private fun dataModel(surfaceId: String, vararg entries: Pair<String, JsonElement>) =
    CreateSurface(
        surfaceId,
        BASIC,
        components = listOf(text("root")),
        dataModel = JsonObject(mapOf(*entries)),
    )

private fun List<LintFinding>.codes() = map { it.code }

class SurfaceLinterTest {
    private val wrapped = component("root", "Text", "properties" to obj("""{"text":"hi"}"""))

    @Test
    fun aWrappingPropertiesObjectIsAnErrorWithAHint() {
        val findings = linter().lint(listOf(create("s1", wrapped)))
        val finding = findings.single()
        assertEquals(SurfaceLinter.NESTED_PROPERTIES_WRAPPER, finding.code)
        assertEquals(LintSeverity.ERROR, finding.severity)
        assertEquals("/0/createSurface/components/0/properties", finding.jsonPointer)
        assertTrue("'text'" in finding.hint, finding.hint)

        val validator = lintValidator()
        assertTrue(validator.validate(listOf(create("s1", wrapped))).isNotEmpty())
        val readable = validator.validateReadable(listOf(create("s1", wrapped)))
        val entry = readable.single { it.path == "/components/0/properties" }
        assertEquals(finding.hint, entry.hint)
        assertEquals(1, readable.count { it.path == "/components/0/properties" })
        assertFalse(
            readable.any {
                it.kind == ModelErrorKind.UNKNOWN_PROPERTY && it.unknownName == "properties"
            }
        )
    }

    @Test
    fun noWrapperFindingWithoutADeclaredInnerKeyOrWhenTheCatalogDeclaresProperties() {
        val other = component("root", "Text", "properties" to obj("""{"nope":"hi"}"""))
        assertTrue(linter().lint(listOf(create("s1", other))).isEmpty())
        val declaring =
            RcCatalog.fromJson(
                obj(
                    """{"catalogId":"test/basic","protocolVersion":"1.0","components":{"Box":{"type":"object","properties":{"component":{"const":"Box"},"properties":{"type":"object"},"text":{"type":"string"}},"required":["component"]}}}"""
                )
            )
        val box = component("root", "Box", "properties" to obj("""{"text":"hi"}"""))
        val found =
            SurfaceLinter(listOf(CatalogValidator.fromJsonObject(declaring.toSchema())))
                .lint(listOf(create("s1", box)))
        assertTrue(found.isEmpty())
    }

    @Test
    fun anUpdateToASurfaceWithoutARootIsAnError() {
        val messages = listOf(create("s1"), update("s1", text("a")))
        val finding = linter().lint(messages).single()
        assertEquals(SurfaceLinter.MISSING_ROOT, finding.code)
        assertEquals("/1/updateComponents/components", finding.jsonPointer)
        assertTrue(finding.hint.isNotEmpty())
        val entry = lintValidator().validateReadable(messages).single()
        assertEquals("/components", entry.path)
        assertEquals(finding.hint, entry.hint)
    }

    @Test
    fun aRootFromAnywhereInTheCallOrTheHeldSurfaceIsEnough() {
        val linter = linter()
        assertTrue(
            linter
                .lint(listOf(create("s1"), update("s1", text("a")), update("s1", text("root"))))
                .isEmpty()
        )
        assertTrue(
            linter.lint(listOf(create("s1", text("root")), update("s1", text("a")))).isEmpty()
        )
        assertTrue(
            linter.lint(listOf(update("s1", text("a")))).isEmpty(),
            "an unheld surface is skipped",
        )
        val held = mapOf("s1" to HeldSurface(BASIC, mapOf("root" to text("root"))))
        assertTrue(linter.lint(listOf(update("s1", text("a"))), held).isEmpty())
        val rootless = mapOf("s1" to HeldSurface(BASIC, mapOf("a" to text("a"))))
        assertEquals(1, linter.lint(listOf(update("s1", text("b"))), rootless).size)
        val validator = lintValidator()
        assertTrue(validator.validate(listOf(create("s1", text("root")))).isEmpty())
        assertTrue(validator.validate(listOf(update("s9", text("a").inCatalog()))).isEmpty())
    }

    @Test
    fun aRootSentOnlyInALaterBlockOfOneResponseDoesNotCount() {
        val session = A2uiRequestProcessor(listOf(lintCatalog))
        val refusal =
            assertFailsWith<A2uiValidationException> {
                session.parseResponse(
                    block(create("s1"), update("s1", text("a"))) + block(update("s1", text("root")))
                )
            }
        assertEquals(
            SurfaceLinter.MISSING_ROOT.lowercase(),
            (refusal.errors.first() as A2uiError.Validation).detailCode,
        )
        assertNotNull(refusal.readable.first().hint)
    }

    private fun encoded(message: A2uiMessage) =
        A2uiJson.encodeToString(A2uiMessageSerializer, message)

    /** A block of [messages], cut after the comma that follows the first [head] of them. */
    private fun split(head: Int, vararg messages: A2uiMessage): Pair<String, String> {
        val all = messages.map(::encoded)
        return ("<a2ui-json>[" + all.take(head).joinToString(",") + ",") to
            (all.drop(head).joinToString(",") + "]</a2ui-json>")
    }

    @Test
    fun aRootSentInALaterGroupOfTheBlockCountsInBothStreams() {
        val (head, tail) =
            split(2, create("s1"), update("s1", text("a")), update("s1", text("root")))
        val plain = A2uiRequestProcessor(listOf(lintCatalog))
        val stream = plain.createStream()
        assertEquals(2, stream.accept(head).filterIsInstance<A2uiPart>().single().a2ui.size)
        assertEquals(1, stream.accept(tail).filterIsInstance<A2uiPart>().single().a2ui.size)
        val continuing = A2uiRequestProcessor(listOf(lintCatalog)).createContinuingStream()
        assertTrue(continuing.accept(head).all { it is ReadPart })
        assertTrue(continuing.accept(tail).all { it is ReadPart })
    }

    @Test
    fun aLintErrorFoundAtTheCloseOfTheBlockRefusesItsClosingGroup() {
        val messages =
            arrayOf(
                create("s1", root("f"), flag("f", "on", bound("/v"))),
                data("/", JsonObject(mapOf("v" to JsonPrimitive("false")))),
            )
        val (head, tail) = split(1, *messages)
        val session = A2uiRequestProcessor(listOf(lintCatalog))
        val stream = session.createStream()
        assertEquals(
            listOf(messages[0]),
            stream.accept(head).filterIsInstance<A2uiPart>().single().a2ui,
        )
        val refusal = assertFailsWith<A2uiValidationException> { stream.accept(tail) }
        assertEquals(
            SurfaceLinter.BINDING_TYPE_MISMATCH.lowercase(),
            (refusal.errors.first() as A2uiError.Validation).detailCode,
        )
        // The first call returned, so s1 stays held.
        assertFailsWith<A2uiValidationException> {
            session.parseResponse(block(create("s1")))
        }
        val continuing = A2uiRequestProcessor(listOf(lintCatalog)).createContinuingStream()
        assertEquals(
            listOf<StreamPart>(ReadPart(A2uiPart(listOf(messages[0])))),
            continuing.accept(head),
        )
        val error = continuing.accept(tail).single()
        assertTrue(error is ErrorPart && error.error is A2uiValidationException)
    }

    @Test
    fun aBindingOfTheWrongJsonTypeIsAnError() {
        fun lint(key: String, stored: JsonElement): List<LintFinding> =
            linter()
                .lint(
                    listOf(
                        create("s1", root("f"), flag("f", key, bound("/v"))),
                        data("/", JsonObject(mapOf("v" to stored))),
                    )
                )

        assertEquals(
            listOf(SurfaceLinter.BINDING_TYPE_MISMATCH),
            lint("on", JsonPrimitive("false")).codes(),
        )
        assertEquals(1, lint("count", JsonPrimitive("12")).size)
        assertEquals(1, lint("count", obj("""{"a":1}""")).size)
        assertEquals(1, lint("label", obj("""{"a":1}""")).size)
        assertEquals(1, lint("tags", json("""["a",1]""")).size)
        assertEquals(
            "/0/createSurface/components/1/on",
            lint("on", JsonPrimitive("x")).single().jsonPointer,
        )
        assertTrue(lint("on", JsonPrimitive(true)).isEmpty())
        assertTrue(lint("count", JsonPrimitive(3)).isEmpty())
        assertTrue(lint("label", JsonPrimitive(3)).isEmpty())
        assertTrue(lint("tags", json("""["a","b"]""")).isEmpty())
        assertTrue(lint("on", JsonNull).none { it.code == SurfaceLinter.BINDING_TYPE_MISMATCH })
    }

    @Test
    fun aBindingCheckIgnoresAbsentAndRelativePathsAndReadsLaterWrites() {
        val linter = linter()
        val tree = create("s1", root("f"), flag("f", "on", bound("/flag")))
        fun errors(vararg more: A2uiMessage) =
            linter.lint(listOf(tree, *more)).count {
                it.code == SurfaceLinter.BINDING_TYPE_MISMATCH
            }
        assertEquals(0, errors())
        assertEquals(1, errors(data("/", obj("""{"flag":"yes"}"""))))
        assertEquals(1, errors(data("/flag", JsonPrimitive("yes"))))
        assertEquals(
            0,
            errors(data("/", obj("""{"flag":"yes"}""")), data("/flag", JsonPrimitive(true))),
        )
        val relative = create("s1", root("f"), flag("f", "on", bound("flag")))
        val written = data("/", obj("""{"flag":"yes"}"""))
        assertEquals(
            0,
            linter.lint(listOf(relative, written)).count {
                it.code == SurfaceLinter.BINDING_TYPE_MISMATCH
            },
        )
    }

    @Test
    fun aWriteBelowABoundPathKeepsTheContainerOfTheWriteThatCoversIt() {
        val tags = create("s1", root("f"), flag("f", "tags", bound("/tags")))
        val whole =
            CreateSurface(
                "s1",
                BASIC,
                components = listOf(root("f"), flag("f", "tags", bound("/tags"))),
                dataModel = obj("""{"tags":["a","b"]}"""),
            )
        val element = data("/tags/1", JsonPrimitive("c"))
        assertTrue(linter().lint(listOf(whole, element)).none { it.severity == LintSeverity.ERROR })
        // No write covers /tags: it is there, of unknown shape.
        val found = linter().lint(listOf(tags, element))
        assertTrue(found.none { it.code == SurfaceLinter.BINDING_TYPE_MISMATCH })
        assertTrue(found.none { it.code == SurfaceLinter.DANGLING_DATA_PATH })
    }

    @Test
    fun anUninitialisedPathIsAWarningThatDoesNotFailValidation() {
        val messages =
            listOf(create("s1", root("t"), component("t", "Text", "text" to bound("/name"))))
        val finding = linter().lint(messages).single()
        assertEquals(SurfaceLinter.DANGLING_DATA_PATH, finding.code)
        assertEquals(LintSeverity.WARNING, finding.severity)
        val validator = lintValidator()
        assertTrue(validator.validate(messages).isEmpty())
        assertEquals(listOf(finding), validator.advisories)
        assertTrue(finding.toModelReadableError().hint!!.isNotEmpty())
    }

    @Test
    fun aPathWithAValueOrInsideATemplateIsNotDangling() {
        val linter = linter()
        val text = component("t", "Text", "text" to bound("/name"))
        assertTrue(
            linter
                .lint(listOf(create("s1", root("t"), text), data("/name", JsonPrimitive("x"))))
                .isEmpty()
        )
        val template = buildJsonObject {
            put("componentId", "t")
            put("path", "/rows")
        }
        val column = component("root", "Column", "children" to template)
        val messages = listOf(create("s1", column, text), data("/rows", json("""[1]""")))
        assertTrue(linter.lint(messages).none { it.code == SurfaceLinter.DANGLING_DATA_PATH })
    }

    @Test
    fun aKeyNothingReadsIsAWarning() {
        val messages =
            listOf(
                create("s1", root("t"), component("t", "Text", "text" to bound("/used"))),
                data("/", obj("""{"used":"a","spare":"b"}""")),
            )
        val finding = linter().lint(messages).single()
        assertEquals(SurfaceLinter.UNUSED_DATA_MODEL_KEY, finding.code)
        assertEquals("/1/updateDataModel/value/spare", finding.jsonPointer)
        val inCreate = linter().lint(listOf(dataModel("s1", "spare" to JsonPrimitive(1)))).single()
        assertEquals("/0/createSurface/dataModel/spare", inCreate.jsonPointer)
        val validator = lintValidator()
        assertTrue(
            validator.validate(listOf(dataModel("s1", "spare" to JsonPrimitive(1)))).isEmpty()
        )
        assertEquals(1, validator.advisories.size)
        assertTrue(validator.advisories.single().hint.isNotEmpty())
        val deep =
            linter().lint(listOf(create("s1", text("root")), data("/spare", JsonPrimitive(1))))
        assertEquals("/1/updateDataModel/path", deep.single().jsonPointer)
    }

    @Test
    fun aKeyReadByAPathOrATemplateIsUsed() {
        val template = buildJsonObject {
            put("componentId", "t")
            put("path", "/rows")
        }
        val column = component("root", "Column", "children" to template)
        val messages =
            listOf(
                create("s1", column, component("t", "Text", "text" to bound("name"))),
                data("/", obj("""{"rows":[1]}""")),
            )
        assertTrue(linter().lint(messages).isEmpty())
        val read =
            listOf(
                create("s1", root("t"), component("t", "Text", "text" to bound("/k"))),
                data("/k", JsonPrimitive(1)),
            )
        assertTrue(linter().lint(read).isEmpty())
    }

    private val indexCall = JsonObject(mapOf("@call" to JsonPrimitive("@index")))
    private val indexPath = bound("@index")

    private fun templated(vararg more: JsonObject): List<A2uiMessage> {
        val template = buildJsonObject {
            put("componentId", "item")
            put("path", "/rows")
        }
        return listOf(
            create("s1", component("root", "Column", "children" to template), *more),
            data("/rows", json("""[1]""")),
        )
    }

    @Test
    fun anIndexOutsideATemplateIsAnError() {
        for (binding in listOf(indexCall, indexPath)) {
            val messages =
                listOf(create("s1", root("t"), component("t", "Text", "text" to binding)))
            val finding = linter().lint(messages).single()
            assertEquals(SurfaceLinter.INDEX_OUTSIDE_TEMPLATE, finding.code)
            assertEquals("/0/createSurface/components/1/text", finding.jsonPointer)
            val entry = lintValidator().validateReadable(messages).first()
            assertEquals("/components/1/text", entry.path)
            assertEquals(finding.hint, entry.hint)
        }
    }

    @Test
    fun anIndexInsideATemplateSubtreeIsFine() {
        val item =
            component("item", "Column", "children" to JsonArray(listOf(JsonPrimitive("leaf"))))
        val leaf = component("leaf", "Text", "text" to indexCall)
        assertTrue(linter().lint(templated(item, leaf)).isEmpty())
        val direct = component("item", "Text", "text" to indexPath)
        assertTrue(linter().lint(templated(direct)).isEmpty())
    }

    @Test
    fun aComponentReachedFromATemplateThroughANestedSlotIsInScope() {
        val tabs = component("item", "Tabs", "tabs" to json("""[{"child":"inner"}]"""))
        val inner = component("inner", "Text", "text" to indexCall)
        val template = buildJsonObject {
            put("componentId", "item")
            put("path", "/rows")
        }
        val rootColumn = component("root", "Column", "children" to template)
        // Root also reaches `inner` statically, through a second child, yet it is in template
        // scope.
        val twice =
            component("both", "Column", "children" to JsonArray(listOf(JsonPrimitive("inner"))))
        val withStaticRoute =
            create("s1", component("root", "Column", "children" to template), tabs, inner, twice)
        assertTrue(linter().lint(listOf(withStaticRoute, data("/rows", json("[1]")))).isEmpty())
    }

    @Test
    fun lintErrorsComeBeforeTreeErrorsAndCountRefusalsAreUnchanged() {
        val bogus =
            component("b", "Text", "text" to JsonPrimitive("x"), "bogus" to JsonPrimitive(1))
        val messages = listOf(create("s1", wrapped, bogus))
        val readable = lintValidator().validateReadable(messages)
        assertEquals(
            linter().lint(messages).single().hint,
            readable.first().hint,
        )
        assertEquals("/components/0/properties", readable.first().path)
        assertEquals(ModelErrorKind.UNKNOWN_PROPERTY, readable.last().kind)
        val errors = lintValidator().validate(messages)
        assertEquals(
            "lint_nested_properties_wrapper",
            (errors.first() as A2uiError.Validation).detailCode,
        )

        val tight = AgentLimits(maxMessagesPerResponse = 1)
        val count =
            lintValidator(tight).validate(listOf(create("s1", wrapped), create("s2", wrapped)))
        assertEquals(1, count.size)
        assertTrue("2 messages in one call" in count.single().message)
        val over = AgentLimits(maxComponentsPerSurface = 1)
        val limited = lintValidator(over).validate(listOf(create("s1", wrapped, text("a"))))
        assertEquals(1, limited.size)
        assertTrue("surface would hold" in limited.single().message)
    }

    @Test
    fun findingsAreCappedPerSeverity() {
        val limits = AgentLimits(maxReportedErrors = 2)
        val many =
            (0 until 6).map { component("c$it", "Text", "properties" to obj("""{"text":"x"}""")) }
        assertEquals(2, linter(limits).lint(listOf(create("s1", *many.toTypedArray()))).size)
        assertEquals(
            2,
            lintValidator(limits).validateReadable(listOf(create("s1", *many.toTypedArray()))).size,
        )
    }

    @Test
    fun advisoriesAreReplacedOnEveryCallAndARefusedCallCommitsNothing() {
        val validator = lintValidator()
        assertTrue(
            validator.validate(listOf(dataModel("s1", "spare" to JsonPrimitive(1)))).isEmpty()
        )
        assertEquals(1, validator.advisories.size)
        assertTrue(validator.validate(listOf(DeleteSurface("s1"))).isEmpty())
        assertTrue(validator.advisories.isEmpty())

        assertTrue(validator.validate(listOf(create("s2", wrapped))).isNotEmpty())
        assertTrue(validator.validate(listOf(create("s2", text("root")))).isEmpty())
    }

    @Test
    fun aDeletedSurfaceIsNotCarriedOverToTheSurfaceCreatedAfterIt() {
        val messages =
            listOf(
                dataModel("s1", "old" to JsonPrimitive(1)),
                DeleteSurface("s1"),
                create("s1", text("root")),
            )
        assertTrue(linter().lint(messages).isEmpty())
        val afterDelete = listOf(DeleteSurface("s1"), update("s1", text("a")))
        val held = mapOf("s1" to HeldSurface(BASIC, mapOf("a" to text("a"))))
        assertTrue(linter().lint(afterDelete, held).isEmpty())
    }

    @Test
    fun hostileInputsNeverReachAFindingUnsanitised() {
        val tag = "</a2ui-json>"
        val hostile = listOf("a" + ch(10) + "b", "a" + ch(0x202E) + "b", tag, "x".repeat(10_000))
        for (input in hostile) {
            val text = component("t", "Text", "text" to bound("/$input"))
            val messages =
                listOf(
                    CreateSurface(
                        input,
                        BASIC,
                        components = listOf(root("t"), text),
                        dataModel = JsonObject(mapOf(input to JsonPrimitive(1))),
                    ),
                    update(
                        input,
                        component(
                            "w",
                            "Text",
                            "properties" to JsonObject(mapOf("text" to JsonPrimitive(1))),
                        ),
                    ),
                )
            val findings = linter().lint(messages)
            assertTrue(findings.isNotEmpty())
            for (finding in findings) assertClean(finding)
        }
        val keys = JsonObject(mapOf("<" to JsonPrimitive(1), "a2ui-json>" to JsonPrimitive(1)))
        val nested = JsonObject(mapOf("<" to JsonObject(mapOf("a2ui-json>" to bound("@index")))))
        val component = component("t", "Text", "text" to nested, "properties" to keys)
        val findings = linter().lint(listOf(create("s1", root("t"), component)))
        assertTrue(findings.isNotEmpty())
        for (finding in findings) {
            assertClean(finding)
            assertFalse(
                finding.jsonPointer.contains("</a2ui", ignoreCase = true),
                finding.jsonPointer,
            )
        }
    }

    private fun assertClean(finding: LintFinding) {
        for (field in listOf(finding.message, finding.hint, finding.jsonPointer)) {
            assertFalse(
                field.any {
                    it.isISOControl() || it == '\u202E' || it == '\u200B' || it == '\u2028'
                },
                field,
            )
            assertFalse("<a2ui" in field.lowercase() || "</a2ui" in field.lowercase(), field)
        }
        assertTrue(finding.message.length <= 201 && finding.hint.length <= 201)
        assertTrue(finding.jsonPointer.length <= 1025)
    }

    @Test
    fun anAtCatalogIdComponentIsLintedAgainstThatCatalog() {
        val declaring =
            RcCatalog.fromJson(
                obj(
                    """{"catalogId":"test/declaring","protocolVersion":"1.0","components":{"Text":{"type":"object","properties":{"component":{"const":"Text"},"properties":{"type":"object"},"text":{"type":"string"}},"required":["component"]}}}"""
                )
            )
        val both =
            SurfaceLinter(
                listOf(lintCatalog, declaring).map {
                    CatalogValidator.fromJsonObject(it.toSchema())
                }
            )
        val inner = obj("""{"text":"hi"}""")
        val routed =
            component(
                "root",
                "Text",
                "@catalogId" to JsonPrimitive("test/declaring"),
                "properties" to inner,
            )
        assertTrue(both.lint(listOf(create("s1", routed))).isEmpty())
        val unrouted = component("root", "Text", "properties" to inner)
        assertEquals(
            SurfaceLinter.NESTED_PROPERTIES_WRAPPER,
            both.lint(listOf(create("s1", unrouted))).single().code,
        )
    }
}
