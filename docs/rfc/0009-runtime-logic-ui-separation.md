# RFC-0009 — Separating the runtime's logic from its Compose UI

| | |
|---|---|
| **Status** | **Accepted.** The operator decided D1 to D7 on 2026-10-11 (§1.1; the record is on AGT-19). Two decisions differ from the recommendation: D3 (every mixed test file is split) and D7 (the four held files move behind an interface, under an RFC of their own: [RFC-0010](0010-host-interface-for-functions-and-checks.md), accepted). The RFC itself changes no code. What the pull requests found that differs from the text is in §14. |
| **Date** | 2026-10-11 |
| **Affects** | new module `anysdui-validation` · `anysdui-runtime` (files move out; one public model type changes) · `anysdui-agent` (its dependency) · `CONSTRAINTS.md` C7 · `.fediim/guards.json` · `tools/verify-publication.sh` |
| **Related** | [RFC-0008](0008-kotlin-agent-sdk.md) AD-8, §6.4, Q1 · [Publishing](../guides/release/publishing.md) · [Architecture](../get-started/how-it-works.md) |
| **Tracking issues** | AGT-19 (this RFC). Re-scopes AGT-15 and AGT-16 (§9). Follows AGT-18, which took the Ktor client out of the runtime. |
| **Tree read at** | `6d7080b7` (the head of AGT-18's pull request). Every file, line and count below is from that commit. |

---

## 1. Summary

An agent that adds `com.fediim:anysdui-agent` gets `anysdui-runtime` with it, and with the runtime Compose (RFC-0008 AD-8). The agent needs only the catalog model and the validators. This RFC says how those leave the runtime for a new published module, `anysdui-validation`, which has no Compose on its classpath, and how `anysdui-agent` then depends on that module alone.

Three findings shape the plan:

- **The move is smaller than first counted.** 31 files (8,176 lines) are enough, plus the modifier model. The scan on AGT-15 counted 35 because it followed names in comments; four of those files are not needed by the validators' code and are held in the runtime by `RenderScope`, `SurfaceHost` or `SurfaceState`.
- **There are seven seams, and only one changes a public type.** Five are a declaration that sits in the wrong file. One is a colour check that returns a Compose type where a yes or no is enough. Only the seventh changes a public type: `ColorSpec.Literal` holds a Compose `Color`.
- **Kotlin package names do not change**, so no `import` changes in any consumer. The same was done for `WebSocketTransport`.

The work is seven pull requests (§8). Five prepare the runtime in place, one creates the module and moves the files, and one switches the agent SDK over. The four files that `RenderScope`, `SurfaceHost`, `SurfaceState` and `CatalogRenderer` hold in the runtime get an RFC of their own (D7).

Tags are those of RFC-0008: **reversible**, **irreversible**, **gated**. No release tag exists, so public API changes are *reversible · confirm at the tag gate*.

### 1.1 Decisions at a glance

| ID | Decision | Recommendation | Tag | Decided 2026-10-11 |
|---|---|---|---|---|
| D1 | `ColorSpec.Literal` carries an ARGB `Int` instead of a Compose `Color` (§5.7) | accept | reversible · confirm at the tag gate; irreversible after the first tag | (a) accepted |
| D2 | How `internal` symbols cross the module boundary (§6) | an opt-in annotation | reversible · confirm at the tag gate | (a) the opt-in annotation |
| D3 | Where the tests live (§7) | a test moves only when it uses moved code alone; the conformance harness stays | reversible | **(c) split every mixed test file** |
| D4 | `anysdui-agent` depends on `anysdui-validation` and no longer on `anysdui-runtime` (§8, PR 6) | accept | reversible · confirm at the tag gate | (a) accepted |
| D5 | `CONSTRAINTS.md` C7 gains `anysdui-validation`; the guards of §10 | accept (the coordinate was accepted) | gated (publication) | accepted |
| D6 | What happens to AGT-16 and the eight files it would still move (§9) | close AGT-16 as not needed | reversible | (a) close AGT-16 |
| D7 | The four files held by `RenderScope`, `SurfaceHost`, `SurfaceState` or `CatalogRenderer` (§9) | leave them in the runtime | reversible | **(b) move them behind an interface; RFC of its own** |

Each is set out with its options in §11. Where the decision differs from the recommendation, §7, §8, §9 and §12 follow the decision.

---

## 2. The runtime today

`anysdui-runtime/src/commonMain` holds 63 Kotlin files, 16,698 lines. 19 of them import Compose (6,999 lines). The other 44 do not, but a file that imports no Compose can still need one that does.

The build applies the Compose plugins to the whole module and declares `compose.runtime` and `compose.foundation`, so every consumer of the published artifact resolves Compose, whatever it uses.

**How the numbers below were found.** A script strips comments from every file, lists each file's top-level declarations, and reports every use of a declaration from another file. Each reported use was then read in the code. The script matches names, not resolved symbols, so it can report a use that is not one (it did: a nested class named `ModifierOp` in `LenientRecovery.kt`, and the word `ThemeSpec` inside a string). It can also miss one: it sees top-level declarations only, and only those its pattern recognises. The compiler is the proof: PR 5 does not compile unless the list is complete.

---

## 3. The target

```
anysdui-protocol        (no Compose)
      ▲
anysdui-validation      (new; no Compose, no Ktor; api: anysdui-protocol, kotlinx-serialization-json)
      ▲            ▲
anysdui-runtime    anysdui-agent
(Compose; api: anysdui-validation)
```

- `anysdui-validation` has the six targets of `anysdui-protocol` and no Compose plugin. Its code keeps the packages it has today (`org.example.anysdui.runtime`, `.runtime.validation`, `.runtime.catalog`). (They later moved to `dev.fediim.anysdui.validation`, ending the split package.)
- `anysdui-runtime` declares `api(project(":anysdui-validation"))`. A consumer of the runtime sees the same types under the same names as today.
- The Android namespace of the new module is its own (`org.example.anysdui.validation`).

### 3.1 One package, two modules

One Kotlin package then spans two modules. That is already so for `anysdui-transport-ktor`. It works on every target the project builds; it would not under the Java module system, which the project does not use. It has three consequences the pull requests must respect:

- **A file name exists in one of the two modules only.** On the JVM and Android the top-level functions of `ModifierOps.kt` compile into a class `org.example.anysdui.runtime.ModifierOpsKt`. Two files of that name, one per module, would give two classes of that name on one classpath. So when a file is split, the part that stays gets a new file name.
- **A top-level function that changes file changes its JVM class.** Source does not change; the compiled signature does. The tree has no `@file:JvmName` and no ABI check. With the split of §5.7 the moved file keeps the name `ModifierOps.kt`, so every decoder keeps its class name (in another artifact), and three public functions change class: `parseHexColorOrNull` and the two `decodeFontWeight` overloads, which stay in the runtime in a file `ModifierOpsCompose.kt`. The declarations that §5.1, §5.2 and §5.4 relocate are `internal`. No release exists, so no compiled consumer is affected.
- **An extension declared outside its receiver's module needs an import** in code of another package (§5.7).

---

## 4. The move set

31 files, 8,176 lines, all in `anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/`:

| Group | Files |
|---|---|
| Validators (5) | `CatalogValidator.kt`, `CompositeCatalogValidator.kt`, `SduiValidator.kt`, `ComponentIntegrity.kt`, `JsonDepthGuard.kt` |
| `validation/` (12) | `BrushAndTextStyleValidation.kt`, `CatalogTokenSets.kt`, `ComponentPropertyValidation.kt`, `FunctionCallValidation.kt`, `LayoutModifierOpValidation.kt`, `ModifierOpValidation.kt`, `ThemeSpecComponentValidation.kt`, `ThemeSpecScaleValidation.kt`, `ThemeSpecValidation.kt`, `TokenReferenceValidation.kt`, `TreeValidation.kt`, `VisualModifierOpValidation.kt` |
| `catalog/` (6) | `BasicCatalogComponents.kt`, `BasicCatalogFunctions.kt`, `BasicCatalogTypes.kt`, `CatalogSchemaModel.kt`, `RcCatalog.kt`, `TypedBasicCatalog.kt` |
| Needed whole by the above (8) | `ExpressionEvaluator.kt`, `ExpressionFunctions.kt`, `ExpressionTemplateParser.kt`, `LocaleFormatters.kt`, `SafeRegex.kt`, `RegexCost.kt`, `SduiDiagnostics.kt`, `LenientRecovery.kt` |

With them go:

- the five `actual` files of `LocaleFormatters` (`androidMain`, `iosMain`, `jsMain`, `jvmMain`, `wasmJsMain`; 463 lines);
- the modifier model (`ModifierOps.kt`, less what §5.7 leaves in the runtime) and `ComponentNode.kt` (36 lines), which the model's decoders take as a parameter;
- the small files that §5.1 to §5.7 and §6 create: `ValidationLimits.kt`, `CallableFrom.kt`, `HexColor.kt`, `SduiDecodeException.kt` and the annotation's file.

So PR 5 moves 38 files of `commonMain` (31 that exist today, `ModifierOps.kt`, `ComponentNode.kt` and five new ones) and five `actual` files.

Outside the runtime's own package the move set imports `anysdui-protocol`, `kotlinx.serialization.json` and platform APIs (`java.text`, `java.util`, `java.math`, `android.icu`, `platform.Foundation`). It needs no other library.

`anysdui-agent` imports ten symbols of the runtime's packages (`CatalogValidator`, `CompositeCatalogValidator`, `ValidationMode`, `MAX_JSON_DEPTH`, `exceedsJsonDepth`, `strictGraphErrors`, `strictMessageErrors`, `validateThemeSpec`, `catalog.RcCatalog`, `catalog.RcCatalogException`). All ten are declared in the move set.

---

## 5. The seams

A seam is a place where a file of the move set uses a file that stays. There are seven; the seventh has three parts. Each has: what the code does today, the cut, the effect on public API, and how the PR shows nothing changed.

### 5.1 The usable weight

- **Today.** `internal fun isUsableWeight(weight: Float)` is at `RenderScope.kt:1946`: one line, `weight.isFinite() && weight > 0f`. `validation/TreeValidation.kt` and `validation/LayoutModifierOpValidation.kt` call it so that validation and rendering refuse the same weights.
- **Cut.** The function moves to a new Compose-free file of the same package, `ValidationLimits.kt`. `RenderScope.kt` keeps calling it.
- **Public API.** None until PR 4. From then it is public and opt-in only (§6, D2), because the runtime calls it across the module boundary.
- **Verification.** The runtime's tests; no test changes.

### 5.2 The cycle echo limit

- **Today.** `internal const val MAX_ECHOED_CYCLE_IDS = 8` is at `RenderScope.kt:140`. `ComponentIntegrity.kt` uses it to bound a cycle diagnostic.
- **Cut.** The constant moves to `ValidationLimits.kt`.
- **Public API.** None until PR 4. From then it is public and opt-in only (§6, D2), because the runtime calls it across the module boundary.
- **Verification.** The runtime's tests.

### 5.3 The nesting depth

- **Today.** `SurfaceHost.MAX_NESTING_DEPTH` (public, `SurfaceHost.kt:739`, value 50) is read by `ComponentIntegrity.kt:278` and `:296`.
- **Cut.** `ValidationLimits.kt` gets `const val MAX_COMPONENT_NESTING_DEPTH = 50`. `SurfaceHost.MAX_NESTING_DEPTH` stays, set to that constant. `ComponentIntegrity.kt` reads the new one.
- **Public API.** One public constant added. Nothing removed or changed.
- **Verification.** The runtime's tests; a one-line test that the two constants are equal is not needed, since one is defined as the other.

### 5.4 The check bound

- **Today.** `internal fun checkBoundOrNull(primitive, whole)` is at `ChecksEvaluator.kt:421`: a pure function over a JSON primitive and a private regular expression. `validation/ComponentPropertyValidation.kt` calls it so that ingress and evaluation read a bound the same way. Nothing else in `ChecksEvaluator.kt` is used by the move set; the rest of the file takes a `RenderScope`.
- **Cut.** The function and its regular expression move to `ValidationLimits.kt`. `ChecksEvaluator.kt` stays in the runtime and calls it.
- **Public API.** None until PR 4. From then it is public and opt-in only (§6, D2), because the runtime calls it across the module boundary.
- **Verification.** The runtime's tests.

### 5.5 `CallableFrom`

- **Today.** The public enum `CallableFrom` is declared at `FunctionRegistry.kt:13`. `validation/FunctionCallValidation.kt` uses it. Nothing else in `FunctionRegistry.kt` is used by the move set; the file's public interface is `invoke(args, host: SurfaceHost)`.
- **Cut.** The enum moves to its own file, `CallableFrom.kt`, same package.
- **Public API.** None: same name, same package.
- **Verification.** The runtime's tests.

### 5.6 The hex colour check

- **Today.** `fun parseHexColorOrNull(hex: String): Color?` (`ModifierOps.kt:343`) returns a Compose `Color`. The validators call it four times (`ThemeSpecValidation.kt:176`, `:204`, `:213`; `TokenReferenceValidation.kt:53`), each time only to compare the result with null.
- **Cut.** A new Compose-free file `HexColor.kt` gets `parseHexArgbOrNull(hex: String): Int?` with the parsing that is in `parseHexColorOrNull` today. `parseHexColorOrNull` stays in the runtime with its signature and wraps the result in a `Color`. The four call sites call the new function.
- **Public API.** `parseHexColorOrNull` is unchanged. `parseHexArgbOrNull` is `internal` until PR 4, then public and opt-in only (§6, D2). `parseHexColorOrNull` is used by `anysdui-theme-import` and `shared`; they are not touched.
- **Verification.** The runtime's tests, which already cover malformed values through both the validators and the decoder.

### 5.7 The modifier model

- **Today.** `validation/ModifierOpValidation.kt:95` decodes each op with `decodeModifierOps` after validating it, so that the validator never accepts what the decoder cannot read. The decoder and its model (`ModifierOp`, `ColorSpec`, `ShapeSpec`, `BrushSpec`, `DimenSpec`, `BorderSpec`, `ElevationSpec`, `TextStyleSpec`) are in `ModifierOps.kt` (840 lines). That file uses two Compose types:
    - `Color`, in `ColorSpec.Literal(val color: Color)`. In main code the class is constructed once (`ModifierOps.kt:525`) and its `color` is read once (`RenderScope.kt:1884`). No module outside the runtime uses it.
    - `FontWeight`, as the return type of the two `decodeFontWeight` functions. The model itself holds the weight as an `Int` (`TextStyleSpec.fontWeight`).
    - Besides Compose, the file throws `SduiDecodeException` at 36 places. That public `open class` is declared at `RenderScope.kt:1929`. `ThemeSpec.kt` and the code `anysdui-processor` generates (by qualified name) use it too.
    - Eight public overloads take a `ComponentNode` (`ModifierOps.kt:384`, `:694`, `:719`, `:765`, `:809`, `:817`, `:825`, `:833`). Generated renderers import their names.
- **Cut.**
    0. `SduiDecodeException` moves to a Compose-free file of its own, `SduiDecodeException.kt`, same package and name (this part is done in PR 1).
    1. `ColorSpec.Literal` becomes `data class Literal(val argb: Int)`.
    2. The runtime gets `val ColorSpec.Literal.color: Color` as an extension in the same package, and keeps `decodeFontWeight` and `parseHexColorOrNull`, in a file of their own.
    3. `decodeColorSpec` multiplies the alpha on the integer. Today it does so through `Color.copy(alpha = parsed.alpha * alpha)` (`ModifierOps.kt:524`), and the `alpha` it reads from JSON is any number (`:512`). Compose 1.12.0, the pinned version, builds an sRGB colour from floats as `(x.fastCoerceIn(0f, 1f) * 255f + 0.5f).toInt()` per channel (`ui-graphics`, `Color.kt`, `fun Color(red, green, blue, alpha, colorSpace)`): it clamps and never throws. The integer form is therefore `a' = ((a / 255f * alpha).coerceIn(0f, 1f) * 255f + 0.5f).toInt()`, with red, green and blue unchanged; what a NaN factor gives is fixed by the parity test below, not by this text. Because Compose does not throw here, the decoder parity check gives the same verdict before and after.
    4. The rest of `ModifierOps.kt` is then Compose-free and moves under its own file name, together with `ComponentNode.kt`, so seven of the eight overloads keep their file; the eighth, `decodeFontWeight(node, prop)`, stays with its sibling. `ComponentNode.kt:34` uses the alias `SduiState`, declared in `SduiState.kt`, which imports Compose and stays; the moved file imports `org.example.anysdui.protocol.SduiState`, the type the alias stands for.
- **Public API.** One change. `ColorSpec.Literal(color: Color)` becomes `ColorSpec.Literal(argb: Int)`. Code that reads `literal.color` from the runtime's package compiles unchanged; code in another package adds an import of the extension. Code that constructs a `Literal` from a `Color` passes `color.toArgb()`. The change is binary-incompatible; no release exists. Three functions change JVM class (§3.1). `SduiDecodeException` and the eight overloads keep their qualified names, so generated code compiles unchanged. This is decision **D1**.
- **Verification.** A parity test in the runtime's `commonTest`, so that it runs on every target the tests run on (a `Float` is a double on JS); the runtime has Compose: for every 8-bit alpha and a grid of factors (negative, above 1, infinite and NaN included) the integer rule gives the ARGB value that `Color.copy` gives. It guards the rule against a later Compose version too. `ModifierOpsTest`, `ModifierDecoderTest` and `StateMachineryTest` updated only where they construct or read a `Literal`. The conformance tally unchanged.

### 5.8 What the issue listed and is not a seam

| Listed on AGT-19 | Finding |
|---|---|
| The theme model (`ThemeSpec`, `ThemeMode`, `ThemePolicy`, `decodeThemeSpec`) | The theme validators work on JSON and use no theme type. `validateThemeSpec` is declared in `CatalogValidator.kt`, which moves. The theme types are used by `FunctionRegistry.kt`, which stays. |
| `ChecksEvaluator` / `RenderScope` | Only `checkBoundOrNull` is needed (§5.4). The file stays. |
| `FunctionRegistry` / `SurfaceHost` | Only `CallableFrom` is needed (§5.5). The file stays. |
| `ComponentNode` / `SduiState` | `SduiState` is a typealias of the type in `anysdui-protocol`. One import (§5.7). |
| `UrlHandOff` / `SurfaceState` | Not used by the move set. The file stays. |
| `A2uiError` | Declared in `anysdui-protocol`. |

---

## 6. Internal symbols across the boundary

After the move, the runtime can no longer see what is `internal` in the moved files. The script finds 48 such symbols used outside the move set:

- ten are used by the `actual` files of `LocaleFormatters`, which move with it; seven of them by nothing else, so they stay `internal`;
- eight are used by the runtime's main code (among them `ExpressionEvaluator`, `ExpressionFunctions`, `SafeRegex`, `ComponentIntegrity`, `echoedId`);
- thirty are used by the runtime's tests only.

To these come the four declarations that §5 relocates and that the runtime keeps calling: `isUsableWeight` (`RenderScope.kt:1296`, `:1470`), `MAX_ECHOED_CYCLE_IDS` (`RenderScope.kt:934-935`), `checkBoundOrNull` (`ChecksEvaluator.kt:389`) and `parseHexArgbOrNull` (called by `parseHexColorOrNull`). The scan does not count them, because they are not in the move set today.

So about 45 declarations need to be visible to `anysdui-runtime` and must not become API a host is invited to call. AGT-18 met the same need for four symbols (`SentMessageLog`, `diagnosticText`, `MAX_DIAGNOSTIC_ERROR_CHARS`, `SduiDiagnostics.reportOnce`) and made them public with a KDoc note, as a stopgap.

| Option | What it is | Verdict |
|---|---|---|
| **A. Opt-in annotation** | The declarations become public and carry `@AnysduiInternalApi`, an annotation marked `@RequiresOptIn(level = ERROR)`. A caller that has not opted in does not compile. `anysdui-runtime` opts in for the whole module in its build file. | **Recommended.** It is how kotlinx libraries do it, it needs no compiler flag outside the documented ones, and the compiler enforces it for every consumer. |
| B. Plain public | As AGT-18 did, with a KDoc note. | Rejected for 45 symbols: nothing stops a host from depending on the expression evaluator's internals, and every one would be confirmed as API at the tag gate. |
| C. Compiler friend paths | `anysdui-runtime` is declared a friend of `anysdui-validation` and keeps seeing `internal`. | Rejected: an unsupported compiler option, not designed for published multiplatform artifacts. |

With A, the annotation is declared in the move set, in the runtime's package. Runtime tests that stay (§7) opt in the same way. Whether the four stopgap symbols of AGT-18 also take the annotation is part of **D2**; the recommendation is yes for those that only `anysdui-transport-ktor` uses, since that module can opt in too.

The trade-off of A: an opted-in declaration is still in the published binary, and a host can opt in. The annotation's message says the API can change without notice.

---

## 7. Tests

The runtime has 45 test files in `commonTest` and 45 in `jvmTest`. By the script:

| | use moved code only | use both sides | use staying code only | neither |
|---|---|---|---|---|
| `commonTest` | 5 | 23 | 17 | 0 |
| `jvmTest` | 10 | 14 | 9 | 12 |

- **A test file moves when it uses moved code only**: 12 files at least (5 and 7; the count is a lower bound, since the script counts a shared helper as "staying"). Three of the ten `jvmTest` files are part of the conformance harness (`CatalogAdapter.kt`, `ExpressionAdapter.kt`, `SelectCatalogAdapterTest.kt`) and stay with it.
- **A test file that uses both sides is split** (decision D3 (c); 37 files: 23 in `commonTest`, 14 in `jvmTest`). The test cases that use moved code only go into a new file, which then moves; the cases that drive a validator through `SurfaceHost` or `RenderScope` stay in the runtime and reach moved internals through the opt-in of §6. A case is not rewritten to make it movable: what a test checks does not change, and the sum of the test counts stays the same.
- **The upstream conformance harness stays in `anysdui-runtime/src/jvmTest/…/conformance/`** and runs there as one suite. Its tally is the measure that nothing changed, so it must be the same number before and after every PR of §8. Two of the 37 mixed files are harness adapters (`MessageScenarioAdapter.kt`, `OtherAdapters.kt`). They are split like the others: the adapters that use moved code only go into a file of their own, which stays in the harness directory.
- Two of the 37 are wall-clock tests (`SafeRegexBudgetTimingTest` in `commonTest`, `ComponentIntegrityTimingTest` in `jvmTest`). They are split too. Splitting moves a case to another file; its body, its threshold and its timing stay as they are. The third, `SafeRegexTimingTest`, moves whole if it uses moved code only.

This is decision **D3**.

---

## 8. The pull requests

One seam, or one kind of seam, per pull request. PRs 1 to 4b change the runtime in place and can each be reviewed as "no behaviour change". PR 5 is then only a move.

| PR | What | Files it touches | Public API | Depends on |
|---|---|---|---|---|
| 1 | Relocations: §5.1 to §5.5 and `SduiDecodeException` (§5.7, step 0) | `RenderScope.kt`, `SurfaceHost.kt`, `ChecksEvaluator.kt`, `FunctionRegistry.kt`, `ComponentIntegrity.kt`; new `ValidationLimits.kt`, `CallableFrom.kt`, `SduiDecodeException.kt` | one constant added | — |
| 2 | The hex colour check: §5.6 | `ModifierOps.kt`, `validation/ThemeSpecValidation.kt`, `validation/TokenReferenceValidation.kt`; new `HexColor.kt` | none | — |
| 3 | The modifier model: §5.7 | `ModifierOps.kt` (split; new `ModifierOpsCompose.kt`), `RenderScope.kt`, `ComponentNode.kt`, three test files and the new parity test | `ColorSpec.Literal` (D1) | 1, 2 |
| 4 | The internal-API annotation: §6 | the annotation; the ~45 declarations; the runtime's and the transport's build files; `contract/publishing-smoke` | the marked declarations become public, opt-in only (D2) | 3 |
| 4b | Split the mixed test files: §7 | the 37 test files of `anysdui-runtime/src/commonTest` and `src/jvmTest` that use both sides; new test files beside them | none | 3 |
| 5 | **Re-scoped.** Create `anysdui-validation`; move §4 and the tests of §7; `anysdui-runtime` gets `api(project(":anysdui-validation"))` | `anysdui-validation/**` (new, by rename), `anysdui-runtime/**`, `settings.gradle.kts`, `CONSTRAINTS.md` C7 and C1 list, `.fediim/guards.json`, `verify-publication.sh`, `contract/publishing-smoke`, the CI test lists, `docs/guides/release/publishing.md`, `docs/get-started/how-it-works.md`, `README.md` | none in source; one new published module (D5) | 4, 4b |
| 6 | `anysdui-agent` depends on `anysdui-validation`, not `anysdui-runtime` | `anysdui-agent/build.gradle.kts`, the agent's guard entry, `verify-publication.sh` (the agent's publications list no Compose), `CONSTRAINTS.md` Seams, `docs/get-started/how-it-works.md`, RFC-0008 (AD-8 and Q1 resolved, §5.1, §6), `docs/agent-sdk/` | the agent's published dependencies (D4) | 5 |

**Parallel.** PR 1 and PR 2 share no file and can run at the same time under the parallel-dispatch rule. PR 3 shares `RenderScope.kt` with PR 1 and `ModifierOps.kt` with PR 2, so it follows both. PR 4 touches main code and build files, PR 4b test files only, so they can run at the same time. PR 5 touches most of the move set and runs alone; it should merge quickly once green, because it renames files of the most-edited module.

**What each PR verifies.**

- PR 4b: the runtime's test count and the conformance tally are the same before and after; no test body changes, shown by a diff that only moves cases between files.
- PRs 1 to 4: `:anysdui-runtime:jvmTest` with the same test count and the same conformance tally as on `main`; the JS and Wasm test compiles; the iOS compile; `assembleDebug`. PR 3 adds the alpha test of §5.7. PR 4 adds a compile check that a module without the opt-in cannot call a marked declaration (one negative case in the publishing smoke build is enough).
- PR 5: the tests of both modules, with the sum of their test counts equal to the runtime's count before; the conformance tally unchanged; `git diff --stat -M` showing the moved files as renames; no `import` changed in any file outside the two modules; `verify-publication.sh` with the new module in its expected set and its publications listing no Compose and no Ktor group; the guards' own tests.
- PR 6: `:anysdui-agent:jvmTest` unchanged; the agent's `jvmRuntimeClasspath` holds no Compose artifact; `verify-publication.sh` fails when the runtime dependency is put back (shown once on the PR).
- Never an all-variant Gradle task.

---

## 9. What stays in the runtime

**AGT-15** becomes PR 5: the module and the move, with the seams already cut. Its tasks about seams and about the internal mechanism are done by PRs 1 to 4, which need new issues. Seven are listed: five for PRs 1 to 4b, one for PR 6 and one for the RFC of D7. They are filed on acceptance:

| New issue | Content | Priority |
|---|---|---|
| AGT-20 | PR 1, the relocations | P2 |
| AGT-21 | PR 2, the hex colour check | P2 |
| AGT-22 | PR 3, the modifier model (needs D1) | P2 |
| AGT-23 | PR 4, the internal-API annotation (needs D2) | P2 |
| AGT-24 | PR 4b, the split of the mixed test files (D3) | P2 |
| AGT-25 | PR 6, the agent SDK's dependency (D4) | P2 |
| AGT-26 | An RFC for an interface over `SurfaceHost` and `RenderScope`, so that the four held files can move (D7) | P3 |

AGT-15's sentence "Blocks AGT-03 and AGT-02" is out of date: both are merged, built against the runtime.

**AGT-16** asked for the remaining Compose-free logic. After PR 5, thirteen Compose-free files are still in the runtime:

| Files | Lines | Why they are there |
|---|---|---|
| `ChecksEvaluator.kt`, `FunctionRegistry.kt`, `UrlHandOff.kt`, `CatalogRegistration.kt` | 901 | **Held.** They take or return `RenderScope`, `SurfaceHost`, `SurfaceState` or `CatalogRenderer`, which hold Compose state. Moving them means putting an interface over those types, which changes the public function API (`invoke(args, host: SurfaceHost)`). The operator's scope on AGT-01 named the function registry and the checks evaluator. Decision **D7** (b): they move, behind an interface, under an RFC of their own ([RFC-0010](0010-host-interface-for-functions-and-checks.md), accepted; AGT-26). |
| `ActionInterceptor.kt`, `ChildRenderState.kt`, `IndexScopeCheck.kt`, `Model3dCameraController.kt`, `ModelSourceGuard.kt`, `ModelSourcePolicy.kt`, `SduiTransport.kt`, `getCurrentIsoTimestamp.kt` (with five `actual` files) | 586 | **Free.** They use no Compose-importing file and could move as they are. Decision **D6** (a): they stay. |
| `ComponentNode.kt` | 36 | Moves in PR 3/5 with the modifier model. |

Moving the eight free files would not take Compose off any consumer's classpath: the agent SDK does not use them, and `anysdui-transport-ktor`, which uses `SduiTransport`, also uses `diagnosticText` from `SurfaceHost.kt`. It would put a transport interface and a 3D model policy into a module named "validation". The operator decided to close AGT-16 (decision **D6** (a)); the agent closes it with a pointer to this RFC when the RFC's pull request merges.

---

## 10. Constraints, guards and publication

All of this is done in PR 5 unless noted.

- **C7** gains `anysdui-validation` in the list of published libraries. The operator accepted the coordinate `com.fediim:anysdui-validation` on AGT-01. C7's `api` rule applies: the runtime's public signatures use the moved types, so it declares the new module as `api`, and the publication check requires it at compile scope in the runtime's POM.
- **Seams item 7** of `CONSTRAINTS.md` says the agent SDK reaches `anysdui-runtime` only through its validation and catalog types. PR 6 rewords it: the SDK depends on `anysdui-validation` and not on the runtime. A new seam says what `anysdui-validation` is. The architecture diagram in `docs/get-started/how-it-works.md` and RFC-0008 §6 change with them.
- **C1's list** of modules that declare `js { browser() }` gains the module.
- **Guards** (`.fediim/guards.json`):
    - `anysdui-validation/` imports no Compose, no `io.ktor`, and nothing of `org.example.anysdui.(compose|server|agent|a2a)`;
    - the entry that forbids `java.time` under `anysdui-runtime/src/androidMain/` is repeated for `anysdui-validation/src/androidMain/`, where the Android `LocaleFormatters` now is;
    - in PR 6 the agent's entry loses its long allow-list of runtime symbols: the module cannot import what is not on its classpath, and the list is replaced by the dependency itself.
- **`verify-publication.sh`**: the module joins the expected set (13); the check that a publication lists no `io.ktor` group, added in AGT-18, is applied to the new module together with a no-Compose check, over the root and every target publication.
- **`contract/publishing-smoke`** resolves the new coordinate.
- **CI and local test lists** gain `:anysdui-validation:jvmTest` and its two web test compiles.

---

## 11. Decisions for the operator

The operator decided all seven on 2026-10-11: D1 (a), D2 (a), D3 (c), D4 (a), D5 accepted, D6 (a), D7 (b). The options and the recommendations are kept as they were proposed.

**D1 — `ColorSpec.Literal` carries an ARGB `Int`.** *reversible · confirm at the tag gate; irreversible after the first tag.*

- (a) **Recommended.** As §5.7. One public type changes; the runtime keeps `literal.color` as an extension. The validators in `anysdui-validation` run the same decoder parity check as the renderer.
- (b) Keep `Color`; the modifier model stays in the runtime; the validator gets the decoder check injected by the runtime. No public change, but validation on the agent side would then skip the check, so an agent could accept output the renderer refuses.
- (c) Let `anysdui-validation` depend on Compose's `ui-graphics` alone. No public change, but the module is not Compose-free, which is the reason for it.

**D2 — The mechanism for internal symbols.** *reversible · confirm at the tag gate* (the marked declarations become part of the published binary). Options A, B and C of §6. Recommended: A, the opt-in annotation, also for the stopgap symbols of AGT-18 that only `anysdui-transport-ktor` uses.

**D3 — The tests' home.** *reversible.* Decided: **(c)**.

- (a) **Recommended.** As §7: a test moves when it uses moved code only; mixed tests and the conformance harness stay in the runtime.
- (b) All tests stay in the runtime. Simplest, but `anysdui-validation` would publish with no test of its own, and its CI job would test nothing.
- (c) Split every mixed test file. Most tests in the right module, at the cost of editing 37 test files with no change in what is tested.

**D4 — `anysdui-agent` depends on `anysdui-validation` instead of `anysdui-runtime`.** *reversible · confirm at the tag gate.*

- (a) **Recommended.** PR 6. An agent's classpath then holds no Compose, which is the purpose of the whole RFC and resolves RFC-0008 Q1. An agent that used a runtime type it got through the SDK adds the runtime itself.
- (b) Keep the runtime dependency. Then PRs 1 to 5 bring an agent nothing.

**D5 — C7 and the guards.** *gated (publication).* As §10: C7, Seams item 7, the architecture diagram, RFC-0008 §6 and the guard entries. The coordinate is accepted; the recommendation is to confirm the wording of C7 on PR 5 and of the seam on PR 6.

**D6.** *reversible.*

- (a) **Recommended.** Close it. The eight free files stay in the runtime (§9): moving them helps no consumer and makes the module's name wrong. This narrows the scope the operator set on AGT-01 ("all Compose-free logic"), which is why it is a decision.
- (b) Move the eight files in a further pull request and keep the name `anysdui-validation`.
- (c) Move them and rename the module (for instance `anysdui-core`) in PR 5, before anything is published under the first name. This reopens the accepted coordinate.

**D7 — The four held files** (decided: **(b)**) (`ChecksEvaluator.kt`, `FunctionRegistry.kt`, `UrlHandOff.kt`, `CatalogRegistration.kt`). *reversible.* The scope set on AGT-01 named the function registry and the checks evaluator.

- (a) **Recommended.** Leave them in the runtime. The validators and the agent SDK need two declarations from them (§5.4, §5.5), and those move.
- (b) **Decided.** Put an interface over `SurfaceHost` and `RenderScope` in `anysdui-validation` and move the files. This changes the public function API (`invoke(args, host: SurfaceHost)`) for every host that registers a function, and needs an RFC of its own (AGT-26). It does not hold up PRs 1 to 6.

---

## 12. Out of scope

- The interface over `SurfaceHost` and `RenderScope` and the move of the four held files (§9): decided (D7), and designed in an RFC of its own.
- The eight free files of §9 (D6).
- Rewriting a test case so that it can move (§7).
- Any change in behaviour, in a diagnostic's text, or in what a validator accepts.
- Taking Compose out of `anysdui-transport-ktor`.
- Publishing `anysdui-agent-a2a` (RFC-0008 AD-11, still open).

---

## 13. Alternatives considered

- **Move all 35 files of the first scan in one pull request.** Rejected: four of them cannot move without an interface over `SurfaceHost` or `RenderScope`, and one pull request that both redesigns the function API and renames a third of the module cannot be reviewed as "no behaviour change".
- **Keep one module and publish a second, Compose-free artifact from it** (a source set without the Compose plugin). Rejected: the artifact would need its own source sets on every target, without the Compose dependency, which is a module in all but name; and the publication check, the guards and C7 are all written per module.
- **Leave Compose on the agent's classpath** (RFC-0008 AD-8 as it stands). It works, and it is the fallback if this RFC is not accepted. It leaves Compose's runtime and foundation artifacts on every agent's classpath, and a Compose version to keep compatible with a host that has no UI.

---

## 14. What was built, where it differs

The sections above are the RFC as accepted. This section records what the work found afterwards.

- **A seam §5 does not list: smart casts.** Kotlin smart-casts a nullable `val` property after a null check only inside the module that declares it. `RenderScope.kt` did so in fifteen places on properties of the modifier model (`ModifierOp.Padding.all`, `ModifierOp.Size.width` and `.height`, `ShapeSpec.RoundedCorner.all`, the gradients' `stops`, `TextStyleSpec.base`). Each now reads the property into a local value first. No public API changes.
- **The method of §2 was replaced by a compile.** A scripted split on a scratch worktree creates the module, moves the move set and compiles the runtime against it. On `main` after PR 3 it moved 37 files of `commonMain` and 5 `actual` files (the 38 of §4 counted the annotation's file, which does not exist yet), and the new module compiled for the JVM with no change.
- **The internal declarations of §6, measured.** The runtime's main code needs sixteen opened, not "about 45"; the list is on AGT-23. Opening a declaration can force opening the types in its signature, which the compiler reports. What the runtime's tests need depends on which tests stay, so it is measured after PR 4b.
- **Order: PR 4b before PR 4.** §8 let them run at the same time. PR 4 needs to know which tests stay in the runtime, so PR 4b runs first.
- **Line references and the test baseline.** `main` gained runtime changes from other work after the commit this RFC was read at, so some line numbers in §5 are those of that commit only, and "the same test count as on `main`" in §8 means the count at each pull request's merge base. Each pull request measures against its own merge base.
- **PR 5 as built.** 43 main files moved: 38 of `commonMain` (the 31 of §4, `ModifierOps.kt`, `ComponentNode.kt`, and `ValidationLimits.kt`, `CallableFrom.kt`, `HexColor.kt`, `SduiDecodeException.kt`, `AnysduiInternalApi.kt`) and the five `LocaleFormatters` actuals. 33 test files moved (24 of `commonTest`, 9 of `jvmTest`). Two catalog tests that use moved code only stay in the runtime because they use the conformance harness's helpers (`catalog/TypedBasicCatalogTest.kt`, `catalog/RcCatalogBasicCatalogTest.kt`), and all three wall-clock test files stay because each uses the runtime. (later moved `ComponentIntegrityTest.kt` and the wall-clock `ComponentIntegrityTimingTest.kt`: each used the runtime only through `SurfaceHost.MAX_NESTING_DEPTH`, an alias of a constant of the moved code, and now reads that constant.) Two tests read source files rather than call code (`TypedBasicCatalogTest`, `PropertyMessageEmittersTest`); each now reads both modules' sources, so it checks the files it checked before.
- **PR 6 as built.** Besides Seams item 7 and the new item for `anysdui-validation`, which §10 lists, Seams item 4 and the module diagram of `CONSTRAINTS.md` were reworded: both still placed catalog validation in the runtime. The agent's guard lost its allow-list as planned and gained two rules §10 does not name: the SDK may not import the opt-in marker of §6, and its build file may not declare the runtime or Compose directly (an import guard cannot tell two modules with one package apart; a dependency that brings them transitively is not caught by it). `anysdui-agent-a2a` still has the runtime on its classpath, through `anysdui-a2a`.
