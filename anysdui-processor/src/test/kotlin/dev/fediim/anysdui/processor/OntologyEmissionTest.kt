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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

/** RG-02 (#2035): ontology, containment, and scope metadata emission in KSP output. */
class OntologyEmissionTest {

    private fun compile(
        source: SourceFile,
        extraArgs: Map<String, String> = emptyMap(),
    ): Pair<KotlinCompilation.ExitCode, Pair<String, File>> {
        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                            "anysdui.catalogId" to "urn:anysdui:ontology-test",
                            "anysdui.libraryVersion" to "1.0.0",
                        )
                        .apply { putAll(extraArgs) }
            }
        val result = compilation.compile()
        return result.exitCode to (result.messages to compilation.kspSourcesDir)
    }

    private fun JsonObject.ontologyOf(component: String): JsonObject =
        getValue("components")
            .jsonObject
            .getValue(component)
            .jsonObject
            .getValue("metadata")
            .jsonObject
            .getValue("extensions")
            .jsonObject
            .getValue("anysdui_ontology")
            .jsonObject

    private fun JsonObject.ownPropertiesOf(component: String): JsonObject =
        getValue("components")
            .jsonObject
            .getValue(component)
            .jsonObject
            .getValue("allOf")
            .jsonArray
            .last()
            .jsonObject
            .getValue("properties")
            .jsonObject

    @Test
    fun `derives deterministic role traits valueType and respects explicit SduiRole`() {
        val source =
            SourceFile.kotlin(
                "OntologyComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.*
                import kotlinx.serialization.json.JsonArray

                object DsTheme
                interface RowScope
                interface CustomScope

                @SduiComponent
                @Composable
                fun DisplayBadge(text: String) {}

                @SduiComponent
                @Composable
                fun SlotCard(content: @Composable RowScope.() -> Unit) {}

                @SduiComponent
                @Composable
                fun ActionBtn(
                    @SduiChild child: @Composable () -> Unit,
                    @SduiUserGesture onClick: () -> Unit,
                ) {}

                @SduiComponent
                @SduiCheckable
                @Composable
                fun TextInput(value: String, onValueChange: (String) -> Unit) {}

                @SduiComponent
                @Composable
                fun ToggleInput(value: Boolean, onValueChange: (Boolean) -> Unit) {}

                @SduiComponent
                @Composable
                fun NumericInput(value: Float, onValueChange: (Float) -> Unit) {}

                @SduiComponent
                @Composable
                fun MultiSelectInput(value: List<String>, onValueChange: (List<String>) -> Unit) {}

                @SduiRole(SduiSemanticRole.NAVIGATION, "bounded_height")
                @SduiAllowedParents("Surface", "AppShell")
                @SduiAllowedChildren("NavItem")
                @SduiComponent
                @Composable
                fun NavBar(
                    @SduiScope("CustomScope")
                    @SduiSchema("{\"type\":\"array\",\"items\":{\"type\":\"object\",\"properties\":{\"child\":{\"\${'$'}ref\":\"common_types.json#/\${'$'}defs/Child\"}},\"required\":[\"child\"]}}")
                    items: JsonArray,
                    @SduiDefault("0")
                    @SduiRequiresScope("RowScope", "ColumnScope", "RowScope")
                    badgeCount: Int = 0,
                ) {}
                """
                    .trimIndent(),
            )
        val (exitCode, result) = compile(source)
        val (messages, kspDir) = result
        assertEquals(KotlinCompilation.ExitCode.OK, exitCode, messages)

        val catalogText = kspDir.walkTopDown().first { it.name == "catalog.json" }.readText()
        assertEquals(emptyList(), A2uiSchemas.validateCatalog(catalogText))

        val catalog = Json.parseToJsonElement(catalogText).jsonObject

        val display = catalog.ontologyOf("DisplayBadge")
        assertEquals("display", display.getValue("role").jsonPrimitive.content)
        assertEquals(emptyList(), display.getValue("traits").jsonArray.toList())
        assertNull(display["valueType"])

        val card = catalog.ontologyOf("SlotCard")
        assertEquals("container", card.getValue("role").jsonPrimitive.content)
        assertEquals(
            listOf("has_children", "horizontal_container"),
            card.getValue("traits").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf("content"),
            card.getValue("paramOrder").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(
            "RowScope",
            catalog
                .ownPropertiesOf("SlotCard")
                .getValue("content")
                .jsonObject["x-scope"]
                ?.jsonPrimitive
                ?.content,
        )

        val action = catalog.ontologyOf("ActionBtn")
        assertEquals("action", action.getValue("role").jsonPrimitive.content)
        assertEquals(
            listOf("has_children", "interactive"),
            action.getValue("traits").jsonArray.map { it.jsonPrimitive.content },
        )

        val textInput = catalog.ontologyOf("TextInput")
        assertEquals("input", textInput.getValue("role").jsonPrimitive.content)
        assertEquals(
            listOf("checkable", "interactive", "text_input", "two_way"),
            textInput.getValue("traits").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals("string", textInput.getValue("valueType").jsonPrimitive.content)
        assertEquals(
            listOf("value"),
            textInput.getValue("paramOrder").jsonArray.map { it.jsonPrimitive.content },
        )

        val toggleOnt = catalog.ontologyOf("ToggleInput")
        assertEquals("boolean", toggleOnt.getValue("valueType").jsonPrimitive.content)
        assertTrue(
            "toggle_input" in
                toggleOnt.getValue("traits").jsonArray.map { it.jsonPrimitive.content }
        )

        val numOnt = catalog.ontologyOf("NumericInput")
        assertEquals("number", numOnt.getValue("valueType").jsonPrimitive.content)
        assertTrue(
            "slider_input" in numOnt.getValue("traits").jsonArray.map { it.jsonPrimitive.content }
        )

        val multiOnt = catalog.ontologyOf("MultiSelectInput")
        assertEquals("stringList", multiOnt.getValue("valueType").jsonPrimitive.content)
        assertTrue(
            "choice_input" in multiOnt.getValue("traits").jsonArray.map { it.jsonPrimitive.content }
        )

        val navBarComp = catalog.getValue("components").jsonObject.getValue("NavBar").jsonObject
        assertEquals(
            listOf("Surface", "AppShell"),
            navBarComp.getValue("allowedParents").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf("NavItem"),
            navBarComp.getValue("allowedChildren").jsonArray.map { it.jsonPrimitive.content },
        )
        val navBarOnt = catalog.ontologyOf("NavBar")
        assertEquals("navigation", navBarOnt.getValue("role").jsonPrimitive.content)
        assertEquals(
            listOf("bounded_children", "bounded_height", "has_children", "requires_parent"),
            navBarOnt.getValue("traits").jsonArray.map { it.jsonPrimitive.content },
        )
        val navBarProps = catalog.ownPropertiesOf("NavBar")
        // @SduiScope applies before @SduiSchema early return.
        assertEquals(
            "CustomScope",
            navBarProps.getValue("items").jsonObject.getValue("x-scope").jsonPrimitive.content,
        )
        assertEquals(
            listOf("ColumnScope", "RowScope"),
            navBarProps
                .getValue("badgeCount")
                .jsonObject
                .getValue("x-requiresScope")
                .jsonArray
                .map { it.jsonPrimitive.content },
        )

        // GenerationProfileEmitter strips metadata, allowedParents, allowedChildren,
        // x-requiresScope,
        // while keeping x-scope.
        val profileFile =
            kspDir.walkTopDown().first { it.name.endsWith(".generation-profile.json") }
        val profile = Json.parseToJsonElement(profileFile.readText()).jsonObject
        val profileNav = profile.getValue("components").jsonObject.getValue("NavBar").jsonObject
        assertFalse("metadata" in profileNav)
        assertFalse("allowedParents" in profileNav)
        assertFalse("allowedChildren" in profileNav)
        val profileNavProps = profileNav.getValue("properties").jsonObject
        assertEquals(
            JsonPrimitive("CustomScope"),
            profileNavProps.getValue("items").jsonObject["x-scope"],
        )
        assertFalse("x-requiresScope" in profileNavProps.getValue("badgeCount").jsonObject)
        assertFalse("x-requiresScope" in profile.toString())
    }

    @Test
    fun `emits x-requiresScope on scoped ModifierOps and a2ui-basic weight property`() {
        val source =
            SourceFile.kotlin(
                "BasicWithModifier.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import androidx.compose.ui.Modifier
                import dev.fediim.anysdui.annotations.SduiComponent

                object DsTheme

                @SduiComponent
                @Composable
                fun BoxItem(text: String, modifier: Modifier = Modifier) {}
                """
                    .trimIndent(),
            )
        val (exitCode, result) =
            compile(
                source,
                extraArgs =
                    mapOf(
                        "anysdui.catalogSlug" to "scoped-test",
                        "anysdui.schemaStyle" to "a2ui-basic",
                        "anysdui.componentWeight" to "true",
                    ),
            )
        val (messages, kspDir) = result
        assertEquals(KotlinCompilation.ExitCode.OK, exitCode, messages)

        val catalog =
            Json.parseToJsonElement(
                    kspDir.walkTopDown().first { it.name == "catalog.json" }.readText()
                )
                .jsonObject
        val weightSchema =
            catalog
                .getValue("components")
                .jsonObject
                .getValue("BoxItem")
                .jsonObject
                .getValue("properties")
                .jsonObject
                .getValue("weight")
                .jsonObject
        assertEquals(
            listOf("ColumnScope", "RowScope"),
            weightSchema.getValue("x-requiresScope").jsonArray.map { it.jsonPrimitive.content },
        )

        val types =
            Json.parseToJsonElement(
                    kspDir
                        .walkTopDown()
                        .first { it.name == "anysdui_types.scoped-test.json" }
                        .readText()
                )
                .jsonObject
        val branches =
            types
                .getValue("\$defs")
                .jsonObject
                .getValue("ModifierOps")
                .jsonObject
                .getValue("items")
                .jsonObject
                .getValue("anyOf")
                .jsonArray
                .map { it.jsonObject }

        fun scopesForOp(opName: String): List<String>? =
            branches
                .first {
                    it.getValue("properties")
                        .jsonObject
                        .getValue("type")
                        .jsonObject
                        .getValue("const")
                        .jsonPrimitive
                        .content == opName
                }["x-requiresScope"]
                ?.jsonArray
                ?.map { it.jsonPrimitive.content }

        assertEquals(listOf("ColumnScope", "RowScope"), scopesForOp("weight"))
        assertEquals(listOf("ColumnScope"), scopesForOp("alignHorizontally"))
        assertEquals(listOf("RowScope"), scopesForOp("alignVertically"))
        assertEquals(listOf("BoxScope"), scopesForOp("align"))
        assertNull(scopesForOp("padding"))
    }

    @Test
    fun `rejects empty or non-UAX-31 SduiAllowedParents and SduiAllowedChildren`() {
        val emptyParents =
            SourceFile.kotlin(
                "BadParents.kt",
                """
                package dev.fediim.anysdui.test
                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.*
                object DsTheme
                @SduiAllowedParents
                @SduiComponent @Composable
                fun BadChild(text: String) {}
                """
                    .trimIndent(),
            )
        val (exitEmpty, msgEmpty) = compile(emptyParents)
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, exitEmpty, msgEmpty.first)
        assertTrue(msgEmpty.first.contains("SduiAllowedParents"), msgEmpty.first)

        val invalidChildren =
            SourceFile.kotlin(
                "BadChildren.kt",
                """
                package dev.fediim.anysdui.test
                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.*
                object DsTheme
                @SduiAllowedChildren("Bad-Child")
                @SduiComponent @Composable
                fun BadParent(text: String) {}
                """
                    .trimIndent(),
            )
        val (exitInvalid, msgInvalid) = compile(invalidChildren)
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, exitInvalid, msgInvalid.first)
        assertTrue(msgInvalid.first.contains("Bad-Child"), msgInvalid.first)
    }

    @Test
    fun `rejects blank SduiScope and empty SduiRequiresScope`() {
        val blankScope =
            SourceFile.kotlin(
                "BlankScope.kt",
                """
                package dev.fediim.anysdui.test
                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.*
                object DsTheme
                @SduiComponent @Composable
                fun BadSlot(@SduiScope("  ") content: @Composable () -> Unit) {}
                """
                    .trimIndent(),
            )
        val (exitScope, msgScope) = compile(blankScope)
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, exitScope, msgScope.first)
        assertTrue(msgScope.first.contains("@SduiScope"), msgScope.first)

        val emptyRequires =
            SourceFile.kotlin(
                "EmptyRequires.kt",
                """
                package dev.fediim.anysdui.test
                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.*
                object DsTheme
                @SduiComponent @Composable
                fun BadParam(@SduiRequiresScope(" ") weight: Int = 1) {}
                """
                    .trimIndent(),
            )
        val (exitReq, msgReq) = compile(emptyRequires)
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, exitReq, msgReq.first)
        assertTrue(msgReq.first.contains("@SduiRequiresScope"), msgReq.first)
    }

    @Test
    fun `unannotated custom KSP catalog infers paramOrder excluding modifier and container input traits across schema styles`() {
        val source =
            SourceFile.kotlin(
                "CustomDesignSystem.kt",
                """
                package dev.fediim.anysdui.custom

                import androidx.compose.runtime.Composable
                import androidx.compose.ui.Modifier
                import dev.fediim.anysdui.annotations.*

                object CustomTheme
                interface RowScope
                interface ColumnScope

                @SduiComponent
                @Composable
                fun CustomPillRow(
                    modifier: Modifier = Modifier,
                    title: String,
                    content: @Composable RowScope.() -> Unit,
                ) {}

                @SduiComponent
                @Composable
                fun CustomStack(
                    content: @Composable ColumnScope.() -> Unit,
                    modifier: Modifier = Modifier,
                ) {}

                @SduiComponent
                @Composable
                fun CustomField(
                    label: String,
                    value: String,
                    onValueChange: (String) -> Unit,
                    modifier: Modifier = Modifier,
                ) {}
                """
                    .trimIndent(),
            )
        for (style in listOf("anysdui", "a2ui-basic")) {
            val (exitCode, result) =
                compile(
                    source,
                    extraArgs =
                        mapOf(
                            "anysdui.catalogSlug" to "custom-$style",
                            "anysdui.schemaStyle" to style,
                            "anysdui.componentModifier" to "true",
                        ),
                )
            val (messages, kspDir) = result
            assertEquals(KotlinCompilation.ExitCode.OK, exitCode, messages)
            val catalog =
                Json.parseToJsonElement(
                        kspDir.walkTopDown().first { it.name == "catalog.json" }.readText()
                    )
                    .jsonObject

            val rowOnt = catalog.ontologyOf("CustomPillRow")
            assertEquals("container", rowOnt.getValue("role").jsonPrimitive.content)
            assertEquals(
                listOf("title", "content"),
                rowOnt.getValue("paramOrder").jsonArray.map { it.jsonPrimitive.content },
            )
            assertTrue(
                "horizontal_container" in
                    rowOnt.getValue("traits").jsonArray.map { it.jsonPrimitive.content }
            )

            val stackOnt = catalog.ontologyOf("CustomStack")
            assertEquals(
                listOf("content"),
                stackOnt.getValue("paramOrder").jsonArray.map { it.jsonPrimitive.content },
            )
            assertTrue(
                "vertical_container" in
                    stackOnt.getValue("traits").jsonArray.map { it.jsonPrimitive.content }
            )

            val fieldOnt = catalog.ontologyOf("CustomField")
            assertEquals("input", fieldOnt.getValue("role").jsonPrimitive.content)
            assertEquals(
                listOf("label", "value"),
                fieldOnt.getValue("paramOrder").jsonArray.map { it.jsonPrimitive.content },
            )
            assertEquals(
                listOf("interactive", "text_input", "two_way"),
                fieldOnt.getValue("traits").jsonArray.map { it.jsonPrimitive.content },
            )
        }
    }
}
