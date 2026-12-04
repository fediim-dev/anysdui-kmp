package dev.fediim.anysdui.agent.conformance

import dev.fediim.anysdui.agent.validation.A2uiValidationException
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.DeleteSurface
import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * AGT-04: the vendored agent suites load, are exactly what PROVENANCE.md says, and every
 * case is accounted for.
 */
class AgentConformanceSuiteTest {

    /**
     * Case counts at the agent pin; a re-pin updates them (contract/a2ui-agent/PROVENANCE.md,
     * "Re-pinning").
     */
    private val pinnedCounts =
        mapOf(
            "catalog_provider" to 10,
            "catalog_resolution" to 28,
            "catalog_transformer" to 15,
            "direct_json/compiler" to 39,
            "direct_json/decompiler" to 11,
            "direct_json/prompt_generator" to 15,
            "direct_json/response_parser" to 36,
            "direct_json/response_streaming" to 140,
            "direct_json/scaling" to 7,
            "multi_catalog_formats" to 36,
            "request_processor" to 29,
            "skill" to 23,
            "streamed_answer" to 6,
        )

    private val vendored: File
        get() = AgentConformanceSuite.vendoredDir

    @Test
    fun everySuiteLoadsWithItsPinnedCaseCount() {
        val counts =
            AgentConformanceSuite.suites().associateWith { suite ->
                val names = AgentConformanceSuite.load(suite).map { it.name }
                assertEquals(names.size, names.toSet().size, "$suite has a duplicate case name")
                names.size
            }
        counts.forEach { (suite, count) -> println("$suite: $count cases") }
        println("total: ${counts.values.sum()} cases in ${counts.size} suites")
        assertEquals(pinnedCounts, counts)
    }

    @Test
    fun outOfScopeSuitesAreNotVendored() {
        for (name in listOf("express", "legacy", "builder", "macros", "atom", "elemental")) {
            assertTrue(
                !File(vendored, "conformance/agent/$name").exists(),
                "$name must not be vendored (RFC-0008 AD-12)",
            )
        }
    }

    @Test
    fun everyCaseIsListedUntilItsSuiteHasATest() {
        for (suite in AgentConformanceSuite.suites()) {
            val cases = AgentConformanceSuite.load(suite).map { it.name }.toSet()
            val listed = AgentKnownFailures.load(suite).keys
            assertEquals(emptySet(), listed - cases, "$suite: listed names that are not cases")
            if (!hasTestClass(suite))
                assertEquals(emptySet(), cases - listed, "$suite: cases neither listed nor run")
        }
    }

    private fun hasTestClass(suite: String): Boolean {
        val name =
            AgentKnownFailures.flatName(suite).split('_').joinToString("") {
                it.replaceFirstChar(Char::uppercase)
            }
        return runCatching {
            Class.forName("dev.fediim.anysdui.agent.conformance.${name}ConformanceTest")
        }
            .isSuccess
    }

    @Test
    fun violationsReportEachBrokenRuleAndNothingElse() {
        val cases = setOf("a", "b", "c")
        assertEquals(
            emptyList(),
            AgentKnownFailures.violations(
                cases,
                listed = setOf("b"),
                passed = setOf("a", "c"),
                failed = setOf("b"),
            ),
        )
        assertEquals(
            listOf("c fails but is not a known failure"),
            AgentKnownFailures.violations(
                cases,
                listed = setOf("b"),
                passed = setOf("a"),
                failed = setOf("b", "c"),
            ),
        )
        assertEquals(
            listOf("x is listed but is not a case of the suite"),
            AgentKnownFailures.violations(
                cases,
                listed = setOf("x"),
                passed = cases,
                failed = emptySet(),
            ),
        )
        assertEquals(
            listOf("b now passes: remove it from the known failures"),
            AgentKnownFailures.violations(
                cases,
                listed = setOf("b"),
                passed = cases,
                failed = emptySet(),
            ),
        )
        assertEquals(
            listOf("c was not run: a suite's test reports every case"),
            AgentKnownFailures.violations(
                cases,
                listed = setOf("c"),
                passed = setOf("a", "b"),
                failed = emptySet(),
            ),
        )
    }

    private fun unhandled(case: String): List<String> =
        CatalogConformance.unhandledKeys(
            Json.parseToJsonElement(case) as JsonObject,
            mapOf(
                "top" to setOf("name", "expect", "expect_error", "args", "steps"),
                "expect" to setOf("text"),
                "args" to setOf("catalog"),
                "steps[]" to setOf("input", "expect"),
                "steps[].expect[]" to setOf("text"),
            ),
        )

    @Test
    fun anUnreadKeyFailsTheCaseNamingItsPathAndKey() {
        assertEquals(
            listOf("unhandled key bogus at expect"),
            unhandled("""{"name": "a", "expect": {"text": "x", "bogus": 1}}"""),
        )
        assertEquals(
            listOf("unhandled key other at args"),
            unhandled("""{"name": "a", "args": {"catalog": "c", "other": 1}}"""),
        )
        assertEquals(
            listOf("unhandled key error at steps[].expect[]"),
            unhandled("""{"name": "a", "steps": [{"input": "i", "expect": [{"error": "e"}]}]}"""),
        )
        assertEquals(
            listOf("unhandled key bogus at expect"),
            unhandled("""{"name": "a", "expect": [{"text": "t"}, {"bogus": 1}]}"""),
        )
        assertEquals(
            listOf("unhandled key description at expect_error"),
            unhandled("""{"name": "a", "expect_error": {"description": "d"}}"""),
        )
    }

    private fun unhandledNested(case: String): List<String> =
        CatalogConformance.unhandledKeys(
            Json.parseToJsonElement(case) as JsonObject,
            mapOf(
                "top" to setOf("name", "steps", "expect_close"),
                "steps[]" to setOf("input", "expect", "expect_partial_results"),
                "steps[].expect[]" to setOf("error", "text"),
                "steps[].expect[].error" to setOf("category"),
                "steps[].expect_partial_results[]" to setOf("text"),
                "expect_close[]" to setOf("error"),
                "expect_close[].error" to setOf("category"),
            ),
        )

    @Test
    fun theNestedErrorAndPartialResultKeysAreChecked() {
        assertEquals(
            listOf("unhandled key bogus at steps[].expect[].error"),
            unhandledNested(
                """{"name": "a", "steps": [{"input": "i", "expect": [{"error": {"category": "c", "bogus": 1}}]}]}"""
            ),
        )
        assertEquals(
            listOf("unhandled key message at expect_close[].error"),
            unhandledNested(
                """{"name": "a", "expect_close": [{"error": {"category": "c", "message": "m"}}]}"""
            ),
        )
        assertEquals(
            listOf("unhandled key bogus at steps[].expect_partial_results[]"),
            unhandledNested(
                """{"name": "a", "steps": [{"input": "i", "expect_partial_results": [{"text": "t", "bogus": 1}]}]}"""
            ),
        )
        assertEquals(
            listOf("unhandled key bogus at expect_close[]"),
            unhandledNested("""{"name": "a", "expect_close": [{"bogus": 1}]}"""),
        )
        assertEquals(
            emptyList(),
            unhandledNested(
                """{"name": "a", "expect_close": [{"error": {"category": "c"}}], "steps": [{"input": "i", "expect": [{"text": "t"}, {"error": {"category": "c"}}], "expect_partial_results": [{"text": "t"}]}]}"""
            ),
        )
    }

    @Test
    fun anA2uiMessageArrayAndAnErrorMessageAreNotChecked() {
        assertEquals(
            emptyList(),
            unhandled(
                """{"name": "a", "description": "d", "expect": [{"version": "1.0", "createSurface": {}}]}"""
            ),
        )
        assertEquals(
            emptyList(),
            unhandled("""{"name": "a", "expect_error": {"message": "m"}}"""),
        )
    }

    @Test
    fun anErrorWithAMessageAndNoCategoryFailsTheAdapter() {
        val case =
            AgentCase(
                "catalog_provider",
                Json.parseToJsonElement("""{"name": "a", "expect_error": {"message": "m"}}""")
                    as JsonObject,
            )
        assertFailsWith<AssertionError> {
            CatalogConformance.expecting(case, { error("not reached") }, { _, _: Unit -> })
        }
    }

    @Test
    fun aRefusalIsHeldToTheCauseNamed() {
        val refuse = {
            throw A2uiValidationException(
                listOf(A2uiError.Validation("Function 'castSpell' is not declared", "s", "/x"))
            )
        }
        val expect = { text: String -> Json.parseToJsonElement(text) as JsonObject }
        DirectJsonConformance.assertRefused(
            expect("""{"category": "ValidationError", "message": "CASTSPELL"}"""),
            refuse,
        )
        DirectJsonConformance.assertRefused(
            expect("""{"category": "ValidationError", "message": "cast.*declared"}"""),
            refuse,
        )
        DirectJsonConformance.assertRefused(expect("""{"category": "ValidationError"}"""), refuse)
        assertFailsWith<AssertionError> {
            DirectJsonConformance.assertRefused(
                expect("""{"category": "ValidationError", "message": "rendererOnly"}"""),
                refuse,
            )
        }
        assertFailsWith<AssertionError> {
            DirectJsonConformance.assertRefused(
                expect("""{"category": "ValidationError", "message": "x"}"""),
                {},
            )
        }
        assertFailsWith<AssertionError> {
            DirectJsonConformance.assertRefused(expect("""{"category": "ParseError"}"""), refuse)
        }
    }

    @Test
    fun adjacentTextRunsAreJoinedAndMessageListsAreNot() {
        val messages = listOf<A2uiMessage>(DeleteSurface("s1"))
        assertEquals(
            listOf<Any>("ab", messages, "c"),
            DirectJsonConformance.joinedTextRuns(listOf("a", "b", messages, "c")),
        )
        assertEquals(
            listOf<Any>("a", messages, "b"),
            DirectJsonConformance.joinedTextRuns(listOf("a", messages, "b")),
        )
        assertEquals(emptyList(), DirectJsonConformance.joinedTextRuns(emptyList()))
    }

    @Test
    fun aKnownFailureNeedsAnIntegerIssueAndAReason() {
        assertEquals(
            mapOf("a" to AgentKnownFailure(813, "not implemented")),
            AgentKnownFailures.parse("""{"a": {"issue": 813, "reason": "not implemented"}}"""),
        )
        assertFailsWith<IllegalStateException> {
            AgentKnownFailures.parse("""{"a": {"issue": 813, "reason": " "}}""")
        }
        assertFailsWith<IllegalStateException> {
            AgentKnownFailures.parse("""{"a": {"issue": 813}}""")
        }
        assertFailsWith<IllegalStateException> {
            AgentKnownFailures.parse("""{"a": {"issue": "813", "reason": "r"}}""")
        }
        assertFailsWith<IllegalStateException> {
            AgentKnownFailures.parse("""{"a": {"reason": "r"}}""")
        }
        assertFailsWith<IllegalStateException> {
            AgentKnownFailures.parse("""{"a": {"issue": 1.5, "reason": "r"}}""")
        }
        assertFailsWith<IllegalStateException> {
            AgentKnownFailures.parse("""{"a": {"issue": true, "reason": "r"}}""")
        }
        assertFailsWith<IllegalStateException> {
            AgentKnownFailures.parse("""{"a": {"issue": 813, "reason": 7}}""")
        }
        assertFailsWith<IllegalStateException> {
            AgentKnownFailures.parse("""{"a": "not implemented"}""")
        }
        assertFailsWith<IllegalStateException> { AgentKnownFailures.parse("""[]""") }
    }

    @Test
    fun upstreamPathsResolveOnlyInsideTheVendoredDirectory() {
        assertNotNull(
            AgentConformanceSuite.resolveUpstreamPath(
                "test_data/catalogs/simplified_catalog_v1_0.json"
            )
        )
        assertNotNull(
            AgentConformanceSuite.resolveUpstreamPath(
                "conformance/test_data/examples/greeting_surface.json"
            )
        )
        assertNotNull(AgentConformanceSuite.resolveUpstreamPath("catalogs/basic/v1/catalog.json"))
        assertNull(
            AgentConformanceSuite.resolveUpstreamPath("test_data/catalogs/catalog_not_here.json")
        )
        assertNull(AgentConformanceSuite.resolveUpstreamPath("../a2ui/basic_catalog.json"))
        assertNull(
            AgentConformanceSuite.resolveUpstreamPath("conformance/../../a2ui/basic_catalog.json")
        )
        assertNull(AgentConformanceSuite.resolveUpstreamPath("a2ui-core/SKILL.md"))
        // Files that exist, reached by leaving the two vendored trees: our own files and a sibling
        // directory.
        assertNull(AgentConformanceSuite.resolveUpstreamPath("conformance/../PROVENANCE.md"))
        assertNull(
            AgentConformanceSuite.resolveUpstreamPath("catalogs/../known-failures/skill.json")
        )
        assertNull(
            AgentConformanceSuite.resolveUpstreamPath(
                "conformance/../../a2ui-conformance/NOTICE.md"
            )
        )
    }

    @Test
    fun vendoredFilesAreExactlyTheOnesProvenanceLists() {
        val row = Regex("""^\| `([^`]+)` \| `([0-9a-f]{64})` \|$""")
        val listed =
            File(vendored, "PROVENANCE.md")
                .readLines()
                .mapNotNull { row.find(it)?.destructured }
                .associate { (path, sha) -> path to sha }
        assertTrue(listed.isNotEmpty(), "PROVENANCE.md lists no file")

        val onDisk =
            vendored
                .walkTopDown()
                .filter { it.isFile }
                .map { it.relativeTo(vendored).invariantSeparatorsPath }
                .filter {
                    it != "PROVENANCE.md" && it != "NOTICE.md" && !it.startsWith("known-failures/")
                }
                .toSet()
        assertEquals(listed.keys, onDisk)
        for ((path, sha) in listed) assertEquals(
            sha,
            sha256(File(vendored, path)),
            "$path differs from PROVENANCE.md",
        )

        val knownFailureFiles = File(vendored, "known-failures").list().orEmpty().toSet()
        assertEquals(
            AgentConformanceSuite.suites()
                .map { AgentKnownFailures.flatName(it) + ".json" }
                .toSet(),
            knownFailureFiles,
        )
    }

    private fun sha256(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") {
            "%02x".format(it)
        }
}
