package dev.fediim.anysdui.protocol

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * The renderer platform a client names in the `anysduiPlatform` hint: a top-level key of the
 * WebSocket `hello` frame and of an A2A `message.metadata`. [wireValue] is the exact lowercase
 * string on the wire.
 */
enum class AnysduiPlatform(val wireValue: String) {
    ANDROID("android"),
    IOS("ios"),
    DESKTOP("desktop"),
    WEB("web");

    companion object {
        /** The key that carries the hint. */
        const val KEY = "anysduiPlatform"

        /**
         * The platform whose [wireValue] equals [element], matched exactly and case-sensitively, or
         * null for anything else: absent, JSON null, a non-string, an unknown or differently cased
         * string, a string of any length. [Invariant] Never throws. The value is an untrusted hint:
         * the result keeps only the matched constant, and callers must not echo the raw input into
         * a log, an error or a prompt.
         */
        fun fromJson(element: JsonElement?): AnysduiPlatform? {
            val primitive = element as? JsonPrimitive ?: return null
            if (!primitive.isString) return null
            return entries.firstOrNull { it.wireValue == primitive.content }
        }
    }
}
