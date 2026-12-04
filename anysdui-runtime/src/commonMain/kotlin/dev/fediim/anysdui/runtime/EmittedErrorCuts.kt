@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.MAX_ECHOED_ID_LENGTH
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.validation.MAX_ERROR_PATH_CHARS
import dev.fediim.anysdui.validation.validation.cutPath

/**
 * This error as [SurfaceHost.emittedErrors] keeps it: an id over [MAX_ECHOED_ID_LENGTH] characters
 * is cut as [echoedId] cuts it, and a [A2uiError.Validation.path] over [MAX_ERROR_PATH_CHARS]
 * characters as [cutPath] cuts it, so that 256 kept errors do not hold 256 inbound ids or keys of
 * any size. An error whose id and path are within the bounds is returned as it is, control
 * characters included. [Invariant] The error sent to the agent is not this copy; it keeps its path
 * whole, which the agent needs to find the key.
 */
internal fun A2uiError.withCutIds(): A2uiError =
    when (this) {
        is A2uiError.Surface ->
            if (surfaceId.length <= MAX_ECHOED_ID_LENGTH) this
            else copy(surfaceId = echoedId(surfaceId)!!)
        is A2uiError.Validation -> {
            val idTooLong = surfaceId.length > MAX_ECHOED_ID_LENGTH
            val pathTooLong = path.length > MAX_ERROR_PATH_CHARS
            if (!idTooLong && !pathTooLong) this
            else
                copy(
                    surfaceId = if (idTooLong) echoedId(surfaceId)!! else surfaceId,
                    path = cutPath(path),
                )
        }
        is A2uiError.FunctionCall ->
            if (functionCallId.length <= MAX_ECHOED_ID_LENGTH) this
            else copy(functionCallId = echoedId(functionCallId)!!)
    }
