# Compatibility policy before 1.0

This policy covers every `dev.fediim` artifact with a pre-release version (`1.0.0-alphaNN`, later `-betaNN` and `-rcNN`).

## Between alphas

- Any alpha may break source or binary compatibility of the public Kotlin API, the generated renderer API, and the catalog JSON documents (`catalog.json`, `anysdui_types.<catalog-slug>.json`).
- Every break is listed under **Breaking** in that alpha's [CHANGELOG](CHANGELOG.md) entry, with a migration note.
- What stays fixed: the Maven coordinates `dev.fediim:<artifact>`, the package root `dev.fediim.anysdui`, and the A2UI v1.0 wire format at the pinned upstream revision. A change of that pin is listed in the changelog.

## Deprecations

- Where practical, a replaced API stays for at least one alpha, marked `@Deprecated` with a `ReplaceWith`, and is listed under **Deprecated**. Its removal in a later alpha is listed under **Removed**.
- An alpha may still remove or change an API without a deprecation cycle. It is then listed under **Breaking**.

## Not API

- Declarations marked `@AnysduiInternalApi` are shared between AnySDUI modules. They may change in any release without notice.

## What the ABI dumps promise

- Each published code module commits reference ABI dumps under `<module>/api/`, and the build fails when the public ABI differs from them. So no ABI change goes unnoticed, and every change to a dump states its compatibility impact.
- Before 1.0 the dumps record the ABI. They do not promise it stays compatible.

## Versions

- Align all AnySDUI artifacts with `dev.fediim:anysdui-bom`. Mixing alpha versions across artifacts is not supported.
- A published version is never overwritten. Fixes ship in a new version.
- This policy will be tightened before the first beta.
