package dev.fediim.anysdui.validation

/**
 * Signals that an SDUI property value or theme reference token failed decoding.
 *
 * [Invariant] Preserves the target type and input token for error diagnostics. [Anti-Pattern] Do
 * not let this escape composition — catch inside the decode step and render `RenderErrorComponent`.
 */
open class SduiDecodeException(
    val type: String,
    val token: String,
    val allowed: String? = null,
    message: String =
        "Failed to decode SDUI $type reference token: '$token'" +
            (allowed?.let { ". Expected one of: [$it]" } ?: ""),
) : RuntimeException(message) {
    constructor(type: String, message: String) : this(type, "", null, message)

    constructor(message: String) : this("generic", "", null, message)
}
