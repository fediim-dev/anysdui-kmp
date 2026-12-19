package dev.fediim.anysdui.validation.catalog

import com.networknt.schema.InputFormat
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.SduiState
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.conformance.ConformanceSuite
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ColorToken
import dev.fediim.anysdui.validation.ComponentOverrideSpec
import dev.fediim.anysdui.validation.ComponentStyleSpec
import dev.fediim.anysdui.validation.DimenToken
import dev.fediim.anysdui.validation.ElevationToken
import dev.fediim.anysdui.validation.ModifierOrder
import dev.fediim.anysdui.validation.MotionComponentSpec
import dev.fediim.anysdui.validation.MotionDurationToken
import dev.fediim.anysdui.validation.MotionEasingToken
import dev.fediim.anysdui.validation.MotionEnterExit
import dev.fediim.anysdui.validation.MotionPreset
import dev.fediim.anysdui.validation.MotionSpringToken
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.ShapeToken
import dev.fediim.anysdui.validation.SlideDirection
import dev.fediim.anysdui.validation.StateLayers
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeMotion
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.TypographyToken
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.decodeThemeSpec
import dev.fediim.anysdui.validation.encodeThemeSpec
import dev.fediim.anysdui.validation.validateThemeSpec
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * #791: the eight shipped `anysdui_types.<slug>.json` load into a [CatalogValidator], accept what
 * `encodeThemeSpec` writes, and agree with a full JSON Schema validator on the same themes.
 */
class ShippedThemeSchemaTest {

    private val slugs =
        listOf(
            "compose-material3",
            "compose-foundation",
            "compose-3d",
            "compose-charts",
            "compose-cupertino",
            "compose-markdown",
            "compose-mcp",
            "compose-xr",
        )

    private fun read(name: String) =
        File(ConformanceSuite.repoRoot, "contract/catalogs/$name").readText()

    private fun validator(slug: String) =
        CatalogValidator.fromJsonString(
            read("$slug-catalog.json"),
            read("anysdui_types.$slug.json"),
        )

    private fun ours(slug: String, theme: JsonObject): List<String> =
        validator(slug).agentThemeSchemaErrors(theme, "s", "/t").map { it.path }

    private fun networknt(slug: String, theme: JsonObject): List<String> {
        val themeSpec =
            Json.parseToJsonElement(read("anysdui_types.$slug.json"))
                .jsonObject
                .getValue("\$defs")
                .jsonObject
                .getValue("ThemeSpec")
        val schema =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                .getSchema(themeSpec.toString(), InputFormat.JSON)
        return schema.validate(theme.toString(), InputFormat.JSON).map { it.message }
    }

    private val everySection =
        ThemeSpec(
            mode = ThemeMode.DARK,
            colors =
                mapOf(
                    "plain" to ColorToken(light = "#FF112233", dark = "#FF112233"),
                    "pair" to ColorToken(light = "#FFFFFFFF", dark = "#FF000000"),
                    "alias" to ColorToken(ref = "plain"),
                ),
            typography =
                mapOf(
                    "body" to
                        TypographyToken(
                            fontFamily = "sans",
                            fontSize = 14f,
                            fontWeight = 400,
                            lineHeight = 20f,
                            letterSpacing = 0.5f,
                        ),
                    "alias" to TypographyToken(ref = "body"),
                ),
            fontFamilies = mapOf("sans" to "Roboto"),
            shapes =
                mapOf(
                    "all" to ShapeToken(all = 8f),
                    "corners" to ShapeToken(topStart = 4f, topEnd = 8f, bottomEnd = 0f),
                    "alias" to ShapeToken(ref = "all"),
                ),
            spacing = mapOf("md" to DimenToken(value = 12f), "alias" to DimenToken(ref = "md")),
            elevation =
                mapOf(
                    "level1" to ElevationToken(value = 1f),
                    "alias" to ElevationToken(ref = "level1"),
                ),
            stateLayers = StateLayers(hovered = 0.2f),
            components =
                mapOf(
                    "Button" to
                        ComponentOverrideSpec(
                            defaults =
                                ComponentStyleSpec(
                                    properties = buildJsonObject { put("x", 1) },
                                    modifierOrder = ModifierOrder.OUTER_BEFORE_PADDING,
                                )
                        )
                ),
        )

    private fun theme(json: String) = Json.parseToJsonElement(json).jsonObject

    @Test
    fun j1EveryShippedCatalogLoadsWithItsExtensionFile() {
        for (slug in slugs) assertNotNull(validator(slug), slug)
    }

    @Test
    fun theTypesFileChangesNoShippedCatalogsTokenSets() {
        for (slug in slugs) {
            val without = CatalogValidator.fromJsonString(read("$slug-catalog.json"))
            val with = validator(slug)
            assertEquals(without.colorTokens, with.colorTokens, "$slug colors")
            assertEquals(without.typographyTokens, with.typographyTokens, "$slug typography")
            assertEquals(without.iconTokens, with.iconTokens, "$slug icons")
        }
    }

    private fun sets(v: CatalogValidator) = Triple(v.colorTokens, v.typographyTokens, v.iconTokens)

    private fun words(expected: Triple<String, String, String>) =
        Triple(
            expected.first.split(" ").filter { it.isNotEmpty() }.toSet(),
            expected.second.split(" ").filter { it.isNotEmpty() }.toSet(),
            expected.third.split(" ").filter { it.isNotEmpty() }.toSet(),
        )

    private val expectedCatalogSets =
        mapOf(
            "compose-material3" to
                Triple(
                    "background error errorContainer inverseOnSurface inversePrimary inverseSurface " +
                        "onBackground onError onErrorContainer onPrimary onPrimaryContainer " +
                        "onPrimaryFixed onPrimaryFixedVariant onSecondary onSecondaryContainer " +
                        "onSecondaryFixed onSecondaryFixedVariant onSurface onSurfaceVariant onTertiary " +
                        "onTertiaryContainer onTertiaryFixed onTertiaryFixedVariant outline " +
                        "outlineVariant primary primaryContainer primaryFixed primaryFixedDim scrim " +
                        "secondary secondaryContainer secondaryFixed secondaryFixedDim surface " +
                        "surfaceBright surfaceContainer surfaceContainerHigh surfaceContainerHighest " +
                        "surfaceContainerLow surfaceContainerLowest surfaceDim surfaceTint surfaceVariant " +
                        "tertiary tertiaryContainer tertiaryFixed tertiaryFixedDim",
                    "bodyLarge bodyMedium bodySmall displayLarge displayMedium displaySmall " +
                        "headlineLarge headlineMedium headlineSmall labelLarge labelMedium labelSmall " +
                        "titleLarge titleMedium titleSmall",
                    "add arrowBack arrowDropDown arrowForward check close delete edit email favorite " +
                        "home info menu notifications person refresh search settings share star warning",
                ),
            "compose-foundation" to
                Triple(
                    "background error errorContainer inverseOnSurface inversePrimary inverseSurface " +
                        "onBackground onError onErrorContainer onPrimary onPrimaryContainer " +
                        "onPrimaryFixed onPrimaryFixedVariant onSecondary onSecondaryContainer " +
                        "onSecondaryFixed onSecondaryFixedVariant onSurface onSurfaceVariant onTertiary " +
                        "onTertiaryContainer onTertiaryFixed onTertiaryFixedVariant outline " +
                        "outlineVariant primary primaryContainer primaryFixed primaryFixedDim scrim " +
                        "secondary secondaryContainer secondaryFixed secondaryFixedDim surface " +
                        "surfaceBright surfaceContainer surfaceContainerHigh surfaceContainerHighest " +
                        "surfaceContainerLow surfaceContainerLowest surfaceDim surfaceTint surfaceVariant " +
                        "tertiary tertiaryContainer tertiaryFixed tertiaryFixedDim",
                    "bodyLarge bodyMedium bodySmall displayLarge displayMedium displaySmall " +
                        "headlineLarge headlineMedium headlineSmall labelLarge labelMedium labelSmall " +
                        "titleLarge titleMedium titleSmall",
                    "add arrowBack arrowDropDown arrowForward check close delete edit email favorite " +
                        "home info menu notifications person refresh search settings share star warning",
                ),
            "compose-3d" to
                Triple(
                    "",
                    "",
                    "",
                ),
            "compose-charts" to
                Triple(
                    "",
                    "",
                    "",
                ),
            "compose-cupertino" to
                Triple(
                    "",
                    "",
                    "",
                ),
            "compose-markdown" to
                Triple(
                    "",
                    "",
                    "",
                ),
            "compose-mcp" to
                Triple(
                    "",
                    "",
                    "",
                ),
            "compose-xr" to
                Triple(
                    "",
                    "",
                    "",
                ),
        )

    private val expectedBundleSets =
        mapOf(
            "compose-material3" to
                Triple(
                    "background buttonDisabledContainer cardDisabledContainer disabledContent error " +
                        "errorContainer inverseOnSurface inversePrimary inverseSurface onBackground " +
                        "onError onErrorContainer onPrimary onPrimaryContainer onPrimaryFixed " +
                        "onPrimaryFixedVariant onSecondary onSecondaryContainer onSecondaryFixed " +
                        "onSecondaryFixedVariant onSurface onSurfaceVariant onTertiary " +
                        "onTertiaryContainer onTertiaryFixed onTertiaryFixedVariant outline " +
                        "outlineVariant primary primaryContainer primaryFixed primaryFixedDim scrim " +
                        "secondary secondaryContainer secondaryFixed secondaryFixedDim surface " +
                        "surfaceBright surfaceContainer surfaceContainerHigh surfaceContainerHighest " +
                        "surfaceContainerLow surfaceContainerLowest surfaceDim surfaceTint surfaceVariant " +
                        "tertiary tertiaryContainer tertiaryFixed tertiaryFixedDim " +
                        "textFieldDisabledContainer",
                    "bodyLarge bodyMedium bodySmall displayLarge displayMedium displaySmall " +
                        "headlineLarge headlineMedium headlineSmall labelLarge labelMedium labelSmall " +
                        "titleLarge titleMedium titleSmall",
                    "add arrowBack arrowDropDown arrowForward check close delete edit email favorite " +
                        "home info menu notifications person refresh search settings share star warning",
                ),
            "compose-foundation" to
                Triple(
                    "background buttonDisabledContainer cardDisabledContainer disabledContent error errorContainer inverseOnSurface inversePrimary inverseSurface " +
                        "onBackground onError onErrorContainer onPrimary onPrimaryContainer " +
                        "onPrimaryFixed onPrimaryFixedVariant onSecondary onSecondaryContainer " +
                        "onSecondaryFixed onSecondaryFixedVariant onSurface onSurfaceVariant onTertiary " +
                        "onTertiaryContainer onTertiaryFixed onTertiaryFixedVariant outline " +
                        "outlineVariant primary primaryContainer primaryFixed primaryFixedDim scrim " +
                        "secondary secondaryContainer secondaryFixed secondaryFixedDim surface " +
                        "surfaceBright surfaceContainer surfaceContainerHigh surfaceContainerHighest " +
                        "surfaceContainerLow surfaceContainerLowest surfaceDim surfaceTint surfaceVariant " +
                        "tertiary tertiaryContainer tertiaryFixed tertiaryFixedDim " +
                        "textFieldDisabledContainer",
                    "bodyLarge bodyMedium bodySmall displayLarge displayMedium displaySmall " +
                        "headlineLarge headlineMedium headlineSmall labelLarge labelMedium labelSmall " +
                        "titleLarge titleMedium titleSmall",
                    "add arrowBack arrowDropDown arrowForward check close delete edit email favorite " +
                        "home info menu notifications person refresh search settings share star warning",
                ),
            "compose-3d" to
                Triple(
                    "",
                    "",
                    "",
                ),
            "compose-charts" to
                Triple(
                    "",
                    "",
                    "",
                ),
            "compose-cupertino" to
                Triple(
                    "",
                    "",
                    "",
                ),
            "compose-markdown" to
                Triple(
                    "",
                    "",
                    "",
                ),
            "compose-mcp" to
                Triple(
                    "",
                    "",
                    "",
                ),
            "compose-xr" to
                Triple(
                    "",
                    "",
                    "",
                ),
        )

    @Test
    fun everyShippedCatalogKeepsItsTokenSets() {
        for (slug in slugs) {
            val expected = words(expectedCatalogSets.getValue(slug))
            assertEquals(
                expected,
                sets(CatalogValidator.fromJsonString(read("$slug-catalog.json"))),
                "$slug without types",
            )
            assertEquals(expected, sets(validator(slug)), "$slug with types")
        }
    }

    @Test
    fun everyShippedBundleKeepsItsTokenSets() {
        for (slug in slugs) {
            val document = Json.parseToJsonElement(read("$slug-catalog.bundle.json")).jsonObject
            val schema = RcCatalog.fromJson(document, null, "1.0").toSchema()
            assertEquals(
                words(expectedBundleSets.getValue(slug)),
                sets(CatalogValidator.fromJsonObject(schema)),
                slug,
            )
        }
    }

    @Test
    fun j2EncodedThemeWithEverySectionPassesEveryShippedSchema() {
        val encoded = encodeThemeSpec(everySection)
        for (key in
            listOf("colors", "shapes", "spacing", "elevation", "typography", "components")) {
            assertNotNull(encoded[key], key)
        }
        val defaults =
            encoded["components"]!!.jsonObject.getValue("Button").jsonObject.getValue("defaults")
        assertEquals(
            "outerBeforePadding",
            defaults.jsonObject["modifierOrder"]?.jsonPrimitive?.content,
        )
        for (slug in slugs) {
            assertEquals(emptyList(), ours(slug, encoded), "$slug: evaluator")
            assertEquals(emptyList(), networknt(slug, encoded), "$slug: networknt")
        }
    }

    @Test
    fun j3TheEvaluatorAndNetworkntAgreeOnRefusedAndAccepted() {
        val themes =
            listOf(
                """{"mode":"Dark"}""" to false,
                """{"schemaVersion":1}""" to false,
                """{"colors":{"primary":{"light":"red"}}}""" to false,
                """{"typography":{"b":{"fontWeight":400.5}}}""" to false,
                """{"typography":{"b":{"fontWeight":950}}}""" to false,
                """{"typography":{"b":{"fontWeight":400}}}""" to true,
                """{"stateLayers":{"hovered":-0.1}}""" to false,
                """{"colors":{"primary":"#6750A4"}}""" to true,
                """{"spacing":{"md":12}}""" to true,
                """{"elevation":{"level1":1}}""" to true,
                """{"shapes":{"small":8}}""" to true,
                """{"colors":{"primary":"red"}}""" to false,
                """{"spacing":{"md":-1}}""" to false,
                """{"shapes":{"small":true}}""" to false,
            )
        for (slug in slugs) for ((json, accepted) in themes) {
            val value = theme(json)
            assertEquals(accepted, ours(slug, value).isEmpty(), "$slug evaluator: $json")
            assertEquals(accepted, networknt(slug, value).isEmpty(), "$slug networknt: $json")
        }
    }

    private val everyMotionField =
        ThemeSpec(
            schemaVersion = "1.1.0",
            motion =
                ThemeMotion(
                    durations =
                        mapOf(
                            "short2" to MotionDurationToken(millis = 100),
                            "alias" to MotionDurationToken(ref = "short2"),
                        ),
                    easings =
                        mapOf(
                            "standard" to MotionEasingToken(cubic = listOf(0.2f, 0f, 0f, 1f)),
                            "alias" to MotionEasingToken(ref = "standard"),
                        ),
                    springs =
                        mapOf(
                            "fast" to MotionSpringToken(dampingRatio = 0.9f, stiffness = 1400f),
                            "alias" to MotionSpringToken(ref = "fast"),
                        ),
                    defaultTransition = MotionTransition("short2", "standard"),
                    components =
                        mapOf(
                            "DsButton" to
                                MotionComponentSpec(
                                    transition = MotionTransition("short2", "standard"),
                                    states =
                                        mapOf(
                                            SduiState.PRESSED to MotionTransition(spring = "fast")
                                        ),
                                    enter =
                                        MotionEnterExit(
                                            listOf(
                                                MotionPreset.Fade,
                                                MotionPreset.Expand,
                                                MotionPreset.Slide(SlideDirection.UP, 0.5f),
                                            ),
                                            MotionTransition("short2", "standard"),
                                        ),
                                    exit =
                                        MotionEnterExit(
                                            listOf(MotionPreset.Shrink, MotionPreset.Scale(0.8f)),
                                            MotionTransition(spring = "fast"),
                                        ),
                                )
                        ),
                ),
        )

    private val rfcMotionTheme =
        """{"schemaVersion":"1.1.0","motion":{
          "durations":{"short2":{"value":100},"stateChange":{"ref":"short2"}},
          "easings":{"linear":{"cubic":[0.0,0.0,1.0,1.0]}},
          "springs":{"fastEffects":{"dampingRatio":1.0,"stiffness":3800}},
          "defaultTransition":{"duration":"short2","easing":"linear"},
          "components":{"DsCard":{"enter":{"presets":["fade","expand"],"duration":"short2"},
            "exit":{"presets":["fade","shrink"],"duration":"short2"}}}}}"""

    private fun typesRoot(slug: String) =
        Json.parseToJsonElement(read("anysdui_types.$slug.json")).jsonObject

    @Test
    fun j4EveryShippedFileDeclaresMotionAtVersion110() {
        for (slug in slugs) {
            val root = typesRoot(slug)
            assertEquals("1.1.0", root["schemaVersion"]?.jsonPrimitive?.content, slug)
            assertEquals("anysdui-ext-2", root["x-profile"]?.jsonPrimitive?.content, slug)
            val props =
                root
                    .getValue("\$defs")
                    .jsonObject
                    .getValue("ThemeSpec")
                    .jsonObject
                    .getValue("properties")
                    .jsonObject
            assertNotNull(props["motion"], slug)
            assertNotNull(validator(slug), slug)
        }
    }

    @Test
    fun j5MotionThemesPassEverySchemaEncodedOrFromTheRfc() {
        val encoded = encodeThemeSpec(everyMotionField)
        assertNotNull(encoded["motion"])
        assertEquals(everyMotionField.motion, decodeThemeSpec(encoded).getOrThrow().motion)
        for (slug in slugs) {
            for (value in listOf(encoded, theme(rfcMotionTheme))) {
                assertEquals(emptyList(), ours(slug, value), "$slug: evaluator")
                assertEquals(emptyList(), networknt(slug, value), "$slug: networknt")
            }
            assertEquals(emptyList(), validateThemeSpec(encoded, "s"), slug)
        }
    }

    @Test
    fun j6ASchemaWithoutMotionAcceptsAMotionBearingTheme() {
        // The pre-1.1.0 shape: a 1.0.0 file has no properties.motion, and a host holding it still
        // takes the theme (the evaluator does not enforce additionalProperties).
        for (slug in slugs) {
            val root = typesRoot(slug)
            val defs = root.getValue("\$defs").jsonObject
            val themeSpec = defs.getValue("ThemeSpec").jsonObject
            val props = themeSpec.getValue("properties").jsonObject.filterKeys { it != "motion" }
            val old =
                JsonObject(
                    root +
                        ("\$defs" to
                            JsonObject(
                                defs +
                                    ("ThemeSpec" to
                                        JsonObject(themeSpec + ("properties" to JsonObject(props))))
                            ))
                )
            val v = CatalogValidator.fromJsonString(read("$slug-catalog.json"), old.toString())
            assertEquals(
                emptyList(),
                v.agentThemeSchemaErrors(theme(rfcMotionTheme), "s", "/t"),
                slug,
            )
        }
    }

    @Test
    fun j7AHostHoldingTheShippedFileAppliesValidMotion() {
        val slug = "compose-material3"
        val host =
            SurfaceHost(
                validator = validator(slug),
                validationMode = ValidationMode.STRICT,
                coroutineScope =
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            )
        host.apply(
            CreateSurface(
                surfaceId = "s",
                catalogId = validator(slug).catalogId,
                metadata =
                    A2uiMetadata(
                        extensions =
                            buildJsonObject {
                                put(CreateSurface.ANYSDUI_THEME, theme(rfcMotionTheme))
                            }
                    ),
            )
        )
        assertEquals(emptyList(), host.emittedErrors)
        assertNotNull(assertNotNull(host.getSurface("s")).theme?.motion)
    }
}
