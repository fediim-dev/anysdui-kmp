package dev.fediim.anysdui.runtime.codefirst

import dev.fediim.anysdui.validation.catalog.isUax31Identifier
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * One declared property of a [CodeFirstComponent]: its name, whether the document lists it in
 * `required`, and the JSON Schema the document carries for it.
 *
 * [Invariant] [name] is a UAX #31 identifier and is never `component`, which the document reserves
 * for the discriminator. [Invariant] [schema] always holds [description] under `description`. Build
 * one through the companion factories; each says which `RenderScope` accessor reads the value.
 *
 * @throws IllegalArgumentException when [name] is not an identifier or is `component`.
 */
public class ComponentProperty
private constructor(
    public val name: String,
    public val description: String,
    public val required: Boolean,
    public val schema: JsonObject,
) {
    init {
        require(isUax31Identifier(name)) { "Invalid UAX #31 property identifier: '$name'" }
        require(name != "component") { "Property name 'component' is reserved" }
    }

    /**
     * Returns a copy of this property declaring `"x-scope"` on its schema (reversible · confirm at
     * the tag gate).
     *
     * @throws IllegalArgumentException when [scope] is blank.
     */
    public fun withScope(scope: String): ComponentProperty {
        val trimmed = scope.trim()
        require(trimmed.isNotEmpty()) { "Scope must not be blank" }
        return ComponentProperty(
            name,
            description,
            required,
            JsonObject(schema + ("x-scope" to JsonPrimitive(trimmed))),
        )
    }

    /**
     * Returns a copy of this property declaring a sorted distinct `"x-requiresScope"` array on its
     * schema (reversible · confirm at the tag gate).
     *
     * @throws IllegalArgumentException when [scopes] contains no non-blank scope name.
     */
    public fun withRequiredScopes(vararg scopes: String): ComponentProperty {
        val normalized = scopes.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        require(normalized.isNotEmpty()) { "At least one non-blank required scope is required" }
        return ComponentProperty(
            name,
            description,
            required,
            JsonObject(schema + ("x-requiresScope" to JsonArray(normalized.map(::JsonPrimitive)))),
        )
    }

    public companion object {
        /**
         * A literal string. Read with `RenderScope.string`; read-only, use [dynamicString] for a
         * two-way value. STRICT checks that the property is declared, not that its value is a
         * string: a value that is not a primitive reads as null.
         */
        public fun string(
            name: String,
            description: String,
            required: Boolean = false,
        ): ComponentProperty =
            ComponentProperty(name, description, required, typed(description, "string"))

        /**
         * A string that is a literal, a `{"@path": ...}` binding or a function call. Read with
         * `RenderScope.string`; bind it with `bindValue` and `TwoWayCodec.Text` for two-way use.
         */
        public fun dynamicString(
            name: String,
            description: String,
            required: Boolean = false,
        ): ComponentProperty =
            ComponentProperty(name, description, required, ref(description, "DynamicString"))

        /** One of [values]. Read with `RenderScope.string`. */
        public fun enum(
            name: String,
            description: String,
            values: List<String>,
            required: Boolean = false,
        ): ComponentProperty =
            ComponentProperty(
                name,
                description,
                required,
                JsonObject(
                    mapOf(
                        "description" to JsonPrimitive(description),
                        "enum" to JsonArray(values.map { JsonPrimitive(it) }),
                        "type" to JsonPrimitive("string"),
                    )
                ),
            )

        /** An action. Read with `RenderScope.action`, which returns the lambda to call. */
        public fun action(
            name: String = "action",
            description: String,
            required: Boolean = false,
        ): ComponentProperty =
            ComponentProperty(name, description, required, ref(description, "Action"))

        /** A list of child ids. Draw it with `RenderScope.RenderChildren`. */
        public fun childList(
            name: String = "children",
            description: String,
            required: Boolean = false,
        ): ComponentProperty =
            ComponentProperty(name, description, required, ref(description, "ChildList"))

        /**
         * A single child component id, optionally scoped to [scope] via `"x-scope"` (reversible ·
         * confirm at the tag gate).
         *
         * @throws IllegalArgumentException when [scope] is non-null and blank.
         */
        public fun child(
            name: String = "child",
            description: String,
            required: Boolean = false,
            scope: String? = null,
        ): ComponentProperty =
            ComponentProperty(name, description, required, ref(description, "Child")).let { prop ->
                if (scope != null) prop.withScope(scope) else prop
            }

        /**
         * A property with the given [schema]; [description] replaces any `description` it has. Read
         * it with the `RenderScope` accessor that fits its type.
         */
        public fun custom(
            name: String,
            description: String,
            schema: JsonObject,
            required: Boolean = false,
        ): ComponentProperty =
            ComponentProperty(
                name,
                description,
                required,
                JsonObject(schema + ("description" to JsonPrimitive(description))),
            )

        private fun typed(description: String, type: String) =
            JsonObject(
                mapOf("description" to JsonPrimitive(description), "type" to JsonPrimitive(type))
            )

        private fun ref(description: String, definition: String) =
            JsonObject(
                mapOf(
                    "\$ref" to JsonPrimitive("common_types.json#/\$defs/$definition"),
                    "description" to JsonPrimitive(description),
                )
            )
    }
}
