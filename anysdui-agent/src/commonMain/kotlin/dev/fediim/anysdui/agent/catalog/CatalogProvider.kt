package dev.fediim.anysdui.agent.catalog

import dev.fediim.anysdui.validation.catalog.RcCatalog

/**
 * Turns a catalog document into an [RcCatalog] the agent can negotiate, prompt with and validate
 * against.
 *
 * A provider's catalog id and protocol version are each a default and an assertion: used when the
 * document states none, and required to agree when it states one (upstream agent blueprint §3.F).
 * [Invariant] Every failure of [load] is an [A2uiCatalogException], whatever caused it.
 */
fun interface CatalogProvider {
    fun load(): RcCatalog
}

/**
 * The one refusal the SDK raises for a catalog or for renderer capabilities it cannot use.
 *
 * [Invariant] Takes no cause, and its message quotes untrusted text only sanitised and cut
 * (RFC-0008 §10.2 row 12), so it is safe to log.
 */
class A2uiCatalogException(message: String) : IllegalArgumentException(message)
