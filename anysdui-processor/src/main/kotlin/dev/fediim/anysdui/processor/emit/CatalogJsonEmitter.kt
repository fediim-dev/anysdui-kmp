package dev.fediim.anysdui.processor.emit

import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import dev.fediim.anysdui.processor.scan.CatalogModel
import dev.fediim.anysdui.processor.scan.SchemaStyle
import java.io.OutputStreamWriter
import kotlinx.serialization.json.*

// Emit steps 4a–4b: catalog assembly, key sorting and writing the two JSON files.

/**
 * Builds and writes `catalog.json`, `anysdui_types.<slug>.json`, `catalog.bundle.json` and
 * `<slug>.generation-profile.json` for [model].
 *
 * The catalog is a v1.0 catalog definition: it declares `protocolVersion: "1.0"`, references
 * `common_types.json` relatively, and a `@Deprecated` component carries `deprecated: true` plus
 * `x-deprecated-reason`. A component with a node in [examples] carries it as `x-example`, and one
 * with `@SduiUsage` carries the text as `x-usage`; `@SduiPreferred` on a component or a parameter
 * is written as `x-preferred: true` (the property's comes from its schema), which only selects the
 * generation profile. `model.schemaStyle` picks the component shape: the closed `ComponentCommon`
 * composition, or upstream's flat basic-catalog shape with an injected `weight` (left out when
 * `model.componentWeight` is false); a `@SduiCheckable` component composes `Checkable` in either.
 *
 * `catalog.bundle.json` is the same catalog with every external reference inlined
 * ([buildCatalogBundle]), using the pinned `common_types.json` the processor carries as the
 * resource `a2ui/common_types.json`.
 *
 * `<slug>.generation-profile.json` is the strict-subset view of the catalog
 * ([buildGenerationProfile]); a catalog it cannot express is a warning and writes no profile.
 *
 * [Invariant] All files are written with recursively sorted keys, so output is deterministic.
 * [Invariant] An unknown `anysdui.functionSets` entry, or a catalog [buildCatalogBundle] refuses,
 * is a compile error and writes no file.
 */
internal fun emitCatalogJson(
    model: CatalogModel,
    context: EmitContext,
    environment: SymbolProcessorEnvironment,
    examples: ResolvedExamples,
) {
    val finalCatalogId = model.finalCatalogId
    val catalogSlug = model.catalogSlug
    val typesFileName = model.typesFileName
    val catalogTitle = model.catalogTitle
    val catalogDescription = model.catalogDescription
    val catalogInstructions = model.catalogInstructions
    val validComponents = model.validComponents
    val dependencies = context.dependencies
    val extensionDefsJson = buildJsonObject {
        putTokenRefDefs(
            model.colorTokens,
            model.typographyTokens,
            model.iconTokens,
            model.shapeTokens,
        )
        putModifierOpsDefs()
        putThemeSpecDefs()
    }

    val extensionTypesJson = buildJsonObject {
        put("\$schema", JsonPrimitive("https://json-schema.org/draft/2020-12/schema"))
        put("\$id", JsonPrimitive(typesFileName))
        put("title", JsonPrimitive("AnySDUI Extension Types"))
        put(
            "description",
            JsonPrimitive(
                "Extension profile types for Compose SDUI (ModifierOps, ColorRef, TypographyRef, IconRef, DimenRef, ShapeRef, ElevationRef, BrushRef, TextStyleOverride, BorderRef, FontWeightRef, ThemeSpec)."
            ),
        )
        put("schemaVersion", JsonPrimitive("1.1.0"))
        put("a2uiVersion", JsonPrimitive("1.0"))
        put("x-profile", JsonPrimitive("anysdui-ext-2"))
        put(
            "generator",
            buildJsonObject {
                put("name", JsonPrimitive("anysdui-processor"))
                put("version", JsonPrimitive("0.1.0"))
            },
        )
        put("\$defs", extensionDefsJson)
    }

    val unknownFunctionSets = model.functionSets.filter { it !in KNOWN_FUNCTION_SETS }
    if (unknownFunctionSets.isNotEmpty()) {
        environment.logger.error(
            "Unknown anysdui.functionSets entries ${unknownFunctionSets.joinToString()}; known sets: ${KNOWN_FUNCTION_SETS.sorted().joinToString()}"
        )
        return
    }
    val functionsJson = buildFunctionsJson(typesFileName, model.functionSets)

    // `anyComponent` and `anyFunction`, plus the `Weight` leaf the a2ui-basic style refers to
    // (upstream's basic catalog, #1567).
    val weightRef = model.schemaStyle == SchemaStyle.A2UI_BASIC && model.componentWeight
    val defsJson = buildJsonObject {
        put(
            "anyComponent",
            buildJsonObject {
                put(
                    "oneOf",
                    buildJsonArray {
                        (validComponents.map { it.name } +
                                model.includedCatalogs.flatMap { it.components.keys })
                            .sorted()
                            .forEach { name ->
                                add(
                                    buildJsonObject {
                                        put("\$ref", JsonPrimitive("#/components/$name"))
                                    }
                                )
                            }
                    },
                )
            },
        )
        put(
            "anyFunction",
            buildJsonObject {
                put(
                    "oneOf",
                    buildJsonArray {
                        functionsJson.keys.sorted().forEach { functionName ->
                            add(
                                buildJsonObject {
                                    put("\$ref", JsonPrimitive("#/functions/$functionName"))
                                }
                            )
                        }
                    },
                )
            },
        )
        if (weightRef) {
            put(
                "Weight",
                buildJsonObject {
                    put("type", JsonPrimitive("number"))
                    put("description", JsonPrimitive(WEIGHT_DESCRIPTION))
                },
            )
        }
        putIncludedDefs(
            this,
            model.includedCatalogs,
            setOf("anyComponent", "anyFunction") + if (weightRef) setOf("Weight") else emptySet(),
        )
    }

    val catalogJson = buildJsonObject {
        put("\$schema", JsonPrimitive("https://json-schema.org/draft/2020-12/schema"))
        put("protocolVersion", JsonPrimitive("1.0"))
        put("catalogId", JsonPrimitive(finalCatalogId))
        if (catalogTitle != null) {
            put("title", JsonPrimitive(catalogTitle))
        }
        if (catalogDescription != null) {
            put("description", JsonPrimitive(catalogDescription))
        }
        put(
            "instructions",
            JsonPrimitive(
                catalogInstructions
                    ?: "Use layout containers (Row, Column, Card) to organize components. Bind dynamic properties using RFC 6901 JSON pointers."
            ),
        )
        put(
            "components",
            buildJsonObject {
                validComponents
                    .sortedBy { it.name }
                    .forEach { component ->
                        put(
                            component.name,
                            buildJsonObject {
                                put("type", JsonPrimitive("object"))
                                if (!component.description.isNullOrBlank()) {
                                    put("description", JsonPrimitive(component.description))
                                }
                                putComponentOntology(component)
                                if (component.deprecatedReason != null) {
                                    put("deprecated", JsonPrimitive(true))
                                    put(
                                        "x-deprecated-reason",
                                        JsonPrimitive(component.deprecatedReason),
                                    )
                                }
                                if (component.invariants.isNotEmpty()) {
                                    put(
                                        "x-invariants",
                                        buildJsonArray {
                                            component.invariants.forEach { add(JsonPrimitive(it)) }
                                        },
                                    )
                                }
                                if (component.antiPatterns.isNotEmpty()) {
                                    put(
                                        "x-antiPatterns",
                                        buildJsonArray {
                                            component.antiPatterns.forEach {
                                                add(JsonPrimitive(it))
                                            }
                                        },
                                    )
                                }
                                examples.nodeByComponent[component.name]?.let {
                                    put("x-example", it)
                                }
                                component.usage?.let { put("x-usage", JsonPrimitive(it)) }
                                if (component.preferred) put("x-preferred", JsonPrimitive(true))
                                val stateSupport = mutableSetOf<String>()
                                component.declaration.parameters.forEach { p ->
                                    val pName = p.name?.asString() ?: ""
                                    val pType = p.type.resolve()
                                    val pTypeName =
                                        pType.declaration.qualifiedName?.asString()
                                            ?: pType.declaration.simpleName.asString()
                                    val isComposable =
                                        pType.annotations.any {
                                            it.shortName.asString() == "Composable"
                                        } ||
                                            p.annotations.any {
                                                it.shortName.asString() == "Composable" ||
                                                    it.shortName.asString() == "SduiChildren"
                                            }
                                    val isAction =
                                        !isComposable &&
                                            (pTypeName.startsWith("kotlin.Function") ||
                                                pName.startsWith("on") ||
                                                pName.contains("Click"))
                                    when {
                                        pName == "enabled" -> stateSupport.add("disabled")
                                        pName == "selected" -> stateSupport.add("selected")
                                        pName == "checked" -> stateSupport.add("checked")
                                        pName == "loading" -> stateSupport.add("loading")
                                        pName == "readOnly" -> stateSupport.add("readOnly")
                                        isAction -> {
                                            stateSupport.add("pressed")
                                            stateSupport.add("hovered")
                                            stateSupport.add("focused")
                                        }
                                    }
                                }
                                if (stateSupport.isNotEmpty()) {
                                    put(
                                        "x-stateSupport",
                                        buildJsonArray {
                                            stateSupport.sorted().forEach { add(JsonPrimitive(it)) }
                                        },
                                    )
                                }
                                val checkableRef = buildJsonObject {
                                    put(
                                        "\$ref",
                                        JsonPrimitive("common_types.json#/\$defs/Checkable"),
                                    )
                                }
                                when (model.schemaStyle) {
                                    SchemaStyle.ANYSDUI -> {
                                        // Closes the schema. It must be `unevaluatedProperties`,
                                        // not
                                        // `additionalProperties`: the branches below are an allOf
                                        // composition,
                                        // and `additionalProperties` cannot see the properties a
                                        // sibling branch
                                        // contributes, so it would reject every declared property
                                        // including
                                        // `component` itself (#209).
                                        put("unevaluatedProperties", JsonPrimitive(false))
                                        put(
                                            "allOf",
                                            buildJsonArray {
                                                add(
                                                    buildJsonObject {
                                                        put(
                                                            "\$ref",
                                                            JsonPrimitive(
                                                                "common_types.json#/\$defs/ComponentCommon"
                                                            ),
                                                        )
                                                    }
                                                )
                                                if (component.checkable) add(checkableRef)
                                                add(
                                                    buildJsonObject {
                                                        put(
                                                            "properties",
                                                            buildJsonObject {
                                                                put(
                                                                    "component",
                                                                    buildJsonObject {
                                                                        put(
                                                                            "const",
                                                                            JsonPrimitive(
                                                                                component.name
                                                                            ),
                                                                        )
                                                                    },
                                                                )
                                                                component.parameters
                                                                    .sortedBy { it.name }
                                                                    .forEach { param ->
                                                                        put(
                                                                            param.name,
                                                                            param.schema,
                                                                        )
                                                                    }
                                                            },
                                                        )
                                                        val requiredList =
                                                            (listOf("component") +
                                                                    component.parameters
                                                                        .filter { it.isRequired }
                                                                        .map { it.name })
                                                                .sorted()
                                                        put(
                                                            "required",
                                                            buildJsonArray {
                                                                requiredList.forEach {
                                                                    add(JsonPrimitive(it))
                                                                }
                                                            },
                                                        )
                                                    }
                                                )
                                            },
                                        )
                                    }
                                    // Upstream's shape: open, no ComponentCommon (the envelope
                                    // applies it), and
                                    // `required` in declaration order because upstream's order is
                                    // not sorted.
                                    SchemaStyle.A2UI_BASIC -> {
                                        val properties = buildJsonObject {
                                            put(
                                                "component",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive(component.name))
                                                },
                                            )
                                            component.parameters.forEach { param ->
                                                put(param.name, param.schema)
                                            }
                                            if (model.componentWeight) {
                                                put("weight", weightPropertySchema())
                                            }
                                            putComponentModifier(model)
                                        }
                                        val required = buildJsonArray {
                                            add(JsonPrimitive("component"))
                                            component.parameters
                                                .filter { it.isRequired }
                                                .forEach { add(JsonPrimitive(it.name)) }
                                        }
                                        if (component.checkable) {
                                            put(
                                                "allOf",
                                                buildJsonArray {
                                                    add(checkableRef)
                                                    add(
                                                        buildJsonObject {
                                                            put("type", JsonPrimitive("object"))
                                                            put("properties", properties)
                                                            put("required", required)
                                                        }
                                                    )
                                                },
                                            )
                                        } else {
                                            put("properties", properties)
                                            put("required", required)
                                        }
                                    }
                                }
                            },
                        )
                    }
                putIncludedComponents(this, model.includedCatalogs)
            },
        )
        put("functions", functionsJson)
        put("\$defs", defsJson)
    }

    // Deterministic recursive key sorting
    val sortedCatalogJson = catalogJson.sortKeys()
    val sortedExtensionTypesJson = extensionTypesJson.sortKeys()
    val bundleJson =
        try {
            buildCatalogBundle(
                sortedCatalogJson.jsonObject,
                sortedExtensionTypesJson.jsonObject,
                pinnedCommonTypes,
            )
        } catch (e: IllegalStateException) {
            environment.logger.error("Cannot build catalog.bundle.json: ${e.message}")
            return
        }
    // A profile the strict subset cannot hold is a warning and no file, never a failed build
    // (#354).
    val profileJson =
        try {
            buildGenerationProfile(
                sortedCatalogJson.jsonObject,
                sortedExtensionTypesJson.jsonObject,
                pinnedCommonTypes,
            )
        } catch (e: IllegalStateException) {
            environment.logger.warn(
                "Cannot build $catalogSlug.generation-profile.json: ${e.message}"
            )
            null
        }

    // Write catalog.json
    val outputStream =
        environment.codeGenerator.createNewFile(
            dependencies = dependencies,
            packageName = "",
            fileName = "catalog",
            extensionName = "json",
        )

    val prettyJson = Json { prettyPrint = true }
    OutputStreamWriter(outputStream, Charsets.UTF_8).use { writer ->
        writer.write(prettyJson.encodeToString(JsonElement.serializer(), sortedCatalogJson))
    }

    // Write anysdui_types.<catalog-slug>.json
    val typesStream =
        environment.codeGenerator.createNewFile(
            dependencies = dependencies,
            packageName = "",
            fileName = "anysdui_types.$catalogSlug",
            extensionName = "json",
        )
    OutputStreamWriter(typesStream, Charsets.UTF_8).use { writer ->
        writer.write(prettyJson.encodeToString(JsonElement.serializer(), sortedExtensionTypesJson))
    }

    // Write catalog.bundle.json
    val bundleStream =
        environment.codeGenerator.createNewFile(
            dependencies = dependencies,
            packageName = "",
            fileName = "catalog.bundle",
            extensionName = "json",
        )
    OutputStreamWriter(bundleStream, Charsets.UTF_8).use { writer ->
        writer.write(prettyJson.encodeToString(JsonElement.serializer(), bundleJson))
    }

    // Write <catalog-slug>.generation-profile.json
    if (profileJson != null) {
        val profileStream =
            environment.codeGenerator.createNewFile(
                dependencies = dependencies,
                packageName = "",
                fileName = "$catalogSlug.generation-profile",
                extensionName = "json",
            )
        OutputStreamWriter(profileStream, Charsets.UTF_8).use { writer ->
            writer.write(prettyJson.encodeToString(JsonElement.serializer(), profileJson))
        }
    }

    emitTypeScriptDtsArtifact(
        environment,
        dependencies,
        sortedCatalogJson.jsonObject,
        sortedExtensionTypesJson.jsonObject,
        pinnedCommonTypes,
        catalogSlug,
    )
}

/**
 * The A2UI `common_types.json` pin, copied into the processor's resources from `contract/a2ui/`.
 */
private val pinnedCommonTypes: JsonObject by lazy {
    val text =
        BundleResources::class.java.getResourceAsStream("/a2ui/common_types.json")?.use {
            it.readBytes().toString(Charsets.UTF_8)
        } ?: error("anysdui-processor resource a2ui/common_types.json is missing")
    Json.parseToJsonElement(text).jsonObject
}

private object BundleResources

internal fun JsonElement.sortKeys(): JsonElement {
    return when (this) {
        is JsonObject -> JsonObject(this.mapValues { it.value.sortKeys() }.toSortedMap())
        is JsonArray -> JsonArray(this.map { it.sortKeys() })
        else -> this
    }
}

private const val WEIGHT_DESCRIPTION =
    "The relative weight of this component within a Row or Column. This is similar to the CSS 'flex-grow' property. Note: this may ONLY be set when the component is a direct descendant of a Row or Column."
