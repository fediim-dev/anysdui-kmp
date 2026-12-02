package dev.fediim.anysdui.transport.ktor

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.runtime.undecodableFrameError
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import dev.fediim.anysdui.validation.exceedsJsonDepth

/**
 * A frame refused by [exceedsJsonDepth]; it takes the decode-failure path without being decoded.
 */
internal class FrameTooDeepException : Exception(FRAME_TOO_DEEP)

internal const val FRAME_TOO_DEEP = "Frame JSON is nested deeper than $MAX_JSON_DEPTH levels"

/**
 * The error [WebSocketTransport] reports for a frame [text] that failed with [e]: MALFORMED_FRAME
 * for a too-deep frame, otherwise [undecodableFrameError].
 */
internal fun decodeFailureError(text: String, e: Exception): A2uiError =
    if (e is FrameTooDeepException) {
        A2uiError.Surface("MALFORMED_FRAME", FRAME_TOO_DEEP, "global")
    } else {
        undecodableFrameError(text, e)
    }
