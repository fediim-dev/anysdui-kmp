package dev.fediim.anysdui.validation.catalog

import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What closes an object schema against keys it does not declare. */
@AnysduiInternalApi
enum class Closure {
    /** Any further key is allowed. */
    NONE,
    /** `additionalProperties: false`. */
    ADDITIONAL,
    /** `unevaluatedProperties: false`, which also counts keys that `allOf` members declare. */
    UNEVALUATED,
}

/**
 * The JSON Schema shapes a catalog declaration can use; [catalogSchema] is the only place they
 * become JSON.
 */
@AnysduiInternalApi
sealed interface SchemaType {
    /**
     * A `$ref` to [def], which then appears under `$defs`; with [inheritsDescription] the `$ref`
     * object also carries the description of [def].
     */
    class Ref(val def: TypeDef, val inheritsDescription: Boolean = false) : SchemaType

    /** A `$ref` to the generated `anyFunction` union. */
    data object AnyFunction : SchemaType

    /** `{"type": type}` for `string`, `number`, `integer` or `boolean`, with optional bounds. */
    class Primitive(val type: String, val minimum: Int? = null, val format: String? = null) :
        SchemaType

    /** The empty schema: any value. */
    data object AnyValue : SchemaType

    class Const(val value: String) : SchemaType

    /** A string restricted to [values], kept in this order. */
    class EnumOf(val values: List<String>) : SchemaType

    /** An array; [items] null allows any element. */
    class ArrayOf(val items: SchemaType? = null, val minItems: Int? = null) : SchemaType

    class OneOf(val options: List<SchemaType>) : SchemaType

    /**
     * [members] all apply; [closedObject] adds `type: object` and `unevaluatedProperties: false`.
     */
    class AllOf(val members: List<SchemaType>, val closedObject: Boolean = false) : SchemaType

    /**
     * An object of exactly [properties]; [atLeastOneOf] names properties of which one is needed; a
     * non-null [returnType] is emitted as the object's `returnType` (a function definition).
     */
    class ObjectOf(
        val properties: List<Property>,
        val closure: Closure = Closure.ADDITIONAL,
        val atLeastOneOf: List<String> = emptyList(),
        val returnType: String? = null,
    ) : SchemaType

    /** An object with free keys whose values match [values]. */
    class MapOf(val values: SchemaType) : SchemaType

    /** An object that is neither a data binding nor a function call: no key starts with one `@`. */
    data object PlainObject : SchemaType

    /** When the value is a string it must have one of [formats]; other values are not checked. */
    class FormatsWhenString(val formats: List<String>) : SchemaType

    /** [type] with a `description`, for a place a [Property] does not cover. */
    class Described(val type: SchemaType, val description: String) : SchemaType
}

/** One named property; [required] ones are listed in declaration order. */
@AnysduiInternalApi
class Property(
    val name: String,
    val type: SchemaType,
    val description: String? = null,
    val required: Boolean = false,
    val default: JsonPrimitive? = null,
)

/**
 * A shared definition, emitted under `$defs` only when something reachable refers to it.
 *
 * [type] is built on first use, so definitions may refer to each other in a cycle.
 */
@AnysduiInternalApi
class TypeDef(
    val name: String,
    val description: String? = null,
    val type: () -> SchemaType,
)

/**
 * A component's own properties; the serializer adds [COMPONENT_COMMON] and the `component`
 * constant.
 */
@AnysduiInternalApi class ComponentDecl(val name: String, val properties: List<Property>)

/** A catalog function, declared by its flat arguments. */
@AnysduiInternalApi class FunctionDecl(val name: String, val args: List<Property>)

/** What a function entry carries besides its arguments; [atLeastOneOf] names arguments. */
@AnysduiInternalApi
class FunctionInfo(
    val description: String,
    val returnType: String,
    val requiresUserActivation: Boolean = false,
    val atLeastOneOf: List<String> = emptyList(),
)

/**
 * The parts of a catalog document that are not component or function shapes: the keys are component
 * and function names.
 */
@AnysduiInternalApi
class CatalogMeta(
    val protocolVersion: String,
    val instructions: String,
    val componentDescriptions: Map<String, String>,
    val functions: Map<String, FunctionInfo>,
)

/**
 * Serializes typed declarations to a catalog validation schema in the form upstream's
 * `Catalog.validation_schema` emits.
 *
 * Pure and deterministic. `$defs` holds the definitions reachable from [components] and [functions]
 * plus the generated `anyComponent` and `anyFunction` unions, whose `oneOf` follows the order of
 * the two lists.
 *
 * @throws NoSuchElementException when a function of [functions] has no entry in [meta].
 */
@AnysduiInternalApi
fun catalogSchema(
    catalogId: String,
    components: List<ComponentDecl>,
    functions: List<FunctionDecl>,
    meta: CatalogMeta = BASIC_META,
): JsonObject {
    val definitions = LinkedHashMap<String, JsonObject>()

    fun toSchema(type: SchemaType): JsonObject =
        when (type) {
            is SchemaType.Ref -> {
                val def = type.def
                if (def.name !in definitions) {
                    definitions[def.name] = JsonObject(emptyMap())
                    definitions[def.name] = described(toSchema(def.type()), def.description, null)
                }
                described(
                    definitionReference(def),
                    def.description.takeIf { type.inheritsDescription },
                    null,
                )
            }
            SchemaType.AnyFunction ->
                JsonObject(mapOf("\$ref" to JsonPrimitive("#/\$defs/anyFunction")))
            is SchemaType.Primitive -> {
                val schema = linkedMapOf<String, JsonElement>("type" to JsonPrimitive(type.type))
                type.minimum?.let { schema["minimum"] = JsonPrimitive(it) }
                type.format?.let { schema["format"] = JsonPrimitive(it) }
                JsonObject(schema)
            }
            SchemaType.AnyValue -> JsonObject(emptyMap())
            is SchemaType.Const -> JsonObject(mapOf("const" to JsonPrimitive(type.value)))
            is SchemaType.EnumOf ->
                JsonObject(
                    mapOf(
                        "enum" to JsonArray(type.values.map(::JsonPrimitive)),
                        "type" to JsonPrimitive("string"),
                    )
                )
            is SchemaType.ArrayOf -> {
                val schema = linkedMapOf<String, JsonElement>("type" to JsonPrimitive("array"))
                type.items?.let { schema["items"] = toSchema(it) }
                type.minItems?.let { schema["minItems"] = JsonPrimitive(it) }
                JsonObject(schema)
            }
            is SchemaType.OneOf ->
                JsonObject(mapOf("oneOf" to JsonArray(type.options.map(::toSchema))))
            is SchemaType.AllOf -> {
                val schema =
                    linkedMapOf<String, JsonElement>(
                        "allOf" to JsonArray(type.members.map(::toSchema))
                    )
                if (type.closedObject) {
                    schema["type"] = JsonPrimitive("object")
                    schema["unevaluatedProperties"] = JsonPrimitive(false)
                }
                JsonObject(schema)
            }
            is SchemaType.ObjectOf -> {
                val schema =
                    objectSchema(type.properties, type.closure, type.atLeastOneOf, ::toSchema)
                type.returnType?.let { JsonObject(schema + ("returnType" to JsonPrimitive(it))) }
                    ?: schema
            }
            is SchemaType.MapOf ->
                JsonObject(
                    mapOf(
                        "additionalProperties" to toSchema(type.values),
                        "type" to JsonPrimitive("object"),
                    )
                )
            SchemaType.PlainObject ->
                JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("object"),
                        "not" to
                            JsonObject(
                                mapOf(
                                    "anyOf" to
                                        JsonArray(
                                            listOf(
                                                requiring("@path"),
                                                requiring("@call"),
                                            )
                                        )
                                )
                            ),
                        "propertyNames" to
                            JsonObject(
                                mapOf(
                                    "not" to
                                        JsonObject(mapOf("pattern" to JsonPrimitive("^@([^@]|$)")))
                                )
                            ),
                    )
                )
            is SchemaType.FormatsWhenString ->
                JsonObject(
                    mapOf(
                        "if" to JsonObject(mapOf("type" to JsonPrimitive("string"))),
                        "then" to
                            JsonObject(
                                mapOf(
                                    "oneOf" to
                                        JsonArray(
                                            type.formats.map {
                                                JsonObject(mapOf("format" to JsonPrimitive(it)))
                                            }
                                        )
                                )
                            ),
                    )
                )
            is SchemaType.Described -> described(toSchema(type.type), type.description, null)
        }

    val componentSchemas = components.associate { component ->
        val own = Property(COMPONENT_KEY, SchemaType.Const(component.name), required = true)
        val schema =
            objectSchema(
                COMPONENT_COMMON + component.properties + own,
                Closure.NONE,
                emptyList(),
                ::toSchema,
            )
        component.name to described(schema, meta.componentDescriptions[component.name], null)
    }
    val functionSchemas = functions.associate { function ->
        val info = meta.functions.getValue(function.name)
        val args = SchemaType.ObjectOf(function.args, Closure.UNEVALUATED, info.atLeastOneOf)
        val schema =
            objectSchema(
                listOf(
                    Property("@call", SchemaType.Const(function.name), required = true),
                    Property("args", args, required = true),
                ),
                Closure.NONE,
                emptyList(),
                ::toSchema,
            )
        val extra = linkedMapOf<String, JsonElement>()
        extra["description"] = JsonPrimitive(info.description)
        extra["returnType"] = JsonPrimitive(info.returnType)
        if (info.requiresUserActivation) extra["requiresUserActivation"] = JsonPrimitive(true)
        function.name to JsonObject(schema + extra)
    }

    definitions["anyComponent"] =
        JsonObject(
            mapOf(
                "oneOf" to references("components", components.map { it.name }),
                "discriminator" to
                    JsonObject(mapOf("propertyName" to JsonPrimitive(COMPONENT_KEY))),
            )
        )
    definitions["anyFunction"] =
        JsonObject(mapOf("oneOf" to references("functions", functions.map { it.name })))

    return JsonObject(
        mapOf(
            "\$schema" to JsonPrimitive("https://json-schema.org/draft/2020-12/schema"),
            "catalogId" to JsonPrimitive(catalogId),
            "protocolVersion" to JsonPrimitive(meta.protocolVersion),
            "instructions" to JsonPrimitive(meta.instructions),
            "components" to JsonObject(componentSchemas),
            "functions" to JsonObject(functionSchemas),
            "\$defs" to JsonObject(definitions),
        )
    )
}

private const val COMPONENT_KEY = "component"

/**
 * `$ref`s to `#/section/name`, each name escaped as a JSON Pointer token; the body of the
 * `anyComponent` and `anyFunction` unions.
 */
internal fun references(section: String, names: List<String>): JsonArray =
    JsonArray(
        names.map {
            JsonObject(
                mapOf(
                    "\$ref" to
                        JsonPrimitive("#/$section/${it.replace("~", "~0").replace("/", "~1")}")
                )
            )
        }
    )

private fun definitionReference(def: TypeDef): JsonObject =
    JsonObject(mapOf("\$ref" to JsonPrimitive("#/\$defs/${def.name}")))

private fun requiring(name: String): JsonObject =
    JsonObject(mapOf("required" to JsonArray(listOf(JsonPrimitive(name)))))

private fun described(
    schema: JsonObject,
    description: String?,
    default: JsonPrimitive?,
): JsonObject {
    val extra = LinkedHashMap<String, JsonElement>()
    description?.let { extra["description"] = JsonPrimitive(it) }
    default?.let { extra["default"] = it }
    return if (extra.isEmpty()) schema else JsonObject(schema + extra)
}

/** An object schema; `required` and `anyOf` are left out when empty. */
private fun objectSchema(
    properties: List<Property>,
    closure: Closure,
    atLeastOneOf: List<String>,
    toSchema: (SchemaType) -> JsonObject,
): JsonObject {
    val schema = LinkedHashMap<String, JsonElement>()
    schema["properties"] =
        JsonObject(
            properties.associate {
                it.name to described(toSchema(it.type), it.description, it.default)
            }
        )
    val required = properties.filter { it.required }.map { JsonPrimitive(it.name) }
    if (required.isNotEmpty()) schema["required"] = JsonArray(required)
    if (atLeastOneOf.isNotEmpty()) schema["anyOf"] = JsonArray(atLeastOneOf.map(::requiring))
    schema["type"] = JsonPrimitive("object")
    when (closure) {
        Closure.NONE -> {}
        Closure.ADDITIONAL -> schema["additionalProperties"] = JsonPrimitive(false)
        Closure.UNEVALUATED -> schema["unevaluatedProperties"] = JsonPrimitive(false)
    }
    return JsonObject(schema)
}
