package dev.fediim.anysdui.runtime.search

/**
 * Dot-product search over component vectors that were computed elsewhere, such as at build time.
 *
 * Immutable; [vectors] is catalog id → component name → vector and is not copied. It computes no
 * embedding: the query vector must come from the model that produced the stored ones, normalised
 * the same way.
 */
public class EmbeddingComponentSearch(private val vectors: Map<String, Map<String, FloatArray>>) {
    /**
     * Names of the components of [catalogId], highest dot product with [queryVector] first, at most
     * [limit]; equal scores keep the map's order. `IllegalArgumentException` on a catalog without
     * vectors, a [limit] under 1, or a stored vector whose size differs from [queryVector]'s.
     */
    public fun search(queryVector: FloatArray, catalogId: String, limit: Int = 8): List<String> {
        require(limit >= 1) { "limit must be at least 1, got $limit" }
        val components = requireNotNull(vectors[catalogId]) { "Unknown catalog: $catalogId" }
        return components.entries
            .map { (name, vector) ->
                require(vector.size == queryVector.size) {
                    "Vector of '$name' has ${vector.size} dimensions, the query has ${queryVector.size}"
                }
                name to vector.indices.sumOf { (vector[it] * queryVector[it]).toDouble() }
            }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }
}
