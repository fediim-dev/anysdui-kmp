package dev.fediim.anysdui.agent.format.semantic

import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import dev.fediim.anysdui.agent.validation.AgentMessageValidator
import dev.fediim.anysdui.agent.validation.SurfaceLinter
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.catalog.RcCatalog
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

class SemanticFidelitySynthesisTest {
    private val catalogsDir = File(AgentConformanceSuite.repoRoot, "contract/catalogs")

    private fun loadCatalog(slug: String): Pair<RcCatalog, CatalogValidator> {
        val catJson =
            Json.parseToJsonElement(File(catalogsDir, "$slug-catalog.json").readText()).jsonObject
        val extFile = File(catalogsDir, "anysdui_types.$slug.json")
        val extJson =
            if (extFile.exists()) Json.parseToJsonElement(extFile.readText()).jsonObject else null
        return RcCatalog.fromJson(catJson) to CatalogValidator.fromJsonObject(catJson, extJson)
    }

    private fun synthesizeAndAssertStrict(
        catalogs: List<Pair<RcCatalog, CatalogValidator>>,
        spec: JsonObject,
        label: String,
    ): Pair<List<A2uiMessage>, List<JsonObject>> {
        val rcCatalogs = catalogs.map { it.first }
        val validators = catalogs.map { it.second }
        val parser =
            SemanticSpecParser(
                catalogs = rcCatalogs,
                options =
                    SemanticSpecOptions(
                        surfaceId = "fidelity-$label",
                        catalogId = rcCatalogs.first().catalogId,
                    ),
            )
        val messages = parser.compileObject(spec)
        assertTrue(messages.isNotEmpty(), "$label emitted no messages")
        assertTrue(messages.first() is CreateSurface, "$label must emit CreateSurface")

        val agentErrors = AgentMessageValidator(rcCatalogs).freshSession().validate(messages)
        assertTrue(agentErrors.isEmpty(), "$label AgentMessageValidator errors: $agentErrors")

        val primaryValidator = validators.first()
        val validatorsById = validators.associateBy { it.catalogId }
        val components = messages.filterIsInstance<UpdateComponents>().flatMap { it.components }
        val surfaceId = "fidelity-$label"
        for (comp in components) {
            val compCatalog =
                (comp["@catalogId"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val v = validatorsById[compCatalog] ?: primaryValidator
            val errs = v.validateComponent(comp, surfaceId)
            assertTrue(errs.isEmpty(), "$label component errors on $comp: $errs")
        }
        val primaryComps = components.filter {
            val cid = (it["@catalogId"] as? JsonPrimitive)?.takeIf { p -> p.isString }?.content
            cid == null || cid == primaryValidator.catalogId
        }
        if (primaryComps.size == components.size) {
            val treeRes =
                primaryValidator.validateTree(
                    primaryComps,
                    surfaceId,
                    ValidationMode.STRICT,
                    primaryValidator.catalogId,
                )
            assertTrue(treeRes.isValid, "$label STRICT tree errors: ${treeRes.errors}")
        }

        val linterFindings = SurfaceLinter(validators).lint(messages)
        val modalWarnings = linterFindings.filter {
            it.code == SurfaceLinter.MODAL_TRIGGER_REDUNDANT_ACTION
        }
        assertTrue(
            modalWarnings.isEmpty(),
            "$label produced MODAL_TRIGGER_REDUNDANT_ACTION: $modalWarnings",
        )
        return messages to components
    }

    @Test
    fun `detail and hero cards wrap cleanly on Foundation and Material 3 and degrade gracefully on Cupertino`() {
        val foundation = loadCatalog("compose-foundation")
        val material3 = loadCatalog("compose-material3")
        val cupertino = loadCatalog("compose-cupertino")

        fun buildDetailSpec(kind: String): JsonObject = buildJsonObject {
            put("title", "Profile")
            put("kind", kind)
            putJsonArray("sections") {
                add(
                    buildJsonObject {
                        put("type", "header")
                        put("title", "Ada Lovelace")
                        put("subtitle", "Staff Engineer")
                        put("badge", "Active")
                        put("avatarUrl", "https://images.unsplash.com/photo-1?w=200")
                    }
                )
                add(
                    buildJsonObject {
                        put("type", "metrics")
                        putJsonArray("items") {
                            add(
                                buildJsonObject {
                                    put("label", "Latency")
                                    put("value", "42ms")
                                    put("trend", "-8%")
                                }
                            )
                            add(
                                buildJsonObject {
                                    put("label", "Uptime")
                                    put("value", "99.9%")
                                    put("trend", "+0.1%")
                                }
                            )
                        }
                    }
                )
                add(
                    buildJsonObject {
                        put("type", "content")
                        put("heading", "Overview")
                        put("body", "Distributed systems architect.")
                        put("imageUrl", "https://images.unsplash.com/photo-2?w=800")
                    }
                )
            }
            putJsonArray("requirements") { add(JsonPrimitive("Profile card")) }
            put("explanation", "Profile card screen.")
        }

        // Foundation: single-slot Card wraps inner Column; Image gets avatar / largeFeature
        // variants
        val (_, fdnComps) =
            synthesizeAndAssertStrict(listOf(foundation), buildDetailSpec("hero"), "fdn-hero")
        val fdnCards = fdnComps.filter { it["component"]?.jsonPrimitive?.content == "Card" }
        assertTrue(fdnCards.size >= 3, "Expected Foundation Card wrapping header/metrics/content")
        assertTrue(
            fdnCards.all { it["child"] is JsonPrimitive },
            "Foundation Card must wrap multi-child content into a single child slot: $fdnCards",
        )
        val fdnImages = fdnComps.filter { it["component"]?.jsonPrimitive?.content == "Image" }
        val fdnVariants = fdnImages.mapNotNull { it["variant"]?.jsonPrimitive?.content }.toSet()
        assertTrue("avatar" in fdnVariants, "Expected avatar variant on header Image: $fdnImages")
        assertTrue(
            "largeFeature" in fdnVariants,
            "Expected largeFeature variant on hero content Image: $fdnImages",
        )

        // Material 3: M3ElevatedCard / M3OutlinedCard wraps detail content, mediumFeature on detail
        val (_, m3Comps) =
            synthesizeAndAssertStrict(listOf(material3), buildDetailSpec("detail"), "m3-detail")
        val m3Cards = m3Comps.filter {
            val c = it["component"]?.jsonPrimitive?.content.orEmpty()
            "Card" in c
        }
        assertTrue(m3Cards.size >= 3, "Expected Material 3 Card components: $m3Comps")
        val m3Images = m3Comps.filter { it["component"]?.jsonPrimitive?.content == "Image" }
        val m3Variants = m3Images.mapNotNull { it["variant"]?.jsonPrimitive?.content }.toSet()
        assertTrue("avatar" in m3Variants, "Expected avatar variant on M3 header: $m3Images")
        assertTrue(
            "mediumFeature" in m3Variants,
            "Expected mediumFeature variant on detail content: $m3Images",
        )

        // Cupertino: has no Card container -> gracefully skips card wrapper and stays STRICT-valid
        val (_, cupComps) =
            synthesizeAndAssertStrict(listOf(cupertino), buildDetailSpec("detail"), "cup-detail")
        assertFalse(
            cupComps.any { it["component"]?.jsonPrimitive?.content?.contains("Card") == true },
            "Cupertino has no Card component: $cupComps",
        )
    }

    @Test
    fun `disabled actions, validated icon tokens, required checks, and overlays synthesize cleanly across catalogs`() {
        val foundation = loadCatalog("compose-foundation")
        val material3 = loadCatalog("compose-material3")
        val cupertino = loadCatalog("compose-cupertino")

        val spec = buildJsonObject {
            put("title", "Settings")
            put("kind", "form")
            putJsonArray("sections") {
                add(
                    buildJsonObject {
                        put("type", "fields")
                        putJsonArray("fields") {
                            add(
                                buildJsonObject {
                                    put("id", "email")
                                    put("label", "Email")
                                    put("kind", "email")
                                    put("placeholder", "ada@example.com")
                                    put("defaultValue", "")
                                    put("required", true)
                                }
                            )
                        }
                    }
                )
                add(
                    buildJsonObject {
                        put("type", "actions")
                        putJsonArray("items") {
                            add(
                                buildJsonObject {
                                    put("label", "Save")
                                    put("emphasis", "primary")
                                    put("submitsForm", true)
                                    put("disabled", true)
                                    put("icon", "check")
                                }
                            )
                            add(
                                buildJsonObject {
                                    put("label", "Archive")
                                    put("emphasis", "secondary")
                                    put("submitsForm", false)
                                    put("disabled", true)
                                    put("icon", "not_a_real_icon_token_xyz")
                                }
                            )
                            add(
                                buildJsonObject {
                                    put("label", "Reset")
                                    put("emphasis", "tertiary")
                                    put("submitsForm", false)
                                    put("disabled", true)
                                    put("icon", "")
                                }
                            )
                        }
                    }
                )
                add(
                    buildJsonObject {
                        put("type", "overlay")
                        put("triggerLabel", "Delete Account")
                        put("title", "Confirm Deletion")
                        put("body", "This permanently deletes your workspace.")
                        put("confirmLabel", "Delete")
                    }
                )
            }
            putJsonArray("requirements") { add(JsonPrimitive("Required field & disabled actions")) }
            put("explanation", "Settings with validation and confirmation overlay.")
        }

        // Material 3: enabled=false on all 3 disabled buttons, @checks required, M3AlertDialog
        // Child slots
        val (_, m3Comps) = synthesizeAndAssertStrict(listOf(material3), spec, "m3-fidelity")
        val m3Disabled = m3Comps.filter { it["enabled"]?.jsonPrimitive?.booleanOrNull == false }
        assertEquals(
            3,
            m3Disabled.size,
            "All 3 M3 disabled actions must wire enabled=false: $m3Comps",
        )
        val m3Icons = m3Comps.filter { it["component"]?.jsonPrimitive?.content == "Icon" }
        assertTrue(
            m3Icons.any { it["name"]?.jsonPrimitive?.content == "check" },
            "Valid icon token 'check' must synthesize an Icon node on M3: $m3Comps",
        )
        assertFalse(
            m3Icons.any { it["name"]?.jsonPrimitive?.content == "not_a_real_icon_token_xyz" },
            "Invalid icon token must be silently skipped: $m3Icons",
        )
        val m3EmailField = m3Comps.firstOrNull { "@checks" in it }
        assertNotNull(m3EmailField, "Required field must synthesize @checks rule on M3: $m3Comps")
        val checkCall =
            m3EmailField["@checks"]!!
                .jsonArray
                .first()
                .jsonObject["condition"]!!
                .jsonObject["@call"]!!
                .jsonPrimitive
                .content
        assertEquals("required", checkCall)
        val m3Dialog =
            assertNotNull(
                m3Comps.firstOrNull { it["component"]?.jsonPrimitive?.content == "M3AlertDialog" },
                "Expected M3AlertDialog in M3 overlay: $m3Comps",
            )
        assertNotNull(m3Dialog["title"], "M3AlertDialog must wire title slot")
        assertNotNull(m3Dialog["text"], "M3AlertDialog must wire text slot")
        assertNotNull(m3Dialog["confirmButton"], "M3AlertDialog must wire confirmButton slot")
        assertNotNull(m3Dialog["trigger"], "M3AlertDialog must wire non-event trigger")

        // Foundation: Button omits enabled/disabled cleanly, Modal wraps confirm button, @checks
        // required
        val (_, fdnComps) = synthesizeAndAssertStrict(listOf(foundation), spec, "fdn-fidelity")
        val fdnButtons = fdnComps.filter { it["component"]?.jsonPrimitive?.content == "Button" }
        assertTrue(fdnButtons.size >= 4, "Expected 3 action buttons + Modal confirm button")
        assertTrue(
            fdnButtons.all { "enabled" !in it && "disabled" !in it },
            "Foundation Button has no enabled/disabled prop and must omit both: $fdnButtons",
        )
        val fdnModal =
            assertNotNull(
                fdnComps.firstOrNull { it["component"]?.jsonPrimitive?.content == "Modal" },
                "Expected Modal in Foundation overlay: $fdnComps",
            )
        assertNotNull(fdnModal["trigger"], "Modal must wire trigger")
        assertNotNull(fdnModal["content"], "Modal must wire content")
        assertTrue(fdnComps.any { "@checks" in it }, "Foundation required field must emit @checks")

        // Cupertino: CupertinoButton wires enabled=false, CupertinoAlertDialog wires string props +
        // onConfirm
        val (_, cupComps) =
            synthesizeAndAssertStrict(listOf(cupertino, foundation), spec, "cup-fidelity")
        val cupDisabled = cupComps.filter { it["enabled"]?.jsonPrimitive?.booleanOrNull == false }
        assertEquals(
            3,
            cupDisabled.size,
            "All 3 Cupertino disabled actions must wire enabled=false: $cupComps",
        )
        val cupDialog =
            assertNotNull(
                cupComps.firstOrNull {
                    it["component"]?.jsonPrimitive?.content == "CupertinoAlertDialog"
                },
                "Expected CupertinoAlertDialog in Cupertino overlay: $cupComps",
            )
        assertEquals("Confirm Deletion", cupDialog["title"]?.jsonPrimitive?.content)
        assertEquals("Delete", cupDialog["confirmLabel"]?.jsonPrimitive?.content)
        assertNotNull(cupDialog["onConfirm"], "CupertinoAlertDialog must wire onConfirm event")
    }

    @Test
    fun `custom props decode both compact key-kind-value and legacy typed shapes across all 8 catalogs`() {
        val allSlugs =
            listOf(
                "compose-material3",
                "compose-foundation",
                "compose-cupertino",
                "compose-3d",
                "compose-charts",
                "compose-markdown",
                "compose-mcp",
                "compose-xr",
            )
        val allCatalogs = allSlugs.map(::loadCatalog)

        val compactSpec = buildJsonObject {
            put("title", "Compact Props")
            put("kind", "detail")
            putJsonArray("sections") {
                add(
                    buildJsonObject {
                        put("type", "custom")
                        put("component", "Text")
                        putJsonArray("props") {
                            add(
                                buildJsonObject {
                                    put("key", "text")
                                    put("kind", "string")
                                    put("value", "Hello compact")
                                }
                            )
                        }
                    }
                )
            }
            putJsonArray("requirements") { add(JsonPrimitive("Compact CustomProp")) }
            put("explanation", "Uses compact key/kind/value prop shape.")
        }
        val legacySpec = buildJsonObject {
            put("title", "Legacy Props")
            put("kind", "detail")
            putJsonArray("sections") {
                add(
                    buildJsonObject {
                        put("type", "custom")
                        put("component", "Text")
                        putJsonArray("props") {
                            add(
                                buildJsonObject {
                                    put("key", "text")
                                    put("stringValue", "Hello legacy")
                                }
                            )
                        }
                    }
                )
            }
            putJsonArray("requirements") { add(JsonPrimitive("Legacy CustomProp")) }
            put("explanation", "Uses legacy stringValue prop shape.")
        }

        val (_, compactComps) = synthesizeAndAssertStrict(allCatalogs, compactSpec, "compact-all8")
        assertTrue(
            compactComps.any { it["text"]?.jsonPrimitive?.content == "Hello compact" },
            "Compact CustomProp must populate text: $compactComps",
        )
        val (_, legacyComps) = synthesizeAndAssertStrict(allCatalogs, legacySpec, "legacy-all8")
        assertTrue(
            legacyComps.any { it["text"]?.jsonPrimitive?.content == "Hello legacy" },
            "Legacy CustomProp must remain backward compatible: $legacyComps",
        )
    }
}
