# Manual catalog (code-first)

KSP is preferred: annotate components and the processor writes `catalog.json` and the renderer ([Generate the catalog](generate-catalog.md)). Declare a catalog in code when there is no KSP build in your module, or when the catalog extends the basic catalog. This matches how Compose Material 3 A2UI catalogs are written, and C5 allows it.

Without this path you write the renderer and a `catalog.json` by hand, in two files that drift. A `CodeFirstCatalog` is one value that is both: it draws the components and builds the document from the same declarations.

## Declare a component

Each `ComponentProperty` factory says which `RenderScope` accessor reads it: `string` and `dynamicString` with `string`, `action` with `action`, `childList` with `RenderChildren`.

```kotlin
val badge =
    CodeFirstComponent(
        name = "Badge",
        description = "A short status label.",
        properties =
            listOf(
                ComponentProperty.dynamicString(
                    "label",
                    "Text shown in the badge.",
                    required = true,
                )
            ),
    ) { node, scope ->
        BasicText(scope.string(node, "label").orEmpty())
    }
```

Names must be UAX #31 identifiers, a component name is unique in its catalog, and `component` is reserved as a property name. A violation throws `IllegalArgumentException` naming it.

## Merge with the basic catalog

`componentsRenderedBy` lifts the components of a loaded catalog, so the basic ones render as they do today. The merged catalog has a new id and one document, with no `$ref` to another catalog.

```kotlin
fun mergedCatalog(basicDocument: JsonObject): CodeFirstCatalog {
    val basic = RcCatalog.fromJson(basicDocument, protocolVersion = "1.0")
    return CodeFirstCatalog(
        catalogId = "urn:example:basic-with-badge:1.0.0",
        components = basic.componentsRenderedBy(ComposeBasicRenderer) + badge,
        functions = basic.functions,
        title = "Basic with badge",
        description = "The basic catalog plus a Badge.",
    )
}
```

`title` and `description` are optional; when set they are the document's top-level `title` and `description`.

## Register it on a SurfaceHost

```kotlin
fun surfaceHostFor(catalog: CodeFirstCatalog): SurfaceHost =
    SurfaceHost(listOf(catalog.registration()), validationMode = ValidationMode.STRICT)
```

A `CodeFirstCatalog` is a `CatalogRenderer`, so it also goes into `CompositeCatalogRenderer.of(...)` next to other catalogs.

## Hand it to the agent

Send `catalog.document` to an agent that lacks the catalog, as an inline catalog on the A2A connection:

```kotlin
fun connectionFor(
    catalog: CodeFirstCatalog,
    origin: String,
    engine: HttpClientEngine,
): A2aAgentConnection =
    A2aAgentConnection(
        origin,
        listOf(catalog.catalogId),
        engine,
        inlineCatalogs = mapOf(catalog.catalogId to catalog.document),
    )
```

On the agent side, the same document loads as any catalog does:

```kotlin
fun agentCatalog(document: JsonObject): RcCatalog = InMemoryCatalogProvider(document).load()
```

The document keeps refs to `common_types.json`, which agents accept. `RcCatalog.validationSchema()` gives the self-contained form if an agent needs one.

## Limits

- A component meant for a basic Row or Column and declared in code has no `weight` unless you declare it with `ComponentProperty.custom("weight", ..., schema)`. STRICT rejects an undeclared `weight` as an unknown property.
- STRICT does not check the value type of a `string` property or of a `custom` property typed `boolean`, `object` or `array`; it checks only that the property is declared. Use `dynamicString` when the value must have a checked shape.
- The merged document carries no theme and no extension profile of the base catalog. A property that refers to one of the base catalog's leaf `$defs`, such as the basic catalog's `weight` (`#/$defs/Weight`), gets that definition copied in place (these number and integer defs are not the leaf definitions that `CatalogValidator` evaluates on instances, DEVIATIONS §18). A `$ref` to any other base `$def` (one with `properties`, `items`, `allOf`, `oneOf`, `anyOf` or `$ref`, or a union) stays as written and, since the merged document carries none of the base `$defs`, dangles: a base catalog that relies on such references is not supported. Functions are carried only when you pass them (`functions = basic.functions`).
- A `CodeFirstCatalog` is not a `ResourceResolver`. A base catalog whose renderer resolves theme tokens would lose that; the basic catalog resolves none.
- There is no reflection and no runtime loading: the document is built from compiled declarations, the same way every time.
