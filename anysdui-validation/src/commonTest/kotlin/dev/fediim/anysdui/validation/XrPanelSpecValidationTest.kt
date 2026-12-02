package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CreateSurface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class XrPanelSpecValidationTest {

    @Test
    fun emptyObjectUsesDefaultsAndValidatesCleanly() {
        val empty = JsonObject(emptyMap())
        val errors = validateXrPanelSpec(empty, surfaceId = "surf_xr")
        assertEquals(emptyList(), errors)

        val spec = decodeXrPanelSpec(empty).getOrThrow()
        assertEquals(XrPanelSpec(), spec)
        assertEquals(1280, spec.widthDp)
        assertEquals(800, spec.heightDp)
        assertEquals(XrOffsetDp(0f, 0f, 0f), spec.offsetDp)
        assertEquals(true, spec.movable)
        assertEquals(false, spec.resizable)
        assertEquals(XrPassthroughPolicy.INHERIT, spec.passthrough)
        assertEquals("anysdui_xr_panel", CreateSurface.ANYSDUI_XR_PANEL)
    }

    @Test
    fun fullValidSpecAndBoundaryValuesDecodeCleanly() {
        val panelObj = buildJsonObject {
            put("widthDp", 200)
            put("heightDp", 4096)
            put(
                "offsetDp",
                buildJsonObject {
                    put("x", -2000.0)
                    put("y", 0)
                    put("z", 2000.0)
                },
            )
            put("movable", false)
            put("resizable", true)
            put("passthrough", "preferred")
        }

        val errors = validateXrPanelSpec(panelObj, surfaceId = "surf_xr")
        assertEquals(emptyList(), errors)

        val spec = decodeXrPanelSpec(panelObj).getOrThrow()
        assertEquals(200, spec.widthDp)
        assertEquals(4096, spec.heightDp)
        assertEquals(XrOffsetDp(-2000f, 0f, 2000f), spec.offsetDp)
        assertEquals(false, spec.movable)
        assertEquals(true, spec.resizable)
        assertEquals(XrPassthroughPolicy.PREFERRED, spec.passthrough)

        val disabledPanel = buildJsonObject { put("passthrough", "disabled") }
        val specDisabled = decodeXrPanelSpec(disabledPanel).getOrThrow()
        assertEquals(XrPassthroughPolicy.DISABLED, specDisabled.passthrough)
    }

    @Test
    fun outOfRangeOrNonIntegerDimensionsAreRejected() {
        val belowMin = buildJsonObject {
            put("widthDp", 199)
            put("heightDp", 4097)
        }
        val rangeErrors = validateXrPanelSpec(belowMin, surfaceId = "surf_xr")
        assertEquals(2, rangeErrors.size)
        assertEquals(
            setOf(
                "/metadata/extensions/anysdui_xr_panel/widthDp",
                "/metadata/extensions/anysdui_xr_panel/heightDp",
            ),
            rangeErrors.map { it.path }.toSet(),
        )
        assertTrue(decodeXrPanelSpec(belowMin).isFailure)

        val fractional = buildJsonObject {
            put("widthDp", 640.5)
            put("heightDp", "800")
        }
        val typeErrors = validateXrPanelSpec(fractional, surfaceId = "surf_xr")
        assertEquals(2, typeErrors.size)
        assertEquals(
            setOf(
                "/metadata/extensions/anysdui_xr_panel/widthDp",
                "/metadata/extensions/anysdui_xr_panel/heightDp",
            ),
            typeErrors.map { it.path }.toSet(),
        )
        assertTrue(decodeXrPanelSpec(fractional).isFailure)
    }

    @Test
    fun offsetBoundsTypeAndUnknownCoordinateKeysAreRejected() {
        val primitiveOffset = buildJsonObject { put("offsetDp", 100) }
        val primErrors = validateXrPanelSpec(primitiveOffset, surfaceId = "surf_xr")
        assertEquals(1, primErrors.size)
        assertEquals("/metadata/extensions/anysdui_xr_panel/offsetDp", primErrors.single().path)

        val invalidCoords = buildJsonObject {
            put(
                "offsetDp",
                buildJsonObject {
                    put("x", -2000.5)
                    put("y", 2000.5)
                    put("z", "zero")
                    put("w", 10)
                },
            )
        }
        val coordErrors = validateXrPanelSpec(invalidCoords, surfaceId = "surf_xr")
        assertEquals(4, coordErrors.size)
        assertEquals(
            setOf(
                "/metadata/extensions/anysdui_xr_panel/offsetDp/x",
                "/metadata/extensions/anysdui_xr_panel/offsetDp/y",
                "/metadata/extensions/anysdui_xr_panel/offsetDp/z",
                "/metadata/extensions/anysdui_xr_panel/offsetDp/w",
            ),
            coordErrors.map { it.path }.toSet(),
        )
        assertTrue(decodeXrPanelSpec(invalidCoords).isFailure)
    }

    @Test
    fun curvatureRadiusIsAnUnknownKeyForEveryValue() {
        for (bad in
            listOf(
                JsonPrimitive(1.5),
                JsonNull,
                JsonPrimitive("1.5"),
                JsonPrimitive(true),
            )) {
            val panelObj = buildJsonObject { put("curvatureRadiusM", bad) }
            val errors = validateXrPanelSpec(panelObj, surfaceId = "surf_xr")
            assertEquals(1, errors.size, "Expected error for curvatureRadiusM=$bad")
            assertEquals(
                "/metadata/extensions/anysdui_xr_panel/curvatureRadiusM",
                errors.single().path,
            )
            assertEquals("Unknown anysdui_xr_panel key 'curvatureRadiusM'", errors.single().message)
            assertTrue(decodeXrPanelSpec(panelObj).isFailure)
        }
    }

    @Test
    fun booleanAndPassthroughEnumTypesAreChecked() {
        val badFlags = buildJsonObject {
            put("movable", "true")
            put("resizable", 1)
            put("passthrough", "always")
        }
        val errors = validateXrPanelSpec(badFlags, surfaceId = "surf_xr")
        assertEquals(3, errors.size)
        assertEquals(
            setOf(
                "/metadata/extensions/anysdui_xr_panel/movable",
                "/metadata/extensions/anysdui_xr_panel/resizable",
                "/metadata/extensions/anysdui_xr_panel/passthrough",
            ),
            errors.map { it.path }.toSet(),
        )
        assertTrue(decodeXrPanelSpec(badFlags).isFailure)
    }

    @Test
    fun passthroughAcceptsOnlyItsThreeLowercaseValues() {
        val accepted =
            mapOf(
                "inherit" to XrPassthroughPolicy.INHERIT,
                "preferred" to XrPassthroughPolicy.PREFERRED,
                "disabled" to XrPassthroughPolicy.DISABLED,
            )
        for ((value, policy) in accepted) {
            val panelObj = buildJsonObject { put("passthrough", value) }
            assertEquals(emptyList(), validateXrPanelSpec(panelObj, surfaceId = "surf_xr"))
            assertEquals(policy, decodeXrPanelSpec(panelObj).getOrThrow().passthrough)
        }
        for (bad in
            listOf(JsonNull, JsonPrimitive(1), JsonPrimitive(true), JsonPrimitive("PREFERRED"))) {
            val panelObj = buildJsonObject { put("passthrough", bad) }
            val errors = validateXrPanelSpec(panelObj, surfaceId = "surf_xr")
            assertEquals(1, errors.size, "Expected error for passthrough=$bad")
            assertEquals(
                "/metadata/extensions/anysdui_xr_panel/passthrough",
                errors.single().path,
            )
            assertTrue(decodeXrPanelSpec(panelObj).isFailure)
        }
    }

    @Test
    fun unknownKeysAreRejectedAndSanitizedWithPointerEscaping() {
        val longSlashKey = "bad/key\n" + "x".repeat(80)
        val panelObj = buildJsonObject { put(longSlashKey, JsonPrimitive(1)) }
        val errors = validateXrPanelSpec(panelObj, surfaceId = "surf_xr")
        assertEquals(1, errors.size)
        val error = errors.single()
        assertEquals(A2uiError.VALIDATION_FAILED, error.code)
        assertTrue(error.path.startsWith("/metadata/extensions/anysdui_xr_panel/bad~1key\uFFFD"))
        assertTrue(error.path.endsWith("…"))
        assertTrue(!error.message.contains("\n"))
        assertTrue(error.message.contains("…"))
    }

    @Test
    fun xrPanelSpecConstantsMatchSchemaBounds() {
        assertEquals(1280, XrPanelSpec.DEFAULT_WIDTH_DP)
        assertEquals(800, XrPanelSpec.DEFAULT_HEIGHT_DP)
        assertEquals(200, XrPanelSpec.MIN_DIMENSION_DP)
        assertEquals(4096, XrPanelSpec.MAX_DIMENSION_DP)
        assertEquals(-2000f, XrPanelSpec.MIN_OFFSET_DP)
        assertEquals(2000f, XrPanelSpec.MAX_OFFSET_DP)
    }
}
