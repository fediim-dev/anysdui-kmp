package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class AgentMessageValidatorTest {
    private fun assertAccepted(errors: List<A2uiError>) = assertEquals(emptyList(), errors)

    private fun assertRefused(errors: List<A2uiError>, pathPart: String = "") {
        assertTrue(errors.isNotEmpty(), "accepted")
        assertTrue(errors.paths().any { pathPart in it }, "no path with '$pathPart' in $errors")
    }

    private val own = "catalogId" to JsonPrimitive(CUSTOM)

    @Test
    fun aLaterCallIsCheckedAgainstTheSurfaceAnEarlierOneCreated() {
        val session = validator()
        assertAccepted(session.validate(listOf(create("s1", column("root", "a"), text("a")))))
        // `a` came in the earlier call.
        assertAccepted(session.validate(listOf(update("s1", column("root", "a", "b"), text("b")))))
        assertRefused(session.validate(listOf(update("s1", column("root", "a", "missing")))))
        // A validator that never saw the surface has no tree to resolve `missing` in.
        assertAccepted(
            validator().validate(listOf(update("s1", column("root", "a", "missing").inCatalog())))
        )
    }

    /** A2UI v1.0 `a2ui_protocol.md` §Envelope message structure › `createSurface` (ba4c47ba) */
    @Test
    fun aSurfaceCannotBeCreatedTwiceUntilItIsDeleted() {
        val session = validator()
        assertAccepted(session.validate(listOf(create("s1", text("root")))))
        val errors = session.validate(listOf(create("s1", text("root"))))
        assertEquals(listOf(A2uiError.INTEGRITY_ERROR), errors.map { it.code })
        assertAccepted(session.validate(listOf(DeleteSurface("s1"), create("s1", text("root")))))
    }

    @Test
    fun aCatalogThatIsNotActiveIsRefused() {
        assertEquals(
            listOf("/catalogId"),
            validator().validate(listOf(create("s1", catalogId = "other/catalog"))).paths(),
        )
    }

    @Test
    fun theRuntimesComponentErrorsComeThrough() {
        assertRefused(
            validator().validate(listOf(create("s1", component("root", "Nope")))),
            "/components/0",
        )
        assertRefused(
            validator().validate(listOf(create("s1", component("root", "Text")))),
            "/components/0",
        )
        assertRefused(
            validator().validate(listOf(create("s1", text("root", "bogus" to JsonPrimitive(1))))),
            "/components/0",
        )
    }

    @Test
    fun idsMustBeUniqueIdentifiers() {
        assertRefused(
            validator().validate(listOf(create("s1", column("root", "a"), text("a"), text("a"))))
        )
        assertRefused(validator().validate(listOf(create("s1", column("root", "1a"), text("1a")))))
    }

    @Test
    fun theGraphOfAHeldSurfaceIsChecked() {
        assertRefused(
            validator().validate(listOf(create("s1", card("root", "a"), card("a", "root"))))
        )
        assertRefused(validator().validate(listOf(create("s1", card("root", "missing")))))
        assertRefused(validator().validate(listOf(create("s1", text("root"), text("orphan")))))
        val session = validator()
        assertAccepted(session.validate(listOf(create("s1", card("root", "a"), text("a")))))
        // The cycle exists only across the two calls.
        assertRefused(session.validate(listOf(update("s1", card("a", "root")))))
        assertRefused(session.validate(listOf(update("s1", text("orphan")))))
    }

    @Test
    fun aThemeMustBeAnObjectTheRuntimeAccepts() {
        val path = "/metadata/extensions/anysdui_theme"
        assertRefused(
            validator().validate(listOf(create("s1", text("root"), theme = JsonPrimitive("dark")))),
            path,
        )
        assertRefused(
            validator()
                .validate(
                    listOf(create("s1", text("root"), theme = buildJsonObject { put("colors", 5) }))
                ),
            path,
        )
        assertAccepted(
            validator().validate(listOf(create("s1", text("root"), theme = buildJsonObject {})))
        )
    }

    @Test
    fun aDataModelPathMustBeAJsonPointer() {
        for (path in listOf("a/b", "/a~2", "/a~")) {
            assertEquals(
                listOf("/path"),
                validator().validate(listOf(UpdateDataModel("s1", path, JsonPrimitive(1)))).paths(),
                path,
            )
        }
        for (path in listOf("", "/", "/a/b", "/a~0b~1c")) {
            assertAccepted(
                validator().validate(listOf(UpdateDataModel("s1", path, JsonPrimitive(1))))
            )
        }
    }

    @Test
    fun eachComponentIsValidatedAgainstItsOwnCatalog() {
        fun both() = validator(basicCatalog, customCatalog)
        assertAccepted(
            both()
                .validate(
                    listOf(create("s1", column("root", "t", "c"), text("t"), chart("c", own)))
                )
        )
        // Chart is not in the surface's catalog, and Text is not in the custom one.
        assertRefused(
            both().validate(listOf(create("s1", column("root", "t", "c"), text("t"), chart("c")))),
            "/components/2",
        )
        assertRefused(
            both().validate(listOf(create("s1", column("root", "t"), text("t", own)))),
            "/components/1",
        )
    }

    @Test
    fun aSurfaceCreatedWithoutACatalogGivesItsComponentsNoDefault() {
        for (session in listOf(validator(), validator(basicCatalog, customCatalog))) {
            assertRefused(
                session.validate(listOf(create("s1", text("root"), catalogId = null))),
                "/components/0/@catalogId",
            )
            assertAccepted(
                session.validate(
                    listOf(
                        create(
                            "s2",
                            text("root", "catalogId" to JsonPrimitive(BASIC)),
                            catalogId = null,
                        )
                    )
                )
            )
        }
    }

    @Test
    fun anUpdateOfASurfaceNotHeldNamesItsCatalogAndIsCheckedOnItsOwn() {
        assertAccepted(validator().validate(listOf(update("elsewhere", text("a").inCatalog()))))
        assertRefused(
            validator(basicCatalog, customCatalog).validate(listOf(update("elsewhere", text("a")))),
            "/components/0/@catalogId",
        )
        assertRefused(
            validator().validate(listOf(update("elsewhere", component("a", "Nope").inCatalog()))),
            "/components/0",
        )
        // It is not remembered: no tree to miss a child in, and the surface can still be created.
        val session = validator()
        assertAccepted(
            session.validate(
                listOf(update("s1", card("root", "a").inCatalog(), text("a").inCatalog()))
            )
        )
        assertAccepted(session.validate(listOf(update("s1", card("root", "missing").inCatalog()))))
        assertAccepted(session.validate(listOf(create("s1", text("root")))))
    }

    @Test
    fun nothingOfACallWithARefusedMessageIsRemembered() {
        val session = validator()
        val errors =
            session.validate(
                listOf(
                    create("s1", text("root")),
                    update("s1", component("x", "Nope")),
                    create("s2", text("root")),
                )
            )
        assertRefused(errors, "/components/0")
        // Neither surface exists: both can be created again.
        assertAccepted(
            session.validate(listOf(create("s1", text("root")), create("s2", text("root"))))
        )
    }

    @Test
    fun aComponentWithNoCatalogIdOnASurfaceNotHeldIsACatalogError() {
        // Even with one catalog there is no default to resolve to (PROVENANCE step 4, upstream
        // #3027).
        assertRefused(
            validator().validate(listOf(update("s1", text("root")))),
            "/components/0/@catalogId",
        )
        assertAccepted(
            validator()
                .validate(listOf(update("s1", text("root", "catalogId" to JsonPrimitive(BASIC)))))
        )
    }

    @Test
    fun theComponentsOfAnOpenMessageAreRefusedOnTheirOwnTerms() {
        val session = validator()
        // Not held: a component with no catalogId has none to resolve to.
        assertTrue(session.componentRefusal(update("s1", text("a"))) != null)
        assertEquals(null, session.componentRefusal(update("s1", text("a").inCatalog())))
        assertEquals(null, session.checked(listOf(create("s1", column("root", "a"), text("a")))))
        // Held: the surface's catalog, and a name it does not declare is refused.
        assertTrue(session.componentRefusal(update("s1", component("b", "Nope"))) != null)
        // No graph rules: a child that is not there yet is not an error.
        assertEquals(null, session.componentRefusal(update("s1", column("root", "later"))))
        assertTrue(
            validator(limits = AgentLimits(maxComponentsPerSurface = 2))
                .componentRefusal(update("s1", text("a").inCatalog(), text("b"), text("c")))
                .let { it != null }
        )
    }

    @Test
    fun judgingTheComponentsOfAnOpenMessageChangesNoState() {
        val session = validator()
        assertEquals(null, session.componentRefusal(update("s2", text("a").inCatalog())))
        // Nothing was remembered: the surface can still be created, and no advisory appeared.
        assertEquals(null, session.checked(listOf(create("s2", text("root")))))
        assertEquals(emptyList(), session.advisories)
        session.discard()
        assertTrue(
            session.componentRefusal(update("s2", component("b", "Nope").inCatalog())) != null
        )
        assertEquals(null, session.checked(listOf(create("s2", text("root")))))
    }

    @Test
    fun aGroupOfAnOpenBlockIsJudgedWithoutTheLint() {
        val session = validator()
        assertAccepted(session.validate(listOf(create("s1", text("a")))))
        // The surface has no root, which the lint refuses an update for.
        assertTrue(session.checked(listOf(update("s1", text("b")))) != null)
        assertEquals(null, session.checked(listOf(update("s1", text("b"))), lint = false))
    }

    @Test
    fun aLintErrorAtAnEarlierMessageOfTheBlockRefusesTheClosingGroup() {
        val wrapped =
            component(
                "root",
                "Text",
                "properties" to JsonObject(mapOf("text" to JsonPrimitive("x"))),
            )
        val session = validator()
        val earlier = listOf(create("s1", wrapped))
        val refusal = session.checked(listOf(DeleteSurface("other")), earlier = earlier)
        assertTrue(refusal != null)
        assertEquals(listOf("/components/0/properties"), refusal.readable.map { it.path })
        // The same error in the closing group itself is found at its index within the block.
        val inGroup =
            session.checked(
                listOf(update("s1", wrapped)),
                earlier = listOf(create("s1", text("root"))),
            )
        assertTrue(inGroup != null)
        assertEquals("/components/0/properties", inGroup.readable.first().path)
        // Judged alone, the closing group is not refused for what the earlier ones hold.
        assertEquals(null, session.checked(listOf(DeleteSurface("other"))))
    }

    @Test
    fun ontologyErrorsRefuseAndHeldChildAnchorsToIncomingParentMessage() {
        val ontologyCatalog =
            dev.fediim.anysdui.validation.catalog.RcCatalog.fromJson(
                kotlinx.serialization.json.Json.parseToJsonElement(
                    """
                    {
                      "catalogId": "test/ontology-agent",
                      "protocolVersion": "1.0",
                      "${'$'}defs": {
                        "Child": {"type": "string"},
                        "ChildList": {"type": "array", "items": {"type": "string"}},
                        "DynamicString": {"oneOf": [{"type": "string"}, {"properties": {"@path": {"type": "string"}}, "required": ["@path"], "type": "object"}]},
                        "DynamicBoolean": {"oneOf": [{"type": "boolean"}, {"properties": {"@path": {"type": "string"}}, "required": ["@path"], "type": "object"}]}
                      },
                      "components": {
                        "Column": {
                          "type": "object",
                          "metadata": {"extensions": {"anysdui_ontology": {"role": "container", "traits": ["has_children"]}}},
                          "properties": {"component": {"const": "Column"}, "children": {"${'$'}ref": "#/${'$'}defs/ChildList", "x-scope": "ColumnScope"}}
                        },
                        "Card": {
                          "type": "object",
                          "metadata": {"extensions": {"anysdui_ontology": {"role": "container", "traits": ["has_children", "card"]}}},
                          "properties": {"component": {"const": "Card"}, "child": {"${'$'}ref": "#/${'$'}defs/Child"}}
                        },
                        "Button": {
                          "type": "object",
                          "metadata": {"extensions": {"anysdui_ontology": {"role": "action", "traits": ["has_children", "interactive"]}}},
                          "properties": {"component": {"const": "Button"}, "child": {"${'$'}ref": "#/${'$'}defs/Child"}}
                        },
                        "Checkbox": {
                          "type": "object",
                          "metadata": {"extensions": {"anysdui_ontology": {"role": "input", "traits": ["interactive", "two_way"]}}},
                          "properties": {"component": {"const": "Checkbox"}, "value": {"${'$'}ref": "#/${'$'}defs/DynamicBoolean"}}
                        },
                        "ScopedText": {
                          "type": "object",
                          "metadata": {"extensions": {"anysdui_ontology": {"role": "display", "traits": ["plain_text"]}}},
                          "properties": {"component": {"const": "ScopedText"}, "text": {"${'$'}ref": "#/${'$'}defs/DynamicString"}, "weight": {"type": "number", "x-requiresScope": ["ColumnScope"]}}
                        }
                      }
                    }
                    """
                ) as JsonObject
            )
        val session = validator(ontologyCatalog)

        val nested =
            session.validateReadable(
                listOf(
                    create(
                        "s1",
                        component(
                            "root",
                            "Column",
                            "children" to
                                kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive("btn"))),
                        ),
                        component("btn", "Button", "child" to JsonPrimitive("chk")),
                        component("chk", "Checkbox", "value" to JsonPrimitive(true)),
                        catalogId = "test/ontology-agent",
                    )
                )
            )
        assertTrue(
            nested.isNotEmpty() && nested.any { !it.hint.isNullOrBlank() },
            "expected nested refusal: $nested",
        )

        val cycle =
            session.validate(
                listOf(
                    create(
                        "s2",
                        component("root", "Card", "child" to JsonPrimitive("b")),
                        component("b", "Card", "child" to JsonPrimitive("root")),
                        catalogId = "test/ontology-agent",
                    )
                )
            )
        assertTrue(cycle.isNotEmpty(), "expected cycle refusal")

        // Turn 1: held_text has weight inside ColumnScope -> valid.
        assertAccepted(
            session.validate(
                listOf(
                    create(
                        "s3",
                        component(
                            "root",
                            "Column",
                            "children" to
                                kotlinx.serialization.json.JsonArray(
                                    listOf(JsonPrimitive("held_text"))
                                ),
                        ),
                        component(
                            "held_text",
                            "ScopedText",
                            "text" to JsonPrimitive("ok"),
                            "weight" to JsonPrimitive(1),
                        ),
                        catalogId = "test/ontology-agent",
                    )
                )
            )
        )
        // Turn 2: messages[0] is UpdateDataModel, messages[1] reparents held_text under Card ->
        // must refuse!
        val heldRefusal =
            session.validate(
                listOf(
                    UpdateDataModel("s3", "/flag", JsonPrimitive(true)),
                    update("s3", component("root", "Card", "child" to JsonPrimitive("held_text"))),
                )
            )
        assertTrue(
            heldRefusal.isNotEmpty(),
            "expected held-child SCOPE_MISMATCH refusal across messages",
        )
    }
}
