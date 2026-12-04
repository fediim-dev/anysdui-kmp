package dev.fediim.anysdui.runtime.conformance

import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import dev.fediim.anysdui.runtime.DataModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * Runs `data_model` cases against [DataModel].
 *
 * Each watched path is observed the way code outside composition observes Compose state: a
 * [snapshotFlow] over [DataModel.derived], counting emissions after global snapshot apply
 * notifications. That is the model's real notification mechanism, not a before/after value diff.
 * Rewriting an equal value notifies nobody, because `root`'s structural equality policy records no
 * change and `snapshotFlow` emits only distinct values; that is what a Compose consumer observes.
 *
 * [Invariant] `dispose` cancels every observer, standing in for upstream's observer detach.
 * [Invariant] A write `DataModel.set` refuses throws, and a `get` step reads through
 * `DataModel.getOrThrow`, which throws for a forbidden path segment; the step observes either as a
 * `DataError` carrying the message. [Invariant] `mutate_input` edits only the record of the last
 * `set` value: [JsonElement] is immutable, so the model cannot change, and the op fails
 * only on a path that does not fit that record.
 */
object DataModelAdapter {

    private val SUPPORTED_STEP_KEYS =
        setOf(
            "op",
            "path",
            "value",
            "expect",
            "expect_absent",
            "expect_type",
            "expect_notified",
            "expect_values",
            "expect_error",
        )

    private class Watcher(val path: String, model: DataModel, scope: CoroutineScope) {
        val state = model.derived(path)
        var count = 0
        val job: Job =
            scope.launch(Dispatchers.Unconfined) {
                snapshotFlow { state.value }.collect { count++ }
            }
    }

    /** The value the last `set` step was given, which `mutate_input` edits. */
    private class InputRecord(var value: JsonElement? = null)

    fun run(case: ConformanceCase): CaseOutcome = runBlocking {
        val raw = case.raw
        val initial = raw["initial"] ?: JsonObject(emptyMap())
        ensure(initial is JsonObject) {
            "a non-object initial root ($initial) cannot be expressed: DataModel's root is a JsonObject"
        }
        val model = DataModel(initial as JsonObject)
        val input = InputRecord()
        val watchers =
            (raw["watch"] as? JsonArray).orEmpty().map {
                Watcher((it as JsonPrimitive).content, model, this)
            }
        settle()
        try {
            for ((index, element) in (raw["steps"] as JsonArray).withIndex()) {
                val step = element.jsonObject
                val op = (step["op"] as JsonPrimitive).content
                val label = "step $index ($op)"
                val unknown = step.keys - SUPPORTED_STEP_KEYS
                ensure(unknown.isEmpty()) { "$label: keys $unknown cannot be verified" }
                watchers.forEach { it.count = 0 }

                val expectedError = step["expect_error"]
                if (expectedError != null) {
                    val raised =
                        try {
                            applyOp(model, step, watchers, input, label)
                            emptyList()
                        } catch (e: CaseFailure) {
                            throw e
                        } catch (e: Exception) {
                            listOf(
                                ObservedError(
                                    "DataError",
                                    null,
                                    e.message ?: e::class.simpleName.orEmpty(),
                                )
                            )
                        }
                    ErrorExpectation.mismatch(expectedError, raised)?.let {
                        throw CaseFailure("$label: $it")
                    }
                    continue
                }

                applyOp(model, step, watchers, input, label)
                settle()
                (step["expect_notified"] as? JsonArray)?.let { expected ->
                    val want = expected.map { (it as JsonPrimitive).content }.sorted()
                    val got = watchers.flatMap { w -> List(w.count) { w.path } }.sorted()
                    ensure(got == want) { "$label: notified $got, expected $want" }
                }
                (step["expect_values"] as? JsonObject)?.forEach { (path, value) ->
                    val watcher =
                        watchers.firstOrNull { it.path == path }
                            ?: throw CaseFailure("$label: $path is not watched")
                    ensure(JsonCompare.equal(watcher.state.value, value)) {
                        "$label: $path holds ${watcher.state.value}, expected $value"
                    }
                }
            }
            CaseOutcome.Pass()
        } finally {
            watchers.forEach { it.job.cancel() }
        }
    }

    /**
     * Edits the caller's own record of the last `set` value, as upstream's `_mutate_in_place` does.
     * [JsonElement] is immutable, so the edit cannot reach the model: the op passes
     * unless the path is wrong for the record. No record or an empty [path] does nothing; each
     * intermediate segment must exist; the final segment assigns into an object (a new key too) or
     * an in-range list index, and does nothing to a primitive.
     */
    private fun mutateInput(record: JsonElement?, path: String, label: String) {
        if (record == null || path.isEmpty()) return
        val segments =
            path.removePrefix("/").split('/').map { it.replace("~1", "/").replace("~0", "~") }
        var current: JsonElement = record
        for (segment in segments.dropLast(1)) {
            current =
                when (val node = current) {
                    is JsonObject -> node[segment]
                    is JsonArray -> segment.toIntOrNull()?.let { node.getOrNull(it) }
                    else -> null
                } ?: throw CaseFailure("$label: $path has no segment '$segment' in the input")
        }
        val last = segments.last()
        val node = current
        if (node is JsonArray) {
            ensure(last.toIntOrNull() in node.indices) {
                "$label: $path index '$last' is out of range in the input"
            }
        }
    }

    private fun applyOp(
        model: DataModel,
        step: JsonObject,
        watchers: List<Watcher>,
        input: InputRecord,
        label: String,
    ) {
        val path = (step["path"] as? JsonPrimitive)?.content
        when ((step["op"] as JsonPrimitive).content) {
            "get" -> {
                val actual = model.getOrThrow(path ?: throw CaseFailure("$label has no path"))
                val absent = actual == null || actual is JsonNull
                if ((step["expect_absent"] as? JsonPrimitive)?.content == "true") {
                    ensure(absent) { "$label: $path holds $actual, expected absent" }
                }
                (step["expect_type"] as? JsonPrimitive)?.content?.let { type ->
                    val ok = if (type == "list") actual is JsonArray else actual is JsonObject
                    ensure(ok) { "$label: $path holds $actual, expected a $type" }
                }
                if ("expect" in step) {
                    ensure(JsonCompare.equal(actual, step.getValue("expect"))) {
                        "$label: $path holds $actual, expected ${step["expect"]}"
                    }
                }
            }
            "set" -> {
                val value = step["value"] ?: JsonNull
                model[path ?: throw CaseFailure("$label has no path")] = value
                input.value = value
            }
            "mutate_input" -> mutateInput(input.value, path.orEmpty(), label)
            "delete" -> model.delete(path ?: throw CaseFailure("$label has no path"))
            "dispose" -> watchers.forEach { it.job.cancel() }
            else -> throw CaseFailure("$label: unknown op")
        }
    }

    /** Publishes global state writes to apply observers and lets the unconfined collectors run. */
    private suspend fun settle() {
        Snapshot.sendApplyNotifications()
        repeat(3) { yield() }
    }

    private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
}
