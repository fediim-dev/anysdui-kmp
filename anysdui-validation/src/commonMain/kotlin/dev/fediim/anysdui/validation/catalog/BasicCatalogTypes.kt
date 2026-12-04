package dev.fediim.anysdui.validation.catalog

import dev.fediim.anysdui.validation.catalog.SchemaType.AllOf
import dev.fediim.anysdui.validation.catalog.SchemaType.AnyFunction
import dev.fediim.anysdui.validation.catalog.SchemaType.ArrayOf
import dev.fediim.anysdui.validation.catalog.SchemaType.Const
import dev.fediim.anysdui.validation.catalog.SchemaType.Described
import dev.fediim.anysdui.validation.catalog.SchemaType.MapOf
import dev.fediim.anysdui.validation.catalog.SchemaType.ObjectOf
import dev.fediim.anysdui.validation.catalog.SchemaType.OneOf
import dev.fediim.anysdui.validation.catalog.SchemaType.PlainObject
import dev.fediim.anysdui.validation.catalog.SchemaType.Primitive
import dev.fediim.anysdui.validation.catalog.SchemaType.Ref
import kotlinx.serialization.json.JsonPrimitive

// The shared definitions of the v1.0 basic catalog, each emitted under `$defs` when referenced.
// A definition's type is built on first use, because FunctionCall and the Dynamic* types refer to
// each other.

internal val dataBindingType: TypeDef =
    TypeDef("DataBinding") {
        ObjectOf(
            listOf(
                Property(
                    "@path",
                    Primitive("string"),
                    "A JSON Pointer path to a value in the data model.",
                    required = true,
                )
            )
        )
    }

internal val functionCommonType: TypeDef =
    TypeDef(
        "FunctionCommon",
        "Baseline envelope properties common to all function calls. Function-specific argument schemas ('args') are defined individually by each function in the active catalog.",
    ) {
        ObjectOf(
            listOf(
                Property(
                    "@call",
                    Primitive("string"),
                    "The name of the function to call.",
                    required = true,
                ),
                Property(
                    "catalogId",
                    Primitive("string"),
                    "The catalog ID for this function, overriding any surface-level default catalogId.",
                ),
            ),
            Closure.NONE,
        )
    }

internal val weightType: TypeDef =
    TypeDef(
        "Weight",
        "The relative weight of this component within a Row or Column. This is similar to the CSS 'flex-grow' property. Note: this may ONLY be set when the component is a direct descendant of a Row or Column.",
    ) {
        Primitive("number")
    }

internal val dynamicNumberType: TypeDef =
    TypeDef(
        "DynamicNumber",
        "Represents a value that can be either a literal number, a path to a number in the data model, or a function call returning a number.",
    ) {
        OneOf(listOf(Primitive("number"), Ref(dataBindingType), Ref(functionCallType)))
    }

internal val indexSystemFunctionType: TypeDef =
    TypeDef(
        "IndexSystemFunction",
        "Returns the 0-based index of the current item when rendering a dynamic list from a template. This function MUST ONLY be available when evaluating template items within a list context.",
    ) {
        ObjectOf(
            listOf(
                Property("@call", Const("@index"), required = true),
                Property(
                    "args",
                    ObjectOf(
                        listOf(
                            Property(
                                "offset",
                                Ref(dynamicNumberType),
                                "Optional. An offset to add to the 0-based index (e.g., 1 for 1-based indexing). Defaults to 0.",
                                default = JsonPrimitive(0),
                            )
                        ),
                        Closure.UNEVALUATED,
                    ),
                ),
            ),
            Closure.UNEVALUATED,
            returnType = "number",
        )
    }

internal val functionCallType: TypeDef =
    TypeDef(
        "FunctionCall",
        "Invokes a named function, combining common function properties with the catalog function definition.",
    ) {
        AllOf(
            listOf(
                Ref(functionCommonType),
                OneOf(listOf(AnyFunction, Ref(indexSystemFunctionType))),
            ),
            closedObject = true,
        )
    }

internal val dynamicStringType: TypeDef =
    TypeDef("DynamicString", "Represents a string") {
        OneOf(listOf(Primitive("string"), Ref(dataBindingType), Ref(functionCallType)))
    }

internal val dynamicBooleanType: TypeDef =
    TypeDef(
        "DynamicBoolean",
        "A boolean value that can be a literal, a path, or a function call returning a boolean or a validation result object (coerced to its 'valid' boolean).",
    ) {
        OneOf(listOf(Primitive("boolean"), Ref(dataBindingType), Ref(functionCallType)))
    }

internal val dynamicStringListType: TypeDef =
    TypeDef(
        "DynamicStringList",
        "Represents a value that can be either a literal array of strings, a path to a string array in the data model, or a function call returning a string array.",
    ) {
        OneOf(listOf(ArrayOf(Primitive("string")), Ref(dataBindingType), Ref(functionCallType)))
    }

internal val dynamicValueType: TypeDef =
    TypeDef(
        "DynamicValue",
        "A value that can be a literal, a path, or a function call returning any type.",
    ) {
        OneOf(
            listOf(
                Primitive("string"),
                Primitive("number"),
                Primitive("boolean"),
                ArrayOf(),
                PlainObject,
                Ref(dataBindingType),
                Ref(functionCallType),
            )
        )
    }

internal val componentIdType: TypeDef =
    TypeDef(
        "ComponentId",
        "The unique identifier for a component, used for both definitions and references within the same surface.",
    ) {
        Primitive("string")
    }

internal val childType: TypeDef =
    TypeDef("Child", "A reference to a single child component ID.") { Ref(componentIdType) }

internal val childListType: TypeDef =
    TypeDef("ChildList") {
        OneOf(
            listOf(
                Described(ArrayOf(Ref(componentIdType)), "A static list of child component IDs."),
                Described(
                    ObjectOf(
                        listOf(
                            Property("componentId", Ref(componentIdType), required = true),
                            Property(
                                "path",
                                Primitive("string"),
                                "The path to the list of component property objects in the data model.",
                                required = true,
                            ),
                        )
                    ),
                    "A template for generating a dynamic list of children from a data model list. The `componentId` is the component to use as a template.",
                ),
            )
        )
    }

internal val actionType: TypeDef =
    TypeDef(
        "Action",
        "Defines an interaction handler that can either trigger an agent-side event or execute a local renderer-side function.",
    ) {
        OneOf(
            listOf(
                Described(
                    ObjectOf(
                        listOf(
                            Property(
                                "event",
                                ObjectOf(
                                    listOf(
                                        Property(
                                            "name",
                                            Primitive("string"),
                                            "The name of the action to be dispatched to the agent.",
                                            required = true,
                                        ),
                                        Property(
                                            "userMessage",
                                            Ref(dynamicStringType),
                                            "An optional human-readable message describing the action performed by the user, resolved by the renderer and included in the outbound action message.",
                                        ),
                                        Property(
                                            "context",
                                            MapOf(Ref(dynamicValueType)),
                                            "A JSON object containing the key-value pairs for the action context. Values can be literals or paths. Use literal values unless the value must be dynamically bound to the data model. Do NOT use paths for static IDs.",
                                        ),
                                    )
                                ),
                                "The event to dispatch to the agent.",
                                required = true,
                            )
                        )
                    ),
                    "Triggers an agent-side event.",
                ),
                Described(
                    ObjectOf(
                        listOf(Property("functionCall", Ref(functionCallType), required = true))
                    ),
                    "Executes a renderer or agent-side function.",
                ),
            )
        )
    }

internal val checkRuleType: TypeDef =
    TypeDef(
        "CheckRule",
        "A single validation check rule applied to an input component. The condition function or path evaluates to a structured validation result object or a boolean (which is coerced to a validation result object).",
    ) {
        ObjectOf(
            listOf(
                Property(
                    "condition",
                    OneOf(listOf(Ref(dataBindingType), Ref(functionCallType))),
                    "Path or function call evaluating to a structured validation result object or a boolean.",
                    required = true,
                ),
                Property("message", Primitive("string"), "Optional fallback error message."),
            )
        )
    }

/** Properties every component has besides its own; upstream's `ComponentCommon`. */
internal val COMPONENT_COMMON: List<Property> =
    listOf(Property("id", Ref(componentIdType, inheritsDescription = true), required = true))
