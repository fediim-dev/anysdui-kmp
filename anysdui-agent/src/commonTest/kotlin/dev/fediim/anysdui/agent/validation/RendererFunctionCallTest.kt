package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CallRendererFunction
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.FunctionInvocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class RendererFunctionCallTest {
    private fun session() = validator(functionsCatalog, otherFunctionsCatalog, basicCatalog)

    private fun obj(vararg entries: Pair<String, JsonElement>) = JsonObject(mapOf(*entries))

    private fun str(text: String) = JsonPrimitive(text)

    private fun nestedCall(
        name: String,
        vararg more: Pair<String, JsonElement>,
    ) = obj("@call" to str(name), *more)

    private fun call(
        function: String,
        args: JsonObject = obj(),
        catalogId: String = FUNCTIONS,
        surfaceId: String? = null,
    ) = CallRendererFunction("c1", FunctionInvocation(function, catalogId, args), surfaceId)

    private fun valueCall(value: JsonElement, surfaceId: String? = null) =
        call("record", obj("value" to value), surfaceId = surfaceId)

    private fun refusal(vararg messages: CallRendererFunction): String {
        val errors = session().validate(messages.toList())
        assertEquals(1, errors.size, errors.toString())
        return (errors.single() as A2uiError.Validation).message
    }

    private fun assertRefusedWith(text: String, vararg messages: CallRendererFunction) {
        val message = refusal(*messages)
        assertTrue(text in message, "'$text' is not in '$message'")
    }

    @Test
    fun theTopLevelCallIsHeldToTheCatalog() {
        assertRefusedWith("rendererOnly", call("fmt"))
        assertRefusedWith("castSpell", call("castSpell"))
        assertRefusedWith("test/missing", call("notify", catalogId = "test/missing"))
        assertRefusedWith(
            "volume",
            call("notify", obj("message" to str("x"), "volume" to str("1"))),
        )
        val activation =
            validator(activationCatalog).validate(listOf(call("tap", catalogId = ACTIVATION)))
        assertEquals(1, activation.size, activation.toString())
        assertTrue("user activation" in (activation.single() as A2uiError.Validation).message)
    }

    @Test
    fun aSurfaceTheCallsBlockDeletedEarlierOrCreatesLaterDoesNotExist() {
        val create = create("s1", catalogId = FUNCTIONS)
        val deleted =
            session()
                .validate(listOf(create, DeleteSurface("s1"), call("notify", surfaceId = "s1")))
        val later = session().validate(listOf(call("notify", surfaceId = "s1"), create))
        for (errors in listOf(deleted, later)) {
            assertEquals(1, errors.size, errors.toString())
            assertTrue("does not exist" in (errors.single() as A2uiError.Validation).message)
        }
    }

    @Test
    fun aNestedCallIsHeldToTheRulesOfTheRenderer() {
        assertRefusedWith("summonDragon", valueCall(obj("@call" to nestedCall("summonDragon"))))
        assertRefusedWith("@bogus", valueCall(obj("inner" to obj("@bogus" to JsonPrimitive(1)))))
        assertRefusedWith(
            "bogus",
            valueCall(
                nestedCall(
                    "notify",
                    "args" to obj("message" to str("x")),
                    "bogus" to JsonPrimitive(1),
                )
            ),
        )
        assertRefusedWith("catalogId", valueCall(nestedCall("notify", "catalogId" to JsonNull)))
        assertRefusedWith("args", valueCall(nestedCall("@index", "args" to JsonNull)))
        assertRefusedWith("@index", valueCall(nestedCall("@index")))
        assertRefusedWith("rendererOnly", valueCall(nestedCall("fmt")))
        assertRefusedWith("rendererOnly", valueCall(nestedCall("open")))
        val activation =
            validator(functionsCatalog, activationCatalog)
                .validate(listOf(valueCall(nestedCall("tap", "catalogId" to str(ACTIVATION)))))
        assertEquals(1, activation.size, activation.toString())
        assertTrue("user activation" in (activation.single() as A2uiError.Validation).message)
        assertRefusedWith(
            "volume",
            valueCall(nestedCall("notify", "args" to obj("volume" to str("1")))),
        )
        assertRefusedWith(
            "test/missing",
            valueCall(nestedCall("notify", "catalogId" to str("test/missing"))),
        )
        assertRefusedWith("@path", valueCall(obj("@path" to JsonPrimitive(5))))
        assertRefusedWith(
            "bogus",
            valueCall(obj("@path" to str("/x"), "bogus" to JsonPrimitive(1))),
        )
        assertRefusedWith(
            "bogus",
            valueCall(obj("@call" to str("notify"), "bogus" to JsonPrimitive(1))),
        )
        assertRefusedWith("both", valueCall(obj("@path" to str("/x"), "@call" to str("notify"))))
    }

    @Test
    fun aNestedCallWithNoCatalogUsesTheDefaultOfTheSurfaceTheCallNames() {
        val v = session()
        assertEquals(emptyList(), v.validate(listOf(create("s1", catalogId = FUNCTIONS))))
        assertEquals(
            emptyList(),
            v.validate(
                listOf(valueCall(nestedCall("notify", "args" to obj("message" to str("x"))), "s1"))
            ),
        )
        val noDefault = session()
        noDefault.validate(
            listOf(
                create("s2", card("root", "a").inCatalog(), text("a").inCatalog(), catalogId = null)
            )
        )
        val errors = noDefault.validate(listOf(valueCall(nestedCall("notify"), "s2")))
        assertTrue(
            "default catalog" in (errors.single() as A2uiError.Validation).message,
            errors.toString(),
        )
    }

    @Test
    fun acceptedCallsPass() {
        val v = session()
        listOf(
                call("notify", obj("message" to str("Saved"))),
                call("peek"),
                valueCall(nestedCall("notify", "args" to obj("message" to str("x")))),
                valueCall(nestedCall("peek")),
                valueCall(nestedCall("ping", "catalogId" to str(OTHER_FUNCTIONS))),
                valueCall(obj("@@x" to JsonPrimitive(1))),
                valueCall(obj("@path" to str("/x"))),
                call("notify", obj("message" to str("x")), surfaceId = "never-named-before"),
                // a nested call on a surface not held names no catalog: not refused on a guess
                valueCall(nestedCall("ping"), "elsewhere"),
            )
            .forEach { assertEquals(emptyList(), v.validate(listOf(it)), it.toString()) }
        assertEquals(emptyList(), v.validate(listOf(create("s1", catalogId = FUNCTIONS))))
        assertEquals(emptyList(), v.validate(listOf(call("notify", surfaceId = "s1"))))
        // a delete that comes after the call does not refuse it
        assertEquals(
            emptyList(),
            session().validate(listOf(call("notify", surfaceId = "s9"), DeleteSurface("s9"))),
        )
    }

    @Test
    fun aVeryDeepArgumentIsWalkedWithoutRecursion() {
        var value: JsonElement = obj("@bogus" to JsonPrimitive(1))
        repeat(100_000) { value = obj("n" to value) }
        val errors = session().validate(listOf(valueCall(value)))
        assertNotNull(errors.singleOrNull(), errors.toString())
        assertTrue("@bogus" in (errors.single() as A2uiError.Validation).message)
    }
}
