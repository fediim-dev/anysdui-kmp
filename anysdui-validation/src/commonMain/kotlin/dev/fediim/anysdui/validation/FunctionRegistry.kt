package dev.fediim.anysdui.validation

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Functional handler for executing an SDUI function invocation on a host of type [H].
 *
 * [Invariant] A handler written against [FunctionHost] serves any host that implements it.
 * [Invariant] A throw in a component action sends the agent a fixed `EXECUTION_ERROR` naming the
 * function; the throw's message stays in the local diagnostic. [Anti-Pattern] Throwing with a
 * secret in the message: `callRendererFunction` still sends up to 512 characters of the handler's
 * text to the agent.
 */
fun interface SduiFunctionHandler<in H> {
    /**
     * Executes the function with the supplied [args] and returns the computed [JsonElement] result.
     */
    suspend fun invoke(args: JsonObject, host: H): JsonElement
}

/**
 * Metadata and invocation handler for a registered SDUI function.
 *
 * [Invariant] With [requiresUserActivation] the function is never run for the agent
 * (`callRendererFunction` fails with `INVALID_FUNCTION_CALL`); a held catalog's declaration can add
 * the requirement and never removes it. [Anti-Pattern] Declaring the requirement only in a catalog:
 * it then holds only for calls that resolve to that catalog. Set it here to make it hold for every
 * call.
 */
data class RegisteredFunction<H>(
    val name: String,
    val callableFrom: CallableFrom = CallableFrom.RENDERER_OR_AGENT,
    val returnType: String = "void",
    val requiresUserActivation: Boolean = false,
    val handler: SduiFunctionHandler<H>,
)

/**
 * Registry of renderer-side functions: an agent runs them through `callRendererFunction` messages,
 * and a component action's `functionCall` runs one when the action is a user activation.
 *
 * [Invariant] From an action a registered function runs only when compiled code declared the
 * invocation a user gesture (`@SduiUserGesture`, the `clickable` modifier op, or a Markdown link's
 * click listener in the basic `Text`), the function is not `AGENT_ONLY`, and, on a host that holds
 * function metadata for any catalog, the catalog the action resolves to declares it and not as
 * `agentOnly`. Any other action `functionCall` that is not routed to the agent runs nothing.
 * [Anti-Pattern] Expecting an action fired from an effect or a load callback (such as
 * `Model3D.onLoadError`) to run a function registered here: it is not a user activation.
 * [Anti-Pattern] Registering a name a catalog declares for the agent: a registered name is the
 * renderer's, so a call of it bound in the UI is never sent as `callAgentFunction`.
 */
class FunctionRegistry<H> {
    private val functions = mutableMapOf<String, RegisteredFunction<H>>()

    /**
     * Registers a new [function] definition in the registry.
     *
     * [Anti-Pattern] Registering an agent-callable function that changes a theme or mode through
     * `SurfaceState.updateTheme` or `SurfaceState.updateMode` without checking
     * [FunctionHost.themePolicy] in its handler: those two are the host's own path and skip the
     * policy, which the built-in `setTheme` and `setThemeMode` apply.
     */
    fun register(function: RegisteredFunction<H>) {
        functions[function.name] = function
        templateArgNames.remove(function.name)
        withBuiltIns = null
    }

    private val templateArgNames = mutableMapOf<String, Set<String>>()

    /**
     * Registers [function] as [register] does and declares [templateArgs]: an argument of that name
     * whose sent value is a string literal reaches the function interpolated as a `formatString`
     * template, wherever the runtime runs it (an agent's `callRendererFunction`, an action, a
     * binding). [Invariant] The interpolation runs under that path's caller checks, so a template
     * part naming a function the caller may not call is refused. A path or call-result value is
     * never interpolated, so data cannot read other data. A plain [register] of the name clears the
     * declaration.
     */
    fun register(function: RegisteredFunction<H>, templateArgs: Set<String>) {
        register(function)
        if (templateArgs.isNotEmpty()) templateArgNames[function.name] = templateArgs.toSet()
        withBuiltIns = null
    }

    /** The template arguments declared for [name]; empty when none. */
    @AnysduiInternalApi
    fun templateArgs(name: String): Set<String> = templateArgNames[name].orEmpty()

    /** Retrieves a registered function definition by [name], or null if unregistered. */
    fun get(name: String): RegisteredFunction<H>? = functions[name]

    private val expressions = mutableMapOf<String, ExpressionFunction>()

    /**
     * Registers [function] as a synchronous expression function the host evaluates locally, in a
     * binding, an action and an outbound argument, and never routes to the agent.
     *
     * [Invariant] Throws [IllegalArgumentException] for a name the built-in expression functions,
     * the check functions or `formatString` already own. A name registered here is not in
     * [registeredNames], which lists handlers only.
     */
    @AnysduiInternalApi
    fun registerExpression(name: String, function: ExpressionFunction) {
        require(
            name !in ExpressionFunctions.DEFAULT &&
                name !in ChecksEvaluator.FUNCTION_NAMES &&
                name != "formatString"
        ) {
            "the built-in expression function '$name' cannot be replaced"
        }
        expressions[name] = function
        withBuiltIns = null
    }

    /** The expression function registered under [name], or null. */
    @AnysduiInternalApi fun expression(name: String): ExpressionFunction? = expressions[name]

    private var withBuiltIns: Map<String, ExpressionFunction>? = null

    /**
     * The built-in expression functions plus every registered one, by name; built once and rebuilt
     * after the next [registerExpression] or [register]; an expression whose name declares template
     * args is a [TemplatedExpression].
     */
    @AnysduiInternalApi
    fun expressionFunctions(): Map<String, ExpressionFunction> =
        withBuiltIns
            ?: (ExpressionFunctions.DEFAULT +
                    expressions.mapValues { (name, function) ->
                        templateArgNames[name]?.let { TemplatedExpression(function, it) }
                            ?: function
                    })
                .also { withBuiltIns = it }

    /** Names of every registered function; tests use it to check the catalogs declare them all. */
    @AnysduiInternalApi fun registeredNames(): Set<String> = functions.keys.toSet()

    companion object {
        private const val THEME_POLICY_LOCKED =
            "Theme changes are disabled by the host's themePolicy (HOST_ONLY)"

        /**
         * Fails a theme call on a `HOST_ONLY` host before the handler reads any argument, so its
         * answer is the same whatever the call carries: through these calls a locked host tells its
         * agent neither which surface ids exist nor which themes are valid. [Invariant] A host that
         * holds the function's catalog declaration answers an argument of a kind that declaration
         * refuses before the handler runs, with a text that repeats no agent value.
         */
        private fun FunctionHost.refuseWhenThemeIsLocked() {
            if (themePolicy == ThemePolicy.HOST_ONLY)
                throw IllegalArgumentException(THEME_POLICY_LOCKED)
        }

        /**
         * Creates a [FunctionRegistry] with `openUrl`, `formatString`, `setTheme`, `setThemeMode`
         * and the agent-only `model3d_*` camera commands.
         *
         * [urlOpener] is the platform hook that hands a URL to the browser or OS; it is called on
         * the UI thread, inside the user's click on the confirmation prompt. On web the hook must
         * open with `noopener,noreferrer`; the runtime cannot enforce that on it. [Invariant]
         * `openUrl` is `RENDERER_ONLY` and requires a user activation, as the catalogs declare it:
         * an agent's `callRendererFunction` for it fails with `INVALID_FUNCTION_CALL`, and it runs
         * only from a user-activated action. [Invariant] `openUrl` hands off only an absolute
         * `http`/`https` URL given as a JSON string, with a plain ASCII host and no userinfo
         * (`mailto:`, `tel:` and relative URLs are refused; see [urlHandOffHost]). It first shows
         * the destination host in a prompt on the action's surface, and calls [urlOpener] once only
         * when the user confirms, passing the URL with its scheme in lower case (`HTTPS://` becomes
         * `https://`, as Android intent filters match schemes case-sensitively) and every other
         * character as sent. With no [urlOpener], or while another link awaits confirmation on that
         * surface, it shows and opens nothing. Its failures are fixed texts that contain no part of
         * the URL. [Invariant] `openUrl` checks its `url` and the [urlOpener] before it asks the
         * host for the user activation ([FunctionHost.offerUrlHandOff]), so a handler invoked
         * outside a user-activated action fails on a bad argument or a missing opener first.
         * [Invariant] `setTheme` and `setThemeMode` apply the host's [FunctionHost.themePolicy];
         * under `HOST_ONLY` they change nothing and fail with `EXECUTION_ERROR`, the message "An
         * error occurred during function execution. " followed by one fixed text whatever the
         * arguments are (checked before the handler reads any argument; a host holding the catalog
         * answers an argument of a refused kind first, without repeating it). Under the other
         * policies a `setTheme` theme over [FunctionHost.maxThemeChars] fails the same way, checked
         * before the handler reads any other argument. A failure repeats at most 64 characters and
         * `…` of the agent's `surfaceId`, `mode` or `componentId`.
         */
        fun <H : FunctionHost> default(urlOpener: ((String) -> Unit)? = null): FunctionRegistry<H> {
            val registry = FunctionRegistry<H>()

            registry.register(
                RegisteredFunction(
                    name = "openUrl",
                    callableFrom = CallableFrom.RENDERER_ONLY,
                    returnType = "void",
                    requiresUserActivation = true,
                    handler = { args, host ->
                        val url =
                            (args["url"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                                ?: throw IllegalArgumentException("openUrl needs a string 'url'")
                        val destination =
                            urlHandOffHost(url)
                                ?: throw IllegalArgumentException(
                                    "openUrl accepts only an http or https URL with a plain host"
                                )
                        val opener =
                            urlOpener ?: throw IllegalStateException("the host has no urlOpener")
                        // urlHandOffHost accepted an http(s) scheme in any case; schemes are
                        // case-insensitive (RFC 3986 §3.1), so hand off the canonical form.
                        val handedOff =
                            url.substringBefore("://").lowercase() +
                                "://" +
                                url.substringAfter("://")
                        when (host.offerUrlHandOff(destination) { opener(handedOff) }) {
                            UrlHandOffResult.OFFERED -> Unit
                            UrlHandOffResult.NO_USER_ACTIVATION ->
                                throw IllegalStateException(
                                    "openUrl runs only from a user-activated action"
                                )
                            UrlHandOffResult.ANOTHER_WAITING ->
                                throw IllegalStateException(
                                    "another link is waiting for confirmation"
                                )
                        }
                        JsonPrimitive(true)
                    },
                )
            )

            registry.register(
                RegisteredFunction(
                    name = "formatString",
                    callableFrom = CallableFrom.RENDERER_ONLY,
                    returnType = "string",
                    handler = { _, _ ->
                        throw UnsupportedOperationException(
                            "formatString is evaluated within renderer interpolation"
                        )
                    },
                )
            )

            registry.register(
                RegisteredFunction(
                    name = "model3d_resetCamera",
                    callableFrom = CallableFrom.AGENT_ONLY,
                    returnType = "void",
                    handler = { args, host ->
                        val componentId =
                            (args["componentId"] as? JsonPrimitive)?.content
                                ?: (args["id"] as? JsonPrimitive)?.content
                                ?: throw IllegalArgumentException(
                                    "Missing required argument 'componentId'"
                                )
                        val controller =
                            host.getModel3dController(componentId)
                                ?: throw IllegalArgumentException(
                                    "No Model3D component found with id '${echoedId(componentId)}'"
                                )
                        controller.resetCamera()
                        JsonObject(mapOf("status" to JsonPrimitive("ok")))
                    },
                )
            )

            registry.register(
                RegisteredFunction(
                    name = "model3d_frameContent",
                    callableFrom = CallableFrom.AGENT_ONLY,
                    returnType = "void",
                    handler = { args, host ->
                        val componentId =
                            (args["componentId"] as? JsonPrimitive)?.content
                                ?: (args["id"] as? JsonPrimitive)?.content
                                ?: throw IllegalArgumentException(
                                    "Missing required argument 'componentId'"
                                )
                        val controller =
                            host.getModel3dController(componentId)
                                ?: throw IllegalArgumentException(
                                    "No Model3D component found with id '${echoedId(componentId)}'"
                                )
                        controller.frameContent()
                        JsonObject(mapOf("status" to JsonPrimitive("ok")))
                    },
                )
            )

            registry.register(
                RegisteredFunction(
                    name = "model3d_setCamera",
                    callableFrom = CallableFrom.AGENT_ONLY,
                    returnType = "void",
                    handler = { args, host ->
                        val componentId =
                            (args["componentId"] as? JsonPrimitive)?.content
                                ?: (args["id"] as? JsonPrimitive)?.content
                                ?: throw IllegalArgumentException(
                                    "Missing required argument 'componentId'"
                                )
                        val controller =
                            host.getModel3dController(componentId)
                                ?: throw IllegalArgumentException(
                                    "No Model3D component found with id '${echoedId(componentId)}'"
                                )
                        val distance =
                            (args["distance"] as? JsonPrimitive)?.decimalOrNull()?.toFloat()
                                ?: (args["cameraDistance"] as? JsonPrimitive)
                                    ?.decimalOrNull()
                                    ?.toFloat()
                        val azimuth =
                            (args["azimuth"] as? JsonPrimitive)?.decimalOrNull()?.toFloat()
                                ?: (args["cameraAzimuth"] as? JsonPrimitive)
                                    ?.decimalOrNull()
                                    ?.toFloat()
                        val elevation =
                            (args["elevation"] as? JsonPrimitive)?.decimalOrNull()?.toFloat()
                                ?: (args["cameraElevation"] as? JsonPrimitive)
                                    ?.decimalOrNull()
                                    ?.toFloat()
                        controller.setCamera(distance, azimuth, elevation)
                        JsonObject(mapOf("status" to JsonPrimitive("ok")))
                    },
                )
            )

            registry.register(
                RegisteredFunction(
                    name = "setTheme",
                    callableFrom = CallableFrom.AGENT_ONLY,
                    returnType = "void",
                    handler = { args, host ->
                        host.refuseWhenThemeIsLocked()
                        val themeElement = args["theme"]
                        // Checked first among the argument checks, as for the createSurface theme:
                        // an over-cap blob is never validated or decoded into a ThemeSpec.
                        if (themeElement != null && exceedsJsonDepth(themeElement)) {
                            throw IllegalArgumentException(
                                "Theme is nested deeper than $MAX_JSON_DEPTH levels"
                            )
                        }
                        val size = themeElement?.toString()?.length ?: 0
                        if (size > host.maxThemeChars) {
                            throw IllegalArgumentException(
                                "Theme is $size characters, over the ${host.maxThemeChars} limit"
                            )
                        }
                        if (themeElement !is JsonObject) {
                            throw IllegalArgumentException(
                                "Missing or invalid argument 'theme': expected JSON object"
                            )
                        }
                        val surfaceId = (args["surfaceId"] as? JsonPrimitive)?.content
                        val check =
                            checkThemeSpec(
                                themeElement,
                                surfaceId ?: "default",
                                basePath = "/args/theme",
                            )
                        val checkedTheme =
                            check.theme
                                ?: throw IllegalArgumentException(
                                    "Theme validation failed: ${check.errors.first().message}"
                                )
                        // Only `motion` failed: the rest of the theme applies (RFC-0006 MD-7).
                        if (check.motionDropped) {
                            SduiDiagnostics.report(
                                "AnySDUI: setTheme: the theme's motion is dropped, it fails " +
                                    "${check.errors.size} check(s), the first at " +
                                    "'${echoedId(check.errors.first().path)}'"
                            )
                        }
                        val themeSpec = decodeThemeSpec(checkedTheme).getOrThrow()
                        when (host.applyAgentTheme(surfaceId, themeSpec)) {
                            AgentThemeResult.APPLIED -> Unit
                            AgentThemeResult.NO_SUCH_SURFACE ->
                                throw IllegalArgumentException(
                                    "Surface not found: ${echoedId(surfaceId) ?: "default"}"
                                )
                            AgentThemeResult.REFUSED_BY_POLICY ->
                                throw IllegalArgumentException(THEME_POLICY_LOCKED)
                        }
                        JsonObject(mapOf("status" to JsonPrimitive("ok")))
                    },
                )
            )

            registry.register(
                RegisteredFunction(
                    name = "setThemeMode",
                    callableFrom = CallableFrom.AGENT_ONLY,
                    returnType = "void",
                    handler = { args, host ->
                        host.refuseWhenThemeIsLocked()
                        val modeStr =
                            (args["mode"] as? JsonPrimitive)?.content
                                ?: throw IllegalArgumentException(
                                    "Missing required argument 'mode'"
                                )
                        val mode =
                            when (modeStr.lowercase()) {
                                "light" -> ThemeMode.LIGHT
                                "dark" -> ThemeMode.DARK
                                "system" -> ThemeMode.SYSTEM
                                else ->
                                    throw IllegalArgumentException(
                                        "Invalid mode '${echoedId(modeStr)}': expected 'light', 'dark', or 'system'"
                                    )
                            }
                        val surfaceId = (args["surfaceId"] as? JsonPrimitive)?.content
                        when (host.applyAgentMode(surfaceId, mode)) {
                            AgentThemeResult.APPLIED -> Unit
                            AgentThemeResult.NO_SUCH_SURFACE ->
                                throw IllegalArgumentException(
                                    "Surface not found: ${echoedId(surfaceId) ?: "default"}"
                                )
                            AgentThemeResult.REFUSED_BY_POLICY ->
                                throw IllegalArgumentException(THEME_POLICY_LOCKED)
                        }
                        JsonObject(mapOf("status" to JsonPrimitive("ok")))
                    },
                )
            )

            return registry
        }
    }
}
