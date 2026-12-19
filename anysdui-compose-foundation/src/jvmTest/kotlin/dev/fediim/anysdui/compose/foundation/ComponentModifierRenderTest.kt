package dev.fediim.anysdui.compose.foundation

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * #2014: a foundation component applies the `modifier` ops its node carries, and STRICT validation
 * accepts the property.
 */
@OptIn(ExperimentalTestApi::class)
class ComponentModifierRenderTest {

    private fun strictFixture(vararg components: String) =
        ScopeFixture(
            components.map { obj(it) },
            useHost = true,
            validator = strictFoundationValidator(),
        )

    @Test
    fun aTextWithASizeOpLaysOutAtThatSize() = runComposeUiTest {
        val fx =
            strictFixture(
                """{"id":"root","component":"Text","text":"sized","modifier":[{"type":"size","width":120,"height":40}]}"""
            )
        show(fx)
        assertEquals(emptyList(), fx.host!!.emittedErrors.toList())
        onNodeWithText("sized").assertWidthIsEqualTo(120.dp).assertHeightIsEqualTo(40.dp)
    }

    @Test
    fun aColumnWithAPaddingOpOffsetsItsChild() = runComposeUiTest {
        val fx =
            strictFixture(
                """{"id":"root","component":"Column","modifier":[{"type":"padding","all":16}],"children":["kid"]}""",
                """{"id":"kid","component":"Text","text":"kid"}""",
            )
        show(fx)
        assertEquals(emptyList(), fx.host!!.emittedErrors.toList())
        onNodeWithText("kid").assertLeftPositionInRootIsEqualTo(16.dp)
    }
}
