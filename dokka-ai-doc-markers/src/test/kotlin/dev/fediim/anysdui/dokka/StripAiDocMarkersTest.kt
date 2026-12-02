package dev.fediim.anysdui.dokka

import kotlin.test.Test
import kotlin.test.assertEquals

class StripAiDocMarkersTest {
    @Test
    fun stripsAMarkerAtTheStart() {
        assertEquals("Never draws.", stripAiDocMarkers("Invariant Never draws."))
    }

    @Test
    fun stripsMarkersMidParagraph() {
        assertEquals(
            "Largest value. Twelve ticks. A misuse.",
            stripAiDocMarkers("Largest value. Invariant Twelve ticks. Anti-Pattern A misuse."),
        )
    }

    @Test
    fun stripsAMarkerBeforeALinkAndAMarkerOnlyNode() {
        assertEquals("none. ", stripAiDocMarkers("none. Invariant "))
        assertEquals("", stripAiDocMarkers("SideEffects"))
        assertEquals("", stripAiDocMarkers("Recipe "))
    }

    @Test
    fun leavesWordsThatOnlyContainAMarker() {
        val text = "InvariantCheck and Recipes and SideEffectsHandler stay."
        assertEquals(text, stripAiDocMarkers(text))
    }
}
