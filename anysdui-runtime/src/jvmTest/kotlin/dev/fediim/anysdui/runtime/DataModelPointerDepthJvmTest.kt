package dev.fediim.anysdui.runtime

import androidx.compose.runtime.snapshots.Snapshot
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.ValidationMode
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #711: a deep pointer must not overflow the stack. Each case asks for a 512 KB thread, the size of
 * a secondary thread on some targets; the size is a hint to the JVM, so it makes an overflow
 * likelier at these depths, not certain.
 */
class DataModelPointerDepthJvmTest {
    private val deepPointer = "/a".repeat(100_000)

    /**
     * Runs [block] on a thread of [kb] KB (512 unless a case says otherwise) and returns what it
     * threw, or null.
     */
    private fun thrownOnSmallStack(kb: Long = 512, block: () -> Unit): Throwable? {
        var thrown: Throwable? = null
        val thread =
            Thread(
                null,
                {
                    try {
                        block()
                    } catch (t: Throwable) {
                        thrown = t
                    }
                },
                "small-stack",
                kb * 1024,
            )
        thread.start()
        thread.join()
        return thrown
    }

    @Test
    fun aDeepPointerWriteIsRefusedWithoutOverflowingTheStack() {
        val model = DataModel(JsonObject(emptyMap()))
        val before = model.root
        var reason: String? = null
        assertNull(thrownOnSmallStack { reason = model.trySet(deepPointer, JsonPrimitive(1)) })
        assertTrue("more than 50 segments" in assertNotNull(reason), reason)
        assertSame(before, model.root)
    }

    @Test
    fun aDeepPointerUpdateDataModelIsReportedWithoutOverflowingTheStack() {
        for (mode in listOf(ValidationMode.STRICT, ValidationMode.LENIENT)) {
            val host = SurfaceHost(validationMode = mode)
            host.apply(CreateSurface("s"))
            val before = host.surfaces.getValue("s").dataModel.root
            assertNull(
                thrownOnSmallStack {
                    host.apply(UpdateDataModel("s", deepPointer, JsonPrimitive(1)))
                },
                "$mode",
            )
            val error = host.emittedErrors.single() as A2uiError.Validation
            assertEquals(
                Triple(A2uiError.VALIDATION_FAILED, "/path", A2uiError.DATA_WRITE_REJECTED),
                Triple(error.code, error.path, error.detailCode),
            )
            assertSame(before, host.surfaces.getValue("s").dataModel.root, "$mode")
        }
    }

    /**
     * #724: a tree as deep as writes can make it is read, compared, printed and measured on a 256
     * KB thread.
     */
    @Test
    fun aTreeAtTheBoundIsWalkedOnAQuarterMegabyteStack() {
        fun atTheBound(): DataModel {
            val model = DataModel(JsonObject(emptyMap()))
            // 49 segments and a value one level deep, then 48 and a list in a list: 50 levels each.
            assertNull(model.trySet("/a".repeat(49), JsonObject(mapOf("k" to JsonPrimitive(1)))))
            assertNull(
                model.trySet(
                    "/b".repeat(48),
                    JsonArray(listOf(JsonArray(listOf(JsonPrimitive(1))))),
                )
            )
            return model
        }
        val model = atTheBound()
        val twin = atTheBound()
        var read: JsonElement? = null
        var equal = false
        var printed = ""
        var bytes = 0L
        assertNull(
            thrownOnSmallStack(kb = 256) {
                read = model["/a".repeat(49) + "/k"]
                equal = model.root == twin.root
                printed = model.root.toString()
                bytes = encodedBytes(model.root)
                model.trySet("/a".repeat(49) + "/k", JsonPrimitive(2))
                model.delete("/b".repeat(48) + "/0/0")
            }
        )
        assertEquals(JsonPrimitive(1), read)
        assertTrue(equal)
        assertEquals(bytes, printed.length.toLong())
        assertEquals(JsonPrimitive(2), model["/a".repeat(49) + "/k"])
        assertNull(model["/b".repeat(48) + "/0/0"], "the delete removed the innermost item")
    }

    /**
     * #724: a refused write hands the held tree back without assigning it, so nothing compares it
     * level by level.
     */
    @Test
    fun aRefusedWriteDoesNotCompareTheHeldTree() {
        var chain: JsonElement = JsonPrimitive(1)
        repeat(20_000) { chain = JsonObject(mapOf("a" to chain)) }
        val model = DataModel(JsonObject(emptyMap()))
        model.reset(JsonObject(mapOf("n" to JsonPrimitive(5), "deep" to chain)))
        val before = model.root
        var reason: String? = null
        assertNull(thrownOnSmallStack(kb = 256) { reason = model.trySet("/n/x", JsonPrimitive(1)) })
        assertTrue("is not an object or list" in assertNotNull(reason), reason)
        assertSame(before, model.root)
    }

    /** #724: the same inside an explicit snapshot, where the write takes the other branch. */
    @Test
    fun aRefusedWriteInASnapshotDoesNotCompareTheHeldTree() {
        var chain: JsonElement = JsonPrimitive(1)
        repeat(20_000) { chain = JsonObject(mapOf("a" to chain)) }
        val model = DataModel(JsonObject(emptyMap()))
        model.reset(JsonObject(mapOf("n" to JsonPrimitive(5), "deep" to chain)))
        val before = model.root
        var reason: String? = null
        assertNull(
            thrownOnSmallStack(kb = 256) {
                Snapshot.withMutableSnapshot { reason = model.trySet("/n/x", JsonPrimitive(1)) }
            }
        )
        assertTrue("is not an object or list" in assertNotNull(reason), reason)
        assertSame(before, model.root)
    }

    @Test
    fun aDeepPointerDeleteOnADeepTreeChangesNothingWithoutOverflowingTheStack() {
        var tree: JsonElement = JsonPrimitive(1)
        repeat(3_000) { tree = JsonObject(mapOf("a" to tree)) }
        val model = DataModel(JsonObject(emptyMap()))
        model.reset(tree as JsonObject)
        val before = model.root
        assertNull(thrownOnSmallStack { model.delete("/a".repeat(3_000)) })
        assertSame(before, model.root)
    }

    /**
     * #707: a write refused for its size is judged by counting, not by encoding either tree. The
     * model is 256 KB and the candidate one write over it; encoding both would allocate over 1 MB.
     */
    @Test
    fun aRefusedOverLimitWriteEncodesNothing() {
        val limit = 256 * 1024
        val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        assertTrue(threads.isThreadAllocatedMemorySupported)
        assertTrue(threads.isThreadAllocatedMemoryEnabled)
        // One key holding one string, so the copy a write makes of the root map stays small.
        val model = DataModel(buildJsonObject { put("k", "a".repeat(limit - 8)) })
        assertEquals(limit.toLong(), encodedBytes(model.root))
        val before = model.root

        // Warm up: class loading, the string template of the reason, thread locals.
        assertNotNull(model.trySet("/z", JsonPrimitive("y"), limit))
        val allocatedBefore = threads.currentThreadAllocatedBytes
        val reason = model.trySet("/z", JsonPrimitive("y"), limit)
        val allocated = threads.currentThreadAllocatedBytes - allocatedBefore

        assertNotNull(reason)
        assertSame(before, model.root)
        assertTrue(allocated < 32 * 1024, "the refused call allocated $allocated bytes")
    }

    /** #707: a `createSurface` data model past the bound is dropped without walking it deep. */
    @Test
    fun aDeepCreateSurfaceDataModelIsDroppedOnAQuarterMegabyteStack() {
        var chain: JsonElement = JsonPrimitive(1)
        repeat(20_000) { chain = JsonObject(mapOf("a" to chain)) }
        val host = SurfaceHost(limits = SurfaceHostLimits.A2A.copy(maxRepaintsPerSecond = null))
        assertNull(
            thrownOnSmallStack(kb = 256) {
                host.apply(CreateSurface("s", dataModel = chain as JsonObject))
            }
        )
        assertTrue("s" in host.surfaces)
        assertEquals(0, host.surfaces.getValue("s").dataModel.root.size)
        val error = host.emittedErrors.single() as A2uiError.Validation
        assertEquals(
            Triple(A2uiError.VALIDATION_FAILED, "/dataModel", A2uiError.DATA_WRITE_REJECTED),
            Triple(error.code, error.path, error.detailCode),
        )
    }

    /**
     * #1745: an accepted write at the ceiling counts the delta and path-copies the list, so it
     * allocates little however long the list is; a full copy of 10 000 items is at least 40 KB.
     */
    @Test
    fun anAcceptedCeilingWriteAllocatesLittleOnALargeModel() {
        val limit = 256 * 1024
        val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        assertTrue(threads.isThreadAllocatedMemorySupported)
        assertTrue(threads.isThreadAllocatedMemoryEnabled)
        val items = JsonArray(List(10_000) { buildJsonObject { put("label", "Item $it") } })
        val model = DataModel(JsonObject(mapOf("items" to items)))
        assertTrue(encodedBytes(model.root) in 200_000..limit.toLong())

        // Warm up: the first write converts the list to a trie and counts the model once.
        assertNull(model.trySet("/items/1/label", JsonPrimitive("a"), limit))
        assertNull(model.trySet("/items/2/label", JsonPrimitive("a"), limit))
        val before = model.root
        val allocatedBefore = threads.currentThreadAllocatedBytes
        val reason = model.trySet("/items/7000/label", JsonPrimitive("b"), limit)
        val allocated = threads.currentThreadAllocatedBytes - allocatedBefore

        assertNull(reason)
        assertEquals(JsonPrimitive("b"), model["/items/7000/label"])
        assertTrue(model.root !== before)
        assertTrue(allocated < 16 * 1024, "the accepted call allocated $allocated bytes")
    }
}
