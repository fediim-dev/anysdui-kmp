package dev.fediim.anysdui.agent.processor

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.catalog.ComponentPruningTransformer
import dev.fediim.anysdui.agent.catalogDocument
import dev.fediim.anysdui.agent.componentEntry
import dev.fediim.anysdui.agent.localRef
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

class CatalogResolverTest {
    private fun registered(id: String, document: JsonObject = catalogDocument(catalogId = id)) =
        CatalogConfig(RcCatalog.fromJson(document, id))

    private fun inline(id: String) =
        catalogDocument(mapOf("Marquee" to componentEntry("Marquee")), catalogId = id)

    private fun renderer(vararg ids: String, inline: List<JsonObject> = emptyList()) =
        A2uiRendererCapabilities(ids.toList(), inline)

    private fun refused(block: () -> Unit): String =
        assertFailsWith<A2uiCatalogException> { block() }.message.orEmpty()

    private val one = registered("one")
    private val two = registered("two")

    @Test
    fun withoutCapabilitiesEveryRegisteredCatalogIsActiveInRegistrationOrder() {
        assertEquals(
            listOf("two", "one"),
            resolveCatalogs(listOf(two, one), null).map { it.catalogId },
        )
        assertEquals(emptyList(), resolveCatalogs(emptyList(), null))
    }

    @Test
    fun namedCatalogsAreActiveInTheRenderersOrderOnce() {
        val active = resolveCatalogs(listOf(one, two), renderer("two", "unknown", "one", "two"))
        assertEquals(listOf("two", "one"), active.map { it.catalogId })
    }

    @Test
    fun nothingInCommonIsRefused() {
        refused { resolveCatalogs(listOf(one), renderer("unknown")) }
        refused { resolveCatalogs(listOf(one), renderer()) }
        refused { resolveCatalogs(emptyList(), renderer("one")) }
    }

    @Test
    fun returnsTheTransformedCatalog() {
        val catalog =
            RcCatalog.fromJson(
                catalogDocument(listOf("Text", "Card").associateWith { componentEntry(it) })
            )
        val config = CatalogConfig(catalog, listOf(ComponentPruningTransformer(listOf("Card"))))
        assertEquals(setOf("Card"), resolveCatalogs(listOf(config), null).single().components.keys)
    }

    @Test
    fun duplicateRegisteredIdsAreRefused() {
        refused { resolveCatalogs(listOf(one, registered("one")), null) }
    }

    @Test
    fun aLongHostileIdIsCutAndCleanedInTheMessage() {
        val hostile = "x" + Char(0x202E) + "y".repeat(500)
        val message = refused {
            resolveCatalogs(listOf(registered(hostile), registered(hostile)), null)
        }
        assertTrue(message.length < 150, message)
        assertFalse(Char(0x202E) in message)
    }

    @Test
    fun acceptedInlineCatalogsBecomeActiveAfterTheNamedOnes() {
        val active =
            resolveCatalogs(
                listOf(one),
                renderer("one", inline = listOf(inline("a"), inline("b"))),
                true,
            )
        assertEquals(listOf("one", "a", "b"), active.map { it.catalogId })
        assertEquals(
            listOf("a"),
            resolveCatalogs(listOf(one), renderer(inline = listOf(inline("a"))), true).map {
                it.catalogId
            },
        )
    }

    @Test
    fun inlineCatalogsAreDroppedUnlessAccepted() {
        assertEquals(
            listOf("one"),
            resolveCatalogs(listOf(one), renderer("one", inline = listOf(inline("a")))).map {
                it.catalogId
            },
        )
        refused { resolveCatalogs(listOf(one), renderer(inline = listOf(inline("a")))) }
    }

    @Test
    fun tooManyInlineCatalogsAreRefusedInBothModes() {
        val limits = AgentLimits(maxInlineCatalogs = 1)
        val capabilities = renderer("one", inline = listOf(inline("a"), inline("b")))
        refused { resolveCatalogs(listOf(one), capabilities, true, limits) }
        refused { resolveCatalogs(listOf(one), capabilities, false, limits) }
        resolveCatalogs(listOf(one), renderer("one", inline = listOf(inline("a"))), true, limits)
    }

    @Test
    fun anOverDeepDecodedInlineCatalogIsRefused() {
        fun nested(levels: Int): JsonObject =
            (1..levels).fold(buildJsonObject { put("leaf", 1) }) { inner, _ ->
                JsonObject(mapOf("n" to inner))
            }
        fun document(levels: Int) = JsonObject(inline("a") + ("x" to nested(levels)))
        // The document is level 1 and the innermost object of nested(n), which holds a leaf, is
        // level n + 2.
        resolveCatalogs(listOf(one), renderer("one", inline = listOf(document(62))))
        refused { resolveCatalogs(listOf(one), renderer("one", inline = listOf(document(63)))) }
        refused {
            resolveCatalogs(listOf(one), renderer("one", inline = listOf(document(5_000))), true)
        }
    }

    @Test
    fun anInlineCatalogOverSizedThroughItsValuesOrOnlyItsKeysIsRefused() {
        val limits = AgentLimits(maxCapabilitiesChars = 400)
        val long = "k".repeat(500)
        fun with(key: String, value: String) =
            JsonObject(inline("a") + ("x" to buildJsonObject { put(key, value) }))
        resolveCatalogs(
            listOf(one),
            renderer("one", inline = listOf(with("k", "v"))),
            false,
            limits,
        )
        refused {
            resolveCatalogs(
                listOf(one),
                renderer("one", inline = listOf(with("k", long))),
                false,
                limits,
            )
        }
        refused {
            resolveCatalogs(
                listOf(one),
                renderer("one", inline = listOf(with(long, "v"))),
                false,
                limits,
            )
        }
    }

    @Test
    fun aMalformedInlineCatalogIsRefusedInBothModes() {
        val nameless = catalogDocument(catalogId = null)
        refused { resolveCatalogs(listOf(one), renderer("one", inline = listOf(nameless)), true) }
        refused { resolveCatalogs(listOf(one), renderer("one", inline = listOf(nameless)), false) }
    }

    @Test
    fun aRefusedInlineCatalogsNameIsSanitisedAndCutToTheCallersLimit() {
        val name = "x" + Char(0xE000) + Char(0xFE0F) + Char(0xA0) + "y".repeat(100)
        val document = JsonObject(inline("a") + ("components" to buildJsonObject { put(name, 5) }))
        val limits = AgentLimits(maxEchoedValueChars = 8)
        val message = refused {
            resolveCatalogs(listOf(one), renderer("one", inline = listOf(document)), false, limits)
        }
        assertEquals("Invalid inline catalog: 'x yyyyy" + Char(0x2026), message)
    }

    @Test
    fun anAcceptedInlineCatalogThatWouldBlowUpTheValidatorIsRefused() {
        val shared = buildJsonObject {
            put(
                "properties",
                JsonObject((0 until 400).associate { "p$it" to JsonObject(emptyMap()) }),
            )
        }
        val document =
            catalogDocument(
                (0 until 400).associate { "C$it" to localRef("h") },
                mapOf("h" to shared),
                catalogId = "a",
            )
        val message = refused {
            resolveCatalogs(listOf(one), renderer("one", inline = listOf(document)), true)
        }
        assertTrue("copy more than" in message, message)
    }

    @Test
    fun anInlineCatalogIsReadAsVersionOneWhateverItDeclares() {
        val document =
            catalogDocument(
                mapOf("not-an-identifier" to componentEntry("x")),
                catalogId = "a",
                protocolVersion = "0.9",
            )
        refused { resolveCatalogs(listOf(one), renderer("one", inline = listOf(document)), true) }
    }

    @Test
    fun anInlineCatalogCannotTakeTheIdOfARegisteredCatalogTheRendererDidNotName() {
        refused {
            resolveCatalogs(listOf(one, two), renderer("two", inline = listOf(inline("one"))), true)
        }
    }

    @Test
    fun anInlineCatalogReusingAnActiveIdIsDropped() {
        val duplicate =
            resolveCatalogs(
                listOf(one),
                renderer("one", inline = listOf(inline("a"), inline("a"))),
                true,
            )
        assertEquals(listOf("one", "a"), duplicate.map { it.catalogId })
        assertTrue("Marquee" in duplicate[1].components)
        val named =
            resolveCatalogs(listOf(one), renderer("one", inline = listOf(inline("one"))), true)
        assertSame(one.transformedCatalog, named.single())
    }

    @Test
    fun aRegisteredCatalogIsNeverReplacedByAnInlineOne() {
        val active =
            resolveCatalogs(listOf(one), renderer("one", inline = listOf(inline("one"))), false)
        assertSame(one.transformedCatalog, active.single())
    }

    @Test
    fun aCyclicInlineCatalogIsRefused() {
        val cyclic =
            catalogDocument(
                mapOf("Marquee" to localRef("a")),
                mapOf("a" to localRef("a")),
                catalogId = "a",
            )
        val message = refused {
            resolveCatalogs(listOf(one), renderer("one", inline = listOf(cyclic)), true)
        }
        assertTrue("chain" in message, message)
    }

    @Test
    fun aRegisteredCatalogThatCannotBeValidatedIsRefusedHere() {
        val surface =
            registered("s", catalogDocument(mapOf("Surface" to componentEntry("Surface"))))
        val malformed =
            registered(
                "m",
                catalogDocument(
                    mapOf(
                        "Text" to
                            componentEntry("Text") {
                                put("properties", buildJsonObject { put("text", 5) })
                            }
                    )
                ),
            )
        refused { resolveCatalogs(listOf(surface), null) }
        refused { resolveCatalogs(listOf(malformed), null) }
        refused { resolveCatalogs(listOf(one, malformed), renderer("m")) }
    }

    // --- external $ref

    @Test
    fun activeCatalogsAreReturnedAsRegistered() {
        val active = resolveCatalogs(listOf(one, two), null)
        assertSame(one.transformedCatalog, active[0])
        assertSame(two.transformedCatalog, active[1])
    }

    @Test
    fun anInlineCatalogWithAnExternalRefIsACatalogError() {
        val document =
            catalogDocument(
                mapOf(
                    "Marquee" to
                        componentEntry("Marquee") {
                            put("x", buildJsonObject { put("\$ref", "other.json#/components/X") })
                        }
                ),
                catalogId = "ext",
            )
        refused { resolveCatalogs(listOf(one), renderer("one", inline = listOf(document)), true) }
    }

    // --- local $ref

    private fun withRef(ref: String, extra: Map<String, JsonObject> = emptyMap()) =
        catalogDocument(
            mapOf(
                "Marquee" to
                    componentEntry("Marquee") {
                        put("x", buildJsonObject { put("\$ref", ref) })
                    }
            ),
            extra,
            catalogId = "ext",
        )

    private fun resolved(document: JsonObject, accept: Boolean = true) =
        resolveCatalogs(listOf(one), renderer("one", inline = listOf(document)), accept)

    @Test
    fun anUnresolvableLocalRefIsRefusedInBothModesNamingTheCatalogAndTheRef() {
        for (accept in listOf(true, false)) {
            val message = refused { resolved(withRef("#/\$defs/Missing"), accept) }
            assertTrue("'ext'" in message && "#/\$defs/Missing" in message, message)
            assertTrue("unresolvable local" in message, message)
        }
        refused { resolved(withRef("#/a~2b")) }
    }

    @Test
    fun resolvableLocalRefsAreAccepted() {
        resolved(withRef("#/\$defs/own", mapOf("own" to buildJsonObject { put("type", "string") })))
        resolved(withRef("#/components/Marquee"))
        resolved(withRef("#"))
        resolved(withRef("#/\$defs/DynamicString"))
    }

    @Test
    fun aRefInsideConstEnumDefaultOrExamplesIsIgnored() {
        for (key in listOf("const", "enum", "default", "examples")) {
            val document =
                catalogDocument(
                    mapOf(
                        "Marquee" to
                            componentEntry("Marquee") {
                                put(
                                    "x",
                                    buildJsonObject {
                                        put(key, buildJsonObject { put("\$ref", "#/nowhere") })
                                    },
                                )
                            }
                    ),
                    catalogId = "ext",
                )
            resolved(document)
        }
    }

    private val stringType = buildJsonObject { put("type", "string") }

    @Test
    fun aRefWithAnEscapeOtherThanTilde0OrTilde1IsRefusedEvenWhenTheKeyExists() {
        refused { resolved(withRef("#/\$defs/a~2b", mapOf("a~2b" to stringType))) }
    }

    @Test
    fun tilde1DecodesToSlashBeforeTilde0DecodesToTilde() {
        val defs = mapOf("a/b" to stringType, "c~d" to stringType, "~1" to stringType)
        for (ref in listOf("#/\$defs/a~1b", "#/\$defs/c~0d", "#/\$defs/~01")) {
            resolved(withRef(ref, defs))
        }
    }

    @Test
    fun anArrayIndexTokenReachesAnObjectAndNothingElse() {
        val own = buildJsonObject {
            putJsonArray("items") {
                addJsonObject { put("type", "string") }
                add("not an object")
            }
        }
        val defs = mapOf("own" to own)
        resolved(withRef("#/\$defs/own/items/0", defs))
        for (ref in
            listOf("00", "2", "-", "1").map { "#/\$defs/own/items/$it" } + "#/\$defs/own/items") {
            refused { resolved(withRef(ref, defs)) }
        }
    }
}
