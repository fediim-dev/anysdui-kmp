package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.ValidationMode

/**
 * Bounds on what an agent can build up on a [SurfaceHost] (RFC-0004 B.8). `null` means no limit.
 *
 * [Invariant] A [SurfaceHost] enforces [DEFAULT] unless told otherwise. `SurfaceHostLimits()` sets
 * every field to `null` and is the explicit unlimited opt-in, unsafe for an untrusted agent.
 *
 * [Invariant] A message over a limit is refused whole, in every [ValidationMode], with an error for
 * the agent, and leaves the host as it was. [Invariant] [maxDataModelBytes] judges agent writes
 * (`createSurface`, `updateDataModel`) only; a component's own write is not checked, and while the
 * model is over the limit an agent write is accepted only if it shrinks it.
 *
 * @property maxComponentsPerSurface Components one surface may hold, counted by id as sent, before
 *   validation; one message may carry at most this many entries. A playground host leaves it unset,
 *   or sets it with headroom above the server's `PLAYGROUND_MAX_COMPONENTS` (RFC-0012 §10): the
 *   host counts every id it has held on the surface cumulatively, so a layout edit that swaps ids
 *   can exceed a cap equal to the server's, which counts the current canvas. It is host
 *   configuration, never a wire message; the payload and frame limits of the transport match the
 *   server's.
 * @property maxSurfaces Surfaces the host may hold; a `createSurface` beyond it gets
 *   [SurfaceHost.SURFACE_LIMIT_EXCEEDED].
 * @property maxDataModelBytes Size of one surface's data model as compact JSON in UTF-8 bytes,
 *   counted without encoding; a lone surrogate counts 3 bytes.
 * @property maxRepaintsPerSecond Times a second a surface publishes what an agent changed to the
 *   component tree and data model Compose reads; the window is `ceil(1000 / n)` ms, with a leading
 *   and a trailing publication. Every message is still applied at once; see [SurfaceHost.apply].
 * @throws IllegalArgumentException for a limit below 1.
 */
public data class SurfaceHostLimits(
    val maxComponentsPerSurface: Int? = null,
    val maxSurfaces: Int? = null,
    val maxDataModelBytes: Int? = null,
    val maxRepaintsPerSecond: Int? = null,
) {
    init {
        require(
            listOfNotNull(
                    maxComponentsPerSurface,
                    maxSurfaces,
                    maxDataModelBytes,
                    maxRepaintsPerSecond,
                )
                .all { it >= 1 }
        ) {
            "a limit must be at least 1"
        }
    }

    public companion object {
        /**
         * What a [SurfaceHost] enforces when given no limits: 200 components per surface, 16
         * surfaces and 256 KB of data model, with no repaint throttle.
         *
         * [Invariant] Not throttled, so [SurfaceState.components] and [SurfaceState.dataModel] show
         * every applied message at once. Unlimited (`SurfaceHostLimits()`) is an explicit opt-in,
         * unsafe for an untrusted agent.
         */
        public val DEFAULT: SurfaceHostLimits =
            SurfaceHostLimits(
                maxComponentsPerSurface = 200,
                maxSurfaces = 16,
                maxDataModelBytes = 256 * 1024,
            )

        /**
         * The RFC-0004 B.8 bounds for a host fed by an A2A agent: 200 components, 16 surfaces, 256
         * KB of data model, and 10 repaints a second per surface.
         */
        public val A2A: SurfaceHostLimits = DEFAULT.copy(maxRepaintsPerSecond = 10)
    }
}
