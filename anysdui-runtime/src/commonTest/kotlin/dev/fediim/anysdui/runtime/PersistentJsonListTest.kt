package dev.fediim.anysdui.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

class PersistentJsonListTest {
    private val sizes = listOf(0, 1, 31, 32, 33, 1024, 1025, 40_000)

    private fun plain(n: Int): List<JsonElement> = List(n) { JsonPrimitive(it) }

    @Test
    fun readsMatchAPlainList() {
        for (n in sizes) {
            val source = plain(n)
            val list = PersistentJsonList.of(source)
            assertEquals(n, list.size)
            for (i in 0 until n) assertEquals(source[i], list[i], "size $n index $i")
            assertEquals(source, list.toList(), "iteration, size $n")
            assertEquals(source, list)
            assertEquals(list, source)
            assertEquals(source.hashCode(), list.hashCode())
            if (n > 0) {
                assertEquals(source.indexOf(source.last()), list.indexOf(source.last()))
                assertEquals(-1, list.indexOf(JsonPrimitive("absent")))
            }
        }
    }

    @Test
    fun withReplacesOneItemAndLeavesTheSourceUnchanged() {
        for (n in sizes.filter { it > 0 }) {
            val list = PersistentJsonList.of(plain(n))
            for (i in listOf(0, n / 2, 31, 32, 33, 1023, 1024, n - 1).filter { it in 0 until n }) {
                val changed = list.with(i, JsonPrimitive("x"))
                val expected: List<JsonElement> =
                    plain(n).toMutableList().also { it[i] = JsonPrimitive("x") }
                assertEquals<List<JsonElement>>(expected, changed, "size $n index $i")
                assertEquals(expected.hashCode(), changed.hashCode())
                assertEquals<List<JsonElement>>(changed, expected)
                assertEquals(JsonPrimitive(i), list[i], "the source is unchanged")
                assertEquals(plain(n), list)
            }
        }
    }

    @Test
    fun aJsonArrayOverTheTrieBehavesAsOneOverAPlainList() {
        for (n in sizes) {
            val trie = JsonArray(PersistentJsonList.of(plain(n)))
            val flat = JsonArray(plain(n))
            assertEquals(flat, trie)
            assertEquals(trie, flat)
            assertEquals(flat.hashCode(), trie.hashCode())
            assertEquals(flat.toString(), trie.toString())
            val text = Json.encodeToString(JsonElement.serializer(), trie)
            assertEquals(text, Json.encodeToString(JsonElement.serializer(), flat))
            assertEquals(flat, Json.decodeFromString(JsonElement.serializer(), text))
            assertSame(trie.subList(0, n), trie.subList(0, n), "the whole range is the trie")
            if (n > 1) {
                val part = trie.subList(1, n)
                assertEquals(flat.subList(1, n), part)
                assertEquals(n - 1, part.size)
            }
        }
    }

    @Test
    fun withItemPathCopiesAndPadsWithNull() {
        val flat = JsonArray(plain(40))
        val changed = flat.withItem(35) { JsonPrimitive("x") }
        assertEquals(JsonPrimitive("x"), changed[35])
        assertEquals(JsonPrimitive(34), changed[34])
        assertEquals(plain(40), flat.toList(), "the plain array is unchanged")
        val again = changed.withItem(3) { JsonPrimitive("y") }
        assertEquals(JsonPrimitive("x"), again[35])
        assertSame(again, again.withItem(3) { it }, "an equal-by-identity update returns the array")

        val padded =
            flat.withItem(45) {
                assertEquals(JsonNull, it)
                JsonPrimitive("p")
            }
        assertEquals(46, padded.size)
        assertEquals(List(5) { JsonNull }, padded.subList(40, 45).toList())
        assertEquals(JsonPrimitive("p"), padded[45])
        assertEquals(JsonArray(listOf(JsonNull)), JsonArray(emptyList()).withItem(0) { JsonNull })
        assertNotSame(flat, padded)
    }
}
