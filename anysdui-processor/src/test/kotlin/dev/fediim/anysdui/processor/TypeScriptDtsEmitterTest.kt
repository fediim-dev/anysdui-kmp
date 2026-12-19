@file:Suppress("OPT_IN_USAGE", "OPT_IN_USAGE_ERROR")

package dev.fediim.anysdui.processor

import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.tschuchort.compiletesting.kspArgs
import com.tschuchort.compiletesting.kspSourcesDir
import com.tschuchort.compiletesting.symbolProcessorProviders
import com.tschuchort.compiletesting.useKsp2
import dev.fediim.anysdui.processor.emit.emitTypeScriptDts
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** RG-09 T1: tests for deterministic KSP TypeScript `.d.ts` declaration emission. */
class TypeScriptDtsEmitterTest {

    private val commonTypes: JsonObject by lazy {
        val text =
            checkNotNull(javaClass.getResourceAsStream("/a2ui/common_types.json")) {
                    "a2ui/common_types.json is not on the test classpath"
                }
                .use { it.readBytes().toString(Charsets.UTF_8) }
        Json.parseToJsonElement(text).jsonObject
    }

    private fun parse(text: String): JsonObject =
        Json.parseToJsonElement(text.replace("@ref", "${'$'}ref").replace("@defs", "${'$'}defs"))
            .jsonObject

    private fun extensionTypes(slug: String = "test-catalog"): JsonObject =
        parse(
            """
            {
              "@id": "anysdui_types.$slug.json",
              "@defs": {
                "ColorRef": {"type": "string", "description": "Semantic color token."},
                "ModifierOps": {"type": "object", "properties": {"padding": {"type": "number"}}}
              }
            }
            """
                .trimIndent()
                .replace("@id", "${'$'}id")
        )

    private fun sampleCatalog(
        catalogId: String = "urn:anysdui:test-catalog",
        componentName: String = "Card",
        extraProp: String = "elevation",
    ): JsonObject =
        parse(
            """
            {
              "protocolVersion": "1.0",
              "catalogId": "$catalogId",
              "instructions": "Use components cleanly.",
              "components": {
                "$componentName": {
                  "type": "object",
                  "description": "A container card.",
                  "allOf": [
                    {"@ref": "common_types.json#/@defs/ComponentCommon"},
                    {"@ref": "common_types.json#/@defs/Checkable"},
                    {
                      "properties": {
                        "component": {"const": "$componentName"},
                        "title": {"@ref": "common_types.json#/@defs/DynamicString"},
                        "$extraProp": {"type": "number"},
                        "color": {"@ref": "anysdui_types.test-catalog.json#/@defs/ColorRef"},
                        "modifier": {"@ref": "anysdui_types.test-catalog.json#/@defs/ModifierOps"},
                        "child": {"@ref": "common_types.json#/@defs/Child"},
                        "content": {"@ref": "common_types.json#/@defs/ChildList"}
                      },
                      "required": ["component", "title"]
                    }
                  ]
                },
                "TextInput": {
                  "type": "object",
                  "description": "Editable text field.",
                  "allOf": [
                    {"@ref": "common_types.json#/@defs/ComponentCommon"},
                    {
                      "properties": {
                        "component": {"const": "TextInput"},
                        "value": {
                          "@ref": "common_types.json#/@defs/DynamicString",
                          "x-twoWay": true
                        }
                      },
                      "required": ["component", "value"]
                    }
                  ]
                },
                "SubmitButton": {
                  "type": "object",
                  "description": "Action trigger.",
                  "allOf": [
                    {"@ref": "common_types.json#/@defs/ComponentCommon"},
                    {
                      "properties": {
                        "component": {"const": "SubmitButton"},
                        "child": {"@ref": "common_types.json#/@defs/Child"},
                        "action": {"@ref": "common_types.json#/@defs/Action"}
                      },
                      "required": ["component", "action"]
                    }
                  ]
                },
                "LegacyBox": {
                  "type": "object",
                  "deprecated": true,
                  "x-deprecated-reason": "Use $componentName instead.",
                  "allOf": [
                    {"@ref": "common_types.json#/@defs/ComponentCommon"},
                    {"properties": {"component": {"const": "LegacyBox"}}, "required": ["component"]}
                  ]
                }
              }
            }
            """
                .trimIndent()
        )

    @Test
    fun `two runs produce byte identical dts output`() {
        val cat = sampleCatalog()
        val ext = extensionTypes()
        val first = emitTypeScriptDts(cat, ext, commonTypes, "test-catalog")
        val second = emitTypeScriptDts(cat, ext, commonTypes, "test-catalog")
        assertTrue(first.isNotBlank())
        assertEquals(first, second)
    }

    @Test
    fun `emits jsx intrinsics, helpers, directives, extension types, and deprecated jsdoc`() {
        val dts = emitTypeScriptDts(sampleCatalog(), extensionTypes(), commonTypes, "test-catalog")

        // Core ambient JSX and TSX helper primitives
        assertTrue("namespace JSX" in dts, dts)
        assertTrue("Element" in dts, dts)
        assertTrue("function data<" in dts || "declare function data<" in dts, dts)
        assertTrue("Role" in dts, dts)
        assertTrue("Surface" in dts, dts)
        assertTrue("Edit" in dts, dts)

        // Directives and common component props
        assertTrue("\$bind" in dts, dts)
        assertTrue("\$event" in dts, dts)
        assertTrue("\$role" in dts, dts)
        assertTrue("\$composite" in dts, dts)
        assertTrue("accessibility" in dts, dts)
        assertTrue("checks" in dts, dts)
        assertTrue("children" in dts, dts)

        // Extension types and deprecated JSDoc
        assertTrue("ColorRef" in dts, dts)
        assertTrue("ModifierOps" in dts, dts)
        assertTrue("@deprecated" in dts, dts)
        assertTrue("Use Card instead." in dts, dts)
    }

    @Test
    fun `multi-catalog declarations isolate types per catalogSlug`() {
        val dtsAlpha =
            emitTypeScriptDts(
                sampleCatalog("urn:anysdui:alpha", "Panel", "alphaWidth"),
                extensionTypes("alpha"),
                commonTypes,
                "alpha",
            )
        val dtsBeta =
            emitTypeScriptDts(
                sampleCatalog("urn:anysdui:beta", "Panel", "betaHeight"),
                extensionTypes("beta"),
                commonTypes,
                "beta",
            )

        assertNotEquals(dtsAlpha, dtsBeta)
        assertTrue("alphaWidth" in dtsAlpha && "betaHeight" !in dtsAlpha)
        assertTrue("betaHeight" in dtsBeta && "alphaWidth" !in dtsBeta)
        // Slug-scoped namespace prevents duplicate identifier clashes when loaded together
        assertTrue("alpha" in dtsAlpha.lowercase())
        assertTrue("beta" in dtsBeta.lowercase())
    }

    @Test
    fun `ksp emits slug dts and regenerates incrementally on source change`() {
        val workDir = Files.createTempDirectory("anysdui-dts-inc").toFile()
        try {
            val initialSource =
                SourceFile.kotlin(
                    "DtsComponents.kt",
                    """
                    package dev.fediim.anysdui.test

                    import androidx.compose.runtime.Composable
                    import dev.fediim.anysdui.annotations.SduiComponent

                    object DsTheme

                    @SduiComponent
                    @Composable
                    fun FirstBadge(label: String) {}
                    """
                        .trimIndent(),
                )
            val firstCompilation =
                KotlinCompilation().apply {
                    useKsp2()
                    workingDir = workDir
                    sources = listOf(initialSource)
                    symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                    inheritClassPath = true
                    kspArgs =
                        mutableMapOf(
                            "anysdui.catalogId" to "urn:anysdui:dts-inc",
                            "anysdui.catalogSlug" to "dts-inc",
                            "anysdui.libraryVersion" to "1.0.0",
                        )
                }
            val firstResult = firstCompilation.compile()
            assertEquals(KotlinCompilation.ExitCode.OK, firstResult.exitCode, firstResult.messages)

            val firstDtsFile =
                firstCompilation.kspSourcesDir.walkTopDown().firstOrNull {
                    it.name == "dts-inc.d.ts"
                }
            assertNotNull(firstDtsFile, "Expected dts-inc.d.ts to be emitted by KSP")
            val firstText = firstDtsFile.readText()
            assertTrue("FirstBadge" in firstText, firstText)

            val updatedSource =
                SourceFile.kotlin(
                    "DtsComponents.kt",
                    """
                    package dev.fediim.anysdui.test

                    import androidx.compose.runtime.Composable
                    import dev.fediim.anysdui.annotations.SduiComponent

                    object DsTheme

                    @SduiComponent
                    @Composable
                    fun FirstBadge(label: String) {}

                    @SduiComponent
                    @Composable
                    fun SecondBanner(heading: String) {}
                    """
                        .trimIndent(),
                )
            val secondCompilation =
                KotlinCompilation().apply {
                    useKsp2()
                    workingDir = workDir
                    sources = listOf(updatedSource)
                    symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                    inheritClassPath = true
                    kspArgs =
                        mutableMapOf(
                            "anysdui.catalogId" to "urn:anysdui:dts-inc",
                            "anysdui.catalogSlug" to "dts-inc",
                            "anysdui.libraryVersion" to "1.0.0",
                        )
                }
            val secondResult = secondCompilation.compile()
            assertEquals(
                KotlinCompilation.ExitCode.OK,
                secondResult.exitCode,
                secondResult.messages,
            )

            val secondDtsFile =
                secondCompilation.kspSourcesDir.walkTopDown().firstOrNull {
                    it.name == "dts-inc.d.ts"
                }
            assertNotNull(secondDtsFile, "Expected dts-inc.d.ts after incremental KSP run")
            val secondText = secondDtsFile.readText()
            assertTrue("FirstBadge" in secondText, secondText)
            assertTrue("SecondBanner" in secondText, secondText)
        } finally {
            workDir.deleteRecursively()
        }
    }

    @Test
    fun `optional tsc noEmit validates emitted declarations when tsc is installed`() {
        val tscAvailable =
            try {
                ProcessBuilder("tsc", "--version").start().waitFor() == 0
            } catch (_: Exception) {
                false
            }
        if (!tscAvailable) return

        val tempDir = Files.createTempDirectory("anysdui-dts-tsc").toFile()
        try {
            val dtsFile = File(tempDir, "test-catalog.d.ts")
            dtsFile.writeText(
                emitTypeScriptDts(sampleCatalog(), extensionTypes(), commonTypes, "test-catalog")
            )
            val tsxFile = File(tempDir, "sample.tsx")
            tsxFile.writeText(
                """
                const view = (
                  <Surface surfaceId="demo" catalogId="urn:anysdui:test-catalog">
                    <Card title="Hello">
                      <TextInput ${'$'}bind="/user/name" />
                      <SubmitButton ${'$'}event="save">
                        <Role ${'$'}role="display" />
                      </SubmitButton>
                    </Card>
                  </Surface>
                );
                """
                    .trimIndent()
            )
            val proc =
                ProcessBuilder(
                        "tsc",
                        "--noEmit",
                        "--jsx",
                        "react",
                        "--target",
                        "ES2022",
                        dtsFile.absolutePath,
                        tsxFile.absolutePath,
                    )
                    .redirectErrorStream(true)
                    .start()
            val output = proc.inputStream.bufferedReader().readText()
            assertEquals(0, proc.waitFor(), output)

            val modExt = modifierOpsExtensionTypes()
            val modDts = File(tempDir, "mod-catalog.d.ts")
            modDts.writeText(emitTypeScriptDts(sampleCatalog(), modExt, commonTypes, "mod-catalog"))

            val validModTsx = File(tempDir, "valid-mod.tsx")
            validModTsx.writeText(
                """
                const ok = (
                  <Surface surfaceId="ok" catalogId="urn:anysdui:test-catalog">
                    <Card title="Padded" modifier={[{ type: "padding", all: 8 }]} />
                  </Surface>
                );
                """
                    .trimIndent()
            )
            val validProc =
                ProcessBuilder(
                        "tsc",
                        "--noEmit",
                        "--jsx",
                        "react",
                        "--target",
                        "ES2022",
                        modDts.absolutePath,
                        validModTsx.absolutePath,
                    )
                    .redirectErrorStream(true)
                    .start()
            assertEquals(0, validProc.waitFor(), validProc.inputStream.bufferedReader().readText())

            val badModTsx = File(tempDir, "bad-mod.tsx")
            badModTsx.writeText(
                """
                const bad = (
                  <Surface surfaceId="bad" catalogId="urn:anysdui:test-catalog">
                    <Card title="Bad" modifier={[{ type: "bogusOp" }]} />
                  </Surface>
                );
                """
                    .trimIndent()
            )
            val badProc =
                ProcessBuilder(
                        "tsc",
                        "--noEmit",
                        "--jsx",
                        "react",
                        "--target",
                        "ES2022",
                        modDts.absolutePath,
                        badModTsx.absolutePath,
                    )
                    .redirectErrorStream(true)
                    .start()
            assertNotEquals(0, badProc.waitFor(), "Expected tsc to reject bogusOp modifier")
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun modifierOpsExtensionTypes(): JsonObject =
        parse(
            """
            {
              "@id": "anysdui_types.test-catalog.json",
              "@defs": {
                "ColorRef": {"type": "string"},
                "BrushRef": {"type": "object", "properties": {"type": {"const": "solid"}}, "required": ["type"]},
                "ShapeRef": {"type": "object", "properties": {"type": {"const": "circle"}}, "required": ["type"]},
                "ModifierOps": {
                  "type": "array",
                  "items": {
                    "type": "object",
                    "properties": {"type": {"type": "string"}},
                    "required": ["type"],
                    "anyOf": [
                      {"properties": {"type": {"const": "padding"}, "all": {"type": "number"}}},
                      {
                        "properties": {
                          "type": {"const": "background"},
                          "color": {"@ref": "#/@defs/ColorRef"},
                          "brush": {"@ref": "#/@defs/BrushRef"},
                          "shape": {"@ref": "#/@defs/ShapeRef"}
                        },
                        "anyOf": [{"required": ["color"]}, {"required": ["brush"]}]
                      },
                      {
                        "properties": {
                          "type": {"const": "border"},
                          "width": {"type": "number"},
                          "color": {"@ref": "#/@defs/ColorRef"},
                          "brush": {"@ref": "#/@defs/BrushRef"}
                        },
                        "required": ["width"],
                        "anyOf": [{"required": ["color"]}, {"required": ["brush"]}]
                      }
                    ]
                  }
                }
              }
            }
            """
                .trimIndent()
                .replace("@id", "${'$'}id")
        )

    @Test
    fun `emits discriminated ModifierOps local defs allOf multi-type arrays and handles edge cases`() {
        val catalog =
            parse(
                """
                {
                  "protocolVersion": "1.0",
                  "catalogId": "urn:anysdui:schema-edge",
                  "@defs": {
                    "Weight": {"type": "number"},
                    "Cycle": {"@ref": "#/@defs/Cycle"}
                  },
                  "components": {
                    "Sample": {
                      "type": "object",
                      "properties": {
                        "component": {"const": "Sample"},
                        "modifier": {"@ref": "anysdui_types.test-catalog.json#/@defs/ModifierOps"},
                        "weight": {"@ref": "#/@defs/Weight"},
                        "min": {
                          "allOf": [
                            {"@ref": "common_types.json#/@defs/DynamicString"},
                            {"if": {"type": "string"}, "then": {"format": "date"}}
                          ]
                        },
                        "camera": {"type": ["boolean", "object"]},
                        "cyclic": {"@ref": "#/@defs/Cycle"},
                        "missing": {"@ref": "#/@defs/DoesNotExist"},
                        "condOnly": {
                          "allOf": [{"if": {"type": "string"}, "then": {"format": "date"}}]
                        }
                      },
                      "required": ["component"]
                    }
                  }
                }
                """
                    .trimIndent()
            )
        val dts =
            emitTypeScriptDts(catalog, modifierOpsExtensionTypes(), commonTypes, "schema-edge")
        assertFalse("unknown | unknown" in dts, dts)
        assertTrue(
            """export type ModifierOps = ReadonlyArray<({ readonly all?: number; readonly type: "padding" }""" in
                dts,
            dts,
        )
        assertTrue(
            """{ readonly brush?: BrushRef; readonly color: ColorRef; readonly shape?: ShapeRef; readonly type: "background" }""" in
                dts,
            dts,
        )
        assertTrue(
            """{ readonly brush: BrushRef; readonly color?: ColorRef; readonly shape?: ShapeRef; readonly type: "background" }""" in
                dts,
            dts,
        )
        assertTrue(
            """{ readonly brush?: BrushRef; readonly color: ColorRef; readonly type: "border"; readonly width: number }""" in
                dts,
            dts,
        )
        assertTrue(
            """{ readonly brush: BrushRef; readonly color?: ColorRef; readonly type: "border"; readonly width: number }""" in
                dts,
            dts,
        )
        assertTrue("readonly weight?: number;" in dts, dts)
        assertTrue("readonly min?: DynamicString;" in dts, dts)
        assertTrue("readonly camera?: boolean | Record<string, unknown>;" in dts, dts)
        assertTrue("readonly cyclic?: unknown;" in dts, dts)
        assertTrue("readonly missing?: unknown;" in dts, dts)
        assertTrue("readonly condOnly?: unknown;" in dts, dts)
    }
}
