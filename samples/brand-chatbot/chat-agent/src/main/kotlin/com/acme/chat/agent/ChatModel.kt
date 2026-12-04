package com.acme.chat.agent

enum class Role {
    User,
    Assistant,
}

data class ChatTurn(val role: Role, val text: String)

/**
 * Answers one chat turn: the raw text a model writes for [systemPrompt] and the conversation so
 * far, whose last turn is a user turn. The text holds prose and `<a2ui-json>` blocks, as the prompt
 * snippet of the agent SDK asks.
 */
typealias ChatModel = suspend (systemPrompt: String, turns: List<ChatTurn>) -> String

/** The id both design-system variants generate (KSP `anysdui.catalogId` + `libraryVersion`). */
internal const val BRAND_CATALOG_ID = "urn:acme:brand:1.0.0"

/** The upstream A2UI v1.0 basic catalog id, mixed in for standard layout dividers. */
internal const val BASIC_CATALOG_ID =
    "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"
