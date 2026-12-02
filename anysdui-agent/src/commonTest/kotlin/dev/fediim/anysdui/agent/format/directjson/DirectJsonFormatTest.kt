package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.validation.basicCatalog
import dev.fediim.anysdui.protocol.DeleteSurface
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

class DirectJsonFormatTest {
    @Test
    fun theFactorysOptionsReachThePromptAndTheParser() {
        val format =
            DirectJsonFormatFactory(
                    allowedMessages = listOf("deleteSurface"),
                    progressiveKeys = setOf("value"),
                )
                .createFormat(
                    listOf(basicCatalog),
                    listOf(listOf(DeleteSurface("example-surface"))),
                )
        val snippet = format.promptGenerator.generate()
        assertTrue(
            "Column" in snippet && "example-surface" in snippet && "- deleteSurface " in snippet,
            snippet,
        )
        assertFalse("updateComponents" in snippet)
        // The parser got the progressive key: an unfinished value comes back early.
        val head = """[{"version":"1.0","updateDataModel":{"surfaceId":"s","path":"/x","value":"""
        assertTrue(format.createParser().parseChunk("$OPEN$head\"Hel").isNotEmpty())
    }

    @Test
    fun theDefaultFactoryDescribesACommonTypeUnderAQuotedHeading() {
        val snippet =
            DirectJsonFormatFactory().createFormat(listOf(basicCatalog)).promptGenerator.generate()
        assertTrue("\n- \"DynamicString\": " in snippet, snippet)
        assertFalse("DynamicString (external type)" in snippet, snippet)
    }

    @Test
    fun aFactoryGivenNoDocumentsNamesTheCommonTypeExternal() {
        val snippet =
            DirectJsonFormatFactory(referencedDocuments = emptyMap())
                .createFormat(listOf(basicCatalog))
                .promptGenerator
                .generate()
        assertTrue("DynamicString (external type)" in snippet, snippet)
        assertFalse("- \"DynamicString\": " in snippet, snippet)
    }

    @Test
    fun everyCallMakesANewParser() {
        val format = DirectJsonFormatFactory().createFormat(listOf(basicCatalog))
        assertNotSame(format.createParser(), format.createParser())
    }

    @Test
    fun anAllowListThePromptRefusesIsRefusedWhenTheFormatIsMade() {
        assertFailsWith<IllegalArgumentException> {
            DirectJsonFormatFactory(allowedMessages = emptyList())
                .createFormat(listOf(basicCatalog))
        }
    }
}
