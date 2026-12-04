package smoke

// Must NOT compile: `diagnosticText` is marked for AnySDUI's own modules, and this build has not
// opted in
// (RFC-0009 §6). verify-publication.sh runs compileOptInNegativeKotlinJvm and requires exactly this
// one error.
fun unoptedCall(): String = dev.fediim.anysdui.runtime.diagnosticText("x")
