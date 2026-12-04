package dev.fediim.anysdui.validation

import kotlin.test.*
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class ModifierDecoderLogicTest {

    @Test
    fun testUnknownModifierOpIsNonFatal() {
        val ops =
            decodeModifierOps(
                    ComponentNode(
                        "n1",
                        "DsCard",
                        buildJsonObject {
                            put(
                                "modifier",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("type", "blur")
                                            put("radius", 4)
                                        }
                                    )
                                    add(buildJsonObject { put("type", "fillMaxWidth") })
                                },
                            )
                        },
                    ),
                    "modifier",
                )
                .getOrThrow()

        assertEquals(2, ops.size)
        assertEquals(ModifierOp.Unknown("blur"), ops[0])
        assertEquals(
            ModifierOp.FillMaxWidth,
            ops[1],
            "a known op after an unknown one still decodes",
        )
    }

    @Test
    fun testBareStringColourRemainsSupported() {
        val ops =
            decodeModifierOps(
                    ComponentNode(
                        "n2",
                        "DsCard",
                        buildJsonObject {
                            put(
                                "modifier",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("type", "background")
                                            put("color", "#FF0000")
                                        }
                                    )
                                },
                            )
                        },
                    ),
                    "modifier",
                )
                .getOrThrow()

        assertEquals(
            ModifierOp.Background(ColorSpec.Literal(0xFFFF0000.toInt())),
            ops.single(),
        )
    }
}
