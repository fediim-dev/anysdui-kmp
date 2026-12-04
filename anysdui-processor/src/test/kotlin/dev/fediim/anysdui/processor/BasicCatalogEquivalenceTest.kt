@file:Suppress("OPT_IN_USAGE", "OPT_IN_USAGE_ERROR")

package dev.fediim.anysdui.processor

import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.tschuchort.compiletesting.kspArgs
import com.tschuchort.compiletesting.kspSourcesDir
import com.tschuchort.compiletesting.symbolProcessorProviders
import com.tschuchort.compiletesting.useKsp2
import dev.fediim.anysdui.contract.A2uiSchemas
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.serialization.json.*
import org.junit.Test

/**
 * BAS-01 (#338): the `a2ui-basic` schema style emits component schemas equal to upstream's basic
 * catalog.
 */
class BasicCatalogEquivalenceTest {

    private val catalogId = "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"

    // The fixture has no package or import lines, so the processor's Compose import guard never
    // sees one.
    private val header =
        """
        package dev.fediim.anysdui.test

        import androidx.compose.runtime.Composable
        import kotlinx.serialization.json.JsonArray
        import kotlinx.serialization.json.JsonElement
        import dev.fediim.anysdui.annotations.*

        """
            .trimIndent()

    private val kspDir: File by lazy {
        val fixture =
            File(
                A2uiSchemas.repoRoot,
                "anysdui-processor/src/test/resources/basic-catalog-source/BasicCatalog.kt",
            )
        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources =
                    listOf(SourceFile.kotlin("BasicCatalog.kt", header + "\n" + fixture.readText()))
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogSlug" to "compose-basic",
                        "anysdui.schemaStyle" to "a2ui-basic",
                    )
            }
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        compilation.kspSourcesDir
    }

    private fun emittedCatalogText(): String {
        val file = kspDir.walkTopDown().firstOrNull { it.name == "catalog.json" }
        assertNotNull(file, "catalog.json should be generated")
        return file.readText()
    }

    /**
     * Drops string-valued `description` and every `x-*` key at any depth; the spec's equivalence
     * ignores them.
     */
    private fun JsonElement.normalised(): JsonElement =
        when (this) {
            is JsonObject ->
                JsonObject(
                    filterNot { (key, value) ->
                        key.startsWith("x-") ||
                            (key == "description" && value is JsonPrimitive && value.isString)
                    }
                        .mapValues { it.value.normalised() }
                )
            is JsonArray -> JsonArray(map { it.normalised() })
            else -> this
        }

    @Test
    fun `emitted components equal the upstream basic catalog`() {
        val emitted = Json.parseToJsonElement(emittedCatalogText()).jsonObject
        val upstream =
            Json.parseToJsonElement(File(A2uiSchemas.specDir, "basic_catalog.json").readText())
                .jsonObject
        val upstreamComponents = upstream.getValue("components").jsonObject
        val emittedComponents = emitted.getValue("components").jsonObject

        assertEquals(catalogId, emitted.getValue("catalogId").jsonPrimitive.content)
        assertNotNull(
            kspDir.walkTopDown().firstOrNull { it.name == "anysdui_types.compose-basic.json" },
            "the types file is named by anysdui.catalogSlug",
        )
        assertEquals(upstreamComponents.keys, emittedComponents.keys)
        upstreamComponents.forEach { (name, schema) ->
            assertEquals(
                schema.normalised(),
                emittedComponents.getValue(name).normalised(),
                "component $name",
            )
        }
    }

    @Test
    fun `emitted catalog validates against the pinned catalog definition`() {
        assertEquals(emptyList(), A2uiSchemas.validateCatalog(emittedCatalogText()))
    }
}
