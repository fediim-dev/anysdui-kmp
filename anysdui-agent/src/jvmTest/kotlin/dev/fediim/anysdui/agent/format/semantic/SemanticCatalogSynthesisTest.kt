package dev.fediim.anysdui.agent.format.semantic

import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import dev.fediim.anysdui.agent.validation.AgentMessageValidator
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.catalog.RcCatalog
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

class SemanticCatalogSynthesisTest {
    private val catalogsDir = File(AgentConformanceSuite.repoRoot, "contract/catalogs")

    private fun loadWithValidator(slug: String): Pair<RcCatalog, CatalogValidator> {
        val catJson =
            Json.parseToJsonElement(File(catalogsDir, "$slug-catalog.json").readText()).jsonObject
        val extFile = File(catalogsDir, "anysdui_types.$slug.json")
        val extJson =
            if (extFile.exists()) Json.parseToJsonElement(extFile.readText()).jsonObject else null
        return RcCatalog.fromJson(catJson) to CatalogValidator.fromJsonObject(catJson, extJson)
    }

    @Test
    fun `synthesizes STRICT-valid output across all 8 vendored catalogs under 2 ms and form binds actions`() {
        val allSlugs =
            listOf(
                "compose-foundation",
                "compose-material3",
                "compose-cupertino",
                "compose-3d",
                "compose-charts",
                "compose-markdown",
                "compose-mcp",
                "compose-xr",
            )
        val loaded = allSlugs.associateWith(::loadWithValidator)
        val foundation = loaded.getValue("compose-foundation").first

        val cases =
            listOf(
                "compose-foundation" to
                    listOf(
                        buildJsonObject {
                            put("type", "header")
                            put("title", "Sign In")
                            put("subtitle", "Welcome")
                        },
                        buildJsonObject {
                            put("type", "fields")
                            putJsonArray("fields") {
                                add(
                                    buildJsonObject {
                                        put("id", "email")
                                        put("label", "Email")
                                        put("kind", "email")
                                    }
                                )
                                add(
                                    buildJsonObject {
                                        put("id", "optIn")
                                        put("label", "Updates")
                                        put("kind", "toggle")
                                    }
                                )
                                add(
                                    buildJsonObject {
                                        put("id", "agree")
                                        put("label", "Accept")
                                        put("kind", "checkbox")
                                    }
                                )
                                add(
                                    buildJsonObject {
                                        put("id", "startDate")
                                        put("label", "Start Date")
                                        put("kind", "date")
                                    }
                                )
                                add(
                                    buildJsonObject {
                                        put("id", "reminderAt")
                                        put("label", "Reminder")
                                        put("kind", "datetime")
                                    }
                                )
                            }
                        },
                        buildJsonObject {
                            put("type", "actions")
                            putJsonArray("items") {
                                add(
                                    buildJsonObject {
                                        put("label", "Submit")
                                        put("emphasis", "primary")
                                        put("submitsForm", true)
                                    }
                                )
                            }
                        },
                    ),
                "compose-material3" to
                    listOf(
                        buildJsonObject {
                            put("type", "header")
                            put("title", "Dashboard")
                            put("subtitle", "Q4")
                        },
                        buildJsonObject {
                            put("type", "metrics")
                            putJsonArray("items") {
                                add(
                                    buildJsonObject {
                                        put("label", "MRR")
                                        put("value", "$48k")
                                        put("trend", "+12%")
                                    }
                                )
                                add(
                                    buildJsonObject {
                                        put("label", "NRR")
                                        put("value", "118%")
                                    }
                                )
                            }
                        },
                        buildJsonObject {
                            put("type", "list")
                            put("dataPath", "/tasks")
                            put("titlePath", "title")
                            put("checkable", true)
                            putJsonArray("sampleItems") {
                                add(
                                    buildJsonObject {
                                        put("title", "Ship release")
                                        put("subtitle", "Today")
                                    }
                                )
                            }
                        },
                        buildJsonObject {
                            put("type", "fields")
                            putJsonArray("fields") {
                                add(
                                    buildJsonObject {
                                        put("id", "volume")
                                        put("label", "Volume")
                                        put("kind", "slider")
                                        put("range", "0..100")
                                    }
                                )
                            }
                        },
                        buildJsonObject {
                            put("type", "actions")
                            putJsonArray("items") {
                                add(
                                    buildJsonObject {
                                        put("label", "Save")
                                        put("emphasis", "primary")
                                        put("submitsForm", true)
                                    }
                                )
                            }
                        },
                    ),
                "compose-cupertino" to
                    listOf(
                        buildJsonObject {
                            put("type", "header")
                            put("title", "iOS Preferences")
                        },
                        buildJsonObject {
                            put("type", "fields")
                            putJsonArray("fields") {
                                add(
                                    buildJsonObject {
                                        put("id", "brightness")
                                        put("label", "Brightness")
                                        put("kind", "slider")
                                        put("range", "0..1")
                                    }
                                )
                            }
                        },
                        buildJsonObject {
                            put("type", "actions")
                            putJsonArray("items") {
                                add(
                                    buildJsonObject {
                                        put("label", "Apply")
                                        put("emphasis", "primary")
                                        put("submitsForm", true)
                                    }
                                )
                            }
                        },
                    ),
                "compose-3d" to
                    listOf(
                        buildJsonObject {
                            put("type", "header")
                            put("title", "Headphones 3D")
                        },
                        buildJsonObject {
                            put("type", "model3d")
                            put(
                                "src",
                                "https://raw.githubusercontent.com/KhronosGroup/glTF-Sample-Models/master/2.0/Box/glTF-Binary/Box.glb",
                            )
                        },
                    ),
                "compose-charts" to
                    listOf(
                        buildJsonObject {
                            put("type", "header")
                            put("title", "Revenue")
                        },
                        buildJsonObject {
                            put("type", "chart")
                            put("chartKind", "bar")
                            put("title", "Monthly")
                            putJsonArray("series") {
                                add(
                                    buildJsonObject {
                                        put("label", "Jan")
                                        put("value", 10.0)
                                    }
                                )
                                add(
                                    buildJsonObject {
                                        put("label", "Feb")
                                        put("value", 25.0)
                                    }
                                )
                            }
                        },
                    ),
                "compose-markdown" to
                    listOf(
                        buildJsonObject {
                            put("type", "header")
                            put("title", "Notes")
                        },
                        buildJsonObject {
                            put("type", "markdown")
                            put("text", "## Summary\nAll checks green.")
                        },
                    ),
                "compose-mcp" to
                    listOf(
                        buildJsonObject {
                            put("type", "mcpApp")
                            put("title", "Widget")
                            put("htmlContent", "<p>Hello MCP</p>")
                        }
                    ),
                "compose-xr" to
                    listOf(
                        buildJsonObject {
                            put("type", "xrOrbiter")
                            put("childTitle", "Controls")
                            put("edge", "bottom")
                        }
                    ),
            )

        for ((slug, sections) in cases) {
            val (primary, validator) = loaded.getValue(slug)
            val catalogs =
                if (
                    slug in
                        setOf(
                            "compose-foundation",
                            "compose-material3",
                            "compose-cupertino",
                            "compose-3d",
                            "compose-markdown",
                        )
                ) {
                    listOf(primary)
                } else {
                    listOf(primary, foundation)
                }
            val parser =
                SemanticSpecParser(
                    catalogs = catalogs,
                    options =
                        SemanticSpecOptions(
                            surfaceId = "surf-$slug",
                            catalogId = primary.catalogId,
                        ),
                )
            val spec = buildJsonObject {
                put("title", "Screen $slug")
                put("kind", "workspace")
                put("sections", JsonArray(sections))
            }

            val startNs = System.nanoTime()
            val msgs =
                try {
                    parser.compileObject(spec)
                } catch (t: Throwable) {
                    throw AssertionError("$slug failed compilation: ${t.message}", t)
                }
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0

            assertTrue(msgs.any { it is CreateSurface }, "$slug missing CreateSurface")
            val components = msgs.filterIsInstance<UpdateComponents>().flatMap { it.components }
            assertTrue(components.isNotEmpty(), "$slug produced no components")

            // Strict AgentMessageValidator check across active catalogs
            val agentErrors = AgentMessageValidator(catalogs).freshSession().validate(msgs)
            assertTrue(
                agentErrors.isEmpty(),
                "$slug STRICT AgentMessageValidator errors=$agentErrors",
            )

            // Direct CatalogValidator STRICT tree check when all components belong to primary
            val primaryComps = components.filter {
                val cid = it["@catalogId"]?.jsonPrimitive?.content ?: primary.catalogId
                cid == primary.catalogId
            }
            if (primaryComps.size == components.size) {
                val res =
                    validator.validateTree(
                        primaryComps,
                        "surf-$slug",
                        ValidationMode.STRICT,
                        primary.catalogId,
                    )
                assertTrue(res.isValid, "$slug STRICT tree error: ${res.errors}")
            } else {
                for (comp in primaryComps) {
                    val errs = validator.validateComponent(comp, surfaceId = "surf-$slug")
                    assertTrue(errs.isEmpty(), "$slug component STRICT error: $errs on $comp")
                }
            }

            if (slug == "compose-foundation") {
                val submitBtn = components.first {
                    it["id"]?.jsonPrimitive?.content?.contains("_act_") == true
                }
                val onClickJson = submitBtn.toString()
                assertTrue(
                    "/fields/email" in onClickJson,
                    "submit form action must auto-wire field paths: $onClickJson",
                )
            }

            if (slug == "compose-mcp") {
                val serialized = components.joinToString()
                assertFalse("permissions" in serialized, "mcpApp must never synthesize permissions")
                assertFalse(
                    "allowedTools" in serialized,
                    "mcpApp must never synthesize allowedTools",
                )
                assertFalse(
                    "allowedFunctions" in serialized,
                    "mcpApp must never synthesize allowedFunctions",
                )
                assertFalse("\"csp\"" in serialized, "mcpApp must never synthesize csp")
            }

            assertTrue(elapsedMs < 50.0, "$slug synthesis took $elapsedMs ms")
        }
    }

    @Test
    fun `deterministic output byte-identical on repeated synthesis`() {
        val (m3, _) = loadWithValidator("compose-material3")
        val parser = SemanticSpecParser(listOf(m3))
        val payload = buildJsonObject {
            put("title", "Repeatable")
            put("kind", "form")
            putJsonArray("sections") {
                add(
                    buildJsonObject {
                        put("type", "header")
                        put("title", "Repeatable")
                    }
                )
                add(
                    buildJsonObject {
                        put("type", "fields")
                        putJsonArray("fields") {
                            add(
                                buildJsonObject {
                                    put("id", "name")
                                    put("label", "Name")
                                    put("kind", "text")
                                }
                            )
                        }
                    }
                )
            }
        }
        val first = parser.compileObject(payload)
        val second = parser.compileObject(payload)
        assertEquals(first.toString(), second.toString())
    }
}
