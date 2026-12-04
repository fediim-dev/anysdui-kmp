package dev.fediim.anysdui.agent.conformance

import dev.fediim.anysdui.agent.format.directjson.DirectJsonParser
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.RawA2uiPart
import dev.fediim.anysdui.agent.parser.RawResponsePart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.agent.validation.A2uiValidationException
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** What the three Direct JSON suites (`compiler`, `decompiler`, `response_parser`) share. */
internal object DirectJsonConformance {

    /**
     * A new parser over the catalogs a case names in `args.catalog` or `args.catalogs`, or over
     * none, with its `progressive_keys`.
     */
    fun parser(case: AgentCase): DirectJsonParser {
        val args = CatalogConformance.args(case)
        assertEquals("direct_json", CatalogConformance.text(args, "format"))
        return DirectJsonParser(
            catalogs(case),
            progressiveKeys = CatalogConformance.names(args["progressive_keys"]).toSet(),
        )
    }

    /** The catalogs a case names in `args.catalog` or `args.catalogs`. */
    fun catalogs(case: AgentCase): List<RcCatalog> {
        val args = CatalogConformance.args(case)
        val paths =
            listOfNotNull(CatalogConformance.text(args, "catalog")) +
                CatalogConformance.names(args["catalogs"])
        return paths.map { CatalogConformance.registration(it, null).transformedCatalog }
    }

    fun messages(expected: JsonElement?): List<A2uiMessage> =
        A2uiJson.decodeFromJsonElement(ListSerializer(A2uiMessageSerializer), expected as JsonArray)

    /**
     * Raw parts as a case writes them: `{text}` or `{a2ui_raw, is_final}`, `is_final` true when not
     * stated.
     */
    fun rawParts(parts: JsonElement?): List<RawResponsePart> =
        (parts as JsonArray).map { part ->
            part as JsonObject
            val text = CatalogConformance.text(part, "text")
            if (text != null) {
                RawResponsePart(TextPart(text))
            } else {
                RawResponsePart(
                    RawA2uiPart(CatalogConformance.text(part, "a2ui_raw")!!),
                    (part["is_final"] as? JsonPrimitive)?.booleanOrNull ?: true,
                )
            }
        }

    /**
     * Runs [block] and holds it against the case: `expect_error: ParseError` is met only by
     * [A2uiParseException]; any other category is one a parser does not raise (it never validates),
     * so the case fails.
     */
    fun <T> expecting(case: AgentCase, block: () -> T, assertResult: (T) -> Unit) {
        val error = case.raw["expect_error"] as? JsonObject
        if (error == null) {
            assertResult(block())
            return
        }
        when (val category = CatalogConformance.text(error, "category")) {
            "ParseError" -> assertFailsWith<A2uiParseException> { block() }
            else -> fail("error category $category is not raised by a parser")
        }
    }

    /**
     * Holds [block] to an `expect_error` of category `ValidationError`: it must throw
     * [A2uiValidationException], and with a `message` the first error's message must contain it
     * ignoring case or match it as a case-insensitive regex (upstream's reading). Any other
     * category fails.
     */
    fun assertRefused(expectError: JsonObject, block: () -> Unit) {
        val category = CatalogConformance.text(expectError, "category")
        assertEquals("ValidationError", category, "error category $category is not a refusal")
        val refused = assertFailsWith<A2uiValidationException> { block() }
        val expected = CatalogConformance.text(expectError, "message") ?: return
        val first = (refused.errors.first() as A2uiError.Validation).message
        val found =
            first.contains(expected, ignoreCase = true) ||
                runCatching { Regex(expected, RegexOption.IGNORE_CASE).containsMatchIn(first) }
                    .getOrDefault(false)
        assertTrue(found, "the first error '$first' does not contain or match '$expected'")
    }

    fun assertContains(case: AgentCase, output: String) {
        CatalogConformance.names(case.raw["expect_contains"]).forEach {
            assertTrue(it in output, "missing $it in $output")
        }
    }

    fun roundTrips(case: AgentCase): Boolean =
        (case.raw["expect_round_trip"] as? JsonPrimitive)?.booleanOrNull == true

    /**
     * [contents] with each run of adjacent strings joined into one; a message list is kept as it is
     * and never joined across. What a chunked stream yields as text runs is compared to a single
     * parse this way, since chunk boundaries may split a run and change nothing else.
     */
    fun joinedTextRuns(contents: List<Any>): List<Any> {
        val joined = ArrayList<Any>()
        for (content in contents) {
            val last = joined.lastOrNull()
            if (content is String && last is String) joined[joined.lastIndex] = last + content
            else joined += content
        }
        return joined
    }
}
