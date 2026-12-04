package dev.fediim.anysdui.agent.conformance

import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.catalog.CatalogTransformer
import dev.fediim.anysdui.agent.catalog.ComponentPruningTransformer
import dev.fediim.anysdui.agent.catalog.FunctionPruningTransformer
import dev.fediim.anysdui.agent.catalog.InMemoryCatalogProvider
import dev.fediim.anysdui.agent.processor.CatalogConfig
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.fail
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What the three catalog suites (`catalog_provider`, `catalog_transformer`, `catalog_resolution`)
 * share.
 */
internal object CatalogConformance {

    /**
     * Runs every case of [suite] and holds the outcome against the suite's known-failures file.
     *
     * [handledKeys] maps a path of a case (`top`, `expect`, `expect_error`, `args`,
     * `expect_close[]`, `expect_close[].error`, `steps[]`, `steps[].expect[]`,
     * `steps[].expect[].error`, `steps[].expect_error`, `steps[].expect_partial_results[]`) to the
     * keys this suite's adapter reads; a path absent from the map allows no key.
     *
     * [Invariant] Every case is reported as passed or failed; a case whose [run] throws anything is
     * failed. A case that states a key outside [handledKeys] is failed before [run], so an unread
     * expectation can never pass vacuously (lesson repin-check-expectation-keys).
     */
    internal fun runSuite(
        suite: String,
        handledKeys: Map<String, Set<String>>,
        run: (AgentCase) -> Unit,
    ) {
        val passed = LinkedHashSet<String>()
        val failed = LinkedHashSet<String>()
        for (case in AgentConformanceSuite.load(suite)) {
            try {
                unhandledKeys(case.raw, handledKeys).firstOrNull()?.let { fail(it) }
                run(case)
                passed += case.name
            } catch (failure: Throwable) {
                failed += case.name
                println("${case.key} failed: ${failure::class.simpleName}: ${failure.message}")
            }
        }
        println("$suite: ${passed.size} passed, ${failed.size} failed")
        assertEquals(emptyList(), AgentKnownFailures.check(suite, passed, failed))
    }

    /**
     * The keys of [raw] that [handledKeys] does not allow, each as `unhandled key <key> at <path>`.
     *
     * `description` (top) and `message` (error blocks) are always allowed: the SDK words its own
     * errors (L14), on `expect_error` paths only: the `error` objects of `expect[]` and
     * `expect_close[]` must list `message` to state it. The three Direct JSON adapters that expect
     * a validation error compare `message` (`DirectJsonConformance.assertRefused`); the other
     * suites do not. An `expect` array whose elements are all A2UI messages (each has `version`) is
     * decoded whole, so its keys are not checked; any other array has each element checked.
     */
    internal fun unhandledKeys(
        raw: JsonObject,
        handledKeys: Map<String, Set<String>>,
    ): List<String> {
        val found = ArrayList<String>()
        fun check(path: String, value: JsonElement?) {
            val objects =
                when (value) {
                    is JsonObject -> listOf(value)
                    is JsonArray -> value.filterIsInstance<JsonObject>()
                    else -> emptyList()
                }
            if (path == "expect" && objects.isNotEmpty() && objects.all { "version" in it }) return
            val always =
                when {
                    path == "top" -> setOf("description", "features")
                    path.endsWith("expect_error") -> setOf("message")
                    else -> emptySet()
                }
            val allowed = handledKeys[path].orEmpty() + always
            for (obj in objects) for (key in obj.keys) if (key !in allowed)
                found += "unhandled key $key at $path"
        }
        check("top", raw)
        check("expect", raw["expect"])
        check("expect_error", raw["expect_error"])
        check("args", raw["args"])
        val closing = (raw["expect_close"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        check("expect_close[]", JsonArray(closing))
        check("expect_close[].error", JsonArray(closing.mapNotNull { it["error"] }))
        val steps = (raw["steps"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        check("steps[]", JsonArray(steps))
        for (step in steps) {
            check("steps[].expect[]", step["expect"])
            check("steps[].expect_error", step["expect_error"])
            check("steps[].expect_partial_results[]", step["expect_partial_results"])
            val expected = (step["expect"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            check("steps[].expect[].error", JsonArray(expected.mapNotNull { it["error"] }))
        }
        return found
    }

    fun args(case: AgentCase): JsonObject =
        case.raw["args"] as? JsonObject ?: JsonObject(emptyMap())

    fun text(holder: JsonObject, key: String): String? =
        (holder[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    fun names(element: JsonElement?): List<String> =
        (element as? JsonArray).orEmpty().map { (it as JsonPrimitive).content }

    /**
     * Runs [block] and holds its result against the case: `expect_error: CatalogError` is met only
     * by [A2uiCatalogException]; any other error category is one this SDK does not raise here, so
     * the case fails.
     */
    fun <T> expecting(case: AgentCase, block: () -> T, assertResult: (JsonObject, T) -> Unit) {
        val error = case.raw["expect_error"] as? JsonObject
        if (error == null) {
            assertResult(case.raw["expect"] as JsonObject, block())
            return
        }
        when (val category = text(error, "category")) {
            "CatalogError" -> assertFailsWith<A2uiCatalogException> { block() }
            else -> fail("error category $category is not raised by this entry point")
        }
    }

    /** Holds [catalog] against the keys an `expect` block may state; name lists are exhaustive. */
    fun assertCatalog(expect: JsonObject, catalog: RcCatalog) {
        text(expect, "catalog_id")?.let { assertEquals(it, catalog.catalogId) }
        text(expect, "protocol_version")?.let {
            assertEquals(it.removePrefix("v"), catalog.protocolVersion.removePrefix("v"))
        }
        expect["components"]?.let { assertEquals(names(it).toSet(), catalog.components.keys) }
        expect["functions"]?.let { assertEquals(names(it).toSet(), catalog.functions.keys) }
    }

    /**
     * A registration as `transform_catalog` and `resolve_catalogs` cases write it: `{catalog:
     * <path>, transformers}`.
     *
     * A document that states no id or no version gets `conformance/unnamed` and `1.0`, as an
     * upstream runner must supply them; `provide_catalog` cases never come through here.
     */
    fun registration(path: String, transformers: JsonElement?): CatalogConfig {
        val file =
            AgentConformanceSuite.resolveUpstreamPath(path) ?: fail("no vendored file for $path")
        return registration(Json.parseToJsonElement(file.readText()) as JsonObject, transformers)
    }

    /** A registration over a catalog document a case writes inline, or that [registration] read. */
    fun registration(document: JsonObject, transformers: JsonElement?): CatalogConfig {
        val catalog =
            InMemoryCatalogProvider(
                    document,
                    protocolVersion = "1.0".takeIf { text(document, "protocolVersion") == null },
                    catalogId =
                        "conformance/unnamed".takeIf { text(document, "catalogId") == null },
                )
                .load()
        return CatalogConfig(catalog, (transformers as? JsonArray).orEmpty().map(::transformer))
    }

    private fun transformer(spec: JsonElement): CatalogTransformer {
        val (kind, allowed) = (spec as JsonObject).entries.single()
        val names = if (allowed is JsonNull) emptyList() else names(allowed)
        return when (kind) {
            "component_pruning" -> ComponentPruningTransformer(names)
            "function_pruning" -> FunctionPruningTransformer(names)
            else -> fail("unknown transformer $kind")
        }
    }
}
