package com.acme.chat.agent

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The android wrapper and the KMP source module must serve one catalog id and one vocabulary. */
class CatalogVariantsTest {
    private fun catalog(property: String, kspTask: String): JsonObject =
        Json.parseToJsonElement(readFile(systemProperty(property), kspTask)).jsonObject

    private val android = catalog("acme.catalog.android", ":acme-sdui-android:kspDebugKotlin")
    private val kmp = catalog("acme.catalog.kmp", ":acme-sdui-kmp:kspCommonMainKotlinMetadata")

    private fun JsonObject.components(): JsonObject = getValue("components").jsonObject

    private fun JsonObject.properties(component: String): Set<String> =
        components()
            .getValue(component)
            .jsonObject
            .getValue("allOf")
            .jsonArray
            .last()
            .jsonObject
            .getValue("properties")
            .jsonObject
            .keys

    @Test
    fun bothVariantsServeTheSameCatalogId() {
        assertEquals("urn:acme:brand:1.0.0", android.getValue("catalogId").jsonPrimitive.content)
        assertEquals(android.getValue("catalogId"), kmp.getValue("catalogId"))
    }

    @Test
    fun bothVariantsServeTheSameComponents() {
        val expected =
            setOf(
                "AcmeText",
                "AcmeIcon",
                "AcmeCard",
                "AcmeButton",
                "AcmeQuickReplies",
                "AcmeProductCard",
                "AcmeOrderStatus",
                "AcmeTextField",
            )
        assertEquals(expected, android.components().keys)
        assertEquals(expected, kmp.components().keys)
    }

    @Test
    fun bothVariantsServeTheSamePropertiesPerComponent() {
        android.components().keys.forEach { component ->
            assertEquals(android.properties(component), kmp.properties(component), component)
        }
    }
}
