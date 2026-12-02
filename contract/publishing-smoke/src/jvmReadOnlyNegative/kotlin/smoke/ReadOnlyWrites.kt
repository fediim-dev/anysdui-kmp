// This file must NOT compile (#1738). A consumer sees the snapshot collections of SurfaceHost and
// SurfaceState read-only and cannot set a state's host; verify-publication.sh expects one error on
// each of the four write lines below, so keep them on separate lines and add no other error.
package smoke

import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.SurfaceState

fun writeReadOnlyMembers(host: SurfaceHost, state: SurfaceState) {
    host.surfaces["x"] = state

    host.emittedErrors.add(host.emittedErrors.first())

    state.components["x"] = state.components.getValue("root")

    state.host = null
}
