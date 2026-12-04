/**
 * Module `anysdui-protocol`: provides shared, platform-neutral Kotlin data models and custom JSON
 * serializers for the A2UI v1.0 specification.
 *
 * Main entry-points: [A2uiMessage] (sealed envelope interface), [A2uiMessageSerializer] (custom
 * JSON parser). Dependencies: must depend only on kotlinx-serialization-json, and must not have
 * dependencies on UI frameworks or runtimes.
 */
package dev.fediim.anysdui.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Envelope model representing all A2UI v1.0 messages exchanged between client and server.
 *
 * Serialized representation wraps the payload object inside a single type-specific key alongside
 * "version". [Invariant] All messages belong to A2UI version "1.0".
 */
@Serializable(with = A2uiMessageSerializer::class)
sealed interface A2uiMessage {
    val version: String
}

/**
 * Tells the client to create a new UI surface and render its initial component tree.
 *
 * [catalogId] is the surface's default catalog; null (omitted on the wire) means the surface names
 * none, and per-component resolution comes from each component's own `@catalogId`.
 *
 * [Recipe] Instantiating a surface
 *
 * ```kotlin
 * val msg = CreateSurface("surf_1", "urn:catalog:1", components = listOf(buttonJson))
 * ```
 */
@Serializable
data class CreateSurface(
    val surfaceId: String,
    val catalogId: String? = null,
    val sendDataModel: Boolean = false,
    val components: List<JsonObject>? = null,
    val dataModel: JsonObject? = null,
    /**
     * Optional surface metadata; the agent's initial theme rides `extensions` under [ANYSDUI_THEME]
     * (RFC-0004 A.3) and spatial panel configuration under [ANYSDUI_XR_PANEL] (RFC-0013 §3).
     *
     * [Invariant] The removed July-draft `surfaceProperties` key fails decoding rather than being
     * dropped (RFC-0004 A.5).
     */
    val metadata: A2uiMetadata? = null,
) : A2uiMessage {
    @Transient override val version: String = A2uiMessageSerializer.VALUE_VERSION

    companion object {
        /**
         * `metadata.extensions` key carrying the agent's initial `ThemeSpec` object.
         *
         * [Invariant] Product prefix, underscore, name, per the spec's third-party extension rule
         * (RFC-0004 A.3).
         */
        const val ANYSDUI_THEME = "anysdui_theme"

        /**
         * Key under `metadata.extensions` carrying the surface's initial spatial panel
         * configuration (`XrPanelSpec`, RFC-0013 §3). Validated by `validateXrPanelSpec`; 2D
         * renderers ignore it.
         */
        const val ANYSDUI_XR_PANEL = "anysdui_xr_panel"
    }
}

/** Replaces or updates the list of components on an existing active surface. */
@Serializable
data class UpdateComponents(
    val surfaceId: String,
    val components: List<JsonObject>,
) : A2uiMessage {
    @Transient override val version: String = A2uiMessageSerializer.VALUE_VERSION
}

/**
 * Writes [value] into the data model of an active surface at [path].
 *
 * One message carries exactly one path — A2UI v1.0 defines no batch form, so several paths mean
 * several messages, applied by the renderer in arrival order.
 *
 * [path] is an RFC 6901 JSON Pointer (e.g. "/user/name"). `"/"` — the default — addresses the whole
 * data model, so a [value] there replaces it entirely. A STRICT `SurfaceHost` refuses a [path] that
 * is not pointer syntax (empty, or `/`-led with `~` only as `~0` or `~1`); a LENIENT one still
 * applies it.
 *
 * [Invariant] A `JsonNull` [value] **deletes** the object key at [path] rather than storing a null;
 * at an index of a list the slot is kept and holds null, so later items keep their indices.
 *
 * [Recipe] Clearing one field
 *
 * ```kotlin
 * UpdateDataModel("surf_1", "/form/email", JsonNull)
 * ```
 */
@Serializable
data class UpdateDataModel(
    val surfaceId: String,
    val path: String = ROOT_PATH,
    val value: JsonElement,
) : A2uiMessage {
    @Transient override val version: String = A2uiMessageSerializer.VALUE_VERSION

    companion object {
        /**
         * Pointer addressing the entire data model; also the wire default when `path` is absent.
         */
        const val ROOT_PATH = "/"
    }
}

/** Destroys a surface, clearing its components and data model. */
@Serializable
data class DeleteSurface(val surfaceId: String) : A2uiMessage {
    @Transient override val version: String = A2uiMessageSerializer.VALUE_VERSION
}

/**
 * Optional `metadata` object of a `createSurface` or `action` body, and the `metadata` of a
 * component (`ComponentCommon.metadata`).
 *
 * [Invariant] Decoding carries [extensions] verbatim and does not check its keys. The spec requires
 * each key to be a UAX #31 identifier that does not start with `@` (`a2ui:experimental` is not
 * one), so a host refuses a `createSurface` or a component whose key is not (see
 * `SurfaceHost.apply`); a decoder has no identifier tables. Any key besides `extensions` fails
 * decoding, matching the schema's `additionalProperties: false`.
 */
@Serializable data class A2uiMetadata(val extensions: JsonObject? = null)

/** Component-level action definition declared in component properties per A2UI v1.0. */
@Serializable
sealed interface ComponentAction {
    /**
     * Triggers an agent-side event message across the transport.
     *
     * [Invariant] Fire-and-forget: nothing awaits a reply. [userMessage] is a DynamicString (a
     * literal, a `{"@path"}` binding or a function call), resolved into `Action.userMessage` when
     * the event fires.
     */
    @Serializable
    data class Event(
        val name: String,
        val context: Map<String, JsonElement> = emptyMap(),
        val userMessage: JsonElement? = null,
    ) : ComponentAction

    /** Executes a local renderer-side function invocation. */
    @Serializable
    data class LocalFunction(
        val call: String,
        val args: JsonObject = JsonObject(emptyMap()),
    ) : ComponentAction
}

/**
 * Emitted by the client when a user performs an interaction that triggers a remote handler.
 *
 * [Invariant] Fire-and-forget (A2UI v1.0): no reply is correlated to an action. The agent answers,
 * if at all, with ordinary messages such as [UpdateDataModel].
 */
@Serializable
data class Action(
    val name: String,
    val surfaceId: String,
    val sourceComponentId: String,
    val timestamp: String,
    val context: JsonObject = JsonObject(emptyMap()),
    /** The component's `action.event.userMessage` after binding resolution; omitted when null. */
    val userMessage: String? = null,
    /** The dispatch metadata the renderer set with `RenderScope.action(metadata = ...)`. */
    val metadata: A2uiMetadata? = null,
) : A2uiMessage {
    @Transient override val version: String = A2uiMessageSerializer.VALUE_VERSION
}

/**
 * The `callFunction` object of a function-call message: which function to run, from which catalog,
 * with which arguments.
 *
 * [catalogId] null means the call names no catalog; [CallRendererFunction] requires one, while
 * [CallAgentFunction] leaves it optional. An empty [args] is omitted on the wire.
 */
data class FunctionInvocation(
    val call: String,
    val catalogId: String? = null,
    val args: JsonObject = JsonObject(emptyMap()),
)

/**
 * Outcome carried by a function response ([AgentFunctionResponse], [RendererFunctionResponse]).
 *
 * Two types because the wire body is a `oneOf`: it carries `value` or `error`, never both and never
 * neither.
 */
sealed interface FunctionResult {

    /**
     * The call succeeded. A `JsonNull` [value] is sent as an explicit `"value": null`, never
     * omitted.
     */
    data class Value(val value: JsonElement) : FunctionResult

    /**
     * The call failed. [code] is machine-readable, e.g. `INVALID_FUNCTION_CALL`; [message] is one
     * or two sentences.
     */
    data class Failure(val code: String, val message: String) : FunctionResult
}

/**
 * Asks the renderer to run a renderer-side function on the agent's behalf (agent → renderer).
 *
 * [Invariant] The renderer answers every call with a [RendererFunctionResponse] carrying the same
 * [functionCallId], a failure included, except that a validating renderer reports a `catalogId` it
 * does not hold as a top-level [A2uiError.FunctionCall] instead (RFC-0004 A.4).
 *
 * [Invariant] The arguments in [callFunction] are evaluated against the data model of the surface
 * [surfaceId] names, or against an empty data model when it is null, so a `{"@path"}` argument
 * reads nothing without a [surfaceId].
 *
 * @throws IllegalArgumentException if [callFunction] has no `catalogId`, which the spec requires
 *   here.
 */
data class CallRendererFunction(
    val functionCallId: String,
    val callFunction: FunctionInvocation,
    val surfaceId: String? = null,
) : A2uiMessage {
    override val version: String = A2uiMessageSerializer.VALUE_VERSION

    init {
        require(callFunction.catalogId != null) {
            "callRendererFunction.callFunction requires a catalogId"
        }
    }
}

/**
 * Returns the agent's answer to a renderer's [CallAgentFunction], correlated by [functionCallId]
 * (agent → renderer).
 */
data class AgentFunctionResponse(
    val functionCallId: String,
    val result: FunctionResult,
) : A2uiMessage {
    override val version: String = A2uiMessageSerializer.VALUE_VERSION
}

/** Asks the agent to run an agent-side function for the surface [surfaceId] (renderer → agent). */
data class CallAgentFunction(
    val surfaceId: String,
    val functionCallId: String,
    val callFunction: FunctionInvocation,
) : A2uiMessage {
    override val version: String = A2uiMessageSerializer.VALUE_VERSION
}

/**
 * Returns the renderer's answer to an agent's [CallRendererFunction], correlated by
 * [functionCallId] (renderer → agent).
 */
data class RendererFunctionResponse(
    val functionCallId: String,
    val result: FunctionResult,
) : A2uiMessage {
    override val version: String = A2uiMessageSerializer.VALUE_VERSION
}

/**
 * Reports a renderer-side failure to the agent.
 *
 * [Invariant] Renderer → agent only. A2UI v1.0 defines no agent → renderer `error` message, so a
 * server must not send one; close the transport or reply in-band instead.
 *
 * The subtypes exist because the spec requires `surfaceId` **exclusive-or** `functionCallId`, and
 * `VALIDATION_FAILED` additionally requires `path`. Modelling that as one class with nullable
 * fields makes the illegal combinations representable; these make them unconstructible.
 */
sealed interface A2uiError : A2uiMessage {

    /**
     * Machine-readable error code, e.g. `INVALID_FUNCTION_CALL`. This is the in-process code;
     * [A2uiMessageSerializer] writes the spec's wire code for it: `INTEGRITY_ERROR` for
     * [DUPLICATE_COMPONENT_ID], [DANGLING_REFERENCE], [ORPHANED_COMPONENT] and [SURFACE_NOT_FOUND],
     * `RECURSION_LIMIT_EXCEEDED` for [CIRCULAR_REFERENCE] and [SELF_REFERENCE], and
     * `CATALOG_NOT_FOUND` for [CATALOG_ERROR]. A [Validation] tagged [CATALOG_UNRESOLVED] is
     * written as `CATALOG_NOT_FOUND` and one tagged [DATA_WRITE_REJECTED] as `DATA_ERROR`, both
     * with no `path`.
     */
    val code: String

    /** One or two sentences describing what went wrong. */
    val message: String

    /**
     * A failure attributed to a surface.
     *
     * @throws IllegalArgumentException if [code] is one of [VALIDATION_CODES]; use [Validation].
     */
    data class Surface(
        override val code: String,
        override val message: String,
        val surfaceId: String,
    ) : A2uiError {
        override val version: String = A2uiMessageSerializer.VALUE_VERSION

        init {
            require(code !in VALIDATION_CODES) {
                "$code requires a failing path — use A2uiError.Validation"
            }
        }
    }

    /**
     * A message that failed catalog or schema validation.
     *
     * [path] is a JSON Pointer into the offending message, e.g. `/components/0/text`. [code] is
     * `VALIDATION_FAILED`, or `UNALLOWED_PARENT`/`UNALLOWED_CHILD` for a catalog composition rule.
     * [detailCode] classifies the failure for in-process callers ([MISSING_FIELD], [TYPE_MISMATCH],
     * [INVALID_VALUE], [DATA_WRITE_REJECTED], [CATALOG_UNRESOLVED], [RECURSION_LIMIT]); a
     * composition error ([UNALLOWED_PARENT], [UNALLOWED_CHILD]) repeats its code here; null when
     * the raising check sets none. [Invariant] [detailCode] is never written as a field: the wire
     * schema closes this error at `code, surfaceId, path, message`, so a decoded error always has
     * it null. It does change the code written: [CATALOG_UNRESOLVED] goes out as
     * `CATALOG_NOT_FOUND` and [DATA_WRITE_REJECTED] as `DATA_ERROR`, both without a `path`, and
     * such a frame decodes back as a [Surface] error, not a Validation.
     *
     * @throws IllegalArgumentException if [code] is not one of [VALIDATION_CODES].
     */
    data class Validation(
        override val message: String,
        val surfaceId: String,
        val path: String,
        override val code: String = VALIDATION_FAILED,
        val detailCode: String? = null,
    ) : A2uiError {
        override val version: String = A2uiMessageSerializer.VALUE_VERSION

        init {
            require(code in VALIDATION_CODES) { "A2uiError.Validation cannot carry code '$code'" }
        }
    }

    /**
     * A failure attributed to a `functionCallId` for which no function response can be formed, such
     * as an undecodable frame whose id is still readable.
     *
     * [Anti-Pattern] Do not report a call that was decoded but failed here: answer it with a
     * [RendererFunctionResponse] carrying [FunctionResult.Failure]. The one exception is RFC-0004
     * A.4: a `callRendererFunction` whose `catalogId` the renderer does not hold is reported here,
     * unanswered.
     *
     * @throws IllegalArgumentException if [code] is one of [VALIDATION_CODES], whose wire form
     *   needs `surfaceId` and `path`.
     */
    data class FunctionCall(
        override val code: String,
        override val message: String,
        val functionCallId: String,
    ) : A2uiError {
        override val version: String = A2uiMessageSerializer.VALUE_VERSION

        init {
            require(code !in VALIDATION_CODES) {
                "$code requires a surfaceId and a failing path — use A2uiError.Validation"
            }
        }
    }

    companion object {
        /** Reserved code whose wire form requires both `surfaceId` and `path`. */
        const val VALIDATION_FAILED = "VALIDATION_FAILED"

        /**
         * Code for a function call the renderer rejects: unknown function, disallowed caller, or
         * failed execution.
         */
        const val INVALID_FUNCTION_CALL = "INVALID_FUNCTION_CALL"

        /** A component placed under a parent type its definition's `allowedParents` excludes. */
        const val UNALLOWED_PARENT = "UNALLOWED_PARENT"

        /** A container holding a child type its definition's `allowedChildren` excludes. */
        const val UNALLOWED_CHILD = "UNALLOWED_CHILD"

        /**
         * [Validation.detailCode] and [A2uiDecodeException.detailCode]: a required field is absent.
         */
        const val MISSING_FIELD = "missing_field"

        /**
         * [Validation.detailCode] and [A2uiDecodeException.detailCode]: a field is present with the
         * wrong JSON type.
         */
        const val TYPE_MISMATCH = "type_mismatch"

        /**
         * [Validation.detailCode]: a field has the right type and a value the schema or a syntax
         * rule refuses.
         */
        const val INVALID_VALUE = "invalid_value"

        /**
         * [Validation.detailCode]: function calls nest past the recursion limit. In-process callers
         * treat it as a recursion error; the wire code stays `VALIDATION_FAILED` with its `path`.
         */
        const val RECURSION_LIMIT = "recursion_limit"

        /**
         * [Validation.detailCode]: an `updateDataModel` path is a well-formed pointer and the data
         * model refused the write.
         */
        const val DATA_WRITE_REJECTED = "data_write_rejected"

        /**
         * [Surface] code: a `createSurface` whose `surfaceId` is already held; the first surface is
         * kept.
         */
        const val INTEGRITY_ERROR = "INTEGRITY_ERROR"

        /** [Surface] code: one message carries the same component id twice. */
        const val DUPLICATE_COMPONENT_ID = "DUPLICATE_COMPONENT_ID"

        /** [Surface] code: a component names itself in one of its child slots. */
        const val SELF_REFERENCE = "SELF_REFERENCE"

        /** [Surface] code: child references form a cycle of two or more components. */
        const val CIRCULAR_REFERENCE = "CIRCULAR_REFERENCE"

        /**
         * [Surface] code: a child slot names a component that is neither on the surface nor in the
         * message.
         */
        const val DANGLING_REFERENCE = "DANGLING_REFERENCE"

        /**
         * [Surface] code: a message carries a component that is not reachable from the surface's
         * root. Under a per-call `ValidationConfig`, any component on the surface that the root
         * does not reach.
         */
        const val ORPHANED_COMPONENT = "ORPHANED_COMPONENT"

        /**
         * [Surface] code: a component's JSON, or a chain of component references, is deeper than
         * the renderer's limit.
         */
        const val RECURSION_LIMIT_EXCEEDED = "RECURSION_LIMIT_EXCEEDED"

        /**
         * [Surface] code: evaluating a dynamic value stopped because a function refused its
         * arguments (upstream's `ExpressionError`).
         */
        const val EXPRESSION_ERROR = "EXPRESSION_ERROR"

        /**
         * [Surface] code: a function call resolved to no catalog, because it names none and the
         * surface has no default, or names one the renderer does not hold (upstream's
         * `CatalogError`).
         */
        const val CATALOG_ERROR = "CATALOG_ERROR"

        /**
         * [Surface] code: the renderer does not hold the named catalog (wire form of
         * [CATALOG_ERROR]).
         */
        const val CATALOG_NOT_FOUND = "CATALOG_NOT_FOUND"

        /** [Surface] code: a data-model write was refused. */
        const val DATA_ERROR = "DATA_ERROR"

        /** [Surface] code: a function handler failed while running. */
        const val EXECUTION_ERROR = "EXECUTION_ERROR"

        /**
         * [Surface] code: an event action the renderer refused to send (no name, or a userMessage
         * that is not a string).
         */
        const val INVALID_ACTION = "INVALID_ACTION"

        /** [Surface] code: a message names a surface the renderer does not hold. */
        const val SURFACE_NOT_FOUND = "SURFACE_NOT_FOUND"

        /**
         * [Surface] code: the surface draws a component whose type no held catalog renders; sent
         * once per component, as the renderer finds it, within the host's render-report bound.
         */
        const val UNKNOWN_COMPONENT_TYPE = "UNKNOWN_COMPONENT_TYPE"

        /**
         * [Surface] code: the surface draws a component that is its own ancestor; sent once per
         * cycle, as the renderer finds it, within the host's render-report bound.
         */
        const val CYCLIC_REFERENCE = "CYCLIC_REFERENCE"

        /**
         * [Validation.detailCode]: the catalog a message names is not held, has no default, or is
         * another version.
         */
        const val CATALOG_UNRESOLVED = "catalog_unresolved"

        /**
         * Codes whose wire form requires `surfaceId` and `path`, so only [Validation] carries them.
         */
        val VALIDATION_CODES: Set<String> =
            setOf(VALIDATION_FAILED, UNALLOWED_PARENT, UNALLOWED_CHILD)
    }
}
