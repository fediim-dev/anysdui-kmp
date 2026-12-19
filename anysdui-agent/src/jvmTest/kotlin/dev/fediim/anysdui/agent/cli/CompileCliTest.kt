package dev.fediim.anysdui.agent.cli

import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import dev.fediim.anysdui.agent.format.directjson.DirectJsonParser
import dev.fediim.anysdui.agent.format.tsx.TsxDtsRenderer
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

class CompileCliTest {
    private val bundle =
        File(
                AgentConformanceSuite.repoRoot,
                "contract/catalogs/compose-foundation-catalog.bundle.json",
            )
            .path

    private fun tempFile(name: String, text: String, suffix: String = ".json"): String =
        File.createTempFile(name, suffix).apply { deleteOnExit() }.also { it.writeText(text) }.path

    private fun runCliSubprocess(
        pathEnv: String,
        tmpDir: File,
        vararg args: String,
    ): Triple<Int, String, String> {
        val javaBin = File(System.getProperty("java.home"), "bin/java").path
        val cp = System.getProperty("java.class.path")
        val cmd =
            listOf(
                javaBin,
                "-Djava.io.tmpdir=${tmpDir.absolutePath}",
                "-cp",
                cp,
                "dev.fediim.anysdui.agent.cli.CompileCliKt",
            ) + args.toList()
        val pb = ProcessBuilder(cmd)
        pb.environment()["PATH"] = pathEnv
        val proc = pb.start()
        val out = proc.inputStream.bufferedReader().readText()
        val err = proc.errorStream.bufferedReader().readText()
        val code = proc.waitFor()
        return Triple(code, out, err)
    }

    private fun compile(vararg args: String): Triple<Int, String, String> {
        val out = StringBuilder()
        val err = StringBuilder()
        val code = runCompile(args.toList(), out, err)
        return Triple(code, out.toString(), err.toString())
    }

    private fun catalogId(): String =
        Regex(""""catalogId"\s*:\s*"([^"]+)"""").find(File(bundle).readText())!!.groupValues[1]

    @Test
    fun formatIrCompilesStructureIrWithCompositesToCanonicalA2uiMessages() {
        val compositesFile =
            tempFile(
                "compile-cli-composites",
                """
                {
                  "version": 1,
                  "composites": [
                    {
                      "name": "Banner",
                      "properties": [{"name": "heading", "type": "TEXT", "default": "Hello"}],
                      "root": {"component": "Text", "text": {"${'$'}prop": "heading"}}
                    }
                  ]
                }
                """
                    .trimIndent(),
            )
        val inputFile =
            tempFile(
                "compile-cli-ir",
                """
                {
                  "surfaceId": "cli_create",
                  "catalogId": "${catalogId()}",
                  "root": {
                    "component": "Column",
                    "children": [
                      {"${'$'}composite": "Banner", "props": {"heading": "Welcome"}},
                      {"id": "email", "component": "TextField", "label": "Email", "${'$'}bind": "/form/email"},
                      {"id": "submit", "component": "Button", "child": {"component": "Text", "text": "Send"}, "${'$'}event": "submit_form"}
                    ]
                  }
                }
                """
                    .trimIndent(),
            )
        val (code, out, err) =
            compile("--format=ir", "--composites", compositesFile, inputFile, bundle)
        assertEquals(0, code, err)
        assertEquals("", err)
        val messages = DirectJsonParser(emptyList()).compile(out)
        assertTrue(messages.any { it is CreateSurface })
        assertTrue(messages.any { it is UpdateComponents })
        assertTrue(messages.any { it is UpdateDataModel })
        val comps = messages.filterIsInstance<UpdateComponents>().single().components
        assertTrue(
            comps.any {
                it["component"] == JsonPrimitive("Text") && it["text"] == JsonPrimitive("Welcome")
            }
        )
    }

    @Test
    fun baseFlagCompilesIncrementalEditPatch() {
        val baseInput =
            tempFile(
                "compile-cli-base-ir",
                """
                {
                  "surfaceId": "cli_edit",
                  "catalogId": "${catalogId()}",
                  "root": {
                    "component": "Column",
                    "children": [
                      {"id": "title", "component": "Text", "text": "Old"},
                      {"id": "obsolete", "component": "Text", "text": "Drop"}
                    ]
                  }
                }
                """
                    .trimIndent(),
            )
        val (baseCode, baseOut, baseErr) = compile(baseInput, bundle)
        assertEquals(0, baseCode, baseErr)
        val baseMessages = DirectJsonParser(emptyList()).compile(baseOut)
        val baseFile =
            tempFile(
                "compile-cli-base-msgs",
                A2uiJson.encodeToString(ListSerializer(A2uiMessageSerializer), baseMessages),
            )

        val patchFile =
            tempFile(
                "compile-cli-patch",
                """
                {
                  "surfaceId": "cli_edit",
                  "upsert": [
                    {"id": "root", "component": "Column", "children": ["title"]}
                  ],
                  "deleteIds": ["obsolete"],
                  "dataModel": {"status": "updated"}
                }
                """
                    .trimIndent(),
            )
        val (code, out, err) = compile("--base", baseFile, patchFile, bundle)
        assertEquals(0, code, err)
        val patchMessages = DirectJsonParser(emptyList()).compile(out)
        assertTrue(patchMessages.none { it is CreateSurface })
        val updateComps = patchMessages.filterIsInstance<UpdateComponents>().single()
        assertEquals(
            listOf("root"),
            updateComps.components.map { it.getValue("id").jsonPrimitive.content },
        )
        assertTrue(
            patchMessages.any {
                it is UpdateDataModel &&
                    it.path == "/status" &&
                    it.value == JsonPrimitive("updated")
            }
        )
    }

    @Test
    fun invalidJsonValidationFailuresAndUnsupportedFormatReturnExpectedExitCodes() {
        val badComponentFile =
            tempFile(
                "compile-cli-bad-comp",
                """
                {
                  "surfaceId": "bad",
                  "catalogId": "${catalogId()}",
                  "root": {"component": "DoesNotExist"}
                }
                """
                    .trimIndent(),
            )
        val (valCode, valOut, valErr) = compile(badComponentFile, bundle)
        assertEquals(1, valCode, valErr)
        assertEquals("", valOut)
        assertTrue(valErr.isNotBlank())

        val badJsonFile = tempFile("compile-cli-bad-json", "{not valid json")
        val (jsonCode, jsonOut, jsonErr) = compile(badJsonFile, bundle)
        assertEquals(2, jsonCode, jsonErr)
        assertEquals("", jsonOut)
        assertTrue(jsonErr.isNotBlank())

        val validFile =
            tempFile(
                "compile-cli-bogus-input",
                """
                {
                  "surfaceId": "s",
                  "catalogId": "${catalogId()}",
                  "root": {"component": "Text", "text": "Hi"}
                }
                """
                    .trimIndent(),
            )
        val (bogusCode, bogusOut, bogusErr) = compile("--format=bogus", validFile, bundle)
        assertEquals(2, bogusCode, bogusErr)
        assertEquals("", bogusOut)
        assertTrue("bogus" in bogusErr.lowercase(), bogusErr)
    }

    @Test
    fun tsxAutoDetectionExplicitFormatCompositesAndBaseEditCompileToCanonicalMessages() {
        val compositesFile =
            tempFile(
                "compile-cli-tsx-composites",
                """
                {
                  "version": 1,
                  "composites": [
                    {
                      "name": "Banner",
                      "properties": [{"name": "heading", "type": "TEXT", "default": "Hello"}],
                      "root": {"component": "Text", "text": {"${'$'}prop": "heading"}}
                    }
                  ]
                }
                """
                    .trimIndent(),
            )
        val tsxInput =
            tempFile(
                "compile-cli-create",
                """
                <Surface surfaceId="cli_tsx_create" catalogId="${catalogId()}">
                  <Column>
                    <Banner heading="Welcome TSX" />
                    <TextField id="email" label="Email" ${'$'}bind="/form/email" />
                    <Button id="submit" ${'$'}event="submit_form">
                      <Text text="Send" />
                    </Button>
                  </Column>
                </Surface>
                """
                    .trimIndent(),
                suffix = ".tsx",
            )

        // Auto-detect .tsx extension without --format
        val (autoCode, autoOut, autoErr) = compile("--composites", compositesFile, tsxInput, bundle)
        assertEquals(0, autoCode, autoErr)
        assertEquals("", autoErr)
        val autoMessages = DirectJsonParser(emptyList()).compile(autoOut)
        assertTrue(autoMessages.any { it is CreateSurface && it.surfaceId == "cli_tsx_create" })
        val comps = autoMessages.filterIsInstance<UpdateComponents>().single().components
        assertTrue(
            comps.any {
                it["component"] == JsonPrimitive("Text") &&
                    it["text"] == JsonPrimitive("Welcome TSX")
            }
        )

        // Explicit --format=tsx on a non-.tsx file extension
        val plainTsx = tempFile("compile-cli-explicit-tsx", File(tsxInput).readText(), ".txt")
        val (expCode, expOut, expErr) =
            compile("--format=tsx", "--composites", compositesFile, plainTsx, bundle)
        assertEquals(0, expCode, expErr)
        assertEquals(autoOut.trim(), expOut.trim())

        // --base incremental EDIT with TSX <Edit>
        val baseFile =
            tempFile(
                "compile-cli-tsx-base",
                A2uiJson.encodeToString(
                    ListSerializer(A2uiMessageSerializer),
                    autoMessages,
                ),
            )
        val editTsx =
            tempFile(
                "compile-cli-tsx-edit",
                """
                <Edit surfaceId="cli_tsx_create" dataModel={{ status: "edited" }}>
                  <TextField id="email" label="Work Email" ${'$'}bind="/form/email" />
                </Edit>
                """
                    .trimIndent(),
                suffix = ".tsx",
            )
        val (editCode, editOut, editErr) = compile("--base", baseFile, editTsx, bundle)
        assertEquals(0, editCode, editErr)
        val editMessages = DirectJsonParser(emptyList()).compile(editOut)
        assertTrue(editMessages.none { it is CreateSurface })
        assertTrue(
            editMessages.any {
                it is UpdateDataModel && it.path == "/status" && it.value == JsonPrimitive("edited")
            }
        )
    }

    @Test
    fun typecheckHandlesMissingTscStubbedSuccessFailureAndCleansTempFiles() {
        val tsxInput =
            tempFile(
                "compile-cli-tc",
                """
                <Surface surfaceId="cli_tc" catalogId="${catalogId()}">
                  <Text text="Checked" />
                </Surface>
                """
                    .trimIndent(),
                suffix = ".tsx",
            )
        val jsonInput =
            tempFile(
                "compile-cli-tc-json",
                """{"surfaceId": "s", "catalogId": "${catalogId()}", "root": {"component": "Text", "text": "Hi"}}""",
            )
        // --typecheck on non-TSX exits 2
        val (nonTsxCode, _, _) = compile("--typecheck", jsonInput, bundle)
        assertEquals(2, nonTsxCode)

        val sandbox =
            File.createTempFile("compile-cli-tc-box", "").apply {
                delete()
                mkdirs()
                deleteOnExit()
            }
        val emptyBin = File(sandbox, "empty-bin").apply { mkdirs() }
        val tmpDir = File(sandbox, "tmp").apply { mkdirs() }

        // Missing tsc on PATH exits 2 and leaves no temp files
        val (missingCode, _, missingErr) =
            runCliSubprocess(emptyBin.absolutePath, tmpDir, "--typecheck", tsxInput, bundle)
        assertEquals(2, missingCode, missingErr)
        assertTrue(tmpDir.listFiles().orEmpty().isEmpty(), "Expected temp cleanup on missing tsc")

        // Fake PATH tsc stub returning 0 succeeds and cleans up temp files
        val passBin = File(sandbox, "pass-bin").apply { mkdirs() }
        File(passBin, "tsc").apply {
            writeText("#!/bin/sh\nexit 0\n")
            setExecutable(true)
        }
        val (passCode, passOut, passErr) =
            runCliSubprocess(passBin.absolutePath, tmpDir, "--typecheck", tsxInput, bundle)
        assertEquals(0, passCode, passErr)
        assertTrue(passOut.isNotBlank())
        assertTrue(
            tmpDir.listFiles().orEmpty().isEmpty(),
            "Expected temp cleanup after passing tsc",
        )

        // Fake PATH tsc stub returning 1 exits 1 and cleans up temp files
        val failBin = File(sandbox, "fail-bin").apply { mkdirs() }
        File(failBin, "tsc").apply {
            writeText("#!/bin/sh\necho 'error TS2322: bad prop' >&2\nexit 1\n")
            setExecutable(true)
        }
        val (failCode, failOut, failErr) =
            runCliSubprocess(failBin.absolutePath, tmpDir, "--typecheck", tsxInput, bundle)
        assertEquals(1, failCode, failErr)
        assertEquals("", failOut)
        assertTrue(failErr.isNotBlank())
        assertTrue(
            tmpDir.listFiles().orEmpty().isEmpty(),
            "Expected temp cleanup after failing tsc",
        )
    }

    @Test
    fun vendoredCatalogDtsAndTsxDtsRendererEmitTypedModifierOpsAndSchemaTypes() {
        val catalogsDir = File(AgentConformanceSuite.repoRoot, "contract/catalogs")
        val dtsFiles =
            catalogsDir.listFiles { f -> f.isFile && f.name.endsWith(".d.ts") }.orEmpty().sorted()
        assertEquals(8, dtsFiles.size, "Expected 8 vendored catalog .d.ts files")
        for (file in dtsFiles) {
            val text = file.readText()
            assertFalse("unknown | unknown" in text, "${file.name} contains unknown union")
            assertTrue("""readonly type: "padding"""" in text, "${file.name} missing padding op")
            assertTrue(
                """readonly type: "background"""" in text,
                "${file.name} missing background op",
            )
            assertTrue("""readonly type: "border"""" in text, "${file.name} missing border op")
        }

        val foundationDts = File(catalogsDir, "compose-foundation.d.ts").readText()
        assertTrue("readonly weight?: number;" in foundationDts, foundationDts)
        val dtLine = foundationDts.lineSequence().first { "interface DateTimeInputProps" in it }
        assertTrue("readonly min?: DynamicString;" in dtLine, dtLine)
        assertTrue("readonly max?: DynamicString;" in dtLine, dtLine)

        val mcpDts = File(catalogsDir, "compose-mcp.d.ts").readText()
        assertTrue("readonly camera?: boolean | Record<string, unknown>;" in mcpDts, mcpDts)

        val foundationBundle = loadBundle(bundle)
        val mcpBundle = loadBundle(File(catalogsDir, "compose-mcp-catalog.bundle.json").path)
        val rendered = TsxDtsRenderer.render(listOf(foundationBundle, mcpBundle))
        assertFalse("unknown | unknown" in rendered, rendered)
        assertTrue("""readonly type: "padding"""" in rendered, rendered)
        assertTrue("""readonly type: "background"""" in rendered, rendered)
        assertTrue("readonly weight?: number;" in rendered, rendered)
        assertTrue("readonly min?: DynamicString;" in rendered, rendered)
        assertTrue("readonly max?: DynamicString;" in rendered, rendered)
        assertTrue("readonly camera?: boolean | Record<string, unknown>;" in rendered, rendered)

        val tscAvailable =
            try {
                ProcessBuilder("tsc", "--version").start().waitFor() == 0
            } catch (_: Exception) {
                false
            }
        if (tscAvailable) {
            val validTsx =
                tempFile(
                    "cli-mod-ok",
                    """
                    <Surface surfaceId="ok" catalogId="${catalogId()}">
                      <Text text="Hi" modifier={[{ type: "padding", all: 8 }]} />
                    </Surface>
                    """
                        .trimIndent(),
                    suffix = ".tsx",
                )
            val (okCode, _, okErr) = compile("--typecheck", validTsx, bundle)
            assertEquals(0, okCode, okErr)

            val badTsx =
                tempFile(
                    "cli-mod-bad",
                    """
                    <Surface surfaceId="bad" catalogId="${catalogId()}">
                      <Text text="Hi" modifier={[{ type: "bogusOp" }]} />
                    </Surface>
                    """
                        .trimIndent(),
                    suffix = ".tsx",
                )
            val (badCode, _, _) = compile("--typecheck", badTsx, bundle)
            assertNotEquals(0, badCode, "Expected --typecheck to reject bogusOp modifier")
        }
    }
}
