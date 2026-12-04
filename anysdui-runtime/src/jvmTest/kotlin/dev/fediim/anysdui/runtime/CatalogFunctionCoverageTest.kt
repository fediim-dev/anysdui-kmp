package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.CallableFrom
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ExpressionFunctions
import dev.fediim.anysdui.validation.FunctionRegistry
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * MIG-05: every function the runtime implements is declared by the vendored catalogs, so an
 * agent reading a catalog sees each callable function and STRICT validation accepts its calls.
 */
class CatalogFunctionCoverageTest {

    /** Checks evaluated by `ChecksEvaluator` and the validator's `formatString` built-in. */
    private val checkAndBuiltInFunctions =
        setOf("required", "regex", "length", "numeric", "email", "formatString")

    /**
     * `@index` is a template built-in: `@` is not a UAX #31 start character, so no catalog can
     * declare it.
     */
    private val undeclarableBuiltIns = setOf("@index")

    private val model3dFunctions =
        setOf("model3d_resetCamera", "model3d_frameContent", "model3d_setCamera")

    private val catalogFiles =
        listOf(
            "sample-designsystem-catalog.json",
            "compose-foundation-catalog.json",
            "compose-material-catalog.json",
            "compose-material3-catalog.json",
            "compose-3d-catalog.json",
            "compose-charts-catalog.json",
            "compose-cupertino-catalog.json",
            "compose-markdown-catalog.json",
            "compose-mcp-catalog.json",
            "compose-xr-catalog.json",
        )

    private fun catalogText(catalogFile: String): String =
        listOf(File("contract/catalogs/$catalogFile"), File("../contract/catalogs/$catalogFile"))
            .first { it.exists() }
            .readText()

    private fun declaredFunctions(catalogFile: String): Set<String> =
        Json.parseToJsonElement(catalogText(catalogFile))
            .jsonObject
            .getValue("functions")
            .jsonObject
            .keys

    @Test
    fun everyImplementedFunctionIsDeclaredByTheVendoredCatalogs() {
        val implemented =
            FunctionRegistry.default<SurfaceHost>().registeredNames() +
                (ExpressionFunctions.DEFAULT.keys - undeclarableBuiltIns) +
                checkAndBuiltInFunctions
        val everyCatalog = implemented - model3dFunctions
        for (catalogFile in catalogFiles) {
            val missing = everyCatalog - declaredFunctions(catalogFile)
            assertTrue(
                missing.isEmpty(),
                "$catalogFile does not declare implemented functions $missing",
            )
        }
        val missing3d = model3dFunctions - declaredFunctions("compose-3d-catalog.json")
        assertTrue(missing3d.isEmpty(), "compose-3d-catalog.json does not declare $missing3d")
    }

    /**
     * #421: the registry and the catalogs state one boundary. A function registered more
     * permissively than a catalog declares it would be agent-callable on a host that holds no
     * function metadata.
     */
    @Test
    fun everyRegisteredFunctionHasTheCallersItsCatalogsDeclare() {
        val registry = FunctionRegistry.default<SurfaceHost>()
        var compared = 0
        for (catalogFile in catalogFiles) {
            val declared =
                CatalogValidator.fromJsonString(catalogText(catalogFile)).functionDefinitions
            for (name in registry.registeredNames().filter { it in declared }) {
                assertEquals(
                    declared.getValue(name).allowedCallers,
                    registry.get(name)!!.callableFrom,
                    "$name in $catalogFile",
                )
                // #520: likewise for the activation requirement, which a metadata-less host reads
                // from the registry alone.
                assertEquals(
                    declared.getValue(name).requiresUserActivation,
                    registry.get(name)!!.requiresUserActivation,
                    "$name in $catalogFile",
                )
                compared++
            }
        }
        // openUrl, formatString, setTheme and setThemeMode in each of the ten, plus three camera
        // commands in one.
        assertEquals(43, compared)
        assertEquals(CallableFrom.RENDERER_ONLY, registry.get("openUrl")!!.callableFrom)
        assertEquals(true, registry.get("openUrl")!!.requiresUserActivation)
        assertEquals(CallableFrom.AGENT_ONLY, registry.get("setTheme")!!.callableFrom)
    }
}
