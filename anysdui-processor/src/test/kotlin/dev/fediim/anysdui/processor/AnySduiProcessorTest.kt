@file:Suppress("OPT_IN_USAGE", "OPT_IN_USAGE_ERROR")

package dev.fediim.anysdui.processor

import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.tschuchort.compiletesting.kspArgs
import com.tschuchort.compiletesting.kspSourcesDir
import com.tschuchort.compiletesting.symbolProcessorProviders
import com.tschuchort.compiletesting.useKsp2
import dev.fediim.anysdui.processor.emit.buildCatalogBundle
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.*
import org.junit.Test

class AnySduiProcessorTest {

    @Test
    fun `test successful discovery of annotated composable`() {
        val source =
            SourceFile.kotlin(
                "MyComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent

                object DsTheme

                @SduiComponent
                @Composable
                fun DsTextComponent() {}
                """
                    .trimIndent(),
            )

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
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)
        assertTrue(result.messages.contains("AnySDUI Discovered Components: DsTextComponent"))
        assertTrue(result.messages.contains("AnySDUI Catalog ID: urn:anysdui:test"))
    }

    @Test
    fun `test non-composable function with SduiComponent fails`() {
        val source =
            SourceFile.kotlin(
                "MyComponents.kt",
                """
                package dev.fediim.anysdui.test

                import dev.fediim.anysdui.annotations.SduiComponent

                @SduiComponent
                fun InvalidComponent() {}
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode)
        assertTrue(
            result.messages.contains(
                "Function must be annotated with @Composable to be an SDUI component"
            )
        )
    }

    @Test
    fun `test duplicate name collision fails`() {
        val source =
            SourceFile.kotlin(
                "MyComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent

                object DsTheme

                @SduiComponent(name = "DsButton")
                @Composable
                fun PrimaryButton() {}

                @SduiComponent(name = "DsButton")
                @Composable
                fun SecondaryButton() {}
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode)
        assertTrue(
            result.messages.contains(
                "Duplicate SDUI component name 'DsButton' resolved from multiple functions"
            )
        )
    }

    @Test
    fun `test catalog json generation`() {
        val source =
            SourceFile.kotlin(
                "MyComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault

                object DsTheme

                enum class MyEnum {
                    FIRST_VALUE, SECOND_VALUE
                }

                @SduiComponent
                @Composable
                fun MyButton(
                    text: String,
                    @SduiDefault("true")
                    enabled: Boolean = true,
                    @SduiDefault("10")
                    count: Int = 10,
                    @SduiDefault("MyEnum.SECOND_VALUE")
                    variant: MyEnum = MyEnum.SECOND_VALUE
                ) {}
                """
                    .trimIndent(),
            )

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
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)

        // Find catalog.json
        val kspDir = compilation.kspSourcesDir
        val catalogFile = kspDir.walkTopDown().firstOrNull { it.name == "catalog.json" }
        kotlin.test.assertNotNull(catalogFile, "catalog.json should be generated")

        val expectedJson =
            """
            {
              "${'$'}schema": "https://json-schema.org/draft/2020-12/schema",
              "protocolVersion": "1.0",
              "catalogId": "urn:anysdui:test:1.0.0",
              "instructions": "Use layout containers (Row, Column, Card) to organize components. Bind dynamic properties using RFC 6901 JSON pointers.",
              "components": {
                "MyButton": {
                  "allOf": [
                    {
                      "${'$'}ref": "common_types.json#/${'$'}defs/ComponentCommon"
                    },
                    {
                      "properties": {
                        "component": {
                          "const": "MyButton"
                        },
                        "count": {
                          "${'$'}ref": "common_types.json#/${'$'}defs/DynamicNumber",
                          "default": 10,
                          "x-default": "10"
                        },
                        "enabled": {
                          "${'$'}ref": "common_types.json#/${'$'}defs/DynamicBoolean",
                          "default": true,
                          "x-default": "true"
                        },
                        "text": {
                          "${'$'}ref": "common_types.json#/${'$'}defs/DynamicString"
                        },
                        "variant": {
                          "default": "secondValue",
                          "enum": [
                            "firstValue",
                            "secondValue"
                          ],
                          "x-default": "MyEnum.SECOND_VALUE"
                        }
                      },
                      "required": [
                        "component",
                        "text"
                      ]
                    }
                  ],
                  "metadata": {
                    "extensions": {
                      "anysdui_ontology": {
                        "paramOrder": [
                          "text",
                          "enabled",
                          "count",
                          "variant"
                        ],
                        "role": "display",
                        "traits": []
                      }
                    }
                  },
                  "type": "object",
                  "unevaluatedProperties": false,
                  "x-stateSupport": [
                    "disabled"
                  ]
                }
              },
              "${'$'}defs": {
                "anyComponent": {
                  "oneOf": [
                    {
                      "${'$'}ref": "#/components/MyButton"
                    }
                  ]
                }
              }
            }
            """
                .trimIndent()

        // `functions` and `$defs.anyFunction` are covered by CatalogRcFormatTest.
        val expectedElement = Json.parseToJsonElement(expectedJson)
        val catalogContent = catalogFile.readText()
        val actualCatalog = Json.parseToJsonElement(catalogContent).jsonObject
        val actualDefs = actualCatalog.getValue("${'$'}defs").jsonObject
        assertEquals(setOf("anyComponent", "anyFunction"), actualDefs.keys)
        val actualElement =
            JsonObject(
                actualCatalog - "functions" +
                    ("${'$'}defs" to JsonObject(actualDefs - "anyFunction"))
            )
        assertEquals(expectedElement, actualElement)

        val typesFile = kspDir.walkTopDown().firstOrNull { it.name == "anysdui_types.test.json" }
        kotlin.test.assertNotNull(typesFile, "anysdui_types.test.json should be generated")
        val typesElement = Json.parseToJsonElement(typesFile.readText()).jsonObject
        assertEquals(
            JsonPrimitive("https://json-schema.org/draft/2020-12/schema"),
            typesElement["${'$'}schema"],
        )
        assertEquals(JsonPrimitive("anysdui_types.test.json"), typesElement["${'$'}id"])
        val modifierOps = typesElement["${'$'}defs"]?.jsonObject?.get("ModifierOps")?.jsonObject
        kotlin.test.assertNotNull(modifierOps)
        val paddingBranch =
            modifierOps["items"]
                ?.jsonObject
                ?.get("anyOf")
                ?.jsonArray
                ?.firstOrNull {
                    it.jsonObject["properties"]
                        ?.jsonObject
                        ?.get("type")
                        ?.jsonObject
                        ?.get("const")
                        ?.jsonPrimitive
                        ?.content == "padding"
                }
                ?.jsonObject
        kotlin.test.assertNotNull(
            paddingBranch,
            "padding branch should be present in ModifierOps anyOf",
        )
        val paddingProps = paddingBranch["properties"]?.jsonObject?.keys
        val expectedPaddingKeys =
            setOf("type", "all", "horizontal", "vertical", "start", "top", "end", "bottom")
        assertEquals(expectedPaddingKeys, paddingProps)
        assertEquals(
            false,
            paddingBranch["additionalProperties"]?.jsonPrimitive?.booleanOrNull,
            "padding branch must set additionalProperties: false",
        )
        val desc = paddingBranch["description"]?.jsonPrimitive?.content
        kotlin.test.assertTrue(
            desc != null &&
                desc.contains("Precedence: all, then horizontal / vertical, then per-side")
        )

        // #1366: the graphicsLayer branch, and the description of the linearGradient angle.
        val graphicsLayerBranch =
            modifierOps["items"]
                ?.jsonObject
                ?.get("anyOf")
                ?.jsonArray
                ?.firstOrNull {
                    it.jsonObject["properties"]
                        ?.jsonObject
                        ?.get("type")
                        ?.jsonObject
                        ?.get("const")
                        ?.jsonPrimitive
                        ?.content == "graphicsLayer"
                }
                ?.jsonObject
        kotlin.test.assertNotNull(graphicsLayerBranch, "graphicsLayer branch in ModifierOps anyOf")
        val layerProps = graphicsLayerBranch["properties"]!!.jsonObject
        assertEquals(
            setOf(
                "type",
                "scaleX",
                "scaleY",
                "rotationX",
                "rotationY",
                "rotationZ",
                "translationX",
                "translationY",
                "alpha",
                "shadowElevation",
                "ambientShadowColor",
                "spotShadowColor",
                "cameraDistance",
                "transformOriginX",
                "transformOriginY",
                "shape",
                "clip",
                "compositingStrategy",
            ),
            layerProps.keys,
        )
        assertEquals(
            false,
            graphicsLayerBranch["additionalProperties"]?.jsonPrimitive?.booleanOrNull,
        )
        assertEquals(null, graphicsLayerBranch["required"], "graphicsLayer has no required field")
        assertEquals(
            listOf("auto", "offscreen", "modulateAlpha"),
            layerProps.getValue("compositingStrategy").jsonObject["enum"]!!.jsonArray.map {
                it.jsonPrimitive.content
            },
        )
        val alphaDef = layerProps.getValue("alpha").jsonObject
        assertEquals(0.0, alphaDef["minimum"]!!.jsonPrimitive.double)
        assertEquals(1.0, alphaDef["maximum"]!!.jsonPrimitive.double)
        assertEquals(
            0.0,
            layerProps
                .getValue("cameraDistance")
                .jsonObject["exclusiveMinimum"]!!
                .jsonPrimitive
                .double,
        )
        for ((field, def) in
            mapOf(
                "shadowElevation" to "ElevationRef",
                "ambientShadowColor" to "ColorRef",
                "spotShadowColor" to "ColorRef",
                "shape" to "ShapeRef",
            )) {
            assertEquals(
                JsonPrimitive("#/${'$'}defs/$def"),
                layerProps.getValue(field).jsonObject["${'$'}ref"],
                field,
            )
        }
        // #1413, #1414: BrushRef has seven branches, among them two shader branches and the mesh.
        val brushBranches =
            typesElement["${'$'}defs"]!!
                .jsonObject
                .getValue("BrushRef")
                .jsonObject["oneOf"]!!
                .jsonArray
                .map { it.jsonObject }
        assertEquals(7, brushBranches.size)
        val shader = brushBranches.single {
            it["properties"]!!.jsonObject.containsKey("preset") &&
                it["properties"]!!.jsonObject.containsKey("colors")
        }
        val shaderProps = shader.getValue("properties").jsonObject
        assertEquals(
            setOf("type", "preset", "colors", "uniforms", "speed", "fallback"),
            shaderProps.keys,
        )
        assertEquals(
            listOf("type", "preset", "colors"),
            shader.getValue("required").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(JsonPrimitive(false), shader["additionalProperties"])
        assertEquals(
            listOf("liquidGradient", "aurora", "radialGlow", "diagonalStripes", "noiseGrain"),
            shaderProps.getValue("preset").jsonObject["enum"]!!.jsonArray.map {
                it.jsonPrimitive.content
            },
        )
        val shaderColors = shaderProps.getValue("colors").jsonObject
        assertEquals(JsonPrimitive(2), shaderColors["minItems"])
        assertEquals(JsonPrimitive(4), shaderColors["maxItems"])
        assertEquals(
            9,
            shaderProps
                .getValue("uniforms")
                .jsonObject
                .getValue("propertyNames")
                .jsonObject
                .getValue("enum")
                .jsonArray
                .size,
        )
        assertEquals(
            JsonPrimitive(3),
            shaderProps.getValue("uniforms").jsonObject["maxProperties"],
        )
        val shaderSpeed = shaderProps.getValue("speed").jsonObject
        assertEquals(0.0, shaderSpeed["minimum"]!!.jsonPrimitive.double)
        assertEquals(10.0, shaderSpeed["maximum"]!!.jsonPrimitive.double)
        assertNotNull(shader["description"], "the shader branch has a description")
        val mesh = brushBranches.single {
            it["properties"]!!.jsonObject["type"]!!.jsonObject["const"]?.jsonPrimitive?.content ==
                "meshGradient"
        }
        val meshProps = mesh.getValue("properties").jsonObject
        assertEquals(
            setOf("type", "rows", "columns", "colors", "positions", "bicubic"),
            meshProps.keys,
        )
        for (field in listOf("rows", "columns")) {
            val count = meshProps.getValue(field).jsonObject
            assertEquals(JsonPrimitive("integer"), count["type"], field)
            assertEquals(JsonPrimitive(1), count["minimum"], field)
            assertEquals(JsonPrimitive(4), count["maximum"], field)
        }
        val meshColors = meshProps.getValue("colors").jsonObject
        assertEquals(
            JsonPrimitive("#/${'$'}defs/ColorRef"),
            meshColors["items"]!!.jsonObject["${'$'}ref"],
        )
        assertEquals(JsonPrimitive(4), meshColors["minItems"])
        assertEquals(JsonPrimitive(25), meshColors["maxItems"])
        val meshPositions = meshProps.getValue("positions").jsonObject
        assertEquals(JsonPrimitive(4), meshPositions["minItems"])
        assertEquals(JsonPrimitive(25), meshPositions["maxItems"])
        val meshPosition = meshPositions.getValue("items").jsonObject
        assertEquals(JsonPrimitive(2), meshPosition["minItems"])
        assertEquals(JsonPrimitive(2), meshPosition["maxItems"])
        val meshCoordinate = meshPosition.getValue("items").jsonObject
        assertEquals(0.0, meshCoordinate["minimum"]!!.jsonPrimitive.double)
        assertEquals(1.0, meshCoordinate["maximum"]!!.jsonPrimitive.double)
        assertEquals(
            JsonPrimitive("boolean"),
            meshProps.getValue("bicubic").jsonObject["type"],
        )
        assertEquals(
            listOf("type", "rows", "columns", "colors"),
            mesh.getValue("required").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(JsonPrimitive(false), mesh["additionalProperties"])
        assertNotNull(mesh["description"], "the mesh branch has a description")
        val linearGradient =
            typesElement["${'$'}defs"]!!
                .jsonObject
                .getValue("BrushRef")
                .jsonObject["oneOf"]!!
                .jsonArray
                .map { it.jsonObject }
                .first {
                    it["properties"]!!
                        .jsonObject["type"]!!
                        .jsonObject["const"]
                        ?.jsonPrimitive
                        ?.content == "linearGradient"
                }
        assertNotNull(
            linearGradient["properties"]!!
                .jsonObject
                .getValue("angleDegrees")
                .jsonObject["description"],
            "angleDegrees has a description",
        )

        // #1187: ThemeSpec.motion, at schemaVersion 1.1.0, in the keywords the runtime loads.
        assertEquals(JsonPrimitive("1.1.0"), typesElement["schemaVersion"])
        val themeSpec = typesElement["${'$'}defs"]?.jsonObject?.get("ThemeSpec")?.jsonObject
        kotlin.test.assertNotNull(themeSpec)
        val motion = themeSpec["properties"]?.jsonObject?.get("motion")?.jsonObject
        kotlin.test.assertNotNull(motion, "ThemeSpec.properties.motion")
        assertEquals(
            setOf("durations", "easings", "springs", "defaultTransition", "components"),
            motion["properties"]?.jsonObject?.keys,
        )
        val allowed =
            setOf(
                "type",
                "properties",
                "additionalProperties",
                "enum",
                "minimum",
                "maximum",
                "pattern",
                "description",
                "title",
                "\$comment",
            )
        fun keywordsOf(node: JsonElement, inProperties: Boolean = false): Set<String> =
            when (node) {
                is JsonObject ->
                    (if (inProperties) emptySet() else node.keys) +
                        node.flatMap { (key, value) ->
                            keywordsOf(value, inProperties = key == "properties" && !inProperties)
                        }
                is JsonArray -> node.flatMap { keywordsOf(it) }.toSet()
                else -> emptySet()
            }
        val used = keywordsOf(themeSpec)
        kotlin.test.assertTrue(
            used.all { it in allowed },
            "keywords outside the allowed list: ${used - allowed}",
        )
    }

    @Test
    fun `test unsupported parameter type logs warning and skips component`() {
        val source =
            SourceFile.kotlin(
                "MyComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent

                class UnsupportedType

                @SduiComponent
                @Composable
                fun ComponentWithUnsupported(
                    valid: String,
                    invalid: UnsupportedType
                ) {}
                """
                    .trimIndent(),
            )

        val composableMock =
            SourceFile.kotlin(
                "ComposableMock.kt",
                """
                package androidx.compose.runtime
                annotation class Composable
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source, composableMock)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)
        assertTrue(
            result.messages.contains(
                "ComponentWithUnsupported skipped: parameter 'invalid' of type dev.fediim.anysdui.test.UnsupportedType unsupported"
            )
        )
    }

    @Test
    fun `test rich types slots actions two-way and theme scanning`() {
        val source =
            SourceFile.kotlin(
                "MyComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import androidx.compose.ui.Modifier
                import androidx.compose.ui.graphics.Color
                import androidx.compose.ui.text.TextStyle
                import androidx.compose.ui.graphics.vector.ImageVector
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault
                import dev.fediim.anysdui.annotations.SduiTheme
                import dev.fediim.anysdui.annotations.ResType
                import dev.fediim.anysdui.annotations.SduiRes

                // Mock scope receiver
                interface CustomRowScope

                // Mock enum class
                enum class MyTestEnum { FIRST, SECOND_VALUE }

                @SduiTheme(ResType.COLOR)
                class TestColors(val primaryColor: Color, val surfaceColor: Color)

                @SduiTheme(ResType.TYPOGRAPHY)
                class TestTypography(val bodyText: TextStyle)

                @SduiTheme(ResType.ICON)
                object TestIcons {
                    val StarIcon: ImageVector = TODO()
                }

                object DsTheme {
                    val colors = TestColors(Color(0), Color(0))
                    val typography = TestTypography(TextStyle())
                }

                @SduiComponent
                @Composable
                fun DsRichComponent(
                    value: String,
                    onValueChange: (String) -> Unit,
                    @SduiRes(ResType.COLOR)
                    @SduiDefault("DsTheme.colors.primaryColor")
                    tint: Color,
                    modifier: Modifier,
                    variant: MyTestEnum,
                    content: @Composable CustomRowScope.() -> Unit
                ) {}
                """
                    .trimIndent(),
            )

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
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)

        // Find catalog.json and anysdui_types.json
        val kspDir = compilation.kspSourcesDir
        val catalogFile = kspDir.walkTopDown().firstOrNull { it.name == "catalog.json" }
        kotlin.test.assertNotNull(catalogFile, "catalog.json should be generated")

        val typesFile = kspDir.walkTopDown().firstOrNull { it.name == "anysdui_types.test.json" }
        kotlin.test.assertNotNull(typesFile, "anysdui_types.test.json should be generated")

        val catalogElement = Json.parseToJsonElement(catalogFile.readText())
        val typesElement = Json.parseToJsonElement(typesFile.readText())

        // 1. Verify theme tokens are resolved and sorted in anysdui_types.json
        val defs = typesElement.jsonObject["\$defs"]!!.jsonObject
        val colorEnum =
            defs["ColorRef"]!!
                .jsonObject["properties"]!!
                .jsonObject["value"]!!
                .jsonObject["oneOf"]!!
                .jsonArray[0]
                .jsonObject["enum"]!!
                .jsonArray
        val typographyEnum =
            defs["TypographyRef"]!!
                .jsonObject["properties"]!!
                .jsonObject["value"]!!
                .jsonObject["enum"]!!
                .jsonArray
        val iconEnum =
            defs["IconRef"]!!
                .jsonObject["properties"]!!
                .jsonObject["value"]!!
                .jsonObject["enum"]!!
                .jsonArray

        assertEquals(2, colorEnum.size)
        assertEquals(JsonPrimitive("primaryColor"), colorEnum[0])
        assertEquals(JsonPrimitive("surfaceColor"), colorEnum[1])

        assertEquals(1, typographyEnum.size)
        assertEquals(JsonPrimitive("bodyText"), typographyEnum[0])

        assertEquals(1, iconEnum.size)
        assertEquals(JsonPrimitive("starIcon"), iconEnum[0])

        // Verify x-profile is anysdui-ext-2 and all 5 value refs are defined in $defs
        assertEquals(JsonPrimitive("anysdui-ext-2"), typesElement.jsonObject["x-profile"])
        assertTrue(defs.containsKey("DimenRef"), "Missing DimenRef in \$defs")
        assertTrue(defs.containsKey("ShapeRef"), "Missing ShapeRef in \$defs")
        assertTrue(defs.containsKey("ElevationRef"), "Missing ElevationRef in \$defs")
        assertTrue(defs.containsKey("BrushRef"), "Missing BrushRef in \$defs")
        assertTrue(defs.containsKey("TextStyleOverride"), "Missing TextStyleOverride in \$defs")
        assertTrue(
            defs["ColorRef"]!!.jsonObject["properties"]!!.jsonObject.containsKey("alpha"),
            "ColorRef must declare alpha property",
        )

        // 2. Verify component properties in catalog.json
        val comp =
            catalogElement.jsonObject["components"]!!
                .jsonObject["DsRichComponent"]!!
                .jsonObject["allOf"]!!
                .jsonArray[1]
                .jsonObject
        val props = comp.jsonObject["properties"]!!.jsonObject

        // value must be two-way and have DynamicString ref
        val valProp = props["value"]!!.jsonObject
        assertEquals(JsonPrimitive("common_types.json#/\$defs/DynamicString"), valProp["\$ref"])
        assertEquals(JsonPrimitive(true), valProp["x-twoWay"])

        // onValueChange must be dropped
        kotlin.test.assertNull(props["onValueChange"])

        // content must be ChildList with x-scope
        val contentProp = props["content"]!!.jsonObject
        assertEquals(JsonPrimitive("common_types.json#/\$defs/ChildList"), contentProp["\$ref"])
        assertEquals(JsonPrimitive("CustomRowScope"), contentProp["x-scope"])

        // modifier must be ModifierOps
        val modifierProp = props["modifier"]!!.jsonObject
        assertEquals(
            JsonPrimitive("anysdui_types.test.json#/\$defs/ModifierOps"),
            modifierProp["\$ref"],
        )

        // tint must be ColorRef and have parsed default + x-default
        val tintProp = props["tint"]!!.jsonObject
        assertEquals(JsonPrimitive("anysdui_types.test.json#/\$defs/ColorRef"), tintProp["\$ref"])
        assertEquals(JsonPrimitive("DsTheme.colors.primaryColor"), tintProp["x-default"])
        val tintDefault = tintProp["default"]!!.jsonObject
        assertEquals(JsonPrimitive("color"), tintDefault["type"])
        assertEquals(JsonPrimitive("primaryColor"), tintDefault["value"])

        // 3. Verify generated Mappers.kt
        val mappersFile = kspDir.walkTopDown().firstOrNull { it.name == "Mappers.kt" }
        kotlin.test.assertNotNull(mappersFile, "Mappers.kt should be generated")

        val mappersContent = mappersFile.readText()
        assertTrue(mappersContent.contains("package dev.fediim.anysdui.test.anysdui.generated"))
        assertTrue(mappersContent.contains("class SduiDecodeException"))
        assertTrue(mappersContent.contains("fun parseHexColor"))
        assertTrue(
            mappersContent.contains("fun String.toMyTestEnum(): dev.fediim.anysdui.test.MyTestEnum")
        )
        assertTrue(mappersContent.contains("\"first\" -> dev.fediim.anysdui.test.MyTestEnum.FIRST"))
        assertTrue(
            mappersContent.contains(
                "\"secondValue\" -> dev.fediim.anysdui.test.MyTestEnum.SECOND_VALUE"
            )
        )
        assertTrue(
            mappersContent.contains(
                "fun resolveDsColor(token: String): androidx.compose.ui.graphics.Color"
            )
        )
        // #1163: the theme's colour is read first, ahead of the catalog's own tokens.
        assertTrue(
            mappersContent.contains(
                "internal fun resolveDsColor(token: String): androidx.compose.ui.graphics.Color = " +
                    "dev.fediim.anysdui.runtime.resolveThemeColorOrNull(token) ?: when (token) {"
            )
        )
        assertTrue(
            mappersContent.contains(
                "\"primaryColor\" -> dev.fediim.anysdui.test.DsTheme.colors.primaryColor"
            )
        )
        assertTrue(
            mappersContent.contains(
                "fun resolveDsTypography(token: String): androidx.compose.ui.text.TextStyle"
            )
        )
        assertTrue(
            mappersContent.contains(
                "\"bodyText\" -> dev.fediim.anysdui.test.DsTheme.typography.bodyText"
            )
        )
        assertTrue(
            mappersContent.contains(
                "fun resolveDsIcon(token: String): androidx.compose.ui.graphics.vector.ImageVector"
            )
        )
        assertTrue(
            mappersContent.contains("\"starIcon\" -> dev.fediim.anysdui.test.TestIcons.StarIcon")
        )

        // 4. Theme-resource properties must decode through resourceToken, which accepts the
        // catalog-declared reference object as well as a bare token string. Reading them with
        // scope.string() returns null for the object form, silently falling back to the default.
        val rendererFile = kspDir.walkTopDown().firstOrNull { it.name.endsWith("Renderer.kt") }
        kotlin.test.assertNotNull(rendererFile, "Renderer.kt should be generated")
        val rendererContent = rendererFile.readText()
        // #477: the two-way pair binds through bindValue, and a read-only binding makes the
        // callback a no-op.
        assertTrue(
            rendererContent.contains(
                "val bindingForValue = scope.bindValue(node, \"value\", TwoWayCodec.Text)"
            ),
            rendererContent,
        )
        assertTrue(
            rendererContent.contains("onValueChange = { bindingForValue.update?.invoke(it) },"),
            rendererContent,
        )
        assertTrue(!rendererContent.contains("scope.twoWay("), rendererContent)
        assertTrue(
            rendererContent.contains("scope.resourceToken(node, \"tint\")"),
            "ColorRef property 'tint' must decode via resourceToken, was: $rendererContent",
        )
        assertTrue(
            !rendererContent.contains("scope.string(node, \"tint\")"),
            "ColorRef property 'tint' must not decode via string()",
        )
        // RFC-0006 MD-4: the colour reaches the parameter through the animated accessor, with
        // today's expression as its default.
        assertTrue(
            rendererContent.contains(
                "tint = scope.animatedColor(node, \"tint\", " +
                    "decoded.tint?.let { resolveDsColor(it) } ?: DsTheme.colors.primaryColor)"
            ),
            "a Color parameter must read through animatedColor, was: $rendererContent",
        )

        // Issue #200: modifier ops are decoded in the runCatching step, so a malformed ops array
        // routes to RenderErrorComponent instead of throwing from inside composition.
        assertTrue(
            rendererContent.contains("val modifier: List<ModifierOp>,"),
            "the modifier param must be carried on the Decoded class, was: $rendererContent",
        )
        assertTrue(
            rendererContent.contains(
                "modifier = decodeModifierOps(node, \"modifier\").getOrThrow(),"
            ),
            "modifier ops must be decoded inside the runCatching block",
        )
        assertTrue(
            rendererContent.contains("modifier = scope.modifier(node, decoded.modifier),"),
            "the call site must apply already-decoded ops",
        )
        assertTrue(
            !rendererContent.contains("scope.modifier(node, \"modifier\")"),
            "the composable-only two-argument form must no longer be emitted",
        )
        assertTrue(
            rendererContent.contains("import dev.fediim.anysdui.validation.ModifierOp") &&
                rendererContent.contains("import dev.fediim.anysdui.validation.decodeModifierOps"),
            "generated renderers use explicit imports, so both symbols must be imported",
        )

        // Issue #221: a catalog declaring colour tokens is its own ResourceResolver, which is how
        // RenderScope resolves a modifier op's colour token against the live theme.
        assertTrue(
            rendererContent.contains(": CatalogRenderer, ResourceResolver {"),
            "a colour-declaring catalog's renderer must implement ResourceResolver, was: $rendererContent",
        )
        assertTrue(
            rendererContent.contains("override fun resolveColor(token: String)") &&
                rendererContent.contains("resolveDsColor(token)"),
            "resolveColor must delegate to the generated colour resolver",
        )
    }

    @Test
    fun `test optional parameter without SduiDefault fails compilation`() {
        val source =
            SourceFile.kotlin(
                "MyComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent

                object DsTheme

                @SduiComponent
                @Composable
                fun MyButton(
                    text: String = "Hello" // Kotlin default value, missing @SduiDefault!
                ) {}
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode)
        assertTrue(
            result.messages.contains(
                "Parameter 'text' in component 'MyButton' has a Kotlin default value but is missing the @SduiDefault annotation"
            )
        )
    }

    @Test
    fun `test renderer generation`() {
        val source =
            SourceFile.kotlin(
                "MyComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault
                import dev.fediim.anysdui.annotations.SduiChildren

                object DsTheme

                @SduiComponent
                @Composable
                fun MyButton(
                    text: String,
                    @SduiDefault("true")
                    enabled: Boolean = true,
                    @SduiChildren
                    content: @Composable () -> Unit
                ) {}
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:test-designsystem",
                        "anysdui.libraryVersion" to "1.0.0",
                    )
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)

        val kspDir = compilation.kspSourcesDir
        val rendererFile =
            kspDir.walkTopDown().firstOrNull { it.name == "TestDesignsystemRenderer.kt" }
        kotlin.test.assertNotNull(rendererFile, "TestDesignsystemRenderer.kt should be generated")

        val rendererContent = rendererFile.readText()
        assertTrue(rendererContent.contains("package dev.fediim.anysdui.test.anysdui.generated"))
        assertTrue(rendererContent.contains("object TestDesignsystemRenderer : CatalogRenderer"))
        assertTrue(
            rendererContent.contains(
                "override val catalogId = \"urn:anysdui:test-designsystem:1.0.0\""
            )
        )
        assertTrue(
            rendererContent.contains(
                "override val supportedComponentNames: Set<String> = setOf(\"MyButton\")"
            )
        )
        assertTrue(
            rendererContent.contains("override fun Render(node: ComponentNode, scope: RenderScope)")
        )
        assertTrue(rendererContent.contains("\"MyButton\" -> RenderMyButton(node, scope)"))
        assertTrue(rendererContent.contains("private class MyButtonDecoded("))
        assertTrue(rendererContent.contains("val text: kotlin.String,"))
        assertTrue(rendererContent.contains("val enabled: kotlin.Boolean,"))
        assertTrue(
            rendererContent.contains(
                "private fun decodeMyButton(node: ComponentNode, scope: RenderScope): Result<MyButtonDecoded> = runCatching {"
            )
        )
        assertTrue(
            rendererContent.contains(
                "text = scope.string(node, \"text\") ?: throw SduiDecodeException(\"String\", \"text is required for MyButton\")"
            )
        )
        assertTrue(rendererContent.contains("enabled = scope.boolean(node, \"enabled\") ?: true"))
        assertTrue(
            rendererContent.contains(
                "private fun RenderMyButton(node: ComponentNode, scope: RenderScope)"
            )
        )
        assertTrue(rendererContent.contains("val decodeResult = decodeMyButton(node, scope)"))
        assertTrue(rendererContent.contains("if (decodeResult.isFailure) {"))
        assertTrue(
            rendererContent.contains(
                "scope.RenderErrorComponent(node, decodeResult.exceptionOrNull() ?: RuntimeException(\"Decode failed\"))"
            )
        )
        assertTrue(rendererContent.contains("return"))
        assertTrue(rendererContent.contains("val decoded = decodeResult.getOrThrow()"))
        assertTrue(rendererContent.contains("MyButton("))
        assertTrue(rendererContent.contains("text = decoded.text,"))
        assertTrue(rendererContent.contains("enabled = decoded.enabled,"))
        assertTrue(rendererContent.contains("content = { scope.RenderSlot(node, \"content\") }"))
    }

    /**
     * #477: a value that cannot be stored reaches the composable as `readOnly`, else as `enabled =
     * false`.
     */
    @Test
    fun `test two-way component gates readOnly or enabled on the binding`() {
        val source =
            SourceFile.kotlin(
                "MyInputs.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault

                object DsTheme

                @SduiComponent
                @Composable
                fun MyField(
                    value: String,
                    onValueChange: (String) -> Unit,
                    @SduiDefault("true") enabled: Boolean = true,
                    @SduiDefault("false") readOnly: Boolean = false,
                ) {}

                @SduiComponent
                @Composable
                fun MySwitch(
                    value: String,
                    onValueChange: (String) -> Unit,
                    @SduiDefault("true") enabled: Boolean = true,
                ) {}

                @SduiComponent
                @Composable
                fun MyBare(
                    value: String,
                    onValueChange: (String) -> Unit,
                    @SduiDefault("null") enabled: Boolean? = null,
                ) {}

                @SduiComponent
                @Composable
                fun MyPlain(
                    @SduiDefault("true") enabled: Boolean = true,
                    @SduiDefault("false") readOnly: Boolean = false,
                ) {}
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:test-designsystem",
                        "anysdui.libraryVersion" to "1.0.0",
                    )
            }

        // OK also means the generated renderer compiled against the runtime's bindValue.
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)

        val renderer =
            compilation.kspSourcesDir
                .walkTopDown()
                .first { it.name == "TestDesignsystemRenderer.kt" }
                .readText()
        fun call(component: String) =
            renderer
                .substringAfter("private fun Render$component(")
                .substringAfter("        $component(\n")
                .substringBefore("        )\n")

        val field = call("MyField")
        assertTrue("readOnly = decoded.readOnly || bindingForValue.update == null," in field, field)
        assertTrue(
            "enabled = decoded.enabled," in field,
            "a read-only text field stays enabled: $field",
        )

        assertTrue(
            "enabled = decoded.enabled && bindingForValue.update != null," in call("MySwitch"),
            call("MySwitch"),
        )
        // A nullable flag is not a gate; the callback alone drops the input.
        assertTrue(
            "enabled = decoded.enabled," in call("MyBare") &&
                "update?.invoke(it)" in call("MyBare"),
            call("MyBare"),
        )
        // No two-way pair, no gate.
        assertTrue("bindingForValue" !in call("MyPlain"), call("MyPlain"))
    }

    /**
     * #577: a `value` of Boolean, Float, Double or List<String> with `onValueChange` binds through
     * its own codec.
     */
    @Test
    fun `test typed two-way pairs bind through their codec`() {
        val source =
            SourceFile.kotlin(
                "MyTypedInputs.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault

                object DsTheme

                @SduiComponent
                @Composable
                fun MyFlag(
                    value: Boolean,
                    onValueChange: (Boolean) -> Unit,
                    @SduiDefault("true") enabled: Boolean = true,
                ) {}

                @SduiComponent
                @Composable
                fun MyLevel(value: Float, onValueChange: (Float) -> Unit) {}

                @SduiComponent
                @Composable
                fun MyAmount(value: Double, onValueChange: (Double) -> Unit) {}

                @SduiComponent
                @Composable
                fun MyTags(value: List<String>, onValueChange: (List<String>) -> Unit) {}

                @SduiComponent
                @Composable
                fun MyPlainChange(value: Boolean, onValueChange: () -> Unit) {}
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:test-designsystem",
                        "anysdui.libraryVersion" to "1.0.0",
                    )
            }

        // OK also means the generated renderer compiled: each value and callback has the
        // component's own type.
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)

        val renderer =
            compilation.kspSourcesDir
                .walkTopDown()
                .first { it.name == "TestDesignsystemRenderer.kt" }
                .readText()
        fun body(component: String) =
            renderer
                .substringAfter("private fun Render$component(")
                .substringBefore("    @Composable")

        val flag = body("MyFlag")
        assertTrue("""scope.bindValue(node, "value", TwoWayCodec.Bool)""" in flag, flag)
        assertTrue("value = bindingForValue.value," in flag && "update?.invoke(it)" in flag, flag)
        assertTrue("enabled = decoded.enabled && bindingForValue.update != null," in flag, flag)

        val level = body("MyLevel")
        assertTrue("""scope.bindValue(node, "value", TwoWayCodec.Number)""" in level, level)
        // #1067: judged as a 32-bit float, which `toFloat()` alone does not give on Kotlin/JS.
        val finite = "?.toFloat()?.takeIf { Float.fromBits(it.toRawBits()).isFinite() }"
        assertTrue(
            "value = bindingForValue.value$finite ?: 0f," in level &&
                "update?.invoke(it.toDouble())" in level,
            level,
        )

        val amount = body("MyAmount")
        assertTrue("""scope.bindValue(node, "value", TwoWayCodec.Number)""" in amount, amount)
        assertTrue(
            "value = bindingForValue.value ?: 0.0," in amount && "update?.invoke(it)" in amount,
            amount,
        )

        assertTrue(
            """scope.bindValue(node, "value", TwoWayCodec.StringList)""" in body("MyTags"),
            body("MyTags"),
        )
        // An onValueChange that takes no argument is no pair, whatever the value type: a plain
        // property and action.
        assertTrue("bindingForValue" !in body("MyPlainChange"), body("MyPlainChange"))

        val components =
            Json.parseToJsonElement(
                    compilation.kspSourcesDir
                        .walkTopDown()
                        .first { it.name == "catalog.json" }
                        .readText()
                )
                .jsonObject["components"]!!
                .jsonObject
        fun props(component: String) =
            components[component]!!
                .jsonObject["allOf"]!!
                .jsonArray[1]
                .jsonObject["properties"]!!
                .jsonObject
        for ((component, type) in
            listOf(
                "MyFlag" to "DynamicBoolean",
                "MyLevel" to "DynamicNumber",
                "MyAmount" to "DynamicNumber",
                "MyTags" to "DynamicStringList",
            )) {
            val value = props(component)["value"]!!.jsonObject
            assertEquals(
                JsonPrimitive("common_types.json#/\$defs/$type"),
                value["\$ref"],
                component,
            )
            assertEquals(JsonPrimitive(true), value["x-twoWay"], component)
            kotlin.test.assertNull(props(component)["onValueChange"], component)
        }
        kotlin.test.assertNull(props("MyPlainChange")["value"]!!.jsonObject["x-twoWay"])
        kotlin.test.assertNotNull(props("MyPlainChange")["onValueChange"])
    }

    /**
     * Pins the enum mapper's else-branch.
     *
     * The generator once emitted a `println` plus a fallback to the first entry while `MappersTest`
     * asserted a throw; nothing compared the two, so `./gradlew build` sat red. Asserting the
     * emitted branch here is what stops the generator and its consumers drifting apart again.
     */
    @Test
    fun `test enum mapper rejects an unknown token instead of falling back`() {
        val source =
            SourceFile.kotlin(
                "MyComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault

                object DsTheme

                enum class MyVariant { PRIMARY, SECONDARY }

                @SduiComponent
                @Composable
                fun MyButton(
                    @SduiDefault("MyVariant.PRIMARY")
                    variant: MyVariant = MyVariant.PRIMARY
                ) {}
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:test-designsystem",
                        "anysdui.libraryVersion" to "1.0.0",
                    )
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)

        val mappersFile =
            compilation.kspSourcesDir.walkTopDown().firstOrNull { it.name == "Mappers.kt" }
        kotlin.test.assertNotNull(mappersFile, "Mappers.kt should be generated")
        val mappers = mappersFile.readText()

        assertTrue(
            mappers.contains(
                "else -> throw SduiDecodeException(\"MyVariant\", this, \"primary, secondary\")"
            ),
            "An unrecognised enum token must be rejected, and the message must list what was " +
                "expected. Got:\n$mappers",
        )
        assertTrue(
            !mappers.contains("println("),
            "Generated code must report through SduiDiagnostics, not println — println is " +
                "invisible in js/wasm browser tests. Got:\n$mappers",
        )
    }

    @Test
    fun `test invalid component name fails UAX 31 identifier validation`() {
        val source =
            SourceFile.kotlin(
                "MyComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent

                object DsTheme

                @SduiComponent(name = "Invalid-Component-Name")
                @Composable
                fun InvalidNameButton() {}
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode)
        assertTrue(
            result.messages.contains(
                "Invalid SDUI component name 'Invalid-Component-Name': component names must conform to UAX #31 identifier rules"
            )
        )
    }

    @Test
    fun `test SduiCatalog annotation metadata and instructions`() {
        val source =
            SourceFile.kotlin(
                "MyCatalog.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiCatalog
                import dev.fediim.anysdui.annotations.SduiComponent

                object DsTheme

                @SduiCatalog(
                    catalogId = "urn:anysdui:custom-system:2.0.0",
                    title = "Custom System",
                    description = "Custom design system catalog",
                    instructions = "Custom design guidelines"
                )
                class CustomCatalog

                @SduiComponent
                @Composable
                fun DsCustomText(text: String) {}
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)

        val catalogFile =
            compilation.kspSourcesDir.walkTopDown().firstOrNull { it.name == "catalog.json" }
        kotlin.test.assertNotNull(catalogFile, "catalog.json should be generated")

        val catalogJson = Json.parseToJsonElement(catalogFile.readText()).jsonObject
        assertEquals(JsonPrimitive("urn:anysdui:custom-system:2.0.0"), catalogJson["catalogId"])
        assertEquals(JsonPrimitive("Custom System"), catalogJson["title"])
        assertEquals(JsonPrimitive("Custom design system catalog"), catalogJson["description"])
        assertEquals(JsonPrimitive("Custom design guidelines"), catalogJson["instructions"])
    }

    @Test
    fun `test deterministic generation produces identical output`() {
        val source =
            SourceFile.kotlin(
                "MyComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault

                object DsTheme

                @SduiComponent
                @Composable
                fun ZComponent(@SduiDefault("1") a: Int = 1) {}

                @SduiComponent
                @Composable
                fun AComponent(@SduiDefault("2") b: Int = 2) {}
                """
                    .trimIndent(),
            )

        fun compileOnce(): Triple<String, String, String> {
            val compilation =
                KotlinCompilation().apply {
                    useKsp2()
                    sources = listOf(source)
                    symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                    inheritClassPath = true
                    kspArgs =
                        mutableMapOf(
                            "anysdui.catalogId" to "urn:anysdui:deterministic",
                            "anysdui.libraryVersion" to "1.0.0",
                        )
                }
            val result = compilation.compile()
            assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)
            val catalogFile =
                compilation.kspSourcesDir.walkTopDown().first { it.name == "catalog.json" }
            val typesFile =
                compilation.kspSourcesDir.walkTopDown().first {
                    it.name == "anysdui_types.deterministic.json"
                }
            val rendererFile =
                compilation.kspSourcesDir.walkTopDown().first { it.name.endsWith("Renderer.kt") }
            return Triple(catalogFile.readText(), typesFile.readText(), rendererFile.readText())
        }

        val (catalog1, types1, renderer1) = compileOnce()
        val (catalog2, types2, renderer2) = compileOnce()

        assertEquals(
            catalog1,
            catalog2,
            "catalog.json must be byte-for-byte deterministic across runs",
        )
        assertEquals(
            types1,
            types2,
            "anysdui_types.deterministic.json must be byte-for-byte deterministic across runs",
        )
        assertEquals(
            renderer1,
            renderer2,
            "Renderer.kt must be byte-for-byte deterministic across runs",
        )
        assertTrue(
            renderer1.contains(
                "override val supportedComponentNames: Set<String> = setOf(\"AComponent\", \"ZComponent\")"
            ),
            "supportedComponentNames must be lexicographically sorted",
        )
    }

    @Test
    fun `test token-free catalog without DsTheme compiles successfully`() {
        val source =
            SourceFile.kotlin(
                "MyComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent

                @SduiComponent
                @Composable
                fun PlainComponent(title: String, count: Int) {}
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:test-plain",
                        "anysdui.libraryVersion" to "1.0.0",
                    )
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)
        assertTrue(result.messages.contains("AnySDUI Discovered Components: PlainComponent"))

        val rendererFile =
            compilation.kspSourcesDir.walkTopDown().first { it.name.endsWith("Renderer.kt") }
        val rendererContent = rendererFile.readText()
        assertFalse(
            rendererContent.contains("import dev.fediim.anysdui.test.DsTheme"),
            "Renderer for token-free catalog must not import DsTheme",
        )
    }

    @Test
    fun `test catalog with theme token parameters emits DsTheme import`() {
        val source =
            SourceFile.kotlin(
                "ThemedComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import androidx.compose.ui.graphics.Color
                import dev.fediim.anysdui.annotations.ResType
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault
                import dev.fediim.anysdui.annotations.SduiRes
                import dev.fediim.anysdui.annotations.SduiTheme

                @SduiTheme(ResType.COLOR)
                class TestColors(val primaryColor: Color)

                object DsTheme {
                    val colors = TestColors(Color(0))
                }

                @SduiComponent
                @Composable
                fun ThemedComponent(
                    @SduiRes(ResType.COLOR)
                    @SduiDefault("DsTheme.colors.primaryColor")
                    color: Color
                ) {}
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:test-themed",
                        "anysdui.libraryVersion" to "1.0.0",
                    )
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)
        assertTrue(result.messages.contains("AnySDUI Discovered Components: ThemedComponent"))

        val rendererFile =
            compilation.kspSourcesDir.walkTopDown().first { it.name.endsWith("Renderer.kt") }
        val rendererContent = rendererFile.readText()
        assertTrue(
            rendererContent.contains("import dev.fediim.anysdui.test.DsTheme"),
            "Renderer for catalog with theme token parameters must import DsTheme",
        )
    }

    /**
     * Verifies that generated renderer catches missing required properties in pure decode function
     * and degrades gracefully to RenderErrorComponent instead of throwing inside composition.
     */
    @Test
    fun `test generated renderer handles missing required property with RenderErrorComponent`() {
        val source =
            SourceFile.kotlin(
                "MyCard.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent

                @SduiComponent
                @Composable
                fun MyCard(
                    title: String
                ) {}
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:test-card",
                        "anysdui.libraryVersion" to "1.0.0",
                    )
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)

        val rendererFile =
            compilation.kspSourcesDir.walkTopDown().firstOrNull { it.name.endsWith("Renderer.kt") }
        kotlin.test.assertNotNull(rendererFile, "Renderer should be generated")

        val rendererContent = rendererFile.readText()
        assertTrue(rendererContent.contains("private class MyCardDecoded("))
        assertTrue(rendererContent.contains("val title: kotlin.String,"))
        assertTrue(
            rendererContent.contains(
                "private fun decodeMyCard(node: ComponentNode, scope: RenderScope): Result<MyCardDecoded> = runCatching {"
            )
        )
        assertTrue(
            rendererContent.contains(
                "title = scope.string(node, \"title\") ?: throw SduiDecodeException(\"String\", \"title is required for MyCard\")"
            )
        )
        assertTrue(rendererContent.contains("val decodeResult = decodeMyCard(node, scope)"))
        assertTrue(rendererContent.contains("if (decodeResult.isFailure) {"))
        assertTrue(
            rendererContent.contains(
                "scope.RenderErrorComponent(node, decodeResult.exceptionOrNull() ?: RuntimeException(\"Decode failed\"))"
            )
        )
        assertTrue(rendererContent.contains("return"))
        assertTrue(rendererContent.contains("val decoded = decodeResult.getOrThrow()"))
        assertTrue(rendererContent.contains("MyCard("))
        assertTrue(rendererContent.contains("title = decoded.title,"))
    }

    /**
     * #210: a resource default that names no token must omit `default` and keep only `x-default`.
     *
     * The four parameters below are the whole contract in one compilation:
     * - `tint` / `style` carry the sentinels and must lose `default`;
     * - `themedTint` / `themedStyle` carry real tokens and must keep it.
     *
     * The token-default cases are the ones that matter. `Color.Unspecified` yields the token
     * `Unspecified`, whose case-folded neighbour `unspecified` is a *declared* token in the
     * Material catalogs — so an implementation matching the trailing segment case-insensitively
     * would strip a legitimate default and still pass a test that only checked the sentinels.
     */
    /**
     * #209: every generated component schema is closed.
     *
     * `unevaluatedProperties`, not `additionalProperties` — the component schema is an `allOf`
     * composition, and `additionalProperties` cannot see what a sibling branch contributes, so it
     * would reject `component` itself. The assertion below pins the keyword, not just the closure.
     */
    @Test
    fun `test generated component schemas are closed with unevaluatedProperties`() {
        val source =
            SourceFile.kotlin(
                "ClosedSchema.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import androidx.compose.ui.Modifier
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault

                @SduiComponent
                @Composable
                fun ClosedCard(
                    title: String,
                    @SduiDefault("true")
                    enabled: Boolean = true,
                    modifier: Modifier = Modifier
                ) {}
                """
                    .trimIndent(),
            )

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
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)

        val catalogFile =
            compilation.kspSourcesDir.walkTopDown().firstOrNull { it.name == "catalog.json" }
        kotlin.test.assertNotNull(catalogFile, "catalog.json should be generated")

        val component =
            Json.parseToJsonElement(catalogFile.readText())
                .jsonObject["components"]!!
                .jsonObject["ClosedCard"]!!
                .jsonObject

        assertEquals(
            false,
            component["unevaluatedProperties"]?.jsonPrimitive?.boolean,
            "a component schema must close itself so an undeclared property cannot pass validation",
        )
        assertFalse(
            component.containsKey("additionalProperties"),
            "additionalProperties would reject the allOf branches' own properties",
        )
    }

    @Test
    fun `test unresolvable resource defaults omit default but keep x-default`() {
        val source =
            SourceFile.kotlin(
                "UnresolvableDefaults.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import androidx.compose.ui.Modifier
                import androidx.compose.ui.graphics.Color
                import androidx.compose.ui.text.TextStyle
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault
                import dev.fediim.anysdui.annotations.SduiTheme
                import dev.fediim.anysdui.annotations.ResType
                import dev.fediim.anysdui.annotations.SduiRes

                @SduiTheme(ResType.COLOR)
                class TestColors(val surface: Color, val unspecified: Color)

                @SduiTheme(ResType.TYPOGRAPHY)
                class TestTypography(val body: TextStyle, val default: TextStyle)

                object DsTheme {
                    val colors = TestColors(Color(0), Color(0))
                    val typography = TestTypography(TextStyle(), TextStyle())
                }

                @SduiComponent
                @Composable
                fun SentinelCard(
                    @SduiRes(ResType.COLOR)
                    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
                    tint: Color = Color.Unspecified,
                    @SduiRes(ResType.TYPOGRAPHY)
                    @SduiDefault("androidx.compose.ui.text.TextStyle.Default")
                    style: TextStyle = TextStyle.Default,
                    @SduiRes(ResType.COLOR)
                    @SduiDefault("DsTheme.colors.surface")
                    themedTint: Color = Color.Unspecified,
                    @SduiRes(ResType.TYPOGRAPHY)
                    @SduiDefault("DsTheme.typography.body")
                    themedStyle: TextStyle = TextStyle.Default,
                    modifier: Modifier = Modifier
                ) {}
                """
                    .trimIndent(),
            )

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
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)

        val catalogFile =
            compilation.kspSourcesDir.walkTopDown().firstOrNull { it.name == "catalog.json" }
        kotlin.test.assertNotNull(catalogFile, "catalog.json should be generated")

        val properties =
            Json.parseToJsonElement(catalogFile.readText())
                .jsonObject["components"]!!
                .jsonObject["SentinelCard"]!!
                .jsonObject["allOf"]!!
                .jsonArray
                .mapNotNull { it.jsonObject["properties"]?.jsonObject }
                .first { it.containsKey("component") }

        // Sentinels: x-default only.
        listOf(
                "tint" to "androidx.compose.ui.graphics.Color.Unspecified",
                "style" to "androidx.compose.ui.text.TextStyle.Default",
            )
            .forEach { (name, expression) ->
                val property = properties[name]!!.jsonObject
                assertFalse(
                    property.containsKey("default"),
                    "$name names no token, so it must not carry a default that contradicts its own \$ref",
                )
                assertEquals(expression, property["x-default"]!!.jsonPrimitive.content)
            }

        // Real tokens: both keys, unchanged.
        listOf(
                Triple("themedTint", "color", "surface"),
                Triple("themedStyle", "typography", "body"),
            )
            .forEach { (name, type, token) ->
                val default = properties[name]!!.jsonObject["default"]!!.jsonObject
                assertEquals(type, default["type"]!!.jsonPrimitive.content)
                assertEquals(
                    token,
                    default["value"]!!.jsonPrimitive.content,
                    "$name must keep its token default",
                )
            }
    }

    @Test
    fun `test catalogs with different catalogIds emit distinct types files with matching unique id and refs`() {
        val source =
            SourceFile.kotlin(
                "DistinctComponents.kt",
                """
                package dev.fediim.test
                import androidx.compose.runtime.Composable
                import androidx.compose.ui.Modifier
                import androidx.compose.ui.graphics.Color
                import dev.fediim.anysdui.annotations.ResType
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault
                import dev.fediim.anysdui.annotations.SduiRes
                import dev.fediim.anysdui.annotations.SduiTheme

                @SduiTheme(ResType.COLOR)
                class TestColors(val primaryColor: Color)

                object DsTheme {
                    val colors = TestColors(Color(0))
                }

                @SduiComponent
                @Composable
                fun SampleBox(
                    @SduiDefault("androidx.compose.ui.Modifier")
                    modifier: Modifier = Modifier,
                    @SduiRes(ResType.COLOR)
                    @SduiDefault("DsTheme.colors.primaryColor")
                    color: Color = Color.Unspecified
                ) {}
                """
                    .trimIndent(),
            )

        fun compileWithCatalogId(catalogId: String): Pair<File, File> {
            val compilation =
                KotlinCompilation().apply {
                    useKsp2()
                    sources = listOf(source)
                    symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                    inheritClassPath = true
                    kspArgs =
                        mutableMapOf(
                            "anysdui.catalogId" to catalogId,
                            "anysdui.libraryVersion" to "1.0.0",
                        )
                }
            val result = compilation.compile()
            assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)
            val slug = catalogId.substringAfterLast(":")
            val typesFile =
                compilation.kspSourcesDir.walkTopDown().first {
                    it.name == "anysdui_types.$slug.json"
                }
            val catalogFile =
                compilation.kspSourcesDir.walkTopDown().first { it.name == "catalog.json" }
            return Pair(typesFile, catalogFile)
        }

        val (typesA, catalogA) = compileWithCatalogId("urn:anysdui:catalog-alpha")
        val (typesB, catalogB) = compileWithCatalogId("urn:anysdui:catalog-beta")

        assertEquals("anysdui_types.catalog-alpha.json", typesA.name)
        assertEquals("anysdui_types.catalog-beta.json", typesB.name)

        val parsedTypesA = Json.parseToJsonElement(typesA.readText()).jsonObject
        val parsedTypesB = Json.parseToJsonElement(typesB.readText()).jsonObject

        assertEquals(JsonPrimitive("anysdui_types.catalog-alpha.json"), parsedTypesA["\$id"])
        assertEquals(JsonPrimitive("anysdui_types.catalog-beta.json"), parsedTypesB["\$id"])

        val parsedCatalogA = Json.parseToJsonElement(catalogA.readText()).jsonObject
        val parsedCatalogB = Json.parseToJsonElement(catalogB.readText()).jsonObject

        val boxAProps =
            parsedCatalogA["components"]!!
                .jsonObject["SampleBox"]!!
                .jsonObject["allOf"]!!
                .jsonArray[1]
                .jsonObject["properties"]!!
                .jsonObject
        val boxBProps =
            parsedCatalogB["components"]!!
                .jsonObject["SampleBox"]!!
                .jsonObject["allOf"]!!
                .jsonArray[1]
                .jsonObject["properties"]!!
                .jsonObject

        assertEquals(
            JsonPrimitive("anysdui_types.catalog-alpha.json#/\$defs/ModifierOps"),
            boxAProps["modifier"]!!.jsonObject["\$ref"],
        )
        assertEquals(
            JsonPrimitive("anysdui_types.catalog-beta.json#/\$defs/ModifierOps"),
            boxBProps["modifier"]!!.jsonObject["\$ref"],
        )
        assertEquals(
            JsonPrimitive("anysdui_types.catalog-alpha.json#/\$defs/ColorRef"),
            boxAProps["color"]!!.jsonObject["\$ref"],
        )
        assertEquals(
            JsonPrimitive("anysdui_types.catalog-beta.json#/\$defs/ColorRef"),
            boxBProps["color"]!!.jsonObject["\$ref"],
        )
    }

    @Test
    fun `test component KDoc emitted to catalog`() {
        val source =
            SourceFile.kotlin(
                "DocComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault

                object DsTheme

                /**
                 * Button style variants.
                 */
                enum class TestButtonVariant {
                    /**
                     * Primary filled button.
                     */
                    Primary,

                    /**
                     * Secondary outline button.
                     */
                    Secondary
                }

                /**
                 * Standard button component for test design system.
                 *
                 * Renders interactive button with custom styles.
                 *
                 * [Invariant] Always interactive unless disabled.
                 * [Anti-Pattern] Do not place inside another button.
                 * [Banned] Do not use deprecated onClickListener.
                 * [Recipe] Basic usage
                 * ```kotlin
                 * DocButton(onClick = {})
                 * ```
                 *
                 * @param onClick Callback invoked when tapped.
                 * @param variant Style variant of the button.
                 * @param enabled Whether interaction is enabled.
                 */
                @SduiComponent
                @Composable
                fun DocButton(
                    onClick: () -> Unit,
                    @SduiDefault("TestButtonVariant.Primary")
                    variant: TestButtonVariant = TestButtonVariant.Primary,
                    @SduiDefault("true")
                    enabled: Boolean = true
                ) {}
                """
                    .trimIndent(),
            )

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
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)

        val catalogFile =
            compilation.kspSourcesDir.walkTopDown().first { it.name == "catalog.json" }
        val catalogJson = Json.parseToJsonElement(catalogFile.readText()).jsonObject
        val components = catalogJson["components"]!!.jsonObject
        val docButton = components["DocButton"]!!.jsonObject

        // Component summary description
        val expectedSummary =
            "Standard button component for test design system.\n\nRenders interactive button with custom styles."
        assertEquals(JsonPrimitive(expectedSummary), docButton["description"])

        // Invariants
        val invariants = docButton["x-invariants"]!!.jsonArray
        assertEquals(1, invariants.size)
        assertEquals(JsonPrimitive("Always interactive unless disabled."), invariants[0])

        // Anti-Patterns (including Banned)
        val antiPatterns = docButton["x-antiPatterns"]!!.jsonArray
        assertEquals(2, antiPatterns.size)
        assertEquals(JsonPrimitive("Do not place inside another button."), antiPatterns[0])
        assertEquals(JsonPrimitive("Do not use deprecated onClickListener."), antiPatterns[1])

        // Properties
        val props = docButton["allOf"]!!.jsonArray[1].jsonObject["properties"]!!.jsonObject
        val onClickProp = props["onClick"]!!.jsonObject
        val variantProp = props["variant"]!!.jsonObject
        val enabledProp = props["enabled"]!!.jsonObject

        assertEquals(JsonPrimitive("Callback invoked when tapped."), onClickProp["description"])
        assertEquals(JsonPrimitive("Style variant of the button."), variantProp["description"])
        assertEquals(JsonPrimitive("Whether interaction is enabled."), enabledProp["description"])

        // x-enumDescriptions on variant
        val enumDescriptions = variantProp["x-enumDescriptions"]!!.jsonObject
        assertEquals(JsonPrimitive("Primary filled button."), enumDescriptions["primary"])
        assertEquals(JsonPrimitive("Secondary outline button."), enumDescriptions["secondary"])
    }

    @Test
    fun `test enum class docString fallback when param tag is absent`() {
        val source =
            SourceFile.kotlin(
                "EnumFallback.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault

                object DsTheme

                /**
                 * Alignment options for cards.
                 */
                enum class CardAlign {
                    /** Align to start. */
                    Start,
                    /** Align to end. */
                    End
                }

                /**
                 * Card container without param docs.
                 */
                @SduiComponent
                @Composable
                fun DocCard(
                    @SduiDefault("CardAlign.Start")
                    align: CardAlign = CardAlign.Start
                ) {}
                """
                    .trimIndent(),
            )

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
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)

        val catalogFile =
            compilation.kspSourcesDir.walkTopDown().first { it.name == "catalog.json" }
        val catalogJson = Json.parseToJsonElement(catalogFile.readText()).jsonObject
        val alignProp =
            catalogJson["components"]!!
                .jsonObject["DocCard"]!!
                .jsonObject["allOf"]!!
                .jsonArray[1]
                .jsonObject["properties"]!!
                .jsonObject["align"]!!
                .jsonObject

        // Should fall back to CardAlign enum class docString
        assertEquals(JsonPrimitive("Alignment options for cards."), alignProp["description"])
        val enumDescriptions = alignProp["x-enumDescriptions"]!!.jsonObject
        assertEquals(JsonPrimitive("Align to start."), enumDescriptions["start"])
        assertEquals(JsonPrimitive("Align to end."), enumDescriptions["end"])
    }

    @Test
    fun `test KDoc markup stripped and does not leak into text`() {
        val source =
            SourceFile.kotlin(
                "MarkupTest.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent

                object DsTheme

                /**
                 * Summary with [SimpleLink] and [ref text][RefLink] and [url text](https://example.com).
                 *
                 * ```kotlin
                 * val code = true
                 * ```
                 *
                 * [Invariant] Invariant with [SomeLink] inside.
                 * @param item The [TargetItem] to render.
                 */
                @SduiComponent
                @Composable
                fun MarkupComponent(item: String) {}
                """
                    .trimIndent(),
            )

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
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)

        val catalogFile =
            compilation.kspSourcesDir.walkTopDown().first { it.name == "catalog.json" }
        val catalogJson = Json.parseToJsonElement(catalogFile.readText()).jsonObject
        val comp = catalogJson["components"]!!.jsonObject["MarkupComponent"]!!.jsonObject

        val desc = comp["description"]!!.jsonPrimitive.content
        assertEquals("Summary with SimpleLink and ref text and url text.", desc)

        val inv = comp["x-invariants"]!!.jsonArray[0].jsonPrimitive.content
        assertEquals("Invariant with SomeLink inside.", inv)

        val itemPropDesc =
            comp["allOf"]!!
                .jsonArray[1]
                .jsonObject["properties"]!!
                .jsonObject["item"]!!
                .jsonObject["description"]!!
                .jsonPrimitive
                .content
        assertEquals("The TargetItem to render.", itemPropDesc)
    }

    @Test
    fun `test determinism producing byte-identical catalogs`() {
        val source =
            SourceFile.kotlin(
                "DeterminismTest.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault

                object DsTheme

                enum class Direction {
                    Up,
                    Down
                }

                /**
                 * Component for determinism verification.
                 *
                 * [Invariant] Invariant alpha.
                 * [Invariant] Invariant beta.
                 * [Anti-Pattern] Anti-pattern gamma.
                 *
                 * @param text The text value.
                 * @param dir Direction enum.
                 */
                @SduiComponent
                @Composable
                fun DeterminismBox(
                    text: String,
                    @SduiDefault("Direction.Up")
                    dir: Direction = Direction.Up
                ) {}
                """
                    .trimIndent(),
            )

        fun runCompile(): ByteArray {
            val compilation =
                KotlinCompilation().apply {
                    useKsp2()
                    sources = listOf(source)
                    symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                    inheritClassPath = true
                    kspArgs =
                        mutableMapOf(
                            "anysdui.catalogId" to "urn:anysdui:determinism",
                            "anysdui.libraryVersion" to "1.0.0",
                        )
                }
            val result = compilation.compile()
            assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)
            val catalogFile =
                compilation.kspSourcesDir.walkTopDown().first { it.name == "catalog.json" }
            return catalogFile.readBytes()
        }

        val run1 = runCompile()
        val run2 = runCompile()
        assertTrue(
            run1.contentEquals(run2),
            "Two processor compilation runs must produce byte-identical catalog.json",
        )
    }

    @Test
    fun `test styling parameter types map to schema refs and generate valid renderers`() {
        val source =
            SourceFile.kotlin(
                "StyledComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.foundation.BorderStroke
                import androidx.compose.runtime.Composable
                import androidx.compose.ui.graphics.Brush
                import androidx.compose.ui.graphics.Shape
                import androidx.compose.ui.text.TextStyle
                import androidx.compose.ui.text.font.FontWeight
                import androidx.compose.ui.unit.Dp
                import dev.fediim.anysdui.annotations.SduiCatalog
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault

                @SduiCatalog(
                    catalogId = "urn:anysdui:styled-test:1.0.0",
                    title = "Styled Test",
                    description = "Catalog testing styling types"
                )
                object StyledTheme

                @SduiComponent
                @Composable
                fun StyledBox(
                    size: Dp,
                    shape: Shape,
                    border: BorderStroke,
                    brush: Brush,
                    style: TextStyle,
                    weight: FontWeight,
                    @SduiDefault("true")
                    enabled: Boolean = true,
                    @SduiDefault("false")
                    selected: Boolean = false,
                    onClick: () -> Unit
                ) {}
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:styled-test",
                        "anysdui.libraryVersion" to "1.0.0",
                    )
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)
        assertFalse(
            result.messages.contains("Skipping parameter"),
            "Processor should not skip any styling parameters. Messages:\n${result.messages}",
        )

        val kspDir = compilation.kspSourcesDir
        val catalogFile = kspDir.walkTopDown().firstOrNull { it.name == "catalog.json" }
        assertNotNull(catalogFile, "catalog.json should be generated")

        val catalogJson = Json.parseToJsonElement(catalogFile.readText()).jsonObject
        val components = catalogJson["components"]?.jsonObject
        assertNotNull(components, "components section missing")
        val styledBox = components["StyledBox"]?.jsonObject
        assertNotNull(styledBox, "StyledBox missing")

        val stateSupport =
            styledBox["x-stateSupport"]?.jsonArray?.map { it.jsonPrimitive.content }?.sorted()
        assertEquals(
            listOf("disabled", "focused", "hovered", "pressed", "selected"),
            stateSupport,
            "x-stateSupport must reflect enabled, onClick, and selected parameters",
        )

        val properties =
            styledBox["allOf"]
                ?.jsonArray
                ?.mapNotNull { it.jsonObject["properties"]?.jsonObject }
                ?.firstOrNull { it.containsKey("component") }
        assertNotNull(properties, "properties block missing")

        assertEquals(
            "anysdui_types.styled-test.json#/\$defs/DimenRef",
            properties["size"]?.jsonObject?.get("\$ref")?.jsonPrimitive?.content,
        )
        assertEquals(
            "anysdui_types.styled-test.json#/\$defs/ShapeRef",
            properties["shape"]?.jsonObject?.get("\$ref")?.jsonPrimitive?.content,
        )
        assertEquals(
            "anysdui_types.styled-test.json#/\$defs/BorderRef",
            properties["border"]?.jsonObject?.get("\$ref")?.jsonPrimitive?.content,
        )
        assertEquals(
            "anysdui_types.styled-test.json#/\$defs/BrushRef",
            properties["brush"]?.jsonObject?.get("\$ref")?.jsonPrimitive?.content,
        )
        assertEquals(
            "anysdui_types.styled-test.json#/\$defs/TextStyleOverride",
            properties["style"]?.jsonObject?.get("\$ref")?.jsonPrimitive?.content,
        )
        assertEquals(
            "anysdui_types.styled-test.json#/\$defs/FontWeightRef",
            properties["weight"]?.jsonObject?.get("\$ref")?.jsonPrimitive?.content,
        )

        val typesFile =
            kspDir.walkTopDown().firstOrNull { it.name == "anysdui_types.styled-test.json" }
        assertNotNull(typesFile, "anysdui_types.styled-test.json should be generated")
        val typesJson = Json.parseToJsonElement(typesFile.readText()).jsonObject
        val defs = typesJson["\$defs"]?.jsonObject
        assertNotNull(defs, "types defs missing")
        assertTrue(defs.containsKey("BorderRef"), "Missing BorderRef in \$defs")
        assertTrue(defs.containsKey("FontWeightRef"), "Missing FontWeightRef in \$defs")

        val rendererFile = kspDir.walkTopDown().firstOrNull { it.name == "StyledTestRenderer.kt" }
        assertNotNull(rendererFile, "StyledTestRenderer.kt should be generated")
        val rendererSource = rendererFile.readText()
        assertTrue(rendererSource.contains("scope.dp("), "Renderer must call scope.dp")
        assertTrue(
            rendererSource.contains(
                "size = scope.animatedDp(node, \"size\", scope.dp(decoded.size))"
            ),
            "a Dp parameter must read through animatedDp, was: $rendererSource",
        )
        assertTrue(rendererSource.contains("scope.shape("), "Renderer must call scope.shape")
        assertTrue(rendererSource.contains("scope.border("), "Renderer must call scope.border")
        assertTrue(rendererSource.contains("scope.brush("), "Renderer must call scope.brush")
        assertTrue(
            rendererSource.contains("scope.textStyle("),
            "Renderer must call scope.textStyle",
        )
        assertTrue(rendererSource.contains("decoded.weight"), "Renderer must pass decoded.weight")
    }

    @Test
    fun `test composable slot does not emit action states and interactive states emit correctly`() {
        val source =
            SourceFile.kotlin(
                "InteractiveComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import androidx.compose.ui.Modifier
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiChildren
                import dev.fediim.anysdui.annotations.SduiDefault

                object InteractiveTheme

                @SduiComponent
                @Composable
                fun StaticContainer(
                    modifier: Modifier = Modifier,
                    @SduiChildren
                    content: @Composable () -> Unit
                ) {}

                @SduiComponent
                @Composable
                fun InteractiveInput(
                    @SduiDefault("true")
                    enabled: Boolean = true,
                    @SduiDefault("false")
                    readOnly: Boolean = false,
                    modifier: Modifier = Modifier
                ) {}

                @SduiComponent
                @Composable
                fun ActionButton(
                    onClick: () -> Unit,
                    @SduiDefault("true")
                    enabled: Boolean = true,
                    @SduiDefault("false")
                    loading: Boolean = false,
                    @SduiDefault("false")
                    selected: Boolean = false,
                    modifier: Modifier = Modifier
                ) {}
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:interactive-test",
                        "anysdui.libraryVersion" to "1.0.0",
                    )
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)

        val kspDir = compilation.kspSourcesDir
        val catalogFile = kspDir.walkTopDown().firstOrNull { it.name == "catalog.json" }
        assertNotNull(catalogFile, "catalog.json should be generated")

        val catalogJson = Json.parseToJsonElement(catalogFile.readText()).jsonObject
        val components = catalogJson["components"]?.jsonObject
        assertNotNull(components, "components section missing")

        // 1. StaticContainer has a composable lambda slot; it must NOT have action states (pressed,
        // hovered, focused)
        val staticContainer = components["StaticContainer"]?.jsonObject
        assertNotNull(staticContainer, "StaticContainer missing")
        val containerStateSupport = staticContainer["x-stateSupport"]?.jsonArray
        assertTrue(
            containerStateSupport == null || containerStateSupport.isEmpty(),
            "Static container must not have state support",
        )

        // 2. InteractiveInput has enabled and readOnly
        val interactiveInput = components["InteractiveInput"]?.jsonObject
        assertNotNull(interactiveInput, "InteractiveInput missing")
        val inputStates =
            interactiveInput["x-stateSupport"]
                ?.jsonArray
                ?.map { it.jsonPrimitive.content }
                ?.sorted()
        assertEquals(listOf("disabled", "readOnly"), inputStates)

        // 3. ActionButton has onClick, enabled, loading, and selected
        val actionButton = components["ActionButton"]?.jsonObject
        assertNotNull(actionButton, "ActionButton missing")
        val buttonStates =
            actionButton["x-stateSupport"]?.jsonArray?.map { it.jsonPrimitive.content }?.sorted()
        assertEquals(
            listOf("disabled", "focused", "hovered", "loading", "pressed", "selected"),
            buttonStates,
        )
    }

    /** #520: only a callback carrying `@SduiUserGesture` is generated as a user activation. */
    @Test
    fun `test only an SduiUserGesture callback is emitted as a user activation`() {
        val source =
            SourceFile.kotlin(
                "GestureComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiUserGesture

                @SduiComponent
                @Composable
                fun Viewer(
                    @SduiUserGesture onClick: () -> Unit,
                    onLoadError: () -> Unit
                ) {}
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:gesture-test",
                        "anysdui.libraryVersion" to "1.0.0",
                    )
            }

        assertEquals(KotlinCompilation.ExitCode.OK, compilation.compile().exitCode)

        val rendererFile =
            compilation.kspSourcesDir.walkTopDown().firstOrNull { it.name.endsWith("Renderer.kt") }
        assertNotNull(rendererFile, "Renderer.kt should be generated")
        val rendererContent = rendererFile.readText()
        assertTrue(
            rendererContent.contains(
                "onClick = scope.action(node, \"onClick\", userActivated = true)"
            ),
            rendererContent,
        )
        assertTrue(
            rendererContent.contains("onLoadError = scope.action(node, \"onLoadError\")"),
            rendererContent,
        )
    }

    @Test
    fun `test SduiTheme SHAPE generates ShapeRef enum in types and resolveDsShape in mappers`() {
        val source =
            SourceFile.kotlin(
                "ShapeTheme.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import androidx.compose.ui.graphics.Shape
                import androidx.compose.foundation.shape.RoundedCornerShape
                import dev.fediim.anysdui.annotations.ResType
                import dev.fediim.anysdui.annotations.SduiTheme
                import dev.fediim.anysdui.annotations.SduiComponent

                object DsTheme

                @SduiTheme(ResType.SHAPE)
                object TestShapes {
                    val small: Shape
                        @Composable
                        get() = RoundedCornerShape(4)
                    val medium: Shape
                        @Composable
                        get() = RoundedCornerShape(8)
                    val large: Shape
                        @Composable
                        get() = RoundedCornerShape(16)
                }

                @SduiComponent
                @Composable
                fun ShapeBox() {}
                """
                    .trimIndent(),
            )

        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:shape-test",
                        "anysdui.libraryVersion" to "1.0.0",
                    )
            }

        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode)

        val kspDir = compilation.kspSourcesDir
        val typesFile =
            kspDir.walkTopDown().firstOrNull {
                it.name.startsWith("anysdui_types.") && it.name.endsWith(".json")
            }
        assertNotNull(typesFile, "anysdui_types.*.json should be generated")

        val typesJson = Json.parseToJsonElement(typesFile.readText()).jsonObject
        val shapeRef = typesJson["\$defs"]?.jsonObject?.get("ShapeRef")?.jsonObject
        assertNotNull(shapeRef, "ShapeRef definition missing")

        val oneOf = shapeRef["oneOf"]?.jsonArray
        assertNotNull(oneOf, "oneOf missing in ShapeRef")
        val shapeBranch = oneOf.firstNotNullOfOrNull { branch ->
            val props = branch.jsonObject["properties"]?.jsonObject
            if (props?.get("type")?.jsonObject?.get("const")?.jsonPrimitive?.content == "shape") {
                branch.jsonObject
            } else null
        }
        assertNotNull(shapeBranch, "shape branch in ShapeRef missing")
        val enumValues =
            shapeBranch["properties"]
                ?.jsonObject
                ?.get("value")
                ?.jsonObject
                ?.get("enum")
                ?.jsonArray
                ?.map { it.jsonPrimitive.content }
                ?.sorted()
        assertEquals(listOf("large", "medium", "small"), enumValues)

        // Verify Mappers.kt has resolveDsShape
        val mappersFile = kspDir.walkTopDown().firstOrNull { it.name == "Mappers.kt" }
        assertNotNull(mappersFile, "Mappers.kt should be generated")
        val mappersContent = mappersFile.readText()
        assertTrue(
            mappersContent.contains(
                "fun resolveDsShape(token: String): androidx.compose.ui.graphics.Shape"
            ),
            "Mappers.kt should contain resolveDsShape",
        )
        assertTrue(
            mappersContent.contains("\"small\" -> dev.fediim.anysdui.test.TestShapes.small"),
            "Mappers.kt should map small token",
        )

        // Verify Renderer overrides resolveShape
        val rendererFile = kspDir.walkTopDown().firstOrNull { it.name.endsWith("Renderer.kt") }
        assertNotNull(rendererFile, "Renderer.kt should be generated")
        val rendererContent = rendererFile.readText()
        assertTrue(
            rendererContent.contains(
                "override fun resolveShape(token: String): androidx.compose.ui.graphics.Shape ="
            ),
            "Renderer should override resolveShape",
        )
    }

    private fun readinessCompilation(name: String, body: String) =
        KotlinCompilation().apply {
            useKsp2()
            sources =
                listOf(
                    SourceFile.kotlin(
                        "$name.kt",
                        """
                        package dev.fediim.anysdui.test

                        import androidx.compose.runtime.Composable
                        import androidx.compose.ui.Modifier
                        import kotlinx.serialization.json.JsonObject
                        import dev.fediim.anysdui.annotations.SduiComponent
                        import dev.fediim.anysdui.annotations.SduiReadyWhenResolved
                        """
                            .trimIndent() + "\n\n" + body.trimIndent(),
                    )
                )
            symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
            inheritClassPath = true
            kspArgs =
                mutableMapOf(
                    "anysdui.catalogId" to "urn:anysdui:readiness-test",
                    "anysdui.libraryVersion" to "1.0.0",
                )
        }

    /**
     * #975: a `Double` parameter is decoded like the other number types; before, the generated
     * renderer did not compile.
     */
    @Test
    fun `test a Double parameter is decoded in the generated renderer`() {
        val renderer =
            readinessCompilation(
                    "DoubleComponents",
                    """
            @SduiComponent
            @Composable
            fun Gauge(
                level: Double,
                limit: Double?,
                @dev.fediim.anysdui.annotations.SduiDefault("1.5") step: Double = 1.5,
                @dev.fediim.anysdui.annotations.SduiDefault("null") mark: Double? = null
            ) {}
        """,
                )
                .rendererText()
        assertTrue(
            "scope.number(node, \"level\") ?: throw SduiDecodeException(\"Double\", \"level is required for Gauge\")" in
                renderer,
            renderer,
        )
        assertTrue(
            "scope.number(node, \"limit\") ?: throw SduiDecodeException(\"Double\", \"limit is required for Gauge\")" in
                renderer,
            renderer,
        )
        assertTrue("scope.number(node, \"step\") ?: 1.5" in renderer, renderer)
        assertTrue("scope.number(node, \"mark\") ?: null" in renderer, renderer)
    }

    private fun KotlinCompilation.rendererText(): String {
        assertEquals(KotlinCompilation.ExitCode.OK, compile().exitCode)
        return assertNotNull(
                kspSourcesDir.walkTopDown().firstOrNull { it.name.endsWith("Renderer.kt") }
            )
            .readText()
    }

    /**
     * #480: a parameter carrying `@SduiReadyWhenResolved` makes its component wait for that
     * property.
     */
    @Test
    fun `test SduiReadyWhenResolved parameters are emitted as the renderer's isReady`() {
        val renderer =
            readinessCompilation(
                    "ReadyComponents",
                    """
            @SduiComponent
            @Composable
            fun Card(@SduiReadyWhenResolved title: String, @SduiReadyWhenResolved subtitle: String, body: String) {}

            @SduiComponent
            @Composable
            fun Plain(text: String) {}
        """,
                )
                .rendererText()

        assertTrue(
            "override fun isReady(node: ComponentNode, scope: RenderScope): Boolean =" in renderer,
            renderer,
        )
        assertTrue(
            "\"Card\" -> scope.isResolved(node, \"title\") && scope.isResolved(node, \"subtitle\")" in
                renderer,
            renderer,
        )
        assertTrue("            else -> true" in renderer, renderer)
        assertFalse("\"Plain\" -> scope.isResolved" in renderer, renderer)
        assertFalse("isResolved(node, \"body\")" in renderer, renderer)
    }

    @Test
    fun `test a catalog without SduiReadyWhenResolved emits no isReady`() {
        val renderer =
            readinessCompilation(
                    "PlainComponents",
                    """
            @SduiComponent
            @Composable
            fun Plain(text: String) {}
        """,
                )
                .rendererText()

        assertFalse("isReady" in renderer, renderer)
        assertFalse("isResolved" in renderer, renderer)
    }

    @Test
    fun `test SduiReadyWhenResolved on a parameter that is not a bound value fails the build`() {
        val cases =
            mapOf(
                "onClick" to "fun Bad(@SduiReadyWhenResolved onClick: () -> Unit) {}",
                "content" to "fun Bad(@SduiReadyWhenResolved content: @Composable () -> Unit) {}",
                "modifier" to "fun Bad(@SduiReadyWhenResolved modifier: Modifier = Modifier) {}",
                "value" to
                    "fun Bad(@SduiReadyWhenResolved value: String, onValueChange: (String) -> Unit) {}",
                "raw" to "fun Bad(@SduiReadyWhenResolved raw: JsonObject) {}",
            )
        for ((param, declaration) in cases) {
            val result =
                readinessCompilation("Bad_$param", "@SduiComponent\n@Composable\n$declaration")
                    .compile()
            assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode, param)
            assertTrue(
                "Parameter '$param' in component 'Bad' cannot carry @SduiReadyWhenResolved" in
                    result.messages,
                "$param: ${result.messages}",
            )
        }
    }

    // #613: such a component used to fail only in the generated renderer, with no message naming
    // it.
    @Test
    fun `test a one-argument onValueChange without a two-way value fails the build and names the component`() {
        val cases =
            mapOf(
                "fun Bad(value: Int, onValueChange: (Int) -> Unit) {}" to
                    "Component 'Bad' declares a one-argument onValueChange but has a 'value' of type kotlin.Int:",
                "fun Bad(value: Boolean?, onValueChange: (Boolean?) -> Unit) {}" to
                    "Component 'Bad' declares a one-argument onValueChange but has a 'value' of type kotlin.Boolean?:",
                "fun Bad(onValueChange: (String) -> Unit) {}" to
                    "Component 'Bad' declares a one-argument onValueChange but has no 'value' parameter:",
            )
        cases.entries.forEachIndexed { index, (declaration, message) ->
            val result =
                readinessCompilation("BadPair_$index", "@SduiComponent\n@Composable\n$declaration")
                    .compile()
            assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode, declaration)
            assertTrue(message in result.messages, "$declaration: ${result.messages}")
        }
    }

    @Test
    fun `test a composable slot named onValueChange is not reported as a broken pair`() {
        val result =
            readinessCompilation(
                    "SlotNamedOnValueChange",
                    "@SduiComponent\n@Composable\nfun Ok(value: Int, onValueChange: @Composable (Int) -> Unit) {}",
                )
                .compile()
        assertFalse("declares a one-argument onValueChange" in result.messages, result.messages)
    }

    // LLM-02 (#345): catalog.bundle.json, the self-contained inlineCatalogs form of catalog.json.

    private fun bundleCompilation() =
        KotlinCompilation().apply {
            useKsp2()
            sources =
                listOf(
                    SourceFile.kotlin(
                        "BundleComponents.kt",
                        """
                        package dev.fediim.anysdui.test

                        import androidx.compose.runtime.Composable
                        import androidx.compose.ui.Modifier
                        import androidx.compose.ui.graphics.Color
                        import dev.fediim.anysdui.annotations.ResType
                        import dev.fediim.anysdui.annotations.SduiComponent
                        import dev.fediim.anysdui.annotations.SduiDefault
                        import dev.fediim.anysdui.annotations.SduiRes
                        import dev.fediim.anysdui.annotations.SduiTheme

                        @SduiTheme(ResType.COLOR)
                        class BundleColors(val primary: Color)

                        object DsTheme { val colors = BundleColors(Color(0)) }

                        @SduiComponent
                        @Composable
                        fun BundleText(text: String, modifier: Modifier, @SduiRes(ResType.COLOR) @SduiDefault("DsTheme.colors.primary") tint: Color) {}

                        @SduiComponent
                        @Composable
                        fun BundleButton(label: String, onClick: () -> Unit) {}
                        """
                            .trimIndent(),
                    )
                )
            symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
            inheritClassPath = true
            kspArgs =
                mutableMapOf(
                    "anysdui.catalogId" to "urn:anysdui:test",
                    "anysdui.libraryVersion" to "1.0.0",
                )
        }

    private fun compiledBundle(): Pair<File, File> {
        val compilation = bundleCompilation()
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        val files = compilation.kspSourcesDir.walkTopDown()
        val bundle = files.firstOrNull { it.name == "catalog.bundle.json" }
        val catalog =
            compilation.kspSourcesDir.walkTopDown().firstOrNull { it.name == "catalog.json" }
        assertNotNull(bundle, "catalog.bundle.json should be generated")
        assertNotNull(catalog, "catalog.json should be generated")
        return catalog to bundle
    }

    /** Every `$ref` string in [node]. */
    private fun refsOf(node: JsonElement): List<String> =
        when (node) {
            is JsonObject ->
                node.flatMap { (key, value) ->
                    if (key == "\$ref" && value is JsonPrimitive) listOf(value.content)
                    else refsOf(value)
                }
            is JsonArray -> node.flatMap { refsOf(it) }
            else -> emptyList()
        }

    /**
     * Resolves the in-document JSON pointer of [ref] (`#/a/b`) in [root], or null when it names
     * nothing.
     */
    private fun resolvePointer(root: JsonElement, ref: String): JsonElement? =
        ref.removePrefix("#")
            .split('/')
            .drop(1)
            .map { it.replace("~1", "/").replace("~0", "~") }
            .fold(root as JsonElement?) { node, token -> (node as? JsonObject)?.get(token) }

    @Test
    fun `test catalog bundle is self-contained and keeps the catalog's top level`() {
        val (catalogFile, bundleFile) = compiledBundle()
        val catalog = Json.parseToJsonElement(catalogFile.readText()).jsonObject
        val bundle = Json.parseToJsonElement(bundleFile.readText()).jsonObject

        val refs = refsOf(bundle)
        assertTrue(
            refs.any { "/\$defs/" in it && it.startsWith("#/components/") },
            "expected inlined definitions, refs: $refs",
        )
        refs.forEach { ref ->
            assertTrue(ref.startsWith("#/"), "external \$ref left in the bundle: $ref")
            assertNotNull(resolvePointer(bundle, ref), "\$ref $ref names nothing inside the bundle")
        }
        assertEquals(catalog.keys, bundle.keys)
        assertEquals(setOf("anyComponent", "anyFunction"), bundle["\$defs"]!!.jsonObject.keys)
        bundle["functions"]!!.jsonObject.forEach { (name, schema) ->
            assertFalse("\$defs" in schema.jsonObject, "function $name carries \$defs")
        }
    }

    @Test
    fun `test catalog bundle is byte-stable across compilations`() {
        val first = compiledBundle().second.readBytes()
        val second = compiledBundle().second.readBytes()
        assertTrue(
            first.contentEquals(second),
            "two compilations wrote different catalog.bundle.json",
        )
    }

    private val minimalCatalog = buildJsonObject {
        put("catalogId", "urn:test")
        put(
            "components",
            buildJsonObject {
                put("A", buildJsonObject { put("\$ref", "common_types.json#/\$defs/X") })
            },
        )
        put("functions", buildJsonObject {})
        put(
            "\$defs",
            buildJsonObject {
                put("anyComponent", buildJsonObject {})
                put("anyFunction", buildJsonObject {})
            },
        )
    }

    @Test
    fun `test catalog bundle refuses a definition named in both files`() {
        val common = buildJsonObject {
            put("\$defs", buildJsonObject { put("X", buildJsonObject {}) })
        }
        val extension = buildJsonObject {
            put("\$id", "anysdui_types.test.json")
            put("\$defs", buildJsonObject { put("X", buildJsonObject {}) })
        }
        val error = runCatching {
            buildCatalogBundle(minimalCatalog, extension, common)
        }
            .exceptionOrNull()
        assertTrue(error is IllegalStateException && "[X]" in error.message.orEmpty(), "got $error")
    }

    @Test
    fun `test catalog bundle refuses a pointer into a definition`() {
        val catalog = buildJsonObject {
            put("catalogId", "urn:test")
            put(
                "components",
                buildJsonObject {
                    put(
                        "A",
                        buildJsonObject {
                            put("\$ref", "common_types.json#/\$defs/X/properties/b")
                        },
                    )
                },
            )
            put(
                "\$defs",
                buildJsonObject {
                    put("anyComponent", buildJsonObject {})
                    put("anyFunction", buildJsonObject {})
                },
            )
        }
        val common = buildJsonObject {
            put("\$defs", buildJsonObject { put("b", buildJsonObject {}) })
        }
        val extension = buildJsonObject {
            put("\$id", "anysdui_types.test.json")
            put("\$defs", buildJsonObject {})
        }
        val error = runCatching { buildCatalogBundle(catalog, extension, common) }.exceptionOrNull()
        assertTrue(
            error is IllegalStateException && "/properties/b" in error.message.orEmpty(),
            "got $error",
        )
    }

    @Test
    fun `test catalog bundle refuses an unknown reference form`() {
        val common = buildJsonObject {
            put(
                "\$defs",
                buildJsonObject {
                    put("X", buildJsonObject { put("\$ref", "https://example.com/x.json") })
                },
            )
        }
        val extension = buildJsonObject {
            put("\$id", "anysdui_types.test.json")
            put("\$defs", buildJsonObject {})
        }
        val error = runCatching {
            buildCatalogBundle(minimalCatalog, extension, common)
        }
            .exceptionOrNull()
        assertTrue(
            error is IllegalStateException &&
                "https://example.com/x.json" in error.message.orEmpty(),
            "got $error",
        )
    }

    private class BasicStyleRun(
        val exitCode: KotlinCompilation.ExitCode,
        val messages: String,
        val dir: File,
    )

    private fun compileBasicStyle(vararg options: Pair<String, String>): BasicStyleRun {
        val source =
            SourceFile.kotlin(
                "Weighted.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiCatalog
                import dev.fediim.anysdui.annotations.SduiComponent

                @SduiCatalog(catalogId = "https://example.com/catalog.json")
                object WeightedCatalog

                @SduiComponent
                @Composable
                fun Pane(title: String) {}
                """
                    .trimIndent(),
            )
        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogSlug" to "weighted",
                        "anysdui.schemaStyle" to "a2ui-basic",
                        *options,
                    )
            }
        val result = compilation.compile()
        return BasicStyleRun(result.exitCode, result.messages, compilation.kspSourcesDir)
    }

    private fun File.catalogJson(): JsonObject =
        Json.parseToJsonElement(walkTopDown().first { it.name == "catalog.json" }.readText())
            .jsonObject

    @Test
    fun `test componentWeight false leaves weight out and the default keeps it`() {
        val offRun = compileBasicStyle("anysdui.componentWeight" to "false")
        assertEquals(KotlinCompilation.ExitCode.OK, offRun.exitCode, offRun.messages)
        val off =
            offRun.dir.catalogJson().getValue("components").jsonObject.getValue("Pane").jsonObject
        assertFalse("weight" in off.getValue("properties").jsonObject)

        val defaultRun = compileBasicStyle()
        val onRun = compileBasicStyle("anysdui.componentWeight" to "true")
        assertEquals(KotlinCompilation.ExitCode.OK, defaultRun.exitCode)
        assertEquals(KotlinCompilation.ExitCode.OK, onRun.exitCode)
        assertTrue(
            "weight" in
                defaultRun.dir
                    .catalogJson()
                    .getValue("components")
                    .jsonObject
                    .getValue("Pane")
                    .jsonObject
                    .getValue("properties")
                    .jsonObject
        )
        assertEquals(defaultRun.dir.catalogJson(), onRun.dir.catalogJson())
    }

    @Test
    fun `test componentWeight with another value fails compilation`() {
        val run = compileBasicStyle("anysdui.componentWeight" to "maybe")
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, run.exitCode)
        assertTrue("anysdui.componentWeight" in run.messages, run.messages)
    }

    @Test
    fun `test functionSets mcp emits callMcpTool equal to upstream`() {
        val run = compileBasicStyle("anysdui.functionSets" to "mcp")
        assertEquals(KotlinCompilation.ExitCode.OK, run.exitCode, run.messages)
        val upstream =
            Json.parseToJsonElement(
                    File(dev.fediim.anysdui.contract.A2uiSchemas.specDir, "mcp_catalog.json")
                        .readText()
                )
                .jsonObject
                .getValue("functions")
                .jsonObject
                .getValue("callMcpTool")
        assertEquals(
            upstream,
            run.dir.catalogJson().getValue("functions").jsonObject["callMcpTool"],
        )
    }

    @Test
    fun `slot lambdas render through the enclosing render scope`() {
        val source =
            SourceFile.kotlin(
                "SlotComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.foundation.layout.BoxScope
                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiChild
                import dev.fediim.anysdui.annotations.SduiChildren
                import dev.fediim.anysdui.annotations.SduiComponent

                object DsTheme

                @SduiComponent
                @Composable
                fun ListSlot(@SduiChildren items: @Composable () -> Unit) {}

                @SduiComponent
                @Composable
                fun ChildSlot(@SduiChild only: @Composable () -> Unit) {}

                @SduiComponent
                @Composable
                fun ScopedSlot(@SduiChildren inner: @Composable BoxScope.() -> Unit) {}
                """
                    .trimIndent(),
            )
        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:test-slots",
                        "anysdui.libraryVersion" to "1.0.0",
                    )
            }
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        val rendererContent =
            compilation.kspSourcesDir
                .walkTopDown()
                .first { it.name == "TestSlotsRenderer.kt" }
                .readText()
        for (slot in listOf("items", "only", "inner")) {
            assertTrue(
                rendererContent.contains("$slot = { scope.RenderSlot(node, \"$slot\") }"),
                slot,
            )
        }
        assertEquals(3, Regex("RenderSlot\\(").findAll(rendererContent).count())
    }
}
