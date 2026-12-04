package dev.fediim.anysdui.protocol

import dev.fediim.anysdui.contract.A2uiSchemas
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Pins that no shipped catalog or fixture writes a binding or a call with the pre-#1205 keys.
 *
 * [Invariant] Under `contract/catalogs/` and `contract/fixtures/`, a `path` or `call` key belongs
 * only to a `ChildList` template (`{componentId, path}`), an `updateDataModel` body (`{surfaceId,
 * path}`) or an `error` body. A binding is `@path` and a call is `@call`. [Invariant] The
 * folder `adk-0.3-a2ui-1.0` (the a2ui-agent-sdk 0.6.0 recordings, which predate `@path`) is
 * excluded: it is verbatim agent output. Its 0.10.0 re-recording,
 * `adk-0.3-a2ui-1.0-sdk010`, is scanned.
 */
class BindingKeyScanTest {

    private val scannedRoots = listOf("contract/catalogs", "contract/fixtures")
    private val excludedFolder = "adk-0.3-a2ui-1.0"

    @Test
    fun noBindingOrCallUsesThePreReservedKeys() {
        val files = scannedFiles()
        assertTrue(files.size >= 90, "only ${files.size} files scanned")
        val offenders = mutableListOf<String>()
        for (file in files) {
            val documents =
                if (file.extension == "jsonl") file.readLines().filter { it.isNotBlank() }
                else listOf(file.readText())
            for (document in documents) {
                scan(Json.parseToJsonElement(document), parentKey = null) { path ->
                    offenders += "${file.relativeTo(A2uiSchemas.repoRoot)}: $path"
                }
            }
        }
        assertEquals(emptyList(), offenders.distinct())
    }

    private fun scannedFiles(): List<File> =
        scannedRoots
            .flatMap { root -> File(A2uiSchemas.repoRoot, root).walkTopDown().toList() }
            .filter { it.isFile && it.extension in setOf("json", "jsonl") }
            .filter { it.parentFile.name != excludedFolder }

    private fun scan(element: JsonElement, parentKey: String?, report: (String) -> Unit) {
        when (element) {
            is JsonArray -> element.forEach { scan(it, parentKey, report) }
            is JsonObject -> {
                val isTemplate = "componentId" in element
                val isDataModelBody = "surfaceId" in element
                for ((key, value) in element) {
                    val allowed =
                        when (key) {
                            "path" -> isTemplate || isDataModelBody || parentKey == "error"
                            "call" -> false
                            else -> true
                        }
                    if (!allowed) report("`$key` beside ${element.keys}")
                    scan(value, key, report)
                }
            }
            else -> Unit
        }
    }
}
