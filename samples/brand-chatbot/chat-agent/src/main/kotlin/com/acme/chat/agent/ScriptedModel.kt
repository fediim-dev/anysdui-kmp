package com.acme.chat.agent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * A model that needs no network: it answers by the last user turn, with a different UI each time.
 *
 * A greeting gets text and quick replies; a question about shoes gets a product card; the action
 * turn `User tapped "buy" {"sku":...}` gets an order status and a delivery note field. Every answer
 * creates one surface, `m<number of turns>`, so ids never repeat.
 */
fun scriptedModel(): ChatModel = { _, turns ->
    val last = turns.last().text
    val surfaceId = "m${turns.size}"
    when {
        last.startsWith("User tapped \"buy\"") -> orderReply(surfaceId, skuOf(last))
        last.contains("shoe", ignoreCase = true) -> productReply(surfaceId)
        else -> greetingReply(surfaceId)
    }
}

private fun skuOf(actionTurn: String): String =
    (Json.parseToJsonElement(actionTurn.substringAfter("\" ")) as JsonObject)["sku"]
        ?.jsonPrimitive
        ?.content ?: "unknown"

private fun surface(surfaceId: String, components: String, dataModel: String? = null): String =
    buildString {
        append("<a2ui-json>\n[\n")
        append(
            """{"version": "1.0", "createSurface": {"surfaceId": "$surfaceId", "catalogId": "$BRAND_CATALOG_ID"}},"""
        )
        append("\n")
        append(
            """{"version": "1.0", "updateComponents": {"surfaceId": "$surfaceId", "components": [$components]}}"""
        )
        if (dataModel != null) {
            append(",\n")
            append(
                """{"version": "1.0", "updateDataModel": {"surfaceId": "$surfaceId", "path": "/", "value": $dataModel}}"""
            )
        }
        append("\n]\n</a2ui-json>")
    }

private fun greetingReply(surfaceId: String): String =
    "Hi, I'm the Acme shop assistant. What are you looking for today?\n\n" +
        surface(
            surfaceId,
            """
            {"id": "root", "component": "AcmeQuickReplies", "content": ["shoes_button", "hello_button"]},
            {"id": "shoes_button", "component": "AcmeButton", "onClick": {"event": {"name": "reply", "context": {"text": "Do you have running shoes?"}}}, "content": ["shoes_label"]},
            {"id": "shoes_label", "component": "AcmeText", "text": "Running shoes"},
            {"id": "hello_button", "component": "AcmeButton", "onClick": {"event": {"name": "reply", "context": {"text": "What else do you sell?"}}}, "content": ["hello_label"]},
            {"id": "hello_label", "component": "AcmeText", "text": "Browse"}
            """
                .trimIndent(),
        )

private fun productReply(surfaceId: String): String =
    "Yes! Our Trail Runner is the one I would pick.\n\n" +
        surface(
            surfaceId,
            """
            {"id": "root", "component": "AcmeCard", "content": ["header_icon", "intro", "divider", "product"]},
            {"id": "header_icon", "component": "AcmeIcon", "icon": {"type": "icon", "value": "cart"}, "tint": {"type": "color", "value": "primary"}},
            {"id": "intro", "component": "AcmeText", "text": "Light, grippy, and made for muddy mornings.", "color": {"type": "color", "value": "muted"}, "style": {"type": "typography", "value": "caption"}, "modifier": [{"type": "padding", "vertical": 4}]},
            {"id": "divider", "@catalogId": "$BASIC_CATALOG_ID", "component": "Divider"},
            {"id": "product", "component": "AcmeProductCard", "title": "Trail Runner", "price": "89 EUR", "buyLabel": "Buy", "onBuy": {"event": {"name": "buy", "context": {"sku": "trail-runner"}}}}
            """
                .trimIndent(),
        )

private fun orderReply(surfaceId: String, sku: String): String =
    "Done, your order for $sku is placed. Want to leave a note for the courier?\n\n" +
        surface(
            surfaceId,
            """
            {"id": "root", "component": "AcmeCard", "content": ["status", "summary", "note"]},
            {"id": "status", "component": "AcmeOrderStatus", "orderId": "A-1001-$sku", "status": "placed"},
            {"id": "summary", "component": "AcmeText", "text": {"@call": "formatString", "args": {"value": "Order ${'$'}{/orderId} - note: ${'$'}{/note}"}}, "style": {"type": "typography", "value": "caption"}, "color": {"type": "color", "value": "muted"}},
            {"id": "note", "component": "AcmeTextField", "label": "Delivery note", "value": {"@path": "/note"}, "@checks": [{"condition": {"@call": "required", "args": {"value": {"@path": "/note"}}}, "message": "Add a delivery note"}]}
            """
                .trimIndent(),
            dataModel = """{"orderId": "A-1001-$sku", "note": ""}""",
        )
