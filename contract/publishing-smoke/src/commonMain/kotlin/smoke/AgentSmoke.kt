package smoke

import dev.fediim.anysdui.agent.processor.A2uiGenerator
import dev.fediim.anysdui.agent.processor.CatalogConfig
import dev.fediim.anysdui.validation.catalog.RcCatalog

// Compiles only if the published dev.fediim:anysdui-agent resolves for this target and its public
// API is
// usable from a consumer build. That its POM lists anysdui-validation and the protocol at compile
// scope, and no
// runtime and no Compose, is checked in verify-publication.sh: the foundation catalog brings all of
// them here.
internal fun agentGenerator(catalog: RcCatalog): A2uiGenerator =
    A2uiGenerator(listOf(CatalogConfig(catalog)))
