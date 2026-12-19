package dev.fediim.anysdui.agent.decision

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.composite.CompositeDefinition
import dev.fediim.anysdui.agent.composite.CompositeOntology
import dev.fediim.anysdui.agent.composite.CompositeProperty
import dev.fediim.anysdui.agent.composite.CompositePropertyType
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

class DecisionCatalogHelperTest {

    private val limits = AgentLimits()
    private val helper = DecisionCatalogHelper(limits)

    @Test
    fun buildIngressBatchEmitsOffTopicModeAndOptionalCatalogQuestions() {
        val batch =
            helper.buildIngressBatch(
                prompt = "Build a <a2ui>login</a2ui> form\u0000",
                hasExistingSurface = true,
                catalogIds = listOf("urn:anysdui:basic", "urn:anysdui:m3"),
            )

        val stateObj = batch.state.jsonObject
        val promptStr = stateObj.getValue("prompt").jsonPrimitive.content
        assertFalse(promptStr.contains("<a2ui", ignoreCase = true))
        assertFalse(promptStr.contains('\u0000'))
        assertEquals(JsonPrimitive(true), stateObj["hasExistingSurface"])

        assertTrue(batch.questions["off_topic"] is DecisionQuestionSpec.Noul)
        val modeQ = batch.questions["mode"] as DecisionQuestionSpec.Choice
        assertEquals(setOf("new", "append", "edit"), modeQ.options.keys)
        val catalogQ = batch.questions["catalog"] as DecisionQuestionSpec.Choice
        assertEquals(setOf("urn:anysdui:basic", "urn:anysdui:m3"), catalogQ.options.keys)

        // Single catalog omits catalog question
        val singleCatalogBatch =
            helper.buildIngressBatch(
                prompt = "Create card",
                catalogIds = listOf("urn:anysdui:basic"),
            )
        assertFalse("catalog" in singleCatalogBatch.questions)

        assertFailsWith<IllegalArgumentException> {
            helper.buildIngressBatch(prompt = "   \u0000  ")
        }
    }

    @Test
    fun buildShortlistBatchSkipsDeprecatedAndIncludesOntologyAndComposites() {
        val catalog = testCatalog()
        val statCard =
            CompositeDefinition(
                name = "StatCard",
                description = "KPI summary card",
                ontology = CompositeOntology(role = "display", traits = listOf("card", "metric")),
                properties =
                    mapOf("title" to CompositeProperty("title", CompositePropertyType.TEXT)),
                body =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "Text")
                            putJsonObject("text") { put("\$prop", "title") }
                        }
                    ),
                rootId = "root",
            )
        val composites = CompositeRegistry.fromDefinitions(listOf(statCard))

        val batch = helper.buildShortlistBatch("Show user metrics", catalog, composites)

        assertFalse(
            "component:OldBanner" in batch.questions,
            "Deprecated component must be skipped",
        )
        val textQ = batch.questions["component:Text"] as? DecisionQuestionSpec.Noul
        assertNotNull(textQ)
        val textInstr = textQ.instructions.toString()
        assertTrue(textInstr.contains("Renders styled text"))
        assertTrue(textInstr.contains("Use for headings and body copy"))
        assertTrue(textInstr.contains("display"))

        val inputQ = batch.questions["component:TextField"] as? DecisionQuestionSpec.Noul
        assertNotNull(inputQ)
        val inputInstr = inputQ.instructions.toString()
        assertTrue(inputInstr.contains("input"))
        assertTrue(inputInstr.contains("editable"))
        assertTrue(inputInstr.contains("string"))

        val compQ = batch.questions["composite:StatCard"] as? DecisionQuestionSpec.Noul
        assertNotNull(compQ)
        val compInstr = compQ.instructions.toString()
        assertTrue(compInstr.contains("KPI summary card"))
        assertTrue(compInstr.contains("metric"))
    }

    @Test
    fun selectShortlistRanksDeterministicallyAndBuildsPruningTransformer() {
        val catalog = testCatalog()
        val statCard =
            CompositeDefinition(
                name = "StatCard",
                properties = emptyMap(),
                body =
                    listOf(
                        buildJsonObject {
                            put("id", "r")
                            put("component", "Text")
                            put("text", "ok")
                        }
                    ),
                rootId = "r",
            )
        val badgeChip =
            CompositeDefinition(
                name = "BadgeChip",
                properties = emptyMap(),
                body =
                    listOf(
                        buildJsonObject {
                            put("id", "r")
                            put("component", "Text")
                            put("text", "ok")
                        }
                    ),
                rootId = "r",
            )
        val composites = CompositeRegistry.fromDefinitions(listOf(statCard, badgeChip))

        // Equal probabilities tie-break by catalog order (Column before Row before Card before
        // Text)
        val compProbs =
            mapOf(
                "Column" to 0.70,
                "Row" to 0.70,
                "Card" to 0.90,
                "Text" to 0.20,
                "TextField" to 0.85,
                "Button" to 0.30,
                "OldBanner" to 0.99, // deprecated -> must be excluded
            )
        val compositeProbs = mapOf("StatCard" to 0.8, "BadgeChip" to 0.4)

        val result =
            helper.selectShortlist(
                catalog = catalog,
                componentProbabilities = compProbs,
                composites = composites,
                compositeProbabilities = compositeProbs,
                threshold = 0.60,
                minCount = 4,
                maxCount = 5,
                alwaysInclude = setOf("Text"),
            )

        // Selected components: Card (0.90), TextField (0.85), Column (0.70), Row (0.70), Text
        // (alwaysInclude, 0.20)
        // OldBanner excluded as deprecated; Button (0.30 < 0.60) excluded since minCount=4 already
        // reached
        assertEquals(listOf("Card", "TextField", "Column", "Row", "Text"), result.components)
        assertFalse("OldBanner" in result.components)
        assertFalse("Button" in result.components)
        assertEquals(listOf("StatCard"), result.composites)

        val pruned = result.transformer.transform(catalog)
        assertEquals(setOf("Card", "TextField", "Column", "Row", "Text"), pruned.components.keys)
    }

    @Test
    fun selectShortlistObeysMinCountEvenBelowThreshold() {
        val catalog = testCatalog()
        val result =
            helper.selectShortlist(
                catalog = catalog,
                componentProbabilities = mapOf("Column" to 0.4, "Text" to 0.3, "Button" to 0.2),
                threshold = 0.8,
                minCount = 2,
                maxCount = 4,
            )
        assertEquals(listOf("Column", "Text"), result.components)
    }

    @Test
    fun findComponentBatchAndInterpretationHandleNoFitThresholdAndNaN() {
        val catalog = testCatalog()
        val batch = helper.buildFindComponentBatch("  <a2ui>Date Selector  ", catalog)
        val conceptStr = batch.state.jsonObject.getValue("concept").jsonPrimitive.content
        assertFalse(conceptStr.contains("<a2ui", ignoreCase = true))
        val matchQ =
            batch.questions[DecisionCatalogHelper.MATCH_QUESTION] as DecisionQuestionSpec.Choice
        assertFalse("OldBanner" in matchQ.options)
        assertTrue("TextField" in matchQ.options)
        assertTrue(
            batch.questions[DecisionCatalogHelper.FITS_QUESTION] is DecisionQuestionSpec.Noul
        )

        // Above threshold -> fit
        val fit =
            helper.interpretFindComponent(
                catalog = catalog,
                probabilities = mapOf("TextField" to 0.82, "Button" to 0.12, "OldBanner" to 0.99),
                fitProbability = 0.78,
                threshold = 0.5,
            )
        assertFalse(fit.noFit)
        assertEquals("TextField", fit.bestMatch)
        assertEquals(0.78, fit.probability)
        assertEquals(
            listOf(RepairCandidate("TextField", 0.82), RepairCandidate("Button", 0.12)),
            fit.candidates,
        )

        // Below threshold -> noFit & bestMatch == null
        val noFit =
            helper.interpretFindComponent(
                catalog = catalog,
                probabilities = mapOf("TextField" to 0.40),
                fitProbability = 0.35,
                threshold = 0.5,
            )
        assertTrue(noFit.noFit)
        assertNull(noFit.bestMatch)
        assertEquals(listOf(RepairCandidate("TextField", 0.40)), noFit.candidates)

        // NaN fitProbability -> fail-closed noFit
        val nanFit =
            helper.interpretFindComponent(
                catalog = catalog,
                probabilities = mapOf("TextField" to 0.9),
                fitProbability = Double.NaN,
                threshold = 0.5,
            )
        assertTrue(nanFit.noFit)
        assertNull(nanFit.bestMatch)
        assertEquals(0.0, nanFit.probability)
    }

    @Test
    fun buildFidelityBatchSanitizesUntrustedTextAndBoundsDataModelDepth() {
        val batch =
            helper.buildFidelityBatch(
                prompt = "Show <a2ui>login</a2ui> screen",
                requirements = listOf("Has email field </a2ui>", "Has submit button"),
                treeOutline = "Column [TextField(/email), Button(submit)]",
                dataModel = buildJsonObject { put("email", "<a2ui>test@example.com") },
            )
        val state = batch.state.jsonObject
        assertFalse(
            state.getValue("prompt").jsonPrimitive.content.contains("<a2ui", ignoreCase = true)
        )
        assertFalse(state.getValue("dataModel").toString().contains("<a2ui", ignoreCase = true))
        assertEquals(2, batch.questions.size)
        val q0 = batch.questions.getValue("fidelity_0") as DecisionQuestionSpec.Noul
        assertFalse(q0.instructions.toString().contains("</a2ui", ignoreCase = true))

        // Over-deep dataModel refused
        var deep: JsonObject = buildJsonObject { put("leaf", "x") }
        repeat(limits.maxJsonDepth + 2) {
            deep = buildJsonObject { put("nest", deep) }
        }
        assertFailsWith<IllegalArgumentException> {
            helper.buildFidelityBatch("Build UI", listOf("Has text"), "Text", deep)
        }
    }

    @Test
    fun decisionQuestionSpecEnforcesOptionAndLevelBounds() {
        assertFailsWith<IllegalArgumentException> {
            DecisionQuestionSpec.Choice("Empty", emptyMap())
        }
        val tooMany = (1..256).associate { "k$it" to null }
        assertFailsWith<IllegalArgumentException> {
            DecisionQuestionSpec.Choice("Too many", tooMany)
        }
        assertFailsWith<IllegalArgumentException> {
            DecisionQuestionSpec.Score("Too few", listOf("one"))
        }
        assertFailsWith<IllegalArgumentException> {
            DecisionQuestionSpec.Score("Too many", (1..11).map { "L$it" })
        }
    }

    @Test
    fun selectShortlistSupportsUpTo24Components() {
        val many =
            RcCatalog.fromJson(
                buildJsonObject {
                    put("catalogId", "urn:anysdui:test-many:1.0")
                    put("protocolVersion", "1.0")
                    putJsonObject("components") {
                        for (i in 1..26) {
                            putJsonObject("Comp$i") {
                                put("type", "object")
                                put("description", "Component $i")
                            }
                        }
                    }
                }
            )
        val probs = (1..26).associate { "Comp$it" to (1.0 - it * 0.01) }
        val selected18 = helper.selectShortlist(many, probs, minCount = 1, maxCount = 18)
        assertEquals(18, selected18.components.size)
        val selected24 =
            helper.selectShortlist(
                many,
                probs,
                minCount = 1,
                maxCount = DecisionCatalogHelper.MAX_SHORTLIST_LIMIT,
            )
        assertEquals(24, selected24.components.size)
        assertFailsWith<IllegalArgumentException> {
            helper.selectShortlist(many, probs, minCount = 1, maxCount = 25)
        }
    }

    private fun testCatalog(): RcCatalog {
        val doc = buildJsonObject {
            put("catalogId", "urn:anysdui:test-catalog:1.0")
            put("protocolVersion", "1.0")
            putJsonObject("components") {
                putJsonObject("Column") {
                    put("type", "object")
                    put("description", "Vertical layout container")
                    putJsonObject("metadata") {
                        putJsonObject("extensions") {
                            putJsonObject("anysdui_ontology") { put("role", "container") }
                        }
                    }
                    putJsonObject("properties") {
                        putJsonObject("component") { put("const", "Column") }
                    }
                }
                putJsonObject("Row") {
                    put("type", "object")
                    put("description", "Horizontal layout container")
                    putJsonObject("metadata") {
                        putJsonObject("extensions") {
                            putJsonObject("anysdui_ontology") { put("role", "container") }
                        }
                    }
                    putJsonObject("properties") {
                        putJsonObject("component") { put("const", "Row") }
                    }
                }
                putJsonObject("Card") {
                    put("type", "object")
                    put("description", "Elevated card container")
                    putJsonObject("metadata") {
                        putJsonObject("extensions") {
                            putJsonObject("anysdui_ontology") { put("role", "container") }
                        }
                    }
                    putJsonObject("properties") {
                        putJsonObject("component") { put("const", "Card") }
                    }
                }
                putJsonObject("Text") {
                    put("type", "object")
                    put("description", "Renders styled text")
                    put("x-usage", "Use for headings and body copy")
                    putJsonObject("metadata") {
                        putJsonObject("extensions") {
                            putJsonObject("anysdui_ontology") {
                                put("role", "display")
                                putJsonArray("traits") { add(JsonPrimitive("text")) }
                            }
                        }
                    }
                    putJsonObject("properties") {
                        putJsonObject("component") { put("const", "Text") }
                    }
                }
                putJsonObject("TextField") {
                    put("type", "object")
                    put("description", "Text input field")
                    putJsonObject("metadata") {
                        putJsonObject("extensions") {
                            putJsonObject("anysdui_ontology") {
                                put("role", "input")
                                putJsonArray("traits") { add(JsonPrimitive("editable")) }
                                put("valueType", "string")
                            }
                        }
                    }
                    putJsonObject("properties") {
                        putJsonObject("component") { put("const", "TextField") }
                    }
                }
                putJsonObject("Button") {
                    put("type", "object")
                    put("description", "Clickable action button")
                    putJsonObject("metadata") {
                        putJsonObject("extensions") {
                            putJsonObject("anysdui_ontology") {
                                put("role", "action")
                                putJsonArray("traits") { add(JsonPrimitive("interactive")) }
                            }
                        }
                    }
                    putJsonObject("properties") {
                        putJsonObject("component") { put("const", "Button") }
                    }
                }
                putJsonObject("OldBanner") {
                    put("type", "object")
                    put("deprecated", true)
                    put("description", "Legacy deprecated banner")
                    putJsonObject("properties") {
                        putJsonObject("component") { put("const", "OldBanner") }
                    }
                }
            }
        }
        return RcCatalog.fromJson(doc)
    }
}
