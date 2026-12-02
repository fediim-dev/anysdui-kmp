@file:Suppress("OPT_IN_USAGE", "OPT_IN_USAGE_ERROR")

package dev.fediim.anysdui.processor

import com.tschuchort.compiletesting.JvmCompilationResult
import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.tschuchort.compiletesting.kspArgs
import com.tschuchort.compiletesting.kspSourcesDir
import com.tschuchort.compiletesting.symbolProcessorProviders
import com.tschuchort.compiletesting.useKsp2
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.*
import org.junit.Test

/** MIG-05 (#333): the processor emits v1.0 catalog definitions. */
class CatalogRcFormatTest {

    private val basicFunctionNames =
        setOf(
            "required",
            "regex",
            "length",
            "numeric",
            "email",
            "formatString",
            "formatNumber",
            "formatCurrency",
            "formatDate",
            "pluralize",
            "openUrl",
            "and",
            "or",
            "not",
        )

    private val componentSource =
        SourceFile.kotlin(
            "MyComponents.kt",
            """
            package dev.fediim.anysdui.test

            import androidx.compose.runtime.Composable
            import dev.fediim.anysdui.annotations.SduiComponent

            object DsTheme

            @SduiComponent
            @Composable
            fun MyLabel(text: String) {}
            """
                .trimIndent(),
        )

    private class Compiled(val result: JvmCompilationResult, val kspDir: File) {
        fun catalog(): JsonObject {
            val file = kspDir.walkTopDown().firstOrNull { it.name == "catalog.json" }
            assertNotNull(file, "catalog.json should be generated")
            return Json.parseToJsonElement(file.readText()).jsonObject
        }

        fun typesFile(): JsonObject {
            val file =
                kspDir.walkTopDown().firstOrNull {
                    it.name.startsWith("anysdui_types.") && it.name.endsWith(".json")
                }
            assertNotNull(file, "anysdui_types.<slug>.json should be generated")
            return Json.parseToJsonElement(file.readText()).jsonObject
        }
    }

    private fun compile(
        source: SourceFile = componentSource,
        functionSets: String? = null,
    ): Compiled {
        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                            "anysdui.catalogId" to "urn:anysdui:test",
                            "anysdui.libraryVersion" to "1.0.0",
                        )
                        .also { args ->
                            if (functionSets != null) args["anysdui.functionSets"] = functionSets
                        }
            }
        return Compiled(compilation.compile(), compilation.kspSourcesDir)
    }

    private fun repoFile(relative: String): File {
        val root =
            generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
                .first { File(it, "settings.gradle.kts").isFile }
        return File(root, relative)
    }

    /** Removes every string-valued `description` key, recursively. */
    /**
     * A function entry without an `allowedCallers` of `rendererOnly`, the schema default: the
     * generated entry writes it beside `requiresUserActivation`, where a2ui-agent-sdk 0.9.0 needs
     * it.
     */
    private fun JsonElement.withoutDefaultAllowedCallers(): JsonElement =
        if (this is JsonObject && this["allowedCallers"] == JsonPrimitive("rendererOnly"))
            JsonObject(this - "allowedCallers")
        else this

    private fun JsonElement.withoutDescriptions(): JsonElement =
        when (this) {
            is JsonObject ->
                JsonObject(
                    filterNot { (key, value) ->
                        key == "description" && value is JsonPrimitive && value.isString
                    }
                        .mapValues { it.value.withoutDescriptions() }
                )
            is JsonArray -> JsonArray(map { it.withoutDescriptions() })
            else -> this
        }

    private fun JsonElement.allRefs(): List<String> =
        when (this) {
            is JsonObject ->
                entries.flatMap { (key, value) ->
                    if (key == "\$ref" && value is JsonPrimitive) listOf(value.content)
                    else value.allRefs()
                }
            is JsonArray -> flatMap { it.allRefs() }
            else -> emptyList()
        }

    @Test
    fun `catalog declares protocolVersion and only anyComponent and anyFunction defs`() {
        val compiled = compile()
        assertEquals(KotlinCompilation.ExitCode.OK, compiled.result.exitCode)
        val catalog = compiled.catalog()
        assertEquals(JsonPrimitive("1.0"), catalog["protocolVersion"])
        assertEquals(
            setOf("anyComponent", "anyFunction"),
            catalog.getValue("\$defs").jsonObject.keys,
        )
    }

    @Test
    fun `basic functions equal upstream basic catalog ignoring descriptions`() {
        val catalog = compile().catalog()
        val upstream =
            Json.parseToJsonElement(repoFile("contract/a2ui/basic_catalog.json").readText())
                .jsonObject
                .getValue("functions")
                .jsonObject
        val functions = catalog.getValue("functions").jsonObject
        assertEquals(basicFunctionNames, upstream.keys)
        basicFunctionNames.forEach { name ->
            assertEquals(
                upstream.getValue(name).withoutDescriptions(),
                functions.getValue(name).withoutDefaultAllowedCallers().withoutDescriptions(),
                "function '$name' must match upstream's basic-catalog definition",
            )
        }
    }

    @Test
    fun `functions use v1 metadata`() {
        val catalog = compile().catalog()
        val functions = catalog.getValue("functions").jsonObject
        assertEquals(basicFunctionNames + setOf("setTheme", "setThemeMode"), functions.keys)
        functions.forEach { (name, definition) ->
            val obj = definition.jsonObject
            assertNull(obj["callableFrom"], "$name must not carry callableFrom")
            assertNull(
                obj["unevaluatedProperties"],
                "$name must not carry a function-level unevaluatedProperties",
            )
            assertNotNull(obj["returnType"], "$name must declare returnType")
            assertTrue(
                obj["description"]?.jsonPrimitive?.content.orEmpty().isNotBlank(),
                "$name must be described",
            )
        }
        val openUrl = functions.getValue("openUrl").jsonObject
        assertEquals(JsonPrimitive(true), openUrl["requiresUserActivation"])
        assertEquals(
            JsonPrimitive("rendererOnly"),
            openUrl["allowedCallers"],
            "a user-activation function names rendererOnly: the agent SDK refuses an absent one",
        )
        listOf("setTheme", "setThemeMode").forEach { name ->
            assertEquals(
                JsonPrimitive("agentOnly"),
                functions.getValue(name).jsonObject["allowedCallers"],
            )
            // Explicit false: the v1.0 schema's user-activation `if` otherwise matches an absent
            // key.
            assertEquals(
                JsonPrimitive(false),
                functions.getValue(name).jsonObject["requiresUserActivation"],
            )
        }
        val oneOf =
            catalog
                .getValue("\$defs")
                .jsonObject
                .getValue("anyFunction")
                .jsonObject
                .getValue("oneOf")
                .jsonArray
        assertEquals(
            functions.keys.sorted().map { "#/functions/$it" },
            oneOf.map { it.jsonObject.getValue("\$ref").jsonPrimitive.content },
        )
    }

    @Test
    fun `theme functions keep their argument schemas`() {
        val functions = compile().catalog().getValue("functions").jsonObject
        fun args(name: String) =
            functions
                .getValue(name)
                .jsonObject
                .getValue("properties")
                .jsonObject
                .getValue("args")
                .jsonObject
                .withoutDescriptions()

        val expectedSetTheme =
            Json.parseToJsonElement(
                """
                {
                  "type": "object",
                  "properties": {
                    "theme": { "${'$'}ref": "anysdui_types.test.json#/${'$'}defs/ThemeSpec" },
                    "surfaceId": { "type": "string" }
                  },
                  "required": ["theme"],
                  "unevaluatedProperties": false
                }
                """
                    .trimIndent()
            )
        assertEquals(expectedSetTheme, args("setTheme"))

        val expectedSetThemeMode =
            Json.parseToJsonElement(
                """
                {
                  "type": "object",
                  "properties": {
                    "mode": { "type": "string", "enum": ["light", "dark", "system"] },
                    "surfaceId": { "type": "string" }
                  },
                  "required": ["mode"],
                  "unevaluatedProperties": false
                }
                """
                    .trimIndent()
            )
        assertEquals(expectedSetThemeMode, args("setThemeMode"))
    }

    @Test
    fun `functionSets model3d adds UAX31 camera functions`() {
        val model3dNames = setOf("model3d_resetCamera", "model3d_frameContent", "model3d_setCamera")
        val with = compile(functionSets = "model3d")
        assertEquals(KotlinCompilation.ExitCode.OK, with.result.exitCode)
        val functions = with.catalog().getValue("functions").jsonObject
        assertTrue(functions.keys.containsAll(model3dNames))
        model3dNames.forEach { name ->
            val definition = functions.getValue(name).jsonObject
            assertEquals(JsonPrimitive("agentOnly"), definition["allowedCallers"])
            assertEquals(JsonPrimitive("void"), definition["returnType"])
            assertEquals(JsonPrimitive(false), definition["requiresUserActivation"])
            val args = definition.getValue("properties").jsonObject.getValue("args").jsonObject
            assertEquals(
                listOf("componentId"),
                args.getValue("required").jsonArray.map { it.jsonPrimitive.content },
            )
        }
        assertTrue(
            functions.keys.none { it.contains('.') },
            "function names must be UAX #31 identifiers",
        )

        val without = compile().catalog().getValue("functions").jsonObject
        assertTrue(without.keys.none { it.startsWith("model3d") })
    }

    @Test
    fun `unknown functionSets entry fails compilation`() {
        val compiled = compile(functionSets = "model3d, charts")
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, compiled.result.exitCode)
        assertTrue(
            compiled.result.messages.contains(
                "Unknown anysdui.functionSets entries charts; known sets: mcp, model3d"
            )
        )
    }

    @Test
    fun `deprecated component emits x-deprecated-reason`() {
        val source =
            SourceFile.kotlin(
                "MyComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent

                object DsTheme

                @Deprecated("Use MyLabel instead.")
                @SduiComponent
                @Composable
                fun MyOldLabel(text: String) {}

                @SduiComponent
                @Composable
                fun MyLabel(text: String) {}
                """
                    .trimIndent(),
            )
        val compiled = compile(source)
        assertEquals(KotlinCompilation.ExitCode.OK, compiled.result.exitCode)
        val components = compiled.catalog().getValue("components").jsonObject
        val old = components.getValue("MyOldLabel").jsonObject
        assertEquals(JsonPrimitive(true), old["deprecated"])
        assertEquals(JsonPrimitive("Use MyLabel instead."), old["x-deprecated-reason"])
        val current = components.getValue("MyLabel").jsonObject
        assertFalse("deprecated" in current)
        assertFalse("x-deprecated-reason" in current)
    }

    @Test
    fun `deprecated component with a blank message fails compilation`() {
        val source =
            SourceFile.kotlin(
                "MyComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent

                object DsTheme

                @Deprecated(" ")
                @SduiComponent
                @Composable
                fun MyOldLabel(text: String) {}
                """
                    .trimIndent(),
            )
        val compiled = compile(source)
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, compiled.result.exitCode)
        assertTrue(
            compiled.result.messages.contains(
                "Deprecated SDUI component 'MyOldLabel' needs a non-blank @Deprecated message"
            )
        )
    }

    @Test
    fun `catalog and extension profile use relative common_types refs`() {
        val compiled = compile()
        val refs = compiled.catalog().allRefs() + compiled.typesFile().allRefs()
        assertTrue(refs.isNotEmpty())
        assertTrue(
            refs.none { it.startsWith("https://a2ui.org/") },
            "absolute a2ui.org refs remain: ${refs.filter { it.startsWith("https://") }}",
        )
        val clickableAction = compiled.typesFile().getValue("\$defs").allRefs()
        assertTrue(
            "common_types.json#/\$defs/Action" in clickableAction,
            "ModifierOps clickable.action must reference common_types relatively",
        )
    }
}
