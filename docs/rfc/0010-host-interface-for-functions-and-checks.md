# RFC-0010 — A host interface so functions and checks can leave the runtime

| | |
|---|---|
| **Status** | **Accepted.** The operator decided D1 to D4 and D6 on 2026-10-11 (§1.1; the record is round 1 and round 2). Three decisions differ from the recommendation: D1 (D7 (b) as worded, not the narrower proposal), D3 (`RenderScope` implements `CheckScope`) and D6 (the theme model is split). §4 is the decided design; the proposal as first recommended is kept in Appendix A. The RFC itself changes no code. What the pull requests found that differs from the text is in §9. |
| **Date** | 2026-10-11 |
| **Affects** | `anysdui-runtime` (`ChecksEvaluator.kt`, `FunctionRegistry.kt`, `UrlHandOff.kt`, `CatalogRegistration.kt`, `RenderScope.kt`, `SurfaceHost.kt`, `ThemeSpec.kt`, `Model3dCameraController.kt`, `CatalogRenderer.kt`) · `anysdui-validation` (new files) · the public function API (`SduiFunctionHandler`, `RegisteredFunction`, `FunctionRegistry`) · `CatalogRegistration` · `CONSTRAINTS.md` Seam 8 (its sentence on what the module holds; its prohibition on Compose is not touched) |
| **Related** | [RFC-0009](0009-runtime-logic-ui-separation.md) §9, §11 (D7), §12 · [Architecture](../get-started/how-it-works.md) · [Protocol](../reference/protocol/index.md) |
| **Tracking issue** | The proposal issue · the acceptance issue |
| **Tree read at** | `2d1d8ee1` for the proposal; the code is the same at `fb33aa42`, where the decided design was written. Unless a path says otherwise, files are under `anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/`. |

---

> Source paths are as of the tree this RFC read; a path under `org/example/anysdui` has since moved or been split.

## 1. Summary

RFC-0009 left four Compose-free files in `anysdui-runtime` because they take or return types that hold Compose state: `ChecksEvaluator.kt`, `FunctionRegistry.kt`, `UrlHandOff.kt` and `CatalogRegistration.kt`. The operator decided (D7 (b)) that they move to `anysdui-validation` behind an interface, under an RFC of their own. This is that RFC.

Reading every use the four files make of the runtime gives a finding that shapes the answer: **the four files are held by four different things, and one interface does not free them.** The RFC first recommended moving less than D7 (b) asked (Appendix A). The operator kept D7 (b): everything moves that can. What is decided:

| File | Lines | What holds it | Decided |
|---|---|---|---|
| `ChecksEvaluator.kt` | 410 | Four things it asks of a `RenderScope` and its surface | Moves, behind `CheckScope`, which `RenderScope` implements (§4.1) |
| `FunctionRegistry.kt` | 257 | One parameter type (`host: SurfaceHost`) in the registry's types; the seven built-in functions use the host, the surface and the theme | Moves whole: the types generic in the host, `default()` and the built-ins written against a `FunctionHost` interface that `SurfaceHost` implements (§4.2) |
| `UrlHandOff.kt` | 92 | A Compose state on `SurfaceState` that the confirmation prompt draws from | `urlHandOffHost` moves; `openUrl` reaches the prompt through `FunctionHost`; the prompt's state and its settling stay (§4.3, and §6.1 on why this is narrower than the answer as worded) |
| `CatalogRegistration.kt` | 111 | `CatalogRenderer`, whose contract is a `@Composable` function | Moves, generic in the renderer: `CatalogRegistration<out R : CatalogIdentity>`; the functions that return a drawable renderer stay (§4.5) |

Two more files move because the built-ins need them: the Compose-free part of `ThemeSpec.kt` (§4.4) and `Model3dCameraController.kt`.

The four files have 870 lines. RFC-0009 §9 counted 901 at its own commit, before its PR 1 relocated code out of them; the difference is drift, not an error.

### 1.1 Decisions at a glance

| # | Decision | Recommended | Class | Decided |
|---|---|---|---|---|
| D1 | How far to go: the narrower proposal, D7 (b) as worded, or leave all four | the narrower proposal | reversible | **(b) D7 (b) as worded.** `CatalogRegistration` by the type-parameter variant, so Seam 8's prohibition is untouched |
| D2 | `CheckScope`: API a host may implement, or marked `@AnysduiInternalApi` | host API | reversible · confirm at the tag gate | **(a) host API** |
| D3 | `RenderScope` implements `CheckScope`, or holds an adapter | an adapter | reversible · confirm at the tag gate | **(b) it implements it** |
| D4 | The function host: a type parameter, an interface, or the registry stays in the runtime | a type parameter, if the registry is to move at all | reversible · confirm at the tag gate | **(a) a type parameter, and the built-ins move too**, against a `FunctionHost` interface (round 2: "both") |
| D5 | Names of the new types and files | the working names | reversible · confirm at the tag gate | not asked; the working names stand |
| D6 | Split the theme model (`ThemeSpec.kt`) | not now | reversible | **yes**: it follows from the built-ins moving |

---

## 2. The four files today

None of the four imports Compose, and none carries `@AnysduiInternalApi`.

### 2.1 `ChecksEvaluator.kt`

It declares `CheckResult` (`:21`), `CheckSeverity` (`:35`) and the object `ChecksEvaluator` (`:65`) with three public functions, each taking `scope: RenderScope`: `evaluateRule` (`:125`), `evaluateCondition` (`:174`) and `evaluateFunctionCall` (`:245`), and an internal overload of the last that carries a catalog id (`:253`).

What it takes from the runtime:

| What | Where it is used | Declared |
|---|---|---|
| `RenderScope.resolveValue(element)` | `:147`, `:186`, `:269`, `:282`, `:284`, `:316`, `:389` | `RenderScope.kt:600`, public |
| `RenderScope.requiringAgentAnswers(block)` | `:135`, `:175`, `:250` | `RenderScope.kt:631`, internal |
| `RenderScope.state.refusesText(text)` | `:160` | `SurfaceState.kt:286`, internal |
| `RenderScope.state.host`, then `host.routesToAgent(call, catalogId ?: state.catalogId)` | `:262`, `:263` | `SurfaceState.kt:26`, `:45`; `AgentFunctionCalls.kt:189`, internal |

Everything else it uses is already in `anysdui-validation`: `ComponentNode`, `SafeRegex`, `SduiDiagnostics`, `ExpressionEvaluator.sanitize` and `checkBoundOrNull`.

Who calls it. In main code, one place: `RenderScope.checkResults` (`RenderScope.kt:501`) calls `evaluateRule`, and `routesToAgent` reads `ChecksEvaluator.FUNCTION_NAMES` (`AgentFunctionCalls.kt:191`). `evaluateCondition` and the public `evaluateFunctionCall` are called from tests only. No code outside `anysdui-runtime` names `ChecksEvaluator` (one comment in `anysdui-validation` mentions it); catalogs reach checks through `RenderScope.checkResults`, `evaluateChecks`, `isNodeError` and `nodeErrorMessage`, which stay where they are.

### 2.2 `FunctionRegistry.kt`

It declares the handler `SduiFunctionHandler` (`:13`, one member: `suspend fun invoke(args: JsonObject, host: SurfaceHost): JsonElement`, `:17`), `RegisteredFunction` (`:29`) and `FunctionRegistry` (`:51`) with `register` (`:62`), `get` (`:69`), the internal `registeredNames` (`:72`) and, in its companion, `default(urlOpener)` (`:107`).

The registry's three types use the runtime in **one place**: the parameter `host: SurfaceHost` at `:17`. Every other use is inside `default()`, in its seven built-in handlers:

| Built-in | What it reaches |
|---|---|
| `openUrl` | `currentCoroutineContext()[UserActivation]` (`:117`, the file's only use of `kotlinx.coroutines`), `urlHandOffHost` (`:121`), `SurfaceState.offerUrlHandOff` (`:124`) |
| `formatString` | nothing of the host |
| `model3d_resetCamera`, `model3d_frameContent`, `model3d_setCamera` | `host.getModel3dController(id)` (`:152`, `:169`, `:186`) and the controller's three methods |
| `setTheme` | `host.themePolicy` and `ThemePolicy.HOST_ONLY` (`:83`), `host.maxThemeChars` (`:210`), `decodeThemeSpec` (`:221`), `host.getSurface` (`:222`), `SurfaceState.applyAgentTheme(theme, host.themePolicy, host.hostTheme)` (`:224`) |
| `setThemeMode` | `ThemeMode` (`:240`), `host.getSurface` (`:246`), `SurfaceState.applyAgentMode` (`:248`) |

`validateThemeSpec`, `echoedId` and `CallableFrom`, which the file also uses, are already in `anysdui-validation`.

Who uses the API:

- **No class implements `SduiFunctionHandler` anywhere.** Every handler is a lambda: the seven built-ins, and those at eight construction sites in the runtime's tests, all of which ignore `host`.
- `FunctionRegistry.default(…)` is called twice in the runtime's main code (as a default argument, `SurfaceHost.kt:79` and `:124`), twice in `shared` (`shared/src/commonMain/kotlin/org/example/anysdui_kmp/App.kt:598`, `A2aSample.kt:103`), and in tests of the runtime and of `anysdui-compose-basic`.
- `register(…)` is called outside this file only in the runtime's tests.
- The handler is invoked in two places: `SurfaceHost.kt:585` (an agent's `callRendererFunction`) and `AgentFunctionCalls.kt:240` (a user-activated action).
- `anysdui-processor` emits none of these symbols: a search of `anysdui-processor/src/main` for `FunctionRegistry`, `RegisteredFunction`, `SduiFunctionHandler`, `ChecksEvaluator`, `CatalogRegistration` and `urlHandOffHost` finds nothing. Generated renderers are not affected by anything in this RFC.
- No code in `anysdui-validation` or `anysdui-agent` uses the registry's types (one doc comment in `ExpressionEvaluator.kt` mentions `FunctionRegistry`). The catalog's own description of a function (`FunctionDefinition`, in `anysdui-validation`) and the registry meet only in the runtime, where `routesToAgent` and the two invocation sites compare them.

### 2.3 `UrlHandOff.kt`

- `urlHandOffHost(url: String): String?` (`:67`) is public and pure: string checks on a URL, no runtime type. It is the only part of the file another module uses (`anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Markdown.kt:134`).
- The rest is internal: `UserActivation` (`:15`, a coroutine context element that carries the `SurfaceState` of the action), `UrlHandOff` (`:23`) and two extensions on `SurfaceState`, `offerUrlHandOff` (`:33`) and `settleUrlHandOff` (`:43`). Both read and write `SurfaceState.pendingUrlHandOff` (`SurfaceState.kt:37`), a `mutableStateOf` the confirmation prompt in `SduiSurface.kt` draws from.

### 2.4 `CatalogRegistration.kt`

`CatalogRegistration(renderer: CatalogRenderer, validator: CatalogValidator)` (`:22`) pairs the two halves of one catalog and checks they name the same catalog id. Its companion turns a list into a renderer (`toRenderer`, `:43`, through `resolveRenderer` in `SduiSurface.kt:299`), a validator (`toValidator`, `:56`) or both (`toPair`, `:69`), and `checkPrecedence` (`:79`) compares a renderer's and a validator's catalog order. Below the class the file declares three public extensions on `List<CatalogRegistration>` that delegate to the companion: `toRenderer()` (`:97`), `toValidator()` (`:104`) and `toPair()` (`:111`). The list form is the one the docs show (`docs/get-started/how-it-works.md:162`); the companion form of `toRenderer` and `toPair` is called only inside the runtime (`SurfaceHost.kt:153` and its tests).

`CatalogRenderer` (`CatalogRenderer.kt:10`) is a `@Stable` interface whose contract is `@Composable fun Render(node, scope)` (`:49`-`:50`). The registration reads only `catalogId` (`:14`) and `supportedCatalogIds` (`:19`) of it, but it holds and returns the renderer itself. The validator half (`CatalogValidator`, `CompositeCatalogValidator`, `SduiValidator`) is already in `anysdui-validation`.

Hosts construct it: `shared` once, and the usage guide, the architecture page and `skills/integrating-anysdui/SKILL.md` show it.

---

## 3. What "behind an interface" has to mean

An interface helps where a file *asks* its host for something: the interface names the questions, the runtime answers them, and the file no longer needs to know who answers. That is the checks evaluator exactly.

It does not help where a file *holds or returns* a Compose type, or *writes* Compose state as its purpose:

- `CatalogRegistration` returns a `CatalogRenderer`. An interface over the renderer that leaves out `Render` would let the pair move, but `toRenderer` could then no longer return something `SduiSurface` can draw; the function would have to stay behind, and with it the reason the class exists.
- The built-in functions are the host's side of a call: `setTheme` exists to write a surface's theme, `openUrl` to show a prompt on a surface. An interface wide enough for them is `SurfaceHost` and `SurfaceState` under another name.

So this RFC separates the *asking* parts and leaves the *acting* parts in the runtime.

The operator's decision keeps this distinction and moves the acting parts anyway where an interface can name what they do: the built-ins move and act through `FunctionHost` (§4.2). What cannot move is only what *is* Compose: the prompt's state and the function that draws.

---

## 4. The decided design

### 4.1 Checks: `CheckScope`, implemented by `RenderScope`

A new interface in `anysdui-validation`, in the runtime's package, public and unmarked (D2):

```kotlin
interface CheckScope {
    /** Resolves a dynamic value (a literal, a `@path` binding, a function call) to its current value. */
    fun resolveValue(element: JsonElement?): JsonElement?
    /** Runs [block] and fails it when a call routed to the agent that it read has no answer. */
    fun requiringAgentAnswers(block: () -> Boolean): Boolean
    /** True when [text] is over the bound a surface shows; such a message is passed over. */
    fun refusesText(text: String): Boolean
    /** True when the check function [call] is implemented nowhere locally and is routed to the agent. */
    fun routesCheckToAgent(call: String, catalogId: String?): Boolean
}
```

`ChecksEvaluator.kt` moves with `CheckResult` and `CheckSeverity`. Its functions take `scope: CheckScope`. The two places that read `scope.state` (`:160`, and `:262`-`:263`) become calls on the interface. Its KDoc link to `RenderScope.evaluateChecks` (`:61`) does not resolve from `anysdui-validation` and becomes plain text.

`RenderScope` implements `CheckScope` (D3). There is no adapter and no extension overload: a `RenderScope` argument is a `CheckScope`, so every existing call compiles as written, and a nested call inside `requiringAgentAnswers` shares the scope's record of unanswered agent calls because it is the same object.

| Before | After | Does a host's source change? |
|---|---|---|
| `ChecksEvaluator.evaluateRule(ruleElem, node, scope: RenderScope): CheckResult` | `evaluateRule(ruleElem, node, scope: CheckScope)` | No |
| `ChecksEvaluator.evaluateCondition(condition, node, scope: RenderScope): Boolean` | `…, scope: CheckScope` | No |
| `ChecksEvaluator.evaluateFunctionCall(call, args, node, scope: RenderScope): Boolean` | `…, scope: CheckScope` | No |
| `class RenderScope` | `class RenderScope : CheckScope` | No. **Three members become public on `RenderScope`**, a type every catalog author sees: `requiringAgentAnswers` (internal today, `RenderScope.kt:631`), `refusesText` (new; it delegates to `SurfaceState.refusesText`, `SurfaceState.kt:286`, which stays internal) and `routesCheckToAgent` (new; it asks the host's `routesToAgent`, `AgentFunctionCalls.kt:189`, which stays internal). `resolveValue` is public already (`RenderScope.kt:600`). |
| `CheckResult`, `CheckSeverity` | unchanged, in another artifact | No |
| `RenderScope.checkResults`, `evaluateChecks`, `isNodeError`, `nodeErrorMessage` | unchanged | No |

What the runtime still reads of the evaluator's internals goes behind `@AnysduiInternalApi`, as RFC-0009 §6 did: `FUNCTION_NAMES` (read by `routesToAgent`), and `MAX_EMAIL_INPUT_LENGTH`, `compileCount` and `resetPatternCacheForTests` (read by tests that stay in the runtime).

**Who benefits.** No module outside the runtime calls the evaluator today. The use this opens is prospective: a server or an agent that holds a component's `checks` and a data model can evaluate them with its own `CheckScope`, without a UI.

### 4.2 Functions: a type parameter and `FunctionHost`

The registry's three types move to `anysdui-validation` and take the host as a type parameter (D4). The built-ins move with them, written against an interface that names what they use of a host:

```kotlin
fun interface SduiFunctionHandler<in H> {
    suspend fun invoke(args: JsonObject, host: H): JsonElement
}
data class RegisteredFunction<H>(name, callableFrom, returnType, requiresUserActivation, handler: SduiFunctionHandler<H>)
class FunctionRegistry<H> {
    fun register(function: RegisteredFunction<H>)
    fun get(name: String): RegisteredFunction<H>?
    companion object {
        fun <H : FunctionHost> default(urlOpener: ((String) -> Unit)? = null): FunctionRegistry<H>
    }
}

interface FunctionHost {
    val themePolicy: ThemePolicy
    val maxThemeChars: Int
    fun getModel3dController(componentId: String): Model3dCameraController?
    fun applyAgentTheme(surfaceId: String?, theme: ThemeSpec): AgentThemeResult
    fun applyAgentMode(surfaceId: String?, mode: ThemeMode): AgentThemeResult
    /** Offers a link for the user's confirmation on the surface of the current user activation. */
    suspend fun offerUrlHandOff(destination: String, open: () -> Unit): UrlHandOffResult
}
enum class AgentThemeResult { APPLIED, REFUSED_BY_POLICY, NO_SUCH_SURFACE }
enum class UrlHandOffResult { OFFERED, ANOTHER_WAITING, NO_USER_ACTIVATION }
```

Why the members are these:

- `themePolicy`, `maxThemeChars` and `getModel3dController` are public on `SurfaceHost` today (`SurfaceHost.kt:99`, `:95`, `:688`); they gain `override`.
- `applyAgentTheme` and `applyAgentMode` replace `host.getSurface(id)` followed by the surface's internal member (`FunctionRegistry.kt:222`-`:224`, `:246`-`:248`). The result has three values because the built-ins answer "surface not found" and "refused by policy" with different fixed texts. The interface has no `hostTheme`: `setTheme` reads it only to pass it on (`:224`), and `SurfaceHost`'s implementation passes its own policy and theme to the surface, which keeps the rule that these come from the dispatching host and never from the state's own (`SurfaceState.kt:217`-`:218`).
- `offerUrlHandOff` is `suspend` so that the runtime's implementation can read the user-activation element from the coroutine context, as `openUrl` does today (`:117`). `anysdui-validation` therefore needs no element that names `SurfaceState`, and gains no `kotlinx.coroutines` dependency: `suspend` is the language. Its result has three values because `openUrl` has two fixed-text failures on this path: no activation (`:117`-`:118`) and another link waiting (`:124`-`:125`).

`default()` stays a member of the companion and moves with the class. It is generic in `H : FunctionHost`; its handlers use only `FunctionHost`'s members.

**One behaviour difference.** `openUrl` checks for a user activation first today, before it looks at `url` or the `urlOpener`. In the decided design the activation is known only to the host, so the check moves to the `offerUrlHandOff` call, after the argument checks. For `openUrl` as `default()` registers it (`requiresUserActivation = true`, `RENDERER_ONLY`) no dispatched call can see this: an agent's call is refused before the handler runs (`SurfaceHost.kt:578`), and so is an action without a user gesture (`AgentFunctionCalls.kt:227`). Only code that invokes the handler directly, with no activation and a bad argument, gets the argument's error instead of the activation's. A separate "is there an activation" member would keep the order; it was not taken, because it would put one more public operation on `SurfaceHost` to preserve the order of two errors that no dispatched call sees.

Public signatures:

| Before | After | Does a host's source change? |
|---|---|---|
| `SduiFunctionHandler.invoke(args, host: SurfaceHost)` | `SduiFunctionHandler<H>.invoke(args, host: H)` | A handler written as a lambda does not change, and with `H = SurfaceHost` it still sees every member of `SurfaceHost`. |
| `RegisteredFunction(name, …, handler)` | `RegisteredFunction<H>(…)` | Not where the type is inferred (inside `register(…)` on a typed registry). A standalone `RegisteredFunction(…)` with no expected type names `<SurfaceHost>`. |
| `class FunctionRegistry` | `class FunctionRegistry<H>` | **Yes, where the type is named:** `FunctionRegistry<SurfaceHost>`. `FunctionRegistry()` with no expected type names the argument. |
| `FunctionRegistry.default(urlOpener)` | `FunctionRegistry.default<H>(urlOpener)`, still a companion member | **No import.** Passed to a parameter of type `FunctionRegistry<SurfaceHost>` (the `functionRegistry =` argument), nothing changes: fifteen sites in this repository (`SurfaceHost.kt:79`, `:124`, `App.kt:598`, `A2aSample.kt:103`, and eleven in tests of the runtime and of `anysdui-compose-basic`). With no expected type the caller writes `default<SurfaceHost>(…)`: seven sites in this repository, all in the runtime's tests (`.apply { register(…) }` at `SurfaceHostTest.kt:217`, `:1454`, `ActionFunctionActivationTest.kt:83`, where the expected type does not reach the receiver of `apply`; bare at `ActionDispatcherTest.kt:427`, `:445`, `CatalogFunctionCoverageTest.kt:40`, `:58`). A host that customises the default registry is in the second case. |
| `class SurfaceHost` | `class SurfaceHost : FunctionHost` | No host call changes. **Three operations become public on `SurfaceHost`**: `applyAgentTheme`, `applyAgentMode` and `offerUrlHandOff`. Today the first two are internal on `SurfaceState` (`SurfaceState.kt:223`, `:235`) and the third is an internal extension (`UrlHandOff.kt:33`). A host could then apply a theme under the agent's policy itself. It could raise the hand-off prompt only from a handler already running under a user-activated action, because the implementation reads the internal activation element; what is new there is that `destination` is whatever the caller passes, no longer forced through `urlHandOffHost`. Marking the three is an open point (§6.1). |
| `FunctionRegistry.registeredNames()` (internal) | public behind `@AnysduiInternalApi` | No (a runtime test reads it) |
| `interface Model3dCameraController` | unchanged, in another artifact | No. Its KDoc link to `SurfaceHost.registerModel3dController` (`Model3dCameraController.kt:6`) becomes plain text, as do the three links in the KDoc on `register` (`FunctionRegistry.kt:58`). |

What stays in the runtime: `UserActivation`, `UrlHandOff`, `SurfaceState.offerUrlHandOff` and `settleUrlHandOff`, and `SurfaceState.pendingUrlHandOff` (§4.3).

**Who benefits.** A registry with the standard functions can be built for a host that is not a `SurfaceHost`: anything that implements the six members. Nothing in `anysdui-validation` or `anysdui-agent` uses these types today.

### 4.3 URL hand-off

`urlHandOffHost` and its two private limits move to a new file in `anysdui-validation` (working name `UrlHandOffHost.kt`). The package is unchanged, so `Markdown.kt` keeps its import and no source changes anywhere; the function's JVM class changes from `UrlHandOffKt` to `UrlHandOffHostKt`.

The rest of `UrlHandOff.kt` stays in the runtime. Of it, only `SurfaceState.pendingUrlHandOff` is Compose state; `UserActivation` and `UrlHandOff` are not. They stay because no built-in needs them once `FunctionHost.offerUrlHandOff` exists, nothing settles a hand-off except the prompt (`SduiSurface.kt:216`, `:227`), and moving them would make `UrlHandOff` public for no caller. This is narrower than the answer as worded; §6.1 records it.

### 4.4 The theme model is split

`setTheme` and `setThemeMode` need `ThemeSpec`, `ThemeMode`, `ThemePolicy` and `decodeThemeSpec`, so the Compose-free part of `ThemeSpec.kt` (805 lines, 15 Compose imports) moves, as the modifier model did (RFC-0009 §5.7). The moved file imports `org.example.anysdui.protocol.SduiState` itself; today it reaches it through the runtime's type alias (`SduiState.kt:12`). Every public declaration of the file, classified:

| Declaration | Goes to |
|---|---|
| `ThemeMode` (`:31`), `ThemePolicy` (`:54`) | `anysdui-validation` |
| `ColorToken` (`:76`), `TypographyToken` (`:88`), `ShapeToken` (`:102`), `DimenToken` (`:114`), `ElevationToken` (`:122`), `StateLayers` (`:130`), `ComponentStyleSpec` (`:158`), `ComponentOverrideSpec` (`:169`) | `anysdui-validation` |
| `resolveStateLayerBackgroundOp` (`:181`): builds a JSON payload | `anysdui-validation` |
| `ThemeSpec` (`:224`) as data, with `hasStateOverrides` (`:241`) and `mergeWith` (`:385`) | `anysdui-validation` |
| `decodeThemeSpec` (`:458`), `decodeComponentOverrideSpec` (`:517`), `decodeComponentStyleSpec` (`:538`), `encodeThemeSpec` (`:560`), `encodeComponentOverrideSpec` (`:623`), `encodeComponentStyleSpec` (`:646`), and the private token codecs | `anysdui-validation` |
| `ThemeSpec.resolveColor` (`:249`), `resolveTypography` (`:273`), `resolveShape` (`:311`), `resolveDimen` (`:341`), `resolveElevation` (`:360`): they return Compose types | the runtime, as extensions in a file of their own (working name `ThemeSpecResolve.kt`), with the private `resolveFontFamily` (`:295`) |
| `LocalThemeSpec` (`:438`), `LocalThemeMode` (`:443`), the internal `@Composable ThemeMode.isDark` (`:447`) | the runtime |

The five extensions call the alias-walking resolvers that are private members of `ThemeSpec` today (`resolveColorToken` `:259`, `resolveTypographyToken` `:286`, `resolveShapeToken` `:327`, `resolveDimenToken` `:346`, `resolveElevationToken` `:365`). Those stay members and become public behind `@AnysduiInternalApi`.

| Before | After | Does a host's source change? |
|---|---|---|
| `theme.resolveColor(token, isDark)` and its four siblings, members | extensions declared in the runtime | A file in another package that calls them on a `ThemeSpec` imports each function it calls (or star-imports the package). **No file in this repository does** (amended (filed by the operator, 2026-10-18): `shared/.../playground/PlaygroundPreviewTheme.kt` now imports `resolveColor`, so this stopped being true): outside the runtime, every call of `resolveColor` and its siblings is on a generated renderer, through `ResourceResolver` (`ResourceResolver.kt:24`), which this RFC does not move. The proposed text (its §6 and D4 (b), merged at `74a76dd5`) counted three such files as callers of `ThemeSpec`; they are not. |
| every other declaration above | unchanged, in another artifact | No |

**Who benefits.** Two modules without a UI call the theme codec today and get it through `anysdui-runtime`: `anysdui-theme-import` and `server`. After the split the codec is in an artifact without Compose. Changing what those two depend on is not part of this RFC.

### 4.5 Catalog registration: a type parameter for the renderer

```kotlin
/** What a registration reads of a renderer: which catalogs it serves. */
interface CatalogIdentity {
    val catalogId: String
    val supportedCatalogIds: List<String>
}
data class CatalogRegistration<out R : CatalogIdentity>(val renderer: R, val validator: CatalogValidator)
```

`CatalogIdentity` and `CatalogRegistration` are in `anysdui-validation`; `CatalogRenderer` stays in the runtime and extends `CatalogIdentity` (its `catalogId` and `supportedCatalogIds`, `CatalogRenderer.kt:14`, `:19`, gain `override`). Nothing in `anysdui-validation` imports Compose, so Seam 8's prohibition is untouched. `R` is `out`, so a `List<CatalogRegistration<MyRenderer>>` is a `List<CatalogRegistration<CatalogRenderer>>` and a list of registrations of different renderers needs no annotation.

| Before | After | Does a host's source change? |
|---|---|---|
| `CatalogRegistration(renderer, validator)` | the same call; `R` is inferred | No |
| the type `CatalogRegistration` | `CatalogRegistration<CatalogRenderer>` | **Yes, where the type is named.** In this repository: `SurfaceHost.kt:81`, `:120`, `SduiSurface.kt:109`, `:287`, and three places in `shared` (`A2aSample.kt:61`, `:95`, `:116`). |
| `registration.renderer` | unchanged: it has the type `R` | No |
| The list extensions `toRenderer()` (`:97`), `toPair()` (`:111`) | stay in the runtime, same package and names, on `List<CatalogRegistration<CatalogRenderer>>` | No: a host that calls `registrations.toPair()` imports the function today, and the import still resolves. |
| The list extension `toValidator()` (`:104`); the companion's `toValidator(list)` and `checkPrecedence(renderer, validator)` | move with the class; `checkPrecedence` takes a `CatalogIdentity`, which is all it reads (`:79`-`:88`) | No |
| The companion's `toRenderer(list)`, `toPair(list)` | extensions on `CatalogRegistration.Companion`, declared in the runtime | One import per file that calls the companion form from another package; the call reads the same. No such call exists in this repository outside the runtime. |

### 4.6 What the files look like afterwards

| File | After |
|---|---|
| `ChecksEvaluator.kt` | in `anysdui-validation`, with `CheckScope` |
| `FunctionRegistry.kt` | in `anysdui-validation`, whole, with `FunctionHost` and its two result types |
| `Model3dCameraController.kt` | in `anysdui-validation` |
| `ThemeSpec.kt` | the model and its codec in `anysdui-validation`; `ThemeSpecResolve.kt` in the runtime |
| `UrlHandOff.kt` | in the runtime, less `urlHandOffHost`, which is in `UrlHandOffHost.kt` in `anysdui-validation` |
| `CatalogRegistration.kt` | in `anysdui-validation`, with `CatalogIdentity`; the runtime has a small file with the functions that return a renderer (working name `CatalogRegistrationRenderers.kt`) |

A file name exists in one of the two modules only (RFC-0009 §3.1), which is why the runtime-side files get new names.

---

## 5. Migration and order

Each pull request is a move or a signature change. None changes behaviour except PR 4, which carries the one difference §4.2 records. The test counts of the two modules, summed, stay the same except for the one test PR 4 adds, and the conformance tally is unchanged. KDoc links from a moved file to a declaration that stays in the runtime (`SurfaceHost`, `SurfaceState`, `RenderScope`, `CatalogRenderer` members) stop resolving and become plain text; the tables name some, and each pull request finds the rest by building the docs. Each pull request updates what names the API it moves: the **descriptive** sentence of `CONSTRAINTS.md` Seam 8 ("holds the catalog model, the validators and the expression evaluator") and the module diagram, so that they say what the module now holds; `docs/reference/protocol/index.md`, `docs/guides/index.md` and `docs/get-started/how-it-works.md` where they name a moved type; and `skills/integrating-anysdui/SKILL.md` if a shown call changes. **No pull request touches Seam 8's prohibition** ("must never import Compose, Ktor, …"). Tests of moved code are split or moved as RFC-0009 D3 (c) did.

| PR | Content | What it verifies |
|---|---|---|
| 1 | `urlHandOffHost` to `UrlHandOffHost.kt` in `anysdui-validation`; `UrlHandOffTest` moves | `anysdui-compose-basic` compiles with no import change |
| 2 | `CheckScope`; `ChecksEvaluator`, `CheckResult`, `CheckSeverity` move; `RenderScope : CheckScope`; internals behind the opt-in | No caller's source changes; the wall-clock test that reads `MAX_EMAIL_INPUT_LENGTH` is not edited |
| 3 | The theme model and its codec move; `ThemeSpecResolve.kt`; the five token resolvers behind the opt-in; `Model3dCameraController.kt` moves; the one smart cast §5.1 names | Every catalog module compiles on all six targets; the theme tests pass in whichever module they land |
| 4 | The registry's types become generic and move with `default()` and the built-ins; `FunctionHost` and its result types; `SurfaceHost : FunctionHost`; the seven `default<SurfaceHost>()` sites | The lambdas compile unchanged; every fixed-text failure of the built-ins is unchanged except the order §4.2 records, pinned by a test |
| 5 | `CatalogIdentity`; `CatalogRegistration<out R>` moves; the runtime file with `toRenderer` and `toPair`; the seven places that name the type | `registrations.toPair()` compiles unchanged in a host; a list of registrations of different renderer types needs no annotation |

PR 4 needs PR 1 and PR 3. PR 2 and PR 5 are independent of the others.

**For hosts, after all five.** `FunctionRegistry<SurfaceHost>` and `CatalogRegistration<CatalogRenderer>` where the types are named; `default<SurfaceHost>(…)` where the default registry is taken with no expected type; `RegisteredFunction<SurfaceHost>(…)` where one is built with no expected type; an import for each of `ThemeSpec`'s `resolve…` functions called from another package, and for the companion form of `toRenderer` or `toPair`. No new import for `FunctionRegistry.default`. In this repository the changes outside the runtime's own package are the three places in `shared` that name the `CatalogRegistration` type.

**For generated code.** Nothing: the processor emits none of the moved symbols (§2.2).

### 5.1 To confirm by a spike before PR 1

Stated as unknowns, not as facts; each is "confirm on all six targets":

- that the existing lambdas are accepted by the generic `fun interface` with a `suspend` member, and that `default<H>()` infers `H` from the `functionRegistry =` parameter at every site listed in §4.2;
- that the opt-in marker on the evaluator's, the registry's and `ThemeSpec`'s internals does not reach the catalog modules.

Settled by reading, and so not unknowns: `out` on a data class is legal (the standard library's `Pair` is one); only `SurfaceState.kt:223` and `:235` declare `applyAgentTheme` and `applyAgentMode`, so `SurfaceHost` has no name clash; no code outside `ChecksEvaluator.kt` null-checks and then reads `CheckResult.message` or `.code` (the two readers, `RenderScope.kt:513` and `:1072`, use `mapNotNull` and `?:`), so the cross-module smart-cast seam of RFC-0009 §14 does not arise for `CheckResult`.

It does arise once, in PR 3: `resolveShape` null-checks `resolved.all` and then reads it (`ThemeSpec.kt:314`), and after the split `ShapeToken` is declared in another module than the extension. The value is read into a local; no public API changes. The other null-checks on token properties in the file stay in the module of their types.

---

## 6. Decisions

Each decision lists its options, the recommendation as proposed, and what was decided. The options' full rationale as proposed is in the text merged at `74a76dd5`; Appendices A and B keep the two designs.

**D1 — How far to go.** *Reversible.*
- (a) The narrower proposal (Appendix A): the checks evaluator and the registry's types move, `urlHandOffHost` moves, the built-ins, the hand-off state and `CatalogRegistration` stay. *Recommended; not taken.*
- (b) **Decided.** D7 (b) as worded: everything moves that can. For `CatalogRegistration`, of the three ways Appendix B lists, **(ii) a type parameter** (round 2). Way (iii), moving it together with `CatalogRenderer`, was the only gated variant and was not chosen.
- (c) Leave all four in the runtime.

**D2 — `CheckScope`: host API or internal.** *Reversible · confirm at the tag gate.*
- (a) **Decided.** Public and unmarked, so a server or an agent can implement it. *Recommended.*
- (b) Marked `@AnysduiInternalApi`.

**D3 — Does `RenderScope` implement `CheckScope`.** *Reversible · confirm at the tag gate.*
- (a) No: an internal adapter and extension overloads; `RenderScope`'s public surface does not grow. *Recommended; not taken.*
- (b) **Decided.** Yes: simpler, and three members become public on a type every catalog author sees (§4.1).

**D4 — The function host.** *Reversible · confirm at the tag gate.*
- (a) **Decided, together with (b)'s interface.** A type parameter. *Recommended, if the registry was to move at all.*
- (b) An interface (`FunctionHost`). **Decided as well** (round 2, "both"): the registry's types are generic, and the built-ins move against `FunctionHost`. The RFC as proposed paired the type parameter with the built-ins staying and the interface with no type parameter; the combination is designed in §4.2.
- (c) The registry stays in the runtime.

**D5 — Names.** *Reversible · confirm at the tag gate (the type and member names are public API).* Not asked. The working names stand: `CheckScope`, `routesCheckToAgent`, `FunctionHost`, `AgentThemeResult`, `UrlHandOffResult`, `CatalogIdentity`, and the file names of §4.6.

**D6 — The theme split.** *Reversible.* Recommended: not now. **Decided: yes**, because the built-ins move (§4.4).

Every public signature this RFC changes is unreleased, so each change is `reversible · confirm at the tag gate` under the operator's rule for API that has never been in a release tag. Nothing decided here amends a prohibition in `CONSTRAINTS.md`.

### 6.1 Where this text departs from the answers as worded

Both are `reversible · confirm at the tag gate`. They are listed so that the operator sees them at the tag gate and does not have to find them.

- **The hand-off's state and settling stay in the runtime.** The design of D7 (b) as first sketched (Appendix B) moved `UrlHandOff` and the offer and settle logic. Here `UserActivation`, `UrlHandOff`, `offerUrlHandOff` and `settleUrlHandOff` on `SurfaceState` stay; the built-in reaches them through one member of `FunctionHost` (§4.3).
- **Three operations become public on `SurfaceHost`, not four, and `FunctionHost` has no `hostTheme`.** No built-in settles a hand-off, and `setTheme` only passes the host's theme on (§4.2).

One open point, not decided and not asked: whether `applyAgentTheme`, `applyAgentMode` and `offerUrlHandOff` are marked `@AnysduiInternalApi` on `FunctionHost`, so that a host does not call them by accident, at the cost of an opt-in for anyone who implements the interface. It is the operator's at the tag gate.

---

## 7. Out of scope

- The other free files RFC-0009 D6 left in the runtime. `Model3dCameraController.kt` is the one that moves, because a built-in needs it.
- Any change to what a check or a function does, except the order of two `openUrl` failures that §4.2 records.
- The agent SDK: it uses none of the four files.
- What `anysdui-theme-import` and `server` depend on (§4.4).

## 8. Alternatives considered

Alternatives to the proposal, as first written, are in the options of §6 and in the appendices. Alternatives weighed while designing the decided combination:

- **`default()` returns `FunctionRegistry<FunctionHost>` and `SurfaceHost` takes `FunctionRegistry<in SurfaceHost>`.** No caller would ever name a type argument. Not taken: a host that takes the default registry and then registers a handler of its own that uses a `SurfaceHost` member could not, because the registry's type would be fixed at `FunctionHost`; the type parameter the operator chose would buy nothing.
- **Keep the user activation as a coroutine context element in `anysdui-validation`.** `openUrl` would stay as written, with its check order. Not taken: the element names `SurfaceState`, so it would need a second form that does not, and the built-in would still need the surface behind it. A `suspend` member on `FunctionHost` needs neither.
- **A separate "is there a user activation" member on `FunctionHost`.** Keeps the order of `openUrl`'s failures exactly. Not taken: one more public operation on `SurfaceHost` for a difference no dispatched call can see (§4.2).
- **`CatalogRegistration` holding a `CatalogIdentity` with no type parameter** (Appendix B, way (i)). Construction and the named type would not change. Not chosen by the operator: `registration.renderer` would lose its type and need a cast to draw.
- **A new RFC for the decided design.** Would leave RFC-0010 as proposed. Not taken: RFC-0009 recorded its decisions in place, including the two that went against its recommendation; one document per subject.

## 9. What was built, where it differs

The sections above are the RFC as accepted. This section records what the five pull requests found afterwards.

- **§5.1's unknowns held.** The existing handler lambdas compile unchanged against the generic `fun interface`, and the host type is inferred at all fifteen `functionRegistry =` sites, on every target compiled.
- **§4.5: naming the type needs an import too.** A file outside the runtime's package that writes `List<CatalogRegistration<CatalogRenderer>>` imports `CatalogRenderer` if it did not before. In this repository that is one import in `shared`, beside the three type names §5 counts.
- **§4.5: `CatalogIdentity.supportedCatalogIds` has a default**, `listOf(catalogId)`, as `CatalogRenderer`'s has; the sketch shows none.
- **§4.1: `routesCheckToAgent(call, null)` means the scope's own catalog.** The signature does not say so; the fallback moved from the evaluator into `RenderScope`'s implementation.
- **§4.2: one more text changes for a directly invoked `openUrl`.** With no activation, a valid URL and no `urlOpener`, the failure is now "the host has no urlOpener" (the same exception type as before). It follows from the recorded order; a test pins it.
- **§5: the test counts grew by more than one.** New tests came with three pull requests, not only PR 4: four for `CheckScope`, five for `FunctionHost` and one in the runtime, four for `CatalogRegistration` without a renderer and one in the runtime. No existing test was edited except to name `default<SurfaceHost>()` at the seven sites §4.2 lists.
- **§4.4: no caller changed**, as the corrected text says; four Compose-free cases of the runtime's `ThemeSpecTest` moved with the model.

---

## Appendix A — The narrower proposal as first recommended (not taken)

This is §4 of the RFC as proposed (merged at `74a76dd5`), kept as the record of the recommendation the operator did not take. Section numbers inside this appendix and the next are those of the proposed text: "§4.n" is A.n here, "§5" is Appendix B and "§5.1" is B.1, "§6" is the theme model (now §4.4), "§7" the order (now §5), "§8" the decisions (now §6). Where an appendix says "§4.2" it means A.2, not the decided §4.2.

### A.1 Checks: `CheckScope`

A new interface in `anysdui-validation`, in the runtime's package:

```kotlin
interface CheckScope {
    /** Resolves a dynamic value (a literal, a `@path` binding, a function call) to its current value. */
    fun resolveValue(element: JsonElement?): JsonElement?
    /** Runs [block] and fails it when a call routed to the agent that it read has no answer. */
    fun requiringAgentAnswers(block: () -> Boolean): Boolean
    /** True when [text] is over the bound a surface shows; such a message is passed over. */
    fun refusesText(text: String): Boolean
    /** True when the check function [call] is implemented nowhere locally and is routed to the agent. */
    fun routesCheckToAgent(call: String, catalogId: String?): Boolean
}
```

`ChecksEvaluator.kt` moves with `CheckResult` and `CheckSeverity`. Its functions take `scope: CheckScope`. The two places that read `scope.state` (`:160`, and `:262`-`:263`) become calls on the interface. Its KDoc link to `RenderScope.evaluateChecks` (`:61`) does not resolve from `anysdui-validation` and becomes plain text. Nothing else in the file changes.

The runtime answers the four questions in `RenderScope`. Recommended (D3): `RenderScope` does **not** implement the interface and gains no public member. It holds one internal adapter per scope, which delegates to its own `resolveValue` and `requiringAgentAnswers`, to `state.refusesText`, and to `state.host?.routesToAgent(call, catalogId ?: state.catalogId) ?: false`. One per scope, not one per call: the adapter must share the scope's own record of unanswered agent calls, because a public call can be nested inside `requiringAgentAnswers`.

Public signatures:

| Before | After | Does a host's source change? |
|---|---|---|
| `ChecksEvaluator.evaluateRule(ruleElem, node, scope: RenderScope): CheckResult` | member: `evaluateRule(ruleElem, node, scope: CheckScope)`; runtime extension: `ChecksEvaluator.evaluateRule(ruleElem, node, scope: RenderScope)` | No call in this repository changes: every caller is in the runtime's package. A host that calls it from its own package imports the extension. |
| `ChecksEvaluator.evaluateCondition(condition, node, scope: RenderScope): Boolean` | the same pair | as above |
| `ChecksEvaluator.evaluateFunctionCall(call, args, node, scope: RenderScope): Boolean` | the same pair | as above |
| `CheckResult`, `CheckSeverity` | unchanged, in another artifact | No |
| `RenderScope.checkResults`, `evaluateChecks`, `isNodeError`, `nodeErrorMessage` | unchanged | No |

A member that takes a `CheckScope` and an extension that takes a `RenderScope` coexist because the member does not apply to a `RenderScope` argument. If the operator prefers that `RenderScope` implement `CheckScope` (D3), the member applies directly, the extensions are shadowed and are dropped, and `RenderScope` gains two public members it does not have today (`requiringAgentAnswers`, now internal, and `refusesText`, now on `SurfaceState`) plus `routesCheckToAgent`.

What the runtime still reads of the evaluator's internals goes behind `@AnysduiInternalApi`, as RFC-0009 §6 did: `FUNCTION_NAMES` (read by `routesToAgent`), and `MAX_EMAIL_INPUT_LENGTH`, `compileCount` and `resetPatternCacheForTests` (read by tests that stay in the runtime).

**Who benefits.** No module outside the runtime calls the evaluator today. The use this opens is prospective: a server or an agent that holds a component's `checks` and a data model could evaluate them with its own `CheckScope` (for example, to refuse a submitted form whose checks fail), without a UI. That is the same test RFC-0009 D6 applied to the eight free files, and the answer here is weaker than for the validators: a possible consumer, not an existing one.

### A.2 Functions: a type parameter for the host

The three types move to `anysdui-validation` and take the host as a type parameter:

```kotlin
fun interface SduiFunctionHandler<in H> {
    suspend fun invoke(args: JsonObject, host: H): JsonElement
}
data class RegisteredFunction<H>(name, callableFrom, returnType, requiresUserActivation, handler: SduiFunctionHandler<H>)
class FunctionRegistry<H> { fun register(function: RegisteredFunction<H>); fun get(name: String): RegisteredFunction<H>?; companion object }
```

`suspend` is the language; it needs no library, and `anysdui-validation` gains no coroutines dependency. The KDoc on `register` (`:58`) links `SurfaceState.updateTheme`, `SurfaceState.updateMode` and `SurfaceHost.themePolicy`; those links do not resolve from `anysdui-validation` and become plain text.

`FunctionRegistry.default(urlOpener)` and its seven built-ins stay in the runtime, in a file of their own (working name `DefaultFunctions.kt`), as an extension on the registry's companion: `fun FunctionRegistry.Companion.default(urlOpener: ((String) -> Unit)? = null): FunctionRegistry<SurfaceHost>`.

Public signatures:

| Before | After | Does a host's source change? |
|---|---|---|
| `SduiFunctionHandler.invoke(args, host: SurfaceHost)` | `SduiFunctionHandler<H>.invoke(args, host: H)` | A handler written as a lambda does not change. |
| `RegisteredFunction(name, …, handler)` | `RegisteredFunction<H>(…)` | Not where the type is inferred (inside `register(…)` on a typed registry). A standalone `RegisteredFunction(…)` with no expected type must name `<SurfaceHost>`. |
| `class FunctionRegistry` | `class FunctionRegistry<H>` | **Yes, where the type is named:** `FunctionRegistry` becomes `FunctionRegistry<SurfaceHost>` (a variable, a parameter, `SurfaceHost`'s own constructor parameter). `FunctionRegistry()` with no expected type must name the argument. |
| `FunctionRegistry.default(urlOpener)` (a member of the companion) | an extension on the companion, declared in the runtime | **Yes: one import per file** outside the runtime's package (`import org.example.anysdui.runtime.default`). The call itself reads the same. A file that star-imports the runtime's package needs none. In this repository: two files of `shared` and two test files of `anysdui-compose-basic`. The examples in `docs/guides/client/multiple-catalogs.md` (`:162`) and `docs/reference/protocol/data-binding.md` (`:44`) show the call without imports today and must start to mention this one. |
| `FunctionRegistry.registeredNames()` (internal) | public behind `@AnysduiInternalApi` | No (a runtime test reads it) |

Functions that change file change their JVM class (RFC-0009 §3.1): `default` leaves `FunctionRegistry.Companion`. No release exists, so no compiled consumer is affected.

**Who benefits.** Nothing in `anysdui-validation` or `anysdui-agent` uses these types, and no handler outside the built-ins exists in this repository. Moving them costs every host one import and, where it names the type, one type argument. What it buys is that a registry of functions can be built for a host that is not a `SurfaceHost`. If the operator judges that not worth the host changes, the registry stays in the runtime (D4, third option), and this section is dropped without affecting §4.1 or §4.3.

### A.3 URL hand-off: one function

`urlHandOffHost` and its two private limits move to a new file in `anysdui-validation` (working name `UrlHandOffHost.kt`). The package is unchanged, so `Markdown.kt` keeps its import and no source changes anywhere; the function's JVM class changes from `UrlHandOffKt` to `UrlHandOffHostKt`.

`UserActivation`, `UrlHandOff`, `offerUrlHandOff` and `settleUrlHandOff` stay in `UrlHandOff.kt` in the runtime: they are the state of a prompt a surface draws.

### A.4 Catalog registration: stays

`CatalogRegistration.kt` stays in `anysdui-runtime`. Its purpose is to keep a renderer and its validator together for a host that draws; a consumer that only validates builds a `CatalogValidator` or a `CompositeCatalogValidator` directly, as `anysdui-agent` does.

### A.5 What the four files look like afterwards

| File | After |
|---|---|
| `ChecksEvaluator.kt` | in `anysdui-validation`, with `CheckScope`; the runtime has a small file of `RenderScope` overloads (working name `RenderScopeChecks.kt`) |
| `FunctionRegistry.kt` | in `anysdui-validation`, the three generic types; the runtime has `DefaultFunctions.kt` with `default()` and the built-ins |
| `UrlHandOff.kt` | in the runtime, less `urlHandOffHost`, which is in `UrlHandOffHost.kt` in `anysdui-validation` |
| `CatalogRegistration.kt` | unchanged |

A file name exists in one of the two modules only (RFC-0009 §3.1), which is why the runtime-side files get new names.

---

## Appendix B — D7 (b) as first sketched (superseded by §4)

This is §5 of the RFC as proposed. It is where the three ways to move `CatalogRegistration` are set out; the operator chose (ii). Its `FunctionHost` sketch, with `hostTheme` and a settle member and without a type parameter, is superseded by §4.2.

The decision was that all four files move behind an interface. This section says what that takes, so that it can be chosen.

**Functions, whole.** For `default()` and its built-ins to move, the host interface must carry what they use:

```kotlin
interface FunctionHost {
    val themePolicy: ThemePolicy
    val maxThemeChars: Int
    val hostTheme: ThemeSpec?
    fun getModel3dController(componentId: String): Model3dCameraController?
    fun applyAgentTheme(surfaceId: String?, theme: ThemeSpec): Boolean?   // null: no such surface
    fun applyAgentMode(surfaceId: String?, mode: ThemeMode): Boolean?
    fun offerUrlHandOff(destination: String, open: () -> Unit): Boolean   // on the activated surface
    fun settleUrlHandOff(offer: UrlHandOff, confirmed: Boolean)
}
```

and `SduiFunctionHandler.invoke(args, host: FunctionHost)`. `SurfaceHost` implements it. With it must move:

- `Model3dCameraController.kt` (free; RFC-0009 D6 left it in the runtime);
- `ThemeMode`, `ThemePolicy`, `ThemeSpec` and `decodeThemeSpec`, that is, the split of `ThemeSpec.kt` that §6 describes;
- the user-activation element, in a form that does not name `SurfaceState`; and `kotlinx.coroutines` becomes a dependency of `anysdui-validation`, or `openUrl` reads the activation from the host instead of the coroutine context.

A host's handler that today calls a `SurfaceHost` member not on the interface (`getSurface`, the data model) would cast its `host`. None exists in this repository.

**Checks.** As §4.1; the interface is the same.

**URL hand-off, whole.** `UrlHandOff` and the offer and settle logic move behind the `offerUrlHandOff` and `settleUrlHandOff` members above; `SurfaceState.pendingUrlHandOff` stays as the state behind them.

**Catalog registration.** `CatalogRegistration` holds and returns `CatalogRenderer`, and `CatalogRenderer` has a `@Composable` member, so a file that names `CatalogRenderer` must see Compose. `CONSTRAINTS.md` Seam 8 says `anysdui-validation` "must **never** import Compose". There are three ways to move the class, and they differ in whether they touch that prohibition:

- **(i) A renderer type without `Render`.** An interface in `anysdui-validation` with `catalogId` and `supportedCatalogIds` (working name `CatalogIdentity`), which `CatalogRenderer` extends. The pair holds a `CatalogIdentity`. This is within Seam 8: nothing in `anysdui-validation` imports Compose. The cost: `registration.renderer` is no longer a `CatalogRenderer`, so `toRenderer` and `toPair` cannot return something `SduiSurface` draws without a cast, and they stay in the runtime. The class moves and half its functions do not. What happens to each form is the same for (i) and (ii) and is in §5.1.
- **(ii) A type parameter for the renderer.** `CatalogRegistration<R : CatalogIdentity>`, the device §4.2 uses for the function host. Also within Seam 8. `registration.renderer` keeps its type, and `toRenderer` and `toPair` stay in the runtime, the existing list extensions retyped to `List<CatalogRegistration<CatalogRenderer>>`. Hosts write `CatalogRegistration<CatalogRenderer>` where they name the type. It still needs `CatalogIdentity`, a new public interface with one purpose. Rejected as a recommendation for the same reason as (i): no consumer wants the pair without a renderer that draws; a consumer that only validates already builds a `CatalogValidator`.
- **(iii) Move the class together with `CatalogRenderer`.** Then `anysdui-validation` imports the Compose runtime annotations, every consumer of the validators gets Compose runtime back on its classpath, and that is what RFC-0009 removed. This is the only way that **amends Seam 8's prohibition**, and so the only part of this RFC that is **gated**.

Seam 8 also has a descriptive half ("holds the catalog model, the validators and the expression evaluator"). Any option that moves a file, the recommended one included, updates that sentence and the module diagram to say what the module now holds. That is keeping the description true, as RFC-0009's pull requests did, and is not an amendment of what the seam forbids.

### B.1 Public signatures under D7 (b) as worded

| Before | After | Does a host's source change? |
|---|---|---|
| `SduiFunctionHandler.invoke(args, host: SurfaceHost)` | `invoke(args, host: FunctionHost)` | A lambda that ignores `host` does not change. A handler that calls a `SurfaceHost` member not on the interface (`getSurface`, the data model) casts its `host`. None exists in this repository. |
| `FunctionRegistry`, `RegisteredFunction` | unchanged, in another artifact | No: no type argument. |
| `FunctionRegistry.default(urlOpener)` | unchanged: it stays a member of the companion and moves with the class | **No: no import.** This is the advantage of this option over §4.2. |
| `class SurfaceHost` | `class SurfaceHost : FunctionHost`, with public `applyAgentTheme(surfaceId, theme)`, `applyAgentMode(surfaceId, mode)`, `offerUrlHandOff(destination, open)` and `settleUrlHandOff(offer, confirmed)` | No host call changes, but **four operations become public on `SurfaceHost`** that are internal today (on `SurfaceState`: `SurfaceState.kt:223`, `:235`; `UrlHandOff.kt:33`, `:43`). A host could then apply an agent's theme or raise the hand-off prompt itself. The same growth of public surface counts against D3 (b). |
| `internal class UrlHandOff(host, open)`; `internal fun SurfaceState.settleUrlHandOff(offer: UrlHandOff, confirmed: Boolean)` | `UrlHandOff` public behind `@AnysduiInternalApi` in `anysdui-validation`; `FunctionHost.settleUrlHandOff(offer: UrlHandOff, confirmed: Boolean)` | No |
| `ThemeMode`, `ThemePolicy`, `ThemeSpec`, `decodeThemeSpec`, `Model3dCameraController` | unchanged types, in another artifact; `ThemeSpec`'s five `resolve…` members become extensions in the runtime (§6) | **Yes: one import** in every file of a catalog or a host in another package that calls `theme.resolveColor(…)` and its siblings. |
| `CatalogRegistration(renderer: CatalogRenderer, validator)` | (i) `CatalogRegistration(renderer: CatalogIdentity, validator)`, or (ii) `CatalogRegistration<R : CatalogIdentity>(renderer: R, validator)` | (i) construction does not change; reading `.renderer` as a `CatalogRenderer` needs a cast. (ii) the type argument where the type is named. |
| The list extensions `toRenderer()` (`:97`), `toPair()` (`:111`) | stay in the runtime, same package and names | No: a host that calls `registrations.toPair()` imports the function today, and the import still resolves. |
| The list extension `toValidator()` (`:104`); the companion's `toValidator(list)` and `checkPrecedence(renderer, validator)` | move with the class; `checkPrecedence` takes a `CatalogIdentity`, which is all it reads | No |
| The companion's `toRenderer(list)`, `toPair(list)` | extensions on `CatalogRegistration.Companion`, declared in the runtime | One import per file that calls the companion form from another package; the call reads the same. No such call exists in this repository outside the runtime. |
