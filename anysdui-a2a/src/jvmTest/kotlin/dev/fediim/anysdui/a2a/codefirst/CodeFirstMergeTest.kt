package dev.fediim.anysdui.a2a.codefirst

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.contract.A2uiSchemas
import dev.fediim.anysdui.protocol.A2uiPrettyJson
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.codefirst.CodeFirstCatalog
import dev.fediim.anysdui.runtime.codefirst.CodeFirstComponent
import dev.fediim.anysdui.runtime.codefirst.componentsRenderedBy
import dev.fediim.anysdui.validation.catalog.RcCatalog
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** #1447: the basic catalog merged with a code-first component under a new catalog id. */
class CodeFirstMergeTest {

    private val basicDocument: JsonObject =
        A2uiPrettyJson.parseToJsonElement(
                File(A2uiSchemas.repoRoot, "contract/catalogs/compose-foundation-catalog.json")
                    .readText()
            )
            .jsonObject

    private val merged = mergedCatalog(basicDocument)

    private fun refs(element: JsonElement): List<String> =
        when (element) {
            is JsonObject ->
                element.flatMap { (key, value) ->
                    if (key == "\$ref" && value is JsonPrimitive) listOf(value.content)
                    else refs(value)
                }
            is JsonArray -> element.flatMap { refs(it) }
            else -> emptyList()
        }

    @Test
    fun documentHoldsEveryBasicComponentAndBadgeWithNoExternalRef() {
        val basicKeys = basicDocument.getValue("components").jsonObject.keys
        val keys = merged.document.getValue("components").jsonObject.keys
        assertEquals(basicKeys + "Badge", keys)
        RcCatalog.fromJson(merged.document, protocolVersion = "1.0")
        for (ref in refs(merged.document)) {
            assertTrue(
                ref.startsWith("#") ||
                    ref.startsWith("common_types.json") ||
                    ref.startsWith("anysdui_types."),
                "external \$ref $ref",
            )
        }
    }

    @Test
    fun aBasicTextAndABadgeShareOneSurface() {
        val host = surfaceHostFor(merged)
        host.apply(
            CreateSurface(
                "s",
                merged.catalogId,
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "Column")
                            put(
                                "children",
                                buildJsonArray {
                                    add(JsonPrimitive("t"))
                                    add(JsonPrimitive("b"))
                                },
                            )
                        },
                        buildJsonObject {
                            put("id", "t")
                            put("component", "Text")
                            put("text", "Basic text")
                        },
                        buildJsonObject {
                            put("id", "b")
                            put("component", "Badge")
                            put("label", "Custom badge")
                        },
                    ),
            )
        )
        val scene =
            ImageComposeScene(400, 400, Density(1f), Dispatchers.Unconfined) {
                SduiSurface(host, "s", merged)
            }
        try {
            scene.render(0)
            scene.render(16_000_000)
            val texts =
                scene.semanticsOwners
                    .flatMap { it.getAllSemanticsNodes(mergingEnabled = false) }
                    .flatMap { it.texts() }
            assertTrue("Basic text" in texts && "Custom badge" in texts, texts.toString())
        } finally {
            scene.close()
        }
    }

    @Test
    fun theGuidePreviewDrawsItsGreeting() {
        val scene =
            ImageComposeScene(400, 400, Density(1f), Dispatchers.Unconfined) { GreetingPreview() }
        try {
            scene.render(0)
            scene.render(16_000_000)
            val texts =
                scene.semanticsOwners
                    .flatMap { it.getAllSemanticsNodes(mergingEnabled = false) }
                    .flatMap { it.texts() }
            assertTrue("Hello" in texts, texts.toString())
        } finally {
            scene.close()
        }
    }

    @Test
    fun aCodeFirstTextClashesWithTheBasicText() {
        val basic = RcCatalog.fromJson(basicDocument, protocolVersion = "1.0")
        val message =
            assertFailsWith<IllegalArgumentException> {
                    CodeFirstCatalog(
                        "urn:example:clash",
                        basic.componentsRenderedBy(ComposeFoundationRenderer) +
                            CodeFirstComponent("Text", "Clash.", emptyList()) { _, _ -> },
                    )
                }
                .message
                .orEmpty()
        assertTrue("'Text'" in message, message)
    }

    @Test
    fun documentEqualsTheGolden() {
        val golden = File(A2uiSchemas.repoRoot, "contract/code-first/merged-sample-catalog.json")
        val actual = A2uiPrettyJson.encodeToString(JsonObject.serializer(), merged.document) + "\n"
        val expected = if (golden.isFile) golden.readText() else ""
        assertTrue(
            expected == actual,
            "golden ${golden} differs; expected text is:\n<<<\n$actual>>>",
        )
    }

    private fun SemanticsNode.texts(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            children.flatMap { it.texts() }
}
