package dev.fediim.anysdui.agent.a2a

import dev.fediim.anysdui.a2a.model.MessageV10
import dev.fediim.anysdui.a2a.model.RoleV10
import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.processor.A2uiGenerator
import dev.fediim.anysdui.agent.processor.A2uiRequestProcessor

// The "Over A2A" block of docs/agent-sdk/index.md, compiled here and run by A2aRoundTripTest.
// GuideSnippetSourceTest (in anysdui-agent) fails when the guide's block is not in this file line
// for line.

// Once per A2A context. Throws A2uiCatalogException when the message carries no A2UI capabilities:
// answer such a client in text, and never fall back to all registered catalogs.
fun sessionForA2a(
    generator: A2uiGenerator,
    firstMessage: MessageV10,
    limits: AgentLimits = AgentLimits(),
): A2uiRequestProcessor =
    generator.createProcessor(rendererCapabilitiesFromA2aMetadata(firstMessage.metadata, limits))

fun replyOverA2a(
    session: A2uiRequestProcessor,
    modelResponse: String,
    messageId: String,
): MessageV10 =
    MessageV10(
        messageId = messageId,
        role = RoleV10.ROLE_AGENT,
        // Parsed and checked first; then text parts and one data part per A2UI block, in order.
        parts = session.parseResponse(modelResponse).toA2aPartsV10(),
    )
