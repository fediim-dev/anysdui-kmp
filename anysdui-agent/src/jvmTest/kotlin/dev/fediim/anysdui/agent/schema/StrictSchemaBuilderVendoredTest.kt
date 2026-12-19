package dev.fediim.anysdui.agent.schema

import com.networknt.schema.InputFormat
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

class StrictSchemaBuilderVendoredTest {

    private val builder = StrictSchemaBuilder()

    @Test
    fun allVendoredGenerationProfilesEmitValidDraft202012ClosedSchemas() {
        val catalogsDir = File(AgentConformanceSuite.repoRoot, "contract/catalogs")
        val profileFiles =
            catalogsDir
                .listFiles { file -> file.isFile && file.name.endsWith(".generation-profile.json") }
                ?.sortedBy { it.name }
                .orEmpty()

        assertEquals(8, profileFiles.size, "Expected all 8 vendored generation profiles")

        for (file in profileFiles) {
            val slug = file.name.removeSuffix(".generation-profile.json")
            val profile = Json.parseToJsonElement(file.readText()).jsonObject
            val components = profile.getValue("components").jsonObject
            val shortlist = pickShortlist(slug, components.keys.toList())
            assertTrue(
                if (components.size >= 4) shortlist.size in 4..8
                else shortlist.size == components.size,
                "$slug: unexpected shortlist size ${shortlist.size}",
            )

            val strictSchema =
                builder.build(
                    generationProfile = profile,
                    shortlist = shortlist,
                    maxTreeDepth = 3,
                    mode = StructureSchemaMode.CREATE_SURFACE,
                )

            assertAllObjectsClosed(strictSchema, slug)
            assertNoForbiddenKeys(strictSchema, slug)
            assertNoEmptyEnums(strictSchema, slug)
            assertAcyclicLocalRefs(strictSchema.getValue("\$defs").jsonObject, slug)

            val validator = compileDraft202012Schema(strictSchema)

            // Reject unknown component outside shortlist
            val badComponent = buildJsonObject {
                putJsonObject("root") {
                    put("component", "HallucinatedWidget")
                    put("text", "nope")
                }
            }
            assertTrue(
                validator.validate(badComponent.toString(), InputFormat.JSON).isNotEmpty(),
                "$slug: unknown component must fail schema validation",
            )

            // Reject free-form map in dataModelEntries
            val validPayload = buildSampleValidPayload(slug, shortlist, profile)
            val badDataModel = buildJsonObject {
                put("root", validPayload.getValue("root"))
                putJsonArray("dataModelEntries") {
                    add(
                        buildJsonObject {
                            put("path", "/user/name")
                            put("extraFreeFormKey", "forbidden")
                        }
                    )
                }
            }
            assertTrue(
                validator.validate(badDataModel.toString(), InputFormat.JSON).isNotEmpty(),
                "$slug: free-form key in dataModelEntries must fail schema validation",
            )

            // Validate valid Nested Structure IR + dataModelEntries payload
            val validErrors = validator.validate(validPayload.toString(), InputFormat.JSON)
            assertTrue(
                validErrors.isEmpty(),
                "$slug: valid payload failed schema validation: ${validErrors.map { "${it.instanceLocation}: ${it.message}" }}",
            )

            // Reject extra undeclared property on root component
            val rootWithExtra =
                JsonObject(
                    validPayload.getValue("root").jsonObject +
                        ("undeclaredProp" to JsonPrimitive(42))
                )
            val extraPropPayload = JsonObject(validPayload + ("root" to rootWithExtra))
            assertTrue(
                validator.validate(extraPropPayload.toString(), InputFormat.JSON).isNotEmpty(),
                "$slug: undeclared property must fail schema validation",
            )

            if (slug == "compose-mcp") {
                val baseRoot = validPayload.getValue("root").jsonObject
                val validMcp =
                    JsonObject(
                        validPayload +
                            ("root" to
                                JsonObject(
                                    baseRoot +
                                        ("permissions" to buildJsonObject { put("camera", true) })
                                ))
                    )
                assertTrue(
                    validator.validate(validMcp.toString(), InputFormat.JSON).isEmpty(),
                    "compose-mcp: boolean permission value must pass schema validation",
                )
                val badMcp =
                    JsonObject(
                        validPayload +
                            ("root" to
                                JsonObject(
                                    baseRoot +
                                        ("permissions" to
                                            buildJsonObject {
                                                putJsonObject("camera") { put("unexpected", true) }
                                            })
                                ))
                    )
                assertTrue(
                    validator.validate(badMcp.toString(), InputFormat.JSON).isNotEmpty(),
                    "compose-mcp: object value under permissions.camera must fail schema validation",
                )
            }
        }
    }

    @Test
    fun nestedStructureIrPayloadsAndDepthLimitValidateAgainstComposeFoundationAndM3() {
        val catalogsDir = File(AgentConformanceSuite.repoRoot, "contract/catalogs")
        val basicProfile =
            Json.parseToJsonElement(
                    File(catalogsDir, "compose-foundation.generation-profile.json").readText()
                )
                .jsonObject

        val schema =
            builder.build(
                generationProfile = basicProfile,
                shortlist =
                    listOf("Column", "Card", "Text", "TextField", "Button", "Tabs", "Modal"),
                maxTreeDepth = 2,
                mode = StructureSchemaMode.CREATE_SURFACE,
            )
        val validator = compileDraft202012Schema(schema)

        val validNested = buildJsonObject {
            put("surfaceId", "signin")
            putJsonObject("root") {
                put("component", "Column")
                putJsonArray("children") {
                    add(
                        buildJsonObject {
                            put("component", "Card")
                            putJsonObject("child") {
                                put("component", "Text")
                                put("text", "Sign in")
                            }
                        }
                    )
                    add(
                        buildJsonObject {
                            put("component", "TextField")
                            put("label", "Email")
                            put("\$bind", "/form/email")
                        }
                    )
                    add(
                        buildJsonObject {
                            put("component", "Button")
                            putJsonObject("child") {
                                put("component", "Text")
                                put("text", "Submit")
                            }
                            putJsonObject("\$event") {
                                put("name", "submit_signin")
                                putJsonArray("contextEntries") {
                                    add(
                                        buildJsonObject {
                                            put("key", "email")
                                            put("path", "/form/email")
                                        }
                                    )
                                }
                            }
                        }
                    )
                }
            }
            putJsonArray("dataModelEntries") {
                add(
                    buildJsonObject {
                        put("path", "/form/email")
                        put("stringValue", "")
                    }
                )
                add(
                    buildJsonObject {
                        put("path", "/form/remember")
                        put("booleanValue", false)
                    }
                )
                add(
                    buildJsonObject {
                        put("path", "/form/seats")
                        put("numberValue", 2)
                    }
                )
                add(
                    buildJsonObject {
                        put("path", "/form/tags")
                        putJsonArray("stringListValue") { add(JsonPrimitive("alpha")) }
                    }
                )
            }
        }

        val okErrors = validator.validate(validNested.toString(), InputFormat.JSON)
        assertTrue(
            okErrors.isEmpty(),
            "Valid nested IR failed: ${okErrors.map { "${it.instanceLocation}: ${it.message}" }}",
        )

        // Exceed maxTreeDepth = 2 (depth 0 Column -> depth 1 Card -> depth 2 Card -> depth 3 Text!)
        val tooDeep = buildJsonObject {
            putJsonObject("root") {
                put("component", "Column")
                putJsonArray("children") {
                    add(
                        buildJsonObject {
                            put("component", "Card")
                            putJsonObject("child") {
                                put("component", "Card")
                                putJsonObject("child") {
                                    put("component", "Text")
                                    put("text", "Depth 3 rejected")
                                }
                            }
                        }
                    )
                }
            }
        }
        assertTrue(
            validator.validate(tooDeep.toString(), InputFormat.JSON).isNotEmpty(),
            "Nesting deeper than maxTreeDepth=2 must fail schema validation",
        )

        // Reject invalid enum on compose-foundation Button.variant
        val badBasicEnum = buildJsonObject {
            putJsonObject("root") {
                put("component", "Button")
                put("child", "btn_lbl")
                put("variant", "invalid_preset")
                putJsonObject("action") { putJsonObject("event") { put("name", "tap") } }
            }
        }
        assertTrue(
            validator.validate(badBasicEnum.toString(), InputFormat.JSON).isNotEmpty(),
            "compose-foundation: invalid Button.variant enum must fail schema validation",
        )

        // Load and validate compose-material3.generation-profile.json
        val m3Profile =
            Json.parseToJsonElement(
                    File(catalogsDir, "compose-material3.generation-profile.json").readText()
                )
                .jsonObject
        val m3Schema =
            builder.build(
                generationProfile = m3Profile,
                shortlist = listOf("Column", "Card", "Text", "TextField", "Button"),
                maxTreeDepth = 2,
                mode = StructureSchemaMode.CREATE_SURFACE,
            )
        assertAllObjectsClosed(m3Schema, "compose-material3")
        assertNoForbiddenKeys(m3Schema, "compose-material3")
        assertNoEmptyEnums(m3Schema, "compose-material3")
        assertAcyclicLocalRefs(m3Schema.getValue("\$defs").jsonObject, "compose-material3")
        val m3Validator = compileDraft202012Schema(m3Schema)

        val validM3Nested = buildJsonObject {
            putJsonObject("root") {
                put("component", "Column")
                put("align", "center")
                putJsonArray("children") {
                    add(
                        buildJsonObject {
                            put("component", "Card")
                            putJsonObject("child") {
                                put("component", "Text")
                                put("text", "Hello M3")
                                put("variant", "caption")
                            }
                        }
                    )
                }
            }
            putJsonArray("dataModelEntries") {
                add(
                    buildJsonObject {
                        put("path", "/m3/title")
                        put("stringValue", "Ready")
                    }
                )
            }
        }
        val m3OkErrors = m3Validator.validate(validM3Nested.toString(), InputFormat.JSON)
        assertTrue(
            m3OkErrors.isEmpty(),
            "Valid compose-material3 nested IR failed: ${m3OkErrors.map { "${it.instanceLocation}: ${it.message}" }}",
        )

        val badM3Enum = buildJsonObject {
            putJsonObject("root") {
                put("component", "Text")
                put("text", "Bad enum")
                put("variant", "diagonal")
            }
        }
        assertTrue(
            m3Validator.validate(badM3Enum.toString(), InputFormat.JSON).isNotEmpty(),
            "compose-material3: invalid Text.variant enum must fail schema validation",
        )

        val tooDeepM3 = buildJsonObject {
            putJsonObject("root") {
                put("component", "Column")
                putJsonArray("children") {
                    add(
                        buildJsonObject {
                            put("component", "Card")
                            putJsonObject("child") {
                                put("component", "Card")
                                putJsonObject("child") {
                                    put("component", "Text")
                                    put("text", "Depth 3 rejected")
                                }
                            }
                        }
                    )
                }
            }
        }
        assertTrue(
            m3Validator.validate(tooDeepM3.toString(), InputFormat.JSON).isNotEmpty(),
            "compose-material3: nesting deeper than maxTreeDepth=2 must fail schema validation",
        )

        // EDIT_PATCH mode allows upsert with string IDs and nested nodes
        val editSchema =
            builder.build(
                generationProfile = basicProfile,
                shortlist = listOf("Column", "Text", "Button"),
                maxTreeDepth = 2,
                mode = StructureSchemaMode.EDIT_PATCH,
            )
        val editValidator = compileDraft202012Schema(editSchema)
        val validEdit = buildJsonObject {
            putJsonArray("upsert") {
                add(
                    buildJsonObject {
                        put("id", "main_col")
                        put("component", "Column")
                        putJsonArray("children") {
                            add(JsonPrimitive("existing_header"))
                            add(
                                buildJsonObject {
                                    put("component", "Text")
                                    put("text", "Updated")
                                }
                            )
                        }
                    }
                )
            }
        }
        val editErrors = editValidator.validate(validEdit.toString(), InputFormat.JSON)
        assertTrue(
            editErrors.isEmpty(),
            "Valid EDIT_PATCH failed: ${editErrors.map { "${it.instanceLocation}: ${it.message}" }}",
        )
    }

    private fun compileDraft202012Schema(schemaJson: JsonObject): com.networknt.schema.Schema {
        val registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
        return registry.getSchema(schemaJson.toString(), InputFormat.JSON)
    }

    private fun pickShortlist(slug: String, available: List<String>): List<String> =
        when (slug) {
            "compose-foundation" ->
                listOf("Column", "Card", "Text", "TextField", "Button", "Tabs", "Modal")
            "compose-material3" -> listOf("Column", "Card", "Text", "TextField", "Button")
            "compose-cupertino" ->
                listOf(
                    "CupertinoActivityIndicator",
                    "CupertinoBadge",
                    "CupertinoButton",
                    "CupertinoScaffold",
                    "CupertinoSwitch",
                    "CupertinoSlider",
                )
            else -> available.take(6)
        }

    private fun buildSampleValidPayload(
        slug: String,
        shortlist: List<String>,
        profile: JsonObject,
    ): JsonObject {
        val rootNode =
            when (slug) {
                "compose-foundation" ->
                    buildJsonObject {
                        put("component", "Column")
                        putJsonArray("children") {
                            add(
                                buildJsonObject {
                                    put("component", "Text")
                                    put("text", "Hello")
                                }
                            )
                        }
                    }
                "compose-material3" ->
                    buildJsonObject {
                        put("component", "Column")
                        putJsonArray("children") {
                            add(
                                buildJsonObject {
                                    put("component", "Text")
                                    put("text", "Hello")
                                }
                            )
                        }
                    }
                "compose-3d" ->
                    buildJsonObject {
                        put("component", "Model3D")
                        put("src", "https://example.com/model.glb")
                        put("\$event", "model_tapped")
                    }
                "compose-xr" ->
                    buildJsonObject {
                        put("component", "XrOrbiter")
                        putJsonObject("child") {
                            put("component", "XrOrbiter")
                            putJsonObject("child") {
                                put("component", "XrOrbiter")
                                putJsonObject("child") {
                                    put("component", "XrOrbiter")
                                    put("child", "leaf_toolbar")
                                }
                            }
                        }
                    }
                else -> {
                    val compName = shortlist.first()
                    val compSchema =
                        profile.getValue("components").jsonObject.getValue(compName).jsonObject
                    val declaredProps = compSchema["properties"]?.jsonObject.orEmpty().keys
                    val example = compSchema["x-example"]?.jsonObject
                    if (example != null) {
                        val filtered = example.filterKeys { it != "id" && it in declaredProps }
                        JsonObject(filtered)
                    } else {
                        buildJsonObject { put("component", compName) }
                    }
                }
            }
        return buildJsonObject {
            put("root", rootNode)
            putJsonArray("dataModelEntries") {
                add(
                    buildJsonObject {
                        put("path", "/sample/title")
                        put("stringValue", "Demo")
                    }
                )
            }
        }
    }

    private fun assertAllObjectsClosed(root: JsonElement, slug: String) {
        val stack = ArrayDeque<JsonElement>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            when (val node = stack.removeLast()) {
                is JsonObject -> {
                    val typeEl = node["type"]
                    val isObj =
                        (typeEl as? JsonPrimitive)?.content == "object" ||
                            (typeEl as? JsonArray)?.any {
                                (it as? JsonPrimitive)?.content == "object"
                            } == true
                    if (isObj || "properties" in node) {
                        assertEquals(
                            JsonPrimitive(false),
                            node["additionalProperties"],
                            "$slug: open object found: $node",
                        )
                    }
                    node.values.forEach(stack::addLast)
                }
                is JsonArray -> node.forEach(stack::addLast)
                else -> Unit
            }
        }
    }

    private fun assertNoEmptyEnums(root: JsonElement, slug: String) {
        val stack = ArrayDeque<JsonElement>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            when (val node = stack.removeLast()) {
                is JsonObject -> {
                    val enumArr = node["enum"] as? JsonArray
                    if (enumArr != null) {
                        assertTrue(enumArr.isNotEmpty(), "$slug: empty enum array found: $node")
                    }
                    node.values.forEach(stack::addLast)
                }
                is JsonArray -> node.forEach(stack::addLast)
                else -> Unit
            }
        }
    }

    private fun assertNoForbiddenKeys(root: JsonElement, slug: String) {
        val stack = ArrayDeque<JsonElement>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            when (val node = stack.removeLast()) {
                is JsonObject -> {
                    for ((k, v) in node) {
                        assertFalse(k.startsWith("x-"), "$slug: leaked x-* key $k")
                        assertFalse(k == "returnType", "$slug: leaked returnType")
                        assertFalse(k == "metadata", "$slug: leaked metadata")
                        stack.addLast(v)
                    }
                }
                is JsonArray -> node.forEach(stack::addLast)
                else -> Unit
            }
        }
    }

    private fun assertAcyclicLocalRefs(defs: JsonObject, slug: String) {
        val edges = HashMap<String, Set<String>>()
        for ((name, schema) in defs) {
            val refs = LinkedHashSet<String>()
            val stack = ArrayDeque<JsonElement>()
            stack.addLast(schema)
            while (stack.isNotEmpty()) {
                when (val node = stack.removeLast()) {
                    is JsonObject -> {
                        val ref = (node["\$ref"] as? JsonPrimitive)?.content
                        if (ref != null) {
                            assertTrue(ref.startsWith("#/\$defs/"), "$slug: non-local \$ref $ref")
                            val target = ref.removePrefix("#/\$defs/")
                            assertTrue(target in defs, "$slug: dangling \$ref $ref")
                            refs += target
                        }
                        node.values.forEach(stack::addLast)
                    }
                    is JsonArray -> node.forEach(stack::addLast)
                    else -> Unit
                }
            }
            edges[name] = refs
        }
        val state = HashMap<String, Int>()
        for (start in defs.keys) {
            if (state[start] == 2) continue
            val stack = ArrayDeque<Pair<String, Iterator<String>>>()
            state[start] = 1
            stack.addLast(start to edges.getValue(start).iterator())
            while (stack.isNotEmpty()) {
                val (node, iter) = stack.last()
                if (!iter.hasNext()) {
                    state[node] = 2
                    stack.removeLast()
                    continue
                }
                val next = iter.next()
                when (state[next]) {
                    1 -> error("$slug: cycle detected in \$defs: $node -> $next")
                    null -> {
                        state[next] = 1
                        stack.addLast(next to edges.getValue(next).iterator())
                    }
                }
            }
        }
    }
}
