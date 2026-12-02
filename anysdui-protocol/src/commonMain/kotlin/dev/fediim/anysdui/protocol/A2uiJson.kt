package dev.fediim.anysdui.protocol

import kotlinx.serialization.json.Json

/**
 * Media type of an A2UI v1.0 message, for transports that label their payloads (for example an A2A
 * data part).
 */
const val A2UI_MEDIA_TYPE: String = "application/a2ui+json"

/**
 * Shared, canonical [Json] configuration for A2UI v1.0 wire encoding and decoding.
 *
 * Configured with:
 * - `explicitNulls = false`: omits `null` fields (e.g. `dataModel = null`, `userMessage = null`,
 *   `components = null`) to conform to A2UI v1.0 schemas where nulls are rejected.
 * - `ignoreUnknownKeys = false`: rejects unrecognized keys on decoding to enforce protocol
 *   conformance.
 * - `encodeDefaults = true`: encodes default values (e.g. `sendDataModel = false`, an empty
 *   `action.context`).
 * - `prettyPrint = false`: compact wire format.
 */
val A2uiJson: Json = Json {
    explicitNulls = false
    ignoreUnknownKeys = false
    encodeDefaults = true
    prettyPrint = false
}

/**
 * Human-readable, pretty-printing variant of [A2uiJson] for test fixtures, debugging, and file
 * export.
 */
val A2uiPrettyJson: Json = Json {
    explicitNulls = false
    ignoreUnknownKeys = false
    encodeDefaults = true
    prettyPrint = true
}
