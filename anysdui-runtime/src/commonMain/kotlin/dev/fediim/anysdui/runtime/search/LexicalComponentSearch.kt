package dev.fediim.anysdui.runtime.search

import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.math.ln
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * BM25 search over the text a catalog carries for each component.
 *
 * Immutable and thread-safe; the index is built once, here. A component is found by its name (split
 * on camel case, weighted 3), its `description` (2), and its property names and descriptions,
 * `x-usage`, `x-invariants`, `x-antiPatterns` and the component named by `x-example` (1).
 * Properties are read at the entry root and in `allOf` members; no `$ref` is followed. Words are
 * compared lower-cased, without a final `s` and without common English words. A query is cut to
 * [MAX_QUERY_CHARS] characters; a query word that names a UI archetype (`login`, `form`,
 * `dashboard`, `media`, `navigation`, `settings`, `list`, `profile`, `checkout`, `search`) also
 * searches for the kinds of component such a screen is made of. A component whose every name word
 * is among the searched words ranks ahead of every other hit, so `text` finds `M3Text` however many
 * other components mention text. Equal ranks keep catalog order. `IllegalArgumentException` at
 * construction when two catalogs share a `catalogId`.
 */
public class LexicalComponentSearch(catalogs: List<RcCatalog>) : CatalogComponentSearch {
    private val indexes: Map<String, CatalogIndex>

    init {
        val duplicates = catalogs.groupBy { it.catalogId }.filterValues { it.size > 1 }.keys
        require(duplicates.isEmpty()) { "Duplicate catalogId: $duplicates" }
        indexes = catalogs.associate { it.catalogId to CatalogIndex(it.components) }
    }

    override fun search(query: String, catalogId: String, limit: Int): List<String> {
        require(limit >= 1) { "limit must be at least 1, got $limit" }
        val index = requireNotNull(indexes[catalogId]) { "Unknown catalog: $catalogId" }
        val words = tokenize(query.take(MAX_QUERY_CHARS))
        val terms = (words + words.flatMap { ARCHETYPES[it].orEmpty() }).toSet()
        return index.rank(terms).take(limit)
    }

    private class CatalogIndex(components: Map<String, JsonObject>) {
        private val names = components.keys.toList()
        private val nameWords: List<Set<String>> = names.map { tokenize(it).toSet() }
        private val documents: List<Map<String, Double>> = components.map { (name, entry) ->
            document(name, entry)
        }
        private val lengths = documents.map { it.values.sum() }
        private val averageLength = lengths.average().takeIf { it > 0.0 } ?: 1.0
        private val documentFrequency: Map<String, Int> =
            documents.flatMap { it.keys }.groupingBy { it }.eachCount()

        fun rank(terms: Set<String>): List<String> {
            val scores =
                documents.indices.map { i ->
                    terms.sumOf { term ->
                        val frequency = documents[i][term] ?: return@sumOf 0.0
                        val seenIn = documentFrequency.getValue(term)
                        val idf = ln(1.0 + (documents.size - seenIn + 0.5) / (seenIn + 0.5))
                        idf * frequency * (K1 + 1) /
                            (frequency + K1 * (1 - B + B * lengths[i] / averageLength))
                    }
                }
            // A whole-name match outranks term frequency: BM25 lowers a word's weight as more
            // components mention it, which would bury the component named by that word.
            val wholeName = nameWords.map { it.isNotEmpty() && terms.containsAll(it) }
            // sortedWith is stable, so equal ranks stay in catalog order.
            return documents.indices
                .filter { scores[it] > 0.0 }
                .sortedWith(
                    compareByDescending<Int> { wholeName[it] }.thenByDescending { scores[it] }
                )
                .map { names[it] }
        }
    }

    public companion object {
        /** Longest query that is read, in characters; the rest is ignored. */
        public const val MAX_QUERY_CHARS: Int = 512

        private const val K1 = 1.2
        private const val B = 0.75
        private const val NAME_WEIGHT = 3.0
        private const val DESCRIPTION_WEIGHT = 2.0
        private const val TEXT_KEYS_WEIGHT = 1.0
        private val TEXT_KEYS = listOf("x-usage", "x-invariants", "x-antiPatterns")

        private val STOP_WORDS =
            setOf(
                "a",
                "an",
                "and",
                "are",
                "as",
                "at",
                "be",
                "by",
                "can",
                "each",
                "for",
                "from",
                "has",
                "in",
                "into",
                "is",
                "it",
                "its",
                "no",
                "not",
                "of",
                "on",
                "or",
                "that",
                "the",
                "this",
                "to",
                "when",
                "while",
                "with",
            )

        // ponytail: hand-written, because catalogs carry no alias or tag text; generate it from
        // @SduiUsage once
        // catalogs ship `x-usage` (RFC-0003 §4.4).
        private val ARCHETYPES: Map<String, List<String>> =
            mapOf(
                    "login" to "text field input password button",
                    "form" to "text field input checkbox button",
                    "dashboard" to "card text progress row column",
                    "media" to "image video audio player card",
                    "navigation" to "tabs button icon row",
                    "settings" to "switch toggle checkbox slider",
                    "list" to "list column divider card",
                    "profile" to "image icon text card button",
                    "checkout" to "button text field card",
                    "search" to "text field input icon button",
                )
                .entries
                .associate { (word, expansion) -> tokenize(word).single() to tokenize(expansion) }

        /**
         * Lower-cased words of [text]: runs of letters or of digits, split on camel case, as the
         * index stores them.
         */
        internal fun tokenize(text: String): List<String> {
            val words = mutableListOf<String>()
            val word = StringBuilder()
            fun flush() {
                if (word.length > 1) {
                    val lower = word.toString().lowercase()
                    val plural = lower.length > 3 && lower.endsWith('s') && !lower.endsWith("ss")
                    if (lower !in STOP_WORDS) words += if (plural) lower.dropLast(1) else lower
                }
                word.clear()
            }
            for (char in text) {
                val last = word.lastOrNull()
                val boundary =
                    when {
                        !char.isLetterOrDigit() -> true
                        last == null -> false
                        else ->
                            char.isDigit() != last.isDigit() ||
                                (char.isUpperCase() && last.isLowerCase())
                    }
                if (boundary) flush()
                if (char.isLetterOrDigit()) word.append(char)
            }
            flush()
            return words
        }

        /**
         * The text a precomputed embedding of the component is built from: its name, `description`,
         * property names and descriptions (entry root and `allOf` members), `x-usage`,
         * `x-invariants`, `x-antiPatterns` and the `x-example` component, one per line, in the
         * order the BM25 index reads them. Non-string values are ignored.
         */
        public fun componentText(name: String, entry: JsonObject): String =
            fields(name, entry).joinToString("\n") { it.first }

        private fun fields(name: String, entry: JsonObject): List<Pair<String, Double>> {
            val fields = mutableListOf<Pair<String, Double>>()
            fun add(text: String?, weight: Double) {
                if (text != null) fields += text to weight
            }
            add(name, NAME_WEIGHT)
            add(entry.string("description"), DESCRIPTION_WEIGHT)
            val schemas =
                listOf(entry) +
                    (entry["allOf"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            for (schema in schemas) {
                (schema["properties"] as? JsonObject)?.forEach { (property, definition) ->
                    add(property, TEXT_KEYS_WEIGHT)
                    add((definition as? JsonObject)?.string("description"), TEXT_KEYS_WEIGHT)
                }
            }
            for (key in TEXT_KEYS) strings(entry[key]).forEach { add(it, TEXT_KEYS_WEIGHT) }
            add((entry["x-example"] as? JsonObject)?.string("component"), TEXT_KEYS_WEIGHT)
            return fields
        }

        private fun document(name: String, entry: JsonObject): Map<String, Double> {
            val frequencies = mutableMapOf<String, Double>()
            for ((text, weight) in fields(name, entry)) tokenize(text).forEach {
                frequencies[it] = (frequencies[it] ?: 0.0) + weight
            }
            return frequencies
        }

        private fun strings(element: JsonElement?): List<String> =
            when (element) {
                is JsonArray -> element.flatMap(::strings)
                is JsonPrimitive -> if (element.isString) listOf(element.content) else emptyList()
                else -> emptyList()
            }

        private fun JsonObject.string(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }
}
