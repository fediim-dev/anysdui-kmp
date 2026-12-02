package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.isComponentIdentifier
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The validator a case runs in when its instances name catalogs other than the one under test.
 *
 * Upstream validates against one catalog and leaves a call that names another catalog to the host
 * that holds it. AnySDUI's validators resolve every `catalogId` among the catalogs they hold, so
 * this gives the case that host: [around] holds the catalog under test and, for each other catalog
 * a call names, a catalog that declares the functions called there, with the argument names the
 * calls use and any return type, so the case tests the rules it states and not what the other
 * catalog declares. [Invariant] A case that names no other catalog is validated by the catalog
 * under test alone. A function name that is not an identifier by the runtime's own check
 * ([isComponentIdentifier], the one the validator applies to a call's name) is not declared, so the
 * validator refuses the call.
 */
internal object HeldCatalogs {

    /**
     * The validator for [instances] and the catalog id it resolves a component with no `catalogId`
     * to.
     */
    fun around(
        main: CatalogValidator,
        instances: Collection<JsonElement>,
    ): Pair<SduiValidator, String?> {
        val called = LinkedHashMap<String?, MutableMap<String, MutableSet<String>>>()
        instances.forEach { collect(it, called) }
        val others = called.filterKeys { it != null && it != main.catalogId }
        if (others.isEmpty()) return main to main.supportedCatalogIds.singleOrNull()
        val stubs = others.map { (catalogId, functions) ->
            CatalogValidator.fromJsonObject(
                buildJsonObject {
                    put("catalogId", catalogId)
                    put("protocolVersion", "1.0")
                    put("components", JsonObject(emptyMap()))
                    put("functions", functions(functions))
                }
            )
        }
        return CompositeCatalogValidator(listOf(main) + stubs) to main.catalogId
    }

    /**
     * Every function called anywhere in [element], with the argument names its calls use, whichever
     * catalog the calls name.
     */
    fun calledFunctions(element: JsonElement): Map<String, Set<String>> {
        val called = LinkedHashMap<String?, MutableMap<String, MutableSet<String>>>()
        collect(element, called)
        val merged = LinkedHashMap<String, MutableSet<String>>()
        called.values.forEach { functions ->
            functions.forEach { (name, args) -> merged.getOrPut(name) { linkedSetOf() } += args }
        }
        return merged
    }

    /** The `functions` of a catalog that declares [called], each returning any type. */
    fun functions(called: Map<String, Set<String>>): JsonObject =
        JsonObject(
            called.mapValues { (_, argNames) ->
                buildJsonObject {
                    put("returnType", "any")
                    put(
                        "properties",
                        buildJsonObject {
                            put(
                                "args",
                                buildJsonObject {
                                    put("type", "object")
                                    put(
                                        "properties",
                                        JsonObject(
                                            argNames.associateWith { JsonObject(emptyMap()) }
                                        ),
                                    )
                                },
                            )
                        },
                    )
                }
            }
        )

    private fun collect(
        element: JsonElement,
        into: MutableMap<String?, MutableMap<String, MutableSet<String>>>,
    ) {
        when (element) {
            is JsonObject -> {
                val name = (element["@call"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (name != null && isComponentIdentifier(name)) {
                    val id = (element["catalogId"] as? JsonPrimitive)?.takeIf { it.isString }
                    val args = (element["args"] as? JsonObject)?.keys.orEmpty()
                    into.getOrPut(id?.content) { linkedMapOf() }.getOrPut(name) { linkedSetOf() } +=
                        args
                }
                element.values.forEach { collect(it, into) }
            }
            is JsonArray -> element.forEach { collect(it, into) }
            else -> {}
        }
    }
}
