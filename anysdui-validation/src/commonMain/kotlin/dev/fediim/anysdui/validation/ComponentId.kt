package dev.fediim.anysdui.validation

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The id the runtime stores [component] under: the content of its `id` entry when that is any JSON
 * primitive. A number `7` gives "7", `true` gives "true" and JSON `null` gives "null". Returns null
 * when `id` is missing, an object or an array.
 *
 * [Invariant] Storage, integrity, limits and validation all read component ids through this
 * function, so they agree on which component an id names. `ComponentIdReadGuardTest` fails on any
 * other raw read of a component id from a JSON object in the runtime and validation main sources.
 * [Anti-Pattern] Narrowing it to strings here: a string-only check beside any-primitive storage is
 * the defect.
 */
@AnysduiInternalApi
fun componentIdOf(component: JsonObject): String? = (component["id"] as? JsonPrimitive)?.content
